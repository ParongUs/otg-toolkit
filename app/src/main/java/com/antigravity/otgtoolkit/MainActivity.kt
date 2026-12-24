package com.antigravity.otgtoolkit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.core.RootStatus
import com.antigravity.otgtoolkit.core.TerminalLaunchRequest
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.core.UsbDeviceInspector
import com.antigravity.otgtoolkit.databinding.ActivityMainBinding
import com.antigravity.otgtoolkit.ui.AndroidToolsFragment
import com.antigravity.otgtoolkit.ui.DevicesFragment
import com.antigravity.otgtoolkit.ui.IosSuiteFragment
import com.antigravity.otgtoolkit.ui.SamsungSuiteFragment
import com.antigravity.otgtoolkit.ui.TerminalFragment
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    lateinit var container: ToolkitContainer
        private set

    private val devicesFragment = DevicesFragment()
    private val androidToolsFragment = AndroidToolsFragment()
    private val samsungSuiteFragment = SamsungSuiteFragment()
    private val iosSuiteFragment = IosSuiteFragment()
    private val terminalFragment = TerminalFragment()

    private var activeFragment: Fragment = devicesFragment
    private var activeNavId: Int = R.id.nav_devices

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (devicesFragment.isAdded) {
                devicesFragment.refreshUsbDevices()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = ToolkitContainer.get(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.fragmentContainer, terminalFragment, "terminal").hide(terminalFragment)
                .add(R.id.fragmentContainer, iosSuiteFragment, "ios").hide(iosSuiteFragment)
                .add(R.id.fragmentContainer, samsungSuiteFragment, "samsung").hide(samsungSuiteFragment)
                .add(R.id.fragmentContainer, androidToolsFragment, "android").hide(androidToolsFragment)
                .add(R.id.fragmentContainer, devicesFragment, "devices")
                .commit()
            activeFragment = devicesFragment
        }

        binding.navItemHome.setOnClickListener { selectNavTab(R.id.nav_devices) }
        binding.navItemAndroid.setOnClickListener { selectNavTab(R.id.nav_android) }
        binding.navItemSamsung.setOnClickListener { selectNavTab(R.id.nav_odin) }
        binding.navItemIos.setOnClickListener { selectNavTab(R.id.nav_ios) }
        binding.navItemTerminal.setOnClickListener { selectNavTab(R.id.nav_terminal) }

        binding.btnTopQuickAction.setOnClickListener { showQuickPowerMenu() }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            binding.floatingNavBar.visibility = if (imeVisible) View.GONE else View.VISIBLE
            ViewCompat.onApplyWindowInsets(v, insets)
        }

        updateFloatingNavAppearance(R.id.nav_devices)
        registerUsbReceiver()
        refreshRootPill()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED && devicesFragment.isAdded) {
            devicesFragment.refreshUsbDevices()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Exception) {
        }
    }

    private fun selectNavTab(navItemId: Int) {
        val (target, title) = when (navItemId) {
            R.id.nav_devices -> devicesFragment to "OTG Toolkit"
            R.id.nav_android -> androidToolsFragment to "ADB & Fastboot"
            R.id.nav_odin -> samsungSuiteFragment to "Samsung Suite"
            R.id.nav_ios -> iosSuiteFragment to "iOS Pro"
            R.id.nav_terminal -> terminalFragment to "Terminal"
            else -> devicesFragment to "OTG Toolkit"
        }
        activeNavId = navItemId
        binding.tvAppTitle.text = title
        updateFloatingNavAppearance(navItemId)
        switchFragment(target)
    }

    private fun updateFloatingNavAppearance(selectedId: Int) {
        val activeColor = ContextCompat.getColor(this, R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        data class NavSlot(val id: Int, val containerView: View, val icon: ImageView, val label: TextView)

        val slots = listOf(
            NavSlot(R.id.nav_devices, binding.navItemHome, binding.ivNavHome, binding.tvNavHome),
            NavSlot(R.id.nav_android, binding.navItemAndroid, binding.ivNavAndroid, binding.tvNavAndroid),
            NavSlot(R.id.nav_odin, binding.navItemSamsung, binding.ivNavSamsung, binding.tvNavSamsung),
            NavSlot(R.id.nav_ios, binding.navItemIos, binding.ivNavIos, binding.tvNavIos),
            NavSlot(R.id.nav_terminal, binding.navItemTerminal, binding.ivNavTerminal, binding.tvNavTerminal)
        )

        for (slot in slots) {
            val isSelected = slot.id == selectedId
            if (isSelected) {
                slot.containerView.setBackgroundResource(R.drawable.bg_miuix_nav_active_pill)
                slot.icon.imageTintList = ColorStateList.valueOf(activeColor)
                slot.label.setTextColor(activeColor)
                slot.label.typeface = Typeface.DEFAULT_BOLD
            } else {
                slot.containerView.background = null
                slot.icon.imageTintList = ColorStateList.valueOf(inactiveColor)
                slot.label.setTextColor(inactiveColor)
                slot.label.typeface = Typeface.DEFAULT
            }
        }
    }

    private fun showQuickPowerMenu() {
        val items = arrayOf(
            "USB & Temp Root Yeniden Tara",
            "SELinux Permissive (setenforce 0)",
            "ADB Sunucusunu Yeniden Başlat",
            "usbmuxd Servisini Yeniden Başlat",
            "Bağlı Android: Download Mode (Odin)",
            "Bağlı Android: Recovery Mode"
        )
        AlertDialog.Builder(this)
            .setTitle("Hızlı Kontroller")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        if (devicesFragment.isAdded) devicesFragment.refreshAllFromHeader()
                        Toast.makeText(this, "Sistem ve USB yeniden taranıyor...", Toast.LENGTH_SHORT).show()
                    }
                    1 -> lifecycleScope.launch {
                        val res = container.rootExecutor.setSelinuxPermissive()
                        Toast.makeText(this@MainActivity, "SELinux: ${res.output.trim()}", Toast.LENGTH_SHORT).show()
                        if (devicesFragment.isAdded) devicesFragment.refreshAllFromHeader()
                    }
                    2 -> lifecycleScope.launch {
                        container.adbFastboot.runAdb("kill-server")
                        container.adbFastboot.runAdb("start-server")
                        Toast.makeText(this@MainActivity, "ADB sunucusu sıfırlandı", Toast.LENGTH_SHORT).show()
                    }
                    3 -> lifecycleScope.launch {
                        container.legacyIosKit.startUsbmuxd()
                        Toast.makeText(this@MainActivity, "usbmuxd başlatıldı", Toast.LENGTH_SHORT).show()
                    }
                    4 -> lifecycleScope.launch {
                        val code = container.samsungTools.rebootToMode("download") {}
                        Toast.makeText(
                            this@MainActivity,
                            if (code == 0) "Download Mode komutu gönderildi" else "ADB cihazı bulunamadı",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    5 -> lifecycleScope.launch {
                        val code = container.samsungTools.rebootToMode("recovery") {}
                        Toast.makeText(
                            this@MainActivity,
                            if (code == 0) "Recovery komutu gönderildi" else "ADB cihazı bulunamadı",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .show()
    }

    private fun switchFragment(target: Fragment) {
        if (target == activeFragment) return
        supportFragmentManager.beginTransaction()
            .hide(activeFragment)
            .show(target)
            .commit()
        activeFragment = target
    }

    fun navigateToNavItem(navItemId: Int, subTabIndex: Int? = null) {
        selectNavTab(navItemId)
        if (subTabIndex != null) {
            when (navItemId) {
                R.id.nav_odin -> samsungSuiteFragment.selectTab(subTabIndex)
                R.id.nav_ios -> iosSuiteFragment.selectTab(subTabIndex)
            }
        }
    }

    fun openInTerminal(request: TerminalLaunchRequest) {
        selectNavTab(R.id.nav_terminal)
        terminalFragment.launchSession(request)
    }

    fun updateUsbBadgeCount(count: Int) {
        if (count > 0) {
            binding.tvUsbNavBadge.visibility = View.VISIBLE
            binding.tvUsbNavBadge.text = count.toString()
        } else {
            binding.tvUsbNavBadge.visibility = View.GONE
        }
    }

    fun updateRootPill(status: RootStatus) {
        if (status.hasRoot) {
            binding.tvHeaderRootBadge.text = "● ${status.rootBinary.substringAfterLast('/')}"
            binding.tvHeaderRootBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            binding.tvHeaderRootBadge.setBackgroundResource(R.drawable.bg_pill_green)
        } else {
            binding.tvHeaderRootBadge.text = "● Root Yok"
            binding.tvHeaderRootBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
            binding.tvHeaderRootBadge.setBackgroundResource(R.drawable.bg_pill_red)
        }
    }

    fun refreshRootPill() {
        lifecycleScope.launch {
            val status = container.rootExecutor.probeRootStatus()
            updateRootPill(status)
        }
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(UsbDeviceInspector.ACTION_USB_PERMISSION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(usbReceiver, filter)
        }
    }
}
