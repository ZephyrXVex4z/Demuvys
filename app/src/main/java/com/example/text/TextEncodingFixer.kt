package com.example.text

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Codificación de respaldo configurable para etiquetas antiguas y archivos de letras (.lrc/.txt/.ttml).
 */
enum class TextFallbackEncoding(
    val key: String,
    val label: String
) {
    AUTO("auto", "Automática"),
    CP1252("cp1252", "Windows-1252"),
    LATIN1("latin1", "ISO-8859-1"),
    LATIN9("latin9", "ISO-8859-15"),
    UTF8("utf8", "UTF-8");

    companion object {
        fun fromKey(raw: String?): TextFallbackEncoding? = when (raw?.trim()?.lowercase()) {
            "auto", "automatica", "automática" -> AUTO
            "cp1252", "windows-1252", "win1252", "1252" -> CP1252
            "latin1", "iso-8859-1", "iso88591" -> LATIN1
            "latin9", "iso-8859-15", "iso885915" -> LATIN9
            "utf8", "utf-8" -> UTF8
            else -> null
        }
    }
}

/**
 * Versión de etiquetas ID3v2 al reescribir archivos MP3 desde la herramienta "Reparar acentos".
 */
enum class Id3WriteVersion(
    val key: String,
    val label: String
) {
    V2_3_UTF16("v23", "ID3v2.3 (UTF-16)"),
    V2_4_UTF8("v24", "ID3v2.4 (UTF-8)");

    companion object {
        fun fromKey(raw: String?): Id3WriteVersion? = when (raw?.trim()?.lowercase()) {
            "v23", "2.3", "id3v2.3", "utf16", "utf-16" -> V2_3_UTF16
            "v24", "2.4", "id3v2.4", "utf8", "utf-8" -> V2_4_UTF8
            else -> null
        }
    }
}

/**
 * Resultado detallado de decodificación para el panel "Diagnóstico de texto" y pruebas.
 */
data class DecodedTextResult(
    val text: String,
    val declaredEncoding: String,
    val detectedEncoding: String,
    val rawHex: String,
    val wasMojibakeRepaired: Boolean = false,
    val hasUnrecoverableReplacement: Boolean = false
)

/**
 * Diagnóstico de texto de un campo concreto de una pista.
 */
data class FieldTextIssue(
    val fieldKey: String,
    val fieldLabel: String,
    val before: String,
    val after: String,
    val reason: String,
    val isRecoverable: Boolean
)

/**
 * Utilidad pura en Kotlin para decodificación exacta de etiquetas de audio, letras y reparación
 * segura de mojibake sin alterar texto legítimo en español o portugués.
 */
object TextEncodingFixer {

    @Volatile
    var activeFallbackEncoding: TextFallbackEncoding = TextFallbackEncoding.AUTO

    private val CHARSET_UTF8: Charset = Charsets.UTF_8
    private val CHARSET_UTF16LE: Charset = Charsets.UTF_16LE
    private val CHARSET_UTF16BE: Charset = Charsets.UTF_16BE
    private val CHARSET_UTF32LE: Charset = runCatching { Charset.forName("UTF-32LE") }.getOrDefault(Charsets.UTF_8)
    private val CHARSET_UTF32BE: Charset = runCatching { Charset.forName("UTF-32BE") }.getOrDefault(Charsets.UTF_8)
    private val CHARSET_ISO_8859_1: Charset = Charsets.ISO_8859_1
    private val CHARSET_ISO_8859_15: Charset = runCatching { Charset.forName("ISO-8859-15") }.getOrDefault(Charsets.ISO_8859_1)

    /**
     * Tabla exacta Windows-1252 para bytes 0x80..0x9F.
     * Los bytes sin definir (0x81, 0x8D, 0x8F, 0x90, 0x9D) se mapean al mismo código Unicode (C1).
     */
    private val CP1252_80_TO_9F = charArrayOf(
        '\u20AC', // 0x80 €
        '\u0081', // 0x81 (mapped to same code)
        '\u201A', // 0x82 ‚
        '\u0192', // 0x83 ƒ
        '\u201E', // 0x84 „
        '\u2026', // 0x85 …
        '\u2020', // 0x86 †
        '\u2021', // 0x87 ‡
        '\u02C6', // 0x88 ˆ
        '\u2030', // 0x89 ‰
        '\u0160', // 0x8A Š
        '\u2039', // 0x8B ‹
        '\u0152', // 0x8C Œ
        '\u008D', // 0x8D (mapped to same code)
        '\u017D', // 0x8E Ž
        '\u008F', // 0x8F (mapped to same code)
        '\u0090', // 0x90 (mapped to same code)
        '\u2018', // 0x91 ‘
        '\u2019', // 0x92 ’
        '\u201C', // 0x93 “
        '\u201D', // 0x94 ”
        '\u2022', // 0x95 •
        '\u2013', // 0x96 –
        '\u2014', // 0x97 —
        '\u02DC', // 0x98 ˜
        '\u2122', // 0x99 ™
        '\u0161', // 0x9A š
        '\u203A', // 0x9B ›
        '\u0153', // 0x9C œ
        '\u009D', // 0x9D (mapped to same code)
        '\u017E', // 0x9E ž
        '\u0178'  // 0x9F Ÿ
    )

    private val CP1252_REVERSE_MAP: Map<Char, Byte> = buildMap {
        for (i in 0 until 32) {
            put(CP1252_80_TO_9F[i], (0x80 + i).toByte())
        }
    }

    private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val QUESTION_BETWEEN_LETTERS_REGEX = Regex("[\\p{L}]\\?[\\p{L}]")
    private val DOUBLE_QUESTION_IN_WORD_REGEX = Regex("[\\p{L}]\\?{2,}|\\?{2,}[\\p{L}]")

    private val SPANISH_LOCALE = Locale("es", "ES")

    /**
     * Decodifica bytes de un marco de texto ID3v2 según [declaredEncoding]:
     * - 0: si es UTF-8 válido con bytes no ASCII lo decodifica como UTF-8; si no, Windows-1252 (o respaldo).
     * - 1: UTF-16 con BOM (LE o BE); si falta BOM, deduce endianness por la posición de bytes cero.
     * - 2: UTF-16BE.
     * - 3: UTF-8 estricto con respaldo a Windows-1252 si hay secuencias inválidas.
     */
    fun decodeTagBytes(
        bytes: ByteArray,
        declaredEncoding: Int,
        fallback: TextFallbackEncoding = activeFallbackEncoding
    ): String = decodeTagBytesDetailed(bytes, declaredEncoding, fallback).text

    fun decodeTagBytesDetailed(
        bytes: ByteArray,
        declaredEncoding: Int,
        fallback: TextFallbackEncoding = activeFallbackEncoding
    ): DecodedTextResult {
        if (bytes.isEmpty()) {
            return DecodedTextResult(
                text = "",
                declaredEncoding = id3EncodingLabel(declaredEncoding),
                detectedEncoding = "Vacío",
                rawHex = ""
            )
        }
        val hex = toHexPreview(bytes)
        val declaredLabel = id3EncodingLabel(declaredEncoding)

        val (decodedRaw, detectedLabel) = when (declaredEncoding) {
            0 -> {
                val hasNonAscii = bytes.any { (it.toInt() and 0xFF) >= 0x80 }
                val strictUtf8 = if (hasNonAscii) decodeStrictUtf8(bytes) else null
                when {
                    strictUtf8 != null && fallback != TextFallbackEncoding.LATIN1 && fallback != TextFallbackEncoding.LATIN9 ->
                        strictUtf8 to "UTF-8 (declarado 0)"
                    else -> {
                        val fb = decodeWithFallback(bytes, fallback)
                        fb.first to fb.second
                    }
                }
            }
            1 -> decodeUtf16WithBomOrHeuristic(bytes)
            2 -> {
                val stripped = stripUtf16TrailingNulls(bytes)
                splitAndJoinUtf16(stripped, CHARSET_UTF16BE) to "UTF-16BE"
            }
            3 -> {
                val strict = decodeStrictUtf8(bytes)
                if (strict != null) {
                    strict to "UTF-8"
                } else {
                    val fb = decodeWithFallback(bytes, if (fallback == TextFallbackEncoding.UTF8) TextFallbackEncoding.CP1252 else fallback)
                    fb.first to "${fb.second} (respaldo UTF-8 inválido)"
                }
            }
            else -> {
                val strict = decodeStrictUtf8(bytes)
                if (strict != null) {
                    strict to "UTF-8"
                } else {
                    val fb = decodeWithFallback(bytes, fallback)
                    fb.first to fb.second
                }
            }
        }

        val cleaned = cleanMultiValueNulls(decodedRaw)
        val repaired = repairMojibake(cleaned)
        return DecodedTextResult(
            text = repaired,
            declaredEncoding = declaredLabel,
            detectedEncoding = if (repaired != cleaned) "$detectedLabel + mojibake" else detectedLabel,
            rawHex = hex,
            wasMojibakeRepaired = repaired != cleaned,
            hasUnrecoverableReplacement = '\uFFFD' in repaired
        )
    }

    /**
     * Decodifica bytes de etiquetas genéricas sin byte de codificación declarado
     * (ID3v1, Vorbis Comments, WAV INFO, AIFF NAME/AUTH, átomos MP4 desconocidos).
     */
    fun decodeGenericTagBytes(
        bytes: ByteArray,
        fallback: TextFallbackEncoding = activeFallbackEncoding
    ): String = decodeGenericTagBytesDetailed(bytes, fallback).text

    fun decodeGenericTagBytesDetailed(
        bytes: ByteArray,
        fallback: TextFallbackEncoding = activeFallbackEncoding
    ): DecodedTextResult {
        if (bytes.isEmpty()) {
            return DecodedTextResult("", "Sin declarar", "Vacío", "")
        }
        val trimmedBytes = trimTrailingNullBytes(bytes)
        if (trimmedBytes.isEmpty()) {
            return DecodedTextResult("", "Sin declarar", "Vacío", toHexPreview(bytes))
        }
        val hex = toHexPreview(trimmedBytes)
        val strictUtf8 = decodeStrictUtf8(trimmedBytes)
        val (decodedRaw, detected) = if (strictUtf8 != null) {
            strictUtf8 to "UTF-8"
        } else {
            val effFallback = if (fallback == TextFallbackEncoding.UTF8) TextFallbackEncoding.CP1252 else fallback
            decodeWithFallback(trimmedBytes, effFallback)
        }
        val cleaned = cleanMultiValueNulls(decodedRaw)
        val repaired = repairMojibake(cleaned)
        return DecodedTextResult(
            text = repaired,
            declaredEncoding = "Sin declarar",
            detectedEncoding = if (repaired != cleaned) "$detected + mojibake" else detected,
            rawHex = hex,
            wasMojibakeRepaired = repaired != cleaned,
            hasUnrecoverableReplacement = '\uFFFD' in repaired
        )
    }

    /**
     * Decodifica un archivo de texto de letras (.lrc, .txt, .ttml, .srt, .vtt):
     * - Detecta BOM (UTF-32 LE/BE, UTF-8, UTF-16 LE/BE).
     * - Sin BOM, intenta UTF-8 estricto; si falla, usa [fallback] (Windows-1252 por defecto).
     * - Quita BOM y normaliza saltos de línea a `\n`.
     */
    fun decodeTextFileBytes(
        bytes: ByteArray,
        fallback: TextFallbackEncoding = activeFallbackEncoding
    ): String {
        if (bytes.isEmpty()) return ""
        val decoded: String = when {
            bytes.size >= 4 &&
                b(bytes, 0) == 0x00 && b(bytes, 1) == 0x00 && b(bytes, 2) == 0xFE && b(bytes, 3) == 0xFF -> {
                String(bytes, 4, bytes.size - 4, CHARSET_UTF32BE)
            }
            bytes.size >= 4 &&
                b(bytes, 0) == 0xFF && b(bytes, 1) == 0xFE && b(bytes, 2) == 0x00 && b(bytes, 3) == 0x00 -> {
                String(bytes, 4, bytes.size - 4, CHARSET_UTF32LE)
            }
            bytes.size >= 3 &&
                b(bytes, 0) == 0xEF && b(bytes, 1) == 0xBB && b(bytes, 2) == 0xBF -> {
                String(bytes, 3, bytes.size - 3, CHARSET_UTF8)
            }
            bytes.size >= 2 && b(bytes, 0) == 0xFF && b(bytes, 1) == 0xFE -> {
                String(bytes, 2, bytes.size - 2, CHARSET_UTF16LE)
            }
            bytes.size >= 2 && b(bytes, 0) == 0xFE && b(bytes, 1) == 0xFF -> {
                String(bytes, 2, bytes.size - 2, CHARSET_UTF16BE)
            }
            else -> {
                val strict = decodeStrictUtf8(bytes)
                if (strict != null) {
                    strict
                } else {
                    val effFallback = if (fallback == TextFallbackEncoding.UTF8) TextFallbackEncoding.CP1252 else fallback
                    decodeWithFallback(bytes, effFallback).first
                }
            }
        }
        val withoutBom = if (decoded.startsWith('\uFEFF')) decoded.substring(1) else decoded
        return withoutBom.replace("\r\n", "\n").replace('\r', '\n')
    }

    /**
     * Codifica texto de letras para guardar o exportar siempre en UTF-8 sin BOM.
     */
    fun encodeUtf8NoBom(text: String): ByteArray {
        val clean = if (text.startsWith('\uFEFF')) text.substring(1) else text
        return clean.replace("\r\n", "\n").replace('\r', '\n').toByteArray(CHARSET_UTF8)
    }

    /**
     * Repara mojibake típico (UTF-8 leído erróneamente como Latin-1 / Windows-1252), hasta 2 pasadas
     * para doble codificación (ej. "ÃƒÂ©" -> "é"). No altera texto legítimo como "Ângela", "São Paulo",
     * "Ñandú" ni una "Ã" aislada.
     */
    fun repairMojibake(input: String): String {
        if (input.isEmpty()) return input
        var current = input
        repeat(2) {
            val initialScore = countSuspiciousMojibakePairs(current)
            if (initialScore == 0) return current
            if (!allCharsInLatin1OrCp1252(current)) return current

            val candidate = tryRepairOnce(current, useCp1252 = true)
                ?: tryRepairOnce(current, useCp1252 = false)
                ?: return current

            if ('\uFFFD' in candidate) return current
            val newScore = countSuspiciousMojibakePairs(candidate)
            if (newScore < initialScore) {
                current = candidate
            } else {
                return current
            }
        }
        return current
    }

    private fun tryRepairOnce(text: String, useCp1252: Boolean): String? {
        val bytes = if (useCp1252) encodeCp1252OrNull(text) else encodeLatin1OrNull(text)
        bytes ?: return null
        return decodeStrictUtf8(bytes)
    }

    private fun allCharsInLatin1OrCp1252(text: String): Boolean {
        for (ch in text) {
            if (ch.code <= 0xFF) continue
            if (ch !in CP1252_REVERSE_MAP) return false
        }
        return true
    }

    private fun encodeCp1252OrNull(text: String): ByteArray? {
        val out = ByteArray(text.length)
        for (i in text.indices) {
            val ch = text[i]
            if (ch.code <= 0xFF) {
                out[i] = ch.code.toByte()
            } else {
                val mapped = CP1252_REVERSE_MAP[ch] ?: return null
                out[i] = mapped
            }
        }
        return out
    }

    private fun encodeLatin1OrNull(text: String): ByteArray? {
        val out = ByteArray(text.length)
        for (i in text.indices) {
            val code = text[i].code
            if (code > 0xFF) return null
            out[i] = code.toByte()
        }
        return out
    }

    private fun charToCp1252ByteInt(ch: Char): Int? {
        if (ch.code <= 0xFF) return ch.code
        return CP1252_REVERSE_MAP[ch]?.let { it.toInt() and 0xFF }
    }

    /**
     * Cuenta secuencias típicas de mojibake UTF-8 interpretado como CP1252/Latin-1:
     * - "Ã" (0xC3) / "Â" (0xC2) seguido de byte CP1252 en 0x80..0xBF
     * - "â" (0xE2) seguido de byte CP1252 en 0x80..0xBF (ej. "â€" para comillas/guiones)
     * - "Ãƒ" (doble codificación UTF-8)
     */
    internal fun countSuspiciousMojibakePairs(text: String): Int {
        var count = 0
        var i = 0
        val len = text.length
        while (i + 1 < len) {
            val c1 = text[i]
            val c2 = text[i + 1]
            val b2 = charToCp1252ByteInt(c2)
            when {
                (c1 == '\u00C3' || c1 == '\u00C2') && b2 != null && b2 in 0x80..0xBF -> {
                    count++
                    i += 2
                }
                c1 == '\u00E2' && b2 != null && b2 in 0x80..0xBF -> {
                    count++
                    i += if (i + 2 < len) 3 else 2
                }
                c1 == '\u00C3' && c2 == '\u0192' -> { // doble codificación: Ãƒ
                    count++
                    i += 2
                }
                else -> i++
            }
        }
        return count
    }

    /**
     * Analiza un campo de texto guardado en BD y determina si es sospechoso
     * (mojibake recuperable, U+FFFD no recuperable o `?` repetidos/entre letras).
     */
    fun analyzeFieldIssue(fieldKey: String, fieldLabel: String, value: String): FieldTextIssue? {
        if (value.isBlank()) return null
        if ('\uFFFD' in value) {
            return FieldTextIssue(
                fieldKey = fieldKey,
                fieldLabel = fieldLabel,
                before = value,
                after = value,
                reason = "Carácter  (U+FFFD) no recuperable desde el texto guardado",
                isRecoverable = false
            )
        }
        val repaired = repairMojibake(value)
        if (repaired != value) {
            return FieldTextIssue(
                fieldKey = fieldKey,
                fieldLabel = fieldLabel,
                before = value,
                after = repaired,
                reason = "Codificación mezclada (mojibake) detectada",
                isRecoverable = true
            )
        }
        if (DOUBLE_QUESTION_IN_WORD_REGEX.containsMatchIn(value) || QUESTION_BETWEEN_LETTERS_REGEX.containsMatchIn(value)) {
            return FieldTextIssue(
                fieldKey = fieldKey,
                fieldLabel = fieldLabel,
                before = value,
                after = value,
                reason = "Signos '?' sospechosos dentro de palabra (posible pérdida de acentos)",
                isRecoverable = false
            )
        }
        return null
    }

    fun isSuspiciousText(value: String): Boolean = analyzeFieldIssue("", "", value) != null

    /**
     * Normaliza texto para búsqueda insensible a acentos y mayúsculas ("canción" == "cancion").
     */
    fun normalizeForSearch(raw: String): String {
        if (raw.isBlank()) return ""
        val decomposed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
        return COMBINING_MARKS_REGEX.replace(decomposed, "").lowercase(SPANISH_LOCALE)
    }

    /**
     * Comparador español con [Collator] (`Ñ` después de `N`, acentos agrupados con su letra base).
     */
    fun spanishCollator(): Collator = Collator.getInstance(SPANISH_LOCALE).apply {
        strength = Collator.PRIMARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }

    /**
     * Decodifica bytes usando Windows-1252 con la tabla exacta para 0x80..0x9F.
     */
    fun decodeWindows1252(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): String {
        if (length <= 0) return ""
        val sb = StringBuilder(length)
        val end = minOf(bytes.size, offset + length)
        for (i in offset until end) {
            val v = bytes[i].toInt() and 0xFF
            if (v in 0x80..0x9F) {
                sb.append(CP1252_80_TO_9F[v - 0x80])
            } else {
                sb.append(v.toChar())
            }
        }
        return sb.toString()
    }

    fun toHexPreview(bytes: ByteArray, maxBytes: Int = 24): String {
        if (bytes.isEmpty()) return ""
        val count = minOf(bytes.size, maxBytes)
        val sb = StringBuilder(count * 3)
        val hex = "0123456789ABCDEF"
        for (i in 0 until count) {
            val v = bytes[i].toInt() and 0xFF
            if (i > 0) sb.append(' ')
            sb.append(hex[v ushr 4])
            sb.append(hex[v and 0x0F])
        }
        if (bytes.size > maxBytes) sb.append(" …")
        return sb.toString()
    }

    private fun decodeUtf16WithBomOrHeuristic(bytes: ByteArray): Pair<String, String> {
        if (bytes.size >= 2) {
            val b0 = b(bytes, 0)
            val b1 = b(bytes, 1)
            if (b0 == 0xFF && b1 == 0xFE) {
                val payload = bytes.copyOfRange(2, bytes.size)
                return splitAndJoinUtf16(stripUtf16TrailingNulls(payload), CHARSET_UTF16LE) to "UTF-16LE (BOM)"
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                val payload = bytes.copyOfRange(2, bytes.size)
                return splitAndJoinUtf16(stripUtf16TrailingNulls(payload), CHARSET_UTF16BE) to "UTF-16BE (BOM)"
            }
        }
        // Sin BOM: deducir LE vs BE por la frecuencia de bytes cero en posiciones pares/impares
        var evenZeros = 0
        var oddZeros = 0
        for (i in bytes.indices) {
            if (bytes[i] == 0.toByte()) {
                if ((i and 1) == 0) evenZeros++ else oddZeros++
            }
        }
        val useBe = evenZeros > oddZeros
        val charset = if (useBe) CHARSET_UTF16BE else CHARSET_UTF16LE
        val label = if (useBe) "UTF-16BE (sin BOM)" else "UTF-16LE (sin BOM)"
        return splitAndJoinUtf16(stripUtf16TrailingNulls(bytes), charset) to label
    }

    private fun splitAndJoinUtf16(bytes: ByteArray, charset: Charset): String {
        if (bytes.isEmpty()) return ""
        val evenLen = bytes.size - (bytes.size and 1)
        if (evenLen <= 0) return ""
        val raw = String(bytes, 0, evenLen, charset)
        return raw.removePrefix("\uFEFF")
    }

    private fun stripUtf16TrailingNulls(bytes: ByteArray): ByteArray {
        var end = bytes.size - (bytes.size and 1)
        while (end >= 2 && bytes[end - 2] == 0.toByte() && bytes[end - 1] == 0.toByte()) {
            end -= 2
        }
        return if (end == bytes.size) bytes else bytes.copyOfRange(0, end)
    }

    private fun trimTrailingNullBytes(bytes: ByteArray): ByteArray {
        var end = bytes.size
        while (end > 0 && (bytes[end - 1] == 0.toByte() || bytes[end - 1] == ' '.code.toByte())) {
            end--
        }
        return if (end == bytes.size) bytes else bytes.copyOfRange(0, end)
    }

    private fun cleanMultiValueNulls(raw: String): String {
        if ('\u0000' !in raw) return raw.trimEnd(' ', '\u0000')
        val parts = raw.split('\u0000')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return if (parts.isEmpty()) "" else parts.joinToString(", ")
    }

    internal fun decodeStrictUtf8(bytes: ByteArray): String? {
        return try {
            val decoder = CHARSET_UTF8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeWithFallback(bytes: ByteArray, fallback: TextFallbackEncoding): Pair<String, String> =
        when (fallback) {
            TextFallbackEncoding.LATIN1 -> String(bytes, CHARSET_ISO_8859_1) to "ISO-8859-1"
            TextFallbackEncoding.LATIN9 -> String(bytes, CHARSET_ISO_8859_15) to "ISO-8859-15"
            TextFallbackEncoding.UTF8 -> {
                decodeStrictUtf8(bytes)?.let { it to "UTF-8" }
                    ?: (decodeWindows1252(bytes) to "Windows-1252 (respaldo)")
            }
            TextFallbackEncoding.AUTO, TextFallbackEncoding.CP1252 -> decodeWindows1252(bytes) to "Windows-1252"
        }

    private fun id3EncodingLabel(encoding: Int): String = when (encoding) {
        0 -> "ID3 #0 (ISO-8859-1)"
        1 -> "ID3 #1 (UTF-16 BOM)"
        2 -> "ID3 #2 (UTF-16BE)"
        3 -> "ID3 #3 (UTF-8)"
        else -> "ID3 #$encoding"
    }

    private fun b(bytes: ByteArray, idx: Int): Int = bytes[idx].toInt() and 0xFF
}
