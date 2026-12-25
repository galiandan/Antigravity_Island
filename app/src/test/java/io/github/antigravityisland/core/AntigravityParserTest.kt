package io.github.antigravityisland.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AntigravityParserTest {

    private fun baseRaw(
        channelId: String? = "default",
        flags: Int = 0,
        title: String = "Google Antigravity - demo",
        text: String = "Hello",
        hasRemoteInput: Boolean = false,
        actionTitles: List<String> = emptyList(),
        publicTitle: String? = null,
        publicText: String? = null,
        conversationTitle: String? = null,
        tag: String? = null,
    ) = RawNotificationInfo(
        key = "0|com.google.android.apps.antigravity|1|null|10001",
        packageName = Constants.ANTIGRAVITY_PKG,
        channelId = channelId,
        flags = flags,
        visibility = 0,
        title = title,
        text = text,
        bigText = null,
        subText = null,
        publicTitle = publicTitle,
        publicText = publicText,
        hasRemoteInput = hasRemoteInput,
        actionTitles = actionTitles,
        conversationTitle = conversationTitle,
        tag = tag,
    )

    @Test
    fun skipsGroupSummaryNotifications() {
        val raw = baseRaw(flags = AntigravityParser.FLAG_GROUP_SUMMARY, channelId = "needs_you")
        assertNull(AntigravityParser.parse(raw, ModuleConfigSnapshot()))
    }

    @Test
    fun classifiesNeedsYouByChannelAndApprovalKeywords() {
        val raw = baseRaw(
            channelId = "agent_needs_you",
            text = "Allow terminal command npm test?",
            actionTitles = listOf("Allow", "Deny"),
        )
        val event = AntigravityParser.parse(raw, ModuleConfigSnapshot())
        assertNotNull(event)
        assertEquals(AgentStage.NEEDS_YOU, event!!.stage)
        assertEquals(NeedsYouKind.APPROVAL, event.needsYouKind)
        assertEquals("demo", event.projectOrTitle)
    }

    @Test
    fun classifiesRemoteInputAsNeedsYouQuestion() {
        val raw = baseRaw(
            channelId = "misc_channel",
            text = "Which approach do you prefer?",
            hasRemoteInput = true,
            actionTitles = listOf("Reply"),
        )
        val event = AntigravityParser.parse(raw, ModuleConfigSnapshot())
        assertNotNull(event)
        assertEquals(AgentStage.NEEDS_YOU, event!!.stage)
        assertEquals(NeedsYouKind.QUESTION, event.needsYouKind)
        assertTrue(event.hasInlineReply)
    }

    @Test
    fun classifiesFinishedChannelAndRespectsToggle() {
        val raw = baseRaw(channelId = "finished_runs", text = "Build succeeded")
        val enabledEvent = AntigravityParser.parse(raw, ModuleConfigSnapshot(islandForFinished = true))
        assertEquals(AgentStage.FINISHED, enabledEvent?.stage)
        assertNull(AntigravityParser.parse(raw, ModuleConfigSnapshot(islandForFinished = false)))
    }

    @Test
    fun respectsCustomChannelHintOverride() {
        val raw = baseRaw(channelId = "ch_custom_done_99", text = "All set")
        val cfg = ModuleConfigSnapshot(finishedChannelHint = "ch_custom_done_99")
        val event = AntigravityParser.parse(raw, cfg)
        assertEquals(AgentStage.FINISHED, event?.stage)
    }

    @Test
    fun respectsUnknownToggle() {
        val raw = baseRaw(channelId = "opaque_id_123", text = "Status ping")
        assertNotNull(AntigravityParser.parse(raw, ModuleConfigSnapshot(islandForUnknown = true)))
        assertNull(AntigravityParser.parse(raw, ModuleConfigSnapshot(islandForUnknown = false)))
    }

    @Test
    fun extractsPublicVersionForRedactedText() {
        val raw = baseRaw(
            channelId = "needs_you",
            text = "cat ~/.ssh/config",
            publicTitle = "Antigravity",
            publicText = "Approval required",
        )
        val event = AntigravityParser.parse(raw, ModuleConfigSnapshot())
        assertEquals("Antigravity · Approval required", event?.redactedSummary)
    }

    @Test
    fun classifiesAgentTaskCompleteAsFinishedNotNeedsYou() {
        val raw = baseRaw(
            channelId = "agent_task_complete",
            text = "Changes are ready to review",
            hasRemoteInput = true,
            actionTitles = listOf("Reply", "View"),
        )
        val event = AntigravityParser.parse(raw, ModuleConfigSnapshot())
        assertNotNull(event)
        assertEquals(AgentStage.FINISHED, event!!.stage)
    }

    @Test
    fun extractsConversationTitleAndStripsTrailingAntigravitySuffix() {
        val convId = "v1/default/jetski_remote_agents_3p_devbox/2e31ac40-d4e2-4ce4-8e1d-3d3143f178b8"
        val rawTag = "-1404801761::a:agent_task_complete:$convId"
        val withConvTitle = baseRaw(
            channelId = "agent_task_complete",
            title = "Design Antigravity vector notification module：Antigravity",
            text = "Your agent run is ready to review.",
            conversationTitle = "Design Antigravity vector notification module",
            tag = rawTag,
        )
        val parsedWithConv = AntigravityParser.parse(withConvTitle, ModuleConfigSnapshot())
        assertNotNull(parsedWithConv)
        assertEquals("Design Antigravity vector notification module", parsedWithConv!!.projectOrTitle)
        assertEquals(convId, parsedWithConv.conversationId)

        val fallbackTitle = baseRaw(
            channelId = "agent_task_complete",
            title = "Design Antigravity vector notification module：Antigravity",
            text = "Your agent run is ready to review.",
            conversationTitle = null,
            tag = rawTag,
        )
        val parsedFallback = AntigravityParser.parse(fallbackTitle, ModuleConfigSnapshot())
        assertNotNull(parsedFallback)
        assertEquals("Design Antigravity vector notification module", parsedFallback!!.projectOrTitle)
        assertEquals(convId, parsedFallback.conversationId)
    }

    @Test
    fun classifiesAgentInputNeededAsQuestion() {
        val raw = baseRaw(
            channelId = "agent_input_needed",
            title = "Design Antigravity vector notification module：Antigravity",
            text = "Your agent paused and is waiting for your response.",
            hasRemoteInput = false,
            conversationTitle = "Design Antigravity vector notification module",
        )
        val event = AntigravityParser.parse(raw, ModuleConfigSnapshot())
        assertNotNull(event)
        assertEquals(AgentStage.NEEDS_YOU, event!!.stage)
        assertEquals(NeedsYouKind.QUESTION, event.needsYouKind)
    }
}
