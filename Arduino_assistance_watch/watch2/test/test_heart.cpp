// test_heart.cpp —— PulseOximeter + begin()后强制配置（上电即亮）
//                  + IBI稳健估计 + 5秒窗口聚合更新（用于“平均心率”显示）
//                  + 显示页：心形 + 平均心率 + 心率趋势折线图（延迟1秒绘制）
//                  + 固定40bpm窗口（初始50–90），越界时整体平移；无网格线
//                  + 移除血氧计算与显示（不再调用 getSpO2）

#include "test.h"
#include <Wire.h>
#include <MAX30100_PulseOximeter.h>
#include <math.h>
#include <string.h>

// —— 声明 WS 发送接口（在 test_ws_client.cpp 里实现）——
namespace WATCH_WS { void send_json(const char* json); }

// 从 test.cpp 复用 I2C 工具（那边已实现为非 static）
extern uint8_t w_read8(uint8_t addr, uint8_t reg);
extern bool    w_write8(uint8_t addr, uint8_t reg, uint8_t val);

static constexpr uint8_t MAX30100_ADDR = 0x57;

// ---------- 强制配置：SPO2+HR、16bit/100Hz、设置 IR/RED 电流、清 FIFO ----------
void max30100_force_config() {
  const uint8_t A = MAX30100_ADDR;
  w_write8(A, 0x06, 0x00); delay(2);    // MODE: 清 reset/shutdown
  w_write8(A, 0x06, 0x03); delay(2);    // MODE: SPO2 + HR
  w_write8(A, 0x07, 0x47);              // hires=1, SR=100Hz, PW=1600us(16bit)
  w_write8(A, 0x09, MAX30100_LED_CURR_24MA); // IR 初始 24mA
  w_write8(A, 0x0A, MAX30100_LED_CURR_24MA); // RED 初始 24mA
  // 清 FIFO 指针（避免残帧影响）
  w_write8(A, 0x02, 0x00);   // FIFO_WR_PTR
  w_write8(A, 0x03, 0x00);   // OVF_COUNTER
  w_write8(A, 0x04, 0x00);   // FIFO_RD_PTR
}

namespace {
  PulseOximeter g_pox;
  bool   heart_ok  = false;

  // —— 后台任务 —— //
  TaskHandle_t s_hr_task = nullptr;

  // 显示用平滑值（5s 窗口聚合后才更新），供页面读取：每 5 秒更新一次
  volatile float  hr_show   = NAN;

  // —— 逐搏 IBI（ms）缓冲，用于“稳健瞬时 HR”估计 —— //
  static const int N_IBI = 12;          // 最近 12 个 IBI
  volatile uint32_t last_beat_ms = 0;
  uint16_t ibi_buf[N_IBI];
  int ibi_cnt = 0;

  // —— 5秒窗口：收集稳健瞬时 HR，窗口到点再聚合更新 —— //
  static const uint32_t HR_UPDATE_WIN_MS = 5000;   // 每 5 秒更新一次 HR
  static const int      MAX_WIN_SAMPLES  = 64;     // 5s 内最多收集 64 个稳健 HR
  float    hr_win[MAX_WIN_SAMPLES];
  int      hr_win_n = 0;
  uint32_t win_start_ms = 0;

  // 对称 EMA & 对称限速（上/下同速）
  const float HR_EMA_ALPHA      = 0.20f; // 对称 EMA 系数
  const float MAX_SLEW_PER_SEC  = 10.0f; // 每秒最大变化（bpm），上/下同
  uint32_t last_slew_ms = 0;

  inline bool  valid_hr(float v){ return v > 40.0f && v < 180.0f; }

  template<typename T>
  static T median_of(T* a, int n) {
    for (int i=1;i<n;i++){
      T key=a[i]; int j=i-1;
      while (j>=0 && a[j]>key){ a[j+1]=a[j]; j--; }
      a[j+1]=key;
    }
    return a[n/2];
  }

  static float ema(float prev, float x, float a) {
    if (isnan(prev)) return x;
    return a*x + (1.0f-a)*prev;
  }

  static float slew_limit_sym(float prev, float target, float dt_sec, float per_sec) {
    if (isnan(prev)) return target;
    float max_delta = per_sec * dt_sec;
    float delta     = target - prev;
    if (delta >  max_delta) delta =  max_delta;
    if (delta < -max_delta) delta = -max_delta;
    return prev + delta;
  }

  void onBeatDetected() {
    uint32_t now = millis();
    if (last_beat_ms != 0) {
      uint32_t dt = now - last_beat_ms;       // IBI(ms)
      if (dt >= 350 && dt <= 2000) {          // 30–171 bpm 可信区
        ibi_buf[ibi_cnt % N_IBI] = (uint16_t)dt;
        ibi_cnt++;
      }
    }
    last_beat_ms = now;
  }

  static bool robust_hr_from_ibis(float* out_hr) {
    int n = (ibi_cnt < N_IBI) ? ibi_cnt : N_IBI;
    if (n < 5) return false;

    uint16_t tmp[N_IBI];
    for (int i=0;i<n;i++) tmp[i] = ibi_buf[(ibi_cnt - n + i) % N_IBI];

    uint16_t tmp_sorted[N_IBI];
    memcpy(tmp_sorted, tmp, n*sizeof(uint16_t));
    uint16_t med = median_of<uint16_t>(tmp_sorted, n);

    float lo = med * 0.80f;
    float hi = med * 1.20f;
    float sum=0; int m=0;
    for (int i=0;i<n;i++){
      if (tmp[i] >= lo && tmp[i] <= hi) { sum += tmp[i]; m++; }
    }
    if (m < 3) return false;

    float mean   = sum / m;
    float hr_inst = 60000.0f / mean;
    if (!valid_hr(hr_inst)) return false;

    *out_hr = hr_inst;
    return true;
  }

  static void hr_window_push(float hr_inst) {
    if (hr_win_n < MAX_WIN_SAMPLES) {
      hr_win[hr_win_n++] = hr_inst;
    } else {
      memmove(hr_win, hr_win+1, (MAX_WIN_SAMPLES-1)*sizeof(float));
      hr_win[MAX_WIN_SAMPLES-1] = hr_inst;
    }
  }

  static void hr_window_commit() {
    if (hr_win_n < 3) { win_start_ms = millis(); return; }

    float buf[MAX_WIN_SAMPLES];
    memcpy(buf, hr_win, hr_win_n*sizeof(float));
    float med = median_of<float>(buf, hr_win_n);

    float lo = med * 0.90f, hi = med * 1.10f;
    float sum = 0.0f; int m = 0;
    for (int i=0;i<hr_win_n;i++) {
      float v = hr_win[i];
      if (v >= lo && v <= hi) { sum += v; m++; }
    }
    float agg = (m >= 3) ? (sum / m) : med;
    if (!valid_hr(agg)) { hr_win_n = 0; win_start_ms = millis(); return; }

    uint32_t now = millis();
    float dt = (now - last_slew_ms) / 1000.0f;
    if (dt < 0.01f) dt = 0.01f;

    float hr_slewed = slew_limit_sym(hr_show, agg, dt, MAX_SLEW_PER_SEC);
    hr_show = ema(hr_show, hr_slewed, HR_EMA_ALPHA);
    last_slew_ms = now;

    Serial.printf("[5s] HR_win_n=%d  med=%.1f  agg=%.1f  show=%.1f\n",
                  hr_win_n, med, agg, (float)hr_show);

    char json[96];
    snprintf(json, sizeof(json), "{\"event\":\"hr\",\"bpm_show\":%.1f}", (float)hr_show);
    WATCH_WS::send_json(json);

    hr_win_n = 0;
    win_start_ms = now;
  }

  // —— 显示工具 —— //


  // 更像的红色心形：正确的参数方程 + 以底部尖点为扇心填充 + 细描边
// 实心红心：参数方程 → 扫描线填充（无缝）→ 深红描边
  static void draw_heart(int cx, int cy, int size, uint16_t fillColor) {
    // 1) 采样心形轮廓（正确的 2t/3t/4t）
    const int   N = 72;                  // 采样点数（越大越圆润）
    const float s = (float)size / 17.0f; // 尺度：size≈心形高度
    float fx[N], fy[N];

    for (int i = 0; i < N; ++i) {
      float t  = (float)i / (N - 1) * (2.0f * PI);
      float xt = 16.0f * powf(sinf(t), 3.0f);
      float yt = 13.0f * cosf(t) - 5.0f * cosf(2.0f * t)
                                  - 2.0f * cosf(3.0f * t)
                                  -        cosf(4.0f * t);
      fx[i] = cx + xt * s;
      fy[i] = cy - yt * s;              // 上正下负 → 屏幕坐标取反
    }

    // 垂直居中微调：保证以传入 cy 为中线（更匀称）
    float minY = fy[0], maxY = fy[0];
    for (int i = 1; i < N; ++i) { if (fy[i] < minY) minY = fy[i]; if (fy[i] > maxY) maxY = fy[i]; }
    float midY = 0.5f * (minY + maxY);
    float dy   = (float)cy - midY;
    for (int i = 0; i < N; ++i) fy[i] += dy;

    // 2) 扫描线填充（偶奇规则）——内部一定是“实心红色”
    int16_t yMin = (int16_t)lroundf(fy[0]), yMax = yMin;
    for (int i = 1; i < N; ++i) {
      int16_t yi = (int16_t)lroundf(fy[i]);
      if (yi < yMin) yMin = yi;
      if (yi > yMax) yMax = yi;
    }
    // 屏幕裁剪（按当前 sprite 尺寸）
    const int W = display->width(), H = display->height();
    if (yMin < 0) yMin = 0;
    if (yMax >= H) yMax = H - 1;

    int xints[96]; // 扫描线交点缓存（足够大）
    for (int y = yMin; y <= yMax; ++y) {
      int cnt = 0;
      // 与每条边求交
      for (int i = 0, j = N - 1; i < N; j = i++) {
        float x0 = fx[j], y0 = fy[j];
        float x1 = fx[i], y1 = fy[i];
        // 半开区间避免重复计数： [min, max)
        bool cond = ((y1 > y) != (y0 > y));
        if (cond) {
          float t = (y - y0) / (y1 - y0);
          int x = (int)lroundf(x0 + t * (x1 - x0));
          if (cnt < (int)(sizeof(xints)/sizeof(xints[0]))) xints[cnt++] = x;
        }
      }
      if (cnt < 2) continue;
      // 排序交点
      for (int a = 1; a < cnt; ++a) {
        int key = xints[a], b = a - 1;
        while (b >= 0 && xints[b] > key) { xints[b + 1] = xints[b]; --b; }
        xints[b + 1] = key;
      }
      // 成对填充
      for (int k = 0; k + 1 < cnt; k += 2) {
        int x0 = xints[k], x1 = xints[k + 1];
        if (x0 > x1) { int t = x0; x0 = x1; x1 = t; }
        if (x1 < 0 || x0 >= W) continue;
        if (x0 < 0) x0 = 0;
        if (x1 >= W) x1 = W - 1;
        display->drawFastHLine(x0, y, x1 - x0 + 1, fillColor);
      }
    }

    // 3) 深红描边（提升小尺寸下的辨识度）
    uint16_t border = Disbuff->color565(160, 0, 30);
    for (int i = 0; i < N - 1; ++i) {
      display->drawLine(
        (int)lroundf(fx[i]),     (int)lroundf(fy[i]),
        (int)lroundf(fx[i + 1]), (int)lroundf(fy[i + 1]),
        border
      );
    }
    display->drawLine(
      (int)lroundf(fx[N - 1]), (int)lroundf(fy[N - 1]),
      (int)lroundf(fx[0]),     (int)lroundf(fy[0]),
      border
    );
  }


  // 折线图缓冲：1s/点，保留最近 PLOT_CAP 秒
  struct HRPlotBuf {
    static const int PLOT_CAP = 90;
    float buf[PLOT_CAP];
    int   len = 0;
    int   head = 0;
    void clear(){ len=0; head=0; }
    void push(float v){
      if (len < PLOT_CAP) {
        buf[(head + len) % PLOT_CAP] = v;
        len++;
      } else {
        buf[head] = v;
        head = (head + 1) % PLOT_CAP;
      }
    }
    float at(int i) const { return buf[(head + i) % PLOT_CAP]; }
  };

  // 2px 粗线（更适合小高度）
  static inline void drawThickLine2(int x0,int y0,int x1,int y1,uint16_t col) {
    display->drawLine(x0, y0, x1, y1, col);
    display->drawLine(x0, y0+1, x1, y1+1, col);
  }

  // —— 后台任务：持续 update() + 滤波，更新 hr_show（已移除 SpO2） —— //
  static void HeartTask(void*)
  {
    Wire.setClock(100000);

    max30100_force_config();
    Serial.println("[HR] Forced config at boot.");

    heart_ok = g_pox.begin(PULSEOXIMETER_DEBUGGINGMODE_NONE);
    if (heart_ok) {
      g_pox.setIRLedCurrent(MAX30100_LED_CURR_24MA);
      g_pox.setOnBeatDetectedCallback(onBeatDetected);
      g_pox.resume();

      max30100_force_config();
      Serial.println("[HR] PulseOximeter.begin() OK, re-applied forced config.");
    } else {
      Serial.println("[HR] PulseOximeter.begin() FAILED, keep forced config only.");
    }

    hr_show = NAN;
    ibi_cnt = 0;  last_beat_ms = 0;
    hr_win_n = 0; win_start_ms = millis();
    last_slew_ms = millis();

    for(;;){
      g_pox.update();

      float hr_inst = NAN;
      if (robust_hr_from_ibis(&hr_inst) && valid_hr(hr_inst)) {
        hr_window_push(hr_inst);
      }

      if (millis() - win_start_ms >= HR_UPDATE_WIN_MS) {
        hr_window_commit();
      }

      static uint32_t last_log = 0;
      if (millis() - last_log >= 1000) {
        last_log = millis();
        Serial.printf("[HRbg] HR_show=%.1f\n",
          isnan(hr_show)?0.0f:(float)hr_show);
      }

      vTaskDelay(pdMS_TO_TICKS(5));
    }
  }

} // anonymous

namespace TEST {

// 幂等：只创建一次后台任务
void heart_begin_background() {
  if (!s_hr_task) {
    xTaskCreatePinnedToCore(HeartTask, "HeartTask", 6144, nullptr, 1, &s_hr_task, 1);
  }
}

void TEST::heart_init() {
  heart_begin_background();
}

void TEST::heart_test() {
  // 顶栏
  display->fillScreen(TFT_BLACK);
  display->setFont(&fonts::Font0);
  display->setTextSize(2);
  display->setTextColor(TFT_WHITE);
  display->fillRect(0, 0, display->width(), 24, Disbuff->color565(20, 20, 20));
  display->setCursor(8, 6);
  display->print("Heart Rate");
  displayUpdate();

  // —— 实际屏幕尺寸（横屏：240×135）——
  const int W = display->width();
  const int H = display->height();
  const int header_h = 24;

  // 上/下区高度各占一半（尽量对等）
  const int avail_h = H - header_h;           // 135-24=111
  const int top_h   = avail_h / 2;            // ~55
  const int plot_h  = avail_h - top_h;        // 其余 ~56

  // 上区布局：心形 + 数字
  const int top_y0     = header_h;
  const int heart_size = (top_h >= 28) ? 24 : 20;   // 兼容更小屏
  const int heart_cx   = 20 + heart_size/2;         // 左侧
  const int heart_cy   = top_y0 + top_h/2;          // 垂直居中
  const int text_x     = heart_cx + heart_size/2 + 8;
  const int text_y     = top_y0 + (top_h/2 - 8);

  // 折线图区域（下半区）
  const int plot_x = 6;
  const int plot_y = header_h + top_h + 2;
  const int plot_w = W - plot_x*2;

  // 折线图缓存 & 1s 聚合
  HRPlotBuf   plot;
  plot.clear();
  uint32_t sec_start_ms = millis();
  float    sec_sum = 0.0f;
  int      sec_n   = 0;

  // 固定 40bpm 窗口：初始 50–90；越界时整体平移
  const float Y_SPAN = 50.0f;
  float y_min_cur = 40.0f;
  float y_max_cur = y_min_cur + Y_SPAN;

  auto clamp_window_40 = [&](){
    if (y_min_cur < 30.0f) { y_min_cur = 30.0f; y_max_cur = y_min_cur + Y_SPAN; }
    if (y_max_cur > 180.0f){ y_max_cur = 180.0f; y_min_cur = y_max_cur - Y_SPAN; }
  };

  auto shift_window_on_breach = [&](float v){
    if (isnan(v)) return;
    if (v > y_max_cur) {            // 超上界
      y_max_cur = v;
      y_min_cur = y_max_cur - Y_SPAN;
      clamp_window_40();
    } else if (v < y_min_cur) {     // 低下界
      y_min_cur = v;
      y_max_cur = y_min_cur + Y_SPAN;
      clamp_window_40();
    }
  };

  // y 映射：严格夹紧在绘图区
  auto map_y = [&](float v)->int{
    if (isnan(v)) v = y_min_cur;
    float t = (v - y_min_cur) / (y_max_cur - y_min_cur);
    if (t < 0) t = 0; if (t > 1) t = 1;
    int y = plot_y + plot_h - 1 - (int)roundf(t * (plot_h - 1));
    if (y < plot_y) y = plot_y;
    if (y > plot_y + plot_h - 1) y = plot_y + plot_h - 1;
    return y;
  };

  // 折线图绘制（延迟1秒描画上一段；无网格）
  auto draw_plot = [&](float phase01){
    // 清底（严格在区域内）
    display->fillRect(plot_x, plot_y, plot_w, plot_h, TFT_BLACK);
    if (plot.len <= 1) return;

    // x 坐标：从左到右铺满，确保不越界
    int n = plot.len;
    int left  = plot_x;
    int right = plot_x + plot_w - 1;
    int denom = (n > 1) ? (n - 1) : 1;
    float step = (float)(right - left) / (float)denom;

    const uint16_t linecol = Disbuff->color565(220, 30, 60);

    // 画前 n-2 段
    for (int i = 1; i < n - 1; ++i) {
      int x0 = left + (int)lroundf((i - 1) * step);
      int x1 = left + (int)lroundf( i      * step);
      if (x0 < left)  x0 = left;  if (x0 > right) x0 = right;
      if (x1 < left)  x1 = left;  if (x1 > right) x1 = right;
      int y0 = map_y(plot.at(i - 1));
      int y1 = map_y(plot.at(i));
      drawThickLine2(x0, y0, x1, y1, linecol);
    }

    // 最后一段（n-2 -> n-1）按 phase01 截断
    if (n >= 2 && phase01 > 0.0f) {
      int i  = n - 1;
      int x0 = left + (int)lroundf((i - 1) * step);
      int x1 = left + (int)lroundf( i      * step);
      if (x0 < left)  x0 = left;  if (x0 > right) x0 = right;
      if (x1 < left)  x1 = left;  if (x1 > right) x1 = right;

      int y0 = map_y(plot.at(i - 1));
      int y1 = map_y(plot.at(i));

      int xe = x0 + (int)lroundf((x1 - x0) * phase01);
      int ye = y0 + (int)lroundf((y1 - y0) * phase01);
      if (xe < left) xe = left; if (xe > right) xe = right;
      drawThickLine2(x0, y0, xe, ye, linecol);
    }
  };

  // —— 主循环：50ms 刷新；1秒聚合入图 —— //
  uint32_t last_ui_ms = 0;
  while (!checkNext()) {
    uint32_t now = millis();

    // 1) 1秒聚合“瞬时HR”
    float hr_inst = NAN;
    if (robust_hr_from_ibis(&hr_inst) && valid_hr(hr_inst)) {
      sec_sum += hr_inst;
      sec_n   += 1;
    }

    static float     last_pushed     = NAN;
    static bool      have_phase      = false;
    static uint32_t  phase_start_ms  = 0;

    if (now - sec_start_ms >= 1000) {
      float sample = (sec_n > 0) ? (sec_sum / sec_n)
                                 : (isnan(last_pushed) ? (valid_hr(hr_show)? hr_show : 70.0f) : last_pushed);
      plot.push(sample);
      last_pushed = sample;

      // ★ 越界就整体平移固定40宽度窗口
      shift_window_on_breach(sample);

      // 开始“延迟1秒绘制上一段”的相位
      phase_start_ms = now;
      have_phase     = true;

      // reset 聚合器
      sec_start_ms = now;
      sec_sum = 0.0f; sec_n = 0;
    }

    // 2) 50ms 刷新 UI
    if (now - last_ui_ms >= 50) {
      last_ui_ms = now;

      // 上半区清屏
      display->fillRect(0, header_h, W, top_h, TFT_BLACK);

      // 心形：红色，未就绪灰
      uint16_t heart_col = valid_hr(hr_show) ? Disbuff->color565(220, 30, 60)
                                             : Disbuff->color565(80, 80, 80);
      draw_heart(heart_cx, heart_cy, heart_size, heart_col);

      // 文案与数字
      display->setTextColor(TFT_WHITE);
      display->setTextSize(1);
      display->setCursor(text_x, text_y - 10);
      display->print("Avg HR");
      display->setTextSize(2);
      display->setCursor(text_x, text_y + 6);
      if (valid_hr(hr_show)) {
        display->printf("%4.0f bpm", (float)hr_show);
      } else {
        display->print("-- bpm");
      }

      // 折线“上一段”的相位 0..1
      float phase01 = 0.0f;
      if (have_phase) {
        uint32_t dt = now - phase_start_ms;
        if (dt >= 1000) { phase01 = 1.0f; have_phase = false; }
        else            { phase01 = dt / 1000.0f; }
      }

      draw_plot(phase01);
      displayUpdate();
    }

    vTaskDelay(pdMS_TO_TICKS(5));
  }
}

} // namespace TEST
