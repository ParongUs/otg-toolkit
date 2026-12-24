package com.antigravity.otgtoolkit.core

import android.content.Context
import com.antigravity.otgtoolkit.tools.AdbFastbootManager
import com.antigravity.otgtoolkit.tools.AndroidRootManager
import com.antigravity.otgtoolkit.tools.IosJailbreakManager
import com.antigravity.otgtoolkit.tools.IosToolboxManager
import com.antigravity.otgtoolkit.tools.LegacyIosKitManager
import com.antigravity.otgtoolkit.tools.OdinManager
import com.antigravity.otgtoolkit.tools.SamsungToolsManager

data class TerminalLaunchRequest(
    val title: String,
    val command: String,
    val asRoot: Boolean = true
)

class ToolkitContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val prefs = AppPrefs(appContext)
    val rootExecutor = RootExecutor(appContext, prefs)
    val usbInspector = UsbDeviceInspector(appContext)
    val adbFastboot = AdbFastbootManager(appContext, rootExecutor, prefs)
    val legacyIosKit = LegacyIosKitManager(appContext, rootExecutor, prefs)
    val odinManager = OdinManager(appContext, rootExecutor, legacyIosKit)
    val samsungTools = SamsungToolsManager(appContext, adbFastboot)
    val iosToolbox = IosToolboxManager(appContext, legacyIosKit)
    val androidRoot = AndroidRootManager(appContext, adbFastboot)
    val iosJailbreak = IosJailbreakManager(legacyIosKit, iosToolbox)

    companion object {
        @Volatile
        private var instance: ToolkitContainer? = null

        fun get(context: Context): ToolkitContainer {
            return instance ?: synchronized(this) {
                instance ?: ToolkitContainer(context).also { instance = it }
            }
        }
    }
}
