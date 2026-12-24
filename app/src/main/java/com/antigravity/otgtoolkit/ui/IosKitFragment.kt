package com.antigravity.otgtoolkit.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.MainActivity
import com.antigravity.otgtoolkit.core.TerminalLaunchRequest
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentIosBinding
import com.antigravity.otgtoolkit.tools.ChrootState
import kotlinx.coroutines.launch

class IosKitFragment : Fragment() {

    private var _binding: FragmentIosBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer
    private var lastState: ChrootState? = null
    private var isBusy = false

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentIosBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.cbUseOldMenu.isChecked = container.prefs.useLikOldMenu
        binding.cbUseOldMenu.setOnCheckedChangeListener { _, checked ->
            container.prefs.useLikOldMenu = checked
        }

        binding.cbDisableUsbmuxd.isChecked = container.prefs.disableLikUsbmuxd
        binding.cbDisableUsbmuxd.setOnCheckedChangeListener { _, checked ->
            container.prefs.disableLikUsbmuxd = checked
        }

        binding.btnRefreshIosStatus.setOnClickListener { refreshState() }

        binding.btnInstallLikEnv.setOnClickListener {
            if (isBusy) return@setOnClickListener
            isBusy = true
            appendLog("\n=== Ubuntu 24.04 ARM64 & Legacy iOS Kit Kurulumu Başladı ===")
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    container.legacyIosKit.installEnvironment { line ->
                        requireActivity().runOnUiThread { appendLog(line) }
                    }
                } finally {
                    isBusy = false
                    refreshState()
                }
            }
        }

        binding.btnSyncFullLik.setOnClickListener {
            if (isBusy) return@setOnClickListener
            isBusy = true
            appendLog("\n=== Legacy iOS Kit GitHub Tam Senkronizasyonu ===")
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    container.legacyIosKit.syncFullLegacyIosKit { line ->
                        requireActivity().runOnUiThread { appendLog(line) }
                    }
                } finally {
                    isBusy = false
                    refreshState()
                }
            }
        }

        binding.btnToggleMount.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val mounted = lastState?.isMounted == true
                if (mounted) {
                    container.legacyIosKit.unmountChroot { line ->
                        requireActivity().runOnUiThread { appendLog(line) }
                    }
                } else {
                    container.legacyIosKit.mountChroot { line ->
                        requireActivity().runOnUiThread { appendLog(line) }
                    }
                }
                refreshState()
            }
        }

        binding.btnToggleUsbmuxd.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val running = lastState?.usbmuxdRunning == true
                if (running) {
                    container.legacyIosKit.stopUsbmuxd { line ->
                        requireActivity().runOnUiThread { appendLog(line) }
                    }
                } else {
                    container.legacyIosKit.startUsbmuxd { line ->
                        requireActivity().runOnUiThread { appendLog(line) }
                    }
                }
                refreshState()
            }
        }

        binding.btnLaunchRestoreSh.setOnClickListener {
            if (lastState?.rootfsExtracted != true) {
                Toast.makeText(requireContext(), "Önce '1. Ortamı Kur' butonuna basın.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val cmd = container.legacyIosKit.buildInteractiveRestoreCommand()
            (activity as? MainActivity)?.openInTerminal(
                TerminalLaunchRequest(
                    title = "Legacy iOS Kit (./restore.sh)",
                    command = cmd,
                    asRoot = true
                )
            )
        }

        binding.btnOpenChrootShell.setOnClickListener {
            if (lastState?.rootfsExtracted != true) {
                Toast.makeText(requireContext(), "Önce '1. Ortamı Kur' butonuna basın.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val cmd = container.legacyIosKit.buildInteractiveChrootShellCommand()
            (activity as? MainActivity)?.openInTerminal(
                TerminalLaunchRequest(
                    title = "Ubuntu 24.04 ARM64 Chroot",
                    command = cmd,
                    asRoot = true
                )
            )
        }

        binding.btnIdeviceInfo.setOnClickListener {
            runQuickTool("ideviceinfo", ensureUsbmuxd = true)
        }

        binding.btnIrecoveryQuery.setOnClickListener {
            runQuickTool("irecovery -q", ensureUsbmuxd = false)
        }

        binding.btnIosLsusb.setOnClickListener {
            runQuickTool("lsusb", ensureUsbmuxd = false)
        }

        binding.btnEnterRecovery.setOnClickListener {
            runQuickTool(
                "UDID=$(ideviceinfo -k UniqueDeviceID 2>/dev/null | head -n 1); " +
                    "if [ -z \"${'$'}UDID\" ]; then echo 'Normal modda iOS cihaz bulunamadı (usbmuxd/kablo kontrol edin).'; exit 1; fi; " +
                    "echo \"UDID: ${'$'}UDID -> Recovery moduna geçiriliyor...\"; " +
                    "ideviceenterrecovery \"${'$'}UDID\"",
                ensureUsbmuxd = true
            )
        }

        binding.btnExitRecovery.setOnClickListener {
            runQuickTool("irecovery -n", ensureUsbmuxd = false)
        }

        binding.btnGasterPwn.setOnClickListener {
            runQuickTool("gaster pwn", ensureUsbmuxd = false)
        }

        binding.btnIosPair.setOnClickListener {
            runQuickTool("idevicepair pair", ensureUsbmuxd = true)
        }

        binding.btnClearIosLog.setOnClickListener {
            binding.tvIosConsole.text = ""
        }

        refreshState()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun refreshState() {
        viewLifecycleOwner.lifecycleScope.launch {
            val st = container.legacyIosKit.inspectState()
            lastState = st
            val b = _binding ?: return@launch
            b.tvIosEnvStatus.text = buildString {
                append("Ubuntu ARM64: ").append(if (st.rootfsExtracted) "✅" else "❌")
                append(" | LIK: ").append(if (st.likExtracted) "✅" else "❌")
                append(" | Paketler: ").append(if (st.depsInstalled) "✅" else "⏳")
                append("\nResources: ").append(if (st.fullResourcesPresent) "✅ Tam" else "⚠ Bootstrap")
                append(" | Mount: ").append(if (st.isMounted) "✅ Bağlı" else "○ Kapalı")
                append(" | usbmuxd: ").append(if (st.usbmuxdRunning) "✅ Aktif" else "○ Kapalı")
            }
            b.btnToggleMount.text = if (st.isMounted) "Chroot Ayır" else "Chroot Bağla"
            b.btnToggleUsbmuxd.text = if (st.usbmuxdRunning) "usbmuxd Durdur" else "usbmuxd Başlat"
        }
    }

    private fun runQuickTool(cmd: String, ensureUsbmuxd: Boolean) {
        if (lastState?.rootfsExtracted != true) {
            Toast.makeText(requireContext(), "Önce '1. Ortamı Kur' butonuna basın.", Toast.LENGTH_LONG).show()
            return
        }
        appendLog("\n# $cmd")
        viewLifecycleOwner.lifecycleScope.launch {
            val res = container.legacyIosKit.runLikTool(cmd, ensureUsbmuxd = ensureUsbmuxd) { line ->
                requireActivity().runOnUiThread { appendLog(line) }
            }
            appendLog("[exit=${res.exitCode}]")
            refreshState()
        }
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        b.tvIosConsole.append(line + "\n")
        b.scrollIosConsole.post { b.scrollIosConsole.fullScroll(View.FOCUS_DOWN) }
    }
}
