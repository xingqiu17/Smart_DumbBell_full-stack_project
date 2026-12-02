#include "watch_udp.h"
#include <ESPmDNS.h>
#include <WiFi.h>
#include <lwip/sockets.h>
#include "watch_udp_proto.h"

// 发送开关（默认关闭，等哑铃“start”再开）
static volatile bool     s_enabled = false;
static volatile uint8_t  s_side    = 1;     // 1=右, 2=左
// === 发送目标与开关（全局静态，供两个任务共用）===
#include <lwip/inet.h>   // 为了 inet_ntoa()
static int                s_sock   = -1;
static struct sockaddr_in s_dst    = {};  // 发送目标（哑铃IP:33999）
static bool               s_ready  = false;


#pragma pack(push,1)
struct WatchCtl {
  uint32_t magic;  // 'WCTL' = 0x5743544C
  uint8_t  cmd;    // 1=start, 0=stop
  uint8_t  side;   // 1/2
  uint8_t  ex;     // 可留作他用
  uint8_t  rsv;
};
#pragma pack(pop)

static void udp_ctl_task(void*){
  int sock = socket(AF_INET, SOCK_DGRAM, 0);
  configASSERT(sock >= 0);
  sockaddr_in addr{}; addr.sin_family=AF_INET; addr.sin_port=htons(33998);
  addr.sin_addr.s_addr = htonl(INADDR_ANY);
  bind(sock, (sockaddr*)&addr, sizeof(addr));

  uint8_t buf[64];
  for(;;){
    sockaddr_in src{}; socklen_t slen = sizeof(src);
    int n = recvfrom(sock, buf, sizeof(buf), 0, (sockaddr*)&src, &slen);
    if (n == (int)sizeof(WatchCtl)){
      auto* p = (const WatchCtl*)buf;
      if (p->magic == 0x5743544C){
        if (p->cmd == 1){
          s_side = p->side ? p->side : 1;
          // ★ 直接把对端（哑铃）的 IP 记录为发送目标
          s_dst.sin_family = AF_INET;
          s_dst.sin_port   = htons(33999);              // 数据端口
          s_dst.sin_addr   = src.sin_addr;              // 取广播包来源 IP
          s_ready = true;                                // ★ 有目标了
          s_enabled = true;                              // 开发
          Serial.printf("[UDP] start from %s, side=%u -> ready=1\n",
                        inet_ntoa(src.sin_addr), s_side);
        } else {
          s_enabled = false;                             // 停发
          Serial.println("[UDP] stop");
        }
      }
    }
  }
}

extern "C" void imu_read_gyro_rad(float* wx, float* wy, float* wz); // 由 test_imu.cpp 提供

namespace {

  bool mdns_find_dumbbell(String& ip_out) {
    if (!MDNS.begin("watch-udp")) return false;
    int n = MDNS.queryService("smartdumbbell","tcp");   // 你服务是 _smartdumbbell._tcp
    if (n <= 0) return false;
    String host = MDNS.hostname(0);           // 例如 smartdumbbell-EEFF
    IPAddress ip = MDNS.queryHost(host);      // 解析 A 记录
    if (!ip) return false;
    ip_out = ip.toString();
    return true;
  }

    void udp_tx_task(void*){
    WiFi.setSleep(false);
    s_sock = socket(AF_INET, SOCK_DGRAM, 0);
    configASSERT(s_sock >= 0);

    // ★ 等控制包把 s_dst 填好（或留作 mDNS 兜底）
    while (!s_ready) { vTaskDelay(pdMS_TO_TICKS(50)); }

    uint16_t seq = 0;
    TickType_t last = xTaskGetTickCount();

    for(;;){
        float wx=0, wy=0, wz=0;
        imu_read_gyro_rad(&wx,&wy,&wz);

        WatchImuBin pkt{};
        pkt.magic = 0x57494D55;
        pkt.seq   = seq++;
        pkt.side  = s_side;
        pkt.wx_q  = wudp_qf(wx);
        pkt.wy_q  = wudp_qf(wy);
        pkt.wz_q  = wudp_qf(wz);
        pkt.t_ms  = (uint32_t)(esp_timer_get_time()/1000);

        if (s_ready && s_enabled) {
        sendto(s_sock, &pkt, sizeof(pkt), 0, (sockaddr*)&s_dst, sizeof(s_dst));
        }
        vTaskDelayUntil(&last, pdMS_TO_TICKS(20)); // 50 Hz
    }
    }

}

namespace WATCH_UDP {
  void begin(){
    static bool once=false; if(once) return; once=true;
    xTaskCreatePinnedToCore(udp_tx_task, "udp_tx", 4096, nullptr, 1, nullptr, 0);
    xTaskCreatePinnedToCore(udp_ctl_task, "udp_ctl", 4096, nullptr, 1, nullptr, 0);  // ★ 新增
  }
  void set_side(uint8_t side){
    ::s_side = side ? side : 1;   // 注意这里加了作用域 ::s_side
  }
}
