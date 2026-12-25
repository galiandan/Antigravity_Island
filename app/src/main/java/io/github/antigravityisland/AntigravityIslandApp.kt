package io.github.antigravityisland

import android.app.Application
import android.content.Context
import android.content.IntentFilter
import android.content.SharedPreferences
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.DiagnosticStore
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.ModuleConfigSnapshot
import io.github.antigravityisland.core.StatusReceiver
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TargetInfo(
    val processName: String,
    val pid: Int,
    val stateLabel: String,
    val raw: HookedTarget,
)

data class ServiceState(
    val connected: Boolean = false,
    val frameworkName: String = "",
    val frameworkVersion: String = "",
    val frameworkVersionCode: Long = 0L,
    val apiVersion: Int = 0,
    val scopes: List<String> = emptyList(),
    val runningTargets: List<TargetInfo> = emptyList(),
    val lastScopeMessage: String = "",
    val lastReloadMessage: String = "",
)

/**
 * Direct-Boot-safe companion Application connecting to Vector's `libxposed` service.
 */
class AntigravityIslandApp : Application() {

    private val _serviceState = MutableStateFlow(ServiceState())
    val serviceState: StateFlow<ServiceState> = _serviceState.asStateFlow()

    private val _configState = MutableStateFlow(ModuleConfigSnapshot())
    val configState: StateFlow<ModuleConfigSnapshot> = _configState.asStateFlow()

    @Volatile
    private var xposedService: XposedService? = null

    private var localFallbackPrefs: SharedPreferences? = null
    private val statusReceiver = StatusReceiver()

    override fun onCreate() {
        super.onCreate()
        DiagnosticStore.init(this)
        val statusFilter = IntentFilter().apply {
            addAction(Constants.ACTION_STATUS_REPORT)
            addAction(Constants.ACTION_STATUS_BATCH)
            addAction(Constants.ACTION_DUMP_REPORT)
        }
        runCatching {
            registerReceiver(statusReceiver, statusFilter, Context.RECEIVER_EXPORTED)
        }
        val dpsCtx = createDeviceProtectedStorageContext()
        val fallback = dpsCtx.getSharedPreferences(Constants.PREFS_GROUP, Context.MODE_PRIVATE)
        localFallbackPrefs = fallback
        ModuleConfig.reloadFrom(fallback)
        _configState.value = ModuleConfig.current

        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                xposedService = service
                val prefs = runCatching { service.getRemotePreferences(Constants.PREFS_GROUP) }.getOrNull()
                if (prefs != null) {
                    // Sync existing remote values into UI
                    ModuleConfig.reloadFrom(prefs)
                    _configState.value = ModuleConfig.current
                }
                refreshServiceState()
                DiagnosticStore.appendLocalLog(
                    "SVC-01",
                    "已连接 ${service.frameworkName} ${service.frameworkVersion} (API ${service.apiVersion})"
                )
            }

            override fun onServiceDied(service: XposedService) {
                if (xposedService === service) {
                    xposedService = null
                    _serviceState.value = ServiceState(connected = false)
                    DiagnosticStore.appendLocalLog("SVC-02", "与 Xposed 服务断开")
                }
            }
        })
    }

    fun refreshServiceState() {
        val svc = xposedService ?: run {
            _serviceState.value = ServiceState(connected = false)
            return
        }
        val scopes = runCatching { svc.scope }.getOrDefault(emptyList())
        val targets = if (svc.apiVersion >= XposedService.API_102) {
            runCatching {
                svc.runningTargets.map { t ->
                    TargetInfo(
                        processName = t.processName,
                        pid = t.pid,
                        stateLabel = t.state.name,
                        raw = t,
                    )
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        _serviceState.value = _serviceState.value.copy(
            connected = true,
            frameworkName = runCatching { svc.frameworkName }.getOrDefault("Unknown"),
            frameworkVersion = runCatching { svc.frameworkVersion }.getOrDefault(""),
            frameworkVersionCode = runCatching { svc.frameworkVersionCode }.getOrDefault(0L),
            apiVersion = runCatching { svc.apiVersion }.getOrDefault(0),
            scopes = scopes,
            runningTargets = targets,
        )
    }

    fun updateConfig(transform: (ModuleConfigSnapshot) -> ModuleConfigSnapshot) {
        val updated = transform(_configState.value)
        _configState.value = updated
        // Always persist to device-protected local prefs as preview backup
        localFallbackPrefs?.let { ModuleConfig.applyTo(it, updated) }
        // Push to libxposed RemotePreferences when connected so SystemUI updates immediately
        xposedService?.let { svc ->
            runCatching {
                val remote = svc.getRemotePreferences(Constants.PREFS_GROUP)
                ModuleConfig.applyTo(remote, updated)
            }.onFailure { t ->
                DiagnosticStore.appendLocalLog("CFG-ERR", "写入 RemotePreferences 失败: ${t.message}")
            }
        }
    }

    fun requestMissingScopes() {
        val svc = xposedService ?: return
        val required = listOf(Constants.SYSTEMUI_PKG, Constants.ANTIGRAVITY_PKG)
        val missing = required.filterNot { it in _serviceState.value.scopes }
        if (missing.isEmpty()) {
            _serviceState.value = _serviceState.value.copy(lastScopeMessage = "所需作用域已全部激活")
            return
        }
        runCatching {
            svc.requestScope(missing, object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(approved: List<String>) {
                    refreshServiceState()
                    _serviceState.value = _serviceState.value.copy(
                        lastScopeMessage = "已批准作用域: ${approved.joinToString()}"
                    )
                    DiagnosticStore.appendLocalLog("SCOPE-OK", "approved=$approved")
                }

                override fun onScopeRequestFailed(message: String) {
                    _serviceState.value = _serviceState.value.copy(
                        lastScopeMessage = "作用域请求未完成: $message"
                    )
                    DiagnosticStore.appendLocalLog("SCOPE-ERR", message)
                }
            })
        }.onFailure { t ->
            _serviceState.value = _serviceState.value.copy(
                lastScopeMessage = "请求异常: ${t.message}"
            )
        }
    }

    fun hotReloadTarget(target: TargetInfo) {
        val svc = xposedService ?: return
        if (svc.apiVersion < XposedService.API_102) return
        runCatching {
            svc.hotReloadModule(target.raw, null) { _, result ->
                val msg = "${target.processName}: ${result.status()}${result.message()?.let { " ($it)" } ?: ""}"
                _serviceState.value = _serviceState.value.copy(lastReloadMessage = msg)
                DiagnosticStore.appendLocalLog("RELOAD", msg)
                refreshServiceState()
            }
        }.onFailure { t ->
            _serviceState.value = _serviceState.value.copy(lastReloadMessage = "热重载失败: ${t.message}")
        }
    }
}
