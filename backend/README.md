# 拾光随记 Go 后端

独立 HTTP 服务，代码位于 `backend/`。登录、注册只使用用户名和密码；个人资料支持性别、生日和地区，均为选填。账号功能不依赖 OpenAI、火山或其他厂商账号。

## 已实现

- 用户注册、登录、刷新令牌、退出登录、修改密码、注销账号。
- 注册固化当前随机头像；avatarSeed 随账号保存并在登录/资料接口返回，跨设备保持一致，旧账号升级自动补齐。
- 性别、生日和地区的读取与修改，不收集手机号、邮箱或昵称。升级时自动迁移已有用户资料，保持原账号及会话。
- 按用户保存 JSON 配置，可容纳现有 Android Agent 配置和偏好；整个配置文档以 AES-256-GCM 加密存储。保存使用版本号，冲突返回 409。
- Agent 异步任务登记、状态查询、取消和结果回调。回调采用每任务独立密钥的 HMAC-SHA256、5 分钟有效期和事件幂等校验，结果及回调密钥加密存储。
- 已注册 OAuth 客户端的授权发起、PKCE S256、一次性 state 回调、连接状态查询和解绑；厂商 access_token、refresh_token 仅加密保存在服务端，不返回给 App。
- PostgreSQL 生产存储、SQLite 本地开发、自动建表、健康检查、请求大小限制和账号接口限流。
- 私有 COS 单对象签名上传、火山录音文件识别 2.0 持久化任务队列、服务端定时轮询、重启续查、结果加密及临时音频清理；App 可持能力令牌继续查询原任务。

**边界：**Agent 任务接口登记任务并接收执行方回调，本服务不运行摘要分析模型，也不替换 Android 现有 Agent 分析流程。ASR 识别队列由本服务负责提交和轮询。OAuth 只接入管理员注册的客户端；没有正式 client ID / 获准的回调地址时返回 `provider_not_configured`。不默认开启官方 Codex；官方 Claude 保持移除。回调接通不等于上游厂商已经批准该应用的授权。

## 本地启动

需要 Go 1.27 或更新版本。Windows：

```powershell
cd backend
.\run.ps1 -Init
```

首次生成 `.env` 和持久加密主密钥，随后启动服务。再次启动省略 `-Init`。已有 `.env` 永不覆盖。若 Go 未加入 PATH，传入 `-GoExe C:\path\to\go.exe`。已有 `bin/server.exe` 时脚本直接运行开发构建。

在 Linux 或 macOS 上，从仓库根目录运行以下命令。首次启动时生成 `.env`，后续启动时跳过初始化命令。

```sh
cd backend
go run ./cmd/initconfig
set -a
. ./.env
set +a
go run ./cmd/server
```

默认监听 `127.0.0.1:8080`，数据库为 `data/shiguang.db`。`GET /readyz` 返回数据库就绪状态。加密密钥必须与数据库一起妥善备份；更换密钥后无法读取原配置和厂商凭证。

## Docker + PostgreSQL

1. 运行初始化命令生成 `.env`，或在部署环境设置同名变量。
2. 将 `PUBLIC_BASE_URL` 改成实际的 HTTPS 地址；`POSTGRES_PASSWORD` 和 `DATA_ENCRYPTION_KEY` 均需保留。
3. 执行 `docker compose up -d --build`。
4. 在 `127.0.0.1:8080` 前配置 HTTPS 反向代理。数据库不映射宿主机端口。

Compose 使用 PostgreSQL 私有网络连接，因此该网络内连接禁用数据库 TLS；连接外部数据库时应使用 `sslmode=verify-full`。API 默认按 TCP 对端地址限流，不信任来自客户端的 `X-Forwarded-For`；使用反向代理时应在网关配置按客户端的限流，并按实际负载调整策略。

## 环境变量

| 变量 | 说明 |
| --- | --- |
| `APP_MODE` | `development` / `production`；生产要求 PostgreSQL 和 HTTPS 公网回调地址 |
| `HTTP_ADDR` | 本地默认 `127.0.0.1:8080`，容器设置 `0.0.0.0:8080` |
| `PUBLIC_BASE_URL` | 对外根地址，用于生成固定回调 URL，不能携带查询参数 |
| `ALLOW_INSECURE_HTTP` | 仅 development 模式；显式设置 true 后允许公网 HTTP 根地址，默认关闭 |
| `DATABASE_URL` | `sqlite:data/shiguang.db` 或 PostgreSQL URL |
| `DATA_ENCRYPTION_KEY` | Base64 编码的 32 字节持久主密钥 |
| `OAUTH_PROVIDERS_JSON` | 已登记 OAuth 客户端映射，默认 `{}` |
| `COS_BUCKET_URL` | 私有桶的 HTTPS 根地址，例 `https://example-audio-1234567890.cos.ap-shanghai.myqcloud.com` |
| `COS_SECRET_ID` / `COS_SECRET_KEY` | 服务端用于签名、检查和删除临时音频的腾讯云凭据 |
| `COS_SESSION_TOKEN` | 使用临时 COS 凭据时填写相应的会话令牌 |
| `VOLC_ASR_API_KEY` | 可选的火山录音文件识别 2.0 默认 Key，供未填写个人 Key 的客户端使用 |

初始化后可以参照 [环境变量模板](.env.example) 补充设置。账号和云端配置可独立启用；转写需要配置 COS，并为每个任务提供 App 内配置的个人 Key 或服务端默认 Key。个人 Key 随识别请求发给后端，按任务加密保存，任务结束后清除。请保留数据库和对应的 `DATA_ENCRYPTION_KEY`。

厂商配置格式（占位值，需替换成获准使用的正式信息）：

```json
{
  "registered-provider": {
    "clientId": "YOUR_REGISTERED_CLIENT_ID",
    "clientSecret": "YOUR_SERVER_CLIENT_SECRET",
    "authorizeUrl": "https://provider.example/authorize",
    "tokenUrl": "https://provider.example/token",
    "scopes": ["YOUR_APPROVED_SCOPE"],
    "tokenAuthMethod": "client_secret_basic"
  }
}
```

回调地址固定为 `PUBLIC_BASE_URL/callbacks/oauth/registered-provider`。支持 `none`、`client_secret_post`、`client_secret_basic`。仅使用厂商公开支持的客户端注册方式和授权范围。授权回调完成后 App 轮询 flow 状态并刷新连接列表。当前连接过期后需重新授权；厂商令牌自动刷新、调用代理尚未接入。

## 接口与联调

完整路径、参数和签名示例见 [API.md](API.md)，机器可读定义见 [openapi.json](openapi.json)。

在 Android App 的 **设置 → 服务配置** 填写后端根地址。会话令牌按后端隔离并由 Android Keystore 加密保存在本机。个人中心提供 Agent 配置的手动上传和恢复，传输前需要确认。调试版可以通过 `adb reverse tcp:8080 tcp:8080` 访问电脑上的本地服务，填写 `http://127.0.0.1:8080`。线上部署见 [部署指南](DEPLOYMENT.md)。

## 验证

```sh
go test ./... -count=1
go vet ./...
go build -trimpath -o bin/server ./cmd/server
```

测试覆盖密码散列、令牌轮换和撤销、过期、用户隔离、配置并发冲突、加密防篡改、重启持久化、回调签名/超时/幂等/终态保护、PKCE 和 OAuth state 重放。全部使用隔离 SQLite 数据库与本地模拟 OAuth 服务，不访问真实厂商账号。

可设置 `TEST_DATABASE_URL` 在**专用 PostgreSQL 测试库**执行相同集成测试。当前机器未安装 Docker / PostgreSQL，生产数据库及 Compose 的真实运行验证需在部署环境执行。
