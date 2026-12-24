package com.antigravity.otgtoolkit.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RootAndJailbreakParsersTest {

    @Test
    fun parseAdbRootStatus_detectsInitBootAndManagers() {
        val raw = """
            model=Pixel 8
            rel=14
            first_api=34
            slot=_b
            locked=0
            vboot=orange
            dyn=true
            pkg_magisk=1
            pkg_ksu=0
            pkg_apatch=1
        """.trimIndent()

        val status = AndroidRootManager.parseAdbRootStatus(raw)
        assertEquals("ADB", status.mode)
        assertEquals("Pixel 8", status.model)
        assertEquals("Açık", status.bootloaderLocked)
        assertEquals("b", status.activeSlot)
        assertEquals("init_boot", status.recommendedPartition)
        assertEquals(listOf("Magisk", "APatch"), status.installedManagers)
    }

    @Test
    fun parseFastbootRootStatus_handlesInitBootPartition() {
        val status = AndroidRootManager.parseFastbootRootStatus(
            productRaw = "product: shiba",
            slotRaw = "current-slot: a",
            unlockedRaw = "unlocked: yes",
            initBootRaw = "partition-size:init_boot_a: 0x800000"
        )
        assertEquals("Fastboot", status.mode)
        assertEquals("shiba", status.model)
        assertEquals("a", status.activeSlot)
        assertEquals("Açık", status.bootloaderLocked)
        assertEquals("init_boot", status.recommendedPartition)
    }

    @Test
    fun classifyIosCompatibility_mapsA5AndA11AndA15() {
        val a5 = IosJailbreakManager.parseCompatibilityOutput(
            """
            __NORMAL__
            ProductType: iPhone4,1
            ProductVersion: 6.1.3
            __IREC__
            """.trimIndent()
        )
        assertTrue(a5.detected)
        assertEquals("A5", a5.chipName)
        assertTrue(a5.recommendedMethod.contains("Legacy iOS Kit"))

        val a11 = IosJailbreakManager.parseCompatibilityOutput(
            """
            __NORMAL__
            __IREC__
            PRODUCT: iPhone10,6
            CPID: 0x8015
            MODE: DFU
            """.trimIndent()
        )
        assertTrue(a11.detected)
        assertEquals("A11", a11.chipName)
        assertTrue(a11.recommendedMethod.contains("palera1n"))

        val a15 = IosJailbreakManager.classifyChipAndMethod("iPhone14,5", "", "17.0")
        assertEquals("A15", a15.first)
        assertTrue(a15.second.contains("IPA"))
    }
}
