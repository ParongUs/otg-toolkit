package com.antigravity.otgtoolkit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.core.RootExecutor
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentFastbootBinding
import kotlinx.coroutines.launch

class FastbootFragment : Fragment() {

    private var _binding: FragmentFastbootBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer

    private var pendingFlashPartition: String? = null
    private var pendingBootImage: Boolean = false

    private val imgPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            handlePickedImage(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFastbootBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.btnFbDevices.setOnClickListener { runFastboot("devices -l") }
        binding.btnFbGetvar.setOnClickListener { runFastboot("getvar all") }
        binding.btnFbOemInfo.setOnClickListener { runFastboot("oem device-info") }

        binding.btnFbReboot.setOnClickListener { showRebootDialog() }
        binding.btnFbSlot.setOnClickListener { showSlotDialog() }
        binding.btnFbFlash.setOnClickListener { showPartitionPicker() }

        binding.btnFbBootImg.setOnClickListener {
            pendingFlashPartition = null
            pendingBootImage = true
            imgPicker.launch(arrayOf("*/*"))
        }

        binding.btnFbUnlock.setOnClickListener { showUnlockDialog() }

        binding.btnRunFb.setOnClickListener { submitCustomCommand() }
        binding.etFbCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCustomCommand()
                true
            } else {
                false
            }
        }

        binding.btnClearFbLog.setOnClickListener { binding.tvFbConsole.text = "" }
        binding.btnCopyFbLog.setOnClickListener {
            val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Fastboot Log", binding.tvFbConsole.text))
            Toast.makeText(requireContext(), "Fastboot çıktısı kopyalandı", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun submitCustomCommand() {
        val args = binding.etFbCommand.text.toString().trim()
        if (args.isEmpty()) return
        val cleaned = if (args.startsWith("fastboot ")) args.removePrefix("fastboot ").trim() else args
        runFastboot(cleaned)
    }

    private fun showRebootDialog() {
        val labels = arrayOf("Normal Sistem (reboot)", "Bootloader", "Recovery", "Fastbootd")
        val cmds = arrayOf("reboot", "reboot bootloader", "reboot recovery", "reboot fastboot")
        AlertDialog.Builder(requireContext())
            .setTitle("Fastboot Yeniden Başlat")
            .setItems(labels) { _, which -> runFastboot(cmds[which]) }
            .show()
    }

    private fun showSlotDialog() {
        val labels = arrayOf("Aktif Slot: A (--set-active=a)", "Aktif Slot: B (--set-active=b)", "Mevcut Slotu Sorgula")
        val cmds = arrayOf("--set-active=a", "--set-active=b", "getvar current-slot")
        AlertDialog.Builder(requireContext())
            .setTitle("A/B Slot Yönetimi")
            .setItems(labels) { _, which -> runFastboot(cmds[which]) }
            .show()
    }

    private fun showPartitionPicker() {
        val partitions = arrayOf("boot", "init_boot", "recovery", "vendor_boot", "vbmeta", "dtbo", "system", "super", "Özel Bölüm Adı...")
        AlertDialog.Builder(requireContext())
            .setTitle("Flashlanacak Bölümü Seçin")
            .setItems(partitions) { _, which ->
                if (which == partitions.lastIndex) {
                    val input = EditText(requireContext()).apply {
                        hint = "Örn: boot_a"
                        setPadding(40, 24, 40, 24)
                    }
                    AlertDialog.Builder(requireContext())
                        .setTitle("Özel Bölüm Adı")
                        .setView(input)
                        .setPositiveButton("Dosya Seç") { _, _ ->
                            val part = input.text.toString().trim()
                            if (part.isNotEmpty()) {
                                pendingFlashPartition = part
                                pendingBootImage = false
                                imgPicker.launch(arrayOf("*/*"))
                            }
                        }
                        .setNegativeButton("İptal", null)
                        .show()
                } else {
                    pendingFlashPartition = partitions[which]
                    pendingBootImage = false
                    imgPicker.launch(arrayOf("*/*"))
                }
            }
            .show()
    }

    private fun showUnlockDialog() {
        val options = arrayOf("fastboot flashing unlock (Modern Cihazlar)", "fastboot oem unlock (Eski Cihazlar)")
        val cmds = arrayOf("flashing unlock", "oem unlock")
        AlertDialog.Builder(requireContext())
            .setTitle("⚠ Bootloader Kilidini Aç")
            .setItems(options) { _, which ->
                AlertDialog.Builder(requireContext())
                    .setTitle("Emin misiniz?")
                    .setMessage("Bootloader kilidini açmak hedef cihazdaki TÜM VERİLERİ SİLEBİLİR.\n\nKomut: fastboot ${cmds[which]}")
                    .setPositiveButton("Devam Et") { _, _ -> runFastboot(cmds[which]) }
                    .setNegativeButton("İptal", null)
                    .show()
            }
            .show()
    }

    private fun handlePickedImage(uri: Uri) {
        val partition = pendingFlashPartition
        val bootMode = pendingBootImage
        viewLifecycleOwner.lifecycleScope.launch {
            appendLog("İmaj dosyası hazırlanıyor...")
            try {
                val file = container.adbFastboot.stageUriToFile(uri, "image.img")
                val quoted = RootExecutor.shellQuote(file.absolutePath)
                if (bootMode) {
                    runFastboot("boot $quoted")
                } else if (!partition.isNullOrBlank()) {
                    runFastboot("flash $partition $quoted")
                }
            } catch (e: Exception) {
                appendLog("❌ Dosya hazırlama hatası: ${e.message}")
            }
        }
    }

    private fun runFastboot(args: String) {
        appendLog("\n$ fastboot $args")
        viewLifecycleOwner.lifecycleScope.launch {
            val res = container.adbFastboot.runFastboot(args) { line ->
                requireActivity().runOnUiThread { appendLog(line) }
            }
            appendLog("[exit=${res.exitCode}]")
        }
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        b.tvFbConsole.append(line + "\n")
        b.scrollFbConsole.post { b.scrollFbConsole.fullScroll(View.FOCUS_DOWN) }
    }
}
