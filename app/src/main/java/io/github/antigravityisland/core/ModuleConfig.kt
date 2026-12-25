package io.github.antigravityisland.core

import android.content.SharedPreferences
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Immutable snapshot of module configuration.
 * Thread-safe across SystemUI binder/worker threads via @Volatile swap.
 */
data class ModuleConfigSnapshot(
    val enabled: Boolean = true,
    val islandForNeedsYou: Boolean = true,
    val islandForFinished: Boolean = true,
    val islandForUnknown: Boolean = true,
    val floatOnNeedsYou: Boolean = true,
    val floatOnFinished: Boolean = true,
    val showMultiTaskBadge: Boolean = true,
    val islandTimeoutSec: Int = 20,
    val centerLeftText: Boolean = true,
    val islandAnimations: Boolean = true,
    val innerAnimStyle: Int = InnerAnimMath.STYLE_BREATHE,
    val outerGlowLevel: Int = 1,
    val lockscreenRedact: Boolean = true,
    val promotedFallback: Boolean = true,
    val dumpEnabled: Boolean = false,
    val verboseLog: Boolean = false,
    val needsYouChannelHint: String = "",
    val finishedChannelHint: String = "",
) {
    val innerAnimationsEnabled: Boolean
        get() = innerAnimStyle != InnerAnimMath.STYLE_OFF
}

object ModuleConfig {
    const val KEY_ENABLED = "enabled"
    const val KEY_ISLAND_NEEDS_YOU = "island_needs_you"
    const val KEY_ISLAND_FINISHED = "island_finished"
    const val KEY_ISLAND_UNKNOWN = "island_unknown"
    const val KEY_FLOAT_NEEDS_YOU = "float_needs_you"
    const val KEY_FLOAT_FINISHED = "float_finished"
    const val KEY_MULTI_TASK_BADGE = "show_multi_task_badge"
    const val KEY_ISLAND_TIMEOUT = "island_timeout_sec"
    const val KEY_CENTER_LEFT_TEXT = "center_left_text"
    const val KEY_ISLAND_ANIMATIONS = "island_animations"
    const val KEY_INNER_ANIMATIONS = "inner_animations"
    const val KEY_INNER_ANIM_STYLE = "inner_anim_style"
    const val KEY_OUTER_GLOW_LEVEL = "outer_glow_level"
    const val KEY_LOCKSCREEN_REDACT = "lockscreen_redact"
    const val KEY_PROMOTED_FALLBACK = "promoted_fallback"
    const val KEY_DUMP_ENABLED = "dump_enabled"
    const val KEY_VERBOSE_LOG = "verbose_log"
    const val KEY_CHANNEL_NEEDS_YOU = "channel_needs_you_hint"
    const val KEY_CHANNEL_FINISHED = "channel_finished_hint"

    /** `0` means persistent (no auto-dismiss). */
    val TIMEOUT_OPTIONS = listOf(10, 15, 20, 30, 60, 0)

    /** `0=关闭, 1=静谧呼吸, 2=同步扫光, 3=星云极光` */
    val INNER_ANIM_STYLES = listOf(
        InnerAnimMath.STYLE_OFF,
        InnerAnimMath.STYLE_BREATHE,
        InnerAnimMath.STYLE_SYNC_SWEEP,
        InnerAnimMath.STYLE_AURORA_ORBIT,
    )

    fun innerAnimLabel(style: Int): String = when (style) {
        InnerAnimMath.STYLE_OFF -> "关闭"
        InnerAnimMath.STYLE_BREATHE -> "静谧呼吸"
        InnerAnimMath.STYLE_SYNC_SWEEP -> "同步扫光"
        InnerAnimMath.STYLE_AURORA_ORBIT -> "星云极光"
        else -> "静谧呼吸"
    }

    fun innerAnimDescription(style: Int): String = when (style) {
        InnerAnimMath.STYLE_OFF -> "关闭岛内附加动效，仅保留原生样式或外侧流光"
        InnerAnimMath.STYLE_BREATHE -> "推荐：柔和内光呼吸与 Logo 轻浮，无独立文字扫光，不与外侧光波打架"
        InnerAnimMath.STYLE_SYNC_SWEEP -> "单束物理对齐光波依次拂过 Logo、左状态字与右标题，建议关闭或调低外光体验更佳"
        InnerAnimMath.STYLE_AURORA_ORBIT -> "单一光源沿内缘与玻璃同步流动，文字保持稳重清晰"
        else -> innerAnimDescription(InnerAnimMath.STYLE_BREATHE)
    }

    /** `0=关闭, 1=微光, 2=适中, 3=明亮` */
    val OUTER_GLOW_LEVELS = listOf(0, 1, 2, 3)

    fun outerGlowLabel(level: Int): String = when (level) {
        0 -> "关闭"
        1 -> "微光"
        2 -> "适中"
        3 -> "明亮"
        else -> "微光"
    }

    @Volatile
    var current: ModuleConfigSnapshot = ModuleConfigSnapshot()
        private set

    private val changeListeners = CopyOnWriteArrayList<(ModuleConfigSnapshot) -> Unit>()

    private var boundPrefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
        reloadFrom(prefs)
    }

    fun addChangeListener(cb: (ModuleConfigSnapshot) -> Unit) {
        changeListeners.addIfAbsent(cb)
    }

    fun removeChangeListener(cb: (ModuleConfigSnapshot) -> Unit) {
        changeListeners.remove(cb)
    }

    /** Bind to libxposed RemotePreferences (or local SharedPreferences fallback). */
    @Synchronized
    fun bind(prefs: SharedPreferences) {
        boundPrefs?.unregisterOnSharedPreferenceChangeListener(listener)
        boundPrefs = prefs
        reloadFrom(prefs)
        runCatching { prefs.registerOnSharedPreferenceChangeListener(listener) }
    }

    @Synchronized
    fun unbind() {
        boundPrefs?.let { prefs ->
            runCatching { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        boundPrefs = null
        changeListeners.clear()
    }

    fun reloadFrom(prefs: SharedPreferences) {
        val rawTimeout = prefs.getInt(KEY_ISLAND_TIMEOUT, 20)
        val coercedTimeout = if (rawTimeout <= 0) 0 else rawTimeout.coerceIn(5, 300)
        val rawInnerStyle = if (prefs.contains(KEY_INNER_ANIM_STYLE)) {
            prefs.getInt(KEY_INNER_ANIM_STYLE, InnerAnimMath.STYLE_BREATHE)
        } else {
            val legacyEnabled = prefs.getBoolean(KEY_INNER_ANIMATIONS, true)
            if (legacyEnabled) InnerAnimMath.STYLE_BREATHE else InnerAnimMath.STYLE_OFF
        }
        val next = ModuleConfigSnapshot(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            islandForNeedsYou = prefs.getBoolean(KEY_ISLAND_NEEDS_YOU, true),
            islandForFinished = prefs.getBoolean(KEY_ISLAND_FINISHED, true),
            islandForUnknown = prefs.getBoolean(KEY_ISLAND_UNKNOWN, true),
            floatOnNeedsYou = prefs.getBoolean(KEY_FLOAT_NEEDS_YOU, true),
            floatOnFinished = prefs.getBoolean(KEY_FLOAT_FINISHED, true),
            showMultiTaskBadge = prefs.getBoolean(KEY_MULTI_TASK_BADGE, true),
            islandTimeoutSec = coercedTimeout,
            centerLeftText = prefs.getBoolean(KEY_CENTER_LEFT_TEXT, true),
            islandAnimations = prefs.getBoolean(KEY_ISLAND_ANIMATIONS, true),
            innerAnimStyle = rawInnerStyle.coerceIn(0, 3),
            outerGlowLevel = prefs.getInt(KEY_OUTER_GLOW_LEVEL, 1).coerceIn(0, 3),
            lockscreenRedact = prefs.getBoolean(KEY_LOCKSCREEN_REDACT, true),
            promotedFallback = prefs.getBoolean(KEY_PROMOTED_FALLBACK, true),
            dumpEnabled = prefs.getBoolean(KEY_DUMP_ENABLED, false),
            verboseLog = prefs.getBoolean(KEY_VERBOSE_LOG, false),
            needsYouChannelHint = prefs.getString(KEY_CHANNEL_NEEDS_YOU, "")?.trim().orEmpty(),
            finishedChannelHint = prefs.getString(KEY_CHANNEL_FINISHED, "")?.trim().orEmpty(),
        )
        current = next
        notifyListeners(next)
    }

    fun applyTo(prefs: SharedPreferences, snapshot: ModuleConfigSnapshot) {
        val coercedStyle = snapshot.innerAnimStyle.coerceIn(0, 3)
        prefs.edit()
            .putBoolean(KEY_ENABLED, snapshot.enabled)
            .putBoolean(KEY_ISLAND_NEEDS_YOU, snapshot.islandForNeedsYou)
            .putBoolean(KEY_ISLAND_FINISHED, snapshot.islandForFinished)
            .putBoolean(KEY_ISLAND_UNKNOWN, snapshot.islandForUnknown)
            .putBoolean(KEY_FLOAT_NEEDS_YOU, snapshot.floatOnNeedsYou)
            .putBoolean(KEY_FLOAT_FINISHED, snapshot.floatOnFinished)
            .putBoolean(KEY_MULTI_TASK_BADGE, snapshot.showMultiTaskBadge)
            .putInt(KEY_ISLAND_TIMEOUT, snapshot.islandTimeoutSec)
            .putBoolean(KEY_CENTER_LEFT_TEXT, snapshot.centerLeftText)
            .putBoolean(KEY_ISLAND_ANIMATIONS, snapshot.islandAnimations)
            .putInt(KEY_INNER_ANIM_STYLE, coercedStyle)
            .putBoolean(KEY_INNER_ANIMATIONS, coercedStyle != InnerAnimMath.STYLE_OFF)
            .putInt(KEY_OUTER_GLOW_LEVEL, snapshot.outerGlowLevel.coerceIn(0, 3))
            .putBoolean(KEY_LOCKSCREEN_REDACT, snapshot.lockscreenRedact)
            .putBoolean(KEY_PROMOTED_FALLBACK, snapshot.promotedFallback)
            .putBoolean(KEY_DUMP_ENABLED, snapshot.dumpEnabled)
            .putBoolean(KEY_VERBOSE_LOG, snapshot.verboseLog)
            .putString(KEY_CHANNEL_NEEDS_YOU, snapshot.needsYouChannelHint.trim())
            .putString(KEY_CHANNEL_FINISHED, snapshot.finishedChannelHint.trim())
            .apply()
        current = snapshot.copy(innerAnimStyle = coercedStyle)
        notifyListeners(current)
    }

    private fun notifyListeners(snapshot: ModuleConfigSnapshot) {
        changeListeners.forEach { cb -> runCatching { cb(snapshot) } }
    }
}
