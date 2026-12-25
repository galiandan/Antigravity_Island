package io.github.antigravityisland.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight primitive-only broadcast bridge from SystemUI / Antigravity processes
 * to the module companion app.
 *
 * Uses `Intent.FLAG_RECEIVER_REGISTERED_ONLY` and a 3-minute live-UI lease so background
 * notifications never wake or cold-start the companion app. Recent logs and dumps remain
 * buffered in memory and are replayed in one single `ACTION_STATUS_BATCH` broadcast when
 * the user opens the app.
 */
object StatusBridge {

    private const val MAX_BUFFERED_LOGS = 40
    private const val MAX_BUFFERED_DUMPS = 15
    private const val LIVE_UI_WINDOW_MS = 180_000L

    private data class BufferedLog(
        val timestampMs: Long,
        val stage: String,
        val code: String,
        val message: String,
    )

    private data class BufferedDump(
        val timestampMs: Long,
        val source: String,
        val key: String,
        val channelId: String,
        val dumpText: String,
    )

    private val recentLogs = ArrayDeque<BufferedLog>()
    private val recentDumps = ArrayDeque<BufferedDump>()
    private val bufferLock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var registeredReceiver: BroadcastReceiver? = null

    @Volatile
    private var registeredContext: Context? = null

    @Volatile
    private var liveUiUntilElapsedMs: Long = 0L

    @Volatile
    private var processName: String = "unknown"

    @Volatile
    private var frameworkName: String = ""

    @Volatile
    private var apiVersion: Int = 0

    @Volatile
    private var lastStage: String = Constants.STAGE_LOADED

    @Volatile
    private var lastMessage: String = ""

    @Volatile
    private var lastPipelineClass: String = ""

    @Volatile
    private var bypassHooked: Boolean = false

    @Volatile
    private var bypassDetail: String = ""

    @Volatile
    private var responderRegistered: Boolean = false

    fun configureMeta(process: String, framework: String, api: Int) {
        processName = process
        frameworkName = framework
        apiVersion = api
    }

    fun attachContext(ctx: Context) {
        appContext = ctx.applicationContext ?: ctx
    }

    private fun isLiveUiActive(): Boolean {
        val until = liveUiUntilElapsedMs
        return until != 0L && SystemClock.elapsedRealtime() <= until
    }

    fun report(
        stage: String,
        code: String,
        message: String,
        pipelineClass: String = lastPipelineClass,
        bypass: Boolean = bypassHooked,
        bypassDetailUpdate: String = bypassDetail,
        contextOverride: Context? = null,
    ) {
        val ts = System.currentTimeMillis()
        lastStage = stage
        lastMessage = message
        if (pipelineClass.isNotBlank()) lastPipelineClass = pipelineClass
        if (bypass) bypassHooked = true
        if (bypassDetailUpdate.isNotBlank()) bypassDetail = bypassDetailUpdate

        synchronized(bufferLock) {
            if (recentLogs.size >= MAX_BUFFERED_LOGS) recentLogs.removeFirst()
            recentLogs.addLast(BufferedLog(ts, stage, code, message))
        }

        if (!isLiveUiActive()) return
        val ctx = contextOverride ?: appContext ?: return
        sendStatusIntent(ctx, stage, code, message, ts, isReplay = false)
    }

    fun reportDump(
        source: String,
        key: String,
        channelId: String?,
        dumpText: String,
        contextOverride: Context? = null,
    ) {
        val ts = System.currentTimeMillis()
        val ch = channelId.orEmpty()
        val text = dumpText.take(12_000)

        synchronized(bufferLock) {
            if (ch == "recon" || key.startsWith("recon:")) {
                recentDumps.removeAll { it.source == source && it.key == key }
            }
            if (recentDumps.size >= MAX_BUFFERED_DUMPS) recentDumps.removeFirst()
            recentDumps.addLast(BufferedDump(ts, source, key, ch, text))
        }

        if (!isLiveUiActive()) return
        val ctx = contextOverride ?: appContext ?: return
        sendDumpIntent(ctx, source, key, ch, text, ts)
    }

    private fun sendStatusIntent(
        ctx: Context,
        stage: String,
        code: String,
        message: String,
        timestampMs: Long,
        isReplay: Boolean,
    ) {
        runCatching {
            val intent = Intent(Constants.ACTION_STATUS_REPORT).apply {
                setPackage(Constants.MODULE_PKG)
                addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                putStatusMetaExtras(this, ctx, stage, message, timestampMs)
                putExtra(Constants.EXTRA_CODE, code)
                putExtra(Constants.EXTRA_REPLAY, isReplay)
            }
            ctx.sendBroadcast(intent)
        }
    }

    private fun sendBatchIntent(
        ctx: Context,
        logs: List<BufferedLog>,
        timestampMs: Long,
    ) {
        runCatching {
            val arr = JSONArray()
            for (i in logs.indices) {
                val entry = logs[i]
                arr.put(
                    JSONObject()
                        .put("t", entry.timestampMs)
                        .put("c", entry.code)
                        .put("s", entry.stage)
                        .put("m", entry.message)
                )
            }
            val msg = lastMessage.ifBlank { "alive|pipeline=$lastPipelineClass|bypass=$bypassHooked" }
            val intent = Intent(Constants.ACTION_STATUS_BATCH).apply {
                setPackage(Constants.MODULE_PKG)
                addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                putStatusMetaExtras(this, ctx, lastStage, msg, timestampMs)
                putExtra(Constants.EXTRA_CODE, "PING-01")
                putExtra(Constants.EXTRA_BATCH_LOGS_JSON, arr.toString())
            }
            ctx.sendBroadcast(intent)
        }
    }

    private fun putStatusMetaExtras(
        intent: Intent,
        ctx: Context,
        stage: String,
        message: String,
        timestampMs: Long,
    ) {
        intent.putExtra(Constants.EXTRA_STAGE, stage)
        intent.putExtra(Constants.EXTRA_PROCESS, processName)
        intent.putExtra(Constants.EXTRA_MESSAGE, message)
        intent.putExtra(Constants.EXTRA_TIMESTAMP, timestampMs)
        intent.putExtra(Constants.EXTRA_PIPELINE_CLASS, lastPipelineClass)
        intent.putExtra(Constants.EXTRA_BYPASS_HOOKED, bypassHooked)
        intent.putExtra(Constants.EXTRA_BYPASS_DETAIL, bypassDetail)
        intent.putExtra(Constants.EXTRA_PROTOCOL, HyperOsCompat.protocolVersion(ctx))
        intent.putExtra(Constants.EXTRA_FRAMEWORK, frameworkName)
        intent.putExtra(Constants.EXTRA_API_VERSION, apiVersion)
        intent.putExtra(Constants.EXTRA_OS_NAME, HyperOsCompat.osVersionName())
        intent.putExtra(Constants.EXTRA_ISLAND_SUPPORTED, HyperOsCompat.supportsIsland())
    }

    private fun sendDumpIntent(
        ctx: Context,
        source: String,
        key: String,
        channelId: String,
        dumpText: String,
        timestampMs: Long,
    ) {
        runCatching {
            val intent = Intent(Constants.ACTION_DUMP_REPORT).apply {
                setPackage(Constants.MODULE_PKG)
                addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                putExtra(Constants.EXTRA_DUMP_SOURCE, source)
                putExtra(Constants.EXTRA_DUMP_KEY, key)
                putExtra(Constants.EXTRA_DUMP_CHANNEL, channelId)
                putExtra(Constants.EXTRA_DUMP_TEXT, dumpText)
                putExtra(Constants.EXTRA_TIMESTAMP, timestampMs)
            }
            ctx.sendBroadcast(intent)
        }
    }

    private fun replayBuffers(ctx: Context) {
        val dumpsCopy: List<BufferedDump>
        val logsCopy: List<BufferedLog>
        synchronized(bufferLock) {
            dumpsCopy = recentDumps.toList()
            logsCopy = recentLogs.toList()
        }
        sendBatchIntent(ctx, logsCopy, System.currentTimeMillis())
        for (i in dumpsCopy.indices) {
            val d = dumpsCopy[i]
            sendDumpIntent(ctx, d.source, d.key, d.channelId, d.dumpText, d.timestampMs)
        }
    }

    /** Registers ping responder in Antigravity process to replay buffered dumps/logs. */
    fun registerPingResponder(ctx: Context) {
        registerReceiversInternal(ctx, includeRuntimeState = false, onRuntimeState = {})
    }

    /** Registers ping responder + future L2 runtime-state receiver inside SystemUI. */
    fun registerSystemUiReceivers(
        ctx: Context,
        onRuntimeState: (AgentEvent) -> Unit,
    ) {
        registerReceiversInternal(ctx, includeRuntimeState = true, onRuntimeState = onRuntimeState)
    }

    fun unregister() {
        val receiver = registeredReceiver
        val ctx = registeredContext
        registeredReceiver = null
        registeredContext = null
        responderRegistered = false
        liveUiUntilElapsedMs = 0L
        if (receiver != null && ctx != null) {
            runCatching { ctx.unregisterReceiver(receiver) }
        }
    }

    private fun registerReceiversInternal(
        ctx: Context,
        includeRuntimeState: Boolean,
        onRuntimeState: (AgentEvent) -> Unit,
    ) {
        if (responderRegistered) return
        val appCtx = ctx.applicationContext ?: ctx
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val replyCtx = context ?: appCtx
                when (intent?.action) {
                    Constants.ACTION_REQUEST_STATUS -> {
                        liveUiUntilElapsedMs = SystemClock.elapsedRealtime() + LIVE_UI_WINDOW_MS
                        if (!intent.getBooleanExtra(Constants.EXTRA_SILENT_TOUCH, false)) {
                            replayBuffers(replyCtx)
                        }
                    }
                    Constants.ACTION_RUNTIME_STATE -> if (includeRuntimeState) {
                        val rtKey = intent.getStringExtra(Constants.EXTRA_RT_KEY) ?: return
                        val stageName = intent.getStringExtra(Constants.EXTRA_RT_STAGE) ?: "RUNNING"
                        val stage = runCatching { AgentStage.valueOf(stageName) }.getOrDefault(AgentStage.RUNNING)
                        val title = intent.getStringExtra(Constants.EXTRA_RT_TITLE).orEmpty()
                        val summary = intent.getStringExtra(Constants.EXTRA_RT_SUMMARY).orEmpty()
                        val step = if (intent.hasExtra(Constants.EXTRA_RT_STEP)) {
                            intent.getIntExtra(Constants.EXTRA_RT_STEP, 0)
                        } else null
                        val total = if (intent.hasExtra(Constants.EXTRA_RT_TOTAL)) {
                            intent.getIntExtra(Constants.EXTRA_RT_TOTAL, 0)
                        } else null
                        val startMs = if (intent.hasExtra(Constants.EXTRA_RT_START_MS)) {
                            intent.getLongExtra(Constants.EXTRA_RT_START_MS, 0L)
                        } else null
                        onRuntimeState(
                            AgentEvent(
                                key = rtKey,
                                stage = stage,
                                projectOrTitle = title.ifBlank { "Antigravity" },
                                summary = summary,
                                stepCurrent = step,
                                stepTotal = total,
                                startTimeMs = startMs,
                                source = "l2_runtime",
                            )
                        )
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Constants.ACTION_REQUEST_STATUS)
            if (includeRuntimeState) addAction(Constants.ACTION_RUNTIME_STATE)
        }
        val registered = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appCtx.registerReceiver(receiver, filter)
            }
            true
        }.getOrDefault(false)
        if (registered) {
            responderRegistered = true
            registeredReceiver = receiver
            registeredContext = appCtx
        }
    }

    /** Asks BOTH SystemUI and Antigravity processes to replay their live status, logs, and dumps. */
    fun requestLiveStatus(ctx: Context) {
        sendRequestBroadcast(ctx, Constants.SYSTEMUI_PKG, silentTouch = false)
        sendRequestBroadcast(ctx, Constants.ANTIGRAVITY_PKG, silentTouch = false)
    }

    /** Extends the live-UI streaming lease in hooked processes without triggering a full replay. */
    fun notifyUiActive(ctx: Context) {
        sendRequestBroadcast(ctx, Constants.SYSTEMUI_PKG, silentTouch = true)
        sendRequestBroadcast(ctx, Constants.ANTIGRAVITY_PKG, silentTouch = true)
    }

    private fun sendRequestBroadcast(ctx: Context, targetPkg: String, silentTouch: Boolean) {
        runCatching {
            val intent = Intent(Constants.ACTION_REQUEST_STATUS).apply {
                setPackage(targetPkg)
                addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                if (silentTouch) {
                    putExtra(Constants.EXTRA_SILENT_TOUCH, true)
                }
            }
            ctx.sendBroadcast(intent)
        }
    }
}
