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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import io.github.antigravityisland.ui.theme.StatusAccents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.isRenderEffectSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Copy
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.icon.extended.Notes
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Reset
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun rememberMiuixBlurBackdrop(): LayerBackdrop? {
    if (!isRenderEffectSupported()) return null
    val surfaceColor = MiuixTheme.colorScheme.surface
    return rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }
}

@Composable
private fun MiuixBlurredBar(
    backdrop: LayerBackdrop?,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = if (backdrop != null) {
            Modifier.textureBlur(
                backdrop = backdrop,
                shape = RectangleShape,
                blurRadius = 25f,
                colors = BlurColors(
                    blendColors = listOf(
                        BlendColorEntry(color = MiuixTheme.colorScheme.surface.copy(alpha = 0.8f)),
                    ),
                ),
            )
        } else {
            Modifier
        },
    ) {
        content()
    }
}

private fun Modifier.miuixPageScroll(scrollBehavior: ScrollBehavior): Modifier = this
    .scrollEndHaptic()
    .overScrollVertical()
    .nestedScroll(scrollBehavior.nestedScrollConnection)
    .fillMaxHeight()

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
    val scope = rememberCoroutineScope()

    val pagerState = rememberPagerState(pageCount = { 3 })
    val snackbarHostState = remember { SnackbarHostState() }
    val outerBackdrop = rememberMiuixBlurBackdrop()
    val navBarColor = if (outerBackdrop != null) Color.Transparent else MiuixTheme.colorScheme.surface

    var rootGranted by remember { mutableStateOf<Boolean?>(null) }
    var rootBusy by remember { mutableStateOf(false) }
    var confirmRestartDialog by remember { mutableStateOf<String?>(null) }

    val triggerPreview: (() -> Unit) -> Unit = { action ->
        if (!hasNotifPermission) {
            onRequestNotifPermission()
            Toast.makeText(context, "请先授予通知权限", Toast.LENGTH_SHORT).show()
        } else {
            action()
        }
    }

    val onCheckRoot: () -> Unit = {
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
    }

    val onRestartAntigravity: () -> Unit = {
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
    }

    val onRefreshAll: () -> Unit = {
        HyperOsCompat.invalidate()
        app.refreshServiceState()
        StatusBridge.requestLiveStatus(context)
        Toast.makeText(context, "已刷新", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(state = snackbarHostState) },
        bottomBar = {
            MiuixBlurredBar(backdrop = outerBackdrop) {
                NavigationBar(
                    color = navBarColor,
                    mode = NavigationBarDisplayMode.IconAndText,
                ) {
                    NavigationBarItem(
                        selected = pagerState.currentPage == 0,
                        onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                        icon = MiuixIcons.Layers,
                        label = "状态",
                    )
                    NavigationBarItem(
                        selected = pagerState.currentPage == 1,
                        onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                        icon = MiuixIcons.Settings,
                        label = "设置",
                    )
                    NavigationBarItem(
                        selected = pagerState.currentPage == 2,
                        onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                        icon = MiuixIcons.Notes,
                        label = "日志",
                    )
                }
            }
        },
    ) { outerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (outerBackdrop != null) Modifier.layerBackdrop(outerBackdrop) else Modifier),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = true,
            ) { page ->
                when (page) {
                    0 -> HomePage(
                        outerPadding = outerPadding,
                        app = app,
                        config = config,
                        serviceState = serviceState,
                        hookStatus = hookStatus,
                        hasNotifPermission = hasNotifPermission,
                        rootGranted = rootGranted,
                        rootBusy = rootBusy,
                        onRequestNotifPermission = onRequestNotifPermission,
                        onTriggerPreview = triggerPreview,
                        onCheckRoot = onCheckRoot,
                        onRestartSystemUi = { confirmRestartDialog = "systemui" },
                        onRestartAntigravity = onRestartAntigravity,
                        onRestartBoth = { confirmRestartDialog = "both" },
                        onRefresh = onRefreshAll,
                    )
                    1 -> SettingsPage(
                        outerPadding = outerPadding,
                        config = config,
                        serviceConnected = serviceState.connected,
                        rootGranted = rootGranted,
                        rootBusy = rootBusy,
                        onTriggerPreview = triggerPreview,
                        onClearPreview = { SelfTestController.clearAll(context) },
                        onCheckRoot = onCheckRoot,
                        onRestartSystemUi = { confirmRestartDialog = "systemui" },
                        onRestartAntigravity = onRestartAntigravity,
                        onRestartBoth = { confirmRestartDialog = "both" },
                        onUpdate = { transform -> app.updateConfig(transform) },
                    )
                    else -> LogsPage(
                        outerPadding = outerPadding,
                        serviceState = serviceState,
                        hookStatus = hookStatus,
                        logs = logs,
                        dumps = dumps,
                    )
                }
            }
        }

        val includeAg = confirmRestartDialog == "both"
        OverlayDialog(
            show = confirmRestartDialog != null,
            title = "重启系统界面？",
            summary = "状态栏会短暂闪烁 1 到 2 秒以重新加载模块" +
                (if (includeAg) "，并同时停止 Antigravity" else "") +
                "。",
            onDismissRequest = { confirmRestartDialog = null },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    text = "取消",
                    onClick = { confirmRestartDialog = null },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(),
                )
                TextButton(
                    text = "确定",
                    onClick = {
                        val targetBoth = confirmRestartDialog == "both"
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
                                val agResult = if (targetBoth) {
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
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

@Composable
private fun RootActionsMenu(
    rootGranted: Boolean?,
    enabled: Boolean,
    onCheckRoot: () -> Unit,
    onRestartSystemUi: () -> Unit,
    onRestartAntigravity: () -> Unit,
    onRestartBoth: () -> Unit,
) {
    val rootStatusText = when (rootGranted) {
        true -> "已授权"
        false -> "未授权"
        null -> "未检测"
    }
    val entries = remember(rootStatusText) {
        listOf(
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = "检测 Root（$rootStatusText）",
                        onClick = onCheckRoot,
                    ),
                ),
            ),
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = "重启系统界面",
                        onClick = onRestartSystemUi,
                    ),
                    DropdownItem(
                        text = "重启 Antigravity",
                        onClick = onRestartAntigravity,
                    ),
                    DropdownItem(
                        text = "同时重启两者",
                        onClick = onRestartBoth,
                    ),
                ),
            ),
        )
    }
    OverlayIconDropdownMenu(
        entries = entries,
        enabled = enabled,
    ) {
        Icon(
            imageVector = MiuixIcons.Reset,
            contentDescription = "重启菜单",
            tint = MiuixTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun PreviewActionsMenu(
    onPreviewNeedsYou: () -> Unit,
    onPreviewFinished: () -> Unit,
    onClearPreview: () -> Unit,
) {
    val entries = remember {
        listOf(
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = "预览「待回复」",
                        onClick = onPreviewNeedsYou,
                    ),
                    DropdownItem(
                        text = "预览「已完成」",
                        onClick = onPreviewFinished,
                    ),
                ),
            ),
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = "清除预览",
                        onClick = onClearPreview,
                    ),
                ),
            ),
        )
    }
    OverlayIconDropdownMenu(entries = entries) {
        Icon(
            imageVector = MiuixIcons.Play,
            contentDescription = "效果预览",
            tint = MiuixTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun HomePage(
    outerPadding: PaddingValues,
    app: AntigravityIslandApp,
    config: ModuleConfigSnapshot,
    serviceState: ServiceState,
    hookStatus: HookStatusSnapshot,
    hasNotifPermission: Boolean,
    rootGranted: Boolean?,
    rootBusy: Boolean,
    onRequestNotifPermission: () -> Unit,
    onTriggerPreview: (() -> Unit) -> Unit,
    onCheckRoot: () -> Unit,
    onRestartSystemUi: () -> Unit,
    onRestartAntigravity: () -> Unit,
    onRestartBoth: () -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberMiuixBlurBackdrop()
    val barColor = if (pageBackdrop != null) Color.Transparent else MiuixTheme.colorScheme.surface

    val osName = remember { HyperOsCompat.osVersionName() }
    val islandSupported = remember { HyperOsCompat.supportsIsland() }
    val protocol = remember { HyperOsCompat.protocolVersion(context) }
    val agVersion = remember { queryAppVersion(context, Constants.ANTIGRAVITY_PKG) }

    val sysUiInScope = Constants.SYSTEMUI_PKG in serviceState.scopes
    val agInScope = Constants.ANTIGRAVITY_PKG in serviceState.scopes
    val allReady = serviceState.connected && hookStatus.systemUiLoaded

    Scaffold(
        topBar = {
            MiuixBlurredBar(backdrop = pageBackdrop) {
                TopAppBar(
                    title = "Antigravity 岛",
                    subtitle = "v${BuildConfig.VERSION_NAME}",
                    scrollBehavior = scrollBehavior,
                    color = barColor,
                    actions = {
                        RootActionsMenu(
                            rootGranted = rootGranted,
                            enabled = !rootBusy,
                            onCheckRoot = onCheckRoot,
                            onRestartSystemUi = onRestartSystemUi,
                            onRestartAntigravity = onRestartAntigravity,
                            onRestartBoth = onRestartBoth,
                        )
                        IconButton(onClick = onRefresh) {
                            Icon(
                                imageVector = MiuixIcons.Refresh,
                                contentDescription = "刷新",
                                tint = MiuixTheme.colorScheme.onBackground,
                            )
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .miuixPageScroll(scrollBehavior),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 6.dp,
                    bottom = outerPadding.calculateBottomPadding() + 12.dp,
                ),
            ) {
                item(key = "hero") {
                    HeroStatusCard(
                        allReady = allReady,
                        connected = serviceState.connected,
                        frameworkLabel = "${serviceState.frameworkName} ${serviceState.frameworkVersion}".trim(),
                        osName = osName,
                    )
                }

                if (serviceState.connected && (!sysUiInScope || !agInScope)) {
                    item(key = "scope_warning") {
                        SmallTitle(text = "作用域")
                        Card(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                        ) {
                            val missingText = listOfNotNull(
                                Constants.SYSTEMUI_PKG.takeIf { !sysUiInScope },
                                Constants.ANTIGRAVITY_PKG.takeIf { !agInScope },
                            ).joinToString("、")
                            BasicComponent(
                                title = "作用域未完整勾选",
                                summary = "缺少：$missingText",
                                bottomAction = {
                                    TextButton(
                                        text = "申请缺失作用域",
                                        onClick = { app.requestMissingScopes() },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                    )
                                },
                            )
                        }
                    }
                }

                if (!hasNotifPermission) {
                    item(key = "notif_perm") {
                        SmallTitle(text = "通知权限")
                        Card(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                        ) {
                            BasicComponent(
                                title = "需要通知权限",
                                summary = "用于发送超级岛预览通知",
                                bottomAction = {
                                    TextButton(
                                        text = "去授权",
                                        onClick = onRequestNotifPermission,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                    )
                                },
                            )
                        }
                    }
                }

                item(key = "preview") {
                    val timeoutLabel = if (config.islandTimeoutSec <= 0) "常驻" else "${config.islandTimeoutSec} 秒收起"
                    val summary = "$timeoutLabel · ${ModuleConfig.innerAnimLabel(config.innerAnimStyle)} · 外光${ModuleConfig.outerGlowLabel(config.outerGlowLevel)}"
                    SmallTitle(text = "效果预览")
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = summary,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(12.dp))
                        PreviewButtonRow(
                            onNeedsYou = { onTriggerPreview { SelfTestController.sendNeedsYou(context) } },
                            onFinished = { onTriggerPreview { SelfTestController.sendFinished(context) } },
                            onClear = { SelfTestController.clearAll(context) },
                        )
                    }
                }

                item(key = "hook_status") {
                    SmallTitle(text = "挂载状态")
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        StatusValueRow("SystemUI 进程", hookStatus.systemUiLoaded)
                        StatusValueRow("白名单放行", hookStatus.bypassHooked)
                        StatusValueRow("发端原位注岛", hookStatus.antigravityAppHooked)
                        StatusValueRow(
                            title = "管线兜底",
                            ok = hookStatus.pipelineHit || hookStatus.systemUiLoaded,
                            summary = hookStatus.pipelineClass.substringAfterLast('.').takeIf { hookStatus.pipelineHit },
                        )
                    }
                }

                item(key = "environment") {
                    SmallTitle(text = "运行环境")
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        InfoValueRow("系统", "$osName / Android ${Build.VERSION.RELEASE}")
                        InfoValueRow("超级岛协议", if (islandSupported) "支持 (proto $protocol)" else "不支持")
                        InfoValueRow("Antigravity", agVersion ?: "未安装")
                    }
                }

                if (serviceState.runningTargets.isNotEmpty()) {
                    item(key = "targets") {
                        SmallTitle(text = "运行中目标")
                        Card(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                        ) {
                            serviceState.runningTargets.forEach { target ->
                                ArrowPreference(
                                    title = target.processName,
                                    summary = "PID ${target.pid} · 点击热重载",
                                    onClick = { app.hotReloadTarget(target) },
                                )
                            }
                            if (serviceState.lastReloadMessage.isNotBlank()) {
                                BasicComponent(
                                    title = "最近热重载",
                                    summary = serviceState.lastReloadMessage,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStatusCard(
    allReady: Boolean,
    connected: Boolean,
    frameworkLabel: String,
    osName: String,
) {
    val cardColor = if (allReady) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.surfaceContainer
    }
    val titleColor = if (allReady) Color.White else MiuixTheme.colorScheme.onSurface
    val summaryColor = if (allReady) {
        Color.White.copy(alpha = 0.85f)
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    val badgeBg = when {
        allReady -> Color.White.copy(alpha = 0.22f)
        connected -> StatusAccents.Warning.copy(alpha = 0.16f)
        else -> MiuixTheme.colorScheme.secondaryVariant
    }
    val iconTint = when {
        allReady -> Color.White
        connected -> StatusAccents.Warning
        else -> MiuixTheme.colorScheme.onSecondaryVariant
    }
    val title = when {
        allReady -> "模块已生效"
        connected -> "等待 SystemUI 挂载"
        else -> "未连接 Xposed 服务"
    }
    val subtitle = when {
        allReady -> "$frameworkLabel · $osName"
        connected -> frameworkLabel.ifBlank { "已连接框架，请重启系统界面" }
        else -> "请在 Vector / LSPosed 管理器中启用模块"
    }

    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        colors = CardDefaults.defaultColors(color = cardColor),
        insideMargin = PaddingValues(horizontal = 18.dp, vertical = 20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (allReady) MiuixIcons.Ok else MiuixIcons.Info,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.title4,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.body2,
                    color = summaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PreviewButtonRow(
    onNeedsYou: () -> Unit,
    onFinished: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(
            text = "待回复",
            onClick = onNeedsYou,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.textButtonColorsPrimary(),
        )
        TextButton(
            text = "已完成",
            onClick = onFinished,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.textButtonColors(
                color = StatusAccents.Success,
                textColor = Color.White,
            ),
        )
        TextButton(
            text = "清除",
            onClick = onClear,
            colors = ButtonDefaults.textButtonColors(),
        )
    }
}

@Composable
private fun StatusValueRow(
    title: String,
    ok: Boolean,
    summary: String? = null,
) {
    BasicComponent(
        title = title,
        summary = summary,
        endActions = {
            Text(
                text = if (ok) "已就绪" else "未挂载",
                style = MiuixTheme.textStyles.body2,
                color = if (ok) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
    )
}

@Composable
private fun InfoValueRow(
    title: String,
    value: String,
) {
    BasicComponent(
        title = title,
        endActions = {
            Text(
                text = value,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
private fun SettingsPage(
    outerPadding: PaddingValues,
    config: ModuleConfigSnapshot,
    serviceConnected: Boolean,
    rootGranted: Boolean?,
    rootBusy: Boolean,
    onTriggerPreview: (() -> Unit) -> Unit,
    onClearPreview: () -> Unit,
    onCheckRoot: () -> Unit,
    onRestartSystemUi: () -> Unit,
    onRestartAntigravity: () -> Unit,
    onRestartBoth: () -> Unit,
    onUpdate: ((ModuleConfigSnapshot) -> ModuleConfigSnapshot) -> Unit,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberMiuixBlurBackdrop()
    val barColor = if (pageBackdrop != null) Color.Transparent else MiuixTheme.colorScheme.surface

    var showChannelDialog by remember { mutableStateOf(false) }
    var channelDialogHoldDown by remember { mutableStateOf(false) }
    var draftNeedsYouHint by remember(showChannelDialog, config.needsYouChannelHint) {
        mutableStateOf(config.needsYouChannelHint)
    }
    var draftFinishedHint by remember(showChannelDialog, config.finishedChannelHint) {
        mutableStateOf(config.finishedChannelHint)
    }

    val innerAnimItems = remember {
        ModuleConfig.INNER_ANIM_STYLES.map { style ->
            DropdownItem(
                text = ModuleConfig.innerAnimLabel(style),
                summary = ModuleConfig.innerAnimDescription(style),
            )
        }
    }
    val glowItems = remember {
        ModuleConfig.OUTER_GLOW_LEVELS.map { ModuleConfig.outerGlowLabel(it) }
    }
    val timeoutItems = remember {
        ModuleConfig.TIMEOUT_OPTIONS.map { if (it == 0) "常驻" else "${it} 秒" }
    }
    val channelSummary = when {
        config.needsYouChannelHint.isBlank() && config.finishedChannelHint.isBlank() -> "使用默认 Antigravity 渠道规则"
        else -> listOfNotNull(
            config.needsYouChannelHint.takeIf { it.isNotBlank() }?.let { "待回复: $it" },
            config.finishedChannelHint.takeIf { it.isNotBlank() }?.let { "已完成: $it" },
        ).joinToString(" · ")
    }

    Scaffold(
        topBar = {
            MiuixBlurredBar(backdrop = pageBackdrop) {
                TopAppBar(
                    title = "设置",
                    scrollBehavior = scrollBehavior,
                    color = barColor,
                    actions = {
                        PreviewActionsMenu(
                            onPreviewNeedsYou = { onTriggerPreview { SelfTestController.sendNeedsYou(context) } },
                            onPreviewFinished = { onTriggerPreview { SelfTestController.sendFinished(context) } },
                            onClearPreview = onClearPreview,
                        )
                        RootActionsMenu(
                            rootGranted = rootGranted,
                            enabled = !rootBusy,
                            onCheckRoot = onCheckRoot,
                            onRestartSystemUi = onRestartSystemUi,
                            onRestartAntigravity = onRestartAntigravity,
                            onRestartBoth = onRestartBoth,
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .miuixPageScroll(scrollBehavior),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 6.dp,
                    bottom = outerPadding.calculateBottomPadding() + 12.dp,
                ),
            ) {
                if (!serviceConnected) {
                    item(key = "offline_banner") {
                        Card(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                        ) {
                            BasicComponent(
                                title = "未连接 Vector 服务",
                                summary = "改动暂存本地，连接服务后自动同步",
                            )
                        }
                    }
                }

                item(key = "notifications") {
                    SmallTitle(text = "通知过滤")
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        SwitchPreference(
                            checked = config.enabled,
                            onCheckedChange = { v -> onUpdate { it.copy(enabled = v) } },
                            title = "启用模块",
                            summary = "关闭后停止上岛与白名单放行",
                        )
                        SwitchPreference(
                            checked = config.islandForNeedsYou,
                            onCheckedChange = { v -> onUpdate { it.copy(islandForNeedsYou = v) } },
                            title = "待回复与待审批",
                            summary = "蓝色或琥珀色状态",
                        )
                        SwitchPreference(
                            checked = config.islandForFinished,
                            onCheckedChange = { v -> onUpdate { it.copy(islandForFinished = v) } },
                            title = "任务已完成",
                            summary = "绿色完成状态",
                        )
                        SwitchPreference(
                            checked = config.islandForUnknown,
                            onCheckedChange = { v -> onUpdate { it.copy(islandForUnknown = v) } },
                            title = "其他未识别渠道",
                            summary = "默认按待处理上岛",
                        )
                    }
                }

                item(key = "appearance") {
                    SmallTitle(text = "外观与动效")
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        SwitchPreference(
                            checked = config.centerLeftText,
                            onCheckedChange = { v -> onUpdate { it.copy(centerLeftText = v) } },
                            title = "左侧文字居中",
                            summary = "在图标与挖孔之间居中",
                        )
                        OverlaySpinnerPreference(
                            items = innerAnimItems,
                            selectedIndex = ModuleConfig.INNER_ANIM_STYLES.indexOf(config.innerAnimStyle).coerceAtLeast(0),
                            title = "岛内动效",
                            summary = ModuleConfig.innerAnimDescription(config.innerAnimStyle),
                            onSelectedIndexChange = { idx ->
                                val style = ModuleConfig.INNER_ANIM_STYLES.getOrElse(idx) { config.innerAnimStyle }
                                onUpdate { it.copy(innerAnimStyle = style) }
                            },
                        )
                        OverlayDropdownPreference(
                            items = glowItems,
                            selectedIndex = ModuleConfig.OUTER_GLOW_LEVELS.indexOf(config.outerGlowLevel).coerceAtLeast(0),
                            title = "外侧流光",
                            onSelectedIndexChange = { idx ->
                                val level = ModuleConfig.OUTER_GLOW_LEVELS.getOrElse(idx) { config.outerGlowLevel }
                                onUpdate { it.copy(outerGlowLevel = level) }
                            },
                        )
                        SwitchPreference(
                            checked = config.islandAnimations,
                            onCheckedChange = { v -> onUpdate { it.copy(islandAnimations = v) } },
                            title = "展开弹性动画",
                            summary = "原生弹簧过渡与文字翻转",
                        )
                        BasicComponent(
                            title = "即时预览",
                            bottomAction = {
                                PreviewButtonRow(
                                    onNeedsYou = { onTriggerPreview { SelfTestController.sendNeedsYou(context) } },
                                    onFinished = { onTriggerPreview { SelfTestController.sendFinished(context) } },
                                    onClear = onClearPreview,
                                )
                            },
                        )
                    }
                }

                item(key = "behavior") {
                    SmallTitle(text = "行为")
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        SwitchPreference(
                            checked = config.floatOnNeedsYou,
                            onCheckedChange = { v -> onUpdate { it.copy(floatOnNeedsYou = v) } },
                            title = "待回复首次展开大岛",
                            summary = "来消息时先弹出卡片",
                        )
                        SwitchPreference(
                            checked = config.floatOnFinished,
                            onCheckedChange = { v -> onUpdate { it.copy(floatOnFinished = v) } },
                            title = "已完成首次展开大岛",
                            summary = "完成时弹一次卡片",
                        )
                        SwitchPreference(
                            checked = config.showMultiTaskBadge,
                            onCheckedChange = { v -> onUpdate { it.copy(showMultiTaskBadge = v) } },
                            title = "多任务待回复计数",
                            summary = "多个任务同时等待时左侧显示 ×数量",
                        )
                        OverlayDropdownPreference(
                            items = timeoutItems,
                            selectedIndex = ModuleConfig.TIMEOUT_OPTIONS.indexOf(config.islandTimeoutSec).coerceAtLeast(0),
                            title = "自动收起时间",
                            summary = "仅收起顶部岛，通知栏消息会保留",
                            onSelectedIndexChange = { idx ->
                                val sec = ModuleConfig.TIMEOUT_OPTIONS.getOrElse(idx) { config.islandTimeoutSec }
                                onUpdate { it.copy(islandTimeoutSec = sec) }
                            },
                        )
                    }
                }

                item(key = "privacy") {
                    SmallTitle(text = "隐私与兼容")
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        SwitchPreference(
                            checked = config.lockscreenRedact,
                            onCheckedChange = { v -> onUpdate { it.copy(lockscreenRedact = v) } },
                            title = "锁屏脱敏",
                            summary = "隐藏标题与具体命令",
                        )
                        SwitchPreference(
                            checked = config.promotedFallback,
                            onCheckedChange = { v -> onUpdate { it.copy(promotedFallback = v) } },
                            title = "AOSP 兜底标记",
                            summary = "附带 requestPromotedOngoing",
                        )
                    }
                }

                item(key = "debug") {
                    SmallTitle(text = "调试")
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        SwitchPreference(
                            checked = config.dumpEnabled,
                            onCheckedChange = { v -> onUpdate { it.copy(dumpEnabled = v) } },
                            title = "抓取原始通知字段",
                            summary = "排查时开启，日常建议关闭",
                        )
                        SwitchPreference(
                            checked = config.verboseLog,
                            onCheckedChange = { v -> onUpdate { it.copy(verboseLog = v) } },
                            title = "详细日志",
                            summary = "记录白名单放行明细",
                        )
                        ArrowPreference(
                            title = "自定义渠道匹配",
                            summary = channelSummary,
                            holdDownState = channelDialogHoldDown,
                            onClick = {
                                showChannelDialog = true
                                channelDialogHoldDown = true
                            },
                        )
                    }
                }
            }
        }
    }

    OverlayDialog(
        show = showChannelDialog,
        title = "自定义渠道匹配",
        summary = "留空则使用默认 Antigravity 渠道规则",
        onDismissRequest = { showChannelDialog = false },
        onDismissFinished = { channelDialogHoldDown = false },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextField(
                value = draftNeedsYouHint,
                onValueChange = { draftNeedsYouHint = it },
                label = "待回复 channelId（可选）",
                useLabelAsPlaceholder = true,
                singleLine = true,
            )
            TextField(
                value = draftFinishedHint,
                onValueChange = { draftFinishedHint = it },
                label = "已完成 channelId（可选）",
                useLabelAsPlaceholder = true,
                singleLine = true,
            )
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    text = "取消",
                    onClick = { showChannelDialog = false },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(),
                )
                TextButton(
                    text = "保存",
                    onClick = {
                        onUpdate {
                            it.copy(
                                needsYouChannelHint = draftNeedsYouHint.trim(),
                                finishedChannelHint = draftFinishedHint.trim(),
                            )
                        }
                        showChannelDialog = false
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

@Composable
private fun LogsPage(
    outerPadding: PaddingValues,
    serviceState: ServiceState,
    hookStatus: HookStatusSnapshot,
    logs: List<DiagnosticEntry>,
    dumps: List<DumpEntry>,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberMiuixBlurBackdrop()
    val barColor = if (pageBackdrop != null) Color.Transparent else MiuixTheme.colorScheme.surface
    var mode by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        StatusBridge.requestLiveStatus(context)
    }

    Scaffold(
        topBar = {
            MiuixBlurredBar(backdrop = pageBackdrop) {
                TopAppBar(
                    title = "日志",
                    scrollBehavior = scrollBehavior,
                    color = barColor,
                    actions = {
                        IconButton(onClick = {
                            val report = buildDiagnosticReport(context, serviceState, hookStatus, dumps, logs)
                            copyToClipboard(context, "AntigravityIsland Report", report)
                        }) {
                            Icon(
                                imageVector = MiuixIcons.Copy,
                                contentDescription = "复制报告",
                                tint = MiuixTheme.colorScheme.onBackground,
                            )
                        }
                        IconButton(onClick = {
                            if (mode == 0) DiagnosticStore.clearDumps() else DiagnosticStore.clearLogs()
                            Toast.makeText(context, "已清空", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(
                                imageVector = MiuixIcons.Delete,
                                contentDescription = "清空",
                                tint = MiuixTheme.colorScheme.onBackground,
                            )
                        }
                    },
                    bottomContent = {
                        TabRowWithContour(
                            tabs = listOf("抓包 (${dumps.size})", "日志 (${logs.size})"),
                            selectedTabIndex = mode,
                            onTabSelected = { mode = it },
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 10.dp),
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .miuixPageScroll(scrollBehavior),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 6.dp,
                    bottom = outerPadding.calculateBottomPadding() + 12.dp,
                ),
            ) {
                if (mode == 0) {
                    if (dumps.isEmpty()) {
                        item(key = "empty_dumps") {
                            EmptyHintCard("暂无抓包记录\n日常默认关闭，可在设置页最下方临时开启")
                        }
                    } else {
                        items(dumps) { item ->
                            val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(item.timestampMs))
                            Card(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 10.dp),
                                insideMargin = PaddingValues(16.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "$ts  ${item.source}  ${item.channelId.ifBlank { "<null>" }}",
                                        style = MiuixTheme.textStyles.footnote1,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .clickable { copyToClipboard(context, "Notification Dump", item.body) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = MiuixIcons.Copy,
                                            contentDescription = "复制",
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = item.body,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                } else {
                    if (logs.isEmpty()) {
                        item(key = "empty_logs") {
                            EmptyHintCard("暂无日志记录")
                        }
                    } else {
                        itemsIndexed(logs) { index, entry ->
                            Card(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 6.dp),
                                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = entry.format(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                if (index == logs.lastIndex) {
                                    Spacer(Modifier.height(1.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHintCard(text: String) {
    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(top = 8.dp),
        insideMargin = PaddingValues(horizontal = 20.dp, vertical = 32.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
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
