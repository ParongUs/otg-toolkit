package com.antigravity.otgtoolkit.tools

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SamsungDeviceInfo(
    val manufacturer: String,
    val model: String,
    val productName: String,
    val deviceCode: String,
    val serial: String,
    val androidVersion: String,
    val sdkInt: String,
    val oneUiVersion: String,
    val securityPatch: String,
    val pdaVersion: String,
    val cpVersion: String,
    val cscVersion: String,
    val salesCode: String,
    val countryCode: String,
    val bootloader: String,
    val cpuAbi: String,
    val warrantyBit: String,
    val verifiedBoot: String,
    val batteryLevel: Int,
    val batteryTempC: Double,
    val batteryVoltageMv: Int,
    val batteryHealth: String,
    val batteryStatus: String,
    val batteryCycles: String,
    val storageUsedGb: Double,
    val storageTotalGb: Double,
    val storageUsedPercent: Int,
    val rawSummary: String
)

enum class PackageFilter(val label: String, val pmFlag: String) {
    USER("Kullanıcı", "-3"),
    SYSTEM("Sistem", "-s"),
    DISABLED("Devre Dışı", "-d"),
    ALL("Tümü", "")
}

/**
 * Authorized ADB-based Samsung device inspection, diagnostics, power/mode control,
 * and standard Android package management.
 */
class SamsungToolsManager(
    private val context: Context,
    private val adbFastboot: AdbFastbootManager
) {

    suspend fun readDeviceInfo(): Result<SamsungDeviceInfo> = withContext(Dispatchers.IO) {
        val stateRes = adbFastboot.runAdb("get-state")
        if (stateRes.exitCode != 0 || !stateRes.output.contains("device")) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Yetkili ADB cihazı bulunamadı.\n" +
                        "USB Hata Ayıklama'yı açıp cihaz ekranındaki izni onaylayın.\n" +
                        "Çıktı: ${stateRes.output.trim()}"
                )
            )
        }

        val infoScript = """
            echo "__PROPS_START__"
            for k in \
                ro.product.manufacturer \
                ro.product.model \
                ro.product.marketname \
                ro.product.device \
                ro.serialno \
                ro.build.version.release \
                ro.build.version.sdk \
                ro.build.version.oneui \
                ro.build.version.security_patch \
                ro.build.PDA \
                ro.build.display.id \
                gsm.version.baseband \
                ril.official_cscver \
                ro.csc.sales_code \
                ro.csc.country_code \
                ro.bootloader \
                ro.product.cpu.abi \
                ro.boot.warranty_bit \
                ro.boot.verifiedbootstate; do
                echo "${'$'}k=$(getprop ${'$'}k 2>/dev/null)"
            done
            echo "__BATTERY_START__"
            dumpsys battery 2>/dev/null || true
            echo "__CYCLE_START__"
            cat /sys/class/power_supply/battery/battery_cycle 2>/dev/null || cat /sys/class/power_supply/battery/cycle_count 2>/dev/null || echo ""
            echo "__DF_START__"
            df -k /data 2>/dev/null | tail -n 1 || true
        """.trimIndent()

        val res = adbFastboot.runAdb("shell '${infoScript.replace("'", "'\"'\"'")}'")
        if (res.exitCode != 0 && !res.output.contains("__PROPS_START__")) {
            return@withContext Result.failure(IllegalStateException("Cihaz bilgisi okunamadı: ${res.output.trim()}"))
        }

        Result.success(parseSamsungInfoOutput(res.output))
    }

    suspend fun rebootToMode(mode: String, onLine: (String) -> Unit): Int {
        val args = if (mode.isBlank()) "reboot" else "reboot $mode"
        val res = adbFastboot.runAdb(args, onLine = onLine)
        return res.exitCode
    }

    suspend fun listPackages(filter: PackageFilter, query: String = ""): Result<List<String>> = withContext(Dispatchers.IO) {
        val args = buildString {
            append("shell pm list packages")
            if (filter.pmFlag.isNotEmpty()) {
                append(' ').append(filter.pmFlag)
            }
        }
        val res = adbFastboot.runAdb(args)
        if (res.exitCode != 0 && !res.output.contains("package:")) {
            return@withContext Result.failure(IllegalStateException(res.output.trim().ifEmpty { "Paket listesi alınamadı." }))
        }
        val q = query.trim().lowercase(Locale.ROOT)
        val pkgs = res.output.lines()
            .mapNotNull { line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("package:")) trimmed.removePrefix("package:").trim() else null
            }
            .filter { q.isEmpty() || it.lowercase(Locale.ROOT).contains(q) }
            .sorted()
        Result.success(pkgs)
    }

    suspend fun disablePackage(packageName: String, onLine: (String) -> Unit): Int {
        val safe = sanitizePackageName(packageName)
        return adbFastboot.runAdb("shell pm disable-user --user 0 $safe", onLine = onLine).exitCode
    }

    suspend fun enablePackage(packageName: String, onLine: (String) -> Unit): Int {
        val safe = sanitizePackageName(packageName)
        return adbFastboot.runAdb("shell pm enable $safe", onLine = onLine).exitCode
    }

    suspend fun uninstallPackageForUser(packageName: String, onLine: (String) -> Unit): Int {
        val safe = sanitizePackageName(packageName)
        return adbFastboot.runAdb("shell pm uninstall -k --user 0 $safe", onLine = onLine).exitCode
    }

    suspend fun clearPackageData(packageName: String, onLine: (String) -> Unit): Int {
        val safe = sanitizePackageName(packageName)
        return adbFastboot.runAdb("shell pm clear $safe", onLine = onLine).exitCode
    }

    suspend fun inspectPackageDetails(packageName: String): String {
        val safe = sanitizePackageName(packageName)
        val cmd = "shell 'dumpsys package $safe | grep -E \"versionName|versionCode|firstInstallTime|lastUpdateTime|codePath|enabled=\" | head -n 14'"
        return adbFastboot.runAdb(cmd).output.trim()
    }

    suspend fun captureScreenshot(onLine: (String) -> Unit): Result<File> = withContext(Dispatchers.IO) {
        val outDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            "OTGToolkit"
        ).apply { mkdirs() }
        val fallbackDir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "OTGToolkit").apply { mkdirs() }
        val targetDir = if (outDir.canWrite()) outDir else fallbackDir
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(targetDir, "samsung_$ts.png")

        onLine("Cihazdan ekran görüntüsü alınıyor...")
        val remoteTmp = "/data/local/tmp/otg_screen.png"
        val cap = adbFastboot.runAdb("shell screencap -p $remoteTmp", onLine = onLine)
        if (cap.exitCode != 0) {
            return@withContext Result.failure(IllegalStateException("screencap hatası: ${cap.output.trim()}"))
        }
        val pull = adbFastboot.runAdb("pull $remoteTmp \"${outFile.absolutePath}\"", onLine = onLine)
        adbFastboot.runAdb("shell rm -f $remoteTmp")
        if (pull.exitCode != 0 || !outFile.exists()) {
            return@withContext Result.failure(IllegalStateException("Ekran görüntüsü indirilemedi: ${pull.output.trim()}"))
        }
        Result.success(outFile)
    }

    suspend fun runHardwareDiagnostics(onLine: (String) -> Unit): String {
        val diagCmd = """
            echo "=== EKRAN & YOĞUNLUK ==="
            wm size 2>/dev/null || true
            wm density 2>/dev/null || true
            echo ""
            echo "=== BELLEK (RAM) ==="
            grep -E "MemTotal|MemAvailable|SwapTotal" /proc/meminfo 2>/dev/null || true
            echo ""
            echo "=== İŞLEMCİ ==="
            grep -E "Hardware|model name|Processor" /proc/cpuinfo 2>/dev/null | head -n 4 || true
            echo "Çekirdek sayısı: $(nproc 2>/dev/null || echo '?')"
            echo ""
            echo "=== AĞ & IP ==="
            ip -brief addr show 2>/dev/null | grep -v "DOWN" | head -n 8 || true
            echo ""
            echo "=== DEPOLAMA ==="
            df -h /data /system 2>/dev/null || true
        """.trimIndent()
        val res = adbFastboot.runAdb("shell '${diagCmd.replace("'", "'\"'\"'")}'", onLine = onLine)
        return res.output
    }

    companion object {
        fun sanitizePackageName(pkg: String): String {
            return pkg.trim().replace(Regex("[^a-zA-Z0-9._-]"), "")
        }

        fun formatOneUiVersion(raw: String): String {
            val num = raw.trim().toIntOrNull() ?: return raw.trim().ifEmpty { "-" }
            // Samsung encodes One UI 6.1 as 60100, 5.1.1 as 50101, 4.1 as 40100
            val major = num / 10000
            val minor = (num % 10000) / 100
            val patch = num % 100
            return if (patch > 0) "One UI $major.$minor.$patch" else "One UI $major.$minor"
        }

        fun parseSamsungInfoOutput(raw: String): SamsungDeviceInfo {
            val props = mutableMapOf<String, String>()
            val batteryLines = mutableListOf<String>()
            var cycleLine = ""
            var dfLine = ""

            var section = ""
            for (line in raw.lines()) {
                val trimmed = line.trim()
                when (trimmed) {
                    "__PROPS_START__" -> section = "PROPS"
                    "__BATTERY_START__" -> section = "BAT"
                    "__CYCLE_START__" -> section = "CYCLE"
                    "__DF_START__" -> section = "DF"
                    else -> when (section) {
                        "PROPS" -> {
                            val idx = trimmed.indexOf('=')
                            if (idx > 0) {
                                props[trimmed.substring(0, idx)] = trimmed.substring(idx + 1).trim()
                            }
                        }
                        "BAT" -> if (trimmed.isNotEmpty()) batteryLines.add(trimmed)
                        "CYCLE" -> if (trimmed.isNotEmpty() && cycleLine.isEmpty()) cycleLine = trimmed
                        "DF" -> if (trimmed.isNotEmpty()) dfLine = trimmed
                    }
                }
            }

            fun p(key: String, fallback: String = "-"): String = props[key]?.takeIf { it.isNotBlank() } ?: fallback

            var batLevel = -1
            var batTempRaw = 0
            var batVoltage = 0
            var batHealthCode = -1
            var batStatusCode = -1

            for (bl in batteryLines) {
                val parts = bl.split(":", limit = 2)
                if (parts.size != 2) continue
                val k = parts[0].trim().lowercase(Locale.ROOT)
                val v = parts[1].trim()
                when (k) {
                    "level" -> batLevel = v.toIntOrNull() ?: batLevel
                    "temperature" -> batTempRaw = v.toIntOrNull() ?: batTempRaw
                    "voltage" -> batVoltage = v.toIntOrNull() ?: batVoltage
                    "health" -> batHealthCode = v.toIntOrNull() ?: batHealthCode
                    "status" -> batStatusCode = v.toIntOrNull() ?: batStatusCode
                }
            }

            val batHealth = when (batHealthCode) {
                2 -> "İyi (Good)"
                3 -> "Aşırı Isınma"
                4 -> "Ölü / Zayıf"
                5 -> "Aşırı Voltaj"
                7 -> "Soğuk"
                else -> "Bilinmiyor"
            }

            val batStatus = when (batStatusCode) {
                2 -> "Şarj Oluyor"
                3 -> "Deşarj"
                4 -> "Şarj Olmuyor"
                5 -> "Dolu"
                else -> "-"
            }

            var usedGb = 0.0
            var totalGb = 0.0
            var usedPct = 0
            val dfCols = dfLine.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (dfCols.size >= 5) {
                val totalKb = dfCols[1].toLongOrNull() ?: 0L
                val usedKb = dfCols[2].toLongOrNull() ?: 0L
                totalGb = totalKb / (1024.0 * 1024.0)
                usedGb = usedKb / (1024.0 * 1024.0)
                usedPct = dfCols[4].removeSuffix("%").toIntOrNull()
                    ?: if (totalKb > 0) ((usedKb * 100) / totalKb).toInt() else 0
            }

            val oneUi = formatOneUiVersion(props["ro.build.version.oneui"].orEmpty())
            val pda = p("ro.build.PDA", p("ro.build.display.id"))
            val sales = p("ro.csc.sales_code")
            val country = p("ro.csc.country_code")
            val cscVer = p("ril.official_cscver")
            val warranty = when (props["ro.boot.warranty_bit"]?.trim()) {
                "0" -> "0x0 (Resmi)"
                "1" -> "0x1 (Tetiklenmiş)"
                else -> props["ro.boot.warranty_bit"]?.ifBlank { "-" } ?: "-"
            }

            val summary = buildString {
                appendLine("Üretici / Model : ${p("ro.product.manufacturer")} ${p("ro.product.model")} (${p("ro.product.device")})")
                appendLine("Android / OneUI : Android ${p("ro.build.version.release")} (SDK ${p("ro.build.version.sdk")}) • $oneUi")
                appendLine("Güvenlik Yaması : ${p("ro.build.version.security_patch")}")
                appendLine("PDA / AP        : $pda")
                appendLine("CP / Modem      : ${p("gsm.version.baseband")}")
                appendLine("CSC / Bölge     : $sales / $country ($cscVer)")
                appendLine("Bootloader      : ${p("ro.bootloader")}")
                appendLine("Seri No         : ${p("ro.serialno")}")
                appendLine("Knox Durumu     : $warranty | Verified Boot: ${p("ro.boot.verifiedbootstate")}")
                if (batLevel >= 0) {
                    val tempFormatted = String.format(Locale.US, "%.1f", batTempRaw / 10.0)
                    appendLine("Pil             : %$batLevel • $batStatus • $batHealth • ${tempFormatted}°C • ${batVoltage}mV")
                }
                if (totalGb > 0.0) {
                    val usedStr = String.format(Locale.US, "%.1f", usedGb)
                    val totalStr = String.format(Locale.US, "%.1f", totalGb)
                    appendLine("Depolama (/data): $usedStr GB / $totalStr GB (%$usedPct)")
                }
            }

            return SamsungDeviceInfo(
                manufacturer = p("ro.product.manufacturer"),
                model = p("ro.product.model"),
                productName = p("ro.product.marketname", p("ro.product.model")),
                deviceCode = p("ro.product.device"),
                serial = p("ro.serialno"),
                androidVersion = p("ro.build.version.release"),
                sdkInt = p("ro.build.version.sdk"),
                oneUiVersion = oneUi,
                securityPatch = p("ro.build.version.security_patch"),
                pdaVersion = pda,
                cpVersion = p("gsm.version.baseband"),
                cscVersion = cscVer,
                salesCode = sales,
                countryCode = country,
                bootloader = p("ro.bootloader"),
                cpuAbi = p("ro.product.cpu.abi"),
                warrantyBit = warranty,
                verifiedBoot = p("ro.boot.verifiedbootstate"),
                batteryLevel = batLevel.coerceIn(0, 100),
                batteryTempC = batTempRaw / 10.0,
                batteryVoltageMv = batVoltage,
                batteryHealth = batHealth,
                batteryStatus = batStatus,
                batteryCycles = cycleLine.ifBlank { "-" },
                storageUsedGb = usedGb,
                storageTotalGb = totalGb,
                storageUsedPercent = usedPct.coerceIn(0, 100),
                rawSummary = summary.trim()
            )
        }
    }
}
