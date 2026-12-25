package io.github.antigravityisland.core

object Constants {
    const val MODULE_PKG = "io.github.antigravityisland"
    const val ANTIGRAVITY_PKG = "com.google.android.apps.antigravity"
    const val SYSTEMUI_PKG = "com.android.systemui"
    const val PREFS_GROUP = "config"
    const val LOG_TAG = "AntigravityIsland"

    // IPC actions (primitive/String extras only — no custom Parcelables)
    const val ACTION_STATUS_REPORT = "io.github.antigravityisland.ACTION_STATUS_REPORT"
    const val ACTION_STATUS_BATCH = "io.github.antigravityisland.ACTION_STATUS_BATCH"
    const val ACTION_DUMP_REPORT = "io.github.antigravityisland.ACTION_DUMP_REPORT"
    const val ACTION_REQUEST_STATUS = "io.github.antigravityisland.ACTION_REQUEST_STATUS"
    const val ACTION_RUNTIME_STATE = "io.github.antigravityisland.ACTION_RUNTIME_STATE"

    // Status report extras
    const val EXTRA_STAGE = "stage"
    const val EXTRA_PROCESS = "process"
    const val EXTRA_CODE = "code"
    const val EXTRA_MESSAGE = "message"
    const val EXTRA_TIMESTAMP = "timestamp"
    const val EXTRA_DETAIL = "detail"
    const val EXTRA_PIPELINE_CLASS = "pipeline_class"
    const val EXTRA_BYPASS_HOOKED = "bypass_hooked"
    const val EXTRA_BYPASS_DETAIL = "bypass_detail"
    const val EXTRA_REPLAY = "is_replay"
    const val EXTRA_BATCH_LOGS_JSON = "batch_logs_json"
    const val EXTRA_SILENT_TOUCH = "silent_touch"
    const val EXTRA_PROTOCOL = "protocol"
    const val EXTRA_FRAMEWORK = "framework"
    const val EXTRA_API_VERSION = "api_version"
    const val EXTRA_OS_NAME = "os_name"
    const val EXTRA_ISLAND_SUPPORTED = "island_supported"

    // Raw dump extras
    const val EXTRA_DUMP_SOURCE = "dump_source"
    const val EXTRA_DUMP_KEY = "dump_key"
    const val EXTRA_DUMP_CHANNEL = "dump_channel"
    const val EXTRA_DUMP_TEXT = "dump_text"

    // Self-test notification extras
    const val EXTRA_SELF_TEST_FLAG = "ag_island_self_test"
    const val EXTRA_SELF_TEST_KIND = "ag_island_self_test_kind"
    const val EXTRA_SELF_TEST_STEP = "ag_island_self_test_step"
    const val EXTRA_SELF_TEST_TOTAL = "ag_island_self_test_total"
    const val EXTRA_SELF_TEST_TITLE = "ag_island_self_test_title"
    const val EXTRA_SELF_TEST_SUMMARY = "ag_island_self_test_summary"
    const val EXTRA_SELF_TEST_REDACTED = "ag_island_self_test_redacted"
    const val SELF_TEST_CHANNEL_ID = "antigravity_island_selftest"

    // Island ownership & native HyperOS effect extra keys
    const val EXTRA_OWNER_KEY = "ag_island.owner"
    const val OWNER_VALUE = "io.github.antigravityisland"
    const val EXTRA_GLOW_COLOR = "ag_island.glow_color"
    const val EXTRA_MIUI_EFFECT_SRC = "miui.effect.src"
    const val EXTRA_MIUI_BIG_ISLAND_EFFECT_SRC = "miui.bigIsland.effect.src"
    const val EFFECT_OUTER_GLOW = "outer_glow"

    // Legacy synthetic live-run notification identifiers (cleaned up once on startup)
    const val LEGACY_LIVE_RUN_CHANNEL_ID = "antigravity_island_live_run"
    const val LEGACY_LIVE_RUN_TAG = "antigravity_island_live_run"
    const val LEGACY_LIVE_RUN_NOTIFICATION_ID = 9201

    // Future L2 runtime state extras
    const val EXTRA_RT_KEY = "rt_key"
    const val EXTRA_RT_STAGE = "rt_stage"
    const val EXTRA_RT_TITLE = "rt_title"
    const val EXTRA_RT_SUMMARY = "rt_summary"
    const val EXTRA_RT_STEP = "rt_step"
    const val EXTRA_RT_TOTAL = "rt_total"
    const val EXTRA_RT_START_MS = "rt_start_ms"

    // Diagnostic stage identifiers
    const val STAGE_LOADED = "LOADED"
    const val STAGE_HOOK_OK = "HOOK_OK"
    const val STAGE_HOOK_MISS = "HOOK_MISS"
    const val STAGE_BYPASS_OK = "BYPASS_OK"
    const val STAGE_INJECT = "INJECT"
    const val STAGE_SELF_TEST = "SELF_TEST"
    const val STAGE_APP_LOADED = "APP_LOADED"
}
