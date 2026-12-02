# 辅助腕表固件

M5StickC Plus2 通过板载 MPU6886 测量手腕角速度，通过外接 MAX30100 测量心率，在本地显示数据并向[哑铃主机](../Espidf_v5_4_1_smart_dumbbell_hardware/readme.md)发送训练所需的数据。当前训练链路使用心率值（bpm）。

## 硬件与接线

| 设备 | 固件使用的接口 |
| --- | --- |
| M5StickC Plus2 板载 MPU6886 和 BM8563 | `Wire1`，SDA GPIO21、SCL GPIO22 |
| 外接 MAX30100 | `Wire`，SDA GPIO32、SCL GPIO33，I²C 地址 `0x57` |

引脚定义见 [test.h](watch2/test/test.h)。

## 编译与烧录

1. 在 Arduino IDE 中安装支持 ESP32 的开发板包，选择 M5StickC Plus2 对应的 ESP32 板型，确认 USB 串口可选。
2. 把仓库 [libraries](libraries/) 内的 `M5GFX`、`Button`、`mpu6886`、`rtc`、`arduinoFFT`、`MAX30100lib` 和 `WebSockets` 目录复制到 Arduino IDE 设置的草图簿目录（Sketchbook location）下的 `libraries` 中。Wi-Fi、BLE 和 mDNS 由开发板包提供。
3. 在 `watch2/` 下创建 `wifi_local.h`，填入哑铃所在局域网的 SSID 和密码。该文件由 Git 忽略。省略此文件或将 SSID 留空时，腕表运行本地界面并跳过 Wi-Fi 连接。

   ```cpp
   #define WATCH_WIFI_SSID "your-network"
   #define WATCH_WIFI_PASSWORD "your-password"
   ```

4. 打开 [watch2.ino](watch2/watch2.ino)，选择串口后验证并上传。串口监视器设为 `115200` baud。若编译器报告应用超出分区大小，可在板卡菜单中选用大应用分区。原演示的 [platformio.ini](watch2/platformio.ini) 保留了 `m5stick-c` 和 `huge_app.csv` 配置，使用 PlatformIO 时还需配置本工程的源码和本地库路径。

## 与哑铃联调

1. 将主机和腕表接入同一局域网。腕表通过 mDNS 查找 `_smartdumbbell._tcp`，连接主机 TCP `8080` 的 `/ws`。串口出现 `[WS] CONNECTED` 后，可观察 `hr` 事件是否发出。
2. 开始 App 中的「哑铃三头弯举臂屈伸」（固件动作 `EX_3QS`）。主机向腕表的 UDP `33998` 发送 `WCTL` 启停指令。腕表串口出现 `[UDP] start` 后，向主机 UDP `33999` 以约 50 Hz 发送 `WIMU` 数据，内含序号、佩戴侧、三轴角速度和时间戳。

## 源码入口

| 路径 | 职责 |
| --- | --- |
| [main.cpp](watch2/main.cpp)、[unity_sources.cpp](watch2/unity_sources.cpp) | Arduino `setup`、`loop` 入口及参与编译的子目录源码 |
| [test.cpp](watch2/test/test.cpp)、[test_heart.cpp](watch2/test/test_heart.cpp)、[test_imu.cpp](watch2/test/test_imu.cpp) | 初始化、屏幕刷新、心率处理和角速度读取 |
| [test_wifi.cpp](watch2/test/test_wifi.cpp)、[test_ws_client.cpp](watch2/test/test_ws_client.cpp) | Wi-Fi 联网、发现主机和心率上报 |
| [watch_udp.cpp](watch2/test/watch_udp.cpp)、[watch_udp_proto.h](watch2/test/watch_udp_proto.h) | 角速度传输的启停控制和包格式 |

[上游演示说明](watch2/README.md) · [许可证](watch2/LICENSE)
