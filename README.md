# 循序任务 API

Spring Boot + JDBC API。MySQL 使用 Flyway 管理迁移；默认开发配置使用 H2。

## 本次功能

- 任务支持计划日期、预计分钟数、当天重点顺序、重复规则和跳过状态。
- 重复规则支持每天、工作日、每周、每两周、每月和每年。完成或跳过一条重复任务后，后端创建下一次任务。
- `/api/templates` 提供账号隔离的任务模板；`/api/preferences` 保存每日时间容量。
- Web Push 订阅通过 `/api/push/subscriptions` 保存，后台调度器会检查到期提醒。本地开发时可用生成脚本创建并保存 VAPID 密钥；未配置时，前台轮询提醒仍可用。
- MySQL 首次部署会自动执行 `V4__add_planning_recurring_and_notifications.sql`。现有任务会保留，新增预计时长默认为 30 分钟。

## 后台推送配置

本地 IntelliJ/Maven 开发可在后端项目根目录运行：

```powershell
.\scripts\Generate-VapidKeys.ps1
```

脚本会生成一次密钥并保存在当前 Windows 用户目录 `%USERPROFILE%\.task-api\vapid.properties`。后端启动时会自动读取；文件不在仓库中，私钥不会被提交。密钥文件已存在时脚本不会覆盖，避免已订阅设备因密钥变化而失效。

生产环境的后台推送密钥必须作为 API 容器的运行时环境变量注入，不要提交私钥到仓库。可在可信开发机上生成一对密钥：

```sh
npm install --global web-push
web-push generate-vapid-keys
```

将生成的值配置给后端运行环境：

```text
VAPID_PUBLIC_KEY=<生成的公钥>
VAPID_PRIVATE_KEY=<生成的私钥>
VAPID_SUBJECT=mailto:admin@keepmoving88.asia
APP_TIME_ZONE=Asia/Shanghai
```

若使用 Docker Compose，需要把这些变量传入 `api` 服务的 `environment` 或 `env_file`。公私钥需要保持稳定；如果更换密钥，用户需要重新开启后台提醒。没配置密钥时，`/api/push/vapid-public-key` 会返回 `enabled: false`，其余任务功能不受影响。

启动后，登录应用并点击左侧的“开启后台提醒”，允许浏览器通知。确认按钮显示为“关闭后台提醒”后，设置好任务提醒时间即可；关闭任务页后，浏览器会通过 Service Worker 接收推送。Windows 上使用 Chrome 时，还要在 `chrome://settings/system` 打开“关闭 Google Chrome 后继续运行后台应用”。桌面浏览器需保持后台运行；完全退出浏览器、关闭电脑或系统屏蔽通知时，无法保证即时提醒。

## API

除登录、健康检查外，API 都需要 JWT Bearer token。

- `GET/POST/PUT/PATCH/DELETE /api/tasks...`
- `GET/POST/DELETE /api/templates...`
- `GET/PUT /api/preferences`
- `GET /api/push/vapid-public-key`
- `POST/DELETE /api/push/subscriptions`
