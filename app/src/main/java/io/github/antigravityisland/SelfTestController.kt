package io.github.antigravityisland

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.antigravityisland.core.AgentEvent
import io.github.antigravityisland.core.AgentStage
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.DiagnosticStore
import io.github.antigravityisland.core.HyperOsCompat
import io.github.antigravityisland.core.IslandPayload
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.NeedsYouKind
import io.github.antigravityisland.core.StatusBridge
import io.github.antigravityisland.ui.MainActivity

/**
 * Posts realistic mock Antigravity notifications pre-injected with `miui.focus.param` / `pics`
 * right at notify() time (mirroring `AntigravityAppHook`) so the HyperOS 4 Super Island
 * logo-left / content-right layout and whitelist bypass can be previewed immediately.
 */
object SelfTestController {

    private const val ID_NEEDS_YOU = 9101
    private const val LEGACY_ID_RUNNING = 9102
    private const val ID_FINISHED = 9103

    private fun ensureChannel(nm: NotificationManager) {
        val channel = NotificationChannel(
            Constants.SELF_TEST_CHANNEL_ID,
            "超级岛自测通知",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "用于验证 SystemUI 富化与 HyperOS 4 超级岛渲染效果"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun openAppIntent(context: Context, reqCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun sendNeedsYou(context: Context) {
        StatusBridge.notifyUiActive(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(nm)
        val openPi = openAppIntent(context, ID_NEEDS_YOU)

        val publicVersion = Notification.Builder(context, Constants.SELF_TEST_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_island_antigravity)
            .setContentTitle("Antigravity")
            .setContentText("Your agent is waiting for your response.")
            .build()

        val title = "Design Antigravity module"
        val summary = "Your agent paused and is waiting for your response."
        val n = Notification.Builder(context, Constants.SELF_TEST_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_island_antigravity)
            .setContentTitle(title)
            .setContentText(summary)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .addExtras(Bundle().apply {
                putBoolean(Constants.EXTRA_SELF_TEST_FLAG, true)
                putString(Constants.EXTRA_SELF_TEST_KIND, "question")
                putString(Constants.EXTRA_SELF_TEST_REDACTED, "Antigravity · Your agent is waiting")
            })
            .build()

        val cfg = ModuleConfig.current
        val bytes = IslandPayload.attach(
            n = n,
            event = AgentEvent(
                key = "${Constants.MODULE_PKG}:$ID_NEEDS_YOU",
                stage = AgentStage.NEEDS_YOU,
                needsYouKind = NeedsYouKind.QUESTION,
                projectOrTitle = title,
                summary = summary,
                redactedSummary = "Antigravity · 有消息待回复",
                isPrivateOnLockScreen = true,
                channelId = Constants.SELF_TEST_CHANNEL_ID,
                source = "self_test",
                isSelfTest = true,
            ),
            config = cfg,
            protocol = HyperOsCompat.protocolVersion(context).coerceAtLeast(3),
            context = context,
        )

        nm.notify(ID_NEEDS_YOU, n)
        DiagnosticStore.appendLocalLog(
            "SELF-01",
            "已发送自测通知: 待回复 (id=$ID_NEEDS_YOU bytes=$bytes timeout=${cfg.islandTimeoutSec}s anim=${cfg.islandAnimations} inner=${cfg.innerAnimStyle} glow=${cfg.outerGlowLevel} center=${cfg.centerLeftText})"
        )
    }

    fun sendFinished(context: Context) {
        StatusBridge.notifyUiActive(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(nm)
        val openPi = openAppIntent(context, ID_FINISHED)

        val title = "Design Antigravity module"
        val summary = "Your agent run is ready to review."
        val n = Notification.Builder(context, Constants.SELF_TEST_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_island_antigravity)
            .setContentTitle(title)
            .setContentText(summary)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addExtras(Bundle().apply {
                putBoolean(Constants.EXTRA_SELF_TEST_FLAG, true)
                putString(Constants.EXTRA_SELF_TEST_KIND, "finished")
                putString(Constants.EXTRA_SELF_TEST_REDACTED, "Antigravity · Your agent finished")
            })
            .build()

        val cfg = ModuleConfig.current
        val bytes = IslandPayload.attach(
            n = n,
            event = AgentEvent(
                key = "${Constants.MODULE_PKG}:$ID_FINISHED",
                stage = AgentStage.FINISHED,
                projectOrTitle = title,
                summary = summary,
                redactedSummary = "Antigravity · 后台任务已完成",
                isPrivateOnLockScreen = true,
                channelId = Constants.SELF_TEST_CHANNEL_ID,
                source = "self_test",
                isSelfTest = true,
            ),
            config = cfg,
            protocol = HyperOsCompat.protocolVersion(context).coerceAtLeast(3),
            context = context,
        )

        nm.notify(ID_FINISHED, n)
        DiagnosticStore.appendLocalLog(
            "SELF-03",
            "已发送自测通知: 已完成 (id=$ID_FINISHED bytes=$bytes timeout=${cfg.islandTimeoutSec}s anim=${cfg.islandAnimations} inner=${cfg.innerAnimStyle} glow=${cfg.outerGlowLevel} center=${cfg.centerLeftText})"
        )
    }

    fun clearAll(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(ID_NEEDS_YOU)
        nm.cancel(LEGACY_ID_RUNNING)
        nm.cancel(ID_FINISHED)
        DiagnosticStore.appendLocalLog("SELF-04", "已清除全部自测通知")
    }
}
