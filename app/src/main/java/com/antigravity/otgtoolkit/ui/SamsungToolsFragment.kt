package com.antigravity.otgtoolkit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentSamsungToolsBinding
import com.antigravity.otgtoolkit.tools.PackageFilter
import com.antigravity.otgtoolkit.tools.SamsungDeviceInfo
import kotlinx.coroutines.launch

class SamsungToolsFragment : Fragment() {

    private var _binding: FragmentSamsungToolsBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer
    private var lastInfo: SamsungDeviceInfo? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSamsungToolsBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.btnSamReadInfo.setOnClickListener { loadSamsungInfo() }

        binding.btnSamCopyInfo.setOnClickListener {
            val summary = lastInfo?.rawSummary ?: binding.tvSamFirmwareDetails.text.toString()
            val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Samsung Cihaz Raporu", summary))
            Toast.makeText(requireContext(), "Samsung raporu kopyalandı", Toast.LENGTH_SHORT).show()
        }

        binding.btnSamDownloadMode.setOnClickListener {
            confirmAndReboot("Download Mode (Odin)", "download")
        }

        binding.btnSamRecoveryMode.setOnClickListener {
            confirmAndReboot("Recovery Mode", "recovery")
        }

        binding.btnSamRebootNormal.setOnClickListener {
            confirmAndReboot("Normal Yeniden Başlatma", "")
        }

        binding.btnSamDiagnostics.setOnClickListener {
            appendLog("\n=== Donanım & Sistem Tanılama ===")
            viewLifecycleOwner.lifecycleScope.launch {
                container.samsungTools.runHardwareDiagnostics { line ->
                    activity?.runOnUiThread { appendLog(line) }
                }
            }
        }

        binding.btnSamScreenshot.setOnClickListener {
            appendLog("\n=== Ekran Görüntüsü ===")
            viewLifecycleOwner.lifecycleScope.launch {
                val res = container.samsungTools.captureScreenshot { line ->
                    activity?.runOnUiThread { appendLog(line) }
                }
                res.onSuccess { file ->
                    appendLog("✅ Kaydedildi: ${file.absolutePath}")
                    Toast.makeText(requireContext(), "Kaydedildi: ${file.name}", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    appendLog("❌ ${err.message}")
                }
            }
        }

        binding.btnSamLoadPackages.setOnClickListener { loadPackages() }
        binding.etSamPkgSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                loadPackages()
                true
            } else {
                false
            }
        }

        binding.chipGroupPkgFilter.setOnCheckedStateChangeListener { _, _ ->
            if (binding.samPackagesContainer.childCount > 0) {
                loadPackages()
            }
        }

        binding.btnSamClearLog.setOnClickListener {
            binding.tvSamConsole.text = ""
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun selectedFilter(): PackageFilter = when (binding.chipGroupPkgFilter.checkedChipId) {
        R.id.chipPkgSystem -> PackageFilter.SYSTEM
        R.id.chipPkgDisabled -> PackageFilter.DISABLED
        R.id.chipPkgAll -> PackageFilter.ALL
        else -> PackageFilter.USER
    }

    private fun loadSamsungInfo() {
        binding.btnSamReadInfo.isEnabled = false
        binding.tvSamSubtitle.text = "ADB üzerinden cihaz bilgileri okunuyor..."
        appendLog("\n=== Samsung Cihaz Bilgisi Okunuyor ===")

        viewLifecycleOwner.lifecycleScope.launch {
            val result = container.samsungTools.readDeviceInfo()
            val b = _binding ?: return@launch
            b.btnSamReadInfo.isEnabled = true

            result.onSuccess { info ->
                lastInfo = info
                b.tvSamModelTitle.text = "${info.manufacturer} ${info.model}"
                b.tvSamSubtitle.text = "${info.productName} • Android ${info.androidVersion} • Yama ${info.securityPatch}"
                b.tvSamChipCsc.text = "CSC: ${info.salesCode}/${info.countryCode}"
                b.tvSamChipOneUi.text = info.oneUiVersion
                b.tvSamChipKnox.text = "Knox: ${info.warrantyBit.substringBefore(" ")}"

                b.tvSamBatteryPercent.text = "${info.batteryLevel}%"
                b.pbSamBattery.progress = info.batteryLevel
                val batColor = when {
                    info.batteryLevel >= 50 -> R.color.accent_green
                    info.batteryLevel >= 20 -> R.color.accent_amber
                    else -> R.color.accent_red
                }
                b.pbSamBattery.setIndicatorColor(ContextCompat.getColor(requireContext(), batColor))
                b.tvSamBatteryPercent.setTextColor(ContextCompat.getColor(requireContext(), batColor))
                b.tvSamBatteryMeta.text =
                    "Sağlık: ${info.batteryHealth}\n" +
                        "%.1f°C • ${info.batteryVoltageMv}mV • Döngü: ${info.batteryCycles}".format(info.batteryTempC)

                b.tvSamStoragePercent.text = "${info.storageUsedPercent}%"
                b.pbSamStorage.progress = info.storageUsedPercent
                b.tvSamStorageMeta.text = if (info.storageTotalGb > 0.0) {
                    "Kullanılan: %.1f GB\nToplam: %.1f GB".format(info.storageUsedGb, info.storageTotalGb)
                } else {
                    "Kullanılan: -\nToplam: -"
                }

                b.tvSamFirmwareDetails.text = info.rawSummary
                appendLog("✅ Cihaz okundu: ${info.manufacturer} ${info.model} (CSC: ${info.salesCode})")
            }.onFailure { err ->
                b.tvSamSubtitle.text = "Yetkili ADB cihazı algılanamadı"
                appendLog("❌ ${err.message}")
            }
        }
    }

    private fun loadPackages() {
        val filter = selectedFilter()
        val query = binding.etSamPkgSearch.text.toString().trim()
        binding.btnSamLoadPackages.isEnabled = false
        binding.tvSamPackagesHint.text = "Paketler listeleniyor (${filter.label})..."

        viewLifecycleOwner.lifecycleScope.launch {
            val res = container.samsungTools.listPackages(filter, query)
            val b = _binding ?: return@launch
            b.btnSamLoadPackages.isEnabled = true

            res.onSuccess { pkgs ->
                b.tvSamPkgCount.text = "${pkgs.size} paket"
                b.samPackagesContainer.removeAllViews()
                val displayLimit = 60
                val shown = pkgs.take(displayLimit)
                if (shown.isEmpty()) {
                    b.tvSamPackagesHint.visibility = View.VISIBLE
                    b.tvSamPackagesHint.text = "Eşleşen paket bulunamadı."
                } else {
                    b.tvSamPackagesHint.visibility = if (pkgs.size > displayLimit) View.VISIBLE else View.GONE
                    if (pkgs.size > displayLimit) {
                        b.tvSamPackagesHint.text = "İlk $displayLimit paket gösteriliyor (toplam ${pkgs.size}). Daraltmak için arama kutusunu kullanın."
                    }
                    val ctx = requireContext()
                    for (pkg in shown) {
                        val row = TextView(ctx).apply {
                            text = pkg
                            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                            textSize = 12f
                            typeface = android.graphics.Typeface.MONOSPACE
                            setBackgroundResource(R.drawable.bg_input_field)
                            setPadding(28, 22, 28, 22)
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = 10 }
                            setOnClickListener { showPackageActionDialog(pkg) }
                        }
                        b.samPackagesContainer.addView(row)
                    }
                }
            }.onFailure { err ->
                b.tvSamPackagesHint.visibility = View.VISIBLE
                b.tvSamPackagesHint.text = "Hata: ${err.message}"
                appendLog("❌ Paket listesi hatası: ${err.message}")
            }
        }
    }

    private fun showPackageActionDialog(pkg: String) {
        val actions = arrayOf(
            "Paket Detaylarını Gör (dumpsys)",
            "Devre Dışı Bırak (pm disable-user)",
            "Etkinleştir (pm enable)",
            "Veriyi Temizle (pm clear)",
            "Kullanıcıdan Kaldır (pm uninstall -k --user 0)"
        )
        AlertDialog.Builder(requireContext())
            .setTitle(pkg)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> viewLifecycleOwner.lifecycleScope.launch {
                        appendLog("\n=== Paket Detayı: $pkg ===")
                        val details = container.samsungTools.inspectPackageDetails(pkg)
                        appendLog(details.ifEmpty { "Detay alınamadı." })
                    }
                    1 -> runPackageAction("Devre Dışı Bırak: $pkg") {
                        container.samsungTools.disablePackage(pkg) { l -> activity?.runOnUiThread { appendLog(l) } }
                    }
                    2 -> runPackageAction("Etkinleştir: $pkg") {
                        container.samsungTools.enablePackage(pkg) { l -> activity?.runOnUiThread { appendLog(l) } }
                    }
                    3 -> runPackageAction("Veriyi Temizle: $pkg") {
                        container.samsungTools.clearPackageData(pkg) { l -> activity?.runOnUiThread { appendLog(l) } }
                    }
                    4 -> AlertDialog.Builder(requireContext())
                        .setTitle("Paketi Kaldır")
                        .setMessage("$pkg geçerli kullanıcıdan kaldırılacak. Devam edilsin mi?")
                        .setPositiveButton("Kaldır") { _, _ ->
                            runPackageAction("Kaldır: $pkg") {
                                container.samsungTools.uninstallPackageForUser(pkg) { l ->
                                    activity?.runOnUiThread { appendLog(l) }
                                }
                            }
                        }
                        .setNegativeButton("İptal", null)
                        .show()
                }
            }
            .show()
    }

    private fun runPackageAction(label: String, block: suspend () -> Int) {
        appendLog("\n=== $label ===")
        viewLifecycleOwner.lifecycleScope.launch {
            val code = block()
            appendLog(if (code == 0) "✅ Tamamlandı" else "⚠ Çıkış kodu: $code")
        }
    }

    private fun confirmAndReboot(label: String, mode: String) {
        AlertDialog.Builder(requireContext())
            .setTitle(label)
            .setMessage("Bağlı Samsung cihazı '$label' moduna yeniden başlatılsın mı?")
            .setPositiveButton("Başlat") { _, _ ->
                appendLog("\n=== $label ===")
                viewLifecycleOwner.lifecycleScope.launch {
                    val code = container.samsungTools.rebootToMode(mode) { l ->
                        activity?.runOnUiThread { appendLog(l) }
                    }
                    appendLog(if (code == 0) "✅ Komut gönderildi." else "❌ Hata (exit=$code)")
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        b.tvSamConsole.append(line + "\n")
    }
}
