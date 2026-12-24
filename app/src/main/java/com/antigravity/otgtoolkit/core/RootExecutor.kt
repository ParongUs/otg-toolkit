package com.antigravity.otgtoolkit.core

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class RootStatus(
    val hasRoot: Boolean,
    val rootBinary: String,
    val usesStdinMode: Boolean,
    val idOutput: String,
    val selinuxMode: String,
    val usbBusAccessible: Boolean,
    val chrootBinary: String,
    val deviceAbi: String
)

data class CommandResult(
    val exitCode: Int,
    val output: String
)

class RootExecutor(private val context: Context, private val prefs: AppPrefs) {

    @Volatile
    var detectedRootBinary: String = "su"
        private set

    @Volatile
    var detectedUsesStdin: Boolean = false
        private set

    @Volatile
    var detectedChrootCmd: String = "chroot"
        private set

    private val defaultCandidates = listOf(
        "su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/vendor/bin/su",
        "/su/bin/su",
        "/data/local/tmp/su",
        "/data/local/tmp/mtk-su"
    )

    suspend fun probeRootStatus(): RootStatus = withContext(Dispatchers.IO) {
        val custom = prefs.customRootCommand
        val candidates = if (custom.isNotEmpty()) {
            listOf(custom) + defaultCandidates.filterNot { it == custom }
        } else {
            defaultCandidates
        }

        var foundBin = ""
        var stdinMode = false
        var idOut = ""

        for (candidate in candidates) {
            if (candidate.startsWith("/") && !File(candidate).exists()) continue

            val dashC = tryExecRaw(listOf(candidate, "-c", "id"), timeoutSec = 4)
            if (dashC.output.contains("uid=0")) {
                foundBin = candidate
                stdinMode = false
                idOut = dashC.output.trim()
                break
            }

            // Fallback for temp-root binaries (e.g. mtk-su) that read commands from stdin
            val viaStdin = tryExecStdin(listOf(candidate), "id\nexit\n", timeoutSec = 4)
            if (viaStdin.output.contains("uid=0")) {
                foundBin = candidate
                stdinMode = true
                idOut = viaStdin.output.trim()
                break
            }
        }

        val hasRoot = foundBin.isNotEmpty()
        if (hasRoot) {
            detectedRootBinary = foundBin
            detectedUsesStdin = stdinMode
        }

        val selinux = if (hasRoot) {
            runScript("getenforce 2>/dev/null || echo Unknown", asRoot = true).output.trim()
                .ifEmpty { "Unknown" }
        } else {
            tryExecRaw(listOf("getenforce"), 2).output.trim().ifEmpty { "Unknown" }
        }

        val usbAccessible = if (hasRoot) {
            val res = runScript(
                "if [ -d /dev/bus/usb ]; then ls /dev/bus/usb 2>/dev/null | head -n 1; echo OK; else echo NO; fi",
                asRoot = true
            )
            res.output.contains("OK")
        } else {
            File("/dev/bus/usb").exists()
        }

        val chrootCmd = if (hasRoot) {
            val res = runScript(
                """
                if command -v chroot >/dev/null 2>&1; then
                    echo "chroot"
                elif [ -x /system/bin/chroot ]; then
                    echo "/system/bin/chroot"
                elif command -v toybox >/dev/null 2>&1 && toybox chroot --help >/dev/null 2>&1; then
                    echo "toybox chroot"
                elif command -v busybox >/dev/null 2>&1; then
                    echo "busybox chroot"
                else
                    echo "chroot"
                fi
                """.trimIndent(),
                asRoot = true
            ).output.lines().lastOrNull { it.isNotBlank() }?.trim().orEmpty()
            res.ifEmpty { "chroot" }
        } else {
            "chroot"
        }
        detectedChrootCmd = chrootCmd

        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"

        RootStatus(
            hasRoot = hasRoot,
            rootBinary = if (hasRoot) foundBin else (custom.ifEmpty { "su" }),
            usesStdinMode = stdinMode,
            idOutput = idOut.ifEmpty { "Root algılanmadı (temp root aktif değil veya su yolu farklı)" },
            selinuxMode = selinux,
            usbBusAccessible = usbAccessible,
            chrootBinary = chrootCmd,
            deviceAbi = abi
        )
    }

    suspend fun setSelinuxPermissive(): CommandResult {
        return runScript("setenforce 0 && getenforce", asRoot = true)
    }

    suspend fun runScript(
        script: String,
        asRoot: Boolean = true,
        env: Map<String, String> = emptyMap(),
        onLine: ((String) -> Unit)? = null
    ): CommandResult = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        var process: Process? = null
        try {
            val fullScript = buildString {
                for ((k, v) in env) {
                    append("export ").append(k).append("=").append(shellQuote(v)).append("\n")
                }
                append(script)
            }

            val pb = buildProcessBuilder(asRoot)
            pb.redirectErrorStream(true)
            process = pb.start()

            process.outputStream.bufferedWriter().use { writer ->
                writer.write(fullScript)
                writer.newLine()
                writer.write("exit $?\n")
                writer.flush()
            }

            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null && isActive) {
                    val l = line ?: continue
                    sb.append(l).append('\n')
                    onLine?.invoke(l)
                }
            }

            val exitCode = process.waitFor()
            CommandResult(exitCode, sb.toString())
        } catch (e: Exception) {
            val msg = "Hata: ${e.message}"
            onLine?.invoke(msg)
            sb.append(msg).append('\n')
            CommandResult(-1, sb.toString())
        } finally {
            try {
                process?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    fun startInteractiveShell(asRoot: Boolean = true, initialCommand: String? = null): Process {
        val pb = buildProcessBuilder(asRoot)
        pb.redirectErrorStream(true)
        val process = pb.start()
        if (!initialCommand.isNullOrBlank()) {
            process.outputStream.write((initialCommand + "\n").toByteArray())
            process.outputStream.flush()
        }
        return process
    }

    private fun buildProcessBuilder(asRoot: Boolean): ProcessBuilder {
        val cmdParts = if (asRoot) {
            val rootBin = prefs.customRootCommand.ifEmpty { detectedRootBinary }
            splitCommand(rootBin)
        } else {
            listOf("/system/bin/sh")
        }
        val pb = ProcessBuilder(cmdParts)
        pb.directory(context.filesDir)
        return pb
    }

    private fun tryExecRaw(cmd: List<String>, timeoutSec: Long): CommandResult {
        var proc: Process? = null
        return try {
            proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return CommandResult(-1, "")
            }
            val out = proc.inputStream.bufferedReader().readText()
            CommandResult(proc.exitValue(), out)
        } catch (_: Exception) {
            CommandResult(-1, "")
        } finally {
            try {
                proc?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun tryExecStdin(cmd: List<String>, stdinPayload: String, timeoutSec: Long): CommandResult {
        var proc: Process? = null
        return try {
            proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            proc.outputStream.bufferedWriter().use {
                it.write(stdinPayload)
                it.flush()
            }
            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return CommandResult(-1, "")
            }
            val out = proc.inputStream.bufferedReader().readText()
            CommandResult(proc.exitValue(), out)
        } catch (_: Exception) {
            CommandResult(-1, "")
        } finally {
            try {
                proc?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        fun shellQuote(value: String): String {
            return "'" + value.replace("'", "'\"'\"'") + "'"
        }

        fun splitCommand(cmd: String): List<String> {
            return cmd.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                .ifEmpty { listOf("su") }
        }
    }
}
