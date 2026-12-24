package com.antigravity.otgtoolkit.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.core.AnsiTextParser
import com.antigravity.otgtoolkit.core.TerminalLaunchRequest
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentTerminalBinding
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream

class TerminalFragment : Fragment() {

    private var _binding: FragmentTerminalBinding? = null
    private val binding get() = _binding!!
    private lateinit var container: ToolkitContainer

    private var activeProcess: Process? = null
    private var outputStream: OutputStream? = null
    private var readerJob: Job? = null
    private val rawBuffer = StringBuilder()

    override fun onCreateView(
        inflater: LayoutInflater,
        containerView: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTerminalBinding.inflate(inflater, containerView, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = ToolkitContainer.get(requireContext())

        setupVirtualKeys()

        binding.btnTermRoot.setOnClickListener {
            launchSession(TerminalLaunchRequest("Android Temp Root Shell", "", asRoot = true))
        }

        binding.btnTermChroot.setOnClickListener {
            launchSession(
                TerminalLaunchRequest(
                    "Ubuntu 24.04 ARM64 Chroot",
                    container.legacyIosKit.buildInteractiveChrootShellCommand(),
                    asRoot = true
                )
            )
        }

        binding.btnTermLik.setOnClickListener {
            launchSession(
                TerminalLaunchRequest(
                    "Legacy iOS Kit (./restore.sh)",
                    container.legacyIosKit.buildInteractiveRestoreCommand(),
                    asRoot = true
                )
            )
        }

        binding.btnTermAdb.setOnClickListener {
            launchSession(
                TerminalLaunchRequest(
                    "ADB Shell",
                    container.adbFastboot.buildInteractiveAdbShellCommand(),
                    asRoot = container.prefs.useRootForAdbFastboot
                )
            )
        }

        binding.btnTermKill.setOnClickListener {
            stopActiveSession()
            appendRaw("\n[Oturum kullanıcı tarafından sonlandırıldı]\n")
        }

        binding.btnTermSend.setOnClickListener { sendInputLine() }
        binding.etTermInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendInputLine()
                true
            } else {
                false
            }
        }
    }

    override fun onDestroyView() {
        stopActiveSession()
        super.onDestroyView()
        _binding = null
    }

    private fun setupVirtualKeys() {
        val keys: List<Pair<String, () -> Unit>> = listOf(
            "Ctrl+C" to { sendRawBytes(byteArrayOf(3)) },
            "Enter" to { sendRawBytes("\n".toByteArray()) },
            "ESC" to { sendRawBytes(byteArrayOf(27)) },
            "Tab" to { sendRawBytes("\t".toByteArray()) },
            "y" to { sendRawBytes("y\n".toByteArray()) },
            "n" to { sendRawBytes("n\n".toByteArray()) },
            "1" to { sendRawBytes("1\n".toByteArray()) },
            "2" to { sendRawBytes("2\n".toByteArray()) },
            "3" to { sendRawBytes("3\n".toByteArray()) },
            "4" to { sendRawBytes("4\n".toByteArray()) },
            "5" to { sendRawBytes("5\n".toByteArray()) },
            "Clear" to {
                rawBuffer.setLength(0)
                binding.tvTermOutput.text = ""
            }
        )

        val ctx = requireContext()
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = 8 }

        for ((label, action) in keys) {
            val btn = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label
                textSize = 11f
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 84
                setPadding(22, 6, 22, 6)
                layoutParams = lp
                setOnClickListener { action() }
            }
            binding.virtualKeysContainer.addView(btn)
        }
    }

    fun launchSession(request: TerminalLaunchRequest) {
        stopActiveSession()
        rawBuffer.setLength(0)
        binding.tvTermOutput.text = ""
        binding.tvTermSessionStatus.text = "Oturum: ${request.title} (Çalışıyor)"
        appendRaw("=== ${request.title} başlatılıyor ===\n")

        readerJob = viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val proc = container.rootExecutor.startInteractiveShell(
                    asRoot = request.asRoot,
                    initialCommand = request.command.ifBlank { null }
                )
                activeProcess = proc
                outputStream = proc.outputStream

                val buf = ByteArray(4096)
                val input = proc.inputStream
                while (isActive) {
                    val read = input.read(buf)
                    if (read == -1) break
                    val chunk = String(buf, 0, read, Charsets.UTF_8)
                    withContext(Dispatchers.Main) {
                        appendRaw(chunk)
                    }
                }
                val code = proc.waitFor()
                withContext(Dispatchers.Main) {
                    appendRaw("\n[Oturum sona erdi, exit=$code]\n")
                    binding.tvTermSessionStatus.text = "Oturum: Kapalı (exit=$code)"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    appendRaw("\n[Hata: ${e.message}]\n")
                    binding.tvTermSessionStatus.text = "Oturum: Hata"
                }
            }
        }
    }

    private fun sendInputLine() {
        val text = binding.etTermInput.text.toString()
        binding.etTermInput.setText("")
        sendRawBytes((text + "\n").toByteArray(Charsets.UTF_8))
    }

    private fun sendRawBytes(bytes: ByteArray) {
        val out = outputStream ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                out.write(bytes)
                out.flush()
            } catch (_: Exception) {
            }
        }
    }

    private fun stopActiveSession() {
        readerJob?.cancel()
        readerJob = null
        try {
            outputStream?.close()
        } catch (_: Exception) {
        }
        outputStream = null
        try {
            activeProcess?.destroyForcibly()
        } catch (_: Exception) {
        }
        activeProcess = null
        _binding?.tvTermSessionStatus?.text = "Oturum: Kapalı"
    }

    private fun appendRaw(chunk: String) {
        val b = _binding ?: return
        // Handle clear screen ANSI sequence ESC[2J
        if (chunk.contains("\u001B[2J") || chunk.contains("\u001B[H\u001B[2J")) {
            val lastIdx = chunk.lastIndexOf("\u001B[2J")
            rawBuffer.setLength(0)
            rawBuffer.append(chunk.substring(lastIdx + 4))
        } else {
            rawBuffer.append(chunk)
        }
        // Cap scrollback to keep UI silky smooth on long restores
        if (rawBuffer.length > 60_000) {
            rawBuffer.delete(0, rawBuffer.length - 50_000)
        }
        b.tvTermOutput.text = AnsiTextParser.parseToSpannable(rawBuffer.toString())
        b.scrollTermOutput.post { b.scrollTermOutput.fullScroll(View.FOCUS_DOWN) }
    }
}
