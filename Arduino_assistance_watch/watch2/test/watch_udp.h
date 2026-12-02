#pragma once
#include <stdint.h>

namespace WATCH_UDP {
  void begin();                // 启动 UDP 发送后台
  void set_side(uint8_t side); // 可选：1=右,2=左（默认1）
}
