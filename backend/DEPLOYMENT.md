# 自建后端部署

本地开发使用 SQLite，生产环境使用 PostgreSQL 和 HTTPS。启动方式和环境变量见 [后端 README](README.md)。

## Docker Compose

1. 在 `backend/` 运行 `go run ./cmd/initconfig`，生成 `.env`、数据库密码和数据加密主密钥。
2. 将 `.env` 中的 `PUBLIC_BASE_URL` 改为部署所用的 HTTPS 根地址。
3. 如需转写，填写私有 COS 桶和凭据。需要为客户端提供默认额度时，再设置 `VOLC_ASR_API_KEY`。使用默认 Key 会消耗部署者的火山额度，建议按预期用户范围控制服务入口。
4. 运行 `docker compose up -d --build`。在反向代理配置 HTTPS，并将请求转发到服务在宿主机监听的 `127.0.0.1:8080`。
5. 访问公网根地址下的 `/readyz` 检查数据库是否就绪。在 App 的 **设置 → 服务配置** 保存同一 HTTPS 根地址。

## 服务运维

- 备份数据库和对应的 `DATA_ENCRYPTION_KEY`，升级时沿用原密钥。
- 让 COS 桶保持私有。转写用对象位于 `shiguang-asr-temp/`，服务端需要签名上传和下载地址、检查对象及删除临时对象的权限。
- 在反向代理启用适合部署范围的限流。后端按直连对端地址计算限流，代理后的客户端可能共用该额度。
- 为 OAuth 提供方登记独立的服务端客户端和固定回调 URL。登记方式见 [后端 README](README.md)。
- 升级后可用测试账号验证登录和云端配置，用合成音频验证转写。服务状态和接口见 [API 文档](API.md)。
