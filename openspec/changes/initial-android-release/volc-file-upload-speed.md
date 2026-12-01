# 火山音频上传速度优化

> 历史方案：2026-11-12 已按用户要求替换为录音文件识别 2.0 + 私有 COS + Go 持久化轮询队列，见 `volc-asr-v2-cos-queue.md`。下文的极速版及 WebSocket 回退已不再用于当前入口。

## 已定位原因

- 原有 WebSocket 上传将每包发送时刻对齐到录音原时长，累计等待接近音频时长；这是实时流式节奏，不适合要求长录音尽快上传的文件场景。
- 官方流式服务建议按 100–200 ms 音频/发送间隔输入，因此不直接移除该接口的节奏控制，不以未经验证的高速灌包替代文件接口。

## 实施

- 满足限制且 API Key 已获 `volc.bigasr.auc_turbo` 权限时，Ogg 文件改用 `POST /api/v3/auc/bigmodel/recognize/flash`，直接完整上传并等待最终结果，无实时等速等待。
- 上传前以空音频请求检查资源权限，不把用户的大文件先发到无权限的资源；允许结果缓存 30 分钟，拒绝结果缓存 60 秒。缓存索引使用 Key 摘要，不输出凭据。
- 未开通、权限检查网络不可用、文件超过 100 MiB 或时长超过 2 小时时沿用已有流式路径；如果完整文件请求已经发出后遇到一般网络/格式/服务错误，则报告失败，不自动再次上传到另一接口。权限变更导致 403 时允许回退。
- 以 64 KiB 缓冲边读边 Base64 编码为 JSON 请求体，精确计算 Content-Length；不把整个文件或完整 Base64 字符串载入内存。
- Ogg 仍经生产 `OggOpusInputStream` 校验并修复已确认的零 OpusTags CRC，不改源文件；手机语音的 PCM 添加 16 kHz/16-bit/单声道 WAV 头后上传，不重新编码。
- 保留分句和说话人选项。识别结果仍使用 `result.text/utterances` 交给缓存和 Agent，重新总结复用原文规则不变。
- 显示「正在上传音频 · 百分比」与「正在识别，等待结果」，区分上传与云端处理。
- 所有识别共享 OkHttp 连接池与调度器；流式回退使用协议支持的无压缩 Opus 分包，避免对已压缩音频逐包再 Gzip；PCM 及 JSON 继续保留 Gzip。

## 验证（2026-11-11）

- 使用当前内置 Key 和 1.2 秒合成纯音验证极速接口，返回 HTTP 403 / 45000030；随后空音频权限检查明确返回 `requested resource not granted`。用户录音没有用于本次外部验证。
- 开通入口：[新版豆包语音控制台](https://console.volcengine.com/speech/new/overview?projectName=default)，进入当前 Key 所属项目的「开通管理」，选择录音文件识别极速版；当前权限未完成开通，未验证真实极速服务成功结果或提速倍数。
- `AudioUploadStreamTest` 通过：短读、Base64 三字节边界/填充、精确 Content-Length、3 MiB 随机数据逐字节一致、进度、文件变化拒绝、WAV 头。
- `OggOpusInputStreamTest` 回归通过：零注释头校验修复、有效音频不变、截断/损坏/序号及声道错误拒绝。
- `VolcPacketTest` 对生产打包方法验证 Gzip/raw、JSON/audio 标志、负尾包序号和字节保持，通过。
- `VolcFileSpeechTest` 使用本地 OkHttp 拦截器，不访问外部服务：空音频权限检查及拒绝缓存、完整文件一次上传、说话人配置、进度、静音最终结果、格式错误、超限回退资格均通过；一小时元数据不引入等速等待。
- Android 主 APK 和专项测试 APK 构建通过。尚未安装到手机，尚无手机端上传速度对比。

## 官方参考

- [录音文件极速版识别 HTTP](https://docs.volcengine.com/docs/doubao-voice/large-model-recording-file-lite-recognition-api?lang=zh)
- [大模型流式语音识别 API](https://docs.volcengine.com/docs/doubao-voice/large-model-streaming-automatic-speech-recognition-api-1?lang=zh)
- [新版控制台开通说明](https://docs.volcengine.com/docs/doubao-voice/quick-start-new-console?lang=zh)
