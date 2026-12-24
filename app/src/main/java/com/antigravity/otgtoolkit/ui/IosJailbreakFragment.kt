package com.antigravity.otgtoolkit.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.antigravity.otgtoolkit.core.UiAnimations
import com.antigravity.otgtoolkit.databinding.FragmentIosJailbreakBinding
import com.antigravity.otgtoolkit.tools.Palera1nMode
import kotlinx.coroutines.launch

class IosJailbreakFragment : Fragment() {

    private var _binding: FragmentIosJailbreakBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer

    private val ipaPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            appendLog("\n=== IPA Kurulumu ===")
            viewLifecycleOwner.lifecycleScope.launch {
                val code = container.iosJailbreak.installJailbreakIpa(uri) { l ->
                    activity?.runOnUiThread { appendLog(l) }
                }
                appendLog(if (code == 0) "Tamamlandı." else "Çıkış kodu: $code")
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentIosJailbreakBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        binding.btnJbCheckDevice.setOnClickListener {
            UiAnimations.pulse(it)
            refreshAll()
        }

        binding.btnInstallPalera1n.setOnClickListener {
            appendLog("\n=== palera1n v2.4 (Linux ARM64) Kurulumu ===")
            viewLifecycleOwner.lifecycleScope.launch {
                val code = container.iosJailbreak.installPalera1n { l ->
                    activity?.runOnUiThread { appendLog(l) }
                }
                appendLog(if (code == 0) "Kurulum tamamlandı." else "Çıkış kodu: $code")
                refreshPalera1nBadge()
            }
        }

        binding.btnPalera1nDfu.setOnClickListener { launchPalera1n(Palera1nMode.DFU_HELPER) }
        binding.btnPalera1nRootless.setOnClickListener { launchPalera1n(Palera1nMode.ROOTLESS) }
        binding.btnPalera1nRootful.setOnClickListener { launchPalera1n(Palera1nMode.ROOTFUL_BOOT) }
        binding.btnPalera1nFakeFs.setOnClickListener {
            confirmDialog(
                "FakeFS Oluştur (Rootful)",
                "Bu işlem iOS cihazında rootful ortamı (fakefs) oluşturur ve birkaç GB depolama kullanır. Devam edilsin mi?"
            ) { launchPalera1n(Palera1nMode.ROOTFUL_CREATE) }
        }
        binding.btnPalera1nRevert.setOnClickListener {
            confirmDialog(
                "Jailbreak Kaldır",
                "palera1n --force-revert çalıştırılarak jailbreak kaldırılacak. Devam edilsin mi?"
            ) { launchPalera1n(Palera1nMode.REVERT) }
        }

        binding.btnLikJailbreak.setOnClickListener { launchLikMode("Legacy iOS Kit (Jailbreak)", "--jailbreak") }
        binding.btnLikPwn.setOnClickListener { launchLikMode("Legacy iOS Kit (Pwned DFU)", "--pwn") }
        binding.btnLikDfuHelper.setOnClickListener { launchLikMode("Legacy iOS Kit (DFU Helper)", "--dfuhelper") }
        binding.btnLikKdfu.setOnClickListener { launchLikMode("Legacy iOS Kit (kDFU)", "--kdfu") }
        binding.btnLikSshrd.setOnClickListener { launchLikMode("Legacy iOS Kit (SSHRD)", "--sshrd") }

        binding.btnJbInstallIpa.setOnClickListener {
            ipaPicker.launch(arrayOf("*/*"))
        }

        binding.btnJbClearLog.setOnClickListener { binding.tvJbConsole.text = "" }

        refreshAll()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun refreshAll() {
        refreshPalera1nBadge()
        viewLifecycleOwner.lifecycleScope.launch {
            val info = container.iosJailbreak.detectCompatibility()
            val b = _binding ?: return@launch
            b.tvJbCompatDetails.text = buildString {
                appendLine("Mod      : ${info.mode}")
                appendLine("Model    : ${info.productType} (iOS ${info.iosVersion})")
                appendLine("Çip      : ${info.chipName} (CPID: ${info.cpid})")
                appendLine("Önerilen : ${info.recommendedMethod}")
                append("Not      : ${info.notes}")
            }
        }
    }

    private fun refreshPalera1nBadge() {
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = container.iosJailbreak.isPalera1nInstalled()
            val b = _binding ?: return@launch
            if (ok) {
                b.tvPalera1nStatus.text = "Kurulu"
                b.tvPalera1nStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_green))
                b.tvPalera1nStatus.setBackgroundResource(R.drawable.bg_pill_green)
            } else {
                b.tvPalera1nStatus.text = "Kurulu değil"
                b.tvPalera1nStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                b.tvPalera1nStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
            }
        }
    }

    private fun launchPalera1n(mode: Palera1nMode) {
        viewLifecycleOwner.lifecycleScope.launch {
            val st = container.legacyIosKit.inspectState()
            if (!st.rootfsExtracted) {
                Toast.makeText(requireContext(), "Önce Legacy Kit sekmesinden ortamı kurun.", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (!container.iosJailbreak.isPalera1nInstalled()) {
                Toast.makeText(requireContext(), "Önce 'palera1n v2.4 Kur' butonuna basın.", Toast.LENGTH_LONG).show()
                return@launch
            }
            val cmd = container.iosJailbreak.buildPalera1nTerminalCommand(mode)
            (activity as? MainActivity)?.openInTerminal(
                TerminalLaunchRequest("palera1n ${mode.args}", cmd, asRoot = true)
            )
        }
    }

    private fun launchLikMode(title: String, vararg flags: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            val st = container.legacyIosKit.inspectState()
            if (!st.rootfsExtracted) {
                Toast.makeText(requireContext(), "Önce Legacy Kit sekmesinden ortamı kurun.", Toast.LENGTH_LONG).show()
                return@launch
            }
            val cmd = container.iosJailbreak.buildLikFlagCommand(*flags)
            (activity as? MainActivity)?.openInTerminal(
                TerminalLaunchRequest(title, cmd, asRoot = true)
            )
        }
    }

    private fun confirmDialog(title: String, msg: String, onYes: () -> Unit) {
        AlertDialog.Builder(requireContext())
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("Devam Et") { _, _ -> onYes() }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun appendLog(line: String) {
        val b = _binding ?: return
        b.tvJbConsole.append(line + "\n")
    }
}
