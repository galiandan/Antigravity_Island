## Antigravity 岛 v1.0.0

首个正式稳定版，经过 HyperOS 4（Android 17）真机多轮打磨后正式发布！

### 本次更新
- **全新「白瓷实景超级岛」应用图标**：采用多密度透明液态玻璃前景 PNG（`hdpi`～`xxxhdpi`）+ 珠光白陶瓷自适应背景，正面呈现 Antigravity 标志与 HyperOS 4 超级岛流光胶囊；同步更新安全区单色镂空主题图标（Monochrome）及精准拱形 24dp 通知小图标。
- **工程与文档正式化**：清理预发布版本号标记，完整通过 Kotlin 零警告编译、40/40 单元测试、`aapt2`、正式 Release 签名与 DEX API 边界校验。

### 核心特性一览
- **原位注岛 · 零跨进程 Bridge**：发端注入 `miui.focus.param` / `miui.focus.pics`，保留原通知归属、`PendingIntent` 与分组；SystemUI 管线兜底监听。
- **单包最小白名单放行**：仅放行 `com.google.android.apps.antigravity` 与模块自测通知，不做全局解锁。
- **胶囊与卡片样式**：左图标 + 分态标签（自动居中、多任务 `×N` 角标对齐系统活跃通知），右标题按视觉宽度智能截断，展开卡片清爽无多余圆点；可调自动消失时间与锁屏/AOD 脱敏。
- **低功耗与高性能**：息屏/省电自动暂停帧调度（0 唤醒、0 绘图）；`BaseDexClassLoader` 插件监听在捕获目标插件后自动 `unhook()`；无静态广播接收器。
- **官方 Miuix `0.9.1` 伴生 App**：毛玻璃顶底栏、阻尼回弹、可折叠大标题、滑切导航，设置页内置即时预览。
- **正式签名与自动化发布**：`SHA256SUMS.txt` 完整性校验，主仓库发版自动同步至官方 `Xposed-Modules-Repo`（`10-1.0.0`）。

### 升级说明
- **`v0.6.1` / `v0.6.2` 用户**：可直接覆盖安装，保留全部配置与作用域。
- **`v0.6.0` 及更早版本用户**：因包名已规范迁移至 `io.github.galiandan.antigravityisland`，请先卸载旧包一次再安装本版本，并在 Vector / LSPosed 管理器中重新勾选作用域。
