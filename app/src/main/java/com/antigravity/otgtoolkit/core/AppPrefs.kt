package com.antigravity.otgtoolkit.core

import android.content.Context
import android.content.SharedPreferences

class AppPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("otg_toolkit_prefs", Context.MODE_PRIVATE)

    var customRootCommand: String
        get() = prefs.getString(KEY_ROOT_CMD, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ROOT_CMD, value.trim()).apply()

    var useRootForAdbFastboot: Boolean
        get() = prefs.getBoolean(KEY_USE_ROOT_ADB, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_ROOT_ADB, value).apply()

    var disableLikUsbmuxd: Boolean
        get() = prefs.getBoolean(KEY_DISABLE_LIK_USBMUXD, false)
        set(value) = prefs.edit().putBoolean(KEY_DISABLE_LIK_USBMUXD, value).apply()

    var useLikOldMenu: Boolean
        get() = prefs.getBoolean(KEY_LIK_OLD_MENU, true)
        set(value) = prefs.edit().putBoolean(KEY_LIK_OLD_MENU, value).apply()

    companion object {
        private const val KEY_ROOT_CMD = "custom_root_cmd"
        private const val KEY_USE_ROOT_ADB = "use_root_adb_fastboot"
        private const val KEY_DISABLE_LIK_USBMUXD = "disable_lik_usbmuxd"
        private const val KEY_LIK_OLD_MENU = "lik_use_old_menu"
    }
}
