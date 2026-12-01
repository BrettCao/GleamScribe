# API 约定

前缀 `/api/v1`。请求和响应为 JSON。除注册、登录、刷新及独立回调外，需要 `Authorization: Bearer <accessToken>`。令牌是随机字符串，不是 JWT。错误格式为 `{"error":{"code":"...","message":"..."},"requestId":"..."}`。

`createdAt` / `updatedAt` 为 Unix 毫秒，OAuth 连接的 `expiresAt` 为 Unix 秒，`expiresIn` 为秒。账号资料支持性别、生日和地区，均为选填。`avatarSeed` 为服务器保存的固定头像参数（16 位十六进制），注册、登录、刷新令牌和读取用户资料均返回。注册可选传入当前游客头像的 `avatarSeed`，省略时由服务端生成；之后不允许通过资料修改接口改写。

## 账号

| 方法与路径 | 请求 | 成功响应 |
| --- | --- | --- |
| `POST /auth/register` | `username`, `password` | 201，令牌和用户 |
| `POST /auth/login` | `username`, `password` | 200，令牌和用户 |
| `POST /auth/refresh` | `refreshToken` | 200，新令牌和用户；旧访问/刷新令牌立即失效 |
| `POST /auth/logout` | 无 | 204，撤销当前会话 |
| `POST /auth/password` | `currentPassword`, `newPassword` | 204，撤销该账号所有会话，需重新登录 |
| `GET /users/me` | 无 | 200，当前用户 |
| `PATCH /users/me` | `gender`、`birthday`、`region`，至少一项 | 200，更新后的用户 |
| `DELETE /users/me` | `password` | 204，删除账号及其配置、会话、任务和厂商授权 |

用户名 2–64 个 Unicode 字符，支持中文（例如「示例」）、字母/数字及 `_ . -`，首位为字母/数字/下划线，不区分大小写；长度按 Unicode 字符计数。新密码 6–128 个字符，须包含英文字母和数字，不要求大小写混合或特殊符号；既有密码登录保持兼容。注册无需手机号、邮箱、验证码。确认密码由客户端校验，不提交服务端。未知字段会被拒绝。

性别值为 `male`、`female`、`unspecified` 或空字符串（尚未设置）。`birthday` 为 `YYYY-MM-DD`，范围为 1900 年至当前日期；`region` 为地区名称，最多 100 字，不含控制字符。空字符串清除该字段；未提交的字段保持不变。用户响应示例：

```json
{"id":"USER_ID","username":"demo_user","gender":"unspecified","birthday":"","region":"","avatarSeed":"fedcba9876543210","createdAt":1794236400000}
```

令牌响应：

```json
{
  "accessToken":"RANDOM_ACCESS_TOKEN",
  "refreshToken":"RANDOM_REFRESH_TOKEN",
  "tokenType":"Bearer",
  "expiresIn":900,
  "user":{"id":"USER_ID","username":"demo_user","gender":"","birthday":"","region":"","avatarSeed":"fedcba9876543210","createdAt":1794236400000}
}
```

访问令牌 15 分钟，刷新会话绝对有效期 30 天；刷新不会延长绝对期限。会话令牌仅以 SHA-256 摘要保存，密码使用 Argon2id；密码和厂商凭证不会出现在用户响应或请求日志里。

## 用户配置

`GET /users/me/config` 首次返回 `ETag: "0"` 和 `{"revision":0,"updatedAt":0,"data":{}}`。

保存时将读到的版本放入 `If-Match`，例如 `If-Match: "0"`：

```http
PUT /api/v1/users/me/config
Authorization: Bearer RANDOM_ACCESS_TOKEN
Content-Type: application/json
If-Match: "0"
```

```json
{
  "data": {
    "agents": {
      "version":1,
      "selected":"agent-1",
      "configs":[{
        "id":"agent-1","name":"DeepSeek 配置","type":"deepseek",
        "apiKey":"USER_API_KEY","apiBase":"https://api.deepseek.com/v1",
        "protocol":"chat_completions","model":"USER_MODEL_ID","models":[],"lastUsed":0
      }]
    },
    "preferences":{"notifySync":true,"notifyAnalysis":true}
  }
}
```

成功返回同样数据及新版本，`ETag: "1"`。缺少版本返回 428；版本过期返回 409。客户端应重新读取、确认合并后重试，不直接强制覆盖。完整请求最大 1 MiB，`data` 必须为对象。

配置只在登录用户的授权请求中返回。数据原样加密保存，服务端不自动执行其中的 URL 或凭证。Android 接入时应由用户主动开启云端配置同步；本地密码加密导出与云端保存是两个独立功能。

## Agent 任务与结果回调

### 1. 登记任务

```http
POST /api/v1/agent/tasks
```

```json
{
  "agentId":"agent-1",
  "clientReference":"LOCAL_RECORDING_ID",
  "input":{"text":"已取得用户确认的转写文本"},
  "consentToCloud":true
}
```

`agentId` 最大 100 字节；`clientReference` 最大 200 字节；`input` 最大 256 KiB。服务返回 201：

```json
{
  "task":{"id":"TASK_ID","agentId":"agent-1","clientReference":"LOCAL_RECORDING_ID","status":"pending","createdAt":1794236400000,"updatedAt":1794236400000},
  "callbackUrl":"https://YOUR_HOST/callbacks/agent/tasks/TASK_ID",
  "callbackSecret":"PER_TASK_RANDOM_SECRET"
}
```

`callbackSecret` 仅创建时返回。调用方将任务输入和回调参数通过自己的可信执行通道交给 Agent 执行方。本服务不内置队列或执行器，也不凭空生成分析结果。

### 2. 查询与取消

- `GET /api/v1/agent/tasks`：当前用户最近 100 个任务，`{"items":[...]}`。
- `GET /api/v1/agent/tasks/TASK_ID`：读取任务与结果。
- `POST /api/v1/agent/tasks/TASK_ID/cancel`：取消尚未结束的任务，返回 204。执行方需自行查询并响应取消；取消后的结果回调返回 409。
- 其他用户读取同一任务返回 404。

状态：`pending → running → succeeded/failed`，也支持 `pending → succeeded/failed`；`pending/running → cancelled`。终态不可重开。

### 3. 签名回调

```http
POST /callbacks/agent/tasks/TASK_ID
Content-Type: application/json
X-Callback-Timestamp: UNIX_SECONDS
X-Callback-Event-Id: UNIQUE_EVENT_ID
X-Callback-Signature: v1=HEX_HMAC_SHA256
```

```json
{"status":"succeeded","result":{"title":"会议主题","tags":["项目"],"summary":"总结内容","suggestions":[]}}
```

`status` 可为 `running`、`succeeded`、`failed`。成功必须携带非空 `result`；失败必须携带 `failure`，最多 2000 个字符。回调完整 body 最大 256 KiB。

签名原文为时间戳字符串、换行、事件 ID、换行、**实际发送的原始 body 字节**。密钥是创建任务返回的字符串本身，不需要 Base64 解码。

```python
import hashlib, hmac, json, time
body = json.dumps({"status":"succeeded","result":{"summary":"示例"}}, ensure_ascii=False, separators=(",",":")).encode("utf-8")
timestamp = str(int(time.time()))
event_id = "RESULT_EVENT_ID"
message = timestamp.encode() + b"\n" + event_id.encode() + b"\n" + body
signature = "v1=" + hmac.new(callback_secret.encode(), message, hashlib.sha256).hexdigest()
```

时间戳允许前后 5 分钟。同一事件 ID、相同 body 重试返回 `{"accepted":true,"duplicate":true}`；相同 ID 不同 body 返回 409。重试时可更新时间戳并重新计算签名，但事件 ID 和 body 保持一致。回调不会自动创建用户待办，仍由 App 展示“猜你想做”并由用户确认。

## Agent OAuth 回调

1. 管理员将正式注册的提供方配置到 `OAUTH_PROVIDERS_JSON`。
2. App 调用 `POST /api/v1/agent/oauth/PROVIDER/start`，body 为 `{"agentId":"agent-1"}`。
3. 服务返回 `flowId`、`authorizationUrl`、`expiresIn:600`。App 用浏览器打开 URL。
4. 厂商回调固定地址 `GET /callbacks/oauth/PROVIDER?code=...&state=...`。服务校验一次性 state 和期限，使用 PKCE verifier 换取令牌，加密保存。
5. App 调用 `GET /api/v1/agent/oauth/flows/FLOW_ID` 获取 `pending` / `processing` / `succeeded` / `failed` / `expired`。
6. `GET /api/v1/agent/connections` 查看自己的连接，`DELETE /api/v1/agent/connections/CONNECTION_ID` 解绑。

客户端只能获取连接状态，不能读取 OAuth access_token 或 refresh_token。回调页不包含令牌，也不接受任意跳转地址。解绑删除本服务保存的凭证，不宣称已撤销厂商侧授权。尚未实现提供方令牌刷新和分析调用代理。

## 健康检查

- `GET /healthz`：进程存活。
- `GET /readyz`：数据库连通。

两者均不需要登录，响应不包含配置或凭证。

### 录音自动控制配置

账号配置 data.recordingAutomation 保存 `{"version":1,"allDay":true,"enabled":true,"startMinute":540,"endMinute":1080}`；时间为手机当地分钟数（0–1439），开始和结束不能相同，开始大于结束表示跨午夜。客户端采用现有 GET/PUT 用户配置及 revision 合并，保留 data.agents 等其他字段。App 按当前登录账号自动同步，未登录不上传；离线修改联网重试。
# 录音文件识别 2.0

创建上传时会分配单对象能力令牌，后续任务和清理请求均使用该令牌。无需账号登录，上传受配额限制。COS 凭据由后端管理。App 可提供当前任务使用的火山 API Key，缺省时使用服务端配置。

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | `/api/v1/speech/uploads` | JSON `{size,format,md5,useCustomVolcKey?}`。若后续会提供个人 Key，传 `useCustomVolcKey: true`。返回 id、uploadUrl、downloadUrl、deleteToken、headers、expiresAt（Unix 秒） |
| POST | `/api/v1/speech/uploads/{id}/recognize` | Bearer deleteToken。JSON `{channels,durationMs,volcApiKey?}`。幂等创建队列任务，返回 202。已存在的任务沿用首次创建时的配置 |
| GET | `/api/v1/speech/uploads/{id}/task` | Bearer deleteToken；返回 status、code、updatedAt，完成时 response 为 ASR 原始结果 |
| DELETE | `/api/v1/speech/uploads/{id}` | Bearer deleteToken；删除 COS 临时音频，未完成任务取消，返回 204 |

任务状态包括 queued、submitting、processing、done、failed 和 cancelled。Go 服务重启后继续轮询。任务使用的个人 Key 加密保存，进入终态时清除。成功结果加密存储，终态清理 COS；过期清理与 7 天结果保留由后台维护。

