// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ai

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Parser ligero de Markdown hecho a mano con AnnotatedString (sin dependencias externas).
 * Soporta:
 * - **negrita**
 * - *cursiva* (y _cursiva_)
 * - `código en línea`
 * - Listas con guion/asterisco (`- elemento`, `* elemento`)
 * - Listas numeradas (`1. elemento`)
 * - Párrafos limpios
 */
object AiChatMarkdown {

    private val NUMBERED_LIST_REGEX = Regex("^(\\s*)(\\d+)\\.\\s+(.*)$")
    private val BULLET_LIST_REGEX = Regex("^(\\s*)[-*+]\\s+(.*)$")

    fun parse(
        raw: String,
        codeBackground: Color = Color(0x268899AA),
        codeForeground: Color = Color.Unspecified,
        accentColor: Color = Color.Unspecified
    ): AnnotatedString {
        if (raw.isEmpty()) return AnnotatedString("")
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')

        return buildAnnotatedString {
            var lineIdx = 0
            while (lineIdx < lines.size) {
                val line = lines[lineIdx]
                if (lineIdx > 0) {
                    append('\n')
                }

                val bulletMatch = BULLET_LIST_REGEX.matchEntire(line)
                val numberedMatch = if (bulletMatch == null) NUMBERED_LIST_REGEX.matchEntire(line) else null

                when {
                    bulletMatch != null -> {
                        val indent = bulletMatch.groupValues[1]
                        val body = bulletMatch.groupValues[2]
                        if (indent.isNotEmpty()) append("  ")
                        val markerStart = length
                        append("• ")
                        if (accentColor != Color.Unspecified) {
                            addStyle(
                                SpanStyle(color = accentColor, fontWeight = FontWeight.Bold),
                                markerStart,
                                length
                            )
                        }
                        appendInlineMarkdown(body, codeBackground, codeForeground)
                    }
                    numberedMatch != null -> {
                        val indent = numberedMatch.groupValues[1]
                        val num = numberedMatch.groupValues[2]
                        val body = numberedMatch.groupValues[3]
                        if (indent.isNotEmpty()) append("  ")
                        val markerStart = length
                        append("$num. ")
                        if (accentColor != Color.Unspecified) {
                            addStyle(
                                SpanStyle(color = accentColor, fontWeight = FontWeight.SemiBold),
                                markerStart,
                                length
                            )
                        }
                        appendInlineMarkdown(body, codeBackground, codeForeground)
                    }
                    else -> {
                        appendInlineMarkdown(line, codeBackground, codeForeground)
                    }
                }
                lineIdx++
            }
        }
    }

    private fun AnnotatedString.Builder.appendInlineMarkdown(
        text: String,
        codeBackground: Color,
        codeForeground: Color
    ) {
        var i = 0
        val len = text.length
        while (i < len) {
            // Código en línea: `...`
            if (text[i] == '`') {
                val close = text.indexOf('`', startIndex = i + 1)
                if (close > i + 1) {
                    val codeContent = text.substring(i + 1, close)
                    val start = length
                    append(codeContent)
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBackground,
                            color = codeForeground,
                            fontSize = 13.sp
                        ),
                        start,
                        length
                    )
                    i = close + 1
                    continue
                }
            }

            // Negrita: **...**
            if (i + 1 < len && text[i] == '*' && text[i + 1] == '*') {
                val close = text.indexOf("**", startIndex = i + 2)
                if (close > i + 2) {
                    val inner = text.substring(i + 2, close)
                    val start = length
                    appendInlineMarkdown(inner, codeBackground, codeForeground)
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                    i = close + 2
                    continue
                }
            }

            // Cursiva: *...* o _..._
            val marker = text[i]
            if ((marker == '*' || marker == '_') && !(i + 1 < len && text[i + 1] == marker)) {
                val isWordBoundaryBefore = i == 0 || !text[i - 1].isLetterOrDigit()
                val close = findClosingSingleMarker(text, marker, i + 1)
                if (isWordBoundaryBefore && close > i + 1) {
                    val inner = text.substring(i + 1, close)
                    val start = length
                    appendInlineMarkdown(inner, codeBackground, codeForeground)
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                    i = close + 1
                    continue
                }
            }

            append(text[i])
            i++
        }
    }

    private fun findClosingSingleMarker(text: String, marker: Char, startIdx: Int): Int {
        var j = startIdx
        while (j < text.length) {
            if (text[j] == marker) {
                val doubled = j + 1 < text.length && text[j + 1] == marker
                val prevIsDouble = j > 0 && text[j - 1] == marker
                if (!doubled && !prevIsDouble && text[j - 1] != ' ') {
                    return j
                }
            }
            j++
        }
        return -1
    }
}
