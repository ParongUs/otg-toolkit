package com.antigravity.otgtoolkit.ui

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
import com.antigravity.otgtoolkit.core.UiAnimations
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

        binding.btnScanUsb.setOnClickListener {
            UiAnimations.pulse(it)
            refreshUsbDevices()
        }

        binding.btnRefreshEnv.setOnClickListener {
            UiAnimations.pulse(it)
            refreshAll()
        }

        binding.tileTempRoot.setOnClickListener {
            showCustomRootDialog()
        }

        binding.tileSelinux.setOnClickListener {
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
                        refreshEnvironment()
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }

        binding.tileChroot.setOnClickListener {
            (activity as? MainActivity)?.navigateToNavItem(R.id.nav_ios, 2)
        }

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

        UiAnimations.applyPressScale(
            binding.cardQuickSamsung,
            binding.cardQuickIos,
            binding.cardQuickAdb,
            binding.cardQuickTerminal,
            binding.tileTempRoot,
            binding.tileSelinux,
            binding.tileChroot,
            binding.btnScanUsb
        )

        // Subtle staggered card entrance
        val rootCol = (binding.root as? android.widget.ScrollView)?.getChildAt(0) as? android.view.ViewGroup
        if (rootCol != null) {
            for (i in 0 until rootCol.childCount) {
                UiAnimations.entranceFadeUp(rootCol.getChildAt(i), delayMs = i * 45L)
            }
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
            .setTitle("Temp Root / su Yolu")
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
        refreshEnvironment()
        refreshUsbDevices()
    }

    private fun refreshEnvironment() {
        viewLifecycleOwner.lifecycleScope.launch {
            val status = container.rootExecutor.probeRootStatus()
            (activity as? MainActivity)?.updateRootPill(status)

            val b = _binding ?: return@launch
            if (status.hasRoot) {
                b.tvTileRootVal.text = status.rootBinary.substringAfterLast('/')
                b.tvTileRootVal.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_green))
            } else {
                b.tvTileRootVal.text = "Yok"
                b.tvTileRootVal.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_red))
            }

            b.tvTileSelinuxVal.text = status.selinuxMode
            val seColor = if (status.selinuxMode.equals("Permissive", ignoreCase = true)) {
                R.color.accent_green
            } else {
                R.color.accent_amber
            }
            b.tvTileSelinuxVal.setTextColor(ContextCompat.getColor(requireContext(), seColor))

            val chrootState = if (status.hasRoot) container.legacyIosKit.inspectState() else null
            b.tvTileChrootVal.text = when {
                chrootState == null -> "Root Yok"
                chrootState.rootfsExtracted -> if (chrootState.usbmuxdRunning) "Aktif" else "Hazır"
                else -> "Kurulmadı"
            }
            val chrootColor = if (chrootState?.rootfsExtracted == true) R.color.accent_purple else R.color.text_secondary
            b.tvTileChrootVal.setTextColor(ContextCompat.getColor(requireContext(), chrootColor))

            val (adbOk, fbOk) = container.adbFastboot.areBinariesAvailable()
            val modeLabel = if (status.usesStdinMode) "stdin" else "-c"
            b.tvEnvFootnote.text =
                "ADB/FB v37.0.0: ${if (adbOk && fbOk) "Hazır" else "Eksik"} • " +
                    "Root: ${status.rootBinary} ($modeLabel) • ${status.deviceAbi}"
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
            b.tvUsbHubSubtitle.text = if (merged.isEmpty()) {
                "Bağlı cihaz bekleniyor • ADB / Odin / iOS"
            } else {
                "${merged.size} USB OTG cihazı algılandı"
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
                        DeviceCategory.APPLE_DFU, DeviceCategory.APPLE_RECOVERY -> "Jailbreak / DFU" to {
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

                    UiAnimations.entranceFadeUp(item.root, delayMs = 30L, distanceDp = 6f)
                    b.usbDevicesContainer.addView(item.root)
                }
            }
        }
    }
}
