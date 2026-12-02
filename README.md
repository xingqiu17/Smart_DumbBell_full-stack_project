# 智能哑铃训练系统

Android App 用于制定训练计划、查看实时反馈和回顾训练记录。AtomS3R 哑铃主机采集运动数据、计次并执行组间休息，M5StickC Plus2 腕表提供心率和手腕角速度。后端负责存储训练数据，外部评分服务和小智语音服务分别提供动作评分和语音交互。

## 项目组成

| 模块 | 工程入口 | 职责 |
| --- | --- | --- |
| [Android App](Androidstudio_smart_dumbbell_app/readme.md) | `Androidstudio_smart_dumbbell_app/dumb_app` | 用户资料、设备配对、训练计划、实时反馈、历史记录和报告 |
| [哑铃主机固件](Espidf_v5_4_1_smart_dumbbell_hardware/readme.md) | `Espidf_v5_4_1_smart_dumbbell_hardware/smart-dumbbell` | IMU 采集、动作计次、训练流程、RFID 配重和设备通信 |
| [辅助腕表固件](Arduino_assistance_watch/readme.md) | `Arduino_assistance_watch/watch2` | 采集心率和手腕角速度，发送给哑铃主机 |
| [训练业务后端](JavaSpringboot_database_backend/readme.md) | `JavaSpringboot_database_backend/smart-dumbbell-app-backend` | Spring Boot REST API，使用 MySQL 存储用户、计划和训练记录 |
| [小智 AI 服务端](smart_dumbbell_ai_server/readme.md) | `smart_dumbbell_ai_server/xiaozhi-esp32-server-main` | 设备接入、语音识别、对话生成、语音合成和设备工具调用 |

## 整体架构

下图依据比赛演示 H12 第 7 页的设备通信架构绘制，连接和数据流按仓库源码标注。第 8 页介绍了比赛中的 LightGBM 评分流程。

```mermaid
flowchart LR
    App["Android App"]
    Dumbbell["AtomS3R 哑铃主机"]
    Watch["M5StickC Plus2 腕表"]
    RFID["MFRC522 RFID 读卡器"]
    HR["MAX30100 心率传感器"]
    API["Spring Boot 训练业务后端"]
    DB[("MySQL")]
    Score["外部动作评分服务"]
    Voice["小智 AI 服务端"]
    Report["智谱报告接口"]

    App <-->|"局域网 WebSocket · 配对、训练指令和反馈"| Dumbbell
    Watch -->|"局域网 WebSocket · 心率"| Dumbbell
    Dumbbell -->|"UDP 33998 · 启停采样"| Watch
    Watch -->|"UDP 33999 · 手腕角速度"| Dumbbell
    RFID <-->|"I²C · 配重标签"| Dumbbell
    HR -->|"I²C · 采样数据"| Watch
    App <-->|"REST · 用户、计划和记录"| API
    Dumbbell <-->|"REST · 用户、计划和记录"| API
    API <--> DB
    Dumbbell <-->|"HTTP · 动作特征与评分"| Score
    App -->|"HTTP · 查询最近评分详情"| Score
    Dumbbell <-->|"OTA 接入配置 · WebSocket 或 MQTT + UDP"| Voice
    App -->|"HTTPS · 生成训练报告"| Report
```

1. **局域网发现与控制。** 哑铃主机发布 mDNS 服务 `_smartdumbbell._tcp`，App 和腕表发现主机后连接 `ws://<主机IP>:8080/ws`。App 下发配对信息和训练指令，主机回传心率、计次和动作评分等事件。腕表在收到 UDP 启动指令后，以约 50 Hz 向主机发送三轴角速度。
2. **动作评分。** 主机采集本机 IMU 数据，完成计次并向外部服务提交动作特征（`POST /api/score/esp`）。主机通过 `rep_data` 把单次结果发给 App，App 再用 `GET /api/last` 获取类别概率。仓库包含评分调用端，完整复现比赛评分需要另行部署兼容的服务和模型。
3. **业务数据。** App 创建训练计划，主机训练完毕后提交记录，并在有计划 ID 时标记计划完成。App 再从业务后端读取历史记录。App 和主机通过 Spring Boot REST API 访问业务数据，由后端读写 MySQL。
4. **语音与报告。** 哑铃主机从小智 OTA 接口获取语音连接配置。小智服务编排 ASR、LLM 和 TTS，并可经 MCP 调用固件中的训练工具。App 的训练报告则由 App 直接调用智谱接口生成。

## 联调顺序

1. 按[业务后端说明](JavaSpringboot_database_backend/readme.md)准备 MySQL 并启动 Spring Boot，记录手机和主机均可访问的后端地址。
2. 按[小智服务端说明](smart_dumbbell_ai_server/readme.md)配置并启动服务，取得设备 OTA URL。需要查看动作评分时，同时准备兼容的外部评分服务。
3. 按[哑铃主机说明](Espidf_v5_4_1_smart_dumbbell_hardware/readme.md)配置后端、OTA 和评分地址，构建并烧录固件。将主机接入允许 mDNS 和设备间通信的局域网。
4. 按[腕表说明](Arduino_assistance_watch/readme.md)设置同一网络的 Wi-Fi 并烧录。可通过腕表串口确认 WebSocket 已连接。
5. 按 [Android App 说明](Androidstudio_smart_dumbbell_app/readme.md)配置服务地址并安装 App。用同一局域网内的手机完成登录和配对，创建并执行训练计划。训练时检查计次、腕表心率和外部评分，完成后在 App 中查看历史记录。
