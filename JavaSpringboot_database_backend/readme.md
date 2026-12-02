# 智能哑铃业务后端

这个 Spring Boot 服务为 [Android App](../Androidstudio_smart_dumbbell_app/readme.md) 和[哑铃主设备](../Espidf_v5_4_1_smart_dumbbell_hardware/readme.md)管理用户资料、训练计划与训练记录。它通过 Spring Data JPA 和 Hibernate 将数据写入 MySQL。训练计划按用户和日期组织，训练记录保存场次、动作组和单次动作明细。

## 初始化数据库并启动

准备 JDK 17、Maven 和 MySQL 8。项目使用 Spring Boot 3.3.0，配置位于 [application.yml](smart-dumbbell-app-backend/src/main/resources/application.yml)。

1. 连接 MySQL，建库并准备一个对该库具有读写和建表权限的用户。

   ```sql
   CREATE DATABASE smart_dumbbell CHARACTER SET utf8mb4;
   ```

2. 从本 README 所在目录进入项目。下面用 PowerShell 设置连接参数，将账号、密码替换为你的数据库凭据，随后运行服务。

   ```powershell
   cd smart-dumbbell-app-backend
   $env:SPRING_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:3306/smart_dumbbell?serverTimezone=Asia/Shanghai'
   $env:SPRING_DATASOURCE_USERNAME = 'your-db-user'
   $env:SPRING_DATASOURCE_PASSWORD = 'your-db-password'
   mvn spring-boot:run
   ```

   Hibernate 使用 `ddl-auto: update`，首次启动会在空库中建表。也可以在相同配置下执行 `mvn clean package`，然后运行 `java -jar target/smart-app-backend-0.0.1-SNAPSHOT.jar`。

3. 用浏览器打开 `http://localhost:8080/swagger-ui/index.html`，查看可调用的 REST 接口和请求体。OpenAPI JSON 位于 `http://localhost:8080/v3/api-docs`。联调时使用手机和哑铃能访问的服务地址，App 的 `dumbbell.api.baseUrl` 以 `/api/` 结尾，固件的 `CONFIG_DUMBBELL_BACKEND_URL` 使用 `http://<后端主机>:8080`。

## 主要接口

| 方法与路径 | 用途 |
| --- | --- |
| `POST /api/v1/users/register`、`POST /api/v1/users/login` | 注册和登录。 |
| `GET /api/v1/users/{id}` | 读取用户资料。更新资料使用同一路径下的 `name`、`body` 和 `trainData` POST 接口。 |
| `POST /api/plan/session`、`GET /api/plan/session/day` | 创建包含动作明细的计划，或查询指定用户当天的全部计划。 |
| `PUT /api/plan/session/{sessionId}`、`DELETE /api/plan/session/{sessionId}` | 修改或删除指定计划。 |
| `PATCH /api/plan/session/{sessionId}/complete` | 用 `complete` 字段更新计划完成状态。 |
| `GET /api/plan/item/list` | 查询计划的动作列表。 |
| `POST /api/log/session`、`GET /api/log/session/day` | 记录场次、平均心率、动作组及单次结果，或按日查询训练记录。无当天记录时查询返回 HTTP 204。 |
| `GET /api/log/item/session/{recordId}`、`GET /api/log/work/item/{groupId}` | 读取场次下的动作组，以及组内每次动作的评分和判定。 |
| `GET /api/logs/day` | 读取当天的训练记录及分组、单次明细。 |

按日接口传入 `userId` 和 `date`，其中日期格式为 `YYYY-MM-DD`。联调时可以先在 App 注册，再创建一个当天计划。通过 Swagger UI 检查该用户当天的计划，完成一次真机训练后再查询记录。

## 代码入口

[SmartAppApplication.java](smart-dumbbell-app-backend/src/main/java/com/quark/app/SmartAppApplication.java) 是启动类。[业务包](smart-dumbbell-app-backend/src/main/java/com/quark/app/)中的 `controller/` 定义路由和部分请求、响应结构，`service/` 实现业务逻辑，`repository/` 和 `entity/` 负责持久化，`dto/` 定义训练记录的传输对象。
