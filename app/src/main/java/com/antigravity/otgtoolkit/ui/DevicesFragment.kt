package com.antigravity.otgtoolkit.ui

import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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

        val manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        binding.tvMiuixHostModel.text = "$manufacturer ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"

        binding.heroStatusCard.setOnClickListener {
            Toast.makeText(requireContext(), "Temp Root ve USB cihazları taranıyor...", Toast.LENGTH_SHORT).show()
            refreshAll()
        }

        binding.rowSelinux.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("SELinux Permissive")
                .setMessage("USB ve Chroot erişimi için SELinux geçici olarak Permissive (setenforce 0) yapılsın mı?")
                .setPositiveButton("Uygula") { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        val res = container.rootExecutor.setSelinuxPermissive()
                        Toast.makeText(
                            requireContext(),
                            if (res.exitCode == 0) "SELinux: ${res.output.trim()}" else "Değiştirilemedi: ${res.output.trim()}",
                            Toast.LENGTH_SHORT
                        ).show()
                        refreshRootAndToolchain()
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }

        binding.rowCustomRoot.setOnClickListener { showCustomRootDialog() }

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

        binding.btnScanUsb.setOnClickListener {
            refreshUsbDevices()
        }

        refreshAll()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    fun refreshAllFromHeader() {
        if (_binding != null && isAdded) {
            refreshAll()
        }
    }

    private fun showCustomRootDialog() {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            setText(container.prefs.customRootCommand)
            hint = "Boş=otomatik (örn: /data/local/tmp/mtk-su)"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(48, 32, 48, 32)
        }
        AlertDialog.Builder(ctx)
            .setTitle("Özel su / Temp Root Yolu")
            .setView(input)
            .setPositiveButton("Kaydet & Test Et") { _, _ ->
                container.prefs.customRootCommand = input.text.toString().trim()
                refreshAll()
            }
            .setNeutralButton("Otomatik") { _, _ ->
                container.prefs.customRootCommand = ""
                refreshAll()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun refreshAll() {
        refreshRootAndToolchain()
        refreshUsbDevices()
    }

    private fun refreshRootAndToolchain() {
        viewLifecycleOwner.lifecycleScope.launch {
            val status = container.rootExecutor.probeRootStatus()
            (activity as? MainActivity)?.updateRootPill(status)

            val b = _binding ?: return@launch
            if (status.hasRoot) {
                b.heroStatusCard.setBackgroundResource(R.drawable.bg_miuix_hero_green)
                b.ivHeroStatusIcon.setImageResource(R.drawable.ic_check_circle_hero)
                b.tvHeroStatusTitle.text = "Çalışıyor [Temp Root]"
                b.tvHeroStatusVersion.text = "Sürüm: 2.1.0"
                b.tvHeroStatusVersion.setTextColor(0xFFCBEBD6.toInt())
                b.tvHeroStatusTag.text = status.rootBinary.substringAfterLast('/')
                b.tvHeroStatusTag.setBackgroundResource(R.drawable.bg_pill_green)
                b.tvHeroStatusTag.setTextColor(0xFFA7F3C5.toInt())
                val modeStr = if (status.usesStdinMode) "stdin (mtk-su)" else "-c modu"
                b.tvHeroStatusMode.text = "$modeStr • ${status.deviceAbi}"
            } else {
                b.heroStatusCard.setBackgroundResource(R.drawable.bg_miuix_hero_red)
                b.ivHeroStatusIcon.setImageResource(R.drawable.ic_warning_circle_hero)
                b.tvHeroStatusTitle.text = "Temp Root Bulunamadı"
                b.tvHeroStatusVersion.text = "Sürüm: 2.1.0"
                b.tvHeroStatusVersion.setTextColor(0xFFF5C6CB.toInt())
                b.tvHeroStatusTag.text = "Root Yok"
                b.tvHeroStatusTag.setBackgroundResource(R.drawable.bg_pill_red)
                b.tvHeroStatusTag.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_red))
                b.tvHeroStatusMode.text = "Sınırlı USB modu • Dokunup yeniden dene"
            }

            val customPath = container.prefs.customRootCommand
            b.tvMiuixCustomRoot.text = if (customPath.isBlank()) {
                "Otomatik (${status.rootBinary}) — düzenlemek için dokunun"
            } else {
                "$customPath — düzenlemek için dokunun"
            }

            b.tvMiuixRootKernel.text = buildString {
                append(status.rootBinary)
                append(" • ").append(status.deviceAbi)
                append(" • ").append(if (status.usbBusAccessible) "/dev/bus/usb hazır" else "USB bus kısıtlı")
            }

            b.tvMiuixSelinux.text = when {
                status.selinuxMode.equals("Permissive", ignoreCase = true) -> "Serbest (Permissive)"
                status.selinuxMode.equals("Enforcing", ignoreCase = true) -> "Etkin (Enforcing) — Permissive yapmak için dokunun"
                else -> status.selinuxMode
            }

            val (adbOk, fbOk) = container.adbFastboot.areBinariesAvailable()
            val chrootState = if (status.hasRoot) container.legacyIosKit.inspectState() else null

            b.tvMiuixToolchain.text = buildString {
                append(if (adbOk && fbOk) "ADB/FB Hazır" else "ADB/FB Eksik")
                append(" • Odin/Samsung Hazır")
                if (chrootState != null) {
                    append("\nUbuntu ARM64: ").append(if (chrootState.rootfsExtracted) "Kurulu" else "Kurulmadı")
                    append(" • usbmuxd: ").append(if (chrootState.usbmuxdRunning) "Aktif" else "Kapalı")
                } else {
                    append("\nUbuntu ARM64 & iOS Pro: Temp root bekleniyor")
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

            (activity as? MainActivity)?.updateUsbBadgeCount(merged.size)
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
                        DeviceCategory.APPLE_DFU, DeviceCategory.APPLE_RECOVERY, DeviceCategory.APPLE_NORMAL ->
                            R.color.accent_purple to R.drawable.bg_pill_purple
                        DeviceCategory.SAMSUNG_ODIN -> R.color.accent_blue to R.drawable.bg_pill_blue
                        DeviceCategory.ANDROID_ADB -> R.color.accent_green to R.drawable.bg_pill_green
                        DeviceCategory.ANDROID_FASTBOOT -> R.color.accent_amber to R.drawable.bg_pill_amber
                        else -> R.color.text_secondary to R.drawable.bg_pill_neutral
                    }
                    item.tvDeviceBadge.setTextColor(ContextCompat.getColor(requireContext(), badgeColor))
                    item.tvDeviceBadge.setBackgroundResource(badgeBg)

                    item.tvDeviceMeta.text = buildString {
                        append("VID:PID=").append(device.vidPidHex)
                        append(" • ").append(device.devicePath)
                        append(" • ").append(device.source)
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
