package com.antigravity.otgtoolkit.core

import android.graphics.Color
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan

/**
 * Lightweight ANSI SGR color parser + control-code sanitizer for interactive terminal output
 * (handles Legacy iOS Kit colored menus, progress carriage returns, and adb/fastboot output).
 */
object AnsiTextParser {

    private val CSI_REGEX = Regex("\u001B\\[([0-9;?]*)([A-Za-z])")
    private val OSC_REGEX = Regex("\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)")
    private val CHARSET_ESC_REGEX = Regex("\u001B[()*+][0-9A-Za-z]")
    private val OTHER_ESC_REGEX = Regex("\u001B[@-Z\\\\-_]")

    fun stripAnsi(input: String): String {
        return input
            .replace(OSC_REGEX, "")
            .replace(CHARSET_ESC_REGEX, "")
            .replace(CSI_REGEX, "")
            .replace(OTHER_ESC_REGEX, "")
    }

    fun parseToSpannable(raw: String): SpannableStringBuilder {
        val cleaned = raw
            .replace(OSC_REGEX, "")
            .replace(CHARSET_ESC_REGEX, "")
            .replace("\r\n", "\n")

        val builder = SpannableStringBuilder()
        var currentColor: Int? = null
        var isBold = false

        var idx = 0
        for (match in CSI_REGEX.findAll(cleaned)) {
            if (match.range.first > idx) {
                appendStyled(builder, cleaned.substring(idx, match.range.first), currentColor, isBold)
            }
            val params = match.groupValues[1]
            val cmd = match.groupValues[2]

            if (cmd == "m") {
                val codes = if (params.isEmpty()) listOf(0) else params.split(";").mapNotNull { it.toIntOrNull() }
                for (code in codes) {
                    when (code) {
                        0 -> {
                            currentColor = null
                            isBold = false
                        }
                        1 -> isBold = true
                        22 -> isBold = false
                        30 -> currentColor = Color.parseColor("#6E7681")
                        31 -> currentColor = Color.parseColor("#F87171")
                        32 -> currentColor = Color.parseColor("#34D399")
                        33 -> currentColor = Color.parseColor("#FBBF24")
                        34 -> currentColor = Color.parseColor("#60A5FA")
                        35 -> currentColor = Color.parseColor("#C084FC")
                        36 -> currentColor = Color.parseColor("#38BDF8")
                        37 -> currentColor = Color.parseColor("#E6EDF3")
                        39 -> currentColor = null
                        90 -> currentColor = Color.parseColor("#8B949E")
                        91 -> currentColor = Color.parseColor("#FCA5A5")
                        92 -> currentColor = Color.parseColor("#6EE7B7")
                        93 -> currentColor = Color.parseColor("#FDE68A")
                        94 -> currentColor = Color.parseColor("#93C5FD")
                        95 -> currentColor = Color.parseColor("#D8B4FE")
                        96 -> currentColor = Color.parseColor("#7DD3FC")
                        97 -> currentColor = Color.parseColor("#FFFFFF")
                    }
                }
            }
            idx = match.range.last + 1
        }

        if (idx < cleaned.length) {
            appendStyled(builder, cleaned.substring(idx), currentColor, isBold)
        }
        return builder
    }

    private fun appendStyled(
        builder: SpannableStringBuilder,
        text: String,
        color: Int?,
        bold: Boolean
    ) {
        val sanitized = text.replace(OTHER_ESC_REGEX, "")
        if (sanitized.isEmpty()) return

        // Handle bare carriage returns (\r) used by progress bars by overwriting current line
        if (sanitized.contains('\r')) {
            val segments = sanitized.split('\r')
            for ((i, seg) in segments.withIndex()) {
                if (i > 0) {
                    val lastNl = builder.lastIndexOf('\n')
                    val start = if (lastNl == -1) 0 else lastNl + 1
                    if (start < builder.length) {
                        builder.delete(start, builder.length)
                    }
                }
                appendChunk(builder, seg, color, bold)
            }
        } else {
            appendChunk(builder, sanitized, color, bold)
        }
    }

    private fun appendChunk(
        builder: SpannableStringBuilder,
        chunk: String,
        color: Int?,
        bold: Boolean
    ) {
        if (chunk.isEmpty()) return
        val start = builder.length
        builder.append(chunk)
        val end = builder.length
        if (color != null) {
            builder.setSpan(ForegroundColorSpan(color), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (bold) {
            builder.setSpan(StyleSpan(Typeface.BOLD), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
