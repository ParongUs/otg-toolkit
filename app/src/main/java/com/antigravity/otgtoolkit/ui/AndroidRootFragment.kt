package com.antigravity.otgtoolkit.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.core.UiAnimations
import com.antigravity.otgtoolkit.databinding.FragmentAndroidRootBinding
import com.antigravity.otgtoolkit.tools.AndroidRootManager
import kotlinx.coroutines.launch

class AndroidRootFragment : Fragment() {

    private var _binding: FragmentAndroidRootBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer

    private enum class PickMode { LOCAL_APK, SIDELOAD_ZIP, TEMP_BOOT, FLASH_PARTITION }
    private var pickMode = PickMode.LOCAL_APK
    private var targetPartition = "boot"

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
        _binding = FragmentAndroidRootBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.btnRootCheckStatus.setOnClickListener {
            UiAnimations.pulse(it)
            refreshStatus()
        }

        binding.btnInstallMagisk.setOnClickListener {
            runTask("Magisk v31.1 İndir & Kur") {
                container.androidRoot.downloadAndInstallApk(
                    AndroidRootManager.MAGISK_APK_URL,
                    AndroidRootManager.MAGISK_APK_NAME
                ) { l -> activity?.runOnUiThread { appendLog(l) } }
            }
        }

        binding.btnInstallKernelSu.setOnClickListener {
            runTask("KernelSU v3.3.2 İndir & Kur") {
                container.androidRoot.downloadAndInstallApk(
                    AndroidRootManager.KERNELSU_APK_URL,
                    AndroidRootManager.KERNELSU_APK_NAME
                ) { l -> activity?.runOnUiThread { appendLog(l) } }
            }
        }

        binding.btnInstallLocalRootApk.setOnClickListener {
            pickMode = PickMode.LOCAL_APK
            filePicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
        }

        binding.btnRootSideloadZip.setOnClickListener {
            pickMode = PickMode.SIDELOAD_ZIP
            filePicker.launch(arrayOf("application/zip", "*/*"))
        }

        binding.btnRootTempBoot.setOnClickListener {
            pickMode = PickMode.TEMP_BOOT
            filePicker.launch(arrayOf("*/*"))
        }

        binding.btnRootFlashInitBoot.setOnClickListener { startPartitionFlash("init_boot") }
        binding.btnRootFlashBoot.setOnClickListener { startPartitionFlash("boot") }
        binding.btnRootFlashRecovery.setOnClickListener { startPartitionFlash("recovery") }
        binding.btnRootFlashVbmeta.setOnClickListener { startPartitionFlash("vbmeta") }

        binding.btnRootRebootBootloader.setOnClickListener { rebootTo("bootloader", "Bootloader") }
        binding.btnRootRebootFastbootd.setOnClickListener { rebootTo("fastboot", "Fastbootd") }
        binding.btnRootRebootRecovery.setOnClickListener { rebootTo("recovery", "Recovery") }

        binding.btnRootClearLog.setOnClickListener { binding.tvRootConsole.text = "" }

        refreshStatus()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun startPartitionFlash(partition: String) {
        pickMode = PickMode.FLASH_PARTITION
        targetPartition = partition
        filePicker.launch(arrayOf("*/*"))
    }

    private fun handlePickedFile(uri: Uri) {
        when (pickMode) {
            PickMode.LOCAL_APK -> runTask("Yerel APK Kurulumu") {
                container.androidRoot.installLocalApk(uri) { l -> activity?.runOnUiThread { appendLog(l) } }
            }
            PickMode.SIDELOAD_ZIP -> runTask("ADB Sideload ZIP") {
                container.androidRoot.sideloadZip(uri) { l -> activity?.runOnUiThread { appendLog(l) } }
            }
            PickMode.TEMP_BOOT -> runTask("Geçici Boot (fastboot boot)") {
                container.androidRoot.bootImageTemp(uri) { l -> activity?.runOnUiThread { appendLog(l) } }
            }
            PickMode.FLASH_PARTITION -> {
                val part = targetPartition
                val disableVbmeta = binding.cbDisableVbmeta.isChecked
                AlertDialog.Builder(requireContext())
                    .setTitle("Fastboot Flash Onayı")
                    .setMessage("Seçili imaj '$part' bölümüne yazılacak.\nHedef cihazın bootloader kilidinin açık ve imajın bu modele ait olduğundan emin olun.")
                    .setPositiveButton("Flashla") { _, _ ->
                        runTask("Fastboot Flash ($part)") {
                            container.androidRoot.flashPartition(part, uri, disableVbmeta) { l ->
                                activity?.runOnUiThread { appendLog(l) }
                            }
                        }
                    }
                    .setNegativeButton("İptal", null)
                    .show()
            }
        }
    }

    private fun rebootTo(mode: String, label: String) {
        runTask("Yeniden Başlat -> $label") {
            container.androidRoot.rebootViaAdbOrFastboot(mode) { l ->
                activity?.runOnUiThread { appendLog(l) }
            }
        }
    }

    private fun refreshStatus() {
        viewLifecycleOwner.lifecycleScope.launch {
            val status = container.androidRoot.probeTargetStatus()
            val b = _binding ?: return@launch
            b.tvRootTargetStatus.text = status.summary
        }
    }

    private fun runTask(title: String, block: suspend () -> Int) {
        appendLog("\n=== $title ===")
        viewLifecycleOwner.lifecycleScope.launch {
            val code = block()
            appendLog(if (code == 0) "Tamamlandı." else "Çıkış kodu: $code")
            if (code == 0) {
                Toast.makeText(requireContext(), "$title tamamlandı", Toast.LENGTH_SHORT).show()
            }
            refreshStatus()
        }
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        b.tvRootConsole.append(line + "\n")
    }
}
