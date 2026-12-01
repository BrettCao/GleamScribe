# 拾光随记 · GleamScribe

中文 · [English](README.en.md)

拾光随记是一款 Android 录音和笔记应用。它连接 Mic Pro 麦克风，把录音同步到手机，也能把录音整理成可编辑的转写、摘要和行动项。设备控制、录音库、文字闪念和本地日历可以独立于云端服务使用。

项目处于早期开发阶段。蓝牙功能以 Insta360 Mic Pro 为目标，其他设备、固件和 Android 机型的兼容性需要进一步验证。本项目独立开发，与 Insta360 无关联。

## 功能

| 功能 | 使用条件 |
| --- | --- |
| 蓝牙连接、内录控制、设备设置和屏幕图案 | Mic Pro 及蓝牙权限 |
| 录音同步、播放和导出 | 同步需要麦克风，已同步的录音可在手机上操作 |
| 文字闪念、本地日历和待办 | Android App |
| 录音转写、手机语音闪念 | 自建 Go 后端、私有腾讯云 COS、开通录音文件识别 2.0 的火山语音 API Key |
| 摘要、待办与日程建议 | 在 Agent 页面配置兼容的模型服务。可以复用已有转写并确认建议后再写入日历 |
| 账号、云端配置和 Agent 备份 | 账号与云端配置需要 Go 后端。密码加密的 Agent 文件备份可在本机使用 |

## 界面预览

截图来自运行中的 Android 应用，使用演示数据。

| 设备 | 闪念 | 日历 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/device.png" width="220" alt="尚未配对麦克风的设备首页"> | <img src="docs/screenshots/quick-notes.png" width="220" alt="闪念页与演示笔记"> | <img src="docs/screenshots/calendar.png" width="220" alt="月历与演示日程"> |

## 构建 Android 应用

准备 JDK 17、Android SDK Platform 35 和 Build-Tools 35.0.0。App 支持 Android 8.0（API 26）及以上。通过 Android Studio 配置 SDK，或设置 `ANDROID_HOME`，也可以在项目根目录的 `local.properties` 中填写 `sdk.dir`。

Windows PowerShell

```powershell
.\build.ps1 -IncludeTests
```

macOS / Linux

```sh
sh ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
```

调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。可以用 Android Studio 安装，或在设备连接后运行 `adb install -r app/build/outputs/apk/debug/app-debug.apk`。App 启动后即可使用本地功能。

## 配置云端服务

本地笔记、日历和设备控制可直接使用。账号和云端配置需要 Go 后端。语音闪念和录音转写还需要私有 COS 和火山语音。摘要、待办及日程建议由单独配置的 Agent 模型生成。

| 服务配置 | Agent 模型配置 |
| :---: | :---: |
| <img src="docs/screenshots/service-settings.png" width="240" alt="填写后端根地址和火山语音 API Key 的服务配置页"> | <img src="docs/screenshots/agent-settings.png" width="240" alt="自定义 Agent 的协议、API 密钥和模型字段"> |

### 1. 启动 Go 后端并连接 App

使用与 App 同版本的后端和 Go 1.27 或更高版本。Windows 可在项目根目录执行以下命令，首次运行会生成私有的 `backend/.env`、数据库密码和数据加密主密钥。

```powershell
cd backend
.\run.ps1 -Init
```

已有 `.env` 时运行 `.\run.ps1`。macOS 和 Linux 的启动命令见 [Go 后端 README](backend/README.md)。

- **本地调试**。在电脑上打开 `http://127.0.0.1:8080/readyz`。返回 `{"status":"ready"}` 后，在另一个终端运行 `adb reverse tcp:8080 tcp:8080`。在 Android 调试版的 **设置 → 服务配置 → 后端地址** 填写 `http://127.0.0.1:8080` 并保存。
- **线上部署**。在 `backend/.env` 中将 `PUBLIC_BASE_URL` 改成你的 HTTPS 根地址。在 `backend/` 执行 `docker compose up -d --build`，由 Compose 启动生产模式的后端和 PostgreSQL。使用 HTTPS 反向代理将请求转发至宿主机的 `127.0.0.1:8080`。先访问公网地址下的 `/readyz`，再把该 HTTPS 根地址填入 App，例如 `https://notes.example.com`。地址只填到域名和可选端口。数据库和对应的 `DATA_ENCRYPTION_KEY` 应一起备份。见 [部署指南](backend/DEPLOYMENT.md)。

保存后可在 **个人中心** 注册或登录。校验账号和配置备份时，可先跳过 COS 和火山设置。

### 2. 给后端配置私有腾讯云 COS

在腾讯云创建标准 COS 存储桶，并选择**私有读写**。复制带 APPID 和地域的默认桶域名。本版本接收形如 `<BucketName-APPID>.cos.<Region>.myqcloud.com` 的 HTTPS 域名。为后端使用的身份授予指定桶内 `shiguang-asr-temp/*` 的 `cos:PutObject`、`cos:GetObject`、`cos:HeadObject` 和 `cos:DeleteObject` 权限。见 [存储桶创建](https://cloud.tencent.com/document/product/436/14106)和 [COS 授权策略](https://cloud.tencent.com/document/product/436/31923)。

把下面的字段补进后端的 `.env`，用自己的桶域名和凭据替换示例值，再重启服务。Docker Compose 部署更新环境变量后可在 `backend/` 重跑 `docker compose up -d`。

```dotenv
COS_BUCKET_URL=https://example-audio-1234567890.cos.ap-shanghai.myqcloud.com
COS_SECRET_ID=YOUR_COS_SECRET_ID
COS_SECRET_KEY=YOUR_COS_SECRET_KEY
COS_SESSION_TOKEN=
```

`COS_BUCKET_URL` 填桶的根地址，省略路径、结尾斜杠和签名参数。使用临时凭据时，同时填写配套的 `COS_SESSION_TOKEN`。这些字段只在服务器配置。

### 3. 开通火山语音并配置 API Key

在豆包语音控制台切到你要使用的项目，开通**录音文件识别标准版 2.0**（`volc.seedasr.auc`），再从该项目的 API Key 管理页创建或获取 Key。见 [控制台指引](https://docs.volcengine.com/docs/doubao-voice/console-guidance?lang=zh)和 [录音文件识别接入说明](https://docs.volcengine.com/docs/doubao-voice/access-must-read-1?lang=zh)。

| 使用方式 | 在哪里填写 |
| --- | --- |
| 使用个人额度 | App 的 **设置 → 服务配置 → 火山语音 API Key**，填入后保存 |
| 使用部署者额度 | 在后端 `.env` 设置 `VOLC_ASR_API_KEY`，重启后端，在 App 留空或移除个人 Key |

切换后端会清除之前保存的个人 Key。App 通过签名链接将转写音频上传到后端配置的私有 COS，火山语音从 COS 读取临时音频。手机通过 Android Keystore 保护个人 Key，启动识别任务时将它发给所选后端。后端按任务加密保存 Key，任务结束后清除该任务的 Key。

### 4. 配置 Agent 模型

打开 **设置 → Agent 配置**，点击 **＋**，在 **配置类型** 选择提供方，接入兼容接口时选 **自定义**。填写配置名称、模型服务的 API Key 和 HTTPS API Base。使用自定义类型时，按提供方选择 **Chat Completions**、**Responses** 或 **Anthropic Messages**。App 会自动拼接相应的接口路径。例如提供方的完整接口是 `https://api.example.com/v1/chat/completions`，API Base 填 `https://api.example.com/v1`。展开 **模型列表**，点击 **添加模型**，填写提供方的模型 ID，选中 **用于内容分析**，保存后在 Agent 列表选用这条配置。

### 联调和常见问题

| 现象 | 检查项 |
| --- | --- |
| App 连不上后端 | 先在电脑验证 `/readyz`。调试版检查 `adb reverse --list`。线上检查证书、代理转发和 App 填写的根地址 |
| 提示临时存储未配置或 COS 返回 403 | 确认桶根地址、CAM 权限、Key 和临时令牌是否配套有效。保留桶的私有访问设置 |
| 提示识别尚未配置或鉴权失败 | 检查个人 Key 或后端默认 Key，以及同一项目是否已开通标准版 2.0 |
| 摘要请求返回 401 或 404 | 检查模型服务自己的 Key、模型 ID、API Base 和协议 |

`/readyz` 只验证数据库。要验证整条转写链路，可用一段不含隐私的短句录制语音闪念，确认转写结果出现在闪念页。

## 后续计划

- **公开预览版**。核查随仓发布的素材授权、补齐构建与测试流程、整理脱敏的蓝牙协议样本和机型兼容表。
- **录音可靠性**。扩大固件和 Android 机型覆盖，验证长录音、同步去重、断连恢复和任务重试。
- **日程与待办**。补齐多日历选择、双向同步中的冲突和删除规则，并验证权限变化后的行为。
- **转写与摘要**。探索更多可自建或离线的转写方案，改进第三方模型适配和失败提示。
- **使用体验**。完善英文应用界面和首次配置指引，提供可复现的公开演示数据。

可通过 Issue 报告问题，或通过 Pull Request 贡献改动。设备问题请注明 Android 版本、手机型号、麦克风固件版本和复现步骤。实现记录与待办见 [OpenSpec](openspec/changes/initial-android-release/tasks.md)，后端接口见 [API 文档](backend/API.md)。

## 许可证

项目代码采用 [MIT 许可证](LICENSE)。第三方组件和素材遵循各自的许可条款。随应用分发的 Fusion Pixel 字体采用 [SIL Open Font License 1.1](app/src/main/assets/licenses/fusion-pixel-OFL.txt)。
