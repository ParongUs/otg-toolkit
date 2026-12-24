package com.antigravity.otgtoolkit.core

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build

enum class DeviceCategory(val label: String) {
    ANDROID_ADB("Android ADB"),
    ANDROID_FASTBOOT("Android Fastboot"),
    SAMSUNG_ODIN("Samsung Download (Odin)"),
    APPLE_NORMAL("Apple iOS (Normal)"),
    APPLE_RECOVERY("Apple Recovery Mode"),
    APPLE_DFU("Apple DFU / Pwned DFU"),
    QUALCOMM_EDL("Qualcomm EDL 9008"),
    MEDIATEK_BROM("MediaTek BROM / Preloader"),
    USB_GENERIC("USB OTG Cihazı")
}

data class DetectedUsbDevice(
    val id: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturer: String,
    val productName: String,
    val serial: String,
    val devicePath: String,
    val category: DeviceCategory,
    val hasAndroidPermission: Boolean,
    val androidUsbDevice: UsbDevice? = null,
    val source: String = "UsbManager"
) {
    val vidPidHex: String
        get() = "%04x:%04x".format(vendorId, productId)
}

class UsbDeviceInspector(private val context: Context) {

    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    fun scanAndroidUsbManager(): List<DetectedUsbDevice> {
        val manager = usbManager ?: return emptyList()
        val list = mutableListOf<DetectedUsbDevice>()
        for ((_, device) in manager.deviceList) {
            val category = classifyDevice(device)
            val hasPerm = manager.hasPermission(device)
            val serial = if (hasPerm) {
                try {
                    device.serialNumber ?: ""
                } catch (_: SecurityException) {
                    ""
                }
            } else {
                ""
            }
            list.add(
                DetectedUsbDevice(
                    id = "${device.deviceId}_${device.vendorId}_${device.productId}",
                    vendorId = device.vendorId,
                    productId = device.productId,
                    manufacturer = device.manufacturerName ?: vendorNameFor(device.vendorId),
                    productName = device.productName ?: category.label,
                    serial = serial,
                    devicePath = device.deviceName,
                    category = category,
                    hasAndroidPermission = hasPerm,
                    androidUsbDevice = device,
                    source = "UsbManager"
                )
            )
        }
        return list
    }

    suspend fun scanSysfsViaRoot(rootExecutor: RootExecutor): List<DetectedUsbDevice> {
        val script = """
            for d in /sys/bus/usb/devices/*; do
                [ -f "${'$'}d/idVendor" ] || continue
                vid=$(cat "${'$'}d/idVendor" 2>/dev/null)
                pid=$(cat "${'$'}d/idProduct" 2>/dev/null)
                mfg=$(cat "${'$'}d/manufacturer" 2>/dev/null | tr '\n|' '  ')
                prd=$(cat "${'$'}d/product" 2>/dev/null | tr '\n|' '  ')
                ser=$(cat "${'$'}d/serial" 2>/dev/null | tr '\n|' '  ')
                bus=$(cat "${'$'}d/busnum" 2>/dev/null)
                dev=$(cat "${'$'}d/devnum" 2>/dev/null)
                echo "${'$'}vid|${'$'}pid|${'$'}mfg|${'$'}prd|${'$'}ser|${'$'}bus|${'$'}dev"
            done
        """.trimIndent()

        val result = rootExecutor.runScript(script, asRoot = true)
        if (result.exitCode != 0) return emptyList()

        val list = mutableListOf<DetectedUsbDevice>()
        for (line in result.output.lines()) {
            val parts = line.split("|")
            if (parts.size < 7) continue
            val vid = parts[0].trim().toIntOrNull(16) ?: continue
            val pid = parts[1].trim().toIntOrNull(16) ?: continue
            // Skip Linux root hubs (1d6b:xxxx)
            if (vid == 0x1d6b) continue
            val mfg = parts[2].trim().ifEmpty { vendorNameFor(vid) }
            val prd = parts[3].trim()
            val ser = parts[4].trim()
            val bus = parts[5].trim().toIntOrNull() ?: 0
            val dev = parts[6].trim().toIntOrNull() ?: 0
            val path = "/dev/bus/usb/%03d/%03d".format(bus, dev)
            val category = classifyByVidPid(vid, pid, prd, ser)
            list.add(
                DetectedUsbDevice(
                    id = "sysfs_${vid}_${pid}_${bus}_${dev}",
                    vendorId = vid,
                    productId = pid,
                    manufacturer = mfg,
                    productName = prd.ifEmpty { category.label },
                    serial = ser,
                    devicePath = path,
                    category = category,
                    hasAndroidPermission = true,
                    androidUsbDevice = null,
                    source = "Root sysfs"
                )
            )
        }
        return list
    }

    fun requestPermission(device: UsbDevice) {
        val manager = usbManager ?: return
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val intent = PendingIntent.getBroadcast(
            context,
            device.deviceId,
            Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
            flags
        )
        manager.requestPermission(device, intent)
    }

    private fun classifyDevice(device: UsbDevice): DeviceCategory {
        // Inspect USB interfaces first for exact ADB / Fastboot matching
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == 0xFF && intf.interfaceSubclass == 0x42) {
                if (intf.interfaceProtocol == 0x01) return DeviceCategory.ANDROID_ADB
                if (intf.interfaceProtocol == 0x03) return DeviceCategory.ANDROID_FASTBOOT
            }
        }
        return classifyByVidPid(
            device.vendorId,
            device.productId,
            device.productName ?: "",
            ""
        )
    }

    companion object {
        const val ACTION_USB_PERMISSION = "com.antigravity.otgtoolkit.USB_PERMISSION"

        fun classifyByVidPid(vid: Int, pid: Int, product: String, serial: String): DeviceCategory {
            if (vid == 0x05ac) {
                return when (pid) {
                    0x1227, 0x1222 -> DeviceCategory.APPLE_DFU
                    0x1281, 0x1280, 0x1282, 0x1283 -> DeviceCategory.APPLE_RECOVERY
                    else -> DeviceCategory.APPLE_NORMAL
                }
            }
            if (vid == 0x04e8 && (pid == 0x685d || pid == 0x6601 || pid == 0x68c3)) {
                return DeviceCategory.SAMSUNG_ODIN
            }
            if (vid == 0x05c6 && pid == 0x9008) return DeviceCategory.QUALCOMM_EDL
            if (vid == 0x0e8d && (pid == 0x0003 || pid == 0x2000)) return DeviceCategory.MEDIATEK_BROM

            val lower = (product + " " + serial).lowercase()
            if (lower.contains("fastboot") || lower.contains("bootloader")) {
                return DeviceCategory.ANDROID_FASTBOOT
            }
            if (lower.contains("adb") || lower.contains("android")) {
                return DeviceCategory.ANDROID_ADB
            }
            return DeviceCategory.USB_GENERIC
        }

        fun vendorNameFor(vid: Int): String = when (vid) {
            0x05ac -> "Apple Inc."
            0x18d1 -> "Google Inc."
            0x04e8 -> "Samsung Electronics"
            0x2717 -> "Xiaomi Inc."
            0x22b8 -> "Motorola"
            0x2a70 -> "OnePlus"
            0x12d1 -> "Huawei"
            0x0bb4 -> "HTC"
            0x05c6 -> "Qualcomm"
            0x0e8d -> "MediaTek"
            0x19d2 -> "ZTE"
            0x0fce -> "Sony"
            0x1004 -> "LG Electronics"
            else -> "USB Vendor 0x%04x".format(vid)
        }
    }
}
