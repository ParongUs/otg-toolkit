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

            val modeStr = if (status.usesStdinMode) "stdin (mtk-su uyumlu)" else "-c parametresi"
            binding.tvRootDetails.text = buildString {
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

            binding.tvToolchainSummary.text = buildString {
                append("ADB v37.0.0      : ").append(if (adbOk) "✅ Hazır" else "❌ Bulunamadı").append('\n')
                append("Fastboot v37.0.0 : ").append(if (fbOk) "✅ Hazır" else "❌ Bulunamadı").append('\n')
                append("Odin (USB Loke)  : ✅ Hazır (Yerel USB + Chroot Heimdall)").append('\n')
                if (chrootState != null) {
                    append("Ubuntu ARM64     : ").append(if (chrootState.rootfsExtracted) "✅ Kurulu" else "⏳ Kurulmadı (iOS Kit sekmesinden kurun)").append('\n')
                    append("Legacy iOS Kit   : ").append(if (chrootState.likExtracted) "✅ Hazır" else "⏳ Kurulmadı").append('\n')
                    append("usbmuxd Daemon   : ").append(if (chrootState.usbmuxdRunning) "✅ Çalışıyor" else "○ Kapalı")
                } else {
                    append("Legacy iOS Kit   : Temp root bekleniyor (APK içine gömülü)")
                }
            }
        }
    }

    fun refreshUsbDevices() {
        val b = _binding ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val fromAndroid = container.usbInspector.scanAndroidUsbManager()
            val fromRoot = container.usbInspector.scanSysfsViaRoot(container.rootExecutor)

            // Merge deduplicating by VID:PID + path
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
                    val badgeColor = when (device.category) {
                        DeviceCategory.APPLE_DFU, DeviceCategory.APPLE_RECOVERY -> R.color.accent_purple
                        DeviceCategory.APPLE_NORMAL, DeviceCategory.SAMSUNG_ODIN -> R.color.accent_cyan
                        DeviceCategory.ANDROID_ADB -> R.color.accent_green
                        DeviceCategory.ANDROID_FASTBOOT -> R.color.accent_amber
                        else -> R.color.text_secondary
                    }
                    item.tvDeviceBadge.setTextColor(ContextCompat.getColor(requireContext(), badgeColor))

                    item.tvDeviceMeta.text = buildString {
                        append("VID:PID=").append(device.vidPidHex)
                        append(" | Yol=").append(device.devicePath)
                        append(" | Kaynak=").append(device.source)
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
                    b.usbDevicesContainer.addView(item.root)
                }
            }
        }
    }
}
