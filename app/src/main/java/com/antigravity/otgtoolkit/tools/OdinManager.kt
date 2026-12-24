package com.antigravity.otgtoolkit.tools

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.antigravity.otgtoolkit.core.CommandResult
import com.antigravity.otgtoolkit.core.RootExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class OdinSlot(val label: String) {
    BL("BL (Bootloader)"),
    AP("AP (System / Boot)"),
    CP("CP (Modem)"),
    CSC("CSC (Region)")
}

class OdinManager(
    private val context: Context,
    private val rootExecutor: RootExecutor,
    private val legacyIosKit: LegacyIosKitManager
) {
    val usbEngine = OdinUsbEngine(context)

    val odinWorkDir: File
        get() = File(context.cacheDir, "odin_work").apply { mkdirs() }

    suspend fun stageSlotFile(uri: Uri, slot: OdinSlot): File = withContext(Dispatchers.IO) {
        val name = queryName(uri) ?: "${slot.name.lowercase()}.tar"
        val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dest = File(odinWorkDir, "${slot.name.lowercase()}_$safeName")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output, bufferSize = 65536)
            }
        } ?: throw IllegalStateException("Dosya okunamadı: $uri")
        dest
    }

    suspend fun installHeimdallInChroot(onLine: (String) -> Unit): CommandResult {
        val mountRes = legacyIosKit.mountChroot(onLine)
        if (mountRes.exitCode != 0) return mountRes
        onLine("Ubuntu ARM64 Chroot içine Heimdall (heimdall-flash) + lz4 kuruluyor...")
        val cmd = """
            set -e
            export DEBIAN_FRONTEND=noninteractive
            apt-get update -y
            apt-get install -y --no-install-recommends heimdall-flash lz4 tar
            heimdall version
            echo "✅ Heimdall ARM64 hazır!"
        """.trimIndent()
        return legacyIosKit.runInsideChroot(cmd, asUser = "root", onLine = onLine)
    }

    suspend fun isHeimdallInstalled(): Boolean = withContext(Dispatchers.IO) {
        val r = RootExecutor.shellQuote(legacyIosKit.rootfsPath)
        val res = rootExecutor.runScript(
            "[ -x $r/usr/bin/heimdall ] && echo YES || echo NO",
            asRoot = true
        )
        res.output.contains("YES")
    }

    suspend fun runHeimdall(args: String, onLine: (String) -> Unit): CommandResult {
        val mountRes = legacyIosKit.mountChroot(null)
        if (mountRes.exitCode != 0) {
            onLine("Chroot bağlanamadı. Önce iOS Kit sekmesinden Ubuntu ortamını kurun veya Yerel USB Odin modunu kullanın.")
            return mountRes
        }
        return legacyIosKit.runInsideChroot("heimdall $args", asUser = "root", onLine = onLine)
    }

    /**
     * Extracts selected BL/AP/CP/CSC .tar/.tar.md5 files (including .lz4 images) and flashes
     * matched partitions using Heimdall inside the Ubuntu ARM64 chroot via temp root /dev/bus/usb.
     */
    suspend fun flashSlotsViaHeimdall(
        slots: Map<OdinSlot, File>,
        noReboot: Boolean,
        onLine: (String) -> Unit
    ): CommandResult = withContext(Dispatchers.IO) {
        if (slots.isEmpty()) {
            onLine("❌ En az bir slot (BL / AP / CP / CSC) dosyası seçin.")
            return@withContext CommandResult(-1, "No slots selected")
        }
        val mountRes = legacyIosKit.mountChroot(onLine)
        if (mountRes.exitCode != 0) return@withContext mountRes

        val chrootWork = File(legacyIosKit.rootfsDir, "tmp/odin_flash")
        val rWork = RootExecutor.shellQuote(chrootWork.absolutePath)

        onLine("Seçilen slot dosyaları chroot çalışma alanına kopyalanıyor...")
        val copyCmds = buildString {
            append("set -e\n")
            append("rm -rf $rWork && mkdir -p $rWork/extracted\n")
            for ((slot, file) in slots) {
                val src = RootExecutor.shellQuote(file.absolutePath)
                val dst = RootExecutor.shellQuote("${chrootWork.absolutePath}/${slot.name}_${file.name}")
                append("cp $src $dst\n")
            }
        }
        val copyRes = rootExecutor.runScript(copyCmds, asRoot = true, onLine = onLine)
        if (copyRes.exitCode != 0) return@withContext copyRes

        val noRebootFlag = if (noReboot) "--no-reboot" else ""
        val flashScript = """
            set -e
            cd /tmp/odin_flash
            echo "[1/4] Arşivler (.tar / .tar.md5 / .lz4) açılıyor..."
            for f in *; do
                [ -f "${'$'}f" ] || continue
                case "${'$'}f" in
                    *.tar|*.tar.md5)
                        echo "  Tar açılıyor: ${'$'}f"
                        tar -xf "${'$'}f" -C /tmp/odin_flash/extracted
                        ;;
                    *)
                        cp "${'$'}f" /tmp/odin_flash/extracted/
                        ;;
                esac
            done

            cd /tmp/odin_flash/extracted
            for lz in *.lz4; do
                [ -f "${'$'}lz" ] || continue
                out="${'$'}{lz%.lz4}"
                echo "  LZ4 açılıyor: ${'$'}lz -> ${'$'}out"
                lz4 -d -f "${'$'}lz" "${'$'}out"
                rm -f "${'$'}lz"
            done

            echo "[2/4] Cihaz PIT tablosu okunuyor (heimdall print-pit)..."
            heimdall print-pit --no-reboot > /tmp/odin_flash/pit.txt

            echo "[3/4] Dosyalar PIT bölümleriyle eşleştiriliyor..."
            FLASH_ARGS=""
            MATCHED=0
            for img in *; do
                [ -f "${'$'}img" ] || continue
                PART=$(awk -v fname="${'$'}img" '
                    /^Partition Name:/ { p=substr(${'$'}0, index(${'$'}0, ":")+2); gsub(/^[ \t]+|[ \t]+$/, "", p) }
                    /^Flash Filename:/ {
                        fn=substr(${'$'}0, index(${'$'}0, ":")+2); gsub(/^[ \t]+|[ \t]+$/, "", fn)
                        if (fn == fname || fn == fname ".lz4") { print p; exit }
                    }
                ' /tmp/odin_flash/pit.txt)
                if [ -n "${'$'}PART" ]; then
                    echo "  Eşleşti: ${'$'}img -> --${'$'}PART"
                    FLASH_ARGS="${'$'}FLASH_ARGS --${'$'}PART \"/tmp/odin_flash/extracted/${'$'}img\""
                    MATCHED=$((MATCHED + 1))
                else
                    echo "  Atlandı (PIT içinde bulunamadı): ${'$'}img"
                fi
            done

            if [ "${'$'}MATCHED" -eq 0 ]; then
                echo "❌ Hiçbir dosya cihaz PIT tablosuyla eşleşmedi!"
                exit 1
            fi

            echo "[4/4] Heimdall ile ${'$'}MATCHED bölüm flashlanıyor..."
            eval heimdall flash ${'$'}FLASH_ARGS $noRebootFlag
            echo "✅ Odin / Heimdall flash tamamlandı!"
        """.trimIndent()

        legacyIosKit.runInsideChroot(flashScript, asUser = "root", onLine = onLine)
    }

    private fun queryName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) {
            null
        }
    }
}
