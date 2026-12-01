# Proposal

## Why

需要将已有界面原型与 Mic Pro 协议实验成果整合成独立 Android 应用，完成设备录音、日历及 AI 整理闭环。

## What Changes

- 提供 Mic Pro 发现、连接、状态、录音控制、设备配置和墨水屏管理。
- 支持设备录音列表、发现新录音后自动同步、播放和导出。
- 提供 App 内日历及待办管理，获得权限后双向同步系统日历；通过独立配置的云端语音转写服务转写录音，并使用 Agent 分析，生成摘要、待办和日程候选，发送云端前征得确认。
- 提供 Agent 配置、官方登录授权入口与第三方 API 配置；各厂商的真实授权支持需另行验证。
- 提供闪念入口，将底部输入内容或手机录音转写结果记录为闪念。
- 提供通知、权限、设备信息及仅包含 Agent 配置和 API Key 的密码加密备份。

## Capabilities

### New Capabilities

- `device-control`: 蓝牙连接、设备状态、配置、录音控制与墨水屏。
- `recording-library`: 录音列表、同步、播放和导出。
- `quick-notes`: 文字和手机语音转写闪念。
- `calendar-tasks`: 日程与待办管理。
- `agent-analysis`: 模型配置及录音分析。
- `app-settings-backup`: 应用设置与加密配置备份。

### Modified Capabilities

无：当前项目尚无既有 OpenSpec 规格。

## Impact

新增 Android 项目、BLE 协议层、本地数据与媒体存储、转写及模型服务适配、加密备份。既有 HTML 和实验客户端位于原工作区，作为设计与协议证据；用户录音、设备标识与 API Key 均需妥善处理。
