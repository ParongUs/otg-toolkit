package com.antigravity.otgtoolkit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.antigravity.otgtoolkit.R
import com.antigravity.otgtoolkit.core.AnsiTextParser
import com.antigravity.otgtoolkit.core.TerminalLaunchRequest
import com.antigravity.otgtoolkit.core.ToolkitContainer
import com.antigravity.otgtoolkit.databinding.FragmentTerminalBinding
import com.antigravity.otgtoolkit.tools.LegacyIosKitManager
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
    private val writeLock = Any()
    private var readerJob: Job? = null
    private val rawBuffer = StringBuilder()

    @Volatile
    private var pendingPickIsZenity: Boolean = false
    @Volatile
    private var pickerInFlight: Boolean = false
    private val pickMarkerRegex = Regex("""__OTG_PICK_FILE__:([^\r\n]*)""")

    private val termFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val isZenity = pendingPickIsZenity
        pendingPickIsZenity = false
        handlePickedTerminalFile(uri, isZenity)
    }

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

        binding.btnTermSyslog.setOnClickListener {
            launchSession(
                TerminalLaunchRequest(
                    "iOS Canlı Syslog",
                    container.iosToolbox.buildLiveSyslogCommand(),
                    asRoot = true
                )
            )
        }

        binding.btnTermKill.setOnClickListener {
            stopActiveSession()
            appendRaw("\n[Oturum kullanıcı tarafından sonlandırıldı]\n")
        }

        binding.btnTermCopy.setOnClickListener {
            val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("OTG Toolkit Terminal", binding.tvTermOutput.text.toString()))
            Toast.makeText(requireContext(), "Terminal çıktısı kopyalandı", Toast.LENGTH_SHORT).show()
        }

        binding.btnTermSend.setOnClickListener { sendInputLine() }

        // Handle every IME action and physical/soft Enter key reliably across all Android keyboards
        binding.etTermInput.setOnEditorActionListener { _, actionId, event ->
            val isEnterAction = actionId == EditorInfo.IME_ACTION_SEND ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_NULL
            val isEnterKey = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER
            if (isEnterAction || isEnterKey) {
                if (event == null || event.action == KeyEvent.ACTION_DOWN) {
                    sendInputLine()
                }
                true
            } else {
                false
            }
        }

        binding.etTermInput.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN) {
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
            "Dosya Seç" to { openFilePicker(isZenity = false, title = null) },
            "Enter" to { sendRawBytes("\n".toByteArray(), showHint = "↵") },
            "y" to { sendRawBytes("y\n".toByteArray(), showHint = "y") },
            "n" to { sendRawBytes("n\n".toByteArray(), showHint = "n") },
            "1" to { sendRawBytes("1\n".toByteArray(), showHint = "1") },
            "2" to { sendRawBytes("2\n".toByteArray(), showHint = "2") },
            "3" to { sendRawBytes("3\n".toByteArray(), showHint = "3") },
            "4" to { sendRawBytes("4\n".toByteArray(), showHint = "4") },
            "5" to { sendRawBytes("5\n".toByteArray(), showHint = "5") },
            "6" to { sendRawBytes("6\n".toByteArray(), showHint = "6") },
            "↑" to { sendRawBytes("\u001B[A".toByteArray()) },
            "↓" to { sendRawBytes("\u001B[B".toByteArray()) },
            "Ctrl+C" to { sendRawBytes(byteArrayOf(3)) },
            "ESC" to { sendRawBytes(byteArrayOf(27)) },
            "Tab" to { sendRawBytes("\t".toByteArray()) },
            "Temizle" to {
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
                textSize = 11.5f
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 86
                cornerRadius = 22
                setPadding(24, 6, 24, 6)
                layoutParams = lp
                setOnClickListener {
                    action()
                    binding.etTermInput.requestFocus()
                }
            }
            binding.virtualKeysContainer.addView(btn)
        }
    }

    fun launchSession(request: TerminalLaunchRequest) {
        stopActiveSession()
        rawBuffer.setLength(0)
        binding.tvTermOutput.text = ""
        setSessionStatus("● Oturum: ${request.title} (Çalışıyor)", R.color.accent_green)
        appendRaw("=== ${request.title} başlatılıyor ===\n")

        readerJob = viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val proc = container.rootExecutor.startInteractiveShell(
                    asRoot = request.asRoot,
                    initialCommand = request.command.ifBlank { null }
                )
                activeProcess = proc
                synchronized(writeLock) {
                    outputStream = proc.outputStream
                }

                val buf = ByteArray(4096)
                val input = proc.inputStream
                while (isActive) {
                    val read = input.read(buf)
                    if (read == -1) break
                    var chunk = String(buf, 0, read, Charsets.UTF_8)

                    // Automatically reply to ANSI DSR cursor-position query (ESC[6n) so TUI menus never hang
                    if (chunk.contains("\u001B[6n")) {
                        sendRawBytesImmediate("\u001B[24;1R".toByteArray(Charsets.US_ASCII))
                    }

                    // Intercept native file-picker requests emitted by /usr/local/bin/zenity shim
                    if (chunk.contains(LegacyIosKitManager.PICK_FILE_MARKER)) {
                        val match = pickMarkerRegex.find(chunk)
                        val title = match?.groupValues?.get(1)?.trim().orEmpty()
                        chunk = pickMarkerRegex.replace(chunk, "")
                        withContext(Dispatchers.Main) {
                            if (chunk.isNotEmpty()) appendRaw(chunk)
                            openFilePicker(isZenity = true, title = title)
                        }
                        continue
                    }

                    withContext(Dispatchers.Main) {
                        appendRaw(chunk)
                    }
                }
                val code = proc.waitFor()
                withContext(Dispatchers.Main) {
                    appendRaw("\n[Oturum sona erdi, exit=$code]\n")
                    setSessionStatus("● Oturum: Kapalı (exit=$code)", R.color.text_secondary)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    appendRaw("\n[Hata: ${e.message}]\n")
                    setSessionStatus("● Oturum: Hata", R.color.accent_red)
                }
            }
        }
    }

    private fun openFilePicker(isZenity: Boolean, title: String?) {
        if (!isZenity && outputStream == null) {
            Toast.makeText(requireContext(), "Önce yukarıdan bir oturum başlatın.", Toast.LENGTH_SHORT).show()
            return
        }
        if (pickerInFlight) return
        pickerInFlight = true
        pendingPickIsZenity = isZenity
        val label = title?.takeIf { it.isNotBlank() } ?: "Dosya Seç"
        appendRaw("\n[Dosya yöneticisi açılıyor: $label]\n")
        try {
            termFilePicker.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            pickerInFlight = false
            appendRaw("[Dosya yöneticisi açılamadı: ${e.message}]\n")
            if (isZenity) {
                viewLifecycleOwner.lifecycleScope.launch {
                    container.legacyIosKit.writeZenityPickResult(null)
                }
            }
        }
    }

    private fun handlePickedTerminalFile(uri: Uri?, isZenity: Boolean) {
        if (uri == null) {
            pickerInFlight = false
            appendRaw("[Dosya seçimi iptal edildi]\n")
            if (isZenity) {
                viewLifecycleOwner.lifecycleScope.launch {
                    container.legacyIosKit.writeZenityPickResult(null)
                }
            }
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val chrootPath = container.legacyIosKit.resolveOrStageUriForChroot(uri) { status ->
                    activity?.runOnUiThread { appendRaw("[$status]\n") }
                }
                if (isZenity) {
                    container.legacyIosKit.writeZenityPickResult(chrootPath)
                    appendRaw("[Seçildi: $chrootPath]\n")
                } else {
                    appendRaw("[Gönderildi: $chrootPath]\n")
                    sendRawBytes("$chrootPath\n".toByteArray(Charsets.UTF_8))
                }
            } catch (e: Exception) {
                appendRaw("[Dosya hatası: ${e.message}]\n")
                if (isZenity) {
                    container.legacyIosKit.writeZenityPickResult(null)
                }
            } finally {
                pickerInFlight = false
            }
        }
    }

    private fun setSessionStatus(text: String, colorRes: Int) {
        val b = _binding ?: return
        b.tvTermSessionStatus.text = text
        b.tvTermSessionStatus.setTextColor(ContextCompat.getColor(requireContext(), colorRes))
    }

    private fun sendInputLine() {
        val text = binding.etTermInput.text.toString()
        binding.etTermInput.setText("")
        binding.etTermInput.requestFocus()
        if (outputStream == null) {
            Toast.makeText(requireContext(), "Önce yukarıdan bir oturum başlatın.", Toast.LENGTH_SHORT).show()
            return
        }
        sendRawBytes((text + "\n").toByteArray(Charsets.UTF_8))
    }

    private fun sendRawBytesImmediate(bytes: ByteArray) {
        synchronized(writeLock) {
            try {
                outputStream?.write(bytes)
                outputStream?.flush()
            } catch (_: Exception) {
            }
        }
    }

    private fun sendRawBytes(bytes: ByteArray, showHint: String? = null) {
        if (outputStream == null) {
            Toast.makeText(requireContext(), "Aktif oturum yok.", Toast.LENGTH_SHORT).show()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            var errorMsg: String? = null
            synchronized(writeLock) {
                try {
                    val out = outputStream
                    if (out != null) {
                        out.write(bytes)
                        out.flush()
                    } else {
                        errorMsg = "Oturum akışı kapalı."
                    }
                } catch (e: Exception) {
                    errorMsg = e.message ?: "Giriş gönderilemedi"
                }
            }
            if (errorMsg != null) {
                withContext(Dispatchers.Main) {
                    appendRaw("\n[Giriş hatası: $errorMsg]\n")
                }
            } else if (showHint != null && activeProcess?.isAlive != true) {
                withContext(Dispatchers.Main) {
                    appendRaw("\n[Oturum kapalı — '$showHint' gönderilemedi]\n")
                }
            }
        }
    }

    private fun stopActiveSession() {
        readerJob?.cancel()
        readerJob = null
        synchronized(writeLock) {
            try {
                outputStream?.close()
            } catch (_: Exception) {
            }
            outputStream = null
        }
        try {
            activeProcess?.destroyForcibly()
        } catch (_: Exception) {
        }
        activeProcess = null
        if (_binding != null && isAdded) {
            setSessionStatus("● Oturum: Kapalı", R.color.text_secondary)
        }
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
