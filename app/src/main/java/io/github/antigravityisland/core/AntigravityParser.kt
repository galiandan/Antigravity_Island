package io.github.antigravityisland.core

import android.app.Notification
import android.os.Bundle
import android.service.notification.StatusBarNotification

/**
 * Pure Kotlin representation of a raw Android notification for deterministic parsing & unit testing.
 */
data class RawNotificationInfo(
    val key: String,
    val packageName: String,
    val channelId: String?,
    val flags: Int,
    val visibility: Int,
    val title: String,
    val text: String,
    val bigText: String?,
    val subText: String?,
    val publicTitle: String?,
    val publicText: String?,
    val hasRemoteInput: Boolean,
    val actionTitles: List<String>,
    val isSelfTest: Boolean = false,
    val selfTestKind: String? = null,
    val selfTestStep: Int? = null,
    val selfTestTotal: Int? = null,
    val selfTestRedacted: String? = null,
    val timestampMs: Long = 0L,
    val conversationTitle: String? = null,
    val tag: String? = null,
    val messageTimestampMs: Long = 0L,
)

object AntigravityParser {

    /** Matches android.app.Notification.FLAG_GROUP_SUMMARY (0x00000200). */
    const val FLAG_GROUP_SUMMARY = 0x00000200

    /** Matches android.app.Notification.VISIBILITY_PRIVATE (0) / VISIBILITY_SECRET (-1). */
    const val VISIBILITY_PUBLIC = 1

    private val NEEDS_YOU_CHANNEL_TOKENS = setOf(
        "need", "needs", "approval", "approve", "input", "ask", "reply",
        "action", "permission", "perm", "question", "confirm", "prompt", "blocked", "waiting"
    )
    private val FINISHED_CHANNEL_TOKENS = setOf(
        "finish", "finished", "complete", "completed", "done", "result", "summary", "ended"
    )
    private val RUNNING_CHANNEL_TOKENS = setOf(
        "run", "running", "progress", "live", "ongoing", "active", "stream"
    )

    private val APPROVAL_KEYWORDS = listOf(
        "approve", "approval", "permission", "allow", "confirm", "review",
        "command", "proceed", "authorize", "accept",
        "审批", "确认", "允许", "授权", "同意", "放行", "拒绝", "待审"
    )
    private val QUESTION_KEYWORDS = listOf(
        "question", "reply", "answer", "clarify", "input needed", "needs input", "ask",
        "response", "waiting for your response",
        "回复", "回答", "请问", "提问", "选择", "输入", "补充"
    )
    private val FINISHED_KEYWORDS = listOf(
        "finished", "completed", "complete", "done", "ready to review", "succeeded", "task complete",
        "已完成", "完成", "运行结束", "任务结束"
    )
    private val NEEDS_YOU_KEYWORDS = listOf(
        "needs you", "waiting for you", "action required", "blocked", "paused",
        "需要你", "等待你", "已暂停", "阻塞", "待处理"
    )

    private val TOKEN_SPLIT_REGEX = Regex("""[^a-z0-9]+""")
    private val CONVERSATION_ID_REGEX = Regex("""::a:[^:]+:(.+)$""")

    fun extractConversationId(tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        return CONVERSATION_ID_REGEX.find(tag)?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotEmpty)
    }

    fun parse(raw: RawNotificationInfo, config: ModuleConfigSnapshot): AgentEvent? {
        // 1. Always skip group summary notifications (empty shells on Super Island / Live Updates)
        if ((raw.flags and FLAG_GROUP_SUMMARY) != 0) return null

        // 2. Self-test path: structured fields passed directly in extras
        if (raw.isSelfTest) {
            return parseSelfTest(raw)
        }

        // 3. Classify stage: custom hints -> exact channel tokens (FINISHED first) -> RemoteInput -> body keywords
        val channelLower = raw.channelId?.lowercase().orEmpty()
        val channelTokens = channelLower.split(TOKEN_SPLIT_REGEX).filter(String::isNotEmpty).toSet()
        val combinedBody = buildString {
            append(raw.title)
            append(' ')
            append(raw.bigText ?: raw.text)
            append(' ')
            append(raw.actionTitles.joinToString(" "))
        }.lowercase()

        var classifiedFromExplicitRule = false
        val stage: AgentStage = when {
            config.needsYouChannelHint.isNotBlank() &&
                raw.channelId?.equals(config.needsYouChannelHint, ignoreCase = true) == true -> {
                classifiedFromExplicitRule = true
                AgentStage.NEEDS_YOU
            }
            config.finishedChannelHint.isNotBlank() &&
                raw.channelId?.equals(config.finishedChannelHint, ignoreCase = true) == true -> {
                classifiedFromExplicitRule = true
                AgentStage.FINISHED
            }
            channelLower == "agent_task_complete" || channelTokens.any { it in FINISHED_CHANNEL_TOKENS } -> {
                classifiedFromExplicitRule = true
                AgentStage.FINISHED
            }
            channelTokens.any { it in NEEDS_YOU_CHANNEL_TOKENS } -> {
                classifiedFromExplicitRule = true
                AgentStage.NEEDS_YOU
            }
            channelTokens.any { it in RUNNING_CHANNEL_TOKENS } -> {
                classifiedFromExplicitRule = true
                AgentStage.RUNNING
            }
            raw.hasRemoteInput -> {
                classifiedFromExplicitRule = true
                AgentStage.NEEDS_YOU
            }
            APPROVAL_KEYWORDS.any { combinedBody.contains(it) } ||
                QUESTION_KEYWORDS.any { combinedBody.contains(it) } ||
                NEEDS_YOU_KEYWORDS.any { combinedBody.contains(it) } -> {
                classifiedFromExplicitRule = true
                AgentStage.NEEDS_YOU
            }
            FINISHED_KEYWORDS.any { combinedBody.contains(it) } -> {
                classifiedFromExplicitRule = true
                AgentStage.FINISHED
            }
            else -> {
                if (!config.islandForUnknown) return null
                AgentStage.NEEDS_YOU
            }
        }

        // 4. Honor stage toggles
        when (stage) {
            AgentStage.NEEDS_YOU -> if (classifiedFromExplicitRule && !config.islandForNeedsYou) return null
            AgentStage.FINISHED -> if (!config.islandForFinished) return null
            AgentStage.RUNNING -> if (!config.islandForUnknown && !classifiedFromExplicitRule) return null
            AgentStage.DISMISSED -> return null
        }

        val needsYouKind = if (stage == AgentStage.NEEDS_YOU) {
            classifyNeedsYouKind(raw.hasRemoteInput, combinedBody, channelLower)
        } else {
            NeedsYouKind.GENERAL
        }

        val preferredTitle = raw.conversationTitle?.takeIf { it.isNotBlank() } ?: raw.title
        val title = cleanTitle(preferredTitle)
        val summary = cleanSummary(raw.bigText ?: raw.text, fallback = title)
        val redacted = buildRedacted(raw)

        return AgentEvent(
            key = raw.key,
            stage = stage,
            needsYouKind = needsYouKind,
            projectOrTitle = title,
            summary = summary,
            redactedSummary = redacted,
            isPrivateOnLockScreen = raw.visibility != VISIBILITY_PUBLIC,
            hasInlineReply = raw.hasRemoteInput,
            stepCurrent = null,
            stepTotal = null,
            startTimeMs = raw.timestampMs.takeIf { it > 0L },
            channelId = raw.channelId,
            source = "notification",
            isSelfTest = false,
            conversationId = extractConversationId(raw.tag),
        )
    }

    private fun parseSelfTest(raw: RawNotificationInfo): AgentEvent {
        val kind = raw.selfTestKind?.lowercase().orEmpty()
        val stage = when (kind) {
            "running" -> AgentStage.RUNNING
            "finished" -> AgentStage.FINISHED
            else -> AgentStage.NEEDS_YOU
        }
        val needsYouKind = when (kind) {
            "question" -> NeedsYouKind.QUESTION
            "approval", "needs_you" -> NeedsYouKind.APPROVAL
            else -> NeedsYouKind.GENERAL
        }
        return AgentEvent(
            key = raw.key,
            stage = stage,
            needsYouKind = needsYouKind,
            projectOrTitle = cleanTitle(raw.title),
            summary = cleanSummary(raw.bigText ?: raw.text, fallback = raw.title),
            redactedSummary = raw.selfTestRedacted ?: buildRedacted(raw),
            isPrivateOnLockScreen = true,
            hasInlineReply = raw.hasRemoteInput,
            stepCurrent = raw.selfTestStep,
            stepTotal = raw.selfTestTotal,
            startTimeMs = raw.timestampMs.takeIf { it > 0L },
            channelId = raw.channelId,
            source = "self_test",
            isSelfTest = true,
        )
    }

    private fun classifyNeedsYouKind(
        hasRemoteInput: Boolean,
        combinedLower: String,
        channelLower: String = "",
    ): NeedsYouKind {
        val hasApproval = APPROVAL_KEYWORDS.any { combinedLower.contains(it) }
        val hasQuestion = QUESTION_KEYWORDS.any { combinedLower.contains(it) }
        return when {
            hasApproval && !hasRemoteInput -> NeedsYouKind.APPROVAL
            hasRemoteInput || hasQuestion || channelLower == "agent_input_needed" -> NeedsYouKind.QUESTION
            hasApproval -> NeedsYouKind.APPROVAL
            else -> NeedsYouKind.GENERAL
        }
    }

    private fun buildRedacted(raw: RawNotificationInfo): String? {
        val pubTitle = raw.publicTitle?.trim().orEmpty()
        val pubText = raw.publicText?.trim().orEmpty()
        return when {
            pubTitle.isNotEmpty() && pubText.isNotEmpty() -> "$pubTitle · $pubText"
            pubText.isNotEmpty() -> pubText
            pubTitle.isNotEmpty() -> pubTitle
            else -> null
        }
    }

    private fun cleanTitle(rawTitle: String): String {
        val cleaned = rawTitle
            .replace(Regex("""^(Google\s+)?Antigravity\s*[-·:|：]\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[：:\-|·]\s*(Google\s+)?Antigravity\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.isNotEmpty()) cleaned else "Antigravity"
    }

    private fun cleanSummary(rawSummary: String, fallback: String): String {
        val cleaned = rawSummary.replace(Regex("\\s+"), " ").trim()
        return if (cleaned.isNotEmpty()) cleaned else fallback
    }

    /**
     * Prefers the latest `MessagingStyle` message timestamp over `n.when` because Chime/GNP
     * re-posts update `n.when` to now while preserving the original server `messages[].time`.
     */
    fun extractLatestMessageTimeMs(n: Notification): Long {
        val maxMsgTime = runCatching {
            val msgs = n.extras?.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
            var best = 0L
            msgs?.forEach { bundle ->
                val t = bundle?.getLong("time", 0L) ?: 0L
                if (t > best) best = t
            }
            best
        }.getOrDefault(0L)
        if (maxMsgTime > 0L) return maxMsgTime
        return n.`when`.takeIf { it > 0L } ?: 0L
    }

    /** Android adapter: extract [RawNotificationInfo] from a [StatusBarNotification]. */
    fun extractRaw(sbn: StatusBarNotification): RawNotificationInfo {
        val n = sbn.notification ?: Notification()
        return extractRaw(
            key = sbn.key ?: "${sbn.packageName}:${sbn.id}:${sbn.tag ?: ""}",
            packageName = sbn.packageName.orEmpty(),
            n = n,
            timestampMs = sbn.postTime,
            tag = sbn.tag,
        )
    }

    /** Android adapter: extract [RawNotificationInfo] from a raw [Notification] (e.g. App-side hook). */
    fun extractRaw(
        key: String,
        packageName: String,
        n: Notification,
        timestampMs: Long = System.currentTimeMillis(),
        tag: String? = null,
    ): RawNotificationInfo {
        val extras: Bundle? = n.extras
        val actions = n.actions ?: emptyArray()
        val hasRemoteInput = actions.any { !it.remoteInputs.isNullOrEmpty() }
        val actionTitles = actions.mapNotNull { it.title?.toString()?.trim()?.takeIf(String::isNotEmpty) }
        val pub = n.publicVersion
        val pubExtras = pub?.extras
        val isSelfTest = packageName == Constants.MODULE_PKG &&
            extras?.getBoolean(Constants.EXTRA_SELF_TEST_FLAG, false) == true

        return RawNotificationInfo(
            key = key,
            packageName = packageName,
            channelId = runCatching { n.channelId }.getOrNull(),
            flags = n.flags,
            visibility = n.visibility,
            title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            publicTitle = pubExtras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            publicText = pubExtras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            hasRemoteInput = hasRemoteInput,
            actionTitles = actionTitles,
            isSelfTest = isSelfTest,
            selfTestKind = if (isSelfTest) extras.getString(Constants.EXTRA_SELF_TEST_KIND) else null,
            selfTestStep = if (isSelfTest && extras.containsKey(Constants.EXTRA_SELF_TEST_STEP)) {
                extras.getInt(Constants.EXTRA_SELF_TEST_STEP)
            } else null,
            selfTestTotal = if (isSelfTest && extras.containsKey(Constants.EXTRA_SELF_TEST_TOTAL)) {
                extras.getInt(Constants.EXTRA_SELF_TEST_TOTAL)
            } else null,
            selfTestRedacted = if (isSelfTest) extras.getString(Constants.EXTRA_SELF_TEST_REDACTED) else null,
            timestampMs = timestampMs,
            conversationTitle = extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            tag = tag,
            messageTimestampMs = extractLatestMessageTimeMs(n),
        )
    }
}
