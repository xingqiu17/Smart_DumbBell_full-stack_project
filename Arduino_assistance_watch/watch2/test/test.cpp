/**
 * @file test.cpp
 * @brief 上电：初始化硬件 + 启动后台任务（WiFi/Heart/IMU/WS）。页面仅用于显示。
 */
#include "test.h"
#include "watch_udp.h"
#include "watch_udp_proto.h"

extern void max30100_force_config();          // from test_heart.cpp
void     i2c_scan_wire1_once();
void     i2c_scan_wire_once();
void     serial_command_poll();
uint8_t  w_read8(uint8_t addr, uint8_t reg);
bool     w_write8(uint8_t addr, uint8_t reg, uint8_t val);

// —— 后台任务启动函数（在各自 cpp 内实现，这里前置声明即可）——
namespace TEST {
  void wifi_begin_background();     // 固定 SSID/PASS 自动连接 + 自恢复
  void heart_begin_background();    // 心率/血氧采样与稳健滤波（持续运行）
}

// —— WebSocket 客户端后台（在 test_ws_client.cpp 里实现）——
namespace WATCH_WS {
  void ws_client_begin_background(); // mDNS 发现 + 每 5 秒自动重连 + 串口日志
}

namespace TEST
{
    void TEST::hardware_init()
    {
        /* Hold pwr pin */
        gpio_reset_pin((gpio_num_t)POWER_HOLD_PIN);
        pinMode(POWER_HOLD_PIN, OUTPUT);
        digitalWrite(POWER_HOLD_PIN, HIGH);

        // I2C：主板器件 on Wire1(21/22)，心率 on Wire(32/33)
        Wire1.begin(I2C_SDA_PIN, I2C_SCL_PIN);
        Wire.begin(HEART_SDA_PIN, HEART_SCL_PIN);
    }

    void TEST::power_off()
    {
        rtc_init();
        display->fillScreen(TFT_BLACK);
        displayUpdate();

        while ((!btnPWR.read())) {
            delay(100);
        }
        delay(200);

        printf("power off\n");
        digitalWrite(POWER_HOLD_PIN, 0);
        delay(10000);
        while (1) { delay(1000); }
    }

    void TEST::setup()
    {
        hardware_init();

        Serial.begin(115200);
        delay(50);
        Serial.println("\n[BOOT] init...");

        key_init();
        lcd_init();

        // 传感器本体初始化（一次性）
        rtc_init();
        imu_init();
        heart_init();               // 会强制写寄存器 → begin → 再强制一次

        // —— 启动后台任务（真正让它们“常驻后台跑”）——
        Serial.println("[NET] WiFi background connect begin");
        wifi_begin_background();    // 固定 SSID/PASS 自动连接

        Serial.println("[HR ] Heart background begin");
        heart_begin_background();   // 持续 g_pox.update() + 稳健滤波

        // ★ 新增：启动 WebSocket 客户端后台（mDNS 发现 + 5s 重试 + 串口日志）
        Serial.println("[WS ] WebSocket client background begin");
        WATCH_WS::ws_client_begin_background();
        WATCH_UDP::begin();                         // ★★ 新增：UDP IMU 发送  

        // 启动画面
        ColorBar();
    }

    void TEST::loop()
    {
        // 串口命令（i2c 扫描/寄存器查看/读原始等）
        serial_command_poll();

        // 👉 页面只是显示后台的“当前值”，不再驱动采样
        imu_test();
        rtc_test();
        // WiFi/WS 在后台自动运行，无需进入专门页面
        heart_test();

        display->setFont(&fonts::Font0);
        display->setTextSize(1);
        displayUpdate();
    }
} // namespace TEST


// ===== I2C 扫描 & 串口命令（Wire1=21/22；Wire=32/33）=====
void i2c_scan_wire1_once() {
  Serial.println("\n[I2C scan on Wire1] Press '1' to rescan");
  uint8_t found = 0;
  for (uint8_t addr = 1; addr < 127; ++addr) {
    Wire1.beginTransmission(addr);
    if (Wire1.endTransmission() == 0) {
      Serial.printf("  - Found 0x%02X", addr);
      if (addr == 0x68) Serial.print("  (MPU6886)");
      if (addr == 0x51) Serial.print("  (BM8563 RTC)");
      if (addr == 0x57) Serial.print("  (MAX30100)");
      Serial.println();
      found++; delay(2);
    }
  }
  if (!found) Serial.println("  (no device found)");
}

void i2c_scan_wire_once() {    // 扫描 Wire(32/33)
  Serial.println("\n[I2C scan on Wire]");
  uint8_t found = 0;
  for (uint8_t addr = 1; addr < 127; ++addr) {
    Wire.beginTransmission(addr);
    if (Wire.endTransmission() == 0) {
      Serial.printf("  - Found 0x%02X", addr);
      if (addr == 0x57) Serial.print("  (MAX30100)");
      Serial.println();
      found++; delay(2);
    }
  }
  if (!found) Serial.println("  (no device found on Wire)");
  Serial.println("[OK] 发送 1=Wire1(21/22), 2=Wire(32/33)");
}

static uint8_t i2c_read8_wire(uint8_t addr, uint8_t reg) {
  Wire.beginTransmission(addr);
  Wire.write(reg);
  if (Wire.endTransmission(false) != 0) return 0xFF;
  Wire.requestFrom(addr, (uint8_t)1);
  if (Wire.available()) return Wire.read();
  return 0xFF;
}

// --- 低层 I2C 工具：8位读写（Wire=32/33） ---
uint8_t w_read8(uint8_t addr, uint8_t reg) {
  Wire.beginTransmission(addr);
  Wire.write(reg);
  if (Wire.endTransmission(false) != 0) return 0xFF;
  Wire.requestFrom(addr, (uint8_t)1);
  return Wire.available() ? Wire.read() : 0xFF;
}

bool w_write8(uint8_t addr, uint8_t reg, uint8_t val) {
  Wire.beginTransmission(addr);
  Wire.write(reg);
  Wire.write(val);
  return Wire.endTransmission() == 0;
}

// --- 调试命令（可选保留） ---
static void cmd_heart_regs() {
  uint8_t part = w_read8(0x57, 0xFF);
  uint8_t rev  = w_read8(0x57, 0xFE);
  uint8_t mode = w_read8(0x57, 0x06);
  uint8_t spo2 = w_read8(0x57, 0x07);
  uint8_t ir   = w_read8(0x57, 0x09);
  uint8_t red  = w_read8(0x57, 0x0A);
  uint8_t wr   = w_read8(0x57, 0x02);
  uint8_t ovf  = w_read8(0x57, 0x03);
  uint8_t rd   = w_read8(0x57, 0x04);
  Serial.printf("[REG] Part=0x%02X Rev=0x%02X\n", part, rev);
  Serial.printf("[REG] MODE(0x06)=0x%02X\n", mode);
  Serial.printf("[REG] SPO2(0x07)=0x%02X\n", spo2);
  Serial.printf("[REG] IR (0x09)=0x%02X, RED(0x0A)=0x%02X\n", ir, red);
  Serial.printf("[REG] FIFO wr=%u ovf=%u rd=%u\n", wr, ovf, rd);
}

static void cmd_heart_force() {
  max30100_force_config();
  Serial.println("[FORCE] Config written.");
  cmd_heart_regs();
}

static void cmd_heart_raw3s() {
  Serial.println("[RAW] Reading ~3s (RED, IR) from FIFO 0x05]...");
  w_write8(0x57, 0x02, 0x00);
  w_write8(0x57, 0x03, 0x00);
  w_write8(0x57, 0x04, 0x00);
  uint32_t t0 = millis(), n = 0;
  while (millis() - t0 < 3000) {
    Wire.beginTransmission(0x57);
    Wire.write(0x05);
    if (Wire.endTransmission(false) == 0) {
      Wire.requestFrom((uint8_t)0x57, (uint8_t)4);
      if (Wire.available() == 4) {
        uint16_t red = (Wire.read() << 8) | Wire.read();
        uint16_t ir  = (Wire.read()  << 8) | Wire.read();
        Serial.printf(" RED=%5u  IR=%5u\n", red, ir);
        n++;
      }
    }
    delay(8);
  }
  Serial.printf("[RAW] %lu samples\n", (unsigned long)n);
}

void serial_command_poll() {
  static String line;
  while (Serial.available() > 0) {
    char c = (char)Serial.read();
    if (c == '\r') continue;
    if (c == '\n') {
      line.trim();
      if (line.length()) {
        if (line == "1" || line.equalsIgnoreCase("scan1")) i2c_scan_wire1_once();
        else if (line == "2" || line.equalsIgnoreCase("scan2")) i2c_scan_wire_once();
        else if (line.equalsIgnoreCase("regs"))  { cmd_heart_regs(); }
        else if (line.equalsIgnoreCase("force")) { cmd_heart_force(); }
        else if (line.equalsIgnoreCase("raw"))   { cmd_heart_raw3s(); }
        else Serial.println("[HINT] 发送 1=Wire1(21/22), 2=Wire(32/33)");
      }
      line = "";
    } else line += c;
  }
}
