# Mic Pro Ogg 上传兼容性修复

## 问题与证据
- 火山语音识别返回 45000151（音频格式无法正常读取）。
- 实机同步样本共 846 个 Ogg 页面；第 1 页 OpusTags 注释头的 CRC 字段为零，其余页面校验正确。标准 FFmpeg 解码器报告 CRC mismatch / Header processing failed。
- 原始样本仅在本地分析，未为诊断额外上传用户录音。

## 实现
- 上传流使用 OggOpusInputStream，逐页验证 Ogg 容器、OpusHead、声道数、流序号和校验值。
- 仅允许补齐第 1 页、非延续 OpusTags 注释头的零校验值。非零错误校验、音频页损坏、缺页及截断仍拒绝上传，提示重新同步。
- 不改写本地原始文件；最多缓存一个 Ogg 页，适合较长录音。
- Ogg 请求显式携带 16000 Hz / 16-bit 和头部声明的声道数。上传分包聚合到预定大小，避免逐页短读改变分包节奏。
- PCM 语音输入保持原有流程。

## 验证
- Java 离线测试：有效数据逐字节保持、仅修复缺失注释页 CRC、各种读取边界、截断、非零 CRC 错误、错误序号、不支持的声道数，全部通过。
- 使用正式生产类处理实机样本后，标准 FFmpeg 解码成功。
- 使用非用户录音的 1.2 秒合成测试音频进行火山接口对照：零注释页 CRC 返回 45000151；生产类修复后的同一音频正常返回最终响应，服务状态 0。未输出凭证或识别文本。
- Android 开发包构建通过。

参考：[火山错误码](https://docs.volcengine.com/docs/doubao-voice/error-code-query?lang=zh)、[流式协议](https://docs.volcengine.com/docs/doubao-voice/large-model-streaming-automatic-speech-recognition-api-1?lang=zh)。
