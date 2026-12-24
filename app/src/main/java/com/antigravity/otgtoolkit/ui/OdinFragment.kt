package com.antigravity.otgtoolkit.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentOdinBinding
import com.antigravity.otgtoolkit.tools.OdinSlot
import com.antigravity.otgtoolkit.tools.PitEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class OdinFragment : Fragment() {

    private var _binding: FragmentOdinBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer

    private val selectedSlots = linkedMapOf<OdinSlot, File>()
    private var pendingSlot: OdinSlot? = null
    private var pendingSinglePitEntry: PitEntry? = null
    private var cachedPitEntries: List<PitEntry> = emptyList()
    private var isBusy = false

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            handlePickedFile(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOdinBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.btnOdinRefresh.setOnClickListener { refreshStatus() }

        binding.btnOdinHandshake.setOnClickListener {
            runAsyncTask("Yerel USB Odin Handshake") {
                val dev = container.odinManager.usbEngine.findDownloadModeDevice()
                if (dev != null && !container.odinManager.usbEngine.hasPermission(dev)) {
                    withContext(Dispatchers.Main) {
                        container.usbInspector.requestPermission(dev)
                    }
                    logOnUi("Android USB izni istendi; onayladıktan sonra tekrar basın.")
                    return@runAsyncTask
                }
                val info = container.odinManager.usbEngine.probeHandshake { logOnUi(it) }
                if (info != null) {
                    logOnUi("Cihaz: ${info.deviceName} (${info.vidPid}) | Protokol v${info.protocolVersion}")
                }
            }
        }

        binding.btnOdinDumpPit.setOnClickListener {
            runAsyncTask("PIT Tablosu Okuma") {
                val pitFile = File(container.odinManager.odinWorkDir, "device_dump.pit")
                val entries = container.odinManager.usbEngine.dumpPit(pitFile) { logOnUi(it) }
                if (entries != null) {
                    cachedPitEntries = entries
                    for (e in entries) {
                        if (e.partitionName.isNotEmpty() || e.flashFilename.isNotEmpty()) {
                            logOnUi("  ID=%2d | %-14s | %-20s | %d blok".format(e.partitionId, e.partitionName, e.flashFilename, e.blockCount))
                        }
                    }
                }
            }
        }

        binding.btnOdinReboot.setOnClickListener {
            runAsyncTask("Samsung Cihazı Yeniden Başlat") {
                container.odinManager.usbEngine.rebootDevice { logOnUi(it) }
            }
        }

        binding.btnSlotBl.setOnClickListener { pickSlot(OdinSlot.BL) }
        binding.btnSlotAp.setOnClickListener { pickSlot(OdinSlot.AP) }
        binding.btnSlotCp.setOnClickListener { pickSlot(OdinSlot.CP) }
        binding.btnSlotCsc.setOnClickListener { pickSlot(OdinSlot.CSC) }

        binding.btnClearSlots.setOnClickListener {
            selectedSlots.clear()
            updateSlotsSummary()
        }

        binding.btnOdinFlashSlots.setOnClickListener {
            if (selectedSlots.isEmpty()) {
                Toast.makeText(requireContext(), "Önce en az bir BL/AP/CP/CSC dosyası seçin.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val slotNames = selectedSlots.entries.joinToString("\n") { "${it.key.name}: ${it.value.name}" }
            AlertDialog.Builder(requireContext())
                .setTitle("⚠ Samsung Odin Flash Onayı")
                .setMessage("Aşağıdaki paketler Samsung Download Mode üzerinden flashlanacak:\n\n$slotNames\n\nDevam edilsin mi?")
                .setPositiveButton("Flash Başlat") { _, _ ->
                    val noReboot = binding.cbOdinNoReboot.isChecked
                    runAsyncTask("Heimdall Slot Flash") {
                        container.odinManager.flashSlotsViaHeimdall(selectedSlots.toMap(), noReboot) { logOnUi(it) }
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }

        binding.btnOdinFlashSingleUsb.setOnClickListener {
            if (cachedPitEntries.isEmpty()) {
                runAsyncTask("PIT Okunuyor (Tek Bölüm Flash için)") {
                    val entries = container.odinManager.usbEngine.dumpPit(null) { logOnUi(it) }
                    if (!entries.isNullOrEmpty()) {
                        cachedPitEntries = entries
                        withContext(Dispatchers.Main) { showPitPartitionChooser(entries) }
                    }
                }
            } else {
                showPitPartitionChooser(cachedPitEntries)
            }
        }

        binding.btnInstallHeimdall.setOnClickListener {
            runAsyncTask("Heimdall ARM64 Kurulumu") {
                container.odinManager.installHeimdallInChroot { logOnUi(it) }
            }
        }

        binding.btnHeimdallDetect.setOnClickListener {
            runAsyncTask("heimdall detect") {
                container.odinManager.runHeimdall("detect") { logOnUi(it) }
            }
        }

        binding.btnRunOdinCmd.setOnClickListener { submitCustomHeimdall() }
        binding.etOdinCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCustomHeimdall()
                true
            } else {
                false
            }
        }

        binding.btnClearOdinLog.setOnClickListener { binding.tvOdinConsole.text = "" }

        updateSlotsSummary()
        refreshStatus()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun pickSlot(slot: OdinSlot) {
        pendingSlot = slot
        pendingSinglePitEntry = null
        filePicker.launch(arrayOf("*/*"))
    }

    private fun showPitPartitionChooser(entries: List<PitEntry>) {
        val usable = entries.filter { it.partitionName.isNotEmpty() }
        if (usable.isEmpty()) {
            Toast.makeText(requireContext(), "PIT içinde bölüm bulunamadı.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = usable.map { "ID ${it.partitionId}: ${it.partitionName} (${it.flashFilename})" }.toTypedArray()
        AlertDialog.Builder(requireContext())
            .setTitle("Yerel USB Odin — Bölüm Seç")
            .setItems(labels) { _, which ->
                pendingSlot = null
                pendingSinglePitEntry = usable[which]
                filePicker.launch(arrayOf("*/*"))
            }
            .show()
    }

    private fun handlePickedFile(uri: Uri) {
        val slot = pendingSlot
        val singleEntry = pendingSinglePitEntry
        viewLifecycleOwner.lifecycleScope.launch {
            if (slot != null) {
                appendLog("${slot.name} dosyası hazırlanıyor...")
                try {
                    val file = container.odinManager.stageSlotFile(uri, slot)
                    selectedSlots[slot] = file
                    updateSlotsSummary()
                    appendLog("✅ ${slot.name} yüklendi: ${file.name} (${file.length() / 1024} KB)")
                } catch (e: Exception) {
                    appendLog("❌ Dosya hazırlama hatası: ${e.message}")
                }
            } else if (singleEntry != null) {
                appendLog("İmaj hazırlanıyor (${singleEntry.partitionName})...")
                try {
                    val file = container.odinManager.stageSlotFile(uri, OdinSlot.AP)
                    AlertDialog.Builder(requireContext())
                        .setTitle("⚠ Tek Bölüm USB Odin Flash")
                        .setMessage("Bölüm: ${singleEntry.partitionName} (ID=${singleEntry.partitionId})\nDosya: ${file.name}\n\nFlash başlatılsın mı?")
                        .setPositiveButton("Flashla") { _, _ ->
                            val reboot = !binding.cbOdinNoReboot.isChecked
                            runAsyncTask("Yerel USB Flash (${singleEntry.partitionName})") {
                                container.odinManager.usbEngine.flashRawPartition(
                                    partitionId = singleEntry.partitionId,
                                    imageFile = file,
                                    rebootAfter = reboot
                                ) { logOnUi(it) }
                            }
                        }
                        .setNegativeButton("İptal", null)
                        .show()
                } catch (e: Exception) {
                    appendLog("❌ Dosya hazırlama hatası: ${e.message}")
                }
            }
        }
    }

    private fun submitCustomHeimdall() {
        val raw = binding.etOdinCommand.text.toString().trim()
        if (raw.isEmpty()) return
        val args = if (raw.startsWith("heimdall ")) raw.removePrefix("heimdall ").trim() else raw
        runAsyncTask("heimdall $args") {
            container.odinManager.runHeimdall(args) { logOnUi(it) }
        }
    }

    private fun refreshStatus() {
        viewLifecycleOwner.lifecycleScope.launch {
            val usbDev = container.odinManager.usbEngine.findDownloadModeDevice()
            val heimdallOk = container.odinManager.isHeimdallInstalled()
            val b = _binding ?: return@launch
            b.tvOdinStatus.text = buildString {
                append("Download Mode USB : ")
                if (usbDev != null) {
                    append("✅ Bağlı (%04x:%04x)".format(usbDev.vendorId, usbDev.productId))
                } else {
                    append("○ Bağlı değil (Samsung Download Mode bekleniyor)")
                }
                append("\nHeimdall ARM64    : ")
                append(if (heimdallOk) "✅ Kurulu (Chroot)" else "⏳ Kurulu değil ('Heimdall Kur' veya iOS Kit kurulumu)")
            }
        }
    }

    private fun updateSlotsSummary() {
        val b = _binding ?: return
        if (selectedSlots.isEmpty()) {
            b.tvSelectedSlots.text = "Seçili slot yok (.tar / .tar.md5 / .img)"
        } else {
            b.tvSelectedSlots.text = selectedSlots.entries.joinToString("\n") {
                "${it.key.name}: ${it.value.name} (${it.value.length() / 1024} KB)"
            }
        }
    }

    private fun runAsyncTask(title: String, block: suspend () -> Unit) {
        if (isBusy) {
            Toast.makeText(requireContext(), "Başka bir Odin işlemi devam ediyor...", Toast.LENGTH_SHORT).show()
            return
        }
        isBusy = true
        appendLog("\n=== $title ===")
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: Exception) {
                logOnUi("❌ Hata: ${e.message}")
            } finally {
                withContext(Dispatchers.Main) {
                    isBusy = false
                    refreshStatus()
                }
            }
        }
    }

    private fun logOnUi(line: String) {
        activity?.runOnUiThread { appendLog(line) }
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        b.tvOdinConsole.append(line + "\n")
        b.scrollOdinConsole.post { b.scrollOdinConsole.fullScroll(View.FOCUS_DOWN) }
    }
}
