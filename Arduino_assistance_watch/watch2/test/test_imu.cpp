/**
 * @file test_imu.cpp
 * @brief IMU 后台持续采样 + 页面显示
 */
#include "test.h"
#include <math.h>

namespace { ::TEST::TEST* g_test_self = nullptr; }

// ================== 3D 绘制辅助 ==================
typedef struct { double x,y,z; } point_3d_t;
typedef struct { point_3d_t start_point; point_3d_t end_point; } line_3d_t;
typedef struct { double x,y; } point_2d_t;

static double r_rand  = PI / 180.0;
static double r_alpha = 19.47 * PI / 180.0;
static double r_gamma = 20.7  * PI / 180.0;

static double sin_alpha = sin(19.47 * PI / 180.0);
static double cos_alpha = cos(19.47 * PI / 180.0);
static double sin_gamma = sin(20.7  * PI / 180.0);
static double cos_gamma = cos(20.7  * PI / 180.0);

static line_3d_t rect_edges[12] = {
    {{-1,-1, 1},{ 1,-1, 1}}, {{ 1,-1, 1},{ 1, 1, 1}},
    {{ 1, 1, 1},{-1, 1, 1}}, {{-1, 1, 1},{-1,-1, 1}},
    {{-1,-1, 1},{-1,-1,-1}}, {{ 1,-1, 1},{ 1,-1,-1}},
    {{ 1, 1, 1},{ 1, 1,-1}}, {{-1, 1, 1},{-1, 1,-1}},
    {{-1,-1,-1},{ 1,-1,-1}}, {{ 1,-1,-1},{ 1, 1,-1}},
    {{ 1, 1,-1},{-1, 1,-1}}, {{-1, 1,-1},{-1,-1,-1}},
};

static bool point3Dto2D(const point_3d_t* s, point_2d_t* p) {
    p->x =  (s->x * cos_gamma) - (s->y * sin_gamma);
    p->y = -(s->x * sin_gamma * sin_alpha)
           -(s->y * cos_gamma * sin_alpha)
           +(s->z * cos_alpha);
    return true;
}
static bool point2DToDisPoint(const point_2d_t* p, uint8_t* x, uint8_t* y) {
    *x = (uint8_t)(p->x + 120);
    *y = (uint8_t)(67 - p->y);
    return true;
}
static bool printLine3D(LGFX_Sprite* disp, const line_3d_t* line, uint32_t color) {
    uint8_t sx, sy, ex, ey;
    point_2d_t p;
    point3Dto2D(&line->start_point, &p); point2DToDisPoint(&p, &sx, &sy);
    point3Dto2D(&line->end_point,   &p); point2DToDisPoint(&p, &ex, &ey);
    disp->drawLine(sx, sy, ex, ey, (int)color);
    return true;
}
static void RotatePoint(point_3d_t* p, double x, double y, double z) {
    if (x != 0) { double ny = p->y * cos(x*r_rand) - p->z * sin(x*r_rand);
                  double nz = p->y * sin(x*r_rand) + p->z * cos(x*r_rand);
                  p->y = ny; p->z = nz; }
    if (y != 0) { double nx = p->z * sin(y*r_rand) + p->x * cos(y*r_rand);
                  double nz = p->z * cos(y*r_rand) - p->x * sin(y*r_rand);
                  p->x = nx; p->z = nz; }
    if (z != 0) { double nx = p->x * cos(z*r_rand) - p->y * sin(z*r_rand);
                  double ny = p->x * sin(z*r_rand) + p->y * cos(z*r_rand);
                  p->x = nx; p->y = ny; }
}
static void RotatePoint(const point_3d_t* p, point_3d_t* out, double x, double y, double z) {
    *out = *p; RotatePoint(out, x, y, z);
}

// ================== 后台采样（全局共享） ==================
namespace {
  // 后台任务句柄
  TaskHandle_t s_imu_task = nullptr;

  // 后台最新值（供页面读取）
  volatile float  g_accX = 0, g_accY = 0, g_accZ = 0;
  volatile double g_theta = 0.0, g_phi = 0.0;   // 已做平滑（°）

  // 平滑系数
  constexpr double ALPHA = 0.20;                // 指数平滑
  // 采样周期
  constexpr uint32_t IMU_PERIOD_MS = 10;        // 100Hz

  // ★ 后台任务：接收 this 指针，用公开方法读取加速度，避免访问私有成员
  void ImuTask(void* arg) {
    ::TEST::TEST* self = static_cast<::TEST::TEST*>(arg);
    if (!self) { vTaskDelete(nullptr); return; }

    float ax = 0, ay = 0, az = 0;
    double theta = 0, phi = 0;

    for(;;) {
      self->imu_read_accel(&ax, &ay, &az);

      // 基于加速度的粗略姿态（与原页面一致）
      double t_raw = theta, p_raw = phi;
      if (ax < 1.0f && ax > -1.0f) t_raw = asin(-ax) * 57.295;   // deg
      if (az != 0.0f)              p_raw = atan(ay / az) * 57.295;

      // 指数平滑
      theta = ALPHA * t_raw + (1.0 - ALPHA) * theta;
      phi   = ALPHA * p_raw + (1.0 - ALPHA) * phi;

      // 推送到共享变量
      g_accX = ax; g_accY = ay; g_accZ = az;
      g_theta = theta; g_phi = phi;

      vTaskDelay(pdMS_TO_TICKS(IMU_PERIOD_MS));
    }
  }
} // anonymous

namespace TEST {

void TEST::imu_init() {
  // 初始化传感器
  imu.Init();
  // 创建后台任务（把 this 传进去）
  if (!s_imu_task) {
    xTaskCreatePinnedToCore(ImuTask, "ImuTask", 4096, this, 1, &s_imu_task, 0);
  }
  g_test_self = this;
}

 // 新增一个公开成员函数：读取陀螺（rad/s）
  void TEST::imu_read_gyro_rad(float* wx, float* wy, float* wz) {
    float gx=0, gy=0, gz=0;                     // 单位：°/s（你的 IMU 驱动通常如此）
    imu.getGyroData(&gx,&gy,&gz);
    const float DEG2RAD = 0.017453292519943295f;
    if(wx) *wx = gx*DEG2RAD; if(wy) *wy = gy*DEG2RAD; if(wz) *wz = gz*DEG2RAD;
  }

// 公共转发：供任务读加速度，内部访问私有成员 imu
void TEST::imu_read_accel(float* ax, float* ay, float* az) {
  imu.getAccelData(ax, ay, az);
}

void TEST::imu_test() {
  printf("imu test\n");

  // 预生成缩放后的立方体边
  line_3d_t rect_src[12];
  for (int n=0; n<12; ++n) {
    rect_src[n].start_point.x = rect_edges[n].start_point.x * 30;
    rect_src[n].start_point.y = rect_edges[n].start_point.y * 30;
    rect_src[n].start_point.z = rect_edges[n].start_point.z * 30;
    rect_src[n].end_point.x   = rect_edges[n].end_point.x   * 30;
    rect_src[n].end_point.y   = rect_edges[n].end_point.y   * 30;
    rect_src[n].end_point.z   = rect_edges[n].end_point.z   * 30;
  }

  // 用后台的姿态角来画
  while (1) {
    serial_command_poll();

    // 把后台共享值快照出来，避免读到不一致
    float  accX = g_accX, accY = g_accY, accZ = g_accZ;
    double theta = g_theta, phi = g_phi;

    display->fillScreen(TFT_BLACK);
    display->setTextColor(TFT_WHITE, TFT_BLACK);

    if (is_test_mode) {
      display->setFont(&fonts::efontCN_24);
      display->setTextSize(1);
      display->setCursor(0, 10);
      display->setTextColor(TFT_YELLOW, TFT_BLACK);
      display->printf(" % 0.1f\n", accX);
      display->printf(" % 0.1f\n", accY);
      display->printf(" % 0.1f\n   ^\n 确保数值稳定\n", accZ);
    } else {
      display->setFont(&fonts::Font0);
      Disbuff->fillRect(0, 0, 240, 135, TFT_BLACK);
      Disbuff->setTextSize(1);
      Disbuff->setCursor(10, 115); Disbuff->printf("%.2f", theta);
      Disbuff->setCursor(10, 125); Disbuff->printf("%.2f", phi);
    }

    // 依据 theta/phi 画 3D 盒子与坐标轴
    line_3d_t x = {{0,0,0},{0,0,0}};
    line_3d_t y = {{0,0,0},{0,0,0}};
    line_3d_t z = {{0,0,0},{0,0,60}};

    RotatePoint(&z.end_point, theta, phi, 0);
    RotatePoint(&z.end_point, &x.end_point, -90, 0, 0);
    RotatePoint(&z.end_point, &y.end_point,   0, 90, 0);

    line_3d_t rect_dis;
    for (int n=0; n<12; ++n) {
      RotatePoint(&rect_src[n].start_point, &rect_dis.start_point, theta, phi, 0);
      RotatePoint(&rect_src[n].end_point,   &rect_dis.end_point,   theta, phi, 0);
      printLine3D(Disbuff, &rect_dis, TFT_WHITE);
    }
    printLine3D(Disbuff, &x, TFT_RED);
    printLine3D(Disbuff, &y, TFT_GREEN);
    printLine3D(Disbuff, &z, TFT_BLUE);

    displayUpdate();

    delay(20);

    checkReboot();
    if (checkNext()) {
      printf("quit imu test\n");
      break;
    }
  }
}

} // namespace TEST


// 提供无类外部接口，供 UDP 模块调用
extern "C" void imu_read_gyro_rad(float* wx, float* wy, float* wz){
  if (g_test_self) g_test_self->imu_read_gyro_rad(wx,wy,wz);
  else { if(wx)*wx=0; if(wy)*wy=0; if(wz)*wz=0; }
}