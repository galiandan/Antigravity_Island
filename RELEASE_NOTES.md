## Antigravity_Island v0.4.0（反重力岛）

### 本版更新
- **伴生 App 全面换装 HyperOS / Miuix 原生风格**
  - 浅色 `#F7F7F7` 底 + `#FFFFFF` 纯白无边框圆角卡片，深色 `#000000` OLED 纯黑底 + `#1A1A1C` 卡片，统一澎湃蓝 `#3482FF` 点缀。
  - 新增 `MiuixComponents.kt`：无边框 `18dp` 圆角卡片、弹性胶囊开关、灰底白块分段切换器、填充式输入框、`24dp` 圆角双按钮弹窗。
  - 顶栏改为可折叠大标题 `LargeTopAppBar`（「Antigravity 岛」/「设置」/「日志」），搭配极简扁平底栏。
  - 零额外依赖膨胀，Release APK 体积保持精简。
- **延续 v0.3.1 细节优化**
  - 去掉展开卡片标题中 `已完成` 后面的间隔点 `·`。
  - 精简全部界面文案，去除冗余符号与生硬技术描述。

### 安装与升级
1. 下载并安装 `app-release.apk`（`versionCode = 5`）。
2. 在 **Vector / LSPosed 管理器** 中启用 **Antigravity 岛**，勾选作用域 `com.android.systemui`（必选）与 `com.google.android.apps.antigravity`（推荐）。
3. 在 App 右上角授权 Root 后 **重启系统界面**（或重启手机）。
4. 若从 v0.1 / v0.2 覆盖升级，建议在「设置 → 调试」确认关闭 **抓取原始通知字段** 和 **详细日志** 以保持最佳待机功耗。
