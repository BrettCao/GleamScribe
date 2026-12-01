# Go 后端实现记录

## 当前范围

用户要求开发 Go 服务，提供登录注册、Agent 回调及用户配置保存；登录注册只使用用户名和密码，2026-11-10 新增选填生日和地区，保留性别。

实现位于 `backend/`，与现有 Android 本地存储分开。生产部署暂按 Docker + PostgreSQL 准备，提供 SQLite 本地开发模式。Agent 回调同时准备注册客户端 OAuth 回调及异步任务结果回调；管理员未配置的提供方保持禁用。

## Requirements

### Requirement: Username and password accounts
服务 SHALL 使用用户名和密码注册、登录；用户资料可包含选填的性别、生日和地区，不能接收手机号、邮箱、昵称等额外资料。生日 SHALL 使用 YYYY-MM-DD 且不晚于今天；地区 SHALL 支持选择、保存及回显。部分修改 SHALL 保留其他字段，清空 SHALL 只清除指定字段；升级 SHALL 保留已有账号和会话。用户名大小写不敏感，密码使用 Argon2id；会话使用随机令牌，只保存摘要。改密撤销全部会话，注销删除该账号关联数据。

### Requirement: Private configuration persistence
服务 SHALL 按登录用户隔离配置，并使用 AES-256-GCM 加密保存整个 JSON 文档。配置可容纳 Agent API Key，但客户端必须先由用户主动选择云端保存，不能自动上传本机已有配置。更新 MUST 提供版本号；旧版本更新返回冲突。

### Requirement: Authenticated Agent callbacks
结果回调 SHALL 使用每任务独立密钥签名，校验时间戳和事件 ID。重复的相同事件保持幂等，不同内容复用事件 ID、终态回退或过期签名均拒绝。结果加密存储，只允许所属用户查询。

### Requirement: Registered OAuth callbacks
服务 SHALL 只允许管理员配置的正式 OAuth 客户端，通过 PKCE S256、一次性 state 和固定回调 URI 完成令牌交换。此通用服务端流程的厂商令牌加密保存，不向 App 暴露。不配置提供方时明确返回未配置。Android 官方 Codex 使用官方动态客户端的独立本机 127.0.0.1 授权流程，令牌保存在手机 Keystore，不迁移到本公网 HTTP 回调；官方 Claude 保持禁用。

## 已完成

2026-11-10：用户名支持中文，注册长度调整为 2–64 个 Unicode 字符，允许「示例」这样的两字姓名；中英文混合及原有大小写不敏感规则保持，登录不套用新的注册校验。

- [x] 用户名密码账号与性别资料接口。
- [x] 随机访问/刷新令牌、刷新轮换、退出、修改密码、注销及关联数据删除。
- [x] 加密配置读写、用户隔离、ETag/If-Match 并发控制。
- [x] 任务登记、查询、取消及签名结果回调。
- [x] OAuth PKCE 流程、一次性 state、状态查询和凭证解绑。
- [x] PostgreSQL / SQLite 存储、自动建表、健康检查和限流。
- [x] 环境配置、Windows 启动/构建脚本、Dockerfile 和 Compose。
- [x] 中文 API 文档及 22 个操作的 OpenAPI 3.1 定义。
- [x] Go 集成测试及静态检查通过；已生成 Windows 与 Linux amd64 服务程序。

## 未验证与后续接入

- 早期本机独立进程联调命令曾被自动审批拦截；2026-11-10 已在实际部署的公网 HTTP 接口完成注册、登录、资料、配置、令牌和签名任务回调验证，并清理临时账号。
- 当前机器没有 Docker / PostgreSQL，Compose 和实际 PostgreSQL 连接需要在部署环境验证。
- 早期开发部署已完成 Android 账号、性别资料与主动配置备份联调。当前自建实例接入方式见 [部署指南](../../../backend/DEPLOYMENT.md)。
- OAuth 提供方尚未配置正式客户端注册信息，未进行真实账号授权。通用回调测试使用本地模拟提供方。
- 本服务当前登记任务并接收结果，不内置模型执行器、任务队列、厂商令牌刷新或调用代理；不声称已经由后端执行 AI 分析。

## 验证记录

`go test ./... -count=1`、`go vet ./...`、Windows 构建通过；核心服务语句覆盖率 68.5%。集成测试覆盖账号、令牌轮换/撤销/过期、改密竞态、性别限制、加密防篡改、跨用户隔离、配置并发冲突、重启持久化、签名过期、回调重放/幂等、任务终态保护、PKCE/state 和 OAuth 凭证加密。Linux amd64 交叉编译通过。

当前 Android 可在设置中配置后端，正式版通过 HTTPS 连接，调试版可使用本机回环 HTTP。会话通过 Keystore 加密保存，配置上传与恢复均需用户确认。生产 PostgreSQL、真实服务端 OAuth 和模型任务执行器仍未验证或接入。
