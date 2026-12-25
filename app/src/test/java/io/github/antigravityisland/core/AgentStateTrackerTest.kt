package io.github.antigravityisland.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentStateTrackerTest {

    @Test
    fun tracksConcurrentNeedsYouCountsAndCleansUpOnRemoval() {
        val tracker = AgentStateTracker()

        val (e1, dup1) = tracker.recordEvent(
            AgentEvent(key = "a", stage = AgentStage.NEEDS_YOU, projectOrTitle = "proj-a", summary = "s1")
        )
        assertFalse(dup1)
        assertEquals(1, e1.pendingNeedsYouCount)

        val (e2, dup2) = tracker.recordEvent(
            AgentEvent(key = "b", stage = AgentStage.NEEDS_YOU, projectOrTitle = "proj-b", summary = "s2")
        )
        assertFalse(dup2)
        assertEquals(2, e2.pendingNeedsYouCount)
        assertEquals(2, tracker.pendingNeedsYouCount())

        tracker.onRemoved("a")
        assertEquals(1, tracker.pendingNeedsYouCount())

        tracker.onRemoved("b")
        assertEquals(0, tracker.pendingNeedsYouCount())
    }

    @Test
    fun suppressesDuplicateFinishedFloats() {
        val tracker = AgentStateTracker()
        val (_, firstDup) = tracker.recordEvent(
            AgentEvent(key = "job1", stage = AgentStage.FINISHED, projectOrTitle = "p", summary = "done")
        )
        assertFalse(firstDup)

        val (_, secondDup) = tracker.recordEvent(
            AgentEvent(key = "job1", stage = AgentStage.FINISHED, projectOrTitle = "p", summary = "done")
        )
        assertTrue(secondDup)

        tracker.onRemoved("job1")
        val (_, afterRemoveDup) = tracker.recordEvent(
            AgentEvent(key = "job1", stage = AgentStage.FINISHED, projectOrTitle = "p", summary = "done")
        )
        assertFalse(afterRemoveDup)
    }

    @Test
    fun storesAndMatchesL2RuntimeState() {
        val tracker = AgentStateTracker()
        tracker.updateRuntimeState(
            AgentEvent(
                key = "rt-1",
                stage = AgentStage.RUNNING,
                projectOrTitle = "payments-api",
                summary = "Testing",
                stepCurrent = 2,
                stepTotal = 4,
                source = "l2_runtime",
            )
        )
        val matched = tracker.findRuntimeState("notif-99", "payments-api")
        assertNotNull(matched)
        assertEquals(2, matched!!.stepCurrent)
        assertEquals(4, matched.stepTotal)

        tracker.updateRuntimeState(
            AgentEvent(
                key = "rt-1",
                stage = AgentStage.FINISHED,
                projectOrTitle = "payments-api",
                summary = "Done",
            )
        )
        assertNull(tracker.findRuntimeState("notif-99", "payments-api"))
    }
}
