package com.antigravity.otgtoolkit.tools

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.antigravity.otgtoolkit.core.AppPrefs
import com.antigravity.otgtoolkit.core.CommandResult
import com.antigravity.otgtoolkit.core.RootExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class AdbFastbootManager(
    private val context: Context,
    private val rootExecutor: RootExecutor,
    private val prefs: AppPrefs
) {
    val adbBinaryPath: String
        get() = File(context.applicationInfo.nativeLibraryDir, "libadb.so").absolutePath

    val fastbootBinaryPath: String
        get() = File(context.applicationInfo.nativeLibraryDir, "libfastboot.so").absolutePath

    val adbHomeDir: File
        get() = File(context.filesDir, "adb_home").apply { mkdirs() }

    val stagingDir: File
        get() = File(context.cacheDir, "staging").apply { mkdirs() }

    fun areBinariesAvailable(): Pair<Boolean, Boolean> {
        val adbFile = File(adbBinaryPath)
        val fbFile = File(fastbootBinaryPath)
        return (adbFile.exists() && adbFile.canExecute()) to (fbFile.exists() && fbFile.canExecute())
    }

    private fun baseEnv(): Map<String, String> = mapOf(
        "HOME" to adbHomeDir.absolutePath,
        "ANDROID_ADB_HOME" to adbHomeDir.absolutePath,
        "TMPDIR" to context.cacheDir.absolutePath,
        "ADB_LIBUSB" to "1"
    )

    suspend fun runAdb(
        args: String,
        onLine: ((String) -> Unit)? = null
    ): CommandResult {
        val cmd = "${RootExecutor.shellQuote(adbBinaryPath)} $args"
        return rootExecutor.runScript(
            script = cmd,
            asRoot = prefs.useRootForAdbFastboot,
            env = baseEnv(),
            onLine = onLine
        )
    }

    suspend fun runFastboot(
        args: String,
        onLine: ((String) -> Unit)? = null
    ): CommandResult {
        val cmd = "${RootExecutor.shellQuote(fastbootBinaryPath)} $args"
        return rootExecutor.runScript(
            script = cmd,
            asRoot = prefs.useRootForAdbFastboot,
            env = baseEnv(),
            onLine = onLine
        )
    }

    fun buildInteractiveAdbShellCommand(): String {
        return "export HOME=${RootExecutor.shellQuote(adbHomeDir.absolutePath)} " +
            "TMPDIR=${RootExecutor.shellQuote(context.cacheDir.absolutePath)} " +
            "ADB_LIBUSB=1; " +
            "${RootExecutor.shellQuote(adbBinaryPath)} shell"
    }

    suspend fun stageUriToFile(uri: Uri, fallbackName: String): File = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: fallbackName
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dest = File(stagingDir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output, bufferSize = 65536)
            }
        } ?: throw IllegalStateException("Dosya okunamadı: $uri")
        dest
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }
}
