package io.github.antigravityisland.core

import org.json.JSONObject

/**
 * Pure Kotlin builder for Xiaomi HyperOS 3/4 `miui.focus.param` (`param_v2` + `param_island`).
 *
 * Uses a minimal, faithful "left: Antigravity logo, right: notification content" layout:
 *  - Super Island pill (`bigIslandArea`): Antigravity logo + colored stage label on the left,
 *    concise notification content on the right.
 *  - Small island (`smallIslandArea`): Antigravity logo only.
 *  - Expanded card (`chatInfo`): left Antigravity logo (`picProfile`) + color-coded stage-prefixed
 *    title & content.
 *  - No top-level `picInfo`, `baseInfo`, `hintInfo`, `actions`, progress bar, or live timer.
 */
object FocusParamBuilder {

    const val KEY_PARAM = "miui.focus.param"
    const val KEY_PICS = "miui.focus.pics"
    const val KEY_ACTIONS = "miui.focus.actions"

    const val PIC_ANTIGRAVITY = "miui.focus.pic_antigravity"
    const val EFFECT_OUTER_GLOW = Constants.EFFECT_OUTER_GLOW

    const val COLOR_APPROVAL = "#FF9F1C"
    const val COLOR_QUESTION = "#4DA3FF"
    const val COLOR_RUNNING = "#4DA3FF"
    const val COLOR_DONE = "#34D399"

    const val COLOR_TITLE_QUESTION_LIGHT = "#1A73E8"
    const val COLOR_TITLE_QUESTION_DARK = "#60A5FA"
    const val COLOR_TITLE_APPROVAL_LIGHT = "#D97706"
    const val COLOR_TITLE_APPROVAL_DARK = "#FBBF24"
    const val COLOR_TITLE_DONE_LIGHT = "#059669"
    const val COLOR_TITLE_DONE_DARK = "#4ADE80"

    const val MAX_JSON_BYTES = 3_000
    private const val ONGOING_TIMEOUT_SEC = 3_600

    data class ActionSpec(
        val key: String,
        val title: String,
        val iconKey: String,
        val type: Int = 0,
        val intentType: Int = 0,
    )

    data class Options(
        val protocol: Int = 3,
        val actions: List<ActionSpec> = emptyList(),
        val config: ModuleConfigSnapshot = ModuleConfigSnapshot(),
        val suppressFirstFloat: Boolean = false,
        val nowMs: Long = System.currentTimeMillis(),
    )

    fun picKeyFor(@Suppress("UNUSED_PARAMETER") event: AgentEvent): String = PIC_ANTIGRAVITY

    fun highlightColorFor(event: AgentEvent): String = when (event.stage) {
        AgentStage.NEEDS_YOU -> when (event.needsYouKind) {
            NeedsYouKind.QUESTION -> COLOR_QUESTION
            NeedsYouKind.APPROVAL, NeedsYouKind.GENERAL -> COLOR_APPROVAL
        }
        AgentStage.RUNNING -> COLOR_RUNNING
        AgentStage.FINISHED -> COLOR_DONE
        AgentStage.DISMISSED -> COLOR_QUESTION
    }

    fun chatTitleColorsFor(event: AgentEvent): Pair<String, String> = when (event.stage) {
        AgentStage.NEEDS_YOU -> when (event.needsYouKind) {
            NeedsYouKind.QUESTION -> COLOR_TITLE_QUESTION_LIGHT to COLOR_TITLE_QUESTION_DARK
            NeedsYouKind.APPROVAL, NeedsYouKind.GENERAL -> COLOR_TITLE_APPROVAL_LIGHT to COLOR_TITLE_APPROVAL_DARK
        }
        AgentStage.RUNNING -> COLOR_TITLE_QUESTION_LIGHT to COLOR_TITLE_QUESTION_DARK
        AgentStage.FINISHED -> COLOR_TITLE_DONE_LIGHT to COLOR_TITLE_DONE_DARK
        AgentStage.DISMISSED -> COLOR_TITLE_QUESTION_LIGHT to COLOR_TITLE_QUESTION_DARK
    }

    fun build(event: AgentEvent, options: Options = Options()): String {
        val json = buildInternal(event, options, summaryLimit = 120)
        if (json.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) return json

        val compact = buildInternal(event, options, summaryLimit = 48)
        if (compact.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) return compact

        return buildInternal(event, options, summaryLimit = 24)
    }

    private fun buildInternal(event: AgentEvent, options: Options, summaryLimit: Int): String {
        val cfg = options.config
        val firstFloat = when {
            options.suppressFirstFloat -> false
            event.stage == AgentStage.NEEDS_YOU -> cfg.floatOnNeedsYou
            event.stage == AgentStage.FINISHED -> cfg.floatOnFinished
            else -> false
        }
        val tickerText = if (cfg.lockscreenRedact && event.isPrivateOnLockScreen) {
            event.safeRedactedText()
        } else {
            event.fullHeadline()
        }

        val param = JSONObject()
        param.put("protocol", 1)
        param.put("business", "antigravity_agent")
        param.put("updatable", true)
        param.put("enableFloat", false)
        param.put("islandFirstFloat", firstFloat)
        param.put("filterWhenNoPermission", false)
        param.put("reopen", "reopen")

        if (cfg.outerGlowLevel > 0) {
            param.put("outEffectSrc", EFFECT_OUTER_GLOW)
            param.put("outEffectColor", highlightColorFor(event))
        }

        param.put("ticker", trimByCodePoints(tickerText, 24))
        param.put("tickerPic", PIC_ANTIGRAVITY)
        // AOD always respects privacy redaction setting
        param.put(
            "aodTitle",
            trimByCodePoints(if (cfg.lockscreenRedact) event.safeRedactedText() else event.fullHeadline(), 24)
        )
        param.put("aodPic", PIC_ANTIGRAVITY)

        if (options.protocol >= 3) {
            param.put("param_island", buildIsland(event, options))
        }

        param.put("chatInfo", buildChatInfo(event, cfg, summaryLimit))

        return JSONObject().put("param_v2", param).toString()
    }

    private fun buildIsland(event: AgentEvent, options: Options): JSONObject {
        val cfg = options.config
        val timeoutSec = if (cfg.islandTimeoutSec <= 0) {
            ONGOING_TIMEOUT_SEC
        } else {
            cfg.islandTimeoutSec.coerceIn(5, 300)
        }
        val island = JSONObject()
        island.put("islandProperty", 1)
        island.put("islandTimeout", timeoutSec)
        // HyperOS 4 compatibility: ensure the island is not discarded on post
        island.put("dismissIsland", false)
        island.put("needCloseAnimation", true)
        island.put("highlightColor", highlightColorFor(event))
        island.put("islandOrder", true)
        island.put("bigIslandArea", buildBigIslandArea(event, cfg))
        island.put("smallIslandArea", JSONObject().put("picInfo", picObj(PIC_ANTIGRAVITY)))
        return island
    }

    private fun buildBigIslandArea(event: AgentEvent, cfg: ModuleConfigSnapshot): JSONObject {
        val leftText = JSONObject()
            .put("title", event.islandLeftPillTitle(cfg.showMultiTaskBadge))
            .put("showHighlightColor", true)
            .put("narrowFont", false)
            .put("turnAnim", cfg.islandAnimations)

        val left = JSONObject()
            .put("type", 1)
            .put("picInfo", picObj(PIC_ANTIGRAVITY))
            .put("textInfo", leftText)

        val rightText = JSONObject()
            .put("title", pillRightContent(event))
            .put("showHighlightColor", false)
            .put("narrowFont", false)
            .put("turnAnim", cfg.islandAnimations)

        return JSONObject()
            .put("imageTextInfoLeft", left)
            .put("textInfo", rightText)
    }

    private fun buildChatInfo(event: AgentEvent, cfg: ModuleConfigSnapshot, summaryLimit: Int): JSONObject {
        val stageLabel = event.islandLeftPillTitle(cfg.showMultiTaskBadge)
        val rawTitle = event.projectOrTitle.trim()
        val rawSummary = event.summary.trim()
        val chatTitle = if (
            rawTitle.isBlank() ||
            rawTitle.equals("Antigravity", ignoreCase = true) ||
            rawTitle.equals(rawSummary, ignoreCase = true)
        ) {
            "Antigravity $stageLabel"
        } else {
            trimByCodePoints("$stageLabel $rawTitle", 28)
        }
        val (titleColorLight, titleColorDark) = chatTitleColorsFor(event)
        val content = trimByCodePoints(event.summary.ifBlank { event.safeRedactedText() }, summaryLimit)
        return JSONObject()
            .put("type", 1)
            .put("picProfile", PIC_ANTIGRAVITY)
            .put("picProfileDark", PIC_ANTIGRAVITY)
            .put("title", chatTitle)
            .put("colorTitle", titleColorLight)
            .put("colorTitleDark", titleColorDark)
            .put("content", content)
    }

    private fun pillRightContent(event: AgentEvent): String {
        val title = event.projectOrTitle.trim()
        val chosen = if (title.isNotBlank() && !title.equals("Antigravity", ignoreCase = true)) {
            title
        } else {
            event.summary.trim().ifBlank { "Antigravity" }
        }
        return trimByVisualWidth(chosen, 16)
    }

    private fun picObj(picKey: String): JSONObject =
        JSONObject().put("type", 1).put("pic", picKey).put("picDark", picKey)
}
