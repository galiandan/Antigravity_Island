## Antigravity 岛 v0.6.0

> [!NOTE]
> 本版本与 `v0.5.0` 使用同一正式 Release 签名密钥，**可直接覆盖升级**。

### 伴生 App 全面接入官方 Miuix 0.9.1
- **彻底移除 Material 3 与手搓仿制组件**：改用官方 [`compose-miuix-ui/miuix`](https://github.com/compose-miuix-ui/miuix) `0.9.1`（`miuix-ui`、`miuix-preference`、`miuix-icons`、`miuix-blur`），原汁原味还原小米澎湃 OS 视觉与交互体验。
- **原生毛玻璃与物理动效**：顶栏与底栏接入 AGSL 实时 `textureBlur` 毛玻璃；可折叠大标题 `TopAppBar` 配合 `MiuixScrollBehavior`；列表支持 `overScrollVertical()` 阻尼回弹与 `scrollEndHaptic()` 触底震感；底部支持 `HorizontalPager` 左右滑切页面。
- **澎湃原生组件细节**：
  - 状态页采用高亮蓝/警示状态 Hero 卡片与无分割线平滑圆角 `Card`。
  - 设置页使用原生 `SwitchPreference`、`OverlaySpinnerPreference`（岛内动效）、`OverlayDropdownPreference`（外侧流光 / 自动收起时间）、`ArrowPreference` 与 `OverlayDialog` + `TextField`（自定义渠道匹配）。
  - 顶栏菜单与确认弹窗使用 `OverlayIconDropdownMenu` 与 `OverlayDialog`。
  - 日志页顶部集成 `TabRowWithContour` 胶囊分段切换。
- **轻量化打包**：移除 `androidx.compose.material3` / `material-icons-extended` 及冗余 `libandroidx.graphics.path.so`。
- **校验**：本次 Release 附件附带 `SHA256SUMS.txt`，可核对安装包完整性。
