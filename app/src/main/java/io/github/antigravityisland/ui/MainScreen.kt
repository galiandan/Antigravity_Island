package io.github.antigravityisland.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Antigravity 岛", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelMedium,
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
                            Icon(Icons.Outlined.RestartAlt, contentDescription = "重启菜单")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("检测 Root（$rootStatusText）") },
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
                                                "Root 已授权（${result.suBinary ?: "su"}）"
                                            } else {
                                                "Root 不可用${result.stderr.takeIf(String::isNotBlank)?.let { ": $it" } ?: ""}"
                                            }
                                            DiagnosticStore.appendLocalLog("ROOT-01", msg)
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        } finally {
                                            rootBusy = false
                                        }
                                    }
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                            DropdownMenuItem(
                                text = { Text("重启系统界面") },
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
                                                "已停止 Antigravity"
                                            } else {
                                                "重启失败 (exit=${result.exitCode}): ${result.stderr}"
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
                                text = { Text("同时重启两者") },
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
                        Toast.makeText(context, "已刷新", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                    }
                }
            )
        },
        bottomBar = {
            Column {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.background,
                    tonalElevation = 0.dp,
                ) {
                    val itemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Outlined.Home, contentDescription = null) },
                        label = { Text("状态") },
                        colors = itemColors,
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                        label = { Text("设置") },
                        colors = itemColors,
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Outlined.Article, contentDescription = null) },
                        label = { Text("日志") },
                        colors = itemColors,
                    )
                }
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
            title = { Text("重启系统界面？") },
            text = {
                Text(
                    "状态栏会短暂闪烁 1 到 2 秒以重新加载模块" +
                        (if (includeAg) "，并同时停止 Antigravity" else "") +
                        "。"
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
                                    "正在重启系统界面…"
                                } else {
                                    "重启失败 (exit=${sysResult.exitCode})"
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
                    Text("确定")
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
    val allReady = serviceState.connected && hookStatus.systemUiLoaded

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            GroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (allReady) Color(0xFF22C55E) else Color(0xFFF59E0B))
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            allReady -> "运行中"
                            serviceState.connected -> "等待 SystemUI 挂载"
                            else -> "未连接 Xposed 服务"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                InsetDivider()
                InfoRow(
                    label = "框架",
                    value = if (serviceState.connected) {
                        "${serviceState.frameworkName} ${serviceState.frameworkVersion}"
                    } else {
                        "未连接"
                    },
                )
                InsetDivider()
                InfoRow(label = "系统", value = "$osName / Android ${Build.VERSION.RELEASE}")
                InsetDivider()
                InfoRow(label = "超级岛", value = if (islandSupported) "支持 (proto $protocol)" else "不支持")
                InsetDivider()
                InfoRow(label = "Antigravity", value = agVersion ?: "未安装")
            }
        }

        if (serviceState.connected && (!sysUiInScope || !agInScope)) {
            item {
                SettingsGroup("作用域") {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "缺少：" + listOfNotNull(
                                Constants.SYSTEMUI_PKG.takeIf { !sysUiInScope },
                                Constants.ANTIGRAVITY_PKG.takeIf { !agInScope },
                            ).joinToString("、"),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "管理器默认隐藏系统应用，可打开「显示系统应用」后勾选，或直接申请。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = { app.requestMissingScopes() }) {
                            Text("申请缺失作用域")
                        }
                        if (serviceState.lastScopeMessage.isNotBlank()) {
                            Text(serviceState.lastScopeMessage, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        if (!hasNotifPermission) {
            item {
                SettingsGroup("权限") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("通知权限", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "仅用于发送本地预览通知",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = onRequestNotifPermission) {
                            Text("授权")
                        }
                    }
                }
            }
        }

        item {
            SettingsGroup("挂载状态") {
                CheckRow("SystemUI 进程", hookStatus.systemUiLoaded)
                InsetDivider()
                CheckRow("白名单放行", hookStatus.bypassHooked)
                InsetDivider()
                CheckRow("发端原位注岛", hookStatus.antigravityAppHooked)
                InsetDivider()
                CheckRow(
                    if (hookStatus.pipelineHit) {
                        "管线兜底 (${hookStatus.pipelineClass.substringAfterLast('.')})"
                    } else {
                        "管线兜底"
                    },
                    hookStatus.pipelineHit || hookStatus.systemUiLoaded,
                )
            }
        }

        item {
            val timeoutLabel = if (config.islandTimeoutSec <= 0) "常驻" else "${config.islandTimeoutSec} 秒收起"
            val summary = "$timeoutLabel / ${ModuleConfig.innerAnimLabel(config.innerAnimStyle)} / 外光${ModuleConfig.outerGlowLabel(config.outerGlowLevel)}"
            SettingsGroup("效果预览") {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { SelfTestController.sendNeedsYou(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("待回复", maxLines = 1)
                        }
                        Button(
                            onClick = { SelfTestController.sendFinished(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("已完成", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { SelfTestController.clearAll(context) },
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text("清除", maxLines = 1)
                        }
                    }
                }
            }
        }

        if (serviceState.runningTargets.isNotEmpty()) {
            item {
                SettingsGroup("运行中目标") {
                    serviceState.runningTargets.forEachIndexed { idx, target ->
                        if (idx > 0) InsetDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(target.processName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "PID ${target.pid}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = { app.hotReloadTarget(target) },
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Text("热重载")
                            }
                        }
                    }
                    if (serviceState.lastReloadMessage.isNotBlank()) {
                        InsetDivider()
                        Text(
                            serviceState.lastReloadMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!serviceConnected) {
            item {
                Text(
                    "未连接 Vector 服务，改动暂存本地，连接后自动同步。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        item {
            SettingsGroup("通知") {
                ToggleRow("启用模块", "关闭后停止上岛与白名单放行", config.enabled) { v ->
                    onUpdate { it.copy(enabled = v) }
                }
                InsetDivider()
                ToggleRow("待回复与待审批", "蓝色或琥珀色状态", config.islandForNeedsYou) { v ->
                    onUpdate { it.copy(islandForNeedsYou = v) }
                }
                InsetDivider()
                ToggleRow("任务已完成", "绿色完成状态", config.islandForFinished) { v ->
                    onUpdate { it.copy(islandForFinished = v) }
                }
                InsetDivider()
                ToggleRow("其他未识别渠道", "默认按待处理上岛", config.islandForUnknown) { v ->
                    onUpdate { it.copy(islandForUnknown = v) }
                }
            }
        }

        item {
            SettingsGroup("外观") {
                ToggleRow("左侧文字居中", "在图标与挖孔之间居中", config.centerLeftText) { v ->
                    onUpdate { it.copy(centerLeftText = v) }
                }
                InsetDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("岛内动效", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModuleConfig.INNER_ANIM_STYLES.forEach { style ->
                            ChoicePill(
                                text = ModuleConfig.innerAnimLabel(style),
                                selected = config.innerAnimStyle == style,
                                onClick = { onUpdate { it.copy(innerAnimStyle = style) } },
                            )
                        }
                    }
                    Text(
                        ModuleConfig.innerAnimDescription(config.innerAnimStyle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                InsetDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("外侧流光", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModuleConfig.OUTER_GLOW_LEVELS.forEach { level ->
                            ChoicePill(
                                text = ModuleConfig.outerGlowLabel(level),
                                selected = config.outerGlowLevel == level,
                                onClick = { onUpdate { it.copy(outerGlowLevel = level) } },
                            )
                        }
                    }
                }
                InsetDivider()
                ToggleRow("展开弹性动画", "原生弹簧过渡与文字翻转", config.islandAnimations) { v ->
                    onUpdate { it.copy(islandAnimations = v) }
                }
            }
        }

        item {
            SettingsGroup("行为") {
                ToggleRow("待回复首次展开大岛", "来消息时先弹出卡片", config.floatOnNeedsYou) { v ->
                    onUpdate { it.copy(floatOnNeedsYou = v) }
                }
                InsetDivider()
                ToggleRow("已完成首次展开大岛", "完成时弹一次卡片", config.floatOnFinished) { v ->
                    onUpdate { it.copy(floatOnFinished = v) }
                }
                InsetDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("自动收起时间", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModuleConfig.TIMEOUT_OPTIONS.forEach { sec ->
                            ChoicePill(
                                text = if (sec == 0) "常驻" else "${sec}s",
                                selected = config.islandTimeoutSec == sec,
                                onClick = { onUpdate { it.copy(islandTimeoutSec = sec) } },
                            )
                        }
                    }
                    Text(
                        "仅收起顶部岛，通知栏消息会保留",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SettingsGroup("隐私与兼容") {
                ToggleRow("锁屏脱敏", "隐藏标题与具体命令", config.lockscreenRedact) { v ->
                    onUpdate { it.copy(lockscreenRedact = v) }
                }
                InsetDivider()
                ToggleRow("AOSP 兜底标记", "附带 requestPromotedOngoing", config.promotedFallback) { v ->
                    onUpdate { it.copy(promotedFallback = v) }
                }
            }
        }

        item {
            SettingsGroup("调试") {
                ToggleRow("抓取原始通知字段", "排查时开启，日常建议关闭", config.dumpEnabled) { v ->
                    onUpdate { it.copy(dumpEnabled = v) }
                }
                InsetDivider()
                ToggleRow("详细日志", "记录白名单放行明细", config.verboseLog) { v ->
                    onUpdate { it.copy(verboseLog = v) }
                }
                InsetDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = config.needsYouChannelHint,
                        onValueChange = { txt -> onUpdate { it.copy(needsYouChannelHint = txt) } },
                        label = { Text("自定义待回复 channelId（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = config.finishedChannelHint,
                        onValueChange = { txt -> onUpdate { it.copy(finishedChannelHint = txt) } },
                        label = { Text("自定义已完成 channelId（可选）") },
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
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = mode == 0,
                onClick = { mode = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            ) {
                Text("抓包 (${dumps.size})")
            }
            SegmentedButton(
                selected = mode == 1,
                onClick = { mode = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            ) {
                Text("日志 (${logs.size})")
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
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("复制报告")
            }
            OutlinedButton(
                onClick = {
                    if (mode == 0) DiagnosticStore.clearDumps() else DiagnosticStore.clearLogs()
                },
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("清空")
            }
        }

        if (mode == 0) {
            if (dumps.isEmpty()) {
                EmptyHint("暂无抓包记录。\n日常默认关闭，可在设置页最下方临时开启。")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                    items(dumps) { item ->
                        GroupCard {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(item.timestampMs))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "$ts  ${item.source}  ${item.channelId.ifBlank { "<null>" }}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { copyToClipboard(context, "Notification Dump", item.body) },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(Icons.Outlined.ContentCopy, contentDescription = "复制", modifier = Modifier.size(16.dp))
                                    }
                                }
                                Text(
                                    item.body,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (logs.isEmpty()) {
                EmptyHint("暂无日志记录。")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                    items(logs) { entry ->
                        Text(
                            entry.format(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp),
        )
        GroupCard(content = content)
    }
}

@Composable
private fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(content = content)
    }
}

@Composable
private fun InsetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun CheckRow(label: String, ok: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (ok) Color(0xFF22C55E) else Color(0xFFF59E0B))
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (ok) "已就绪" else "未挂载",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChoicePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(10.dp),
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            null
        },
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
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
    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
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
