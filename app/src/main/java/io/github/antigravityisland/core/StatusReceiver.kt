package io.github.antigravityisland.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONArray

/**
 * Dynamically registered receiver inside the module app process for live hook status,
 * batched replay logs, and raw Antigravity notification dumps.
 */
class StatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context ?: return
        val act = intent?.action ?: return
        DiagnosticStore.init(ctx)
        when (act) {
            Constants.ACTION_STATUS_REPORT -> {
                val stage = intent.getStringExtra(Constants.EXTRA_STAGE).orEmpty()
                val process = intent.getStringExtra(Constants.EXTRA_PROCESS).orEmpty()
                val code = intent.getStringExtra(Constants.EXTRA_CODE).orEmpty()
                val message = intent.getStringExtra(Constants.EXTRA_MESSAGE).orEmpty()
                if (code.isBlank() || message.isBlank()) return
                val ts = intent.getLongExtra(Constants.EXTRA_TIMESTAMP, System.currentTimeMillis())
                val pipelineClass = intent.getStringExtra(Constants.EXTRA_PIPELINE_CLASS).orEmpty()
                val bypassHooked = if (intent.hasExtra(Constants.EXTRA_BYPASS_HOOKED)) {
                    intent.getBooleanExtra(Constants.EXTRA_BYPASS_HOOKED, false)
                } else null
                val bypassDetail = intent.getStringExtra(Constants.EXTRA_BYPASS_DETAIL).orEmpty()
                val isReplay = intent.getBooleanExtra(Constants.EXTRA_REPLAY, false)
                val protocol = intent.getIntExtra(Constants.EXTRA_PROTOCOL, 0)
                val framework = intent.getStringExtra(Constants.EXTRA_FRAMEWORK).orEmpty()
                val apiVersion = intent.getIntExtra(Constants.EXTRA_API_VERSION, 0)
                val osName = intent.getStringExtra(Constants.EXTRA_OS_NAME).orEmpty()
                val islandSupported = if (intent.hasExtra(Constants.EXTRA_ISLAND_SUPPORTED)) {
                    intent.getBooleanExtra(Constants.EXTRA_ISLAND_SUPPORTED, false)
                } else null

                DiagnosticStore.recordStatus(
                    stage = stage,
                    process = process,
                    code = code,
                    message = message,
                    timestampMs = ts,
                    pipelineClass = pipelineClass,
                    bypassHooked = bypassHooked,
                    bypassDetail = bypassDetail,
                    isReplay = isReplay,
                    protocol = protocol,
                    framework = framework,
                    apiVersion = apiVersion,
                    osName = osName,
                    islandSupported = islandSupported,
                )
            }

            Constants.ACTION_STATUS_BATCH -> {
                val stage = intent.getStringExtra(Constants.EXTRA_STAGE).orEmpty()
                val process = intent.getStringExtra(Constants.EXTRA_PROCESS).orEmpty()
                val message = intent.getStringExtra(Constants.EXTRA_MESSAGE).orEmpty()
                val ts = intent.getLongExtra(Constants.EXTRA_TIMESTAMP, System.currentTimeMillis())
                val pipelineClass = intent.getStringExtra(Constants.EXTRA_PIPELINE_CLASS).orEmpty()
                val bypassHooked = if (intent.hasExtra(Constants.EXTRA_BYPASS_HOOKED)) {
                    intent.getBooleanExtra(Constants.EXTRA_BYPASS_HOOKED, false)
                } else null
                val bypassDetail = intent.getStringExtra(Constants.EXTRA_BYPASS_DETAIL).orEmpty()
                val protocol = intent.getIntExtra(Constants.EXTRA_PROTOCOL, 0)
                val framework = intent.getStringExtra(Constants.EXTRA_FRAMEWORK).orEmpty()
                val apiVersion = intent.getIntExtra(Constants.EXTRA_API_VERSION, 0)
                val osName = intent.getStringExtra(Constants.EXTRA_OS_NAME).orEmpty()
                val islandSupported = if (intent.hasExtra(Constants.EXTRA_ISLAND_SUPPORTED)) {
                    intent.getBooleanExtra(Constants.EXTRA_ISLAND_SUPPORTED, false)
                } else null
                val procShort = process.substringAfterLast('.')
                val batchRaw = intent.getStringExtra(Constants.EXTRA_BATCH_LOGS_JSON).orEmpty()
                val parsedLogs = if (batchRaw.isNotBlank()) {
                    runCatching {
                        val arr = JSONArray(batchRaw)
                        val list = ArrayList<DiagnosticEntry>(arr.length())
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val c = o.optString("c")
                            val m = o.optString("m")
                            if (c.isBlank() || c == "PING-01" || m.isBlank()) continue
                            list += DiagnosticEntry(
                                timestampMs = o.optLong("t", ts),
                                code = c,
                                process = procShort,
                                message = m,
                            )
                        }
                        list
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }

                DiagnosticStore.recordStatusBatch(
                    stage = stage,
                    process = process,
                    message = message,
                    timestampMs = ts,
                    pipelineClass = pipelineClass,
                    bypassHooked = bypassHooked,
                    bypassDetail = bypassDetail,
                    protocol = protocol,
                    framework = framework,
                    apiVersion = apiVersion,
                    osName = osName,
                    islandSupported = islandSupported,
                    logs = parsedLogs,
                )
            }

            Constants.ACTION_DUMP_REPORT -> {
                val source = intent.getStringExtra(Constants.EXTRA_DUMP_SOURCE).orEmpty().ifBlank { "unknown" }
                val key = intent.getStringExtra(Constants.EXTRA_DUMP_KEY).orEmpty()
                val channel = intent.getStringExtra(Constants.EXTRA_DUMP_CHANNEL).orEmpty()
                val body = intent.getStringExtra(Constants.EXTRA_DUMP_TEXT).orEmpty()
                if (body.isBlank()) return
                val ts = intent.getLongExtra(Constants.EXTRA_TIMESTAMP, System.currentTimeMillis())
                DiagnosticStore.recordDump(
                    DumpEntry(
                        timestampMs = ts,
                        source = source,
                        key = key,
                        channelId = channel,
                        body = body,
                    )
                )
            }
        }
    }
}
