package io.github.antigravityisland.core

import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks active Antigravity agent notifications for concurrent multi-task badges
 * and duplicate-finished float suppression.
 */
class AgentStateTracker {

    private val activeStages = ConcurrentHashMap<String, AgentStage>()
    private val finishedKeys = ConcurrentHashMap.newKeySet<String>()

    /**
     * Records an incoming notification event and enriches it with live pending counts
     * and duplicate-finished suppression info.
     */
    fun recordEvent(event: AgentEvent): Pair<AgentEvent, Boolean> {
        val isDuplicateFinished: Boolean
        if (event.stage == AgentStage.FINISHED) {
            isDuplicateFinished = !finishedKeys.add(event.key)
            activeStages.remove(event.key)
        } else {
            isDuplicateFinished = false
            finishedKeys.remove(event.key)
            if (event.stage == AgentStage.DISMISSED) {
                activeStages.remove(event.key)
            } else {
                activeStages[event.key] = event.stage
            }
        }

        val count = pendingNeedsYouCount()
        val enriched = event.copy(
            pendingNeedsYouCount = if (event.stage == AgentStage.NEEDS_YOU) maxOf(1, count) else count
        )
        return enriched to isDuplicateFinished
    }

    /** Clears state when a notification is cancelled or dismissed by user/app. */
    fun onRemoved(key: String) {
        activeStages.remove(key)
        finishedKeys.remove(key)
    }

    /**
     * Drops any keys no longer present in the app's real active notifications so swiping a
     * notification directly from the shade never leaves stale concurrent counts behind.
     */
    fun retainActiveKeys(liveKeys: Set<String>) {
        activeStages.keys.retainAll(liveKeys)
        finishedKeys.retainAll(liveKeys)
    }

    fun pendingNeedsYouCount(): Int =
        activeStages.values.count { it == AgentStage.NEEDS_YOU }

    fun activeCount(): Int = activeStages.size

    fun clear() {
        activeStages.clear()
        finishedKeys.clear()
    }
}
