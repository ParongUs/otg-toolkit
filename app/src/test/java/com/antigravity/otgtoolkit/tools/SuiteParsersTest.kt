package com.antigravity.otgtoolkit.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SuiteParsersTest {

    @Test
    fun parseSamsungInfoOutput_extractsFirmwareBatteryAndStorage() {
        val sample = """
            __PROPS_START__
            ro.product.manufacturer=samsung
            ro.product.model=SM-S928B
            ro.product.marketname=Galaxy S24 Ultra
            ro.product.device=e3q
            ro.serialno=R5CX123456A
            ro.build.version.release=14
            ro.build.version.sdk=34
            ro.build.version.oneui=60100
            ro.build.version.security_patch=2026-01-01
            ro.build.PDA=S928BXXU4AYB1
            gsm.version.baseband=S928BXXU4AYB1
            ril.official_cscver=S928BOXM4AYB1
            ro.csc.sales_code=TUR
            ro.csc.country_code=TR
            ro.bootloader=S928BXXU4AYB1
            ro.product.cpu.abi=arm64-v8a
            ro.boot.warranty_bit=0
            ro.boot.verifiedbootstate=green
            __BATTERY_START__
            Current Battery Service state:
              status: 2
              health: 2
              level: 84
              voltage: 4210
              temperature: 315
            __CYCLE_START__
            142
            __DF_START__
            /dev/block/dm-52 241172480 120586240 120586240 50% /data
        """.trimIndent()

        val info = SamsungToolsManager.parseSamsungInfoOutput(sample)
        assertEquals("SM-S928B", info.model)
        assertEquals("One UI 6.1", info.oneUiVersion)
        assertEquals("TUR", info.salesCode)
        assertEquals("TR", info.countryCode)
        assertEquals("S928BXXU4AYB1", info.pdaVersion)
        assertEquals("0x0 (Resmi)", info.warrantyBit)
        assertEquals(84, info.batteryLevel)
        assertEquals(31.5, info.batteryTempC, 0.01)
        assertEquals("142", info.batteryCycles)
        assertEquals(50, info.storageUsedPercent)
    }

    @Test
    fun parseIosReportOutput_extractsDeviceBatteryHealthAndDisk() {
        val sample = """
            __INFO_START__
            DeviceName: Can's iPhone
            ProductType: iPhone16,2
            ProductVersion: 18.2
            BuildVersion: 22C152
            SerialNumber: F2LXYZ123456
            UniqueDeviceID: 00008130-0011223344556677
            UniqueChipID: 4660
            ModelNumber: MU793
            RegionInfo: TU/A
            HardwareModel: D84AP
            CPUArchitecture: arm64e
            ActivationState: Activated
            WiFiAddress: AA:BB:CC:DD:EE:FF
            BluetoothAddress: 11:22:33:44:55:66
            __BAT_START__
            BatteryCurrentCapacity: 78
            BatteryIsCharging: true
            __DISK_START__
            TotalDiskCapacity: 256000000000
            TotalDataCapacity: 240000000000
            TotalDataAvailable: 120000000000
            __IOREG_START__
            <plist><dict>
            <key>CycleCount</key><integer>215</integer>
            <key>DesignCapacity</key><integer>4422</integer>
            <key>NominalChargeCapacity</key><integer>4156</integer>
            <key>Temperature</key><integer>2950</integer>
            <key>Voltage</key><integer>4120</integer>
            </dict></plist>
        """.trimIndent()

        val report = IosToolboxManager.parseIosReportOutput(sample)
        assertEquals("iPhone 15 Pro Max", report.friendlyModel)
        assertEquals("18.2", report.iosVersion)
        assertEquals("0x1234", report.ecidHex)
        assertEquals("TU/A", report.regionInfo)
        assertEquals(78, report.batteryChargePercent)
        assertTrue(report.isCharging)
        assertEquals(215, report.batteryCycleCount)
        assertEquals(93, report.batteryHealthPercent)
        assertEquals(29.5, report.batteryTempC, 0.01)
        assertEquals(50, report.storageUsedPercent)
    }

    @Test
    fun parseInstalledApps_handlesCsvOutput() {
        val raw = """
            CFBundleIdentifier, CFBundleVersion, CFBundleDisplayName
            com.spotify.client, "8.9.10", "Spotify"
            com.whatsapp.WhatsApp, "24.5.75", "WhatsApp"
        """.trimIndent()
        val apps = IosToolboxManager.parseInstalledApps(raw)
        assertEquals(2, apps.size)
        assertEquals("Spotify", apps[0].displayName)
        assertEquals("com.whatsapp.WhatsApp", apps[1].bundleId)
    }
}
