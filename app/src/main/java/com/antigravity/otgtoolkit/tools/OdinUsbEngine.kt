package com.antigravity.otgtoolkit.tools

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

data class PitEntry(
    val binaryType: Int,
    val deviceType: Int,
    val partitionId: Int,
    val attributes: Int,
    val updateAttributes: Int,
    val blockSizeOrOffset: Int,
    val blockCount: Int,
    val partitionName: String,
    val flashFilename: String,
    val fotaFilename: String
)

data class OdinSessionInfo(
    val deviceName: String,
    val vidPid: String,
    val protocolVersion: Int,
    val handshakeReply: String
)

/**
 * Native Android USB implementation of the Samsung Odin / Loke protocol
 * (Handshake, Begin Session, PIT Dump & Parser, File XMIT Flash, End Session / Reboot).
 */
class OdinUsbEngine(private val context: Context) {

    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    fun findDownloadModeDevice(): UsbDevice? {
        val manager = usbManager ?: return null
        return manager.deviceList.values.firstOrNull { dev ->
            dev.vendorId == SAMSUNG_VID && dev.productId in ODIN_PIDS
        }
    }

    fun hasPermission(device: UsbDevice): Boolean {
        return usbManager?.hasPermission(device) == true
    }

    fun probeHandshake(onLog: (String) -> Unit): OdinSessionInfo? {
        return withOdinConnection(onLog) { conn, epIn, epOut, device ->
            val reply = performHandshake(conn, epIn, epOut, onLog) ?: return@withOdinConnection null
            val protoVer = beginSession(conn, epIn, epOut, onLog) ?: return@withOdinConnection null
            endSession(conn, epIn, epOut, reboot = false, onLog = onLog)
            OdinSessionInfo(
                deviceName = device.productName ?: "Samsung Download Mode",
                vidPid = "%04x:%04x".format(device.vendorId, device.productId),
                protocolVersion = protoVer,
                handshakeReply = reply
            )
        }
    }

    fun dumpPit(saveFile: File?, onLog: (String) -> Unit): List<PitEntry>? {
        return withOdinConnection(onLog) { conn, epIn, epOut, _ ->
            performHandshake(conn, epIn, epOut, onLog) ?: return@withOdinConnection null
            beginSession(conn, epIn, epOut, onLog) ?: return@withOdinConnection null

            onLog("PIT tablosu cihazdan okunuyor...")
            val req = makePacket(CMD_PIT_FILE, PIT_REQUEST_DUMP)
            if (!writeExact(conn, epOut, req)) {
                onLog("❌ PIT istek paketi gönderilemedi.")
                return@withOdinConnection null
            }
            val resp = readPacket(conn, epIn, 8) ?: run {
                onLog("❌ PIT boyutu okunamadı.")
                return@withOdinConnection null
            }
            val pitSize = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
            if (pitSize <= 0 || pitSize > 1024 * 1024) {
                onLog("❌ Geçersiz PIT boyutu: $pitSize")
                return@withOdinConnection null
            }
            onLog("PIT boyutu: $pitSize bayt")

            val pitData = ByteArray(pitSize)
            val totalParts = (pitSize + PIT_PART_SIZE - 1) / PIT_PART_SIZE
            var offset = 0
            for (part in 0 until totalParts) {
                val partReq = makePacket(CMD_PIT_FILE, PIT_REQUEST_PART, part)
                if (!writeExact(conn, epOut, partReq)) {
                    onLog("❌ PIT parça #$part istenemedi.")
                    return@withOdinConnection null
                }
                val chunkLen = min(PIT_PART_SIZE, pitSize - offset)
                val chunk = readPacket(conn, epIn, chunkLen) ?: run {
                    onLog("❌ PIT parça #$part okunamadı.")
                    return@withOdinConnection null
                }
                System.arraycopy(chunk, 0, pitData, offset, min(chunk.size, chunkLen))
                offset += chunkLen
            }

            // End PIT transfer
            writeExact(conn, epOut, makePacket(CMD_PIT_FILE, PIT_REQUEST_END))
            readPacket(conn, epIn, 8)

            endSession(conn, epIn, epOut, reboot = false, onLog = onLog)

            if (saveFile != null) {
                saveFile.parentFile?.mkdirs()
                saveFile.writeBytes(pitData)
                onLog("PIT kaydedildi: ${saveFile.absolutePath}")
            }

            val entries = parsePitBytes(pitData)
            onLog("✅ ${entries.size} bölüm bulundu.")
            entries
        }
    }

    fun rebootDevice(onLog: (String) -> Unit): Boolean {
        return withOdinConnection(onLog) { conn, epIn, epOut, _ ->
            performHandshake(conn, epIn, epOut, onLog) ?: return@withOdinConnection false
            beginSession(conn, epIn, epOut, onLog) ?: return@withOdinConnection false
            val ok = endSession(conn, epIn, epOut, reboot = true, onLog = onLog)
            if (ok) onLog("✅ Cihaza yeniden başlatma komutu gönderildi.")
            ok
        } ?: false
    }

    fun flashRawPartition(
        partitionId: Int,
        imageFile: File,
        rebootAfter: Boolean,
        onLog: (String) -> Unit
    ): Boolean {
        if (!imageFile.exists() || imageFile.length() <= 0) {
            onLog("❌ Dosya bulunamadı veya boş: ${imageFile.name}")
            return false
        }
        return withOdinConnection(onLog) { conn, epIn, epOut, _ ->
            performHandshake(conn, epIn, epOut, onLog) ?: return@withOdinConnection false
            val proto = beginSession(conn, epIn, epOut, onLog) ?: return@withOdinConnection false
            val totalSize = imageFile.length()

            // Send total bytes (Odin v2/v3)
            val totalPkt = makePacket(CMD_SESSION_SETUP, SESSION_TOTAL_BYTES, totalSize.toInt())
            writeExact(conn, epOut, totalPkt)
            readPacket(conn, epIn, 8)

            val packetSize = if (proto >= 3) 1048576 else 131072
            if (proto >= 3) {
                writeExact(conn, epOut, makePacket(CMD_SESSION_SETUP, SESSION_FILE_PART_SIZE, packetSize))
                readPacket(conn, epIn, 8)
            }

            onLog("Flash başlıyor: ${imageFile.name} (${totalSize / 1024} KB) -> Partition ID=$partitionId")

            // Begin file transfer (XMIT = 0x66, request = 0x00)
            if (!writeExact(conn, epOut, makePacket(CMD_FILE_TRANSFER, XMIT_REQUEST_FLASH))) {
                onLog("❌ Dosya aktarım başlangıcı başarısız.")
                return@withOdinConnection false
            }
            readPacket(conn, epIn, 8) ?: return@withOdinConnection false

            val sequenceSize = packetSize * 30L
            val buf = ByteArray(packetSize)
            var sentBytes = 0L
            var lastLoggedPct = -1

            FileInputStream(imageFile).use { fis ->
                while (sentBytes < totalSize) {
                    val remaining = totalSize - sentBytes
                    val seqBytes = min(remaining, sequenceSize).toInt()

                    // Start sequence
                    if (!writeExact(conn, epOut, makePacket(CMD_FILE_TRANSFER, XMIT_REQUEST_PART, seqBytes))) {
                        onLog("❌ Sequence başlangıcı gönderilemedi.")
                        return@withOdinConnection false
                    }
                    readPacket(conn, epIn, 8) ?: return@withOdinConnection false

                    var seqSent = 0
                    while (seqSent < seqBytes) {
                        val toRead = min(packetSize, seqBytes - seqSent)
                        var readTotal = 0
                        while (readTotal < toRead) {
                            val r = fis.read(buf, readTotal, toRead - readTotal)
                            if (r <= 0) break
                            readTotal += r
                        }
                        if (readTotal <= 0) break
                        val payload = if (readTotal == buf.size) buf else buf.copyOf(readTotal)
                        if (!writeExact(conn, epOut, payload)) {
                            onLog("❌ Veri bloğu yazılamadı ($sentBytes / $totalSize)")
                            return@withOdinConnection false
                        }
                        val ack = readPacket(conn, epIn, 8)
                        if (ack == null) {
                            onLog("❌ Cihaz ACK yanıtı vermedi.")
                            return@withOdinConnection false
                        }
                        seqSent += readTotal
                        sentBytes += readTotal

                        val pct = ((sentBytes * 100) / totalSize).toInt()
                        if (pct / 10 > lastLoggedPct / 10 || pct == 100) {
                            lastLoggedPct = pct
                            onLog("  İlerleme: %$pct (${sentBytes / 1024} / ${totalSize / 1024} KB)")
                        }
                    }

                    val isLast = if (sentBytes >= totalSize) 1 else 0
                    val endPart = makePacket(
                        CMD_FILE_TRANSFER,
                        XMIT_REQUEST_END_PART,
                        0, // destination: phone
                        seqBytes,
                        0, // unknown
                        0, // deviceType
                        partitionId,
                        isLast
                    )
                    if (!writeExact(conn, epOut, endPart)) {
                        onLog("❌ Sequence bitişi gönderilemedi.")
                        return@withOdinConnection false
                    }
                    readPacket(conn, epIn, 8) ?: return@withOdinConnection false
                }
            }

            endSession(conn, epIn, epOut, reboot = rebootAfter, onLog = onLog)
            onLog("✅ ${imageFile.name} başarıyla flashlandı!")
            true
        } ?: false
    }

    private fun <T> withOdinConnection(
        onLog: (String) -> Unit,
        block: (UsbDeviceConnection, UsbEndpoint, UsbEndpoint, UsbDevice) -> T?
    ): T? {
        val manager = usbManager ?: run {
            onLog("❌ Android UsbManager kullanılamıyor.")
            return null
        }
        val device = findDownloadModeDevice() ?: run {
            onLog("❌ Samsung Download Mode cihazı bulunamadı (VID:04e8 PID:685d/6601/68c3).")
            return null
        }
        if (!manager.hasPermission(device)) {
            onLog("⚠ Android USB izni verilmemiş. 'Cihazlar' sekmesinden USB izni verin veya Heimdall (Temp Root) modunu kullanın.")
            return null
        }

        var claimedIntf: UsbInterface? = null
        var epIn: UsbEndpoint? = null
        var epOut: UsbEndpoint? = null

        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            var foundIn: UsbEndpoint? = null
            var foundOut: UsbEndpoint? = null
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN) foundIn = ep
                    if (ep.direction == UsbConstants.USB_DIR_OUT) foundOut = ep
                }
            }
            if (foundIn != null && foundOut != null) {
                claimedIntf = intf
                epIn = foundIn
                epOut = foundOut
                if (intf.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA) break
            }
        }

        if (claimedIntf == null || epIn == null || epOut == null) {
            onLog("❌ Bulk USB endpoint bulunamadı.")
            return null
        }

        val conn = manager.openDevice(device) ?: run {
            onLog("❌ USB cihazı açılamadı.")
            return null
        }

        return try {
            if (!conn.claimInterface(claimedIntf, true)) {
                onLog("❌ USB arayüzü sahiplenilemedi.")
                return null
            }
            block(conn, epIn, epOut, device)
        } finally {
            try {
                conn.releaseInterface(claimedIntf)
            } catch (_: Exception) {
            }
            conn.close()
        }
    }

    private fun performHandshake(
        conn: UsbDeviceConnection,
        epIn: UsbEndpoint,
        epOut: UsbEndpoint,
        onLog: (String) -> Unit
    ): String? {
        val hello = "ODIN".toByteArray(Charsets.US_ASCII)
        if (!writeExact(conn, epOut, hello)) {
            onLog("❌ ODIN handshake paketi gönderilemedi.")
            return null
        }
        val resp = readPacket(conn, epIn, 4) ?: run {
            onLog("❌ Cihazdan LOKE yanıtı alınamadı.")
            return null
        }
        val reply = String(resp, Charsets.US_ASCII).trim('\u0000')
        if (reply != "LOKE") {
            onLog("⚠ Beklenmeyen handshake yanıtı: '$reply' (beklenen: LOKE)")
            return null
        }
        onLog("✅ Handshake başarılı: ODIN -> LOKE")
        return reply
    }

    private fun beginSession(
        conn: UsbDeviceConnection,
        epIn: UsbEndpoint,
        epOut: UsbEndpoint,
        onLog: (String) -> Unit
    ): Int? {
        val pkt = makePacket(CMD_SESSION_SETUP, SESSION_BEGIN, PROTOCOL_VERSION_3)
        if (!writeExact(conn, epOut, pkt)) {
            onLog("❌ Oturum başlatma paketi gönderilemedi.")
            return null
        }
        val resp = readPacket(conn, epIn, 8) ?: run {
            onLog("❌ Oturum başlatma yanıtı alınamadı.")
            return null
        }
        val raw = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
        val protoVer = (raw ushr 16) and 0xFFFF
        val displayVer = if (protoVer == 0) 2 else protoVer
        onLog("✅ Odin oturumu açıldı (Protokol v$displayVer)")
        return displayVer
    }

    private fun endSession(
        conn: UsbDeviceConnection,
        epIn: UsbEndpoint,
        epOut: UsbEndpoint,
        reboot: Boolean,
        onLog: (String) -> Unit
    ): Boolean {
        val req = if (reboot) END_SESSION_REBOOT else END_SESSION_NO_REBOOT
        if (!writeExact(conn, epOut, makePacket(CMD_END_SESSION, req))) {
            onLog("⚠ Oturum kapatma paketi gönderilemedi.")
            return false
        }
        readPacket(conn, epIn, 8)
        return true
    }

    private fun makePacket(vararg ints: Int): ByteArray {
        val buf = ByteBuffer.allocate(PACKET_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        for (v in ints) {
            buf.putInt(v)
        }
        return buf.array()
    }

    private fun writeExact(conn: UsbDeviceConnection, epOut: UsbEndpoint, data: ByteArray): Boolean {
        val written = conn.bulkTransfer(epOut, data, data.size, USB_TIMEOUT_MS)
        return written == data.size
    }

    private fun readPacket(conn: UsbDeviceConnection, epIn: UsbEndpoint, size: Int): ByteArray? {
        val buf = ByteArray(size)
        val read = conn.bulkTransfer(epIn, buf, size, USB_TIMEOUT_MS)
        return if (read > 0) buf.copyOf(read) else null
    }

    companion object {
        const val SAMSUNG_VID = 0x04e8
        val ODIN_PIDS = setOf(0x685d, 0x6601, 0x68c3)

        private const val USB_TIMEOUT_MS = 10_000
        private const val PACKET_SIZE = 1024
        private const val PIT_PART_SIZE = 500

        private const val CMD_SESSION_SETUP = 0x64
        private const val CMD_PIT_FILE = 0x65
        private const val CMD_FILE_TRANSFER = 0x66
        private const val CMD_END_SESSION = 0x67

        private const val SESSION_BEGIN = 0x00
        private const val SESSION_TOTAL_BYTES = 0x02
        private const val SESSION_FILE_PART_SIZE = 0x05
        private const val PROTOCOL_VERSION_3 = 0x00030000

        private const val PIT_REQUEST_DUMP = 0x01
        private const val PIT_REQUEST_PART = 0x02
        private const val PIT_REQUEST_END = 0x03

        private const val XMIT_REQUEST_FLASH = 0x00
        private const val XMIT_REQUEST_PART = 0x02
        private const val XMIT_REQUEST_END_PART = 0x03

        private const val END_SESSION_NO_REBOOT = 0x00
        private const val END_SESSION_REBOOT = 0x01

        private const val PIT_MAGIC = 0x12349876
        private const val PIT_HEADER_SIZE = 28
        private const val PIT_ENTRY_SIZE = 132

        fun parsePitBytes(data: ByteArray): List<PitEntry> {
            if (data.size < PIT_HEADER_SIZE) return emptyList()
            val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val magic = bb.getInt(0)
            if (magic != PIT_MAGIC) return emptyList()
            val entryCount = bb.getInt(4)
            if (entryCount <= 0 || entryCount > 256) return emptyList()

            val result = mutableListOf<PitEntry>()
            for (i in 0 until entryCount) {
                val base = PIT_HEADER_SIZE + i * PIT_ENTRY_SIZE
                if (base + PIT_ENTRY_SIZE > data.size) break
                val binaryType = bb.getInt(base)
                val deviceType = bb.getInt(base + 4)
                val partitionId = bb.getInt(base + 8)
                val attributes = bb.getInt(base + 12)
                val updateAttributes = bb.getInt(base + 16)
                val blockSizeOrOffset = bb.getInt(base + 20)
                val blockCount = bb.getInt(base + 24)
                val partName = readCString(data, base + 36, 32)
                val flashFile = readCString(data, base + 68, 32)
                val fotaFile = readCString(data, base + 100, 32)
                result.add(
                    PitEntry(
                        binaryType = binaryType,
                        deviceType = deviceType,
                        partitionId = partitionId,
                        attributes = attributes,
                        updateAttributes = updateAttributes,
                        blockSizeOrOffset = blockSizeOrOffset,
                        blockCount = blockCount,
                        partitionName = partName,
                        flashFilename = flashFile,
                        fotaFilename = fotaFile
                    )
                )
            }
            return result
        }

        private fun readCString(data: ByteArray, offset: Int, maxLen: Int): String {
            var end = offset
            val limit = min(data.size, offset + maxLen)
            while (end < limit && data[end] != 0.toByte()) {
                end++
            }
            return String(data, offset, end - offset, Charsets.US_ASCII).trim()
        }
    }
}
