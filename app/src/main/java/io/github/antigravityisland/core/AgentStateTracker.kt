package io.github.antigravityisland.core

import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks active Antigravity agent notifications and reserves a clean slot for future L2 runtime state.
 */
class AgentStateTracker {

    private val activeStages = ConcurrentHashMap<String, AgentStage>()
    private val finishedKeys = ConcurrentHashMap.newKeySet<String>()
    private val runtimeStates = ConcurrentHashMap<String, AgentEvent>()

    /**
     * Records an incoming L1 notification event and enriches it with live pending counts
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

    /** Stores an L2 live runtime state event (from App DexKit hook or desktop CLI hook relay). */
    fun updateRuntimeState(event: AgentEvent) {
        if (event.stage == AgentStage.DISMISSED || event.stage == AgentStage.FINISHED) {
            runtimeStates.remove(event.key)
        } else {
            runtimeStates[event.key] = event
        }
    }

    /** Returns an optional L2 runtime state matching the notification key or project title. */
    fun findRuntimeState(key: String, projectOrTitle: String): AgentEvent? {
        runtimeStates[key]?.let { return it }
        if (projectOrTitle.isBlank()) return null
        return runtimeStates.values.firstOrNull {
            it.projectOrTitle.equals(projectOrTitle, ignoreCase = true)
        }
    }

    fun pendingNeedsYouCount(): Int =
        activeStages.values.count { it == AgentStage.NEEDS_YOU }

    fun activeCount(): Int = activeStages.size

    fun runtimeCount(): Int = runtimeStates.size

    fun clear() {
        activeStages.clear()
        finishedKeys.clear()
        runtimeStates.clear()
    }
}
