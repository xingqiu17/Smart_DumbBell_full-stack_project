#pragma once
#include <stdint.h>
#include <math.h>

#pragma pack(push,1)
struct WatchImuBin {
  uint32_t magic;  // 'WIMU' = 0x57494D55
  uint16_t seq;
  uint8_t  side;
  int16_t  wx_q, wy_q, wz_q;
  uint32_t t_ms;
};
#pragma pack(pop)

// 起不同名，避免和别处冲突
static inline int16_t wudp_qf(float w) { return (int16_t)lrintf(w * 1000.0f); }
static inline float   wudp_deq(int16_t q){ return q / 1000.0f; }
