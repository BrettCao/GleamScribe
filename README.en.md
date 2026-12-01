# GleamScribe · 拾光随记

[中文](README.md) · English

GleamScribe is an Android app for recording and note-taking. It pairs with a Mic Pro microphone to sync recordings to your phone and turn them into editable transcripts, summaries, and action items. Device controls, the recording library, text notes, and the local calendar work without cloud services.

The project is in early development. Bluetooth features target the Insta360 Mic Pro. Compatibility with other hardware, firmware, and Android devices needs more testing. This is an independent project with no affiliation with Insta360.

## Features

| Feature | Requirements |
| --- | --- |
| Bluetooth pairing, onboard recording controls, device settings, and display artwork | Mic Pro and Bluetooth permission |
| Recording sync, playback, and export | Mic Pro for sync, with playback and export available for recordings on the phone |
| Quick text notes, local calendar, and to-dos | Android app |
| Recording transcription and voice notes | Self-hosted Go backend, private Tencent Cloud COS bucket, and a Volcengine Speech API key with Recording File Recognition 2.0 enabled |
| Summaries, action items, and event suggestions | A compatible model configured in the Agent tab. Reuse existing transcripts and review suggestions before adding them to the calendar |
| Accounts, cloud configuration, and Agent backups | Go backend for accounts and cloud configuration. Password-encrypted Agent backups work locally |

## Screenshots

Captured from the running Android app with demo data.

| Device | Quick notes | Calendar |
| :---: | :---: | :---: |
| <img src="docs/screenshots/device.png" width="220" alt="Device home before pairing a microphone"> | <img src="docs/screenshots/quick-notes.png" width="220" alt="Quick notes with demo entries"> | <img src="docs/screenshots/calendar.png" width="220" alt="Monthly calendar and demo events"> |

## Build the Android app

Install JDK 17, Android SDK Platform 35, and Build-Tools 35.0.0. The app supports Android 8.0 (API 26) and later. Configure the SDK in Android Studio, set `ANDROID_HOME`, or set `sdk.dir` in `local.properties` at the project root.

Windows PowerShell

```powershell
.\build.ps1 -IncludeTests
```

macOS / Linux

```sh
sh ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. Install it from Android Studio or run `adb install -r app/build/outputs/apk/debug/app-debug.apk` with a device connected. Local features are available on first launch.

## Set up cloud services

Local notes, the calendar, and device controls work without setup. Accounts and cloud configuration require the Go backend. Voice notes and recording transcription also require a private COS bucket and Volcengine Speech. A separately configured Agent model produces summaries, action items, and event suggestions.

| Service configuration | Agent model configuration |
| :---: | :---: |
| <img src="docs/screenshots/service-settings.png" width="240" alt="Service configuration with fields for the backend URL and Volcengine Speech API key"> | <img src="docs/screenshots/agent-settings.png" width="240" alt="Custom Agent editor with protocol, API key, and model fields"> |

### 1. Start the Go backend and connect the app

Use the backend from the same release as the app and Go 1.27 or later. On Windows, run these commands from the project root. First-time setup creates a private `backend/.env` with a database password and a data encryption key.

```powershell
cd backend
.\run.ps1 -Init
```

Run `.\run.ps1` if `.env` already exists. For macOS and Linux commands, see the [Go backend README](backend/README.md).

- **Local debugging.** Open `http://127.0.0.1:8080/readyz` on your computer. Once it returns `{"status":"ready"}`, run `adb reverse tcp:8080 tcp:8080` in another terminal. In the Android debug build, open **设置 → 服务配置 → 后端地址** (Settings → Service configuration → Backend URL), enter `http://127.0.0.1:8080`, and save.
- **Production.** Set `PUBLIC_BASE_URL` in `backend/.env` to your public HTTPS base URL. Run `docker compose up -d --build` from `backend/` to start the backend in production mode with PostgreSQL. Configure an HTTPS reverse proxy to forward requests to `127.0.0.1:8080` on the host. Check `/readyz` at the public address, then save the HTTPS origin in the app, for example `https://notes.example.com`. Enter the hostname and optional port in the URL. Back up the database together with its `DATA_ENCRYPTION_KEY`. See the [deployment guide](backend/DEPLOYMENT.md).

After saving, open **个人中心** (Account) to register or sign in. You can verify account access and cloud configuration before setting up COS and Volcengine.

### 2. Configure a private Tencent Cloud COS bucket

Create a standard COS bucket with **private read/write** access. Copy the default bucket hostname, including its APPID and region. This version accepts HTTPS endpoints in the form `<BucketName-APPID>.cos.<Region>.myqcloud.com`. Grant the backend identity `cos:PutObject`, `cos:GetObject`, `cos:HeadObject`, and `cos:DeleteObject` on objects under `shiguang-asr-temp/*` in that bucket. See Tencent Cloud's [bucket setup](https://cloud.tencent.com/document/product/436/14106) and [COS access policies](https://cloud.tencent.com/document/product/436/31923).

Add these fields to the backend's `.env`, replace the example values with your bucket and credentials, and restart the service. For a Docker Compose deployment, run `docker compose up -d` again from `backend/` after editing the environment variables.

```dotenv
COS_BUCKET_URL=https://example-audio-1234567890.cos.ap-shanghai.myqcloud.com
COS_SECRET_ID=YOUR_COS_SECRET_ID
COS_SECRET_KEY=YOUR_COS_SECRET_KEY
COS_SESSION_TOKEN=
```

Set `COS_BUCKET_URL` to the bucket origin, without an object path, trailing slash, or signature parameters. For temporary credentials, include their matching `COS_SESSION_TOKEN`. Configure these fields on the server.

### 3. Enable Volcengine Speech and configure an API key

In the Doubao Speech console, select your project, enable **Standard Recording File Recognition 2.0** (`volc.seedasr.auc`), and create or retrieve an API key from that project's API key management page. See the [Volcengine console guide](https://docs.volcengine.com/docs/doubao-voice/console-guidance?lang=zh) and [recording recognition guide](https://docs.volcengine.com/docs/doubao-voice/access-must-read-1?lang=zh).

| Quota | Where to configure it |
| --- | --- |
| Personal quota | Enter the key in **设置 → 服务配置 → 火山语音 API Key** (Settings → Service configuration → Volcengine Speech API Key) and save |
| Administrator quota | Set `VOLC_ASR_API_KEY` in the backend's `.env` and restart the backend. Leave the personal key unset or remove it in the app |

Changing the backend clears the previously saved personal key. The app uses a signed URL to upload audio to the backend's private COS bucket, and Volcengine reads the temporary audio from COS. Android Keystore protects the personal key on your phone. When starting a recognition task, the app sends the key to the selected backend, which encrypts it for that task and clears it when the task ends.

### 4. Configure an Agent model

Open **设置 → Agent 配置** (Settings → Agent configuration) and tap **＋**. Select the provider under **配置类型** (Configuration type) or choose **自定义** (Custom) for a compatible endpoint. Enter a name, the model provider's API key, and its HTTPS API Base. For a custom configuration, select **Chat Completions**, **Responses**, or **Anthropic Messages** according to the provider. The app appends the endpoint path. If the provider's full endpoint is `https://api.example.com/v1/chat/completions`, enter `https://api.example.com/v1`. Expand **模型列表** (Models), tap **添加模型** (Add model), enter the provider's model ID, select **用于内容分析** (Use for analysis), save, and activate the configuration in the Agent list.

### Verification and troubleshooting

| Symptom | What to check |
| --- | --- |
| The app cannot reach the backend | Check `/readyz` on your computer first. For debug builds, check `adb reverse --list`. For production, verify the certificate, proxy, and the origin saved in the app |
| Temporary storage is unavailable or COS returns 403 | Check the bucket origin, CAM permissions, and matching key and session token. Keep the bucket private |
| Recognition is unavailable or authentication fails | Check the personal or server key and confirm that Standard Recording File Recognition 2.0 is enabled for the same Volcengine project |
| A summary request returns 401 or 404 | Check the model provider's own key, model ID, API Base, and protocol |

`/readyz` checks database readiness. To test the full transcription pipeline, record a short voice note without personal information and confirm that the transcript appears in the quick notes tab.

## Roadmap

- **Public preview.** Review the rights for bundled assets, document reproducible builds and tests, and publish sanitized Bluetooth protocol samples and a compatibility matrix.
- **Recording reliability.** Test more firmware and Android devices, including long recordings, sync deduplication, reconnection, and retry behavior.
- **Calendar and to-dos.** Add calendar selection, define conflict and deletion behavior for two-way sync, and test permission changes.
- **Transcription and summaries.** Explore additional self-hosted or offline transcription options and improve model integrations and error feedback.
- **Onboarding and localization.** Improve first-run setup, add an English app interface, and provide reproducible demo data.

Issues and pull requests are welcome. For device issues, include your Android version, phone model, microphone firmware version, and steps to reproduce. See [OpenSpec](openspec/changes/initial-android-release/tasks.md) for implementation notes and [the API reference](backend/API.md) for backend endpoints.

## License

The project code is released under the [MIT License](LICENSE). Third-party components and assets follow their respective license terms. The bundled Fusion Pixel font is distributed under the [SIL Open Font License 1.1](app/src/main/assets/licenses/fusion-pixel-OFL.txt).
