package io.github.antigravityisland.core

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Root shell helper for requesting/checking root and restarting SystemUI or Antigravity.
 * All blocking execution helpers MUST be called off the main thread (e.g. Dispatchers.IO).
 */
object RootShell {

    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z0-9._]+$")

    val SU_CANDIDATES = listOf(
        "su",
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su",
    )

    data class ExecResult(
        val success: Boolean,
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val suBinary: String?,
    )

    fun isRootIdOutput(output: String): Boolean = output.contains("uid=0")

    fun buildRestartSystemUiCommand(): String =
        "PIDS=\$(pidof com.android.systemui 2>/dev/null); if [ -n \"\$PIDS\" ]; then kill -9 \$PIDS; else killall com.android.systemui 2>/dev/null || pkill -f '^com\\.android\\.systemui\$'; fi"

    fun buildForceStopCommand(packageName: String): String {
        require(PACKAGE_NAME_REGEX.matches(packageName)) {
            "Invalid package name: $packageName"
        }
        return "am force-stop $packageName"
    }

    fun runAsRoot(command: String, timeoutSec: Long = 25L): ExecResult {
        var lastError = ""
        for (candidate in SU_CANDIDATES) {
            if (candidate.startsWith("/") && !File(candidate).exists()) continue
            try {
                val process = ProcessBuilder(candidate, "-c", command).start()
                val stdoutBuf = StringBuilder()
                val stderrBuf = StringBuilder()
                val outThread = Thread {
                    runCatching {
                        process.inputStream.bufferedReader().use { reader ->
                            stdoutBuf.append(reader.readText())
                        }
                    }
                }
                val errThread = Thread {
                    runCatching {
                        process.errorStream.bufferedReader().use { reader ->
                            stderrBuf.append(reader.readText())
                        }
                    }
                }
                outThread.start()
                errThread.start()

                val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    outThread.join(500)
                    errThread.join(500)
                    return ExecResult(
                        success = false,
                        exitCode = -1,
                        stdout = stdoutBuf.toString().trim(),
                        stderr = "执行超时 (${timeoutSec}s)",
                        suBinary = candidate,
                    )
                }

                outThread.join(1_000)
                errThread.join(1_000)
                val code = process.exitValue()
                return ExecResult(
                    success = code == 0,
                    exitCode = code,
                    stdout = stdoutBuf.toString().trim(),
                    stderr = stderrBuf.toString().trim(),
                    suBinary = candidate,
                )
            } catch (e: IOException) {
                lastError = e.message.orEmpty()
            } catch (t: Throwable) {
                return ExecResult(
                    success = false,
                    exitCode = -1,
                    stdout = "",
                    stderr = t.message.orEmpty().ifBlank { t.javaClass.simpleName },
                    suBinary = candidate,
                )
            }
        }
        return ExecResult(
            success = false,
            exitCode = -1,
            stdout = "",
            stderr = lastError.ifBlank { "未找到可用的 su" },
            suBinary = null,
        )
    }

    fun requestOrCheckRoot(): ExecResult {
        val result = runAsRoot("id", timeoutSec = 25L)
        return result.copy(success = result.exitCode == 0 && isRootIdOutput(result.stdout))
    }

    fun restartSystemUi(): ExecResult =
        runAsRoot(buildRestartSystemUiCommand(), timeoutSec = 25L)

    fun forceStopAntigravity(): ExecResult =
        runAsRoot(buildForceStopCommand(Constants.ANTIGRAVITY_PKG), timeoutSec = 25L)
}
