package com.antigravity.otgtoolkit.tools

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Palera1nMode(val label: String, val args: String) {
    ROOTLESS("Rootless (-l)", "-l"),
    ROOTFUL_BOOT("Rootful (-f)", "-f"),
    ROOTFUL_CREATE("FakeFS Oluştur (-f -c)", "-f -c"),
    DFU_HELPER("DFU Helper (-D)", "-D"),
    REVERT("JB Kaldır (--force-revert)", "--force-revert")
}

data class IosJailbreakCompatibility(
    val detected: Boolean,
    val mode: String, // "Normal", "Recovery / DFU", "Bağlı değil"
    val productType: String,
    val iosVersion: String,
    val cpid: String,
    val chipName: String,
    val recommendedMethod: String,
    val notes: String
)

/**
 * Manages open-source iOS jailbreak tooling inside the Ubuntu ARM64 chroot:
 * palera1n (Linux ARM64) for A8–A11 checkm8 devices, Legacy iOS Kit flags
 * for 32-bit/legacy devices, and IPA sideloading via ideviceinstaller.
 */
class IosJailbreakManager(
    private val legacyIosKit: LegacyIosKitManager,
    private val iosToolbox: IosToolboxManager
) {

    suspend fun isPalera1nInstalled(): Boolean = withContext(Dispatchers.IO) {
        val state = legacyIosKit.inspectState()
        if (!state.rootfsExtracted) return@withContext false
        val res = legacyIosKit.runInsideChroot("[ -x /usr/local/bin/palera1n ] && echo YES || echo NO", asUser = "root")
        res.output.contains("YES")
    }

    suspend fun installPalera1n(onLine: (String) -> Unit): Int = withContext(Dispatchers.IO) {
        val state = legacyIosKit.inspectState()
        if (!state.rootfsExtracted) {
            onLine("Önce Legacy Kit sekmesinden '1. Ortamı Kur' butonuna basın.")
            return@withContext 1
        }
        val mountRes = legacyIosKit.mountChroot(onLine)
        if (mountRes.exitCode != 0) return@withContext mountRes.exitCode

        onLine("palera1n v2.4 (Linux ARM64) indiriliyor...")
        val cmd = """
            set -e
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            curl -fL --http1.1 --retry 2 -o /usr/local/bin/palera1n "$PALERA1N_ARM64_URL"
            chmod 755 /usr/local/bin/palera1n
            echo "Kurulum doğrulandı:"
            /usr/local/bin/palera1n --version 2>&1 || true
        """.trimIndent()
        legacyIosKit.runInsideChroot(cmd, asUser = "root", onLine = onLine).exitCode
    }

    suspend fun detectCompatibility(): IosJailbreakCompatibility = withContext(Dispatchers.IO) {
        val state = legacyIosKit.inspectState()
        if (!state.rootfsExtracted) {
            return@withContext IosJailbreakCompatibility(
                detected = false,
                mode = "Chroot kurulu değil",
                productType = "-",
                iosVersion = "-",
                cpid = "-",
                chipName = "-",
                recommendedMethod = "Önce Legacy Kit -> Ortamı Kur",
                notes = "iOS cihaz algılama ve palera1n için Ubuntu ARM64 chroot gerekir."
            )
        }

        val probe = """
            echo "__NORMAL__"
            ideviceinfo 2>/dev/null | grep -E "^(ProductType|ProductVersion|HardwareModel):" || true
            echo "__IREC__"
            irecovery -q 2>/dev/null | grep -E "^(PRODUCT|CPID|MODE):" || true
        """.trimIndent()
        val res = legacyIosKit.runLikTool(probe, ensureUsbmuxd = true)
        parseCompatibilityOutput(res.output)
    }

    fun buildPalera1nTerminalCommand(mode: Palera1nMode): String {
        val inner =
            "if [ ! -x /usr/local/bin/palera1n ]; then " +
                "echo '[OTG Toolkit] palera1n kurulu değil. Önce Jailbreak sekmesinden Kur butonuna basın.'; exit 1; " +
            "fi; " +
            "echo '[OTG Toolkit] palera1n ${mode.args} başlatılıyor...'; " +
            "/usr/local/bin/palera1n ${mode.args}"
        return legacyIosKit.buildInteractiveToolCommand(inner, ensureUsbmuxd = true)
    }

    fun buildLikFlagCommand(vararg flags: String): String {
        return legacyIosKit.buildInteractiveRestoreCommand(flags.toList())
    }

    suspend fun installJailbreakIpa(uri: Uri, onLine: (String) -> Unit): Int {
        return iosToolbox.installIpaFromUri(uri, onLine)
    }

    companion object {
        const val PALERA1N_ARM64_URL =
            "https://github.com/palera1n/palera1n/releases/download/v2.4/palera1n-linux-arm64"

        fun parseCompatibilityOutput(raw: String): IosJailbreakCompatibility {
            val normal = mutableMapOf<String, String>()
            val irec = mutableMapOf<String, String>()
            var section = ""
            for (line in raw.lines()) {
                val t = line.trim()
                when (t) {
                    "__NORMAL__" -> section = "N"
                    "__IREC__" -> section = "R"
                    else -> {
                        val idx = t.indexOf(':')
                        if (idx > 0) {
                            val k = t.substring(0, idx).trim()
                            val v = t.substring(idx + 1).trim()
                            if (section == "N") normal[k] = v else if (section == "R") irec[k] = v
                        }
                    }
                }
            }

            val nProd = normal["ProductType"].orEmpty()
            val nVer = normal["ProductVersion"].orEmpty()
            val rProd = irec["PRODUCT"].orEmpty()
            val rCpid = irec["CPID"].orEmpty()
            val rMode = irec["MODE"].orEmpty()

            if (nProd.isBlank() && rProd.isBlank() && rCpid.isBlank()) {
                return IosJailbreakCompatibility(
                    detected = false,
                    mode = "Bağlı değil",
                    productType = "-",
                    iosVersion = "-",
                    cpid = "-",
                    chipName = "-",
                    recommendedMethod = "-",
                    notes = "OTG ile bir iPhone/iPad bağlayın (Normal, Recovery veya DFU modu)."
                )
            }

            val prod = nProd.ifBlank { rProd }
            val modeLabel = if (nProd.isNotBlank()) "Normal" else "Recovery / DFU ($rMode)".trim()
            val (chip, method, notes) = classifyChipAndMethod(prod, rCpid, nVer)

            return IosJailbreakCompatibility(
                detected = true,
                mode = modeLabel,
                productType = prod.ifBlank { "-" },
                iosVersion = nVer.ifBlank { "-" },
                cpid = rCpid.ifBlank { "-" },
                chipName = chip,
                recommendedMethod = method,
                notes = notes
            )
        }

        fun classifyChipAndMethod(
            productType: String,
            cpidRaw: String,
            iosVersion: String
        ): Triple<String, String, String> {
            val cpid = cpidRaw.trim().lowercase()
            val chip = when {
                cpid in setOf("0x8940", "0x8942", "0x8947") || productType in setOf("iPhone4,1", "iPad2,1", "iPad2,2", "iPad2,3", "iPad2,4", "iPad2,5", "iPad2,6", "iPad2,7", "iPod5,1") -> "A5"
                cpid == "0x8945" || productType in setOf("iPad3,1", "iPad3,2", "iPad3,3") -> "A5X"
                cpid == "0x8950" || productType in setOf("iPhone5,1", "iPhone5,2", "iPhone5,3", "iPhone5,4") -> "A6"
                cpid == "0x8955" || productType in setOf("iPad3,4", "iPad3,5", "iPad3,6") -> "A6X"
                cpid == "0x8960" || productType in setOf("iPhone6,1", "iPhone6,2", "iPad4,1", "iPad4,2", "iPad4,3", "iPad4,4", "iPad4,5", "iPad4,6", "iPad4,7", "iPad4,8", "iPad4,9") -> "A7"
                cpid in setOf("0x7000", "0x7001") || productType in setOf("iPhone7,1", "iPhone7,2", "iPad5,1", "iPad5,2", "iPad5,3", "iPad5,4", "iPod7,1") -> "A8 / A8X"
                cpid in setOf("0x8000", "0x8003", "0x8001") || productType in setOf("iPhone8,1", "iPhone8,2", "iPhone8,4", "iPad6,3", "iPad6,4", "iPad6,7", "iPad6,8", "iPad6,11", "iPad6,12") -> "A9 / A9X"
                cpid in setOf("0x8010", "0x8011") || productType in setOf("iPhone9,1", "iPhone9,2", "iPhone9,3", "iPhone9,4", "iPad7,1", "iPad7,2", "iPad7,3", "iPad7,4", "iPad7,5", "iPad7,6", "iPad7,11", "iPad7,12", "iPod9,1") -> "A10 / A10X"
                cpid == "0x8015" || productType in setOf("iPhone10,1", "iPhone10,2", "iPhone10,3", "iPhone10,4", "iPhone10,5", "iPhone10,6") -> "A11"
                cpid == "0x8020" || productType.startsWith("iPhone11,") -> "A12"
                productType.startsWith("iPhone12,") -> "A13"
                productType.startsWith("iPhone13,") -> "A14"
                productType.startsWith("iPhone14,") -> "A15"
                productType.startsWith("iPhone15,") -> "A16"
                productType.startsWith("iPhone16,") -> "A17 Pro"
                productType.startsWith("iPhone17,") -> "A18"
                else -> "Bilinmiyor"
            }

            val major = iosVersion.substringBefore(".").toIntOrNull() ?: 0
            return when (chip) {
                "A5", "A5X", "A6", "A6X" -> Triple(
                    chip,
                    "Legacy iOS Kit (--jailbreak)",
                    "32-bit cihaz. Legacy Kit sekmesinden veya aşağıdaki '--jailbreak' butonuyla işlem yapabilirsiniz."
                )
                "A7" -> Triple(
                    chip,
                    "Legacy iOS Kit / SSHRD",
                    "A7 cihazlarda iOS 10.3.3/12.x için Legacy iOS Kit ve IPA sideload araçları uygundur."
                )
                "A8 / A8X", "A9 / A9X", "A10 / A10X", "A11" -> {
                    val note = if (major in 15..18 || major == 0) {
                        "checkm8 uyumlu. A11 cihazlarda palera1n öncesi parola/Touch ID kapatılmalıdır."
                    } else {
                        "iOS $iosVersion için uygun jailbreak .IPA'sını ideviceinstaller ile kurabilirsiniz."
                    }
                    Triple(chip, "palera1n (Linux ARM64)", note)
                }
                else -> Triple(
                    chip,
                    "IPA Sideload (.ipa)",
                    "Yeni nesil cihazlarda desteklenen sürümler için açık kaynak jailbreak .IPA dosyası kurulabilir."
                )
            }
        }
    }
}
