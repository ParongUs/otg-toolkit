package com.antigravity.otgtoolkit.tools

import android.content.Context
import android.net.Uri
import com.antigravity.otgtoolkit.core.RootExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class TargetRootStatus(
    val mode: String, // "ADB", "Fastboot", "Bağlı değil"
    val model: String,
    val androidVersion: String,
    val bootloaderLocked: String,
    val activeSlot: String,
    val recommendedPartition: String,
    val installedManagers: List<String>,
    val summary: String
)

/**
 * Authorized Android root & custom-boot workflow manager using official
 * Magisk / KernelSU APKs, ADB sideload, and Fastboot image flashing.
 */
class AndroidRootManager(
    private val context: Context,
    private val adbFastboot: AdbFastbootManager
) {

    suspend fun probeTargetStatus(): TargetRootStatus = withContext(Dispatchers.IO) {
        val adbState = adbFastboot.runAdb("get-state")
        if (adbState.exitCode == 0 && adbState.output.trim().lines().lastOrNull()?.trim() == "device") {
            val script = """
                echo "model=$(getprop ro.product.model)"
                echo "rel=$(getprop ro.build.version.release)"
                echo "first_api=$(getprop ro.product.first_api_level)"
                echo "slot=$(getprop ro.boot.slot_suffix)"
                echo "locked=$(getprop ro.boot.flash.locked)"
                echo "vboot=$(getprop ro.boot.verifiedbootstate)"
                echo "dyn=$(getprop ro.boot.dynamic_partitions)"
                echo "pkg_magisk=$(pm path com.topjohnwu.magisk >/dev/null 2>&1 && echo 1 || echo 0)"
                echo "pkg_ksu=$(pm path me.weishu.kernelsu >/dev/null 2>&1 && echo 1 || echo 0)"
                echo "pkg_apatch=$(pm path me.bmax.apatch >/dev/null 2>&1 && echo 1 || echo 0)"
            """.trimIndent()
            val res = adbFastboot.runAdb("shell '${script.replace("'", "'\"'\"'")}'")
            return@withContext parseAdbRootStatus(res.output)
        }

        val fbDevices = adbFastboot.runFastboot("devices")
        val hasFb = fbDevices.output.lines().any { it.contains("fastboot") }
        if (hasFb) {
            val product = adbFastboot.runFastboot("getvar product").output
            val slot = adbFastboot.runFastboot("getvar current-slot").output
            val unlocked = adbFastboot.runFastboot("getvar unlocked").output
            val hasInitBoot = adbFastboot.runFastboot("getvar partition-size:init_boot_a").output +
                adbFastboot.runFastboot("getvar partition-size:init_boot").output
            return@withContext parseFastbootRootStatus(product, slot, unlocked, hasInitBoot)
        }

        TargetRootStatus(
            mode = "Bağlı değil",
            model = "-",
            androidVersion = "-",
            bootloaderLocked = "-",
            activeSlot = "-",
            recommendedPartition = "boot / init_boot",
            installedManagers = emptyList(),
            summary = "Yetkili ADB veya Fastboot cihazı bulunamadı.\n" +
                "• Normal mod için USB Hata Ayıklama'yı açıp izin verin.\n" +
                "• İmaj flashlamak için cihazı Bootloader / Fastboot moduna alın."
        )
    }

    suspend fun downloadAndInstallApk(
        url: String,
        fileName: String,
        onLine: (String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val outDir = File(context.cacheDir, "root_apks").apply { mkdirs() }
        val outFile = File(outDir, fileName)
        onLine("İndiriliyor: $fileName ...")
        try {
            downloadFileFollowRedirects(url, outFile) { pct ->
                if (pct % 20 == 0) onLine("İndirme: %$pct")
            }
            onLine("İndirme tamamlandı (${outFile.length() / 1024} KB). ADB ile kuruluyor...")
            val res = adbFastboot.runAdb("install -r ${RootExecutor.shellQuote(outFile.absolutePath)}", onLine = onLine)
            res.exitCode
        } catch (e: Exception) {
            onLine("İndirme/kurulum hatası: ${e.message}")
            -1
        } finally {
            if (outFile.exists()) outFile.delete()
        }
    }

    suspend fun installLocalApk(uri: Uri, onLine: (String) -> Unit): Int {
        return try {
            onLine("APK hazırlanıyor...")
            val file = adbFastboot.stageUriToFile(uri, "manager.apk")
            val res = adbFastboot.runAdb("install -r ${RootExecutor.shellQuote(file.absolutePath)}", onLine = onLine)
            res.exitCode
        } catch (e: Exception) {
            onLine("Hata: ${e.message}")
            -1
        }
    }

    suspend fun sideloadZip(uri: Uri, onLine: (String) -> Unit): Int {
        return try {
            onLine("ZIP paketi hazırlanıyor...")
            val file = adbFastboot.stageUriToFile(uri, "package.zip")
            val res = adbFastboot.runAdb("sideload ${RootExecutor.shellQuote(file.absolutePath)}", onLine = onLine)
            res.exitCode
        } catch (e: Exception) {
            onLine("Hata: ${e.message}")
            -1
        }
    }

    suspend fun bootImageTemp(uri: Uri, onLine: (String) -> Unit): Int {
        return try {
            onLine("İmaj hazırlanıyor (geçici başlatma)...")
            val file = adbFastboot.stageUriToFile(uri, "boot.img")
            val res = adbFastboot.runFastboot("boot ${RootExecutor.shellQuote(file.absolutePath)}", onLine = onLine)
            res.exitCode
        } catch (e: Exception) {
            onLine("Hata: ${e.message}")
            -1
        }
    }

    suspend fun flashPartition(
        partition: String,
        uri: Uri,
        disableVbmetaVerification: Boolean = false,
        onLine: (String) -> Unit
    ): Int {
        return try {
            onLine("İmaj hazırlanıyor ($partition)...")
            val file = adbFastboot.stageUriToFile(uri, "$partition.img")
            val flags = if (partition == "vbmeta" && disableVbmetaVerification) {
                "--disable-verity --disable-verification "
            } else {
                ""
            }
            val cmd = "flash $flags$partition ${RootExecutor.shellQuote(file.absolutePath)}"
            onLine("$ fastboot $cmd")
            val res = adbFastboot.runFastboot(cmd, onLine = onLine)
            res.exitCode
        } catch (e: Exception) {
            onLine("Hata: ${e.message}")
            -1
        }
    }

    suspend fun rebootViaAdbOrFastboot(mode: String, onLine: (String) -> Unit): Int {
        val state = adbFastboot.runAdb("get-state")
        if (state.exitCode == 0 && state.output.contains("device")) {
            val args = if (mode.isBlank()) "reboot" else "reboot $mode"
            return adbFastboot.runAdb(args, onLine = onLine).exitCode
        }
        val fb = adbFastboot.runFastboot("devices")
        if (fb.output.contains("fastboot")) {
            val args = if (mode.isBlank() || mode == "download") "reboot" else "reboot $mode"
            return adbFastboot.runFastboot(args, onLine = onLine).exitCode
        }
        onLine("Bağlı ADB veya Fastboot cihazı bulunamadı.")
        return 1
    }

    private fun downloadFileFollowRedirects(
        initialUrl: String,
        dest: File,
        onProgressPct: (Int) -> Unit
    ) {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "OTGToolkit/2.4")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: error("Yönlendirme adresi boş")
                conn.disconnect()
                currentUrl = loc
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                error("HTTP $code")
            }
            val total = conn.contentLengthLong
            var downloaded = 0L
            var lastReported = -1
            conn.inputStream.use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(16384)
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0) {
                            val pct = ((downloaded * 100) / total).toInt()
                            if (pct != lastReported) {
                                lastReported = pct
                                onProgressPct(pct)
                            }
                        }
                    }
                }
            }
            conn.disconnect()
            return
        }
        error("Çok fazla yönlendirme")
    }

    companion object {
        const val MAGISK_APK_URL = "https://github.com/topjohnwu/Magisk/releases/download/v31.1/Magisk-v31.1.apk"
        const val MAGISK_APK_NAME = "Magisk-v31.1.apk"

        const val KERNELSU_APK_URL = "https://github.com/tiann/KernelSU/releases/download/v3.3.2/KernelSU_v3.3.2_32767-release.apk"
        const val KERNELSU_APK_NAME = "KernelSU_v3.3.2_32767-release.apk"

        fun parseAdbRootStatus(raw: String): TargetRootStatus {
            val map = mutableMapOf<String, String>()
            for (line in raw.lines()) {
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
                }
            }
            val model = map["model"].orEmpty().ifBlank { "-" }
            val rel = map["rel"].orEmpty().ifBlank { "-" }
            val firstApi = map["first_api"]?.toIntOrNull() ?: 0
            val slot = map["slot"].orEmpty().removePrefix("_").ifBlank { "Tek slot" }
            val locked = when (map["locked"]) {
                "1" -> "Kilitli"
                "0" -> "Açık"
                else -> when (map["vboot"]) {
                    "orange" -> "Açık"
                    "green" -> "Kilitli"
                    else -> map["vboot"]?.ifBlank { "-" } ?: "-"
                }
            }
            val recommended = if (firstApi >= 33) "init_boot" else "boot"
            val managers = buildList {
                if (map["pkg_magisk"] == "1") add("Magisk")
                if (map["pkg_ksu"] == "1") add("KernelSU")
                if (map["pkg_apatch"] == "1") add("APatch")
            }
            val managerText = if (managers.isEmpty()) "Kurulu değil" else managers.joinToString(", ")

            val summary = buildString {
                appendLine("Bağlantı : ADB (Android $rel)")
                appendLine("Model    : $model")
                appendLine("Kilit    : $locked | Slot: $slot")
                appendLine("Önerilen : $recommended.img (API $firstApi)")
                append("Yönetici : $managerText")
            }
            return TargetRootStatus(
                mode = "ADB",
                model = model,
                androidVersion = rel,
                bootloaderLocked = locked,
                activeSlot = slot,
                recommendedPartition = recommended,
                installedManagers = managers,
                summary = summary
            )
        }

        fun parseFastbootRootStatus(
            productRaw: String,
            slotRaw: String,
            unlockedRaw: String,
            initBootRaw: String
        ): TargetRootStatus {
            fun extractVar(raw: String, key: String): String {
                val regex = Regex("$key:\\s*(\\S+)", RegexOption.IGNORE_CASE)
                return regex.find(raw)?.groupValues?.get(1)?.trim() ?: "-"
            }
            val product = extractVar(productRaw, "product")
            val slot = extractVar(slotRaw, "current-slot")
            val unlocked = when (extractVar(unlockedRaw, "unlocked").lowercase()) {
                "yes", "true", "1" -> "Açık"
                "no", "false", "0" -> "Kilitli"
                else -> "-"
            }
            val hasInitBoot = initBootRaw.contains("0x", ignoreCase = true) &&
                !initBootRaw.contains("partition-size:init_boot: 0x0")
            val recommended = if (hasInitBoot) "init_boot" else "boot"

            val summary = buildString {
                appendLine("Bağlantı : Fastboot / Bootloader")
                appendLine("Ürün     : $product")
                appendLine("Kilit    : $unlocked | Slot: $slot")
                append("Önerilen : $recommended.img")
            }
            return TargetRootStatus(
                mode = "Fastboot",
                model = product,
                androidVersion = "-",
                bootloaderLocked = unlocked,
                activeSlot = slot,
                recommendedPartition = recommended,
                installedManagers = emptyList(),
                summary = summary
            )
        }
    }
}
