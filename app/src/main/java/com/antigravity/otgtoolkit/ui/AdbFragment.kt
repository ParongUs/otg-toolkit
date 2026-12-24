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
import com.antigravity.otgtoolkit.MainActivity
import com.antigravity.otgtoolkit.core.RootExecutor
import com.antigravity.otgtoolkit.core.TerminalLaunchRequest
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentAdbBinding
import kotlinx.coroutines.launch

class AdbFragment : Fragment() {

    private var _binding: FragmentAdbBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer

    private enum class PendingFileAction { INSTALL_APK, SIDELOAD_ZIP, PUSH_FILE }
    private var pendingAction: PendingFileAction = PendingFileAction.INSTALL_APK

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
        _binding = FragmentAdbBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.switchAdbRoot.isChecked = container.prefs.useRootForAdbFastboot
        binding.switchAdbRoot.setOnCheckedChangeListener { _, isChecked ->
            container.prefs.useRootForAdbFastboot = isChecked
        }

        binding.btnAdbDevices.setOnClickListener { runAdb("devices -l") }

        binding.btnAdbInfo.setOnClickListener {
            runAdb("shell \"echo Model: \$(getprop ro.product.model); echo Marka: \$(getprop ro.product.brand); echo Android: \$(getprop ro.build.version.release); echo SDK: \$(getprop ro.build.version.sdk); echo ABI: \$(getprop ro.product.cpu.abi); echo Seri: \$(getprop ro.serialno)\"")
        }

        binding.btnAdbShell.setOnClickListener {
            val cmd = container.adbFastboot.buildInteractiveAdbShellCommand()
            (activity as? MainActivity)?.openInTerminal(
                TerminalLaunchRequest(
                    title = "ADB Interactive Shell",
                    command = cmd,
                    asRoot = container.prefs.useRootForAdbFastboot
                )
            )
        }

        binding.btnAdbInstallApk.setOnClickListener {
            pendingAction = PendingFileAction.INSTALL_APK
            filePicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
        }

        binding.btnAdbSideload.setOnClickListener {
            pendingAction = PendingFileAction.SIDELOAD_ZIP
            filePicker.launch(arrayOf("application/zip", "*/*"))
        }

        binding.btnAdbPush.setOnClickListener {
            pendingAction = PendingFileAction.PUSH_FILE
            filePicker.launch(arrayOf("*/*"))
        }

        binding.btnAdbReboot.setOnClickListener { showRebootDialog() }
        binding.btnAdbWifi.setOnClickListener { showWifiAdbDialog() }
        binding.btnAdbKillServer.setOnClickListener {
            runAdb("kill-server && ${RootExecutor.shellQuote(container.adbFastboot.adbBinaryPath)} start-server")
        }

        binding.btnRunAdb.setOnClickListener { submitCustomCommand() }
        binding.etAdbCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCustomCommand()
                true
            } else {
                false
            }
        }

        binding.btnClearAdbLog.setOnClickListener { binding.tvAdbConsole.text = "" }
        binding.btnCopyAdbLog.setOnClickListener {
            val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("ADB Log", binding.tvAdbConsole.text))
            Toast.makeText(requireContext(), "ADB çıktısı kopyalandı", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun submitCustomCommand() {
        val args = binding.etAdbCommand.text.toString().trim()
        if (args.isEmpty()) return
        val cleaned = if (args.startsWith("adb ")) args.removePrefix("adb ").trim() else args
        runAdb(cleaned)
    }

    private fun handlePickedFile(uri: Uri) {
        viewLifecycleOwner.lifecycleScope.launch {
            appendLog("Dosya hazırlanıyor...")
            try {
                val fallback = when (pendingAction) {
                    PendingFileAction.INSTALL_APK -> "app.apk"
                    PendingFileAction.SIDELOAD_ZIP -> "update.zip"
                    PendingFileAction.PUSH_FILE -> "file.bin"
                }
                val file = container.adbFastboot.stageUriToFile(uri, fallback)
                val quoted = RootExecutor.shellQuote(file.absolutePath)
                when (pendingAction) {
                    PendingFileAction.INSTALL_APK -> runAdb("install -r $quoted")
                    PendingFileAction.SIDELOAD_ZIP -> runAdb("sideload $quoted")
                    PendingFileAction.PUSH_FILE -> runAdb("push $quoted /sdcard/Download/")
                }
            } catch (e: Exception) {
                appendLog("❌ Dosya hazırlama hatası: ${e.message}")
            }
        }
    }

    private fun showRebootDialog() {
        val labels = arrayOf("Normal Yeniden Başlat", "Recovery Modu", "Bootloader / Fastboot", "Fastbootd", "EDL (Qualcomm 9008)")
        val cmds = arrayOf("reboot", "reboot recovery", "reboot bootloader", "reboot fastboot", "reboot edl")
        AlertDialog.Builder(requireContext())
            .setTitle("ADB Yeniden Başlat")
            .setItems(labels) { _, which ->
                runAdb(cmds[which])
            }
            .show()
    }

    private fun showWifiAdbDialog() {
        val input = EditText(requireContext()).apply {
            hint = "192.168.1.50:5555"
            setPadding(40, 24, 40, 24)
        }
        AlertDialog.Builder(requireContext())
            .setTitle("Kablosuz ADB Bağlan")
            .setView(input)
            .setPositiveButton("Bağlan") { _, _ ->
                val target = input.text.toString().trim()
                if (target.isNotEmpty()) runAdb("connect $target")
            }
            .setNeutralButton("USB -> tcpip 5555") { _, _ ->
                runAdb("tcpip 5555")
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun runAdb(args: String) {
        appendLog("\n$ adb $args")
        viewLifecycleOwner.lifecycleScope.launch {
            val res = container.adbFastboot.runAdb(args) { line ->
                requireActivity().runOnUiThread { appendLog(line) }
            }
            appendLog("[exit=${res.exitCode}]")
        }
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        b.tvAdbConsole.append(line + "\n")
        b.scrollAdbConsole.post { b.scrollAdbConsole.fullScroll(View.FOCUS_DOWN) }
    }
}
