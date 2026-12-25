package io.github.antigravityisland.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusParamBuilderTest {

    @Test
    fun usesLogoAndColoredStageLeftWithContentRightAndChatInfoCard() {
        val event = AgentEvent(
            key = "k1",
            stage = AgentStage.NEEDS_YOU,
            needsYouKind = NeedsYouKind.QUESTION,
            projectOrTitle = "secret-payments-repo",
            summary = "Your agent paused and is waiting for your response.",
            isPrivateOnLockScreen = true,
        )
        val jsonStr = FocusParamBuilder.build(
            event = event,
            options = FocusParamBuilder.Options(
                protocol = 3,
                config = ModuleConfigSnapshot(lockscreenRedact = true, floatOnNeedsYou = true),
            )
        )
        val root = JSONObject(jsonStr).getJSONObject("param_v2")
        val island = root.getJSONObject("param_island")
        val big = island.getJSONObject("bigIslandArea")

        // Top-level omits baseInfo, hintInfo, picInfo, actions
        assertFalse(root.has("baseInfo"))
        assertFalse(root.has("hintInfo"))
        assertFalse(root.has("picInfo"))
        assertFalse(root.has("actions"))

        // Default animations enabled: native outer glow + turnAnim
        assertEquals(FocusParamBuilder.EFFECT_OUTER_GLOW, root.getString("outEffectSrc"))
        assertEquals(FocusParamBuilder.COLOR_QUESTION, root.getString("outEffectColor"))

        // HyperOS 4 auto-dismiss default is 20s for NEEDS_YOU as well
        assertEquals(20, island.getInt("islandTimeout"))
        assertFalse(island.getBoolean("dismissIsland"))
        assertTrue(island.getBoolean("needCloseAnimation"))

        // Pill left: Antigravity logo + color-highlighted stage label
        val left = big.getJSONObject("imageTextInfoLeft")
        assertEquals(1, left.getInt("type"))
        assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, left.getJSONObject("picInfo").getString("pic"))
        assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, left.getJSONObject("picInfo").getString("picDark"))
        assertEquals("需回复", left.getJSONObject("textInfo").getString("title"))
        assertTrue(left.getJSONObject("textInfo").getBoolean("showHighlightColor"))
        assertFalse(left.getJSONObject("textInfo").getBoolean("narrowFont"))
        assertTrue(left.getJSONObject("textInfo").getBoolean("turnAnim"))
        assertEquals(FocusParamBuilder.COLOR_QUESTION, island.getString("highlightColor"))

        // Pill right: notification content trimmed by visual width (16 units), stripping trailing separator
        assertTrue(big.has("textInfo"))
        assertFalse(big.has("progressTextInfo"))
        assertFalse(big.has("sameWidthDigitInfo"))
        assertEquals("secret-payments…", big.getJSONObject("textInfo").getString("title"))
        assertFalse(big.getJSONObject("textInfo").getBoolean("showHighlightColor"))
        assertTrue(big.getJSONObject("textInfo").getBoolean("turnAnim"))

        // Small island, tickerPic, aodPic all use real Antigravity logo
        val smallPic = island.getJSONObject("smallIslandArea").getJSONObject("picInfo")
        assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, smallPic.getString("pic"))
        assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, smallPic.getString("picDark"))
        assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, root.getString("tickerPic"))
        assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, root.getString("aodPic"))

        // Expanded card uses native chatInfo (left logo + stage-prefixed colored title/content)
        val chat = root.getJSONObject("chatInfo")
        assertEquals(1, chat.getInt("type"))
        assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, chat.getString("picProfile"))
        assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, chat.getString("picProfileDark"))
        assertEquals("需回复 secret-payments-repo", chat.getString("title"))
        assertEquals(FocusParamBuilder.COLOR_TITLE_QUESTION_LIGHT, chat.getString("colorTitle"))
        assertEquals(FocusParamBuilder.COLOR_TITLE_QUESTION_DARK, chat.getString("colorTitleDark"))
        assertEquals("Your agent paused and is waiting for your response.", chat.getString("content"))

        // Privacy redaction + first float
        assertTrue(root.getBoolean("islandFirstFloat"))
        assertEquals(1, island.getInt("islandProperty"))
        assertFalse(root.getString("aodTitle").contains("secret-payments-repo"))
        assertFalse(root.getString("ticker").contains("secret-payments-repo"))
        assertTrue(jsonStr.toByteArray(Charsets.UTF_8).size <= FocusParamBuilder.MAX_JSON_BYTES)
    }

    @Test
    fun distinguishesApprovalQuestionAndFinishedLabelsAndColors() {
        val approval = AgentEvent(
            key = "a1",
            stage = AgentStage.NEEDS_YOU,
            needsYouKind = NeedsYouKind.APPROVAL,
            projectOrTitle = "deploy-prod",
            summary = "Allow command?",
        )
        val approvalRoot = JSONObject(FocusParamBuilder.build(approval)).getJSONObject("param_v2")
        val approvalIsland = approvalRoot.getJSONObject("param_island")
        assertEquals(FocusParamBuilder.COLOR_APPROVAL, approvalIsland.getString("highlightColor"))
        assertEquals(FocusParamBuilder.COLOR_APPROVAL, approvalRoot.getString("outEffectColor"))
        assertEquals(20, approvalIsland.getInt("islandTimeout"))
        assertEquals(
            "待审批",
            approvalIsland.getJSONObject("bigIslandArea").getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getString("title")
        )
        val approvalChat = approvalRoot.getJSONObject("chatInfo")
        assertEquals("待审批 deploy-prod", approvalChat.getString("title"))
        assertEquals(FocusParamBuilder.COLOR_TITLE_APPROVAL_LIGHT, approvalChat.getString("colorTitle"))
        assertEquals(FocusParamBuilder.COLOR_TITLE_APPROVAL_DARK, approvalChat.getString("colorTitleDark"))

        val finished = AgentEvent(
            key = "f1",
            stage = AgentStage.FINISHED,
            projectOrTitle = "docs",
            summary = "Done",
        )
        val finishedRoot = JSONObject(FocusParamBuilder.build(finished)).getJSONObject("param_v2")
        val finishedIsland = finishedRoot.getJSONObject("param_island")
        assertEquals(FocusParamBuilder.COLOR_DONE, finishedIsland.getString("highlightColor"))
        assertEquals(FocusParamBuilder.COLOR_DONE, finishedRoot.getString("outEffectColor"))
        assertEquals(20, finishedIsland.getInt("islandTimeout"))
        assertEquals(
            "已完成",
            finishedIsland.getJSONObject("bigIslandArea").getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getString("title")
        )
        val finishedChat = finishedRoot.getJSONObject("chatInfo")
        assertEquals("已完成 docs", finishedChat.getString("title"))
        assertEquals(FocusParamBuilder.COLOR_TITLE_DONE_LIGHT, finishedChat.getString("colorTitle"))
        assertEquals(FocusParamBuilder.COLOR_TITLE_DONE_DARK, finishedChat.getString("colorTitleDark"))
    }

    @Test
    fun fallsBackToSummaryWhenTitleIsGenericAntigravityAndAvoidsDuplicateChatLines() {
        val event = AgentEvent(
            key = "k2",
            stage = AgentStage.FINISHED,
            projectOrTitle = "Antigravity",
            summary = "Your agent run is ready to review.",
        )
        val root = JSONObject(FocusParamBuilder.build(event)).getJSONObject("param_v2")
        val rightTitle = root.getJSONObject("param_island")
            .getJSONObject("bigIslandArea")
            .getJSONObject("textInfo")
            .getString("title")
        assertEquals("Your agent run i…", rightTitle)
        assertEquals("Antigravity 已完成", root.getJSONObject("chatInfo").getString("title"))

        val sameEvent = AgentEvent(
            key = "k3",
            stage = AgentStage.FINISHED,
            projectOrTitle = "Build succeeded",
            summary = "build succeeded",
        )
        val sameChat = JSONObject(FocusParamBuilder.build(sameEvent))
            .getJSONObject("param_v2")
            .getJSONObject("chatInfo")
        assertEquals("Antigravity 已完成", sameChat.getString("title"))
        assertEquals("build succeeded", sameChat.getString("content"))
    }

    @Test
    fun honorsConfiguredTimeoutPersistentZeroAndSuppressFirstFloat() {
        val needsYou = AgentEvent(
            key = "k4a",
            stage = AgentStage.NEEDS_YOU,
            needsYouKind = NeedsYouKind.QUESTION,
            projectOrTitle = "docs",
            summary = "Waiting",
        )
        val finished = AgentEvent(
            key = "k4b",
            stage = AgentStage.FINISHED,
            projectOrTitle = "docs",
            summary = "Done",
        )

        val needsYouCustom = JSONObject(
            FocusParamBuilder.build(
                event = needsYou,
                options = FocusParamBuilder.Options(
                    protocol = 3,
                    config = ModuleConfigSnapshot(islandTimeoutSec = 30, floatOnNeedsYou = true),
                )
            )
        ).getJSONObject("param_v2")
        assertEquals(30, needsYouCustom.getJSONObject("param_island").getInt("islandTimeout"))

        val finishedCustom = JSONObject(
            FocusParamBuilder.build(
                event = finished,
                options = FocusParamBuilder.Options(
                    protocol = 3,
                    config = ModuleConfigSnapshot(islandTimeoutSec = 30, floatOnFinished = true),
                    suppressFirstFloat = false,
                )
            )
        ).getJSONObject("param_v2")
        assertEquals(30, finishedCustom.getJSONObject("param_island").getInt("islandTimeout"))
        assertEquals(FocusParamBuilder.COLOR_DONE, finishedCustom.getJSONObject("param_island").getString("highlightColor"))
        assertTrue(finishedCustom.getBoolean("islandFirstFloat"))

        val persistent = JSONObject(
            FocusParamBuilder.build(
                event = needsYou,
                options = FocusParamBuilder.Options(
                    protocol = 3,
                    config = ModuleConfigSnapshot(islandTimeoutSec = 0),
                )
            )
        ).getJSONObject("param_v2")
        assertEquals(3_600, persistent.getJSONObject("param_island").getInt("islandTimeout"))

        val suppressedRoot = JSONObject(
            FocusParamBuilder.build(
                event = finished,
                options = FocusParamBuilder.Options(
                    protocol = 3,
                    config = ModuleConfigSnapshot(islandTimeoutSec = 30, floatOnFinished = true),
                    suppressFirstFloat = true,
                )
            )
        ).getJSONObject("param_v2")
        assertFalse(suppressedRoot.getBoolean("islandFirstFloat"))
    }

    @Test
    fun outerGlowLevelAndIslandAnimationsControlFieldsIndependently() {
        val event = AgentEvent(
            key = "k-no-anim",
            stage = AgentStage.NEEDS_YOU,
            needsYouKind = NeedsYouKind.APPROVAL,
            projectOrTitle = "prod",
            summary = "Approve?",
        )

        // outerGlowLevel = 0 omits outEffect* even when islandAnimations = true
        val noGlow = JSONObject(
            FocusParamBuilder.build(
                event = event,
                options = FocusParamBuilder.Options(
                    protocol = 3,
                    config = ModuleConfigSnapshot(outerGlowLevel = 0, islandAnimations = true),
                )
            )
        ).getJSONObject("param_v2")
        assertFalse(noGlow.has("outEffectSrc"))
        assertFalse(noGlow.has("outEffectColor"))
        val noGlowIsland = noGlow.getJSONObject("param_island")
        assertFalse(noGlowIsland.getBoolean("dismissIsland"))
        assertTrue(noGlowIsland.getBoolean("needCloseAnimation"))
        val noGlowBig = noGlowIsland.getJSONObject("bigIslandArea")
        assertTrue(noGlowBig.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getBoolean("turnAnim"))
        assertTrue(noGlowBig.getJSONObject("textInfo").getBoolean("turnAnim"))

        // islandAnimations = false turns off turnAnim while preserving outerGlowLevel = 1
        val noTurnAnim = JSONObject(
            FocusParamBuilder.build(
                event = event,
                options = FocusParamBuilder.Options(
                    protocol = 3,
                    config = ModuleConfigSnapshot(outerGlowLevel = 1, islandAnimations = false),
                )
            )
        ).getJSONObject("param_v2")
        assertEquals(FocusParamBuilder.EFFECT_OUTER_GLOW, noTurnAnim.getString("outEffectSrc"))
        assertEquals(FocusParamBuilder.COLOR_APPROVAL, noTurnAnim.getString("outEffectColor"))
        val noTurnBig = noTurnAnim.getJSONObject("param_island").getJSONObject("bigIslandArea")
        assertFalse(noTurnBig.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getBoolean("turnAnim"))
        assertFalse(noTurnBig.getJSONObject("textInfo").getBoolean("turnAnim"))
    }

    @Test
    fun honorsUnredactedAodAndNeverEmitsProgressOrTimer() {
        val event = AgentEvent(
            key = "k5",
            stage = AgentStage.RUNNING,
            projectOrTitle = "web-app",
            summary = "Running tests",
            stepCurrent = 3,
            stepTotal = 5,
            startTimeMs = 1_700_000_000_000L,
        )
        val root = JSONObject(
            FocusParamBuilder.build(
                event = event,
                options = FocusParamBuilder.Options(
                    protocol = 3,
                    config = ModuleConfigSnapshot(lockscreenRedact = false),
                )
            )
        ).getJSONObject("param_v2")
        val big = root.getJSONObject("param_island").getJSONObject("bigIslandArea")
        assertFalse(big.has("progressTextInfo"))
        assertFalse(big.has("sameWidthDigitInfo"))
        assertEquals("web-app", big.getJSONObject("textInfo").getString("title"))
        assertTrue(root.getString("aodTitle").contains("web-app"))
    }

    @Test
    fun ultraLongPayloadStaysWithinMaxBytes() {
        val longText = "非常长的日志输出内容".repeat(250)
        val event = AgentEvent(
            key = "k6",
            stage = AgentStage.NEEDS_YOU,
            needsYouKind = NeedsYouKind.APPROVAL,
            projectOrTitle = "project-".repeat(40),
            summary = longText,
            redactedSummary = "Antigravity · 待处理",
        )
        val jsonStr = FocusParamBuilder.build(
            event = event,
            options = FocusParamBuilder.Options(protocol = 3)
        )
        val bytes = jsonStr.toByteArray(Charsets.UTF_8).size
        assertTrue("Expected <= ${FocusParamBuilder.MAX_JSON_BYTES} bytes, got $bytes", bytes <= FocusParamBuilder.MAX_JSON_BYTES)
    }

    @Test
    fun picKeyForAlwaysReturnsAntigravityLogo() {
        listOf(AgentStage.NEEDS_YOU, AgentStage.RUNNING, AgentStage.FINISHED, AgentStage.DISMISSED).forEach { stage ->
            val ev = AgentEvent(key = "k", stage = stage, projectOrTitle = "t", summary = "s")
            assertEquals(FocusParamBuilder.PIC_ANTIGRAVITY, FocusParamBuilder.picKeyFor(ev))
        }
    }

    @Test
    fun trimsRightPillByVisualWidthAcrossCjkAsciiAndMixed() {
        assertEquals("一二三四五六七八…", trimByVisualWidth("一二三四五六七八九十", 16))
        assertEquals("一二三四五六七八", trimByVisualWidth("一二三四五六七八", 16))
        assertEquals("Design Antigravi…", trimByVisualWidth("Design Antigravity vector notification module", 16))
        assertEquals("secret-payments…", trimByVisualWidth("secret-payments-repo", 16))
        assertEquals("修复 login 页面…", trimByVisualWidth("修复 login 页面的 bug", 16))
        assertEquals("Antigravity 岛", trimByVisualWidth("Antigravity 岛", 16))
    }

    @Test
    fun formatsMultiTaskBadgeOnlyForNeedsYouWhenEnabled() {
        val multiQuestion = AgentEvent(
            key = "m1",
            stage = AgentStage.NEEDS_YOU,
            needsYouKind = NeedsYouKind.QUESTION,
            projectOrTitle = "repo-a",
            summary = "Need reply",
            pendingNeedsYouCount = 2,
        )
        val enabledJson = JSONObject(
            FocusParamBuilder.build(
                multiQuestion,
                FocusParamBuilder.Options(config = ModuleConfigSnapshot(showMultiTaskBadge = true)),
            )
        ).getJSONObject("param_v2")
        assertEquals(
            "需回复×2",
            enabledJson.getJSONObject("param_island")
                .getJSONObject("bigIslandArea")
                .getJSONObject("imageTextInfoLeft")
                .getJSONObject("textInfo")
                .getString("title")
        )
        assertEquals("需回复×2 repo-a", enabledJson.getJSONObject("chatInfo").getString("title"))

        val disabledJson = JSONObject(
            FocusParamBuilder.build(
                multiQuestion,
                FocusParamBuilder.Options(config = ModuleConfigSnapshot(showMultiTaskBadge = false)),
            )
        ).getJSONObject("param_v2")
        assertEquals(
            "需回复",
            disabledJson.getJSONObject("param_island")
                .getJSONObject("bigIslandArea")
                .getJSONObject("imageTextInfoLeft")
                .getJSONObject("textInfo")
                .getString("title")
        )
        assertEquals("需回复 repo-a", disabledJson.getJSONObject("chatInfo").getString("title"))

        val multiApproval = multiQuestion.copy(needsYouKind = NeedsYouKind.APPROVAL, pendingNeedsYouCount = 3)
        val approvalJson = JSONObject(FocusParamBuilder.build(multiApproval)).getJSONObject("param_v2")
        assertEquals(
            "待审批×3",
            approvalJson.getJSONObject("param_island")
                .getJSONObject("bigIslandArea")
                .getJSONObject("imageTextInfoLeft")
                .getJSONObject("textInfo")
                .getString("title")
        )

        val finishedWithCount = multiQuestion.copy(stage = AgentStage.FINISHED, pendingNeedsYouCount = 4)
        val finishedJson = JSONObject(FocusParamBuilder.build(finishedWithCount)).getJSONObject("param_v2")
        assertEquals(
            "已完成",
            finishedJson.getJSONObject("param_island")
                .getJSONObject("bigIslandArea")
                .getJSONObject("imageTextInfoLeft")
                .getJSONObject("textInfo")
                .getString("title")
        )
    }
}
