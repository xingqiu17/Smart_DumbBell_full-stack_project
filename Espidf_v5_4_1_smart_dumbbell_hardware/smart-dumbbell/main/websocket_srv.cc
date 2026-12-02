#include "esp_event.h"
#include "esp_http_server.h"
#include "esp_log.h"
#include <string>
#include <algorithm>
#include "application.h"
#include "mcp_server.h"
#include "remote_data_service.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include <cstdio>

static const char *TAG = "WS_SRV";
static httpd_handle_t server = NULL;
static int s_app_fd   = -1;   // 手机 App 连接
static int s_watch_fd = -1;   // 手表连接

// 全局或静态地创建一个 Settings 实例，用于读写 "pairing" namespace


static inline void clear_fd_for_req(httpd_req_t* req) {
    int fd = httpd_req_to_sockfd(req);
    if (fd == s_watch_fd) { s_watch_fd = -1; ESP_LOGI(TAG, "Watch fd cleared"); }
    if (fd == s_app_fd)   { s_app_fd   = -1; ESP_LOGI(TAG, "App   fd cleared"); }
}

// 简单的 query 参数解析：从 "/ws?token=XYZ" 中提取 token
static std::string parseQueryParam(const std::string &uri, const std::string &key) {
    auto pos = uri.find('?');
    if (pos == std::string::npos) return "";
    std::string qs = uri.substr(pos + 1);
    std::string prefix = key + "=";
    size_t start = qs.find(prefix);
    if (start == std::string::npos) return "";
    start += prefix.size();
    size_t end = qs.find('&', start);
    return qs.substr(start, end == std::string::npos ? std::string::npos : end - start);
}


esp_err_t send_to_fd(int fd, const char* json) {
    if (fd < 0 || !server) return ESP_FAIL;
    httpd_ws_frame_t frame{};
    frame.payload = (uint8_t*)json;
    frame.len     = strlen(json);
    frame.type    = HTTPD_WS_TYPE_TEXT;
    frame.final   = true;
    esp_err_t r = httpd_ws_send_frame_async(server, fd, &frame);
    if (r != ESP_OK) {
        if (fd == s_watch_fd) { s_watch_fd = -1; ESP_LOGW(TAG, "send->watch failed, fd cleared"); }
        if (fd == s_app_fd)   { s_app_fd   = -1; ESP_LOGW(TAG, "send->app   failed, fd cleared"); }
    }
    return r;
}

esp_err_t sendToApp(const char* json)   { return send_to_fd(s_app_fd,   json); }
esp_err_t sendToWatch(const char* json) { return send_to_fd(s_watch_fd, json); }

/* WebSocket 回调 */
static esp_err_t ws_handler(httpd_req_t *req)
{
    // —— 握手阶段 ——  
    if (req->method == HTTP_GET) {
        int fd = httpd_req_to_sockfd(req);
        ESP_LOGI(TAG, "Handshake done, fd=%d", fd);

        std::string role = parseQueryParam(req->uri, "client"); // "watch" or "app"/""
        if (role == "watch") {
            s_watch_fd = fd;  // 手表无需鉴权，直接登记
            sendToWatch(R"({"event":"device_connected","role":"watch"})");
            ESP_LOGI(TAG, "Watch connected, fd=%d", fd);
            return ESP_OK;
        }

        // 其余都当作 App：保留你原 token 流程
        s_app_fd = fd;
        auto& kv = Application::GetInstance().GetPairingSettings();
        std::string saved    = kv.GetString("pair_token", "");
        std::string incoming = parseQueryParam(req->uri, "token");
        if (incoming == saved && !saved.empty()) {
            ESP_LOGI(TAG, "Token matched — app connected");
            sendToApp(R"({"event":"connected"})");
            int uid = kv.GetInt("user_id", 0);
            if (uid > 0) {
                RemoteDataService::GetInstance().SetCurrentUserId(uid);
                McpServer::GetInstance().SetCurrentUserId(uid);
                char buf[128];
                snprintf(buf, sizeof(buf), R"({"event":"user_bound","userId":%d})", uid);
                sendToApp(buf);
            }
        } else {

            ESP_LOGI(TAG, "Trigger manual pairing (saved='%s', incoming='%s')",
                     saved.c_str(), incoming.c_str());
            sendToApp(R"({"event":"pair_request","device_id":"SMARTDB-EEFF"})");
            kv.SetString("pair_token", incoming);
        }
        return ESP_OK;
    }

    // —— 数据帧阶段 ——  
    httpd_ws_frame_t frame{};
    esp_err_t ret = httpd_ws_recv_frame(req, &frame, 0);
    if (ret != ESP_OK) { clear_fd_for_req(req); return ret; }  // A) 出错即清

    frame.payload = (uint8_t*)malloc(frame.len + 1);
    if (!frame.payload) { clear_fd_for_req(req); return ESP_ERR_NO_MEM; }
    ret = httpd_ws_recv_frame(req, &frame, frame.len);
    if (ret != ESP_OK) {
        free(frame.payload);
        clear_fd_for_req(req);                                     // A) 出错即清
        return ret;
    }
    frame.payload[frame.len] = 0;

    // B) 收到关闭帧：清 fd 并返回
    if (frame.type == HTTPD_WS_TYPE_CLOSE) {
        ESP_LOGI(TAG, "WS close frame");
        free(frame.payload);
        clear_fd_for_req(req);                                     // B) CLOSE 清
        return ESP_OK;
    }

    ESP_LOGI(TAG, "RX: %s", (char*)frame.payload);
    std::string msg((char*)frame.payload);

    if (msg.find("\"event\":\"pair_response\"") != std::string::npos) {
        // …
    } else if (msg.find("\"event\":\"setUser\"") != std::string::npos) {
        Application::GetInstance().handleStartTrainingJson((char*)frame.payload);
    } else if (msg.find("\"event\":\"start_training\"") != std::string::npos) {
        char *jsonCopy = strdup((char*)frame.payload);
        auto q = Application::GetJsonQueue();
        if (q) {
            if (xQueueSend(q, &jsonCopy, 0) != pdTRUE) { ESP_LOGW(TAG, "队列已满，丢弃"); free(jsonCopy); }
        } else {
            free(jsonCopy);
        }
    } else if (msg.find("\"event\":\"skip_rest\"") != std::string::npos ||
               msg.find("\"event\":\"exit_training\"") != std::string::npos) {
        Application::GetInstance().handleStartTrainingJson((char*)frame.payload);
    } else if (msg.find("\"event\":\"hr\"") != std::string::npos) {
        // 心率事件很轻量，直接转交 Application 解析/记录日志
        Application::GetInstance().handleStartTrainingJson((char*)frame.payload);
    } else {
        httpd_ws_frame_t resp{};
        resp.final   = true;
        resp.type    = HTTPD_WS_TYPE_TEXT;
        resp.len     = frame.len;
        resp.payload = frame.payload;
        httpd_ws_send_frame(req, &resp);
    }

    free(frame.payload);
    return ESP_OK;
}


/* 启动服务器 */
void websocket_server_start(void)
{
    httpd_config_t cfg = HTTPD_DEFAULT_CONFIG();
    cfg.server_port = 8080;                      
    httpd_start(&server, &cfg);

    httpd_uri_t ws_uri = {
      .uri         = "/ws",
      .method      = HTTP_GET,
      .handler     = ws_handler,
      .user_ctx    = NULL,
      .is_websocket= true
    };
    httpd_register_uri_handler(server, &ws_uri);

    ESP_LOGI(TAG, "WebSocket server started on :%d/ws", cfg.server_port);
}
