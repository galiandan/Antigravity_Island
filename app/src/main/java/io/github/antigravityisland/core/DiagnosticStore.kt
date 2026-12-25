package io.github.antigravityisland.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class HookStatusSnapshot(
    val systemUiLoaded: Boolean = false,
    val pipelineHit: Boolean = false,
    val pipelineClass: String = "",
    val bypassHooked: Boolean = false,
    val bypassDetail: String = "",
    val antigravityAppHooked: Boolean = false,
    val lastStage: String = "",
    val lastDetail: String = "",
    val lastUpdatedMs: Long = 0L,
    val frameworkName: String = "",
    val apiVersion: Int = 0,
    val osName: String = "",
    val protocol: Int = 0,
    val islandSupported: Boolean = false,
)

data class DiagnosticEntry(
    val timestampMs: Long,
    val code: String,
    val process: String,
    val message: String,
) {
    fun format(): String {
        val fmt = TIME_FORMAT.get() ?: SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        return "[${fmt.format(Date(timestampMs))}][$process][$code] $message"
    }

    companion object {
        private val TIME_FORMAT = ThreadLocal.withInitial {
            SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        }
    }
}

data class DumpEntry(
    val timestampMs: Long,
    val source: String,
    val key: String,
    val channelId: String,
    val body: String,
)

/**
 * Direct-Boot-safe persistent store for live hook status, deduplicated ring-buffer logs,
 * and deduplicated raw Antigravity notification dumps.
 *
 * Disk writes are coalesced onto a single background daemon thread with a 500ms debounce
 * so bursts of broadcasts never serialize JSON on the main thread.
 */
object DiagnosticStore {

    private const val PREFS_NAME = "diagnostics_dps"
    private const val KEY_STATUS_JSON = "status_json"
    private const val KEY_LOGS_JSON = "logs_json"
    private const val KEY_DUMPS_JSON = "dumps_json"
    private const val MAX_LOGS = 120
    private const val MAX_DUMPS = 30
    private const val PERSIST_DEBOUNCE_MS = 500L

    private val _status = MutableStateFlow(HookStatusSnapshot())
    val status: StateFlow<HookStatusSnapshot> = _status.asStateFlow()

    private val _logs = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticEntry>> = _logs.asStateFlow()

    private val _dumps = MutableStateFlow<List<DumpEntry>>(emptyList())
    val dumps: StateFlow<List<DumpEntry>> = _dumps.asStateFlow()

    private val persistExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "ag-island-diag-io").apply { isDaemon = true }
    }
    private val scheduleLock = Any()
    private var pendingFlush: ScheduledFuture<*>? = null
    private val dirtyStatus = AtomicBoolean(false)
    private val dirtyLogs = AtomicBoolean(false)
    private val dirtyDumps = AtomicBoolean(false)

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val dpsCtx = context.createDeviceProtectedStorageContext()
            val sp = dpsCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            loadFromPrefs(sp)
        }
    }

    fun recordStatus(
        stage: String,
        process: String,
        code: String,
        message: String,
        timestampMs: Long,
        pipelineClass: String = "",
        bypassHooked: Boolean? = null,
        bypassDetail: String = "",
        isReplay: Boolean = false,
        protocol: Int = 0,
        framework: String = "",
        apiVersion: Int = 0,
        osName: String = "",
        islandSupported: Boolean? = null,
    ) {
        updateStatusSnapshot(
            stage = stage,
            process = process,
            message = message,
            timestampMs = timestampMs,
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
        if (code != "PING-01") {
            appendLog(DiagnosticEntry(timestampMs, code, process.substringAfterLast('.'), message))
        }
        markDirtyAndSchedule(status = true)
    }

    fun recordStatusBatch(
        stage: String,
        process: String,
        message: String,
        timestampMs: Long,
        pipelineClass: String = "",
        bypassHooked: Boolean? = null,
        bypassDetail: String = "",
        protocol: Int = 0,
        framework: String = "",
        apiVersion: Int = 0,
        osName: String = "",
        islandSupported: Boolean? = null,
        logs: List<DiagnosticEntry>,
    ) {
        updateStatusSnapshot(
            stage = stage,
            process = process,
            message = message,
            timestampMs = timestampMs,
            pipelineClass = pipelineClass,
            bypassHooked = bypassHooked,
            bypassDetail = bypassDetail,
            isReplay = false,
            protocol = protocol,
            framework = framework,
            apiVersion = apiVersion,
            osName = osName,
            islandSupported = islandSupported,
        )
        val mergedLogs = mergeLogsBatch(logs)
        markDirtyAndSchedule(status = true, logs = mergedLogs)
    }

    private fun updateStatusSnapshot(
        stage: String,
        process: String,
        message: String,
        timestampMs: Long,
        pipelineClass: String,
        bypassHooked: Boolean?,
        bypassDetail: String,
        isReplay: Boolean,
        protocol: Int,
        framework: String,
        apiVersion: Int,
        osName: String,
        islandSupported: Boolean?,
    ) {
        val prev = _status.value
        val isSysUi = process.contains(Constants.SYSTEMUI_PKG)
        val isAgApp = process.contains(Constants.ANTIGRAVITY_PKG)
        val shouldUpdateLatest = !isReplay || timestampMs >= prev.lastUpdatedMs
        val updated = prev.copy(
            systemUiLoaded = prev.systemUiLoaded || isSysUi,
            pipelineHit = prev.pipelineHit || stage == Constants.STAGE_HOOK_OK,
            pipelineClass = pipelineClass.ifBlank { prev.pipelineClass },
            bypassHooked = (bypassHooked == true) || prev.bypassHooked || stage == Constants.STAGE_BYPASS_OK,
            bypassDetail = if (bypassDetail.length >= prev.bypassDetail.length && bypassDetail.isNotBlank()) {
                bypassDetail
            } else {
                prev.bypassDetail
            },
            antigravityAppHooked = prev.antigravityAppHooked || stage == Constants.STAGE_APP_LOADED || isAgApp,
            lastStage = if (shouldUpdateLatest) stage.ifBlank { prev.lastStage } else prev.lastStage,
            lastDetail = if (shouldUpdateLatest) message.ifBlank { prev.lastDetail } else prev.lastDetail,
            lastUpdatedMs = maxOf(prev.lastUpdatedMs, timestampMs),
            frameworkName = framework.ifBlank { prev.frameworkName },
            apiVersion = if (apiVersion > 0) apiVersion else prev.apiVersion,
            osName = osName.ifBlank { prev.osName },
            protocol = if (protocol > 0) protocol else prev.protocol,
            islandSupported = islandSupported ?: prev.islandSupported,
        )
        _status.value = updated
    }

    @Synchronized
    fun recordDump(entry: DumpEntry) {
        val current = _dumps.value
        val isUpdatableRecon = entry.key.startsWith("recon:")
        val existingMatch = current.firstOrNull { it.source == entry.source && it.key == entry.key }
        val alreadyExists = current.any {
            (it.timestampMs == entry.timestampMs && it.source == entry.source && it.key == entry.key) ||
                (it.source == entry.source && it.key == entry.key && it.body == entry.body)
        }
        if (alreadyExists) return

        val filtered = if (isUpdatableRecon) {
            current.filterNot { it.source == entry.source && it.key == entry.key }
        } else {
            current
        }
        val next = (listOf(entry) + filtered)
            .sortedByDescending { it.timestampMs }
            .take(MAX_DUMPS)
        _dumps.value = next
        var logsChanged = false
        if (!isUpdatableRecon || existingMatch == null) {
            logsChanged = mergeLogsBatch(
                listOf(
                    DiagnosticEntry(
                        entry.timestampMs,
                        "DUMP-01",
                        entry.source,
                        "channel=${entry.channelId.ifBlank { "<null>" }} key=${entry.key}",
                    )
                )
            )
        }
        markDirtyAndSchedule(logs = logsChanged, dumps = true)
    }

    fun appendLocalLog(code: String, message: String) {
        appendLog(DiagnosticEntry(System.currentTimeMillis(), code, "App", message))
    }

    fun clearAll() {
        _logs.value = emptyList()
        _dumps.value = emptyList()
        dirtyLogs.set(false)
        dirtyDumps.set(false)
        prefs?.edit()?.remove(KEY_LOGS_JSON)?.remove(KEY_DUMPS_JSON)?.apply()
    }

    fun clearDumps() {
        _dumps.value = emptyList()
        dirtyDumps.set(false)
        prefs?.edit()?.remove(KEY_DUMPS_JSON)?.apply()
    }

    fun clearLogs() {
        _logs.value = emptyList()
        dirtyLogs.set(false)
        prefs?.edit()?.remove(KEY_LOGS_JSON)?.apply()
    }

    private fun appendLog(entry: DiagnosticEntry) {
        if (mergeLogsBatch(listOf(entry))) {
            markDirtyAndSchedule(logs = true)
        }
    }

    @Synchronized
    private fun mergeLogsBatch(incoming: List<DiagnosticEntry>): Boolean {
        if (incoming.isEmpty()) return false
        val current = _logs.value
        val existingKeys = HashSet<DiagnosticEntry>(current.size + incoming.size)
        existingKeys.addAll(current)
        var addedAny = false
        val combined = ArrayList<DiagnosticEntry>(current.size + incoming.size)
        for (i in incoming.indices) {
            val e = incoming[i]
            if (e.code != "PING-01" && existingKeys.add(e)) {
                combined.add(e)
                addedAny = true
            }
        }
        if (!addedAny) return false
        combined.addAll(current)
        _logs.value = combined.sortedByDescending { it.timestampMs }.take(MAX_LOGS)
        return true
    }

    private fun markDirtyAndSchedule(
        status: Boolean = false,
        logs: Boolean = false,
        dumps: Boolean = false,
    ) {
        if (status) dirtyStatus.set(true)
        if (logs) dirtyLogs.set(true)
        if (dumps) dirtyDumps.set(true)
        if (!dirtyStatus.get() && !dirtyLogs.get() && !dirtyDumps.get()) return
        if (prefs == null) return
        synchronized(scheduleLock) {
            pendingFlush?.cancel(false)
            pendingFlush = persistExecutor.schedule(::flushDirty, PERSIST_DEBOUNCE_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun flushDirty() {
        val sp = prefs ?: return
        val writeStatus = dirtyStatus.getAndSet(false)
        val writeLogs = dirtyLogs.getAndSet(false)
        val writeDumps = dirtyDumps.getAndSet(false)
        if (!writeStatus && !writeLogs && !writeDumps) return

        runCatching {
            val editor = sp.edit()
            if (writeStatus) {
                editor.putString(KEY_STATUS_JSON, encodeStatus(_status.value))
            }
            if (writeLogs) {
                editor.putString(KEY_LOGS_JSON, encodeLogs(_logs.value))
            }
            if (writeDumps) {
                editor.putString(KEY_DUMPS_JSON, encodeDumps(_dumps.value))
            }
            editor.apply()
        }
    }

    private fun loadFromPrefs(sp: SharedPreferences) {
        sp.getString(KEY_STATUS_JSON, null)?.let { raw ->
            runCatching {
                val o = JSONObject(raw)
                _status.value = HookStatusSnapshot(
                    systemUiLoaded = o.optBoolean("systemUiLoaded"),
                    pipelineHit = o.optBoolean("pipelineHit"),
                    pipelineClass = o.optString("pipelineClass"),
                    bypassHooked = o.optBoolean("bypassHooked"),
                    bypassDetail = o.optString("bypassDetail"),
                    antigravityAppHooked = o.optBoolean("antigravityAppHooked"),
                    lastStage = o.optString("lastStage"),
                    lastDetail = o.optString("lastDetail"),
                    lastUpdatedMs = o.optLong("lastUpdatedMs"),
                    frameworkName = o.optString("frameworkName"),
                    apiVersion = o.optInt("apiVersion"),
                    osName = o.optString("osName"),
                    protocol = o.optInt("protocol"),
                    islandSupported = o.optBoolean("islandSupported"),
                )
            }
        }
        sp.getString(KEY_LOGS_JSON, null)?.let { raw ->
            runCatching {
                val arr = JSONArray(raw)
                val list = ArrayList<DiagnosticEntry>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val code = o.optString("c")
                    if (code != "PING-01") {
                        list += DiagnosticEntry(
                            timestampMs = o.optLong("t"),
                            code = code,
                            process = o.optString("p"),
                            message = o.optString("m"),
                        )
                    }
                }
                _logs.value = list.sortedByDescending { it.timestampMs }
            }
        }
        sp.getString(KEY_DUMPS_JSON, null)?.let { raw ->
            runCatching {
                val arr = JSONArray(raw)
                val list = ArrayList<DumpEntry>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list += DumpEntry(
                        timestampMs = o.optLong("t"),
                        source = o.optString("s"),
                        key = o.optString("k"),
                        channelId = o.optString("ch"),
                        body = o.optString("b"),
                    )
                }
                _dumps.value = list.sortedByDescending { it.timestampMs }
            }
        }
    }

    private fun encodeStatus(s: HookStatusSnapshot): String = JSONObject()
        .put("systemUiLoaded", s.systemUiLoaded)
        .put("pipelineHit", s.pipelineHit)
        .put("pipelineClass", s.pipelineClass)
        .put("bypassHooked", s.bypassHooked)
        .put("bypassDetail", s.bypassDetail)
        .put("antigravityAppHooked", s.antigravityAppHooked)
        .put("lastStage", s.lastStage)
        .put("lastDetail", s.lastDetail)
        .put("lastUpdatedMs", s.lastUpdatedMs)
        .put("frameworkName", s.frameworkName)
        .put("apiVersion", s.apiVersion)
        .put("osName", s.osName)
        .put("protocol", s.protocol)
        .put("islandSupported", s.islandSupported)
        .toString()

    private fun encodeLogs(list: List<DiagnosticEntry>): String {
        val arr = JSONArray()
        for (i in list.indices) {
            val e = list[i]
            arr.put(JSONObject().put("t", e.timestampMs).put("c", e.code).put("p", e.process).put("m", e.message))
        }
        return arr.toString()
    }

    private fun encodeDumps(list: List<DumpEntry>): String {
        val arr = JSONArray()
        for (i in list.indices) {
            val e = list[i]
            arr.put(
                JSONObject()
                    .put("t", e.timestampMs)
                    .put("s", e.source)
                    .put("k", e.key)
                    .put("ch", e.channelId)
                    .put("b", e.body)
            )
        }
        return arr.toString()
    }
}
