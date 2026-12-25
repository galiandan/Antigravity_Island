package io.github.antigravityisland.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import io.github.antigravityisland.ui.theme.MiuixColors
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
    var previewMenuExpanded by remember { mutableStateOf(false) }
    var confirmRestartDialog by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val triggerPreview: (() -> Unit) -> Unit = { action ->
        if (!hasNotifPermission) {
            onRequestNotifPermission()
            Toast.makeText(context, "请先授予通知权限", Toast.LENGTH_SHORT).show()
        } else {
            action()
        }
    }

    val rootStatusText = when (rootGranted) {
        true -> "已授权"
        false -> "未授权"
        null -> "未检测"
    }

    val pageTitle = when (selectedTab) {
        0 -> "Antigravity 岛"
        1 -> "设置"
        else -> "日志"
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LargeTopAppBar(
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                title = {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = pageTitle,
                            fontWeight = FontWeight.Medium,
                        )
                        if (selectedTab == 0) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                },
                actions = {
                    if (selectedTab == 1) {
                        Box {
                            IconButton(onClick = { previewMenuExpanded = true }) {
                                Icon(Icons.Outlined.NotificationsActive, contentDescription = "效果预览")
                            }
                            DropdownMenu(
                                expanded = previewMenuExpanded,
                                onDismissRequest = { previewMenuExpanded = false },
                                shape = RoundedCornerShape(16.dp),
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp,
                                shadowElevation = 6.dp,
                            ) {
                                DropdownMenuItem(
                                    text = { Text("预览「待回复」", fontSize = 14.5.sp) },
                                    onClick = {
                                        previewMenuExpanded = false
                                        triggerPreview { SelfTestController.sendNeedsYou(context) }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("预览「已完成」", fontSize = 14.5.sp) },
                                    onClick = {
                                        previewMenuExpanded = false
                                        triggerPreview { SelfTestController.sendFinished(context) }
                                    },
                                )
                                MiuixDivider(insetStart = 12)
                                DropdownMenuItem(
                                    text = { Text("清除预览", fontSize = 14.5.sp) },
                                    onClick = {
                                        previewMenuExpanded = false
                                        SelfTestController.clearAll(context)
                                    },
                                )
                            }
                        }
                    }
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
                            shape = RoundedCornerShape(16.dp),
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            shadowElevation = 6.dp,
                        ) {
                            DropdownMenuItem(
                                text = { Text("检测 Root（$rootStatusText）", fontSize = 14.5.sp) },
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
                            MiuixDivider(insetStart = 12)
                            DropdownMenuItem(
                                text = { Text("重启系统界面", fontSize = 14.5.sp) },
                                onClick = {
                                    menuExpanded = false
                                    confirmRestartDialog = "systemui"
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("重启 Antigravity", fontSize = 14.5.sp) },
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
                                text = { Text("同时重启两者", fontSize = 14.5.sp) },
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
            MiuixBottomBar(
                selectedTab = selectedTab,
                onSelect = { selectedTab = it },
            )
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
                hasNotifPermission = hasNotifPermission,
                onRequestNotifPermission = onRequestNotifPermission,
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
        MiuixConfirmDialog(
            title = "重启系统界面？",
            message = "状态栏会短暂闪烁 1 到 2 秒以重新加载模块" +
                (if (includeAg) "，并同时停止 Antigravity" else "") +
                "。",
            confirmText = "确定",
            dismissText = "取消",
            onDismiss = { confirmRestartDialog = null },
            onConfirm = {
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
        )
    }
}

@Composable
private fun MiuixBottomBar(
    selectedTab: Int,
    onSelect: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiuixBottomBarItem("状态", Icons.Outlined.Home, selectedTab == 0) { onSelect(0) }
            MiuixBottomBarItem("设置", Icons.Outlined.Tune, selectedTab == 1) { onSelect(1) }
            MiuixBottomBarItem(
                "日志",
                Icons.AutoMirrored.Outlined.Article,
                selectedTab == 2,
            ) { onSelect(2) }
        }
    }
}

@Composable
private fun MiuixBottomBarItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = tint,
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
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MiuixCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (allReady) MiuixColors.SuccessGreen else MiuixColors.WarningAmber)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = when {
                                allReady -> "运行中"
                                serviceState.connected -> "等待 SystemUI 挂载"
                                else -> "未连接 Xposed 服务"
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (serviceState.connected) {
                                "${serviceState.frameworkName} ${serviceState.frameworkVersion}"
                            } else {
                                "请在管理器中启用模块"
                            },
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                MiuixDivider()
                MiuixArrowValueRow("系统", "$osName / Android ${Build.VERSION.RELEASE}")
                MiuixDivider()
                MiuixArrowValueRow("超级岛", if (islandSupported) "支持 (proto $protocol)" else "不支持")
                MiuixDivider()
                MiuixArrowValueRow("Antigravity", agVersion ?: "未安装")
            }
        }

        if (serviceState.connected && (!sysUiInScope || !agInScope)) {
            item {
                Column {
                    MiuixSmallTitle("作用域")
                    MiuixCard {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "缺少：" + listOfNotNull(
                                    Constants.SYSTEMUI_PKG.takeIf { !sysUiInScope },
                                    Constants.ANTIGRAVITY_PKG.takeIf { !agInScope },
                                ).joinToString("、"),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "管理器默认隐藏系统应用，可打开「显示系统应用」后勾选，或点击下方直接申请。",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            MiuixButton(
                                text = "申请缺失作用域",
                                onClick = { app.requestMissingScopes() },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (serviceState.lastScopeMessage.isNotBlank()) {
                                Text(
                                    serviceState.lastScopeMessage,
                                    fontSize = 12.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!hasNotifPermission) {
            item {
                Column {
                    MiuixSmallTitle("权限")
                    MiuixCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("通知权限", fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    "仅用于发送本地预览通知",
                                    fontSize = 12.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            MiuixButton(
                                text = "授权",
                                onClick = onRequestNotifPermission,
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                            )
                        }
                    }
                }
            }
        }

        item {
            Column {
                MiuixSmallTitle("挂载状态")
                MiuixCard {
                    CheckRow("SystemUI 进程", hookStatus.systemUiLoaded)
                    MiuixDivider()
                    CheckRow("白名单放行", hookStatus.bypassHooked)
                    MiuixDivider()
                    CheckRow("发端原位注岛", hookStatus.antigravityAppHooked)
                    MiuixDivider()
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
        }

        item {
            val timeoutLabel = if (config.islandTimeoutSec <= 0) "常驻" else "${config.islandTimeoutSec} 秒收起"
            val summary = "$timeoutLabel / ${ModuleConfig.innerAnimLabel(config.innerAnimStyle)} / 外光${ModuleConfig.outerGlowLabel(config.outerGlowLevel)}"
            Column {
                MiuixSmallTitle("效果预览")
                MiuixCard {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            summary,
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            MiuixButton(
                                text = "待回复",
                                onClick = { SelfTestController.sendNeedsYou(context) },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            MiuixButton(
                                text = "已完成",
                                onClick = { SelfTestController.sendFinished(context) },
                                containerColor = MiuixColors.SuccessGreen,
                                contentColor = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            MiuixButton(
                                text = "清除",
                                onClick = { SelfTestController.clearAll(context) },
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        if (serviceState.runningTargets.isNotEmpty()) {
            item {
                Column {
                    MiuixSmallTitle("运行中目标")
                    MiuixCard {
                        serviceState.runningTargets.forEachIndexed { idx, target ->
                            if (idx > 0) MiuixDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(target.processName, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        "PID ${target.pid}",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                MiuixButton(
                                    text = "热重载",
                                    onClick = { app.hotReloadTarget(target) },
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.height(36.dp),
                                )
                            }
                        }
                        if (serviceState.lastReloadMessage.isNotBlank()) {
                            MiuixDivider()
                            Text(
                                serviceState.lastReloadMessage,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            )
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
    hasNotifPermission: Boolean,
    onRequestNotifPermission: () -> Unit,
    onUpdate: ((ModuleConfigSnapshot) -> ModuleConfigSnapshot) -> Unit,
) {
    val context = LocalContext.current
    val triggerPreview: (() -> Unit) -> Unit = { action ->
        if (!hasNotifPermission) {
            onRequestNotifPermission()
            Toast.makeText(context, "请先授予通知权限", Toast.LENGTH_SHORT).show()
        } else {
            action()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!serviceConnected) {
            item {
                Text(
                    "未连接 Vector 服务，改动暂存本地，连接后自动同步。",
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
        }

        item {
            Column {
                MiuixSmallTitle("通知")
                MiuixCard {
                    MiuixSwitchPreference("启用模块", "关闭后停止上岛与白名单放行", config.enabled) { v ->
                        onUpdate { it.copy(enabled = v) }
                    }
                    MiuixDivider()
                    MiuixSwitchPreference("待回复与待审批", "蓝色或琥珀色状态", config.islandForNeedsYou) { v ->
                        onUpdate { it.copy(islandForNeedsYou = v) }
                    }
                    MiuixDivider()
                    MiuixSwitchPreference("任务已完成", "绿色完成状态", config.islandForFinished) { v ->
                        onUpdate { it.copy(islandForFinished = v) }
                    }
                    MiuixDivider()
                    MiuixSwitchPreference("其他未识别渠道", "默认按待处理上岛", config.islandForUnknown) { v ->
                        onUpdate { it.copy(islandForUnknown = v) }
                    }
                }
            }
        }

        item {
            Column {
                MiuixSmallTitle("外观")
                MiuixCard {
                    MiuixSwitchPreference("左侧文字居中", "在图标与挖孔之间居中", config.centerLeftText) { v ->
                        onUpdate { it.copy(centerLeftText = v) }
                    }
                    MiuixDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("岛内动效", fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ModuleConfig.INNER_ANIM_STYLES.forEach { style ->
                                MiuixOptionChip(
                                    text = ModuleConfig.innerAnimLabel(style),
                                    selected = config.innerAnimStyle == style,
                                    onClick = { onUpdate { it.copy(innerAnimStyle = style) } },
                                )
                            }
                        }
                        Text(
                            ModuleConfig.innerAnimDescription(config.innerAnimStyle),
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    MiuixDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("外侧流光", fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ModuleConfig.OUTER_GLOW_LEVELS.forEach { level ->
                                MiuixOptionChip(
                                    text = ModuleConfig.outerGlowLabel(level),
                                    selected = config.outerGlowLevel == level,
                                    onClick = { onUpdate { it.copy(outerGlowLevel = level) } },
                                )
                            }
                        }
                    }
                    MiuixDivider()
                    MiuixSwitchPreference("展开弹性动画", "原生弹簧过渡与文字翻转", config.islandAnimations) { v ->
                        onUpdate { it.copy(islandAnimations = v) }
                    }
                    MiuixDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("即时预览", fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            MiuixButton(
                                text = "待回复",
                                onClick = { triggerPreview { SelfTestController.sendNeedsYou(context) } },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                                modifier = Modifier.weight(1f).height(38.dp),
                            )
                            MiuixButton(
                                text = "已完成",
                                onClick = { triggerPreview { SelfTestController.sendFinished(context) } },
                                containerColor = MiuixColors.SuccessGreen,
                                contentColor = Color.White,
                                modifier = Modifier.weight(1f).height(38.dp),
                            )
                            MiuixButton(
                                text = "清除",
                                onClick = { SelfTestController.clearAll(context) },
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.height(38.dp),
                            )
                        }
                    }
                }
            }
        }

        item {
            Column {
                MiuixSmallTitle("行为")
                MiuixCard {
                    MiuixSwitchPreference("待回复首次展开大岛", "来消息时先弹出卡片", config.floatOnNeedsYou) { v ->
                        onUpdate { it.copy(floatOnNeedsYou = v) }
                    }
                    MiuixDivider()
                    MiuixSwitchPreference("已完成首次展开大岛", "完成时弹一次卡片", config.floatOnFinished) { v ->
                        onUpdate { it.copy(floatOnFinished = v) }
                    }
                    MiuixDivider()
                    MiuixSwitchPreference("多任务待回复计数", "多个任务同时等待时左侧显示 ×数量", config.showMultiTaskBadge) { v ->
                        onUpdate { it.copy(showMultiTaskBadge = v) }
                    }
                    MiuixDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("自动收起时间", fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ModuleConfig.TIMEOUT_OPTIONS.forEach { sec ->
                                MiuixOptionChip(
                                    text = if (sec == 0) "常驻" else "${sec}s",
                                    selected = config.islandTimeoutSec == sec,
                                    onClick = { onUpdate { it.copy(islandTimeoutSec = sec) } },
                                )
                            }
                        }
                        Text(
                            "仅收起顶部岛，通知栏消息会保留",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            Column {
                MiuixSmallTitle("隐私与兼容")
                MiuixCard {
                    MiuixSwitchPreference("锁屏脱敏", "隐藏标题与具体命令", config.lockscreenRedact) { v ->
                        onUpdate { it.copy(lockscreenRedact = v) }
                    }
                    MiuixDivider()
                    MiuixSwitchPreference("AOSP 兜底标记", "附带 requestPromotedOngoing", config.promotedFallback) { v ->
                        onUpdate { it.copy(promotedFallback = v) }
                    }
                }
            }
        }

        item {
            Column {
                MiuixSmallTitle("调试")
                MiuixCard {
                    MiuixSwitchPreference("抓取原始通知字段", "排查时开启，日常建议关闭", config.dumpEnabled) { v ->
                        onUpdate { it.copy(dumpEnabled = v) }
                    }
                    MiuixDivider()
                    MiuixSwitchPreference("详细日志", "记录白名单放行明细", config.verboseLog) { v ->
                        onUpdate { it.copy(verboseLog = v) }
                    }
                    MiuixDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MiuixTextField(
                            value = config.needsYouChannelHint,
                            onValueChange = { txt -> onUpdate { it.copy(needsYouChannelHint = txt) } },
                            placeholder = "自定义待回复 channelId（可选）",
                        )
                        MiuixTextField(
                            value = config.finishedChannelHint,
                            onValueChange = { txt -> onUpdate { it.copy(finishedChannelHint = txt) } },
                            placeholder = "自定义已完成 channelId（可选）",
                        )
                    }
                }
            }
        }
    }
}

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
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MiuixTabRow(
            tabs = listOf("抓包 (${dumps.size})", "日志 (${logs.size})"),
            selectedIndex = mode,
            onTabSelected = { mode = it },
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MiuixButton(
                text = "复制报告",
                onClick = {
                    val report = buildDiagnosticReport(context, serviceState, hookStatus, dumps, logs)
                    copyToClipboard(context, "AntigravityIsland Report", report)
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                modifier = Modifier.weight(1f),
                leadingIcon = {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                },
            )
            MiuixButton(
                text = "清空",
                onClick = {
                    if (mode == 0) DiagnosticStore.clearDumps() else DiagnosticStore.clearLogs()
                },
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface,
                leadingIcon = {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                },
            )
        }

        if (mode == 0) {
            if (dumps.isEmpty()) {
                EmptyHint("暂无抓包记录\n日常默认关闭，可在设置页最下方临时开启")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                    items(dumps) { item ->
                        MiuixCard {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(item.timestampMs))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "$ts  ${item.source}  ${item.channelId.ifBlank { "<null>" }}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { copyToClipboard(context, "Notification Dump", item.body) },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            Icons.Outlined.ContentCopy,
                                            contentDescription = "复制",
                                            modifier = Modifier.size(16.dp),
                                        )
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
                EmptyHint("暂无日志记录")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
                    items(logs) { entry ->
                        Text(
                            entry.format(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckRow(label: String, ok: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 13.dp),
    ) {
        Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (ok) MiuixColors.SuccessGreen else MiuixColors.WarningAmber)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (ok) "已就绪" else "未挂载",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            fontSize = 14.sp,
            lineHeight = 20.sp,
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
