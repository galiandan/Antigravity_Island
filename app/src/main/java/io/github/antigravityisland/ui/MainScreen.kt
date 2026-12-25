package io.github.antigravityisland.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.antigravityisland.AntigravityIslandApp
import io.github.antigravityisland.BuildConfig
import io.github.antigravityisland.SelfTestController
import io.github.antigravityisland.ServiceState
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.DiagnosticEntry
import io.github.antigravityisland.core.DiagnosticStore
import io.github.antigravityisland.core.DumpEntry
import io.github.antigravityisland.core.HookStatusSnapshot
import io.github.antigravityisland.core.HyperOsCompat
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.ModuleConfigSnapshot
import io.github.antigravityisland.core.RootShell
import io.github.antigravityisland.core.StatusBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    app: AntigravityIslandApp,
    hasNotifPermission: Boolean,
    onRequestNotifPermission: () -> Unit,
) {
    val serviceState by app.serviceState.collectAsState()
    val config by app.configState.collectAsState()
    val hookStatus by DiagnosticStore.status.collectAsState()
    val logs by DiagnosticStore.logs.collectAsState()
    val dumps by DiagnosticStore.dumps.collectAsState()
    val context = LocalContext.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var rootGranted by remember { mutableStateOf<Boolean?>(null) }
    var rootBusy by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var confirmRestartDialog by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val rootStatusText = when (rootGranted) {
        true -> "已授权"
        false -> "未授权"
        null -> "未检测"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Antigravity 岛", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text(
                            "HyperOS 4 通知上岛 · v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = !rootBusy,
                        ) {
                            Icon(Icons.Default.RestartAlt, contentDescription = "重启与 Root 菜单")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("授权 / 检测 Root 权限 ($rootStatusText)") },
                                onClick = {
                                    menuExpanded = false
                                    scope.launch {
                                        rootBusy = true
                                        try {
                                            val result = withContext(Dispatchers.IO) {
                                                RootShell.requestOrCheckRoot()
                                            }
                                            rootGranted = result.success
                                            val msg = if (result.success) {
                                                "Root 已授权 (${result.suBinary ?: "su"})"
                                            } else {
                                                "Root 未授权或不可用${result.stderr.takeIf(String::isNotBlank)?.let { ": $it" } ?: ""}"
                                            }
                                            DiagnosticStore.appendLocalLog("ROOT-01", msg)
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        } finally {
                                            rootBusy = false
                                        }
                                    }
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("重启系统界面 (SystemUI)") },
                                onClick = {
                                    menuExpanded = false
                                    confirmRestartDialog = "systemui"
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("重启 Antigravity") },
                                onClick = {
                                    menuExpanded = false
                                    scope.launch {
                                        rootBusy = true
                                        try {
                                            val auth = if (rootGranted == true) {
                                                null
                                            } else {
                                                withContext(Dispatchers.IO) { RootShell.requestOrCheckRoot() }
                                            }
                                            if (auth != null) {
                                                rootGranted = auth.success
                                                if (!auth.success) {
                                                    val msg = "Root 未授权或不可用"
                                                    DiagnosticStore.appendLocalLog("ROOT-ERR", "$msg: ${auth.stderr}")
                                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                    return@launch
                                                }
                                            }
                                            val result = withContext(Dispatchers.IO) {
                                                RootShell.forceStopAntigravity()
                                            }
                                            val msg = if (result.success) {
                                                "已强制停止 Antigravity"
                                            } else {
                                                "重启 Antigravity 失败 (exit=${result.exitCode}): ${result.stderr}"
                                            }
                                            DiagnosticStore.appendLocalLog("ROOT-02", msg)
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        } finally {
                                            rootBusy = false
                                        }
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("重启系统界面 + Antigravity") },
                                onClick = {
                                    menuExpanded = false
                                    confirmRestartDialog = "both"
                                },
                            )
                        }
                    }
                    IconButton(onClick = {
                        HyperOsCompat.invalidate()
                        app.refreshServiceState()
                        StatusBridge.requestLiveStatus(context)
                        Toast.makeText(context, "已刷新运行状态", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新状态")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text("总览") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Tune, contentDescription = null) },
                    label = { Text("规则") },
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.BugReport, contentDescription = null) },
                    label = { Text("抓包") },
                )
            }
        }
    ) { padding ->
        when (selectedTab) {
            0 -> HomeTab(
                modifier = Modifier.padding(padding),
                app = app,
                config = config,
                serviceState = serviceState,
                hookStatus = hookStatus,
                hasNotifPermission = hasNotifPermission,
                onRequestNotifPermission = onRequestNotifPermission,
            )
            1 -> SettingsTab(
                modifier = Modifier.padding(padding),
                config = config,
                serviceConnected = serviceState.connected,
                onUpdate = { transform -> app.updateConfig(transform) },
            )
            2 -> LogsTab(
                modifier = Modifier.padding(padding),
                serviceState = serviceState,
                hookStatus = hookStatus,
                logs = logs,
                dumps = dumps,
            )
        }
    }

    if (confirmRestartDialog != null) {
        val includeAg = confirmRestartDialog == "both"
        AlertDialog(
            onDismissRequest = { confirmRestartDialog = null },
            title = { Text("确认重启系统界面？") },
            text = {
                Text(
                    "将通过 Root 重启 com.android.systemui（状态栏和锁屏会短暂闪烁 1~2 秒）以重新加载模块钩子。" +
                        (if (includeAg) "同时会强制停止 Antigravity。" else "") +
                        "若尚未授予 Root，将弹出 Magisk / KernelSU 授权框。"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRestartDialog = null
                        scope.launch {
                            rootBusy = true
                            try {
                                val auth = if (rootGranted == true) {
                                    null
                                } else {
                                    withContext(Dispatchers.IO) { RootShell.requestOrCheckRoot() }
                                }
                                if (auth != null) {
                                    rootGranted = auth.success
                                    if (!auth.success) {
                                        val msg = "Root 未授权或不可用"
                                        DiagnosticStore.appendLocalLog("ROOT-ERR", "$msg: ${auth.stderr}")
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                }
                                val sysResult = withContext(Dispatchers.IO) {
                                    RootShell.restartSystemUi()
                                }
                                val agResult = if (includeAg) {
                                    withContext(Dispatchers.IO) { RootShell.forceStopAntigravity() }
                                } else {
                                    null
                                }
                                val logMsg = buildString {
                                    append("restartSystemUi ok=${sysResult.success} exit=${sysResult.exitCode}")
                                    if (sysResult.stderr.isNotBlank()) append(" err=${sysResult.stderr}")
                                    if (agResult != null) {
                                        append(" | forceStopAg ok=${agResult.success} exit=${agResult.exitCode}")
                                    }
                                }
                                DiagnosticStore.appendLocalLog("ROOT-03", logMsg)
                                val toastMsg = if (sysResult.success) {
                                    "已触发重启系统界面，正在等待重新挂载…"
                                } else {
                                    "重启失败 (exit=${sysResult.exitCode}): ${sysResult.stderr}"
                                }
                                Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                                delay(2_500)
                                HyperOsCompat.invalidate()
                                app.refreshServiceState()
                                StatusBridge.requestLiveStatus(context)
                            } finally {
                                rootBusy = false
                            }
                        }
                    },
                ) {
                    Text("确认重启")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestartDialog = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun HomeTab(
    modifier: Modifier,
    app: AntigravityIslandApp,
    config: ModuleConfigSnapshot,
    serviceState: ServiceState,
    hookStatus: HookStatusSnapshot,
    hasNotifPermission: Boolean,
    onRequestNotifPermission: () -> Unit,
) {
    val context = LocalContext.current
    val osName = remember { HyperOsCompat.osVersionName() }
    val islandSupported = remember { HyperOsCompat.supportsIsland() }
    val protocol = remember { HyperOsCompat.protocolVersion(context) }
    val agVersion = remember { queryAppVersion(context, Constants.ANTIGRAVITY_PKG) }

    val sysUiInScope = Constants.SYSTEMUI_PKG in serviceState.scopes
    val agInScope = Constants.ANTIGRAVITY_PKG in serviceState.scopes

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Hero framework & HyperOS 4 card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(ok = serviceState.connected && hookStatus.systemUiLoaded)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                serviceState.connected && hookStatus.systemUiLoaded -> "Vector 已连接 · SystemUI 已挂载"
                                serviceState.connected -> "Vector 已连接 · 等待 SystemUI 挂载"
                                else -> "未连接 Xposed 服务（请在 Vector 启用模块）"
                            },
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f))
                    InfoRow("框架", if (serviceState.connected) "${serviceState.frameworkName} ${serviceState.frameworkVersion} (API ${serviceState.apiVersion})" else "未连接")
                    InfoRow("系统环境", "$osName · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    InfoRow("超级岛协议", "支持=${if (islandSupported) "是" else "否"} · proto=$protocol")
                    InfoRow("Antigravity", agVersion ?: "未检测到安装")
                }
            }
        }

        // SystemUI live engine status card
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("引擎实时状态", fontWeight = FontWeight.SemiBold)
                    StatusCheckRow("SystemUI 进程加载", hookStatus.systemUiLoaded)
                    StatusCheckRow(
                        label = if (hookStatus.bypassDetail.isNotBlank()) {
                            "HyperOS 4 焦点白名单放行 (${hookStatus.bypassDetail})"
                        } else {
                            "HyperOS 4 焦点白名单放行"
                        },
                        ok = hookStatus.bypassHooked,
                    )
                    StatusCheckRow("Antigravity 发端原位注岛", hookStatus.antigravityAppHooked)
                    StatusCheckRow(
                        label = "SystemUI 管线兜底 (${if (hookStatus.pipelineHit) hookStatus.pipelineClass.substringAfterLast('.') else "监听模式"})",
                        ok = hookStatus.pipelineHit || hookStatus.systemUiLoaded,
                    )
                    if (hookStatus.lastUpdatedMs > 0L) {
                        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(hookStatus.lastUpdatedMs))
                        Text(
                            "最近回报 $ts · ${hookStatus.lastDetail}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Scope quick-check card
        if (serviceState.connected && (!sysUiInScope || !agInScope)) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("作用域检查", fontWeight = FontWeight.SemiBold)
                        Text(
                            "缺少作用域: " + listOfNotNull(
                                Constants.SYSTEMUI_PKG.takeIf { !sysUiInScope },
                                Constants.ANTIGRAVITY_PKG.takeIf { !agInScope },
                            ).joinToString("、"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "提示：Vector 手动作用域列表默认隐藏系统应用（系统界面），需打开「显示系统应用」才能看到，或直接点下方按钮申请。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = { app.requestMissingScopes() }) {
                            Text("一键申请缺失作用域")
                        }
                        if (serviceState.lastScopeMessage.isNotBlank()) {
                            Text(serviceState.lastScopeMessage, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // Notification permission banner
        if (!hasNotifPermission) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("需要通知权限才能运行自测", fontWeight = FontWeight.Medium)
                            Text("用于向系统投递自测超级岛通知", style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = onRequestNotifPermission) {
                            Text("授权")
                        }
                    }
                }
            }
        }

        // Self-test panel
        item {
            val timeoutLabel = if (config.islandTimeoutSec <= 0) "常驻" else "${config.islandTimeoutSec}s"
            val summaryParts = "自动消失：$timeoutLabel · 左字居中=${if (config.centerLeftText) "开" else "关"} · " +
                "岛内=${ModuleConfig.innerAnimLabel(config.innerAnimStyle)} · 外光=${ModuleConfig.outerGlowLabel(config.outerGlowLevel)}"
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("超级岛全链路自测", fontWeight = FontWeight.SemiBold)
                    Text(
                        "无需等待真实 Agent 任务，直接走 SystemUI 富化 → 白名单放行 → HyperOS 4 超级岛完整链路。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        summaryParts,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { SelfTestController.sendNeedsYou(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D4ED8)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("待回复", maxLines = 1)
                        }
                        Button(
                            onClick = { SelfTestController.sendFinished(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("已完成", maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = { SelfTestController.clearAll(context) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("清除自测", maxLines = 1)
                    }
                }
            }
        }

        // API 102 Hot Reload card
        if (serviceState.runningTargets.isNotEmpty()) {
            item {
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("API 102 运行中目标（热重载）", fontWeight = FontWeight.SemiBold)
                        serviceState.runningTargets.forEach { target ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(target.processName, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "PID ${target.pid} · ${target.stateLabel}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(onClick = { app.hotReloadTarget(target) }) {
                                    Text("热重载")
                                }
                            }
                        }
                        if (serviceState.lastReloadMessage.isNotBlank()) {
                            Text(serviceState.lastReloadMessage, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsTab(
    modifier: Modifier,
    config: ModuleConfigSnapshot,
    serviceConnected: Boolean,
    onUpdate: ((ModuleConfigSnapshot) -> ModuleConfigSnapshot) -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!serviceConnected) {
            item {
                Text(
                    "当前未连接 Vector 服务，修改仅本地暂存；连接后将自动同步至 RemotePreferences。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("总控与通知分流", fontWeight = FontWeight.SemiBold)
                    ToggleRow("启用模块总开关", "关闭后停止上岛及白名单放行", config.enabled) { v ->
                        onUpdate { it.copy(enabled = v) }
                    }
                    HorizontalDivider()
                    ToggleRow("Needs you（待审批 / 待回复）", "蓝/琥珀强调色，透传原通知内容", config.islandForNeedsYou) { v ->
                        onUpdate { it.copy(islandForNeedsYou = v) }
                    }
                    ToggleRow("Finished runs（已完成）", "绿色完成态，与待回复共用下方自动消失时长", config.islandForFinished) { v ->
                        onUpdate { it.copy(islandForFinished = v) }
                    }
                    ToggleRow("未识别渠道默认上岛", "抓包摸清真实 channelId 前建议保持开启", config.islandForUnknown) { v ->
                        onUpdate { it.copy(islandForUnknown = v) }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("超级岛行为与隐私", fontWeight = FontWeight.SemiBold)
                    ToggleRow(
                        "超级岛左侧文字居中",
                        "在 Logo 与摄像头挖孔之间居中对齐左侧状态标签（仅作用于 Antigravity）",
                        config.centerLeftText,
                    ) { v ->
                        onUpdate { it.copy(centerLeftText = v) }
                    }
                    Text("岛内动效样式", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        ModuleConfig.innerAnimDescription(config.innerAnimStyle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModuleConfig.INNER_ANIM_STYLES.forEach { style ->
                            FilterChip(
                                selected = config.innerAnimStyle == style,
                                onClick = { onUpdate { it.copy(innerAnimStyle = style) } },
                                label = { Text(ModuleConfig.innerAnimLabel(style)) },
                            )
                        }
                    }
                    Text("外侧流光强度", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "默认柔和微光，避免过亮影响观感；选「关闭」可仅保留岛内动效",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModuleConfig.OUTER_GLOW_LEVELS.forEach { level ->
                            FilterChip(
                                selected = config.outerGlowLevel == level,
                                onClick = { onUpdate { it.copy(outerGlowLevel = level) } },
                                label = { Text(ModuleConfig.outerGlowLabel(level)) },
                            )
                        }
                    }
                    ToggleRow(
                        "灵动弹性过渡与文字翻转",
                        "展开/收起原生 Folme 弹簧动画与胶囊文字翻转",
                        config.islandAnimations,
                    ) { v ->
                        onUpdate { it.copy(islandAnimations = v) }
                    }
                    HorizontalDivider()
                    ToggleRow("Needs you 首次自动展开大岛", "islandFirstFloat = true", config.floatOnNeedsYou) { v ->
                        onUpdate { it.copy(floatOnNeedsYou = v) }
                    }
                    ToggleRow("Finished 首次自动展开大岛", "完成时弹一次大岛，随后自动收起", config.floatOnFinished) { v ->
                        onUpdate { it.copy(floatOnFinished = v) }
                    }
                    Text("超级岛自动消失时间（仅收起顶部岛，保留通知栏）", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModuleConfig.TIMEOUT_OPTIONS.forEach { sec ->
                            FilterChip(
                                selected = config.islandTimeoutSec == sec,
                                onClick = { onUpdate { it.copy(islandTimeoutSec = sec) } },
                                label = { Text(if (sec == 0) "常驻" else "${sec}s") },
                            )
                        }
                    }
                    HorizontalDivider()
                    ToggleRow("锁屏与息屏岛 (AOD) 脱敏", "隐藏仓库名与具体命令，保护隐私", config.lockscreenRedact) { v ->
                        onUpdate { it.copy(lockscreenRedact = v) }
                    }
                    ToggleRow("附带 AOSP Promoted 兜底", "额外写入 android.requestPromotedOngoing（不含 ProgressStyle）", config.promotedFallback) { v ->
                        onUpdate { it.copy(promotedFallback = v) }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("抓包与渠道映射（高级）", fontWeight = FontWeight.SemiBold)
                    ToggleRow("抓取 Antigravity 原始通知字段", "仅调试排查时开启，日常关闭可减少通知解析开销", config.dumpEnabled) { v ->
                        onUpdate { it.copy(dumpEnabled = v) }
                    }
                    ToggleRow("详细日志 (Verbose)", "记录每条白名单放行决策", config.verboseLog) { v ->
                        onUpdate { it.copy(verboseLog = v) }
                    }
                    OutlinedTextField(
                        value = config.needsYouChannelHint,
                        onValueChange = { txt -> onUpdate { it.copy(needsYouChannelHint = txt) } },
                        label = { Text("自定义 Needs you channelId（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = config.finishedChannelHint,
                        onValueChange = { txt -> onUpdate { it.copy(finishedChannelHint = txt) } },
                        label = { Text("自定义 Finished channelId（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogsTab(
    modifier: Modifier,
    serviceState: ServiceState,
    hookStatus: HookStatusSnapshot,
    logs: List<DiagnosticEntry>,
    dumps: List<DumpEntry>,
) {
    val context = LocalContext.current
    var mode by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        StatusBridge.requestLiveStatus(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = mode == 0,
                onClick = { mode = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            ) {
                Text("通知抓包 (${dumps.size})")
            }
            SegmentedButton(
                selected = mode == 1,
                onClick = { mode = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            ) {
                Text("诊断日志 (${logs.size})")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    val report = buildDiagnosticReport(context, serviceState, hookStatus, dumps, logs)
                    copyToClipboard(context, "AntigravityIsland Report", report)
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("复制完整报告")
            }
            OutlinedButton(
                onClick = {
                    if (mode == 0) DiagnosticStore.clearDumps() else DiagnosticStore.clearLogs()
                },
            ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("清空")
            }
        }

        if (mode == 0) {
            if (dumps.isEmpty()) {
                EmptyHint("暂无抓包或探针记录。\n打开一次 Antigravity 或触发通知后会自动出现在这里。")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                    items(dumps) { item ->
                        Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(item.timestampMs))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "$ts · ${item.source} · ch=${item.channelId.ifBlank { "<null>" }}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { copyToClipboard(context, "Notification Dump", item.body) },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "复制", modifier = Modifier.size(16.dp))
                                    }
                                }
                                Text(
                                    item.body,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (logs.isEmpty()) {
                EmptyHint("暂无诊断日志。\n点击总览页自测按钮或重启 SystemUI 后查看。")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                    items(logs) { entry ->
                        Text(
                            entry.format(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
            modifier = Modifier.width(86.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun StatusCheckRow(label: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(
            imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (ok) Color(0xFF10B981) else Color(0xFFF59E0B),
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StatusDot(ok: Boolean) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(if (ok) Color(0xFF10B981) else Color(0xFFF59E0B))
    )
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun queryAppVersion(context: Context, pkg: String): String? = runCatching {
    val info = context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
    "${info.versionName} (${info.longVersionCode})"
}.getOrNull()

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
}

private fun buildDiagnosticReport(
    context: Context,
    serviceState: ServiceState,
    hookStatus: HookStatusSnapshot,
    dumps: List<DumpEntry>,
    logs: List<DiagnosticEntry>,
): String = buildString {
    appendLine("=== AntigravityIsland Diagnostic Report ===")
    appendLine("moduleVersion=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    appendLine("device=${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
    appendLine("android=${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
    appendLine("hyperOS=${HyperOsCompat.osVersionName()} islandSupported=${HyperOsCompat.supportsIsland()} proto=${HyperOsCompat.protocolVersion(context)}")
    appendLine("framework=${serviceState.frameworkName} ${serviceState.frameworkVersion} api=${serviceState.apiVersion} connected=${serviceState.connected}")
    appendLine("scopes=${serviceState.scopes}")
    appendLine("antigravityVersion=${queryAppVersion(context, Constants.ANTIGRAVITY_PKG) ?: "not_installed"}")
    appendLine("systemUiLoaded=${hookStatus.systemUiLoaded} pipelineHit=${hookStatus.pipelineHit} pipelineClass=${hookStatus.pipelineClass} bypassHooked=${hookStatus.bypassHooked} bypassDetail=[${hookStatus.bypassDetail}] appHooked=${hookStatus.antigravityAppHooked}")
    appendLine()
    appendLine("--- Dumps (${dumps.size}) ---")
    dumps.take(10).forEach { d ->
        appendLine("### ${d.source} ch=${d.channelId} key=${d.key}")
        appendLine(d.body)
        appendLine()
    }
    appendLine("--- Logs (${logs.size}) ---")
    logs.take(60).forEach { l -> appendLine(l.format()) }
}
