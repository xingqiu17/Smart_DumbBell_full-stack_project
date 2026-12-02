# 智能哑铃 Android 客户端

用 App 注册登录、编辑训练计划、连接哑铃、查看实时心率与动作得分，并在训练后回看分组和单次动作记录。工程位于 [dumb_app](dumb_app/)。

## 配置与构建

用 Android Studio 打开 `dumb_app/`，将 Gradle JDK 设为 JDK 17，安装 Android SDK 35。工程使用 Gradle Wrapper 8.10.2、AGP 8.8.0、Kotlin 2.0 和 Jetpack Compose。安装设备需要 Android 11（API 30）或更高版本。

在 `dumb_app/local.properties` 中保留 Android Studio 生成的 `sdk.dir`，再追加下面的配置。把示例主机名和端口换成手机可访问的地址，并保留 URL 末尾的斜杠。

```properties
dumbbell.api.baseUrl=http://backend.example.invalid:8080/api/
dumbbell.score.baseUrl=http://score.example.invalid:8090/
dumbbell.zhipu.apiKey=
```

| 配置项 | 用途 |
| --- | --- |
| `dumbbell.api.baseUrl` | [Spring Boot 业务后端](../JavaSpringboot_database_backend/readme.md) 的接口前缀。登录、计划管理与历史记录依赖此地址。 |
| `dumbbell.score.baseUrl` | 独立动作评分服务的根地址。训练页收到设备的 `rep_data` 后发起 `GET /api/last`，用于展示最近一次动作的类别概率。 |
| `dumbbell.zhipu.apiKey` | 训练报告使用的智谱 API Key。可以留空试用其他功能。此值会编译进 APK，含真实密钥的构建仅用于本地调试。 |

同步 Gradle，连接启用 USB 调试的安卓真机，在 Android Studio 运行 `app`。也可以在 `dumb_app/` 中构建并安装调试包。

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

修改配置后重新构建并安装。Windows 以外的平台使用 `sh ./gradlew :app:assembleDebug`。

## 用真机走一遍训练流程

1. 启动业务后端，在 App 中注册并登录。进入「运动 → 开始运动 → 创建训练计划」，设置当天的动作、次数和组间休息并保存。
2. 将手机和[哑铃主设备](../Espidf_v5_4_1_smart_dumbbell_hardware/readme.md)接入同一局域网。点击「运动」页右上角的加号，按提示授权，在「连接设备」页搜索并选择 `SmartDumbbell`。首次配对时按提示在哑铃端确认。App 通过 mDNS 查找 `_smartdumbbell._tcp`，再连接 `ws://<设备地址>:8080/ws`，发送当前登录用户的绑定信息。
3. 回到「运动 → 开始运动」，选择当天未完成的计划并点击「开始训练」。App 将计划下发给主设备，训练页根据设备发回的 `hr` 和 `rep_data` 显示心率、次数和评分。动作类别占比还需要评分服务提供概率。
4. 训练结束后，主设备向业务后端提交记录。到「记录」选择训练日期并打开相应条目，可以展开分组查看单次评分、动作判定和图表。配置智谱 API Key 后，可在详情页点击「AI 实时生成分析报告」。

## 代码入口

以下路径相对于 [应用源码目录](dumb_app/app/src/main/java/com/example/dumb_app/)。

| 路径 | 职责 |
| --- | --- |
| `MainActivity.kt`、`DumbbellApp.kt`、`navigation/NavGraph.kt` | 应用启动与页面导航。 |
| `feature/workout/`、`feature/record/` | 计划编辑、训练与休息界面、按日记录和训练详情。 |
| `feature/workout/WifiConnectScreen.kt` | 申请权限并通过 Android NSD 发现设备。 |
| `core/connectivity/wifi/WifiScanViewModel.kt`、`core/repository/PairingRepository.kt` | 连接设备 WebSocket，发送配对和训练控制消息，接收训练事件，保存最近连接地址和配对令牌。 |
| `core/network/`、`core/repository/` | Retrofit 接口及用户、训练计划、记录与配对数据访问。 |
| `core/ai/` | 根据训练记录构造提示词并请求智谱生成报告。 |
