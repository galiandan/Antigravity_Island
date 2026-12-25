# Antigravity_Island（反重力岛）

[![Release](https://img.shields.io/github/v/release/galiandan/Antigravity_Island?style=flat-square&color=3482FF)](../../releases/latest)
[![Xposed Repo](https://img.shields.io/badge/Xposed_Modules_Repo-io.github.galiandan.antigravityisland-2563EB?style=flat-square)](https://modules.lsposed.org/module/io.github.galiandan.antigravityisland)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg?style=flat-square)](LICENSE)
![Platform](https://img.shields.io/badge/HyperOS%204-Android%2017-orange?style=flat-square)
![Framework](https://img.shields.io/badge/libxposed-API%20102-blue?style=flat-square)

面向 **Xiaomi HyperOS 4（Android 17）** 的 **Vector / LSPosed（`libxposed` API 102）** 原位超级岛模块，将 **Google Antigravity Mobile**（`com.google.android.apps.antigravity`）的真实通知原位增强为小米超级岛胶囊与展开卡片（`miui.focus.param` `param_v2` + `param_island`）。

> 仅作用于 `com.google.android.apps.antigravity`（与模块内自测通知），不劫持、不解锁其他应用。

## 核心特性

- **原位注岛 · 零跨进程 Bridge**
  - 发端（`com.google.android.apps.antigravity`）在 `NotificationManager.notify*` 阶段克隆并原位注入 `miui.focus.param` / `miui.focus.pics`；SystemUI 管线（`MiuiBaseNotifUtil.generateInnerNotifBean`）兜底监听。
  - 通知 100% 归属 Antigravity，原 `PendingIntent` 跳转、分组、通知栏展示无损保留。
- **单包最小白名单放行**
  - `FocusPermissionBypass` 仅对 `com.google.android.apps.antigravity` 与模块自测通知放行 HyperOS 4 焦点/超级岛白名单校验（`NotificationSettingsManager`、`FocusNotifUtils`、`SignatureChecker`、`NotificationProviderPublic`），不做全局解锁。
- **清晰简洁的胶囊与卡片样式**
  - 左侧：Antigravity 圆角图标 + 分态彩色标签（**需回复** 蓝、**待审批** 琥珀、**已完成** 绿），支持在 Logo 与挖孔之间自动居中。
  - 多任务同时待处理时，左侧自动显示 `需回复×2` / `待审批×2` 角标（可在「设置 → 行为」关闭），并对齐系统 `activeNotifications` 防止计数残留。
  - 右侧：按视觉宽度智能截断（中文算 2、英文/数字算 1，上限 16 单位），中英文标题都能充分利用胶囊空间。
  - 展开卡片采用简洁的 `已完成 <标题>` / `需回复 <标题>` 样式（无多余圆点分隔符）。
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
- **官方 Miuix 0.9.1 伴生 App（v0.6.0）**
  - 完全移除 Material 3，接入官方 `top.yukonga.miuix.kmp`（`miuix-ui` / `miuix-preference` / `miuix-icons` / `miuix-blur` `0.9.1`），还原澎湃 OS 原生圆角卡片、可折叠大标题、AGSL `textureBlur` 毛玻璃顶底栏、`overScrollVertical` 阻尼回弹、`OverlaySpinnerPreference` / `OverlayDropdownPreference` / `OverlayDialog` / `TabRowWithContour` 及 `HorizontalPager` 滑切导航。
  - 「设置」页顶栏与「外观与动效」卡片内置即时预览入口，调整动效与流光无需切回「状态」页。
- **低功耗与高性能设计（v0.3.0 / v0.5.0）**
  - 自研省电帧调度循环（慢呼吸/极光 ~30fps、扫光活跃期 ~60fps、静息期最长 `400ms` 零重绘），**息屏或开启省电模式自动暂停（0 唤醒、0 绘图）**。
  - `BaseDexClassLoader` 插件监听在捕获主管道、超级岛与焦点通知插件后自动 `unhook()`，消除后续加载主题/WebView 时的拦截开销。
  - 移除静态广播接收器，后台来通知不再冷启动或唤醒模块 App；打开 App 时采用单条批量广播 + `500ms` 异步防抖落盘。
  - `WeakHashMap` 线程安全反射缓存、120Hz 热路径无锁短路、非目标应用不创建槽位也不挂布局监听。
  - 日常默认关闭原始字段抓包，零额外解析开销。

## 环境要求

- **设备与系统**：Xiaomi HyperOS 4（Android 17 / API 37，已于 `25060RK16C (dali)` 真机验证）；`minSdk = 34`
- **框架**：Vector 2.2+（或支持 `libxposed` API 101/102 的 LSPosed 分支）
- **目标应用**：Google Antigravity Mobile（`com.google.android.apps.antigravity`）

## 安装与使用

> **从 v0.6.0 及更早版本升级注意**：`v0.6.1` 起为适配 `Xposed-Modules-Repo` 官方仓库收录规则，包名已规范迁移至 `io.github.galiandan.antigravityisland`（`v0.5.0` 起使用正式 Release 签名）。旧包用户请先卸载旧版本再安装新版并重新启用作用域；后续版本均可直接覆盖升级。

1. 从 [Releases](../../releases/latest) 下载最新版 `app-release.apk` 并安装（或在 LSPosed / Vector 仓库列表中搜索安装）。
2. 打开 **Vector / LSPosed 管理器** → 启用 **Antigravity 岛** → 确认勾选以下作用域：
   - `com.android.systemui`（必选；管理器默认隐藏系统应用，可打开「显示系统应用」后勾选，或直接在模块 App 内点击 **一键申请缺失作用域**）
   - `com.google.android.apps.antigravity`（推荐，用于发端原位注岛）
3. 点击模块 App 主界面右上角 **重启图标**（授权 Root 后选择 **重启系统界面**），或手动重启一次手机。
4. 打开 **Antigravity 岛 → 状态**：
   - 确认 SystemUI 与白名单放行已挂载。
   - 授予通知权限后，可点击 **待回复** / **已完成** 直接体验超级岛效果，再到 **设置** 中调整自动消失时长、岛内动效样式、外侧流光强度与多任务计数开关（设置页可直接预览）。
5. 如需排查问题，可在 **设置** 底部临时开启 **抓取原始通知字段**，并在 **日志** 页复制完整诊断报告；日常建议保持关闭。

## 本地构建与发布

环境要求：JDK 17+、Android SDK 37（`platforms;android-37.0`、`build-tools;37.0.0`）、Gradle 9.6.1 / AGP 9.2.1。

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleRelease
```

若本地存在 `keystore.properties`（或环境变量 `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`），`assembleRelease` 会自动使用正式密钥签名；否则自动回退至 debug 签名以便第三方贡献者本地调试。

维护者发布新版本可使用内置校验脚本（单测 → 正式签名打包 → `aapt2`/`apksigner`/DEX 校验 → 推送 `release-assets` → 打 tag 触发 GitHub Actions 秒级发布）：

```bash
./scripts/release.sh --dry-run   # 仅本地校验与打包
./scripts/release.sh             # 校验并推送 release-assets 与版本 tag
```

若在 GitHub 仓库 Secrets 中配置了 `XPOSED_REPO_TOKEN`（勾选 `public_repo` 的 Classic PAT），Actions 在发布主仓库 Release 后会自动同步至 `Xposed-Modules-Repo/io.github.galiandan.antigravityisland`（按 `<versionCode>-<versionName>` 打标并先上传 APK 再正式发布）。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
