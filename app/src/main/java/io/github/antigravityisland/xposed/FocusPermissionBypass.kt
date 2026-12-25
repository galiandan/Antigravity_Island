package io.github.antigravityisland.xposed

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.StatusBridge
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Strictly scoped HyperOS 4 (OS4.0 / Android 17) focus-notification & Super Island whitelist bypass.
 *
 * Covers both main SystemUI and dynamically-loaded SystemUI plugin APK classes:
 *  - `com.miui.systemui.notification.NotificationSettingsManager`
 *      (`canShowFocusState`, `canShowFocusStateApp`, `mNotSupportBlockFocusList*`)
 *  - `miui.systemui.notification.NotificationSettingsManager`
 *      (`canPassXMSPermission`, `canShowFocus`, `canCustomFocus`)
 *  - `miui.systemui.notification.focus.FocusNotifUtils`
 *      (`canShowFocus`)
 *  - `miui.systemui.notification.focus.SignatureChecker`
 *      (`checkSignatures`)
 *  - `com.android.systemui.statusbar.notification.NotificationProviderPublic`
 *      (`call("canShowFocus", ...)`)
 */
object FocusPermissionBypass {

    private const val ARM_WINDOW_MS = 3_000L
    private const val SYSUI_SETTINGS_CLASS = "com.miui.systemui.notification.NotificationSettingsManager"
    private const val PLUGIN_SETTINGS_CLASS = "miui.systemui.notification.NotificationSettingsManager"
    private const val FOCUS_UTILS_CLASS = "miui.systemui.notification.focus.FocusNotifUtils"
    private const val SIG_CHECKER_CLASS = "miui.systemui.notification.focus.SignatureChecker"
    private const val PROVIDER_CLASS = "com.android.systemui.statusbar.notification.NotificationProviderPublic"

    private val armedAt = AtomicLong(0L)
    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    private val hookedTargets = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    @Volatile
    private var anyBypassHooked = false

    fun arm() {
        armedAt.set(SystemClock.elapsedRealtime())
    }

    fun isHooked(): Boolean = anyBypassHooked

    fun hookedSummary(): String = hookedTargets.toList().sorted().joinToString(", ")

    fun clear() {
        armedAt.set(0L)
        hookedClasses.clear()
        hookedTargets.clear()
        anyBypassHooked = false
    }

    private fun recentlyArmed(): Boolean {
        val at = armedAt.get()
        return at != 0L && (SystemClock.elapsedRealtime() - at) <= ARM_WINDOW_MS
    }

    private fun isAllowedPackage(pkg: String?): Boolean {
        if (!ModuleConfig.current.enabled) return false
        return when {
            pkg == Constants.ANTIGRAVITY_PKG -> true
            pkg == Constants.MODULE_PKG -> true
            pkg == null && recentlyArmed() -> true
            else -> false
        }
    }

    fun install(module: XposedModule, cl: ClassLoader) {
        var newlyHooked = 0

        // 1. Main SystemUI NotificationSettingsManager
        HookHelper.findClassOrNull(cl, SYSUI_SETTINGS_CLASS)?.let { cls ->
            if (hookedClasses.add(cls)) {
                var classCount = 0
                for (name in listOf("canShowFocusState", "canShowFocusStateApp")) {
                    classCount += HookHelper.hookAllMethods(
                        module = module,
                        clazz = cls,
                        methodName = name,
                        idPrefix = "bypass:sysui_settings:$name",
                    ) { chain ->
                        val pkg = findPackageArg(chain.args)
                        if (isAllowedPackage(pkg)) {
                            val returnType = (chain.executable as? Method)?.returnType
                            val override = when (returnType) {
                                Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> true
                                Int::class.javaPrimitiveType, Int::class.javaObjectType -> 1
                                else -> null
                            }
                            if (override != null) {
                                logAllow(module, SYSUI_SETTINGS_CLASS, name, pkg, override)
                                return@hookAllMethods override
                            }
                        }
                        chain.proceed()
                    }
                }
                classCount += HookHelper.hookAllConstructors(
                    module = module,
                    clazz = cls,
                    idPrefix = "bypass:sysui_settings:ctor",
                ) { chain ->
                    val result = chain.proceed()
                    if (ModuleConfig.current.enabled) {
                        ensureAllowedInNotBlockFocusList(chain.thisObject)
                    }
                    result
                }
                if (classCount > 0) {
                    hookedTargets.add("SysUI.SettingsMgr")
                    newlyHooked += classCount
                }
            }
        }

        // 2. Plugin APK NotificationSettingsManager
        HookHelper.findClassOrNull(cl, PLUGIN_SETTINGS_CLASS)?.let { cls ->
            if (hookedClasses.add(cls)) {
                var classCount = 0
                for (name in listOf("canPassXMSPermission", "canShowFocus", "canCustomFocus")) {
                    classCount += HookHelper.hookAllMethods(
                        module = module,
                        clazz = cls,
                        methodName = name,
                        idPrefix = "bypass:plugin_settings:$name",
                    ) { chain ->
                        val pkg = findPackageArg(chain.args)
                        if (isAllowedPackage(pkg)) {
                            val returnType = (chain.executable as? Method)?.returnType
                            val override = when (returnType) {
                                Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> true
                                Int::class.javaPrimitiveType, Int::class.javaObjectType -> 1
                                else -> null
                            }
                            if (override != null) {
                                logAllow(module, PLUGIN_SETTINGS_CLASS, name, pkg, override)
                                return@hookAllMethods override
                            }
                        }
                        chain.proceed()
                    }
                }
                if (classCount > 0) {
                    hookedTargets.add("Plugin.SettingsMgr")
                    newlyHooked += classCount
                }
            }
        }

        // 3. Plugin APK FocusNotifUtils
        HookHelper.findClassOrNull(cl, FOCUS_UTILS_CLASS)?.let { cls ->
            if (hookedClasses.add(cls)) {
                val classCount = HookHelper.hookAllMethods(
                    module = module,
                    clazz = cls,
                    methodName = "canShowFocus",
                    idPrefix = "bypass:focus_utils:canShowFocus",
                ) { chain ->
                    val pkg = findPackageArg(chain.args)
                    if (isAllowedPackage(pkg)) {
                        val returnType = (chain.executable as? Method)?.returnType
                        if (returnType == Boolean::class.javaPrimitiveType || returnType == Boolean::class.javaObjectType) {
                            logAllow(module, FOCUS_UTILS_CLASS, "canShowFocus", pkg, true)
                            return@hookAllMethods true
                        }
                    }
                    chain.proceed()
                }
                if (classCount > 0) {
                    hookedTargets.add("FocusNotifUtils")
                    newlyHooked += classCount
                }
            }
        }

        // 4. Plugin APK SignatureChecker
        HookHelper.findClassOrNull(cl, SIG_CHECKER_CLASS)?.let { cls ->
            if (hookedClasses.add(cls)) {
                val classCount = HookHelper.hookAllMethods(
                    module = module,
                    clazz = cls,
                    methodName = "checkSignatures",
                    idPrefix = "bypass:sig:checkSignatures",
                ) { chain ->
                    val pkg = findPackageArg(chain.args)
                    if (isAllowedPackage(pkg)) {
                        val returnType = (chain.executable as? Method)?.returnType
                        val override = when (returnType) {
                            Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> true
                            // PackageManager.SIGNATURE_MATCH == 0
                            Int::class.javaPrimitiveType, Int::class.javaObjectType -> 0
                            else -> null
                        }
                        if (override != null) {
                            logAllow(module, SIG_CHECKER_CLASS, "checkSignatures", pkg, override)
                            return@hookAllMethods override
                        }
                    }
                    chain.proceed()
                }
                if (classCount > 0) {
                    hookedTargets.add("SignatureChecker")
                    newlyHooked += classCount
                }
            }
        }

        // 5. NotificationProviderPublic ("canShowFocus")
        HookHelper.findClassOrNull(cl, PROVIDER_CLASS)?.let { cls ->
            if (hookedClasses.add(cls)) {
                val classCount = HookHelper.hookAllMethods(
                    module = module,
                    clazz = cls,
                    methodName = "call",
                    idPrefix = "bypass:provider:call",
                ) { chain ->
                    val result = chain.proceed() as? Bundle
                    val args = chain.args
                    if (args.isNotEmpty() && args[0] == "canShowFocus") {
                        val arg = if (args.size > 1) args[1] as? String else null
                        var bundle: Bundle? = null
                        for (i in args.indices) {
                            val item = args[i]
                            if (item is Bundle) {
                                bundle = item
                                break
                            }
                        }
                        val pkg = if (!arg.isNullOrBlank()) {
                            arg
                        } else {
                            bundle?.getString("package")
                                ?: bundle?.getString("pkg")
                                ?: bundle?.getString("packageName")
                        }
                        if (isAllowedPackage(pkg)) {
                            return@hookAllMethods (result ?: Bundle()).apply {
                                putBoolean("canShowFocus", true)
                            }
                        }
                    }
                    result
                }
                if (classCount > 0) {
                    hookedTargets.add("ProviderPublic")
                    newlyHooked += classCount
                }
            }
        }

        if (newlyHooked > 0) {
            anyBypassHooked = true
            val summary = hookedSummary()
            module.log(
                Log.INFO,
                Constants.LOG_TAG,
                "PERM-01 bypass hooked methods=$newlyHooked targets=[$summary] loader=${cl.javaClass.simpleName}"
            )
            StatusBridge.report(
                stage = Constants.STAGE_BYPASS_OK,
                code = "PERM-01",
                message = "白名单放行已挂载: $summary",
                bypass = true,
                bypassDetailUpdate = summary,
            )
        }
    }

    private fun ensureAllowedInNotBlockFocusList(manager: Any?) {
        manager ?: return
        val allowed = listOf(Constants.ANTIGRAVITY_PKG, Constants.MODULE_PKG)
        for (fieldName in listOf("mNotSupportBlockFocusListLocal", "mNotSupportBlockFocusList")) {
            runCatching {
                val field = ReflectionCache.findField(manager.javaClass, fieldName) ?: return@runCatching
                val current = field.get(manager) as? List<*> ?: return@runCatching
                val missing = allowed.filterNot { it in current }
                if (missing.isNotEmpty()) {
                    val updated = ArrayList<Any?>(current.size + missing.size).apply {
                        addAll(current)
                        addAll(missing)
                    }
                    field.set(manager, updated)
                }
            }
        }
    }

    private fun findPackageArg(args: List<Any?>): String? {
        var firstString: String? = null
        for (i in args.indices) {
            val arg = args[i]
            if (arg is String) {
                if (arg == Constants.ANTIGRAVITY_PKG || arg == Constants.MODULE_PKG) {
                    return arg
                }
                if (firstString == null) firstString = arg
            }
        }
        return firstString
    }

    private fun logAllow(module: XposedModule, cls: String, method: String, pkg: String?, value: Any) {
        if (ModuleConfig.current.verboseLog) {
            module.log(Log.DEBUG, Constants.LOG_TAG, "PERM-03 allow $cls#$method pkg=$pkg -> $value")
        }
    }
}
