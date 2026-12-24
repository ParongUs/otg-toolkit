package com.antigravity.otgtoolkit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.MainActivity
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.core.TerminalLaunchRequest
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentIosToolboxBinding
import com.antigravity.otgtoolkit.tools.IosDeviceReport
import com.antigravity.otgtoolkit.tools.IosInstalledApp
import kotlinx.coroutines.launch

class IosToolboxFragment : Fragment() {

    private var _binding: FragmentIosToolboxBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer
    private var lastReport: IosDeviceReport? = null

    private val ipaPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            installPickedIpa(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentIosToolboxBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.btnIosReadReport.setOnClickListener { loadIosReport() }

        binding.btnIosCopyReport.setOnClickListener {
            val text = lastReport?.rawSummary ?: binding.tvIosReportDetails.text.toString()
            val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("iOS Doğrulama Raporu", text))
            Toast.makeText(requireContext(), "iOS raporu kopyalandı", Toast.LENGTH_SHORT).show()
        }

        binding.btnIosTbPair.setOnClickListener {
            runAction("iOS Eşleştir (idevicepair pair)") {
                container.iosToolbox.runTool("idevicepair pair && idevicepair validate", ensureUsbmuxd = true) { l ->
                    activity?.runOnUiThread { appendLog(l) }
                }
            }
        }

        binding.btnIosTbRestart.setOnClickListener {
            confirmAction("iOS Yeniden Başlat", "Bağlı Apple cihazı yeniden başlatılsın mı?") {
                runAction("iOS Restart") {
                    container.iosToolbox.runTool("idevicediagnostics restart", ensureUsbmuxd = true) { l ->
                        activity?.runOnUiThread { appendLog(l) }
                    }
                }
            }
        }

        binding.btnIosTbShutdown.setOnClickListener {
            confirmAction("iOS Cihazı Kapat", "Bağlı Apple cihazı kapatılsın mı?") {
                runAction("iOS Shutdown") {
                    container.iosToolbox.runTool("idevicediagnostics shutdown", ensureUsbmuxd = true) { l ->
                        activity?.runOnUiThread { appendLog(l) }
                    }
                }
            }
        }

        binding.btnIosTbEnterRec.setOnClickListener {
            confirmAction("Recovery Moduna Gir", "Bağlı iOS cihazı Recovery moduna geçirilsin mi?") {
                runAction("Recovery Moduna Gir") {
                    container.iosToolbox.enterRecovery { l -> activity?.runOnUiThread { appendLog(l) } }
                }
            }
        }

        binding.btnIosTbExitRec.setOnClickListener {
            runAction("Recovery Modundan Çık (irecovery -n)") {
                container.iosToolbox.runTool("irecovery -n", ensureUsbmuxd = false) { l ->
                    activity?.runOnUiThread { appendLog(l) }
                }
            }
        }

        binding.btnIosTbDfuQuery.setOnClickListener {
            runAction("Recovery / DFU Sorgusu (irecovery -q)") {
                container.iosToolbox.runTool("irecovery -q", ensureUsbmuxd = false) { l ->
                    activity?.runOnUiThread { appendLog(l) }
                }
            }
        }

        binding.btnIosListApps.setOnClickListener { loadInstalledApps() }

        binding.btnIosInstallIpa.setOnClickListener {
            ipaPicker.launch(arrayOf("*/*"))
        }

        binding.btnIosBackup.setOnClickListener {
            confirmAction(
                "Tam iOS Yedeği",
                "Bağlı iOS cihazının tam yedeği /sdcard/OTGToolkit/iOS_Backups klasörüne alınacak. Devam edilsin mi?"
            ) {
                runAction("iOS Tam Yedekleme (idevicebackup2)") {
                    container.iosToolbox.createBackup { l -> activity?.runOnUiThread { appendLog(l) } }
                }
            }
        }

        binding.btnIosBackupInfo.setOnClickListener {
            runAction("iOS Yedek Bilgisi") {
                container.iosToolbox.inspectBackupInfo { l -> activity?.runOnUiThread { appendLog(l) } }
            }
        }

        binding.btnIosScreenshot.setOnClickListener {
            runAction("iOS Ekran Görüntüsü") {
                container.iosToolbox.captureScreenshot { l -> activity?.runOnUiThread { appendLog(l) } }
            }
        }

        binding.btnIosCrashLogs.setOnClickListener {
            runAction("iOS Crash Günlükleri") {
                container.iosToolbox.pullCrashReports { l -> activity?.runOnUiThread { appendLog(l) } }
            }
        }

        binding.btnIosSyslog.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val st = container.legacyIosKit.inspectState()
                if (!st.rootfsExtracted) {
                    Toast.makeText(requireContext(), "Önce Legacy iOS Kit sekmesinden ortamı kurun.", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val cmd = container.iosToolbox.buildLiveSyslogCommand()
                (activity as? MainActivity)?.openInTerminal(
                    TerminalLaunchRequest(
                        title = "iOS Canlı Syslog (idevicesyslog)",
                        command = cmd,
                        asRoot = true
                    )
                )
            }
        }

        binding.btnIosTbClearLog.setOnClickListener {
            binding.tvIosTbConsole.text = ""
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun loadIosReport() {
        binding.btnIosReadReport.isEnabled = false
        binding.tvIosDeviceSub.text = "usbmuxd & AppleSmartBattery okunuyor..."
        appendLog("\n=== iOS Doğrulama & Pil Raporu Okunuyor ===")

        viewLifecycleOwner.lifecycleScope.launch {
            val res = container.iosToolbox.readDeviceReport()
            val b = _binding ?: return@launch
            b.btnIosReadReport.isEnabled = true

            res.onSuccess { report ->
                lastReport = report
                b.tvIosDeviceTitle.text = "${report.deviceName} (${report.friendlyModel})"
                b.tvIosDeviceSub.text = "${report.productType} • Seri: ${report.serialNumber}"
                b.tvIosChipVersion.text = "iOS ${report.iosVersion}"
                b.tvIosChipRegion.text = "Bölge: ${report.regionInfo}"
                b.tvIosChipActivation.text = report.activationState

                val healthDisplay = if (report.batteryHealthPercent > 0) report.batteryHealthPercent else report.batteryChargePercent
                b.tvIosBatteryHealth.text = if (report.batteryHealthPercent > 0) "${report.batteryHealthPercent}%" else "%${report.batteryChargePercent}"
                b.pbIosBatteryHealth.progress = healthDisplay.coerceIn(0, 100)
                val healthColor = when {
                    healthDisplay >= 85 -> R.color.accent_green
                    healthDisplay >= 75 -> R.color.accent_amber
                    else -> R.color.accent_red
                }
                b.pbIosBatteryHealth.setIndicatorColor(ContextCompat.getColor(requireContext(), healthColor))
                b.tvIosBatteryHealth.setTextColor(ContextCompat.getColor(requireContext(), healthColor))

                val cyclesStr = if (report.batteryCycleCount >= 0) "${report.batteryCycleCount}" else "-"
                val capStr = if (report.batteryMaxMah > 0 && report.batteryDesignMah > 0) {
                    "${report.batteryMaxMah}/${report.batteryDesignMah} mAh"
                } else {
                    "-"
                }
                val tempStr = if (report.batteryTempC > 0) " • %.1f°C".format(report.batteryTempC) else ""
                b.tvIosBatteryMeta.text = "Şarj: %${report.batteryChargePercent}${if (report.isCharging) " ⚡" else ""} | Döngü: $cyclesStr\nKapasite: $capStr$tempStr"

                b.tvIosStoragePercent.text = "${report.storageUsedPercent}%"
                b.pbIosStorage.progress = report.storageUsedPercent
                b.tvIosStorageMeta.text = if (report.storageTotalGb > 0.0) {
                    "Kullanılan: %.1f GB\nToplam: %.1f GB".format(report.storageUsedGb, report.storageTotalGb)
                } else {
                    "Kullanılan: -\nToplam: -"
                }

                b.tvIosReportDetails.text = report.rawSummary
                appendLog("✅ Cihaz okundu: ${report.friendlyModel} (iOS ${report.iosVersion}, Döngü: $cyclesStr)")
            }.onFailure { err ->
                b.tvIosDeviceSub.text = "iOS cihazı algılanamadı"
                appendLog("❌ ${err.message}")
            }
        }
    }

    private fun loadInstalledApps() {
        appendLog("\n=== Kurulu iOS Uygulamaları Listeleniyor ===")
        viewLifecycleOwner.lifecycleScope.launch {
            val res = container.iosToolbox.listInstalledApps(includeSystem = false)
            val b = _binding ?: return@launch
            res.onSuccess { apps ->
                b.iosAppsContainer.removeAllViews()
                if (apps.isEmpty()) {
                    appendLog("Kullanıcı uygulaması bulunamadı.")
                    return@onSuccess
                }
                appendLog("✅ ${apps.size} kullanıcı uygulaması listelendi.")
                val ctx = requireContext()
                for (app in apps.take(50)) {
                    val row = TextView(ctx).apply {
                        text = "${app.displayName}  (v${app.version.ifEmpty { "?" }})\n${app.bundleId}"
                        setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                        textSize = 11.5f
                        typeface = android.graphics.Typeface.MONOSPACE
                        setBackgroundResource(R.drawable.bg_input_field)
                        setPadding(26, 20, 26, 20)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = 8 }
                        setOnClickListener { showIosAppDialog(app) }
                    }
                    b.iosAppsContainer.addView(row)
                }
            }.onFailure { err ->
                appendLog("❌ ${err.message}")
            }
        }
    }

    private fun showIosAppDialog(app: IosInstalledApp) {
        AlertDialog.Builder(requireContext())
            .setTitle(app.displayName)
            .setMessage("Bundle ID: ${app.bundleId}\nSürüm: ${app.version.ifEmpty { "-" }}\n\nBu uygulamayı cihazdan kaldırmak ister misiniz?")
            .setPositiveButton("Kaldır (Uninstall)") { _, _ ->
                runAction("Uygulama Kaldır: ${app.bundleId}") {
                    container.iosToolbox.uninstallApp(app.bundleId) { l -> activity?.runOnUiThread { appendLog(l) } }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun installPickedIpa(uri: Uri) {
        runAction("IPA Kurulumu") {
            container.iosToolbox.installIpaFromUri(uri) { l -> activity?.runOnUiThread { appendLog(l) } }
        }
    }

    private fun confirmAction(title: String, message: String, onConfirm: () -> Unit) {
        AlertDialog.Builder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Devam Et") { _, _ -> onConfirm() }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun runAction(title: String, block: suspend () -> Int) {
        appendLog("\n=== $title ===")
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val code = block()
                appendLog(if (code == 0) "✅ Tamamlandı" else "⚠ Çıkış kodu: $code")
            } catch (e: Exception) {
                appendLog("❌ Hata: ${e.message}")
            }
        }
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        b.tvIosTbConsole.append(line + "\n")
    }
}
