package com.antigravity.otgtoolkit.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.MainActivity
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.core.DetectedUsbDevice
import com.antigravity.otgtoolkit.core.DeviceCategory
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentDevicesBinding
import com.antigravity.otgtoolkit.databinding.ItemUsbDeviceBinding
import kotlinx.coroutines.launch

class DevicesFragment : Fragment() {

    private var _binding: FragmentDevicesBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDevicesBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.etCustomRootCmd.setText(container.prefs.customRootCommand)

        binding.cardQuickSamsung.setOnClickListener {
            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_odin, 0)
        }
        binding.cardQuickIos.setOnClickListener {
            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_ios, 0)
        }
        binding.cardQuickAdb.setOnClickListener {
            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_android)
        }
        binding.cardQuickTerminal.setOnClickListener {
            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_terminal)
        }

        binding.btnRefreshRoot.setOnClickListener {
            refreshAll()
        }

        binding.btnSaveRootCmd.setOnClickListener {
            container.prefs.customRootCommand = binding.etCustomRootCmd.text.toString().trim()
            Toast.makeText(requireContext(), "Root komutu kaydedildi, test ediliyor...", Toast.LENGTH_SHORT).show()
            refreshAll()
        }

        binding.btnSelinuxPermissive.setOnClickListener {
            lifecycleScope.launch {
                val res = container.rootExecutor.setSelinuxPermissive()
                Toast.makeText(
                    requireContext(),
                    if (res.exitCode == 0) "SELinux: ${res.output.trim()}" else "Değiştirilemedi: ${res.output.trim()}",
                    Toast.LENGTH_SHORT
                ).show()
                refreshRootAndToolchain()
            }
        }

        binding.btnScanUsb.setOnClickListener {
            refreshUsbDevices()
        }

        refreshAll()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun refreshAll() {
        refreshRootAndToolchain()
        refreshUsbDevices()
    }

    private fun refreshRootAndToolchain() {
        viewLifecycleOwner.lifecycleScope.launch {
            binding.tvRootDetails.text = "Temp root ve sistem özellikleri test ediliyor..."
            val status = container.rootExecutor.probeRootStatus()
            (activity as? MainActivity)?.updateRootPill(status)

            val b = _binding ?: return@launch
            b.tvStatSelinux.text = "SELinux: ${status.selinuxMode}"
            val seColor = if (status.selinuxMode.equals("Permissive", ignoreCase = true)) {
                R.color.accent_green
            } else {
                R.color.accent_amber
            }
            b.tvStatSelinux.setTextColor(ContextCompat.getColor(requireContext(), seColor))

            val modeStr = if (status.usesStdinMode) "stdin (mtk-su uyumlu)" else "-c parametresi"
            b.tvRootDetails.text = buildString {
                append("Temp Root : ").append(if (status.hasRoot) "✅ AKTİF" else "❌ BULUNAMADI").append('\n')
                append("Root Yolu : ").append(status.rootBinary).append(" (").append(modeStr).append(")\n")
                append("Kimlik    : ").append(status.idOutput).append('\n')
                append("SELinux   : ").append(status.selinuxMode).append('\n')
                append("/dev/bus  : ").append(if (status.usbBusAccessible) "✅ Erişilebilir" else "⚠ Erişim yok").append('\n')
                append("Chroot    : ").append(status.chrootBinary).append(" | CPU ABI: ").append(status.deviceAbi)
            }

            val (adbOk, fbOk) = container.adbFastboot.areBinariesAvailable()
            val chrootState = if (status.hasRoot) {
                container.legacyIosKit.inspectState()
            } else {
                null
            }

            b.tvStatChroot.text = when {
                chrootState == null -> "Chroot: Root Yok"
                chrootState.rootfsExtracted -> "Chroot: Hazır"
                else -> "Chroot: Kurulmadı"
            }

            b.tvToolchainSummary.text = buildString {
                append("ADB & Fastboot   : ").append(if (adbOk && fbOk) "✅ v37.0.0 Hazır" else "⚠ Eksik").append('\n')
                append("Samsung Suite    : ✅ Tanılama + Paketler + Odin/Heimdall\n")
                if (chrootState != null) {
                    append("Ubuntu ARM64     : ").append(if (chrootState.rootfsExtracted) "✅ Kurulu" else "⏳ Kurulmadı (iOS Pro -> Legacy iOS Kit)").append('\n')
                    append("iOS Pro & LIK    : ").append(if (chrootState.likExtracted) "✅ Hazır" else "⏳ Kurulmadı").append('\n')
                    append("usbmuxd Daemon   : ").append(if (chrootState.usbmuxdRunning) "✅ Çalışıyor" else "○ Kapalı")
                } else {
                    append("iOS Pro & LIK    : Temp root bekleniyor (APK içine gömülü)")
                }
            }
        }
    }

    fun refreshUsbDevices() {
        val b = _binding ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val fromAndroid = container.usbInspector.scanAndroidUsbManager()
            val fromRoot = container.usbInspector.scanSysfsViaRoot(container.rootExecutor)

            val merged = mutableListOf<DetectedUsbDevice>()
            merged.addAll(fromAndroid)
            val existingKeys = fromAndroid.map { "${it.vidPidHex}_${it.devicePath}" }.toMutableSet()
            for (dev in fromRoot) {
                val key = "${dev.vidPidHex}_${dev.devicePath}"
                if (key !in existingKeys) {
                    merged.add(dev)
                    existingKeys.add(key)
                }
            }

            b.tvStatUsbCount.text = "USB: ${merged.size} Cihaz"
            b.usbDevicesContainer.removeAllViews()
            if (merged.isEmpty()) {
                b.tvNoUsbDevices.visibility = View.VISIBLE
            } else {
                b.tvNoUsbDevices.visibility = View.GONE
                val inflater = LayoutInflater.from(requireContext())
                for (device in merged) {
                    val item = ItemUsbDeviceBinding.inflate(inflater, b.usbDevicesContainer, false)
                    item.tvDeviceName.text = "${device.manufacturer} — ${device.productName}"
                    item.tvDeviceBadge.text = device.category.label
                    val (badgeColor, badgeBg) = when (device.category) {
                        DeviceCategory.APPLE_DFU, DeviceCategory.APPLE_RECOVERY -> R.color.accent_purple to R.drawable.bg_pill_purple
                        DeviceCategory.APPLE_NORMAL -> R.color.accent_purple to R.drawable.bg_pill_purple
                        DeviceCategory.SAMSUNG_ODIN -> R.color.accent_blue to R.drawable.bg_pill_blue
                        DeviceCategory.ANDROID_ADB -> R.color.accent_green to R.drawable.bg_pill_green
                        DeviceCategory.ANDROID_FASTBOOT -> R.color.accent_amber to R.drawable.bg_pill_amber
                        else -> R.color.text_secondary to R.drawable.bg_pill_neutral
                    }
                    item.tvDeviceBadge.setTextColor(ContextCompat.getColor(requireContext(), badgeColor))
                    item.tvDeviceBadge.setBackgroundResource(badgeBg)

                    item.tvDeviceMeta.text = buildString {
                        append("VID:PID=").append(device.vidPidHex)
                        append(" | Yol=").append(device.devicePath)
                        append(" | ").append(device.source)
                        if (device.serial.isNotEmpty()) {
                            append("\nSeri: ").append(device.serial)
                        }
                    }

                    if (device.androidUsbDevice != null && !device.hasAndroidPermission) {
                        item.btnRequestUsbPerm.visibility = View.VISIBLE
                        item.btnRequestUsbPerm.setOnClickListener {
                            container.usbInspector.requestPermission(device.androidUsbDevice)
                        }
                    } else {
                        item.btnRequestUsbPerm.visibility = View.GONE
                    }

                    // Contextual quick-jump button for detected device type
                    val quickTarget: Pair<String, () -> Unit>? = when (device.category) {
                        DeviceCategory.SAMSUNG_ODIN -> "Odin Aç" to {
                            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_odin, 1)
                        }
                        DeviceCategory.APPLE_NORMAL -> "iOS Pro Aç" to {
                            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_ios, 0)
                        }
                        DeviceCategory.APPLE_DFU, DeviceCategory.APPLE_RECOVERY -> "Legacy iOS Kit" to {
                            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_ios, 1)
                        }
                        DeviceCategory.ANDROID_ADB -> {
                            val isSamsung = device.manufacturer.contains("Samsung", ignoreCase = true) ||
                                device.vidPidHex.startsWith("04e8:", ignoreCase = true)
                            if (isSamsung) {
                                "Samsung Araçları" to {
                                    (activity as? MainActivity)?.navigateToNavItem(R.id.nav_odin, 0)
                                }
                            } else {
                                "ADB Tools" to {
                                    (activity as? MainActivity)?.navigateToNavItem(R.id.nav_android)
                                }
                            }
                        }
                        DeviceCategory.ANDROID_FASTBOOT -> "Fastboot Aç" to {
                            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_android)
                        }
                        else -> null
                    }

                    if (quickTarget != null) {
                        item.btnQuickOpenTool.visibility = View.VISIBLE
                        item.btnQuickOpenTool.text = quickTarget.first
                        item.btnQuickOpenTool.setOnClickListener { quickTarget.second() }
                    } else {
                        item.btnQuickOpenTool.visibility = View.GONE
                    }

                    b.usbDevicesContainer.addView(item.root)
                }
            }
        }
    }
}
