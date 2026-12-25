## Antigravity 岛 v0.6.1

> [!IMPORTANT]
> **包名变更提示（适配官方 LSPosed / Vector 模块仓库收录）**：本版本将 `applicationId` 从 `io.github.antigravityisland` 迁移至 **`io.github.galiandan.antigravityisland`**。若你此前安装的是 `v0.6.0` 及更早版本，请**卸载旧包一次**再安装本版本，并在 Vector / LSPosed 管理器中重新启用模块与勾选作用域。

### 本次更新
- **包名规范化**：`applicationId`、IPC Action 及归属标记统一迁移至 `io.github.galiandan.antigravityisland`，满足 `Xposed-Modules-Repo` 的 `io.github.<username>.*` 归属校验规则（`AndroidManifest.xml` 组件使用显式完整类名）。
- **发版校验增强**：`scripts/release.sh` 新增 `aapt2` 对 `applicationId` 的一致性校验。
- **保留全部 v0.6.0 特性**：官方 `Miuix 0.9.1` 伴生 App（原生毛玻璃顶底栏、阻尼回弹、可折叠大标题、滑切导航）、正式 Release 签名、视觉宽度截断、多任务角标、自动卸载插件监听。
- **校验**：本次 Release 附件附带 `SHA256SUMS.txt`，可核对安装包完整性。
