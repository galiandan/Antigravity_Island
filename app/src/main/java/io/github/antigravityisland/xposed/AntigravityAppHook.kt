package io.github.antigravityisland.xposed

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.util.Log
import io.github.antigravityisland.core.AgentStateTracker
import io.github.antigravityisland.core.AntigravityParser
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.FocusParamBuilder
import io.github.antigravityisland.core.HyperOsCompat
import io.github.antigravityisland.core.IslandPayload
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.RawNotificationDumper
import io.github.antigravityisland.core.StatusBridge
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Primary in-place injection & observer hook inside `com.google.android.apps.antigravity`.
 *
 * Injects `miui.focus.param` / `miui.focus.pics` directly into Antigravity's own notifications
 * at `NotificationManager.notify*` time so SystemUI renders them natively as Super Islands.
 */
object AntigravityAppHook {

    private val installed = AtomicBoolean(false)
    private val tracker = AgentStateTracker()
    private val seenFingerprints = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var appContext: Application? = null

    fun clear() {
        installed.set(false)
        seenFingerprints.clear()
        tracker.clear()
        appContext = null
    }

    fun install(module: XposedModule, @Suppress("UNUSED_PARAMETER") cl: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return

        HookHelper.hookAllMethods(
            module = module,
            clazz = Application::class.java,
            methodName = "onCreate",
            idPrefix = "ag:app_oncreate",
        ) { chain ->
            val result = chain.proceed()
            val app = chain.thisObject as? Application
            if (app != null && appContext == null) {
                appContext = app
                StatusBridge.attachContext(app)
                StatusBridge.registerPingResponder(app)
                cleanupLegacyLiveRun(app)
                StatusBridge.report(
                    stage = Constants.STAGE_APP_LOADED,
                    code = "APP-01",
                    message = "Antigravity 发端原位注岛已挂载",
                    contextOverride = app,
                )
            }
            result
        }

        val notifyInterceptor = XposedInterface.Hooker { chain ->
            val args = chain.args
            val methodName = (chain.executable as? Method)?.name.orEmpty()
            var notifIndex = -1
            for (i in args.indices) {
                if (args[i] is Notification) {
                    notifIndex = i
                    break
                }
            }
            val original = if (notifIndex >= 0) args[notifIndex] as? Notification else null
            if (original == null) {
                return@Hooker chain.proceed()
            }

            if (methodName == "notifyAsPackage") {
                val targetPkg = args.getOrNull(0) as? String
                if (targetPkg != null && targetPkg != Constants.ANTIGRAVITY_PKG) {
                    return@Hooker chain.proceed()
                }
            }

            val tagIndex = if (methodName == "notifyAsPackage") 1 else 0
            val tag = args.getOrNull(tagIndex) as? String
            var id = 0
            for (i in args.indices) {
                val item = args[i]
                if (item is Int) {
                    id = item
                    break
                }
            }
            val key = "${Constants.ANTIGRAVITY_PKG}:$id:${tag ?: ""}"
            val cfg = ModuleConfig.current

            runCatching {
                if (cfg.dumpEnabled) {
                    val title = original.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                    val text = original.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                    val fp = RawNotificationDumper.fingerprint(
                        channelId = runCatching { original.channelId }.getOrNull(),
                        flags = original.flags,
                        title = title,
                        text = text,
                        actionCount = original.actions?.size ?: 0,
                    )
                    if (seenFingerprints.add(fp)) {
                        if (seenFingerprints.size > 60) {
                            seenFingerprints.clear()
                            seenFingerprints.add(fp)
                        }
                        val dump = RawNotificationDumper.dump(
                            source = "AntigravityApp",
                            key = key,
                            pkg = Constants.ANTIGRAVITY_PKG,
                            id = id,
                            tag = tag,
                            n = original,
                        )
                        StatusBridge.reportDump(
                            source = "AntigravityApp",
                            key = key,
                            channelId = runCatching { original.channelId }.getOrNull(),
                            dumpText = dump,
                            contextOverride = appContext,
                        )
                    }
                }
            }

            val replacement: Notification? = if (
                cfg.enabled && original.extras?.containsKey(FocusParamBuilder.KEY_PARAM) != true
            ) {
                runCatching {
                    val raw = AntigravityParser.extractRaw(key, Constants.ANTIGRAVITY_PKG, original, tag = tag)
                    val parsed = AntigravityParser.parse(raw, cfg) ?: return@runCatching null
                    runCatching {
                        val active = appContext?.getSystemService(NotificationManager::class.java)?.activeNotifications
                        if (active != null) {
                            val liveKeys = HashSet<String>(active.size)
                            for (sbn in active) {
                                val flags = sbn.notification?.flags ?: 0
                                if ((flags and AntigravityParser.FLAG_GROUP_SUMMARY) == 0) {
                                    liveKeys.add("${sbn.packageName}:${sbn.id}:${sbn.tag ?: ""}")
                                }
                            }
                            tracker.retainActiveKeys(liveKeys)
                        }
                    }
                    val (tracked, isDuplicateFinished) = tracker.recordEvent(parsed)
                    val proto = HyperOsCompat.protocolVersion(appContext).coerceAtLeast(3)
                    val resultPair = IslandPayload.attachToClone(
                        n = original,
                        event = tracked,
                        config = cfg,
                        protocol = proto,
                        suppressFirstFloat = isDuplicateFinished,
                        context = appContext,
                    )
                    if (resultPair != null) {
                        val msg = "src=AppHook stage=${tracked.stage} kind=${tracked.needsYouKind} " +
                            "count=${tracked.pendingNeedsYouCount} ch=${tracked.channelId ?: "<null>"} bytes=${resultPair.second}"
                        module.log(Log.INFO, Constants.LOG_TAG, "APP-03 $msg")
                        StatusBridge.report(
                            stage = Constants.STAGE_INJECT,
                            code = "APP-03",
                            message = msg,
                            contextOverride = appContext,
                        )
                    }
                    resultPair?.first
                }.onFailure { t ->
                    module.log(Log.WARN, Constants.LOG_TAG, "APP-04 enrich_fail key=$key", t)
                }.getOrNull()
            } else {
                null
            }

            if (replacement != null) {
                val newArgs = args.toTypedArray()
                newArgs[notifIndex] = replacement
                chain.proceed(newArgs)
            } else {
                chain.proceed()
            }
        }

        val notifyCount = hookNotifyMethods(module, "notify", "ag:nm:notify", notifyInterceptor) +
            hookNotifyMethods(module, "notifyAsUser", "ag:nm:notifyAsUser", notifyInterceptor) +
            hookNotifyMethods(module, "notifyAsPackage", "ag:nm:notifyAsPackage", notifyInterceptor)

        val cancelCount = HookHelper.hookAllMethods(
            module = module,
            clazz = NotificationManager::class.java,
            methodName = "cancel",
            idPrefix = "ag:nm:cancel",
        ) { chain ->
            runCatching {
                var tag: String? = null
                var id: Int? = null
                val args = chain.args
                for (i in args.indices) {
                    val item = args[i]
                    if (tag == null && item is String) tag = item
                    if (id == null && item is Int) id = item
                }
                if (id != null) {
                    tracker.onRemoved("${Constants.ANTIGRAVITY_PKG}:$id:${tag ?: ""}")
                }
            }
            if (ModuleConfig.current.verboseLog) {
                module.log(Log.DEBUG, Constants.LOG_TAG, "APP-02 notify cancel args=${chain.args.joinToString()}")
            }
            chain.proceed()
        }

        val cancelAllCount = HookHelper.hookAllMethods(
            module = module,
            clazz = NotificationManager::class.java,
            methodName = "cancelAll",
            idPrefix = "ag:nm:cancelAll",
        ) { chain ->
            tracker.clear()
            if (ModuleConfig.current.verboseLog) {
                module.log(Log.DEBUG, Constants.LOG_TAG, "APP-02 notify cancelAll")
            }
            chain.proceed()
        }

        module.log(Log.INFO, Constants.LOG_TAG, "APP-01 installed notify=$notifyCount cancel=$cancelCount cancelAll=$cancelAllCount")
    }

    private fun hookNotifyMethods(
        module: XposedModule,
        methodName: String,
        idPrefix: String,
        interceptor: XposedInterface.Hooker,
    ): Int {
        var count = 0
        val methods = runCatching { NotificationManager::class.java.declaredMethods }.getOrNull() ?: return 0
        methods.forEachIndexed { idx, method ->
            if (method.name == methodName && method.parameterTypes.any { it == Notification::class.java }) {
                val id = "$idPrefix:${method.parameterTypes.size}:$idx"
                if (HookHelper.hookMethod(module, method, id, interceptor = interceptor) != null) {
                    count++
                }
            }
        }
        return count
    }

    private fun cleanupLegacyLiveRun(app: Application) {
        runCatching {
            val nm = app.getSystemService(NotificationManager::class.java) ?: return
            nm.cancel(Constants.LEGACY_LIVE_RUN_TAG, Constants.LEGACY_LIVE_RUN_NOTIFICATION_ID)
            nm.deleteNotificationChannel(Constants.LEGACY_LIVE_RUN_CHANNEL_ID)
        }
    }
}
