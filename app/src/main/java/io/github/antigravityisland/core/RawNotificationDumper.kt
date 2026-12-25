package io.github.antigravityisland.core

import android.app.Notification
import android.os.Bundle
import android.service.notification.StatusBarNotification

/**
 * Formats a complete, copy-friendly dump of an Antigravity notification so exact
 * channelId, flags, extras, actions, RemoteInput keys, and publicVersion can be inspected.
 */
object RawNotificationDumper {

    private const val MAX_VALUE_LEN = 180

    fun dump(sbn: StatusBarNotification, source: String): String {
        val n = sbn.notification ?: return "source=$source key=${sbn.key} <null notification>"
        return dump(
            source = source,
            key = sbn.key ?: "${sbn.packageName}:${sbn.id}:${sbn.tag ?: ""}",
            pkg = sbn.packageName.orEmpty(),
            id = sbn.id,
            tag = sbn.tag,
            n = n,
        )
    }

    @Suppress("DEPRECATION")
    fun dump(
        source: String,
        key: String,
        pkg: String,
        id: Int,
        tag: String?,
        n: Notification,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("source=$source")
        sb.appendLine("key=$key")
        sb.appendLine("pkg=$pkg id=$id tag=$tag")
        sb.appendLine("channelId=${runCatching { n.channelId }.getOrNull()}")
        sb.appendLine("group=${runCatching { n.group }.getOrNull()} category=${n.category} visibility=${visibilityName(n.visibility)}")
        sb.appendLine("flags=0x${n.flags.toString(16)} [${decodeFlags(n.flags)}]")
        sb.appendLine("when=${n.`when`} msgTime=${AntigravityParser.extractLatestMessageTimeMs(n)}")

        val extras = n.extras
        if (extras != null) {
            sb.appendLine("title=${safeValue(extras.get(Notification.EXTRA_TITLE))}")
            sb.appendLine("text=${safeValue(extras.get(Notification.EXTRA_TEXT))}")
            sb.appendLine("bigText=${safeValue(extras.get(Notification.EXTRA_BIG_TEXT))}")
            sb.appendLine("subText=${safeValue(extras.get(Notification.EXTRA_SUB_TEXT))}")
        }

        val pub = n.publicVersion
        if (pub != null) {
            sb.appendLine("publicVersion.visibility=${visibilityName(pub.visibility)}")
            sb.appendLine("publicVersion.title=${safeValue(pub.extras?.get(Notification.EXTRA_TITLE))}")
            sb.appendLine("publicVersion.text=${safeValue(pub.extras?.get(Notification.EXTRA_TEXT))}")
        } else {
            sb.appendLine("publicVersion=<none>")
        }

        val actions = n.actions
        if (!actions.isNullOrEmpty()) {
            sb.appendLine("actions(${actions.size}):")
            actions.forEachIndexed { idx, action ->
                val ris = action.remoteInputs?.joinToString(",") { ri ->
                    "resultKey=${ri.resultKey}(label=${ri.label})"
                }.orEmpty()
                sb.appendLine("  [$idx] title=${action.title} hasIntent=${action.actionIntent != null} remoteInputs=[$ris]")
            }
        } else {
            sb.appendLine("actions(0): <none>")
        }

        if (extras != null) {
            val keys = runCatching { extras.keySet().sorted() }.getOrDefault(emptyList())
            sb.appendLine("extras(${keys.size}):")
            for (k in keys) {
                val v = runCatching { extras.get(k) }.getOrNull()
                val formatted = if (v is Bundle) "Bundle(keys=${v.keySet().sorted()})" else safeValue(v)
                sb.appendLine("  $k = $formatted")
            }
        }
        return sb.toString().trimEnd()
    }

    fun fingerprint(channelId: String?, flags: Int, title: String, text: String, actionCount: Int): String =
        "$channelId|$flags|$title|$text|$actionCount"

    private fun visibilityName(v: Int): String = when (v) {
        Notification.VISIBILITY_PUBLIC -> "PUBLIC(1)"
        Notification.VISIBILITY_PRIVATE -> "PRIVATE(0)"
        Notification.VISIBILITY_SECRET -> "SECRET(-1)"
        else -> v.toString()
    }

    private fun decodeFlags(flags: Int): String {
        val list = ArrayList<String>(4)
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) list += "ONGOING"
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) list += "GROUP_SUMMARY"
        if ((flags and Notification.FLAG_AUTO_CANCEL) != 0) list += "AUTO_CANCEL"
        if ((flags and Notification.FLAG_NO_CLEAR) != 0) list += "NO_CLEAR"
        if ((flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) list += "FGS"
        if ((flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0) list += "ONLY_ALERT_ONCE"
        if ((flags and Notification.FLAG_LOCAL_ONLY) != 0) list += "LOCAL_ONLY"
        return if (list.isEmpty()) "none" else list.joinToString(",")
    }

    private fun safeValue(value: Any?): String {
        if (value == null) return "<null>"
        val text = when (value) {
            is CharSequence -> value.toString()
            is Array<*> -> value.joinToString(prefix = "[", postfix = "]") { it?.toString().orEmpty() }
            else -> value.toString()
        }.replace('\n', ' ')
        return if (text.length > MAX_VALUE_LEN) text.take(MAX_VALUE_LEN) + "…" else text
    }
}
