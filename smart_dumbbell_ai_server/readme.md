# 智能哑铃小智语音服务

小智服务为[哑铃主设备](../Espidf_v5_4_1_smart_dumbbell_hardware/readme.md)提供语音识别、模型对话、语音合成和设备工具调用。哑铃会通过 MCP 同步空闲、训练和休息状态，并在训练中请求生成语音鼓励。

Python 服务位于 [main/xiaozhi-server](xiaozhi-esp32-server-main/main/xiaozhi-server/)。单模块部署即可联调哑铃语音。[Spring Boot 业务后端](../JavaSpringboot_database_backend/readme.md)负责训练数据，[Android App](../Androidstudio_smart_dumbbell_app/readme.md)通过自身的智谱配置生成训练报告。

## 从源码启动语音服务

1. 在本 README 所在目录打开终端。用 Conda 准备 Python 3.10、FFmpeg 和 libopus，并安装 Python 依赖。

   ```sh
   cd xiaozhi-esp32-server-main/main/xiaozhi-server
   conda create -n xiaozhi-esp32-server python=3.10 -y
   conda activate xiaozhi-esp32-server
   conda install -c conda-forge libopus ffmpeg -y
   python -m pip install -r requirements.txt
   ```

2. 默认语音识别使用 FunASR。按[单模块部署说明](xiaozhi-esp32-server-main/docs/Deployment.md)下载 SenseVoiceSmall 模型，将 `model.pt` 和模型的 `configuration.json` 放到 `models/SenseVoiceSmall/`。这两个文件需要在干净检出后补齐。如果更换 ASR，按 [config.yaml](xiaozhi-esp32-server-main/main/xiaozhi-server/config.yaml) 对应提供商的配置准备模型或凭据。

3. 在 Python 服务目录新建或编辑 `data/.config.yaml`。该文件是本地 YAML 映射，其配置覆盖 `config.yaml`。下面使用默认 LLM 和 TTS，填写你的智谱 API Key，并将示例主机名换成设备能访问的 IP 或域名。

   ```yaml
   server:
     websocket: "ws://voice.example.invalid:8000/xiaozhi/v1/"
   LLM:
     ChatGLMLLM:
       api_key: "YOUR_ZHIPU_API_KEY"
   ```

   如需复现比赛使用的豆包语音配置，保留 `server` 段，用下面的配置替换示例中的 `LLM` 段并填写凭据。按实际开通的模型和音色设置 `model_name` 和 `voice`。

   ```yaml
   selected_module:
     LLM: DoubaoLLM
     TTS: DoubaoTTS
   LLM:
     DoubaoLLM:
       api_key: "YOUR_DOUBAO_API_KEY"
   TTS:
     DoubaoTTS:
       appid: "YOUR_DOUBAO_APP_ID"
       access_token: "YOUR_DOUBAO_ACCESS_TOKEN"
   ```

4. 保持当前目录为 `main/xiaozhi-server/`，执行 `python app.py`。用浏览器访问 `http://<服务主机>:8003/xiaozhi/ota/`，确认返回的 WebSocket 地址可被设备访问。将固件的 OTA URL 设为该 HTTP 地址。也可打开 `test/test_page.html` 测试 WebSocket。

## 端口与部署方式

| 服务 | 默认入口 | 用途 |
| --- | --- | --- |
| Python 语音服务 | `ws://<主机>:8000/xiaozhi/v1/` | 设备语音流、对话和 MCP 消息。 |
| 单模块 OTA | `http://<主机>:8003/xiaozhi/ota/` | 将 WebSocket 地址下发给设备。 |
| 可选管理 API | `http://<主机>:8002/xiaozhi/` | 智控台管理，提供全模块方案的设备 OTA `/xiaozhi/ota/`。 |
| 可选管理界面 | `http://<主机>:8001/` | Vue 控制台源码开发入口。 |

- 使用容器时，仓库的 [docker-compose.yml](xiaozhi-esp32-server-main/main/xiaozhi-server/docker-compose.yml) 默认拉取上游预构建镜像。需要运行本仓库的训练逻辑时，从 [小智工程目录](xiaozhi-esp32-server-main/)用 `Dockerfile-server` 构建自己的镜像，替换 Compose 的镜像引用，再按[单模块部署说明](xiaozhi-esp32-server-main/docs/Deployment.md)运行。
- 需要智控台时，按[全模块部署说明](xiaozhi-esp32-server-main/docs/Deployment_all.md)配置 `main/manager-api` 和 `main/manager-web`。管理 API 使用 Java 21、MySQL、Redis 和 Liquibase。从干净检出构建 Vue 控制台时，先从对应的小智上游版本补齐 `main/manager-web/package.json`，再按部署说明安装前端依赖。Python 端以 `config_from_api.yaml` 为模板，在 `data/.config.yaml` 配置管理 API 地址和共享密钥。设备的 OTA 地址改用管理 API 的 8002 端口。

## 代码入口

以下路径相对于 [Python 服务目录](xiaozhi-esp32-server-main/main/xiaozhi-server/)。

| 路径 | 职责 |
| --- | --- |
| `app.py`、`core/websocket_server.py` | 启动 HTTP、WebSocket 并处理设备连接。 |
| `core/providers/` | 对接 VAD、ASR、LLM、TTS 及设备工具。 |
| `core/providers/tools/device_mcp/mcp_handler.py`、`core/state_registry.py` | 处理 `notifications/state_set` 和 `notifications/encourage`，跟踪设备状态并在训练中播报鼓励。 |
| `core/handle/receiveAudioHandle.py` | 在训练和休息状态跳过麦克风音频的常规 VAD、ASR 流程。 |
