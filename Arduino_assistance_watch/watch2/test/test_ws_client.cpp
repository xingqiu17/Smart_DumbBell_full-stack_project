// test_ws_client.cpp
#include <ESPmDNS.h>
#include <WebSocketsClient.h>
#include "test.h"
#include <freertos/FreeRTOS.h>
#include <freertos/queue.h>

namespace WATCH_WS {

  static WebSocketsClient ws;
  static String   g_host;
  static uint16_t g_port = 8080;

  static bool     mdns_ok     = false;
  static uint32_t last_try_ms = 0;
  static uint32_t attempt_no  = 0;

  // ★ 发送队列（跨任务安全）
  static QueueHandle_t s_txq = nullptr;
  static constexpr size_t TXQ_LEN = 16;     // 可按需调大
  static constexpr size_t MAX_JSON = 160;   // 单条消息最大长度

  // mDNS 查询 smartdumbbell._tcp，并把主机名解析为 IP 放到 g_host
  static bool find_dumbbell() {
    if (!mdns_ok) {
      if (!MDNS.begin("watch-hr")) {
        Serial.println("[WS] mDNS start failed");
        return false;
      }
      mdns_ok = true;
      Serial.println("[WS] mDNS started as watch-hr.local");
    }

    int n = MDNS.queryService("smartdumbbell", "tcp");  // 服务名/协议不要下划线
    if (n <= 0) {
      Serial.println("[WS] mDNS: no smartdumbbell._tcp found");
      return false;
    }

    String hostName = MDNS.hostname(0);  // 例如 "smartdumbbell-EEFF"
    g_port = MDNS.port(0);

    if (hostName.length()) {
      // 有些 core 没有 MDNS.IP()；用 queryHost 把主机名解析成 IP
      IPAddress ip = MDNS.queryHost(hostName);      // 传不带 .local
      if (ip && (uint32_t)ip != 0) {
        g_host = ip.toString();                     // 用 IP 直连更稳
        Serial.printf("[WS] mDNS found: %s.local:%u  -> %s:%u\n",
                      hostName.c_str(), g_port, g_host.c_str(), g_port);
        return true;
      } else {
        // 解析失败就退而求其次：直接用主机名（部分环境可解析 .local）
        g_host = hostName + ".local";
        Serial.printf("[WS] mDNS found (no A record): use hostname %s:%u\n",
                      g_host.c_str(), g_port);
        return true;
      }
    }

    Serial.println("[WS] mDNS: hostname empty");
    return false;
  }

  static void on_event(WStype_t type, uint8_t* payload, size_t len) {
    switch (type) {
      case WStype_CONNECTED:
        Serial.printf("[WS] CONNECTED to %s:%u  (attempt #%lu)\n",
                      g_host.c_str(), g_port, (unsigned long)attempt_no);
        ws.sendTXT("{\"event\":\"device_connected\",\"role\":\"watch\"}");
        break;
      case WStype_DISCONNECTED:
        Serial.println("[WS] DISCONNECTED -> will retry");
        break;
      case WStype_TEXT:
        Serial.printf("[WS] RX: %.*s\n", (int)len, (char*)payload);
        break;
      case WStype_ERROR:
        Serial.printf("[WS] ERROR (%u bytes)\n", (unsigned)len);
        break;
      default: break;
    }
  }

  // ★ 从队列取出并真正发送（只在本任务里调用）
  static void drain_txq_if_connected() {
    if (!ws.isConnected() || s_txq == nullptr) return;

    char buf[MAX_JSON];
    // 一次尽量多发，避免积压
    for (;;) {
      if (xQueueReceive(s_txq, &buf[0], 0) != pdTRUE) break;
      ws.sendTXT(buf);
      Serial.printf("[WS] TX: %s\n", buf);
    }
  }

  static void ws_loop_task(void*) {
    ws.onEvent(on_event);
    ws.setReconnectInterval(3000);
    ws.enableHeartbeat(15000, 3000, 2);

    for (;;) {
      if (WiFi.status() != WL_CONNECTED) {
        vTaskDelay(pdMS_TO_TICKS(500));
        ws.loop();
        continue;
      }

      if (!ws.isConnected()) {
        uint32_t now = millis();
        if (now - last_try_ms >= 5000) {
          last_try_ms = now;
          attempt_no++;

          if (g_host.isEmpty()) {
            bool ok = find_dumbbell();
            if (!ok) {
              Serial.printf("[WS] attempt #%lu: mDNS not found, retry in 5s\n",
                            (unsigned long)attempt_no);
            }
          }

          if (!g_host.isEmpty()) {
            Serial.printf("[WS] attempt #%lu: ws://%s:%u/ws\n",
                          (unsigned long)attempt_no, g_host.c_str(), g_port);
            ws.begin(g_host.c_str(), g_port, "/ws");   // ← 路径尽量纯净
            // ws.setExtraHeaders("X-Client: watch\r\n"); // 若需带身份，可加自定义头
          }
        }
      }

      ws.loop();
      // ★ 统一在这里把排队的 JSON 发出去
      drain_txq_if_connected();

      vTaskDelay(pdMS_TO_TICKS(20));
    }
  }

  void ws_client_begin_background() {
    if (!s_txq) s_txq = xQueueCreate(TXQ_LEN, MAX_JSON);
    xTaskCreatePinnedToCore(ws_loop_task, "ws_loop", 4096, nullptr, 1, nullptr, 0);
    Serial.println("[WS] background task started");
  }

  // ★ 跨任务安全的发送接口：只入队，不直接触摸 ws
  void send_json(const char* json) {
    if (!s_txq) return;
    char buf[MAX_JSON];
    size_t n = strlcpy(buf, json, sizeof(buf));
    if (n >= sizeof(buf)) {
      Serial.println("[WS] send_json: payload too long, dropped");
      return;
    }
    if (xQueueSend(s_txq, buf, 0) != pdTRUE) {
      Serial.println("[WS] send_json: tx queue full, dropped");
    }
  }
  void send_json(const String& json) {
    send_json(json.c_str());
  }

} // namespace WATCH_WS