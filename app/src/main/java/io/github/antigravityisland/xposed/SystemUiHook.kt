package io.github.antigravityisland.xposed

import android.app.Application
import android.content.Context
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import dalvik.system.DexFile
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.HyperOsCompat
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.StatusBridge
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Installs all SystemUI hooks and watches lazily-created HyperOS 4 plugin ClassLoaders.
 */
object SystemUiHook {

    private val PIPELINE_CLASSES = listOf(
        "com.miui.systemui.notification.MiuiBaseNotifUtil",
        "miui.systemui.notification.MiuiBaseNotifUtil",
        "com.android.systemui.statusbar.notification.MiuiBaseNotifUtil",
        "com.miui.systemui.notification.MiuiNotifUtil",
    )

    private const val MIUI_LISTENER_CLASS = "com.android.systemui.statusbar.notification.MiuiNotificationListener"
    private const val PLUGIN_FACTORY_CLASS = "com.android.systemui.shared.plugins.PluginInstance\$PluginFactory"
    private const val PLUGIN_MARKER_ISLAND = "miui.systemui.dynamicisland.window.content.DynamicIslandContentView"
    private const val PLUGIN_MARKER_FOCUS = "miui.systemui.notification.focus.FocusNotifUtils"

    private val visitedLoaders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())
    )
    private val appHookInstalled = AtomicBoolean(false)
    private val loaderWatchInstalled = AtomicBoolean(false)
    private val fallbackHookInstalled = AtomicBoolean(false)
    private val reconDone = AtomicBoolean(false)
    private val configListenerRegistered = AtomicBoolean(false)
    private val islandPluginCaptured = AtomicBoolean(false)
    private val focusPluginCaptured = AtomicBoolean(false)
    private val dexWatcherUnhooked = AtomicBoolean(false)
    private val dexWatcherHandles = Collections.synchronizedList(ArrayList<XposedInterface.HookHandle>())

    @Volatile
    private var pipelineHooked = false

    @Volatile
    private var systemUiContext: Context? = null

    fun clear() {
        visitedLoaders.clear()
        appHookInstalled.set(false)
        loaderWatchInstalled.set(false)
        fallbackHookInstalled.set(false)
        reconDone.set(false)
        configListenerRegistered.set(false)
        islandPluginCaptured.set(false)
        focusPluginCaptured.set(false)
        dexWatcherUnhooked.set(false)
        dexWatcherHandles.clear()
        pipelineHooked = false
        systemUiContext = null
    }

    fun install(module: XposedModule, cl: ClassLoader) {
        if (configListenerRegistered.compareAndSet(false, true)) {
            ModuleConfig.addChangeListener { cfg ->
                IslandTextAlignHook.onConfigChanged(cfg)
                IslandEffectsHook.onConfigChanged(cfg)
                IslandInnerAnimHook.onConfigChanged(cfg)
            }
        }
        if (!visitedLoaders.add(cl)) return

        hookApplicationCreate(module)
        hookPipeline(module, cl)
        hookMiuiListener(module, cl)
        FocusPermissionBypass.install(module, cl)
        IslandTextAlignHook.install(module, cl)
        IslandAutoDismissManager.install(module, cl)
        IslandEffectsHook.install(module, cl)
        hookPluginFactory(module, cl)
        inspectLoaderAndMaybeUnhook(module, cl)
        if (!dexWatcherUnhooked.get()) {
            watchPluginClassLoaders(module)
        }

        if (!pipelineHooked) {
            hookAospListenerFallback(module)
        }
    }

    private fun hookPipeline(module: XposedModule, cl: ClassLoader) {
        for (className in PIPELINE_CLASSES) {
            val clazz = HookHelper.findClassOrNull(cl, className) ?: continue
            val count = HookHelper.hookAllMethods(
                module = module,
                clazz = clazz,
                methodName = "generateInnerNotifBean",
                idPrefix = "sysui:pipeline:${clazz.simpleName}",
            ) { chain ->
                val sbn = findSbnArg(chain.args)
                if (sbn != null) {
                    NotificationEnricher.onNotificationPosted(module, sbn, systemUiContext)
                }
                chain.proceed()
            }
            if (count > 0) {
                pipelineHooked = true
                module.log(Log.INFO, Constants.LOG_TAG, "HOOK-01 pipeline hit=$className overloads=$count")
                StatusBridge.report(
                    stage = Constants.STAGE_HOOK_OK,
                    code = "HOOK-01",
                    message = "主注入点命中: ${clazz.simpleName} (overloads=$count)",
                    pipelineClass = className,
                )
                return
            }
        }
    }

    private fun hookMiuiListener(module: XposedModule, cl: ClassLoader) {
        val clazz = HookHelper.findClassOrNull(cl, MIUI_LISTENER_CLASS) ?: return
        val posted = HookHelper.hookAllMethods(
            module = module,
            clazz = clazz,
            methodName = "onNotificationPosted",
            idPrefix = "sysui:miui_listener:posted",
        ) { chain ->
            if (!pipelineHooked) {
                val sbn = findSbnArg(chain.args)
                if (sbn != null) {
                    NotificationEnricher.onNotificationPosted(module, sbn, systemUiContext)
                }
            }
            chain.proceed()
        }
        val removed = HookHelper.hookAllMethods(
            module = module,
            clazz = clazz,
            methodName = "onNotificationRemoved",
            idPrefix = "sysui:miui_listener:removed",
        ) { chain ->
            val sbn = findSbnArg(chain.args)
            NotificationEnricher.onNotificationRemoved(sbn)
            chain.proceed()
        }
        if (posted > 0 || removed > 0) {
            module.log(Log.INFO, Constants.LOG_TAG, "HOOK-03 MiuiNotificationListener posted=$posted removed=$removed")
        }
    }

    private fun hookAospListenerFallback(module: XposedModule) {
        if (!fallbackHookInstalled.compareAndSet(false, true)) return
        val nls = runCatching { Class.forName("android.service.notification.NotificationListenerService") }.getOrNull()
            ?: return
        val posted = HookHelper.hookAllMethods(
            module = module,
            clazz = nls,
            methodName = "onNotificationPosted",
            idPrefix = "sysui:aosp_nls:posted",
        ) { chain ->
            if (!pipelineHooked) {
                val sbn = findSbnArg(chain.args)
                if (sbn != null) {
                    NotificationEnricher.onNotificationPosted(module, sbn, systemUiContext)
                }
            }
            chain.proceed()
        }
        val removed = HookHelper.hookAllMethods(
            module = module,
            clazz = nls,
            methodName = "onNotificationRemoved",
            idPrefix = "sysui:aosp_nls:removed",
        ) { chain ->
            val sbn = findSbnArg(chain.args)
            NotificationEnricher.onNotificationRemoved(sbn)
            chain.proceed()
        }
        module.log(Log.INFO, Constants.LOG_TAG, "HOOK-07 AOSP NLS fallback posted=$posted removed=$removed")
    }

    private fun hookPluginFactory(module: XposedModule, cl: ClassLoader) {
        val factory = HookHelper.findClassOrNull(cl, PLUGIN_FACTORY_CLASS) ?: return
        HookHelper.hookAllMethods(
            module = module,
            clazz = factory,
            methodName = "createPluginContext",
            idPrefix = "sysui:plugin_factory",
        ) { chain ->
            val result = chain.proceed()
            val pluginLoader = (result as? Context)?.classLoader
            if (pluginLoader != null && visitedLoaders.add(pluginLoader)) {
                module.log(Log.INFO, Constants.LOG_TAG, "HOOK-06 plugin loader=${pluginLoader.javaClass.simpleName}")
                hookPipeline(module, pluginLoader)
                hookMiuiListener(module, pluginLoader)
                FocusPermissionBypass.install(module, pluginLoader)
                IslandTextAlignHook.install(module, pluginLoader)
                IslandAutoDismissManager.install(module, pluginLoader)
                IslandEffectsHook.install(module, pluginLoader)
                inspectLoaderAndMaybeUnhook(module, pluginLoader)
            }
            result
        }
    }

    /**
     * HyperOS 4 loads the focus-notification plugin (`NotificationSettingsManager`, `SignatureChecker`)
     * via a separate `BaseDexClassLoader` created after SystemUI starts. Fast-probing two marker
     * classes avoids ~25 ClassNotFoundExceptions on unrelated loaders while reliably catching the plugin,
     * and the watcher unhooks itself automatically once both plugins and the main pipeline are hooked.
     */
    private fun watchPluginClassLoaders(module: XposedModule) {
        if (dexWatcherUnhooked.get() || !loaderWatchInstalled.compareAndSet(false, true)) return
        val baseDex = runCatching { Class.forName("dalvik.system.BaseDexClassLoader") }.getOrNull() ?: return
        val handles = HookHelper.hookAllConstructorsReturningHandles(
            module = module,
            clazz = baseDex,
            idPrefix = "sysui:dexloader_watch",
        ) { chain ->
            val result = chain.proceed()
            val loader = chain.thisObject as? ClassLoader
            if (loader != null && visitedLoaders.add(loader)) {
                if (!pipelineHooked) {
                    hookPipeline(module, loader)
                }
                inspectLoaderAndMaybeUnhook(module, loader, installHooksOnMatch = true)
            }
            result
        }
        if (dexWatcherUnhooked.get()) {
            HookHelper.unhookHandles(handles)
        } else {
            dexWatcherHandles.addAll(handles)
        }
        module.log(Log.INFO, Constants.LOG_TAG, "HOOK-06 watching BaseDexClassLoader ctors=${handles.size}")
    }

    private fun inspectLoaderAndMaybeUnhook(
        module: XposedModule,
        loader: ClassLoader,
        installHooksOnMatch: Boolean = false,
    ) {
        val isIslandLoader = !islandPluginCaptured.get() &&
            HookHelper.findClassOrNull(loader, PLUGIN_MARKER_ISLAND) != null
        val isFocusLoader = !focusPluginCaptured.get() &&
            HookHelper.findClassOrNull(loader, PLUGIN_MARKER_FOCUS) != null
        if (isIslandLoader) islandPluginCaptured.set(true)
        if (isFocusLoader) focusPluginCaptured.set(true)
        if (installHooksOnMatch && (isIslandLoader || isFocusLoader)) {
            FocusPermissionBypass.install(module, loader)
            IslandTextAlignHook.install(module, loader)
            IslandAutoDismissManager.install(module, loader)
            IslandEffectsHook.install(module, loader)
        }
        if (pipelineHooked && islandPluginCaptured.get() && focusPluginCaptured.get()) {
            unhookDexWatcher(module)
        }
    }

    private fun unhookDexWatcher(module: XposedModule) {
        if (!dexWatcherUnhooked.compareAndSet(false, true)) return
        val toUnhook = synchronized(dexWatcherHandles) {
            val copy = dexWatcherHandles.toList()
            dexWatcherHandles.clear()
            copy
        }
        if (toUnhook.isNotEmpty()) {
            HookHelper.unhookHandles(toUnhook)
            module.log(
                Log.INFO,
                Constants.LOG_TAG,
                "HOOK-09 BaseDexClassLoader watcher auto-unhooked (island+focus captured)"
            )
        }
    }

    private fun hookApplicationCreate(module: XposedModule) {
        if (!appHookInstalled.compareAndSet(false, true)) return
        HookHelper.hookAllMethods(
            module = module,
            clazz = Application::class.java,
            methodName = "onCreate",
            idPrefix = "sysui:app_oncreate",
        ) { chain ->
            val result = chain.proceed()
            val app = chain.thisObject as? Application
            if (app != null && systemUiContext == null) {
                systemUiContext = app
                StatusBridge.attachContext(app)
                StatusBridge.registerPingResponder(app)
                IslandInnerAnimHook.attachContext(app)
                val proto = HyperOsCompat.protocolVersion(app)
                val os = HyperOsCompat.osVersionName()
                StatusBridge.report(
                    stage = if (pipelineHooked) Constants.STAGE_HOOK_OK else Constants.STAGE_HOOK_MISS,
                    code = "INIT-01",
                    message = "SystemUI 已挂载 | os=$os | proto=$proto | api=${Build.VERSION.SDK_INT} | pipeline=$pipelineHooked | bypass=${FocusPermissionBypass.isHooked()}",
                    contextOverride = app,
                )
                if (!pipelineHooked && reconDone.compareAndSet(false, true)) {
                    reconSystemUi(module, app)
                }
            }
            result
        }
    }

    private fun findSbnArg(args: List<Any?>): StatusBarNotification? {
        for (i in args.indices) {
            val item = args[i]
            if (item is StatusBarNotification) return item
        }
        return null
    }

    /** One-shot diagnostic scan if MiuiBaseNotifUtil was renamed on a future HyperOS build. */
    @Suppress("DEPRECATION")
    private fun reconSystemUi(module: XposedModule, app: Application) {
        runCatching {
            val sourceDir = app.applicationInfo?.sourceDir ?: return
            val dex = DexFile(sourceDir)
            val hits = ArrayList<String>(30)
            try {
                val entries = dex.entries()
                while (entries.hasMoreElements() && hits.size < 30) {
                    val name = entries.nextElement()
                    val simple = name.substringAfterLast('.')
                    if (simple.contains("NotifUtil") ||
                        simple.contains("FocusNotif") ||
                        simple.contains("FocusNotification") ||
                        simple.contains("NotificationSettingsManager") ||
                        simple.contains("SignatureChecker") ||
                        simple.contains("Island")
                    ) {
                        hits += name
                    }
                }
            } finally {
                runCatching { dex.close() }
            }
            val summary = "recon(${hits.size}): " + hits.joinToString(", ")
            module.log(Log.INFO, Constants.LOG_TAG, "HOOK-08 $summary")
            StatusBridge.report(
                stage = Constants.STAGE_HOOK_MISS,
                code = "HOOK-08",
                message = summary,
                contextOverride = app,
            )
        }
    }
}
