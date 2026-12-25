package io.github.antigravityisland.core

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings

/**
 * Reflection-based HyperOS capability probe with short TTL caching.
 * Avoids hard dependencies on Xiaomi SDKs.
 */
object HyperOsCompat {

    private const val CACHE_TTL_MS = 30_000L
    private val FOCUS_PROVIDER_URI = Uri.parse("content://miui.statusbar.notification.public")

    @Volatile private var focusCachedAtMs: Long = 0L
    @Volatile private var cachedOsName: String? = null
    @Volatile private var cachedIslandSupported: Boolean? = null
    @Volatile private var cachedProtocol: Int? = null
    @Volatile private var cachedCanShowFocus: Boolean? = null

    private val systemPropGetMethod by lazy {
        runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            cls.getMethod("get", String::class.java, String::class.java)
        }.getOrNull()
    }

    fun invalidate() {
        focusCachedAtMs = 0L
        cachedOsName = null
        cachedIslandSupported = null
        cachedProtocol = null
        cachedCanShowFocus = null
    }

    fun isXiaomi(): Boolean {
        val osName = osVersionName()
        return osName.isNotEmpty() || getSystemProperty("ro.miui.ui.version.name").isNotEmpty()
    }

    fun osVersionName(): String {
        cachedOsName?.let { return it }
        val raw = getSystemProperty("ro.mi.os.version.name")
            .ifEmpty { getSystemProperty("ro.miui.ui.version.name") }
        val formatted = if (raw.isNotEmpty()) raw else "Non-HyperOS"
        cachedOsName = formatted
        return formatted
    }

    fun supportsIsland(): Boolean {
        cachedIslandSupported?.let { return it }
        val value = getSystemProperty("persist.sys.feature.island")
        val supported = value == "1" || value.equals("true", ignoreCase = true)
        cachedIslandSupported = supported
        return supported
    }

    fun protocolVersion(context: Context? = null): Int {
        val cached = cachedProtocol
        if (cached != null && cached > 0) return cached
        if (cached != null && context == null) return cached
        val proto = if (context != null) {
            runCatching {
                Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
            }.getOrDefault(0)
        } else {
            0
        }
        val resolved = when {
            proto > 0 -> proto
            supportsIsland() -> 3
            else -> 0
        }
        if (resolved > 0 || context != null) {
            cachedProtocol = resolved
        }
        return resolved
    }

    fun canShowFocus(context: Context, packageName: String = context.packageName): Boolean {
        val cached = cachedCanShowFocus
        if (cached != null && !isFocusExpired()) return cached
        val allowed = runCatching {
            val extras = Bundle().apply { putString("package", packageName) }
            val result = context.contentResolver.call(
                FOCUS_PROVIDER_URI,
                "canShowFocus",
                null,
                extras,
            )
            result?.getBoolean("canShowFocus", false) ?: false
        }.getOrDefault(false)
        cachedCanShowFocus = allowed
        focusCachedAtMs = SystemClock.elapsedRealtime()
        return allowed
    }

    @SuppressLint("PrivateApi")
    private fun getSystemProperty(key: String): String {
        val method = systemPropGetMethod ?: return ""
        return runCatching {
            (method.invoke(null, key, "") as? String).orEmpty()
        }.getOrDefault("")
    }

    private fun isFocusExpired(): Boolean {
        val at = focusCachedAtMs
        return at == 0L || SystemClock.elapsedRealtime() - at > CACHE_TTL_MS
    }
}
