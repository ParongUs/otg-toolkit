package com.antigravity.otgtoolkit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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

        binding.bottomNav.setOnItemSelectedListener { item ->
            val target = when (item.itemId) {
                R.id.nav_devices -> devicesFragment
                R.id.nav_android -> androidToolsFragment
                R.id.nav_odin -> samsungSuiteFragment
                R.id.nav_ios -> iosSuiteFragment
                R.id.nav_terminal -> terminalFragment
                else -> devicesFragment
            }
            switchFragment(target)
            true
        }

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

    private fun switchFragment(target: Fragment) {
        if (target == activeFragment) return
        supportFragmentManager.beginTransaction()
            .hide(activeFragment)
            .show(target)
            .commit()
        activeFragment = target
    }

    fun navigateToNavItem(navItemId: Int, subTabIndex: Int? = null) {
        binding.bottomNav.selectedItemId = navItemId
        if (subTabIndex != null) {
            when (navItemId) {
                R.id.nav_odin -> samsungSuiteFragment.selectTab(subTabIndex)
                R.id.nav_ios -> iosSuiteFragment.selectTab(subTabIndex)
            }
        }
    }

    fun openInTerminal(request: TerminalLaunchRequest) {
        binding.bottomNav.selectedItemId = R.id.nav_terminal
        switchFragment(terminalFragment)
        terminalFragment.launchSession(request)
    }

    fun updateRootPill(status: RootStatus) {
        if (status.hasRoot) {
            binding.tvRootPill.text = "● ROOT: ${status.rootBinary.substringAfterLast('/')}"
            binding.tvRootPill.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            binding.tvRootPill.setBackgroundResource(R.drawable.bg_pill_green)
        } else {
            binding.tvRootPill.text = "● ROOT YOK"
            binding.tvRootPill.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
            binding.tvRootPill.setBackgroundResource(R.drawable.bg_pill_red)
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
