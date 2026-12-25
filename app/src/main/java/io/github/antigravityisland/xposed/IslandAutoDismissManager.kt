package io.github.antigravityisland.xposed

import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.ModuleConfigSnapshot
import io.github.antigravityisland.core.StatusBridge
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reliable auto-dismiss failsafe and repost fix for Antigravity and self-test Super Islands on HyperOS 4.
 *
 * - Clears `FocusNotificationController.islandTimeoutRemovedList` on repost so repeated notifications
 *   with the same key can always re-appear on the island after a previous auto-dismiss.
 * - Schedules a main-thread failsafe at `islandTimeoutSec * 1000 + 500ms` so if native `islandTimeout`
 *   does not close the pill, only the island data is removed (`removeIslandDataByKey`) while keeping
 *   the notification intact in the shade.
 */
object IslandAutoDismissManager {

    private const val FOCUS_CONTROLLER_CLASS =
        "miui.systemui.notification.focus.FocusNotificationController"
    private const val GRACE_DELAY_MS = 500L

    private class PendingDismissal(
        val expectedSbn: StatusBarNotification,
    ) {
        @Volatile
        var cancelled = false
        lateinit var runnable: Runnable
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    private val pendingDismissals = ConcurrentHashMap<String, PendingDismissal>()
    private val reported = AtomicBoolean(false)

    @Volatile
    private var focusControllerRef: WeakReference<Any>? = null

    fun install(module: XposedModule, cl: ClassLoader) {
        val clazz = HookHelper.findClassOrNull(cl, FOCUS_CONTROLLER_CLASS) ?: return
        if (!hookedClasses.add(clazz)) return

        var count = HookHelper.hookAllConstructors(
            module = module,
            clazz = clazz,
            idPrefix = "dismiss:focus_ctrl:ctor",
        ) { chain ->
            val result = chain.proceed()
            focusControllerRef = WeakReference(chain.thisObject)
            result
        }

        val methods = runCatching { clazz.declaredMethods }.getOrNull().orEmpty()
        methods.forEachIndexed { idx, method ->
            if (method.name == "onNotificationPosted" && method.parameterTypes.isNotEmpty()) {
                val id = "dismiss:focus_ctrl:posted:${method.parameterTypes.size}:$idx"
                if (
                    HookHelper.hookMethod(module, method, id) { chain ->
                        runCatching {
                            focusControllerRef = WeakReference(chain.thisObject)
                            val sbn = findSbnArg(chain.args)
                            if (sbn != null && IslandTextAlignHook.isOwnedSbn(sbn)) {
                                val key = sbn.key
                                if (!key.isNullOrBlank()) {
                                    cancel(key)
                                    clearTimeoutRemovedKey(chain.thisObject, key)
                                }
                            }
                        }
                        chain.proceed()
                    } != null
                ) {
                    count++
                }
            }
        }

        if (count > 0 && reported.compareAndSet(false, true)) {
            val msg = "自动下岛兜底管理器已挂载 (hooks=$count)"
            module.log(Log.INFO, Constants.LOG_TAG, "DISMISS-01 $msg")
            StatusBridge.report(
                stage = Constants.STAGE_HOOK_OK,
                code = "DISMISS-01",
                message = msg,
            )
        }
    }

    fun scheduleIfConfigured(
        module: XposedModule,
        sbn: StatusBarNotification,
        config: ModuleConfigSnapshot,
    ) {
        val key = sbn.key?.takeIf { it.isNotBlank() } ?: return
        cancel(key)
        if (!config.enabled || config.islandTimeoutSec <= 0) return

        val delayMs = config.islandTimeoutSec.coerceIn(5, 300) * 1_000L + GRACE_DELAY_MS
        val request = PendingDismissal(expectedSbn = sbn)
        request.runnable = Runnable {
            if (request.cancelled || pendingDismissals[key] !== request) return@Runnable
            pendingDismissals.remove(key, request)

            val controller = focusControllerRef?.get() ?: return@Runnable
            val currentSbn = resolveSbn(controller, key)
            if (currentSbn == null) {
                // Already dismissed natively or removed by the user/app
                return@Runnable
            }
            if (!sameNotification(currentSbn, request.expectedSbn)) {
                return@Runnable
            }

            runCatching {
                val removedIslandOnly = invokeRemoveIslandOnly(controller, key, currentSbn)
                val mode = if (removedIslandOnly) "islandOnly" else invokeRemoveByKey(controller, key)
                val msg = "自动下岛已触发 (mode=$mode timeout=${config.islandTimeoutSec}s key=$key)"
                module.log(Log.INFO, Constants.LOG_TAG, "DISMISS-02 $msg")
                StatusBridge.report(
                    stage = Constants.STAGE_INJECT,
                    code = "DISMISS-02",
                    message = msg,
                )
            }.onFailure { t ->
                module.log(Log.WARN, Constants.LOG_TAG, "DISMISS-03 remove failed key=$key", t)
            }
        }

        pendingDismissals.put(key, request)?.let { previous ->
            previous.cancelled = true
            mainHandler.removeCallbacks(previous.runnable)
        }
        mainHandler.postDelayed(request.runnable, delayMs)
    }

    fun cancel(notificationKey: String?) {
        if (notificationKey.isNullOrBlank()) return
        pendingDismissals.remove(notificationKey)?.let { request ->
            request.cancelled = true
            mainHandler.removeCallbacks(request.runnable)
        }
    }

    fun clearAll() {
        val snapshot = pendingDismissals.values.toList()
        pendingDismissals.clear()
        snapshot.forEach { request ->
            request.cancelled = true
            mainHandler.removeCallbacks(request.runnable)
        }
        hookedClasses.clear()
        reported.set(false)
        focusControllerRef = null
    }

    private fun invokeRemoveIslandOnly(
        controller: Any,
        notificationKey: String,
        currentSbn: StatusBarNotification,
    ): Boolean {
        val method = ReflectionCache.findMethod(controller.javaClass, "removeIslandDataByKey:str_bool") {
            it.name == "removeIslandDataByKey" &&
                it.parameterCount == 2 &&
                it.parameterTypes[0] == String::class.java &&
                it.parameterTypes[1] == Boolean::class.javaPrimitiveType
        } ?: return false
        val updateNoFloat = currentSbn.notification?.extras?.getBoolean("miui.island.updateNoFloat", false) == true
        method.invoke(controller, notificationKey, updateNoFloat)
        return true
    }

    private fun invokeRemoveByKey(controller: Any, notificationKey: String): String {
        val direct = ReflectionCache.findMethod(controller.javaClass, "removeByKey:str") {
            it.name == "removeByKey" &&
                it.parameterCount == 1 &&
                it.parameterTypes[0] == String::class.java
        }
        if (direct != null) {
            direct.invoke(controller, notificationKey)
            return "removeByKey"
        }
        val synthetic = ReflectionCache.findMethod(controller.javaClass, "access_removeByKey:2") {
            it.name == "access\$removeByKey" &&
                it.parameterCount == 2 &&
                it.parameterTypes[1] == String::class.java
        } ?: error("removeByKey method unavailable")
        synthetic.invoke(null, controller, notificationKey)
        return "access\$removeByKey"
    }

    private fun resolveSbn(controller: Any, notificationKey: String): StatusBarNotification? {
        val map = ReflectionCache.readField(controller, "sbnMap") as? Map<*, *> ?: return null
        return runCatching { map[notificationKey] as? StatusBarNotification }.getOrNull()
    }

    private fun clearTimeoutRemovedKey(controller: Any, notificationKey: String) {
        val collection = ReflectionCache.readField(controller, "islandTimeoutRemovedList") as? MutableCollection<*>
            ?: return
        runCatching { collection.remove(notificationKey) }
    }

    private fun findSbnArg(args: List<Any?>): StatusBarNotification? {
        for (i in args.indices) {
            val item = args[i]
            if (item is StatusBarNotification) return item
        }
        return null
    }

    private fun sameNotification(
        current: StatusBarNotification,
        expected: StatusBarNotification,
    ): Boolean {
        if (current === expected) return true
        return current.key == expected.key &&
            current.postTime == expected.postTime &&
            current.uid == expected.uid &&
            current.id == expected.id &&
            current.tag == expected.tag
    }
}
