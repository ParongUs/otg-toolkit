package com.antigravity.otgtoolkit

import com.antigravity.otgtoolkit.core.AnsiTextParser
import com.antigravity.otgtoolkit.core.DeviceCategory
import com.antigravity.otgtoolkit.core.RootExecutor
import com.antigravity.otgtoolkit.core.UsbDeviceInspector
import com.antigravity.otgtoolkit.tools.OdinUsbEngine
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ToolkitUnitTest {

    @Test
    fun classifiesAppleModesCorrectly() {
        assertEquals(
            DeviceCategory.APPLE_DFU,
            UsbDeviceInspector.classifyByVidPid(0x05ac, 0x1227, "Apple Mobile Device (DFU Mode)", "")
        )
        assertEquals(
            DeviceCategory.APPLE_RECOVERY,
            UsbDeviceInspector.classifyByVidPid(0x05ac, 0x1281, "Apple Mobile Device (Recovery Mode)", "")
        )
        assertEquals(
            DeviceCategory.APPLE_NORMAL,
            UsbDeviceInspector.classifyByVidPid(0x05ac, 0x12a8, "iPhone", "")
        )
    }

    @Test
    fun classifiesSamsungOdinAndAndroidModesCorrectly() {
        assertEquals(
            DeviceCategory.SAMSUNG_ODIN,
            UsbDeviceInspector.classifyByVidPid(0x04e8, 0x685d, "Gadget Serial", "")
        )
        assertEquals(
            DeviceCategory.SAMSUNG_ODIN,
            UsbDeviceInspector.classifyByVidPid(0x04e8, 0x6601, "SAMSUNG Mobile USB Modem", "")
        )
        assertEquals(
            DeviceCategory.QUALCOMM_EDL,
            UsbDeviceInspector.classifyByVidPid(0x05c6, 0x9008, "QHSUSB_BULK", "")
        )
        assertEquals(
            DeviceCategory.MEDIATEK_BROM,
            UsbDeviceInspector.classifyByVidPid(0x0e8d, 0x0003, "MT65xx Preloader", "")
        )
        assertEquals(
            DeviceCategory.ANDROID_FASTBOOT,
            UsbDeviceInspector.classifyByVidPid(0x18d1, 0xd00d, "Android Fastboot", "")
        )
    }

    @Test
    fun parsesBinarySamsungPitTableCorrectly() {
        // 28-byte header + 1 * 132-byte entry = 160 bytes
        val buf = ByteBuffer.allocate(28 + 132).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0, 0x12349876) // PIT magic
        buf.putInt(4, 1)          // 1 entry

        val base = 28
        buf.putInt(base + 0, 0)      // binaryType (AP)
        buf.putInt(base + 4, 2)      // deviceType (eMMC/UFS)
        buf.putInt(base + 8, 12)     // partitionId
        buf.putInt(base + 24, 65536) // blockCount

        val partName = "BOOT".toByteArray(Charsets.US_ASCII)
        val flashName = "boot.img".toByteArray(Charsets.US_ASCII)
        System.arraycopy(partName, 0, buf.array(), base + 36, partName.size)
        System.arraycopy(flashName, 0, buf.array(), base + 68, flashName.size)

        val entries = OdinUsbEngine.parsePitBytes(buf.array())
        assertEquals(1, entries.size)
        assertEquals(12, entries[0].partitionId)
        assertEquals("BOOT", entries[0].partitionName)
        assertEquals("boot.img", entries[0].flashFilename)
        assertEquals(65536, entries[0].blockCount)
    }

    @Test
    fun quotesShellArgumentsSafely() {
        assertEquals("'hello'", RootExecutor.shellQuote("hello"))
        assertEquals("'it'\"'\"'s ok'", RootExecutor.shellQuote("it's ok"))
    }

    @Test
    fun stripsAnsiSequencesCleanly() {
        val raw = "\u001B[1;32m[Log]\u001B[0m\u001B(B Legacy iOS Kit ready\u001B(B"
        assertEquals("[Log] Legacy iOS Kit ready", AnsiTextParser.stripAnsi(raw))
    }
}
