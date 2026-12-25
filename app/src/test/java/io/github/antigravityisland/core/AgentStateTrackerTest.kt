package io.github.antigravityisland.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun retainsOnlyLiveKeysWhenNotificationsSwipedAway() {
        val tracker = AgentStateTracker()
        tracker.recordEvent(
            AgentEvent(key = "k1", stage = AgentStage.NEEDS_YOU, projectOrTitle = "p1", summary = "s1")
        )
        tracker.recordEvent(
            AgentEvent(key = "k2", stage = AgentStage.NEEDS_YOU, projectOrTitle = "p2", summary = "s2")
        )
        tracker.recordEvent(
            AgentEvent(key = "k3", stage = AgentStage.FINISHED, projectOrTitle = "p3", summary = "done")
        )
        assertEquals(2, tracker.pendingNeedsYouCount())

        // Simulate user swiping k1 and k3 directly from the shade
        tracker.retainActiveKeys(setOf("k2"))
        assertEquals(1, tracker.pendingNeedsYouCount())
        assertEquals(1, tracker.activeCount())

        // k3 re-posting after being swiped away should not be treated as a duplicate finished float
        val (_, dupAfterReconcile) = tracker.recordEvent(
            AgentEvent(key = "k3", stage = AgentStage.FINISHED, projectOrTitle = "p3", summary = "done")
        )
        assertFalse(dupAfterReconcile)
    }
}
