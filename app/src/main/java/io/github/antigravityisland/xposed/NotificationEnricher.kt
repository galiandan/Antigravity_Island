package io.github.antigravityisland.xposed

import android.content.Context
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.antigravityisland.core.AgentEvent
import io.github.antigravityisland.core.AgentStage
import io.github.antigravityisland.core.AgentStateTracker
import io.github.antigravityisland.core.AntigravityParser
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.FocusParamBuilder
import io.github.antigravityisland.core.HyperOsCompat
import io.github.antigravityisland.core.IslandPayload
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.RawNotificationDumper
import io.github.antigravityisland.core.StatusBridge
import io.github.libxposed.api.XposedModule
import java.util.Collections

/**
 * SystemUI-side notification observer & backup enricher.
 *
 * When `AntigravityAppHook` (or `SelfTestController`) pre-injects `miui.focus.param` at notify()
 * time, this class arms the bypass window, captures optional SystemUI-side dumps, and preserves
 * the pre-built payload untouched.
 */
object NotificationEnricher {

    private val tracker = AgentStateTracker()
    private val seenDumpFingerprints = Collections.synchronizedSet(HashSet<String>())

    fun onRuntimeState(event: AgentEvent) {
        tracker.updateRuntimeState(event)
    }

    fun onNotificationPosted(module: XposedModule, sbn: StatusBarNotification?, context: Context?) {
        val item = sbn ?: return
        val pkg = item.packageName ?: return
        val isTarget = pkg == Constants.ANTIGRAVITY_PKG
        val isModule = pkg == Constants.MODULE_PKG
        if (!isTarget && !isModule) return

        val cfg = ModuleConfig.current
        if (!cfg.enabled) return

        val notification = item.notification ?: return
        val extras = notification.extras
        val isSelfTest = isModule && extras?.getBoolean(Constants.EXTRA_SELF_TEST_FLAG, false) == true
        if (!isTarget && !isSelfTest) return

        val existingParam = extras?.getString(FocusParamBuilder.KEY_PARAM)
        val shouldDump = isTarget && cfg.dumpEnabled

        // Ultra-fast path: pre-injected notification with dumping disabled skips full raw parsing
        if (!shouldDump && !existingParam.isNullOrBlank()) {
            FocusPermissionBypass.arm()
            IslandAutoDismissManager.scheduleIfConfigured(module, item, cfg)
            val bytes = existingParam.toByteArray(Charsets.UTF_8).size
            val ch = runCatching { notification.channelId }.getOrNull() ?: "<null>"
            val msg = "已由发端预注入 miui.focus.param (ch=$ch bytes=$bytes selfTest=$isSelfTest)"
            module.log(Log.INFO, Constants.LOG_TAG, "ENR-05 $msg")
            StatusBridge.report(
                stage = if (isSelfTest) Constants.STAGE_SELF_TEST else Constants.STAGE_INJECT,
                code = "ENR-05",
                message = msg,
                contextOverride = context,
            )
            return
        }

        val raw = AntigravityParser.extractRaw(item)

        // Capture raw Antigravity payload for discovery before filtering group summaries
        if (shouldDump) {
            val fp = RawNotificationDumper.fingerprint(
                channelId = raw.channelId,
                flags = raw.flags,
                title = raw.title,
                text = raw.bigText ?: raw.text,
                actionCount = raw.actionTitles.size,
            )
            if (seenDumpFingerprints.add(fp)) {
                if (seenDumpFingerprints.size > 60) {
                    seenDumpFingerprints.clear()
                    seenDumpFingerprints.add(fp)
                }
                val dumpText = RawNotificationDumper.dump(item, source = "SystemUI")
                StatusBridge.reportDump(
                    source = "SystemUI",
                    key = raw.key,
                    channelId = raw.channelId,
                    dumpText = dumpText,
                    contextOverride = context,
                )
            }
        }

        // Preserve pre-injected payload from AntigravityAppHook / SelfTestController
        if (!existingParam.isNullOrBlank()) {
            FocusPermissionBypass.arm()
            IslandAutoDismissManager.scheduleIfConfigured(module, item, cfg)
            val bytes = existingParam.toByteArray(Charsets.UTF_8).size
            val msg = "已由发端预注入 miui.focus.param (ch=${raw.channelId ?: "<null>"} bytes=$bytes selfTest=$isSelfTest)"
            module.log(Log.INFO, Constants.LOG_TAG, "ENR-05 $msg")
            StatusBridge.report(
                stage = if (isSelfTest) Constants.STAGE_SELF_TEST else Constants.STAGE_INJECT,
                code = "ENR-05",
                message = msg,
                contextOverride = context,
            )
            return
        }

        val parsed = AntigravityParser.parse(raw, cfg) ?: run {
            if ((raw.flags and AntigravityParser.FLAG_GROUP_SUMMARY) != 0 && cfg.verboseLog) {
                module.log(Log.DEBUG, Constants.LOG_TAG, "ENR-SKIP group_summary key=${raw.key}")
            }
            return
        }

        // Backup SystemUI-side enrichment when notify() wasn't pre-enriched
        val merged = mergeWithRuntime(parsed)
        val (tracked, isDuplicateFinished) = tracker.recordEvent(merged)

        val protocol = HyperOsCompat.protocolVersion(context)
        val bytes = IslandPayload.attach(
            n = notification,
            event = tracked,
            config = cfg,
            protocol = if (protocol > 0) protocol else 3,
            suppressFirstFloat = isDuplicateFinished,
            context = context,
        )

        if (bytes > 0) {
            FocusPermissionBypass.arm()
            IslandAutoDismissManager.scheduleIfConfigured(module, item, cfg)
            val msg = "src=SystemUI stage=${tracked.stage} kind=${tracked.needsYouKind} count=${tracked.pendingNeedsYouCount} " +
                "ch=${tracked.channelId ?: "<null>"} bytes=$bytes selfTest=$isSelfTest"
            module.log(Log.INFO, Constants.LOG_TAG, "ENR-03 $msg")
            StatusBridge.report(
                stage = if (isSelfTest) Constants.STAGE_SELF_TEST else Constants.STAGE_INJECT,
                code = "ENR-03",
                message = msg,
                contextOverride = context,
            )
        } else {
            module.log(Log.WARN, Constants.LOG_TAG, "ENR-04 attach failed key=${raw.key}")
        }
    }

    fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        val pkg = item.packageName ?: return
        if (pkg != Constants.ANTIGRAVITY_PKG && pkg != Constants.MODULE_PKG) return
        val key = item.key ?: "${item.packageName}:${item.id}:${item.tag ?: ""}"
        IslandAutoDismissManager.cancel(key)
        tracker.onRemoved(key)
    }

    private fun mergeWithRuntime(event: AgentEvent): AgentEvent {
        if (event.isSelfTest || event.stage == AgentStage.FINISHED) return event
        val rt = tracker.findRuntimeState(event.key, event.projectOrTitle) ?: return event
        return event.copy(
            stepCurrent = event.stepCurrent ?: rt.stepCurrent,
            stepTotal = event.stepTotal ?: rt.stepTotal,
            startTimeMs = event.startTimeMs ?: rt.startTimeMs,
        )
    }
}
