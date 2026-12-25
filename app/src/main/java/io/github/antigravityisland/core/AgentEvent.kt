package io.github.antigravityisland.core

/** High-level agent lifecycle stage shared by L1 (notifications) and L2 (runtime state). */
enum class AgentStage {
    NEEDS_YOU,
    RUNNING,
    FINISHED,
    DISMISSED,
}

/** Sub-classification for [AgentStage.NEEDS_YOU] notifications. */
enum class NeedsYouKind {
    APPROVAL,
    QUESTION,
    GENERAL,
}

/**
 * Pure domain event representing an Antigravity agent notification or live run state.
 * Keep this free of Android framework classes so JVM unit tests run fast and deterministically.
 */
data class AgentEvent(
    val key: String,
    val stage: AgentStage,
    val needsYouKind: NeedsYouKind = NeedsYouKind.GENERAL,
    val projectOrTitle: String,
    val summary: String,
    val redactedSummary: String? = null,
    val isPrivateOnLockScreen: Boolean = true,
    val hasInlineReply: Boolean = false,
    val stepCurrent: Int? = null,
    val stepTotal: Int? = null,
    val startTimeMs: Long? = null,
    val pendingNeedsYouCount: Int = 1,
    val channelId: String? = null,
    val source: String = "notification",
    val isSelfTest: Boolean = false,
    val conversationId: String? = null,
) {
    /**
     * A-area big title (strictly ≤ 4 CJK chars per Xiaomi Super Island template rules).
     */
    fun islandLeftTitle(): String = when (stage) {
        AgentStage.NEEDS_YOU -> when (needsYouKind) {
            NeedsYouKind.APPROVAL -> "待审批"
            NeedsYouKind.QUESTION -> "需回复"
            NeedsYouKind.GENERAL -> "待处理"
        }
        AgentStage.RUNNING -> "运行中"
        AgentStage.FINISHED -> "已完成"
        AgentStage.DISMISSED -> "已结束"
    }

    /**
     * Left pill title with optional concurrent multi-task badge (`需回复×2`) when multiple
     * `NEEDS_YOU` notifications are active simultaneously.
     */
    fun islandLeftPillTitle(showMultiTaskBadge: Boolean = true): String =
        if (showMultiTaskBadge && stage == AgentStage.NEEDS_YOU && pendingNeedsYouCount > 1) {
            "${islandLeftTitle()}×${pendingNeedsYouCount.coerceAtMost(99)}"
        } else {
            islandLeftTitle()
        }

    /**
     * Short critical text for AOSP promoted ongoing fallback (concise, no ProgressStyle).
     */
    fun shortCriticalText(): String = when (stage) {
        AgentStage.NEEDS_YOU -> if (pendingNeedsYouCount > 1) {
            "${islandLeftTitle()}×$pendingNeedsYouCount"
        } else {
            islandLeftTitle()
        }
        AgentStage.RUNNING -> if (hasValidProgress()) {
            "运行 $stepCurrent/$stepTotal"
        } else {
            "运行中"
        }
        AgentStage.FINISHED -> "已完成"
        AgentStage.DISMISSED -> "已结束"
    }

    /** Safe lock-screen / AOD short label that avoids leaking repo names or command text. */
    fun safeRedactedText(): String {
        val explicit = redactedSummary?.trim().orEmpty()
        if (explicit.isNotEmpty() && explicit.length <= 24) return explicit
        return when (stage) {
            AgentStage.NEEDS_YOU -> when (needsYouKind) {
                NeedsYouKind.APPROVAL -> "Antigravity 有操作待审批"
                NeedsYouKind.QUESTION -> "Antigravity 有消息待回复"
                NeedsYouKind.GENERAL -> "Antigravity 需要你处理"
            }
            AgentStage.RUNNING -> if (hasValidProgress()) {
                "Antigravity 任务执行中 $stepCurrent/$stepTotal"
            } else {
                "Antigravity 任务执行中"
            }
            AgentStage.FINISHED -> "Antigravity 后台任务已完成"
            AgentStage.DISMISSED -> "Antigravity 任务已结束"
        }
    }

    /** Full headline for unlocked notification / expanded island card. */
    fun fullHeadline(): String {
        val left = islandLeftTitle()
        val title = projectOrTitle.trim()
        return if (title.isEmpty()) left else "$left $title"
    }

    fun hasValidProgress(): Boolean {
        val cur = stepCurrent ?: return false
        val tot = stepTotal ?: return false
        return tot > 0 && cur in 0..tot
    }

    fun progressPercent(): Int? {
        if (!hasValidProgress()) return null
        val cur = stepCurrent ?: return null
        val tot = stepTotal ?: return null
        return ((cur * 100f) / tot.toFloat()).toInt().coerceIn(0, 100)
    }

    /** Compact secondary line for A-area (≤ 8 chars visually). */
    fun islandLeftSubtitle(): String = trimByCodePoints(projectOrTitle.ifBlank { "Antigravity" }, 10)
}

internal fun trimByCodePoints(text: String, maxCodePoints: Int): String {
    val clean = text.replace(Regex("\\s+"), " ").trim()
    if (clean.codePointCount(0, clean.length) <= maxCodePoints) return clean
    val endIdx = clean.offsetByCodePoints(0, maxCodePoints)
    return clean.substring(0, endIdx).trimEnd() + "…"
}

/**
 * Truncates [text] by approximate visual column width (CJK / fullwidth / emoji = 2, ASCII = 1)
 * so English titles make full use of the right Super Island slot without overflowing CJK titles.
 */
internal fun trimByVisualWidth(text: String, maxUnits: Int): String {
    val clean = text.replace(Regex("\\s+"), " ").trim()
    if (clean.isEmpty() || maxUnits <= 0) return clean

    var totalUnits = 0
    var i = 0
    while (i < clean.length) {
        val cp = clean.codePointAt(i)
        totalUnits += codePointVisualWidth(cp)
        i += Character.charCount(cp)
    }
    if (totalUnits <= maxUnits) return clean

    val sb = StringBuilder()
    var used = 0
    i = 0
    while (i < clean.length) {
        val cp = clean.codePointAt(i)
        val w = codePointVisualWidth(cp)
        if (used + w > maxUnits) break
        sb.appendCodePoint(cp)
        used += w
        i += Character.charCount(cp)
    }

    var end = sb.length
    while (end > 0) {
        val ch = sb[end - 1]
        if (ch == ' ' || ch == '-' || ch == '_' || ch == ':' || ch == '/') {
            end--
        } else {
            break
        }
    }
    val trimmed = if (end > 0) sb.substring(0, end) else sb.toString()
    return trimmed + "…"
}

private fun codePointVisualWidth(cp: Int): Int {
    return when {
        cp in 0x1100..0x115F -> 2 // Hangul Jamo
        cp in 0x2E80..0x303E -> 2 // CJK Radicals & Punctuation
        cp in 0x3040..0x30FF -> 2 // Hiragana & Katakana
        cp in 0x3100..0x3247 -> 2 // Bopomofo, Hangul Compat, Enclosed CJK
        cp in 0x3250..0x4DBF -> 2 // Enclosed CJK & Extension A
        cp in 0x4E00..0x9FFF -> 2 // CJK Unified Ideographs
        cp in 0xA000..0xA4CF -> 2 // Yi
        cp in 0xAC00..0xD7A3 -> 2 // Hangul Syllables
        cp in 0xF900..0xFAFF -> 2 // CJK Compatibility Ideographs
        cp in 0xFE10..0xFE19 -> 2 // Vertical Forms
        cp in 0xFE30..0xFE6F -> 2 // CJK Compatibility Forms
        cp in 0xFF01..0xFF60 -> 2 // Fullwidth ASCII & Punctuation
        cp in 0xFFE0..0xFFE6 -> 2 // Fullwidth Signs
        cp >= 0x1F000 -> 2 // Emoji & Supplementary Ideographs
        else -> 1
    }
}
