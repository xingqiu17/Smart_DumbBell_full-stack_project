/**
 * @file test_wifi.cpp
 * @brief 后台自动连接固定 Wi-Fi（无界面），掉线自动重连；串口输出状态
 */
#include "test.h"
#include <WiFi.h>

#if __has_include("../wifi_local.h")
#include "../wifi_local.h"
#else
#define WATCH_WIFI_SSID ""
#define WATCH_WIFI_PASSWORD ""
#endif

namespace TEST
{
    static TaskHandle_t s_wifi_task = nullptr;
    static bool         s_printed_ip = false;

    static void WiFiTask(void*){
      WiFi.mode(WIFI_STA);
      WiFi.disconnect(true, true);
      delay(200);

      for(;;){
        wl_status_t st = WiFi.status();

        if (st != WL_CONNECTED) {
          s_printed_ip = false;
          Serial.printf("[WiFi] Connecting to \"%s\" ...\n", WATCH_WIFI_SSID);
          WiFi.begin(WATCH_WIFI_SSID, WATCH_WIFI_PASSWORD);

          // 尝试 10 秒
          uint32_t t0 = millis();
          while (WiFi.status() != WL_CONNECTED && millis() - t0 < 10000) {
            delay(250);
          }
          if (WiFi.status() == WL_CONNECTED) {
            Serial.printf("[WiFi] Connected, IP=%s  RSSI=%d dBm\n",
                          WiFi.localIP().toString().c_str(), WiFi.RSSI());
            s_printed_ip = true;
          } else {
            Serial.println("[WiFi] Connect failed, retry in 3s...");
            delay(3000);
          }
        } else {
          // 已连上：每 5s 打一次心跳 / 如果还没打过 IP 就补打一条
          if (!s_printed_ip) {
            Serial.printf("[WiFi] Connected, IP=%s  RSSI=%d dBm\n",
                          WiFi.localIP().toString().c_str(), WiFi.RSSI());
            s_printed_ip = true;
          }
          delay(5000);
        }
      }
    }

    void wifi_begin_background()
    {
      if (WATCH_WIFI_SSID[0] == '\0') {
        Serial.println("[WiFi] Configure wifi_local.h to enable Wi-Fi");
        return;
      }
      if (!s_wifi_task) {
        xTaskCreatePinnedToCore(WiFiTask, "WiFiTask", 4096, nullptr, 1, &s_wifi_task, 0);
      }
    }
}
