package com.antigravity.otgtoolkit.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChrootFilePathTest {

    @Test
    fun resolveChrootPathFromDocId_mapsPrimaryStorageAndRawDownloads() {
        assertEquals(
            "/mnt/sdcard/Download/iPhone4,1_6.1.3_10B329_Restore.ipsw",
            LegacyIosKitManager.resolveChrootPathFromDocId(
                "com.android.externalstorage.documents",
                "primary:Download/iPhone4,1_6.1.3_10B329_Restore.ipsw"
            )
        )
        assertEquals(
            "/mnt/sdcard/Download/test.ipsw",
            LegacyIosKitManager.resolveChrootPathFromDocId(
                "com.android.providers.downloads.documents",
                "raw:/storage/emulated/0/Download/test.ipsw"
            )
        )
        assertNull(
            LegacyIosKitManager.resolveChrootPathFromDocId(
                "com.android.providers.downloads.documents",
                "msf:12345"
            )
        )
    }

    @Test
    fun mapHostPathToChroot_handlesEmulatedAndSdcardPrefixes() {
        assertEquals(
            "/mnt/sdcard/Documents/blob.shsh",
            LegacyIosKitManager.mapHostPathToChroot("/storage/emulated/0/Documents/blob.shsh")
        )
        assertEquals(
            "/mnt/sdcard/test.ipsw",
            LegacyIosKitManager.mapHostPathToChroot("/sdcard/test.ipsw")
        )
        assertNull(LegacyIosKitManager.mapHostPathToChroot("/data/local/tmp/file.bin"))
    }
}
