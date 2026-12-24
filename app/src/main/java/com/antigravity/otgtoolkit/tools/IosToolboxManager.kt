package com.antigravity.otgtoolkit.tools

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.antigravity.otgtoolkit.core.RootExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class IosDeviceReport(
    val deviceName: String,
    val productType: String,
    val friendlyModel: String,
    val iosVersion: String,
    val buildVersion: String,
    val serialNumber: String,
    val udid: String,
    val ecidHex: String,
    val modelNumber: String,
    val regionInfo: String,
    val hardwareModel: String,
    val cpuArch: String,
    val activationState: String,
    val wifiAddress: String,
    val bluetoothAddress: String,
    val batteryChargePercent: Int,
    val isCharging: Boolean,
    val batteryCycleCount: Int,
    val batteryDesignMah: Int,
    val batteryMaxMah: Int,
    val batteryHealthPercent: Int,
    val batteryTempC: Double,
    val batteryVoltageMv: Int,
    val storageUsedGb: Double,
    val storageTotalGb: Double,
    val storageUsedPercent: Int,
    val rawSummary: String
)

data class IosInstalledApp(
    val bundleId: String,
    val version: String,
    val displayName: String
)

/**
 * Native iOS Device Management & Diagnostics engine backed by bundled libimobiledevice ARM64
 * binaries (ideviceinfo, idevicediagnostics, idevicepair, ideviceinstaller, idevicebackup2,
 * ideviceenterrecovery, idevicesyslog, irecovery) running inside the Ubuntu ARM64 chroot.
 */
class IosToolboxManager(
    private val context: Context,
    private val legacyIosKit: LegacyIosKitManager
) {

    suspend fun readDeviceReport(): Result<IosDeviceReport> = withContext(Dispatchers.IO) {
        val state = legacyIosKit.inspectState()
        if (!state.rootfsExtracted) {
            return@withContext Result.failure(
                IllegalStateException("Ubuntu ARM64 Chroot kurulu değil. Önce 'Legacy iOS Kit' sekmesinden '1. Ortamı Kur' butonuna basın.")
            )
        }

        val probeCmd = """
            echo "__INFO_START__"
            ideviceinfo 2>&1 || true
            echo "__BAT_START__"
            ideviceinfo -q com.apple.mobile.battery 2>/dev/null || true
            echo "__DISK_START__"
            ideviceinfo -q com.apple.disk_usage 2>/dev/null || true
            echo "__IOREG_START__"
            idevicediagnostics ioregentry AppleSmartBattery 2>/dev/null || true
        """.trimIndent()

        val res = legacyIosKit.runLikTool(probeCmd, ensureUsbmuxd = true)
        if (!res.output.contains("ProductType:") && !res.output.contains("UniqueDeviceID:")) {
            val hint = when {
                res.output.contains("ERROR: Lockdown") || res.output.contains("trust") || res.output.contains("Password") ->
                    "iOS cihazı kilitli veya 'Bu Bilgisayara Güven' onayı verilmemiş. Ekran kilidini açıp 'Eşleştir (Pair)' butonuna basın."
                res.output.contains("No device found") ->
                    "Normal modda bağlı iOS cihazı bulunamadı.\n• OTG kablosunu ve usbmuxd durumunu kontrol edin.\n• Cihaz Recovery/DFU modundaysa 'Recovery/DFU Sorgula' butonunu kullanın."
                else ->
                    "iOS cihazı okunamadı:\n${res.output.take(400).trim()}"
            }
            return@withContext Result.failure(IllegalStateException(hint))
        }

        Result.success(parseIosReportOutput(res.output))
    }

    suspend fun runTool(cmd: String, ensureUsbmuxd: Boolean = true, onLine: (String) -> Unit): Int {
        val res = legacyIosKit.runLikTool(cmd, ensureUsbmuxd = ensureUsbmuxd, onLine = onLine)
        return res.exitCode
    }

    suspend fun enterRecovery(onLine: (String) -> Unit): Int {
        val cmd =
            "UDID=\$(ideviceinfo -k UniqueDeviceID 2>/dev/null | head -n 1); " +
                "if [ -z \"\$UDID\" ]; then echo 'Normal modda iOS cihaz bulunamadı.'; exit 1; fi; " +
                "echo \"UDID: \$UDID -> Recovery moduna geçiriliyor...\"; " +
                "ideviceenterrecovery \"\$UDID\""
        return runTool(cmd, ensureUsbmuxd = true, onLine = onLine)
    }

    suspend fun listInstalledApps(includeSystem: Boolean): Result<List<IosInstalledApp>> = withContext(Dispatchers.IO) {
        val flag = if (includeSystem) "-l -o list_all" else "-l -o list_user"
        val res = legacyIosKit.runLikTool("ideviceinstaller $flag 2>&1", ensureUsbmuxd = true)
        if (res.exitCode != 0 && !res.output.contains(",")) {
            return@withContext Result.failure(IllegalStateException(res.output.trim().ifEmpty { "Uygulama listesi alınamadı." }))
        }
        Result.success(parseInstalledApps(res.output))
    }

    suspend fun installIpaFromUri(uri: Uri, onLine: (String) -> Unit): Int = withContext(Dispatchers.IO) {
        onLine("IPA dosyası hazırlanıyor...")
        val stagingDir = File(context.cacheDir, "ios_staging").apply { mkdirs() }
        val displayName = queryDisplayName(uri) ?: "app.ipa"
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val stagedFile = File(stagingDir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(stagedFile).use { output ->
                input.copyTo(output, bufferSize = 65536)
            }
        } ?: throw IllegalStateException("IPA dosyası okunamadı.")

        // Copy into chroot /tmp so ideviceinstaller can read it cleanly
        val chrootTmpDest = File(legacyIosKit.rootfsDir, "tmp/$safeName")
        val copyRes = legacyIosKit.runLikTool("true", ensureUsbmuxd = false) // ensures mount
        if (copyRes.exitCode != 0) {
            onLine("Chroot bağlanamadı.")
            return@withContext copyRes.exitCode
        }
        stagedFile.copyTo(chrootTmpDest, overwrite = true)
        stagedFile.delete()
        onLine("IPA kurulumu başlıyor: $safeName")
        val res = legacyIosKit.runLikTool(
            "ideviceinstaller -i ${RootExecutor.shellQuote("/tmp/$safeName")}; RC=\$?; rm -f ${RootExecutor.shellQuote("/tmp/$safeName")}; exit \$RC",
            ensureUsbmuxd = true,
            onLine = onLine
        )
        res.exitCode
    }

    suspend fun uninstallApp(bundleId: String, onLine: (String) -> Unit): Int {
        val safe = bundleId.trim().replace(Regex("[^a-zA-Z0-9._-]"), "")
        return runTool("ideviceinstaller -U ${RootExecutor.shellQuote(safe)}", ensureUsbmuxd = true, onLine = onLine)
    }

    suspend fun createBackup(onLine: (String) -> Unit): Int {
        val cmd = """
            set -e
            mkdir -p /mnt/sdcard/OTGToolkit/iOS_Backups
            echo "Yedekleme hedefi: /sdcard/OTGToolkit/iOS_Backups"
            idevicebackup2 backup --full /mnt/sdcard/OTGToolkit/iOS_Backups
        """.trimIndent()
        return runTool(cmd, ensureUsbmuxd = true, onLine = onLine)
    }

    suspend fun inspectBackupInfo(onLine: (String) -> Unit): Int {
        val cmd = """
            if [ ! -d /mnt/sdcard/OTGToolkit/iOS_Backups ]; then
                echo "Henüz /sdcard/OTGToolkit/iOS_Backups dizininde yedek bulunamadı."
                exit 0
            fi
            ls -la /mnt/sdcard/OTGToolkit/iOS_Backups
            idevicebackup2 info /mnt/sdcard/OTGToolkit/iOS_Backups 2>&1 || true
        """.trimIndent()
        return runTool(cmd, ensureUsbmuxd = true, onLine = onLine)
    }

    suspend fun captureScreenshot(onLine: (String) -> Unit): Int {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val target = "/mnt/sdcard/Pictures/OTGToolkit/ios_$ts.png"
        val cmd = """
            set -e
            mkdir -p /mnt/sdcard/Pictures/OTGToolkit
            if ! command -v idevicescreenshot >/dev/null 2>&1; then
                echo "idevicescreenshot paketi kuruluyor (libimobiledevice-utils)..."
                DEBIAN_FRONTEND=noninteractive apt-get update -y && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends libimobiledevice-utils
            fi
            idevicescreenshot ${RootExecutor.shellQuote(target)}
            echo "✅ Ekran görüntüsü kaydedildi: /sdcard/Pictures/OTGToolkit/ios_$ts.png"
        """.trimIndent()
        return runTool(cmd, ensureUsbmuxd = true, onLine = onLine)
    }

    suspend fun pullCrashReports(onLine: (String) -> Unit): Int {
        val cmd = """
            set -e
            mkdir -p /mnt/sdcard/OTGToolkit/iOS_CrashLogs
            if ! command -v idevicecrashreport >/dev/null 2>&1; then
                echo "idevicecrashreport paketi kuruluyor (libimobiledevice-utils)..."
                DEBIAN_FRONTEND=noninteractive apt-get update -y && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends libimobiledevice-utils
            fi
            idevicecrashreport -e /mnt/sdcard/OTGToolkit/iOS_CrashLogs
            echo "✅ Crash günlükleri /sdcard/OTGToolkit/iOS_CrashLogs klasörüne aktarıldı."
        """.trimIndent()
        return runTool(cmd, ensureUsbmuxd = true, onLine = onLine)
    }

    fun buildLiveSyslogCommand(): String {
        return legacyIosKit.buildInteractiveToolCommand("idevicesyslog", ensureUsbmuxd = true)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private val APPLE_MODEL_MAP = mapOf(
            "iPhone4,1" to "iPhone 4S",
            "iPhone5,1" to "iPhone 5", "iPhone5,2" to "iPhone 5",
            "iPhone5,3" to "iPhone 5c", "iPhone5,4" to "iPhone 5c",
            "iPhone6,1" to "iPhone 5s", "iPhone6,2" to "iPhone 5s",
            "iPhone7,1" to "iPhone 6 Plus", "iPhone7,2" to "iPhone 6",
            "iPhone8,1" to "iPhone 6s", "iPhone8,2" to "iPhone 6s Plus", "iPhone8,4" to "iPhone SE (1. Nesil)",
            "iPhone9,1" to "iPhone 7", "iPhone9,3" to "iPhone 7",
            "iPhone9,2" to "iPhone 7 Plus", "iPhone9,4" to "iPhone 7 Plus",
            "iPhone10,1" to "iPhone 8", "iPhone10,4" to "iPhone 8",
            "iPhone10,2" to "iPhone 8 Plus", "iPhone10,5" to "iPhone 8 Plus",
            "iPhone10,3" to "iPhone X", "iPhone10,6" to "iPhone X",
            "iPhone11,2" to "iPhone XS", "iPhone11,4" to "iPhone XS Max", "iPhone11,6" to "iPhone XS Max", "iPhone11,8" to "iPhone XR",
            "iPhone12,1" to "iPhone 11", "iPhone12,3" to "iPhone 11 Pro", "iPhone12,5" to "iPhone 11 Pro Max", "iPhone12,8" to "iPhone SE (2. Nesil)",
            "iPhone13,1" to "iPhone 12 mini", "iPhone13,2" to "iPhone 12", "iPhone13,3" to "iPhone 12 Pro", "iPhone13,4" to "iPhone 12 Pro Max",
            "iPhone14,2" to "iPhone 13 Pro", "iPhone14,3" to "iPhone 13 Pro Max", "iPhone14,4" to "iPhone 13 mini", "iPhone14,5" to "iPhone 13", "iPhone14,6" to "iPhone SE (3. Nesil)",
            "iPhone14,7" to "iPhone 14", "iPhone14,8" to "iPhone 14 Plus",
            "iPhone15,2" to "iPhone 14 Pro", "iPhone15,3" to "iPhone 14 Pro Max",
            "iPhone15,4" to "iPhone 15", "iPhone15,5" to "iPhone 15 Plus",
            "iPhone16,1" to "iPhone 15 Pro", "iPhone16,2" to "iPhone 15 Pro Max",
            "iPhone17,1" to "iPhone 16 Pro", "iPhone17,2" to "iPhone 16 Pro Max", "iPhone17,3" to "iPhone 16", "iPhone17,4" to "iPhone 16 Plus"
        )

        fun friendlyModelName(productType: String): String {
            return APPLE_MODEL_MAP[productType] ?: productType.ifBlank { "Apple Cihazı" }
        }

        fun parseIosReportOutput(raw: String): IosDeviceReport {
            val info = mutableMapOf<String, String>()
            val bat = mutableMapOf<String, String>()
            val disk = mutableMapOf<String, String>()
            val ioregXml = StringBuilder()

            var section = ""
            for (line in raw.lines()) {
                val t = line.trim()
                when (t) {
                    "__INFO_START__" -> section = "INFO"
                    "__BAT_START__" -> section = "BAT"
                    "__DISK_START__" -> section = "DISK"
                    "__IOREG_START__" -> section = "IOREG"
                    else -> when (section) {
                        "INFO", "BAT", "DISK" -> {
                            val idx = t.indexOf(':')
                            if (idx > 0) {
                                val k = t.substring(0, idx).trim()
                                val v = t.substring(idx + 1).trim()
                                when (section) {
                                    "INFO" -> info.putIfAbsent(k, v)
                                    "BAT" -> bat[k] = v
                                    "DISK" -> disk[k] = v
                                }
                            }
                        }
                        "IOREG" -> ioregXml.append(line).append('\n')
                    }
                }
            }

            fun getInfo(key: String, fallback: String = "-"): String =
                info[key]?.takeIf { it.isNotBlank() } ?: fallback

            val productType = getInfo("ProductType", "")
            val friendly = friendlyModelName(productType)
            val ecidDec = info["UniqueChipID"]?.toLongOrNull()
            val ecidHex = if (ecidDec != null) "0x%X".format(ecidDec) else getInfo("UniqueChipID")

            // Parse AppleSmartBattery plist XML values (from idevicediagnostics ioregentry AppleSmartBattery)
            val xml = ioregXml.toString()
            fun extractPlistInt(key: String): Int {
                val regex = Regex("<key>${Regex.escape(key)}</key>\\s*<integer>(-?\\d+)</integer>")
                return regex.find(xml)?.groupValues?.get(1)?.toIntOrNull() ?: -1
            }

            val cycleCount = extractPlistInt("CycleCount")
            val designCap = extractPlistInt("DesignCapacity")
            val nominalCap = extractPlistInt("NominalChargeCapacity").takeIf { it > 0 }
                ?: extractPlistInt("AppleRawMaxCapacity").takeIf { it > 0 }
                ?: extractPlistInt("MaxCapacity").takeIf { it > 100 }
                ?: -1
            val rawTemp = extractPlistInt("Temperature")
            val voltageMv = extractPlistInt("Voltage")

            val healthPct = if (designCap > 0 && nominalCap > 0) {
                ((nominalCap * 100.0) / designCap).toInt().coerceIn(1, 100)
            } else {
                -1
            }
            val tempC = if (rawTemp > 0) rawTemp / 100.0 else 0.0

            val chargePct = bat["BatteryCurrentCapacity"]?.toIntOrNull()
                ?: extractPlistInt("CurrentCapacity").takeIf { it in 0..100 }
                ?: 0
            val isCharging = bat["BatteryIsCharging"].equals("true", ignoreCase = true)

            val totalBytes = disk["TotalDiskCapacity"]?.toLongOrNull() ?: 0L
            val dataTotal = disk["TotalDataCapacity"]?.toLongOrNull() ?: totalBytes
            val dataAvail = disk["TotalDataAvailable"]?.toLongOrNull() ?: 0L
            val usedBytes = (dataTotal - dataAvail).coerceAtLeast(0L)
            val gbDiv = 1_000_000_000.0
            val totalGb = totalBytes / gbDiv
            val usedGb = usedBytes / gbDiv
            val usedPct = if (dataTotal > 0L) ((usedBytes * 100) / dataTotal).toInt().coerceIn(0, 100) else 0

            val summary = buildString {
                appendLine("Cihaz Adı      : ${getInfo("DeviceName")} ($friendly / $productType)")
                appendLine("iOS Sürümü     : iOS ${getInfo("ProductVersion")} (${getInfo("BuildVersion")})")
                appendLine("Seri Numarası  : ${getInfo("SerialNumber")}")
                appendLine("UDID           : ${getInfo("UniqueDeviceID")}")
                appendLine("ECID           : $ecidHex")
                appendLine("Model / Bölge  : ${getInfo("ModelNumber")} • ${getInfo("RegionInfo")}")
                appendLine("Donanım / CPU  : ${getInfo("HardwareModel")} • ${getInfo("CPUArchitecture")}")
                appendLine("Aktivasyon     : ${getInfo("ActivationState")}")
                appendLine("Wi-Fi / BT MAC : ${getInfo("WiFiAddress")} / ${getInfo("BluetoothAddress")}")
                if (cycleCount >= 0 || healthPct > 0) {
                    appendLine(
                        "Pil Raporu     : Şarj %$chargePct | Sağlık ${if (healthPct > 0) "%$healthPct" else "-"} | Döngü ${if (cycleCount >= 0) cycleCount else "-"} | ${if (nominalCap > 0) "${nominalCap}/${designCap} mAh" else "-"}"
                    )
                }
                if (totalGb > 0.0) {
                    appendLine("Depolama       : %.1f GB / %.1f GB (%%%d)".format(usedGb, totalGb, usedPct))
                }
            }

            return IosDeviceReport(
                deviceName = getInfo("DeviceName", friendly),
                productType = productType.ifBlank { "-" },
                friendlyModel = friendly,
                iosVersion = getInfo("ProductVersion"),
                buildVersion = getInfo("BuildVersion"),
                serialNumber = getInfo("SerialNumber"),
                udid = getInfo("UniqueDeviceID"),
                ecidHex = ecidHex,
                modelNumber = getInfo("ModelNumber"),
                regionInfo = getInfo("RegionInfo"),
                hardwareModel = getInfo("HardwareModel"),
                cpuArch = getInfo("CPUArchitecture"),
                activationState = getInfo("ActivationState"),
                wifiAddress = getInfo("WiFiAddress"),
                bluetoothAddress = getInfo("BluetoothAddress"),
                batteryChargePercent = chargePct.coerceIn(0, 100),
                isCharging = isCharging,
                batteryCycleCount = cycleCount,
                batteryDesignMah = designCap,
                batteryMaxMah = nominalCap,
                batteryHealthPercent = healthPct,
                batteryTempC = tempC,
                batteryVoltageMv = voltageMv,
                storageUsedGb = usedGb,
                storageTotalGb = totalGb,
                storageUsedPercent = usedPct,
                rawSummary = summary.trim()
            )
        }

        fun parseInstalledApps(raw: String): List<IosInstalledApp> {
            val out = mutableListOf<IosInstalledApp>()
            for (line in raw.lines()) {
                val t = line.trim()
                if (t.isEmpty() || t.startsWith("CFBundleIdentifier") || t.startsWith("Total:")) continue
                // Format: com.example.app, "1.2.3", "Example App"  OR  com.example.app - Example App 1.2.3
                val commaParts = t.split(",")
                if (commaParts.size >= 3) {
                    val bid = commaParts[0].trim().trim('"')
                    val ver = commaParts[1].trim().trim('"')
                    val name = commaParts.drop(2).joinToString(",").trim().trim('"')
                    if (bid.contains(".")) {
                        out.add(IosInstalledApp(bid, ver, name.ifEmpty { bid }))
                    }
                } else if (t.contains(" - ")) {
                    val parts = t.split(" - ", limit = 2)
                    val bid = parts[0].trim()
                    if (bid.contains(".")) {
                        out.add(IosInstalledApp(bid, "", parts[1].trim()))
                    }
                }
            }
            return out.sortedBy { it.displayName.lowercase(Locale.ROOT) }
        }
    }
}
