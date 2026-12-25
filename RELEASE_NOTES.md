## Antigravity 岛 v0.6.2

### 本次更新
- **全新应用图标与通知图标**：重绘自适应启动图标（珠光白陶瓷底色 + 虹彩流光悬浮拱弧 + 黑曜石液态玻璃超级岛胶囊），新增符合 Android 14–17 安全区的独立单色主题图标（Monochrome），并同步升级 24dp 通知小图标与兜底品牌图标。
- **自动同步至官方 Xposed 模块仓库**：GitHub Actions 发版工作流新增 `Xposed-Modules-Repo` 自动同步步骤，主仓库发版后自动按 `<versionCode>-<versionName>` 上传 APK（先建草稿、传完附件再正式发布，确保 XposedBot 校验稳定通过）。
- **校验**：本次 Release 附件附带 `SHA256SUMS.txt`，可核对安装包完整性。

### 升级说明
- **`v0.6.1` 用户**：可直接覆盖安装，保留全部配置与作用域。
- **`v0.6.0` 及更早版本用户**：因包名已在 `v0.6.1` 迁移至 `io.github.galiandan.antigravityisland`，请先卸载旧包一次再安装本版本并重新勾选作用域。
