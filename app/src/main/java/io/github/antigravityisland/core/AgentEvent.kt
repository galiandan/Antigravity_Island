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
                NeedsYouKind.APPROVAL -> "Antigravity · 有操作待审批"
                NeedsYouKind.QUESTION -> "Antigravity · 有消息待回复"
                NeedsYouKind.GENERAL -> "Antigravity · 需要你处理"
            }
            AgentStage.RUNNING -> if (hasValidProgress()) {
                "Antigravity · 任务执行中 $stepCurrent/$stepTotal"
            } else {
                "Antigravity · 任务执行中"
            }
            AgentStage.FINISHED -> "Antigravity · 后台任务已完成"
            AgentStage.DISMISSED -> "Antigravity · 任务已结束"
        }
    }

    /** Full headline for unlocked notification / expanded island card. */
    fun fullHeadline(): String {
        val left = islandLeftTitle()
        val title = projectOrTitle.trim()
        return if (title.isEmpty()) left else "$left · $title"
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
