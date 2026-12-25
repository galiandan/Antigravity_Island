# Antigravity_Island（反重力岛）

面向 **Xiaomi HyperOS 4（Android 17）** 的 **Vector / LSPosed（`libxposed` API 102）** 原位超级岛模块，将 **Google Antigravity Mobile**（`com.google.android.apps.antigravity`）的真实通知原位增强为小米超级岛胶囊与展开卡片（`miui.focus.param` `param_v2` + `param_island`）。

> 仅作用于 `com.google.android.apps.antigravity`（与模块内自测通知），不劫持、不解锁其他应用。

## 核心特性

- **原位注岛 · 零跨进程 Bridge**
  - 发端（`com.google.android.apps.antigravity`）在 `NotificationManager.notify*` 阶段克隆并原位注入 `miui.focus.param` / `miui.focus.pics`；SystemUI 管线（`MiuiBaseNotifUtil.generateInnerNotifBean`）兜底监听。
  - 通知 100% 归属 Antigravity，原 `PendingIntent` 跳转、分组、通知栏展示无损保留。
- **单包最小白名单放行**
  - `FocusPermissionBypass` 仅对 `com.google.android.apps.antigravity` 与模块自测通知放行 HyperOS 4 焦点/超级岛白名单校验（`NotificationSettingsManager`、`FocusNotifUtils`、`SignatureChecker`、`NotificationProviderPublic`），不做全局解锁。
- **清晰简洁的胶囊与卡片样式**
  - 左侧：Antigravity 圆角图标 + 分态彩色标签（**需回复** 蓝 / 琥珀、**已完成** 绿），支持在 Logo 与挖孔之间自动居中。
  - 右侧：原通知标题/摘要内容。
  - 统一可调自动消失时间（默认 `20s`，支持 `10 / 15 / 20 / 30 / 60s / 常驻`），到期仅收起顶部岛，保留通知栏消息；修复同 key 重复通知无法再次上岛的问题。
  - 支持锁屏与 AOD 息屏岛隐私脱敏。
- **克制且协调的岛内/外侧动效**
  - 外侧原生 AGSL 流光支持 4 档强度（`关闭 / 微光 / 适中 / 明亮`，默认柔和 `微光`）。
  - 岛内提供 4 档可选样式：
    - **关闭**
    - **静谧呼吸（推荐默认）**：柔和内光 + 1dp 内描边呼吸 + 轻微 Logo 轻浮
    - **同步扫光**：单束物理对齐的斜向光波同步拂过玻璃、Logo、左状态字与右标题
    - **星云极光**：单一旋转光源将 1dp 描边高光与光球锁定至同一角度
  - 展开/收起支持原生 Folme 弹性过渡。
- **低功耗与高性能设计（v0.3.0）**
  - 自研省电帧调度循环（慢呼吸/极光 ~30fps、扫光活跃期 ~60fps、静息期最长 `400ms` 零重绘），**息屏或开启省电模式自动暂停（0 唤醒、0 绘图）**。
  - 移除静态广播接收器，后台来通知不再冷启动或唤醒模块 App；打开 App 时采用单条批量广播 + `500ms` 异步防抖落盘。
  - `WeakHashMap` 线程安全反射缓存、120Hz 热路径无锁短路、非目标应用不创建槽位也不挂布局监听。
  - 日常默认关闭原始字段抓包，零额外解析开销。

## 环境要求

- **设备与系统**：Xiaomi HyperOS 4（Android 17 / API 37，已于 `25060RK16C (dali)` 真机验证）；`minSdk = 34`
- **框架**：Vector 2.2+（或支持 `libxposed` API 101/102 的 LSPosed 分支）
- **目标应用**：Google Antigravity Mobile（`com.google.android.apps.antigravity`）

## 安装与使用

1. 从 [Releases](../../releases) 下载最新版 `app-release.apk` 并安装（或在 LSPosed / Vector 仓库列表中搜索安装）。
2. 打开 **Vector / LSPosed 管理器** → 启用 **Antigravity 岛** → 确认勾选以下作用域：
   - `com.android.systemui`（必选；管理器默认隐藏系统应用，可打开「显示系统应用」后勾选，或直接在模块 App 内点击 **一键申请缺失作用域**）
   - `com.google.android.apps.antigravity`（推荐，用于发端原位注岛）
3. 点击模块 App 主界面右上角 **重启图标**（授权 Root 后选择 **重启系统界面**），或手动重启一次手机。
4. 打开 **Antigravity 岛 → 总览**：
   - 确认 SystemUI 与白名单放行已挂载。
   - 授予通知权限后，可点击 **待回复** / **已完成** 直接体验超级岛效果，再到「规则」中调整自动消失时长、岛内动效样式和外侧流光强度。
5. 如需排查问题，可在「规则」底部临时开启 **抓取 Antigravity 原始通知字段**，并在「抓包」页复制完整诊断报告；日常建议保持关闭。

## 本地构建

环境要求：JDK 17+、Android SDK 37（`platforms;android-37.0`、`build-tools;37.0.0`）、Gradle 9.6.1 / AGP 9.2.1。

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleRelease
```

产物位于：
- `app/build/outputs/apk/release/app-release.apk`（R8 压缩精简版）
- `app/build/outputs/apk/debug/app-debug.apk`
