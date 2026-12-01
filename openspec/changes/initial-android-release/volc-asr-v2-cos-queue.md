# 录音文件识别 2.0、私有 COS 和后端轮询队列

2026-11-12，按用户要求替换极速版。用户指定使用录音文件识别 2.0、指定 Key、腾讯云 COS 上海桶且保持私有读写；识别结果由 Go 服务轮询。

## 链路

1. App 对 Ogg 做已有 OpusTags / CRC 规范化，手机闪念 PCM 加 WAV 头；分块计算实际上传内容 MD5，不把整段录音展开成 Base64。
2. App 向 Go 申请单对象上传凭证。Go 生成随机 `shiguang-asr-temp/` 对象键、签名 PUT（15 分钟）及 GET（6 小时）。PUT 绑定文件长度、类型及 MD5。COS 桶保持私有，不更改 ACL。
3. App 直接上传到 COS。Go 只处理签名、队列和结果，避免音频字节经过业务服务器中转。
4. 上传完成后，App 用该对象的独立管理令牌请求创建识别任务。Go HEAD 检查对象、写入数据库队列；重复请求复用原任务。
5. Go 定时领取带 60 秒租约的任务。提交使用 `/api/v3/auc/bigmodel/submit`、资源 `volc.seedasr.auc`；后续调用 `/query`。任务 UUID 在首次请求前持久化，提交超时或服务重启后查询原 UUID，避免重复计费。
6. 处理中和排队状态按 5 秒间隔轮询；网络异常退避到最多 60 秒。最终结果使用现有 Vault 加密保存，App 经对象管理令牌读取。ASR 开启分句、说话人分离、标点及数字规范化。
7. 完成、失败或取消后清理 COS 对象；每 5 分钟重试清理过期对象，最长任务窗口及临时文件有效期为 6 小时。结果及管理记录保留 7 天后清理。已提前删除的对象在 PUT URL 过期后还会再清理一次。
8. App 私有目录保存上传票据和最终结果，重启继续读取同一后端任务；重新总结仅使用已有转写。显式重新识别已完成 / 已失败任务时才创建新上传和识别任务。

## 服务端配置

`VOLC_ASR_API_KEY`、`COS_SECRET_ID`、`COS_SECRET_KEY`、`COS_BUCKET_URL`，可选 `COS_SESSION_TOKEN`。真实凭证仅写入服务器私有环境文件，没有进入源代码、测试凭证或 APK。使用腾讯云官方 Go SDK v0.7.76 签名。

当前 App 支持最多 200 MiB、5 小时的 Ogg / 手机 PCM，符合现有麦克风同步文件大小上限。Go 对每个 IP 的未完成上传、小时任务数量及全局在途字节数限额；对象管理令牌只存摘要，结果需持有管理令牌才能读取。允许未登录用户使用，账号凭证不被用于 COS 或火山请求。

## 已验证

- Go 测试：私有签名及 PUT 长度 / MD5 约束、重复开始不重复提交、服务实例重建后续查、提交响应丢失后继续查询、空语音完成、结果加密、错误管理令牌拒绝访问、配额及过期清理。
- App JVM 测试：后台任务状态、排队提示、超时后复用票据、终态错误与标准版文件范围。
- Android 主包及测试包构建成功并已安装。
- 手机合成音实测：PCM → WAV → 私有 COS → Go 队列 → 火山 2.0，约 7 秒返回静音终态；任务结果已加密，COS DELETE 成功。不是识别人声质量或长音频速度基准。
- 后端部署保留数据库和二进制备份；`/readyz` 正常。已有实际音频任务返回 `20000000`，结果加密保存且临时 COS 对象删除，未读取或打印个人转写正文。

官方依据：
- https://docs.volcengine.com/docs/doubao-voice/task-submission-http-1?lang=zh
- https://docs.volcengine.com/docs/doubao-voice/result-query-http-1?lang=zh
- https://docs.volcengine.com/docs/doubao-voice/error-code-query?lang=en
- https://cloud.tencent.com/document/product/436/14114
