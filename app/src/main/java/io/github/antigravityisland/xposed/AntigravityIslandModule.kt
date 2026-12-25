package io.github.antigravityisland.xposed

import android.util.Log
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.StatusBridge
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

/**
 * Modern libxposed API 102 entry point for Vector 2.2+.
 * Scoped to `com.android.systemui` (in-place Super Island + single-package whitelist)
 * and `com.google.android.apps.antigravity` (primary in-place notify injection & optional raw dump).
 */
class AntigravityIslandModule : XposedModule() {

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        StatusBridge.configureMeta(
            process = param.processName,
            framework = "$frameworkName $frameworkVersion",
            api = apiVersion,
        )
        runCatching {
            val prefs = getRemotePreferences(Constants.PREFS_GROUP)
            ModuleConfig.bind(prefs)
        }.onFailure { t ->
            log(Log.WARN, Constants.LOG_TAG, "RemotePreferences unavailable, using defaults", t)
        }
        log(
            Log.INFO,
            Constants.LOG_TAG,
            "loaded process=${param.processName} framework=$frameworkName $frameworkVersion api=$apiVersion"
        )
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (!param.isFirstPackage) return
        when (param.packageName) {
            Constants.SYSTEMUI_PKG -> {
                SystemUiHook.install(this, param.classLoader)
            }
            Constants.ANTIGRAVITY_PKG -> {
                AntigravityAppHook.install(this, param.classLoader)
            }
        }
    }

    override fun onHotReloading(param: XposedModuleInterface.HotReloadingParam): Boolean {
        log(Log.INFO, Constants.LOG_TAG, "hot_reload_prepare")
        IslandAutoDismissManager.clearAll()
        IslandTextAlignHook.clear()
        IslandInnerAnimHook.clear()
        IslandEffectsHook.clear()
        FocusPermissionBypass.clear()
        AntigravityAppHook.clear()
        SystemUiHook.clear()
        StatusBridge.unregister()
        ReflectionCache.clear()
        ModuleConfig.unbind()
        HookHelper.unhookAll()
        return true
    }

    override fun onHotReloaded(param: XposedModuleInterface.HotReloadedParam) {
        param.oldHookHandles.forEach { handle -> runCatching { handle.unhook() } }
        log(Log.INFO, Constants.LOG_TAG, "hot_reloaded oldHandles=${param.oldHookHandles.size}")
    }
}
