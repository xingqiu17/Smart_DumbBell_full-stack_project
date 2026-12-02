# 哑铃主机固件

本工程在小智 ESP32 固件基础上实现哑铃动作采集与计次、训练与组间休息、RFID 配重更新，并通过局域网与 Android App 和辅助腕表联动。使用 AtomS3R（ESP32-S3）搭配 Echo Base。工程入口位于 [smart-dumbbell](smart-dumbbell/)。

## 构建与烧录

在 ESP-IDF 5.4.1 命令行环境中，从本 README 所在目录运行下列命令。首次构建需要访问 ESP-IDF 组件和音频资源的下载地址。工程使用本地 `sdkconfig`，新克隆时需要生成配置。

```powershell
cd smart-dumbbell
idf.py set-target esp32s3
idf.py menuconfig
```

| 配置位置 | 设置 |
| --- | --- |
| `Xiaozhi Assistant → Board Type` | `AtomS3R + Echo Base` |
| `Serial flasher config → Flash size` | `8 MB` |
| `Component config → ESP PSRAM → SPI RAM config` | `Octal Mode PSRAM` |
| `Component config → HTTP Server` | 启用 WebSocket 支持（`CONFIG_HTTPD_WS_SUPPORT=y`，可在 `menuconfig` 中按 `/` 搜索配置名） |
| `Partition Table` | 选用自定义分区表 `partitions/v1/single_factory.csv`，与比赛工作区的本地烧录布局一致 |
| `Xiaozhi Assistant → Default OTA URL` | 填入[小智 AI 服务端](../smart_dumbbell_ai_server/readme.md)的 OTA 地址，例如 `http://<主机>:8003/xiaozhi/ota/` |
| `Xiaozhi Assistant → Training backend base URL` | 填入[训练业务后端](../JavaSpringboot_database_backend/readme.md)的根地址，例如 `http://<主机>:8080`，省略 `/api` 和末尾斜杠 |
| `Xiaozhi Assistant → IMU and scoring API base URL` | 填入兼容评分服务的根地址，省略末尾斜杠。服务需要鉴权时填写 `Scoring API bearer token (optional)` |

单应用分区用于串口烧录，设备仍会请求 OTA 接口获取语音连接配置。如需固件 OTA 升级，按[板卡说明](smart-dumbbell/main/boards/atoms3r-echo-base/README.md)选择带 OTA 槽位的分区表。

```powershell
idf.py build
idf.py -p COM5 flash monitor
```

将 `COM5` 换成实际设备串口。首次上电时，连接设备屏幕提示的 `Xiaozhi` 前缀热点，在浏览器打开屏幕显示的配网页。要让 App 和腕表发现设备，需将三者接入同一局域网。

## 硬件与联调

- 板载 BMI270/BMM150 提供运动采样。外接 MFRC522 走 I²C（SDA GPIO38、SCL GPIO39，地址 `0x28`），主机读取配重标签后可更新已绑定用户的器械重量。短按板载按键可切换 RFID 扫描状态。
- 主机发布 mDNS 服务 `_smartdumbbell._tcp`，并在 TCP `8080` 提供 `/ws`。[Android App](../Androidstudio_smart_dumbbell_app/readme.md)通过此连接配对、开始训练或跳过休息，并接收 `rep_data` 等反馈。[辅助腕表](../Arduino_assistance_watch/readme.md)通过同一入口发送心率，经 UDP `33998` 接收角速度采样指令，经 UDP `33999` 向主机回传角速度。
- 主机访问 Spring Boot 获取用户和训练计划，提交已完成训练的记录。动作评分调用外部 HTTP 接口 `POST /api/score/esp`，评分服务和模型需另行准备。
- 语音链路由 OTA 响应指定，App 与腕表的局域网 WebSocket 由主机固件直接提供。启用 MCP 后可通过小智语音工具查询计划、开始训练和跳过休息。

## 源码入口

| 路径 | 职责 |
| --- | --- |
| [main.cc](smart-dumbbell/main/main.cc)、[application.cc](smart-dumbbell/main/application.cc) | 启动、IMU 采样、动作计次和训练状态 |
| [atoms3r-echo-base](smart-dumbbell/main/boards/atoms3r-echo-base/)、[rfid_mfrc522_i2c.cc](smart-dumbbell/main/rfid_mfrc522_i2c.cc) | 板级驱动和 RFID 配重 |
| [websocket_srv.cc](smart-dumbbell/main/websocket_srv.cc) | App 与腕表的 WebSocket 入口 |
| [db_connect.cc](smart-dumbbell/main/db_connect.cc)、[post.cc](smart-dumbbell/main/post.cc) | 业务后端与评分接口 |
| [ota.cc](smart-dumbbell/main/ota.cc)、[protocols](smart-dumbbell/main/protocols/)、[mcp_server.cc](smart-dumbbell/main/mcp_server.cc) | 服务接入、语音协议和设备工具 |

[上游固件说明](smart-dumbbell/README.md) · [许可证](smart-dumbbell/LICENSE)
