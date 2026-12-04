package com.example.lyrics

import com.example.model.LrcDocument
import com.example.model.LrcLine
import com.example.model.LrcParser
import com.example.model.LrcWordSpan
import com.example.model.LyricsQualityType
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.Charset
import kotlin.math.abs

enum class LyricsFileFormat(
    val key: String,
    val displayLabel: String,
    val extensions: List<String>
) {
    ENHANCED_LRC("enhanced_lrc", "LRC mejorado", listOf("lrc")),
    LRC("lrc", "LRC", listOf("lrc")),
    TTML("ttml", "TTML", listOf("ttml", "xml")),
    RICHSYNC_JSON("richsync", "RichSync JSON", listOf("json")),
    QRC("qrc", "QRC (texto plano)", listOf("qrc")),
    YRC("yrc", "YRC (texto plano)", listOf("yrc")),
    KRC("krc", "KRC (texto plano)", listOf("krc")),
    PLAIN_TEXT("txt", "Texto plano", listOf("txt"));

    companion object {
        val supportedExtensions: Set<String> = setOf("lrc", "ttml", "xml", "json", "qrc", "yrc", "krc", "txt")

        fun fromKey(key: String?): LyricsFileFormat? = entries.find {
            it.key.equals(key?.trim(), ignoreCase = true)
        }

        fun isSupportedExtension(fileName: String?): Boolean {
            val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
            return ext in supportedExtensions
        }
    }
}

sealed class LyricsParseResult {
    data class Success(
        val document: LrcDocument,
        val format: LyricsFileFormat,
        val qualityType: LyricsQualityType,
        val rawNormalizedText: String,
        val previewLines: List<String>
    ) : LyricsParseResult()

    data class Error(
        val message: String,
        val isEncrypted: Boolean = false
    ) : LyricsParseResult()
}

/**
 * Detector y parser unificado para archivos de letras locales e importados:
 * - TTML (palabras, líneas, traducciones y romanización)
 * - RichSync JSON (tiempos por palabra y traducciones opcionales)
 * - QRC, YRC y KRC únicamente en texto plano (sin descifrado; rechaza archivos cifrados con aviso claro)
 * - LRC estándar, LRC mejorado (`<mm:ss.xx>`) y texto plano (`.txt`)
 */
object LyricsFormatParser {

    const val ENCRYPTED_LYRICS_ERROR =
        "Este archivo está cifrado o usa un formato propietario protegido y no puede cargarse."

    private val qrcLineRegex = Regex("""^\[(\d+),(\d+)]\s*(.+)$""")
    private val qrcWordRegex = Regex("""([^()\[\]]*?)\((\d+),(\d+)(?:,\d+)?\)""")
    private val yrcWordRegex = Regex("""\((\d+),(\d+)(?:,\d+)?\)([^(\[]*)""")
    private val krcWordRegex = Regex("""<(\d+),(\d+)(?:,\d+)?>([^<\[]*)""")
    private val pureHexBlobRegex = Regex("""^[0-9A-Fa-f\s]{80,}$""")
    private val pureBase64BlobRegex = Regex("""^[A-Za-z0-9+/=]{120,}$""")
    private val qrcXmlLyricAttrRegex = Regex("""LyricContent\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
    private val qrcXmlEncryptAttrRegex = Regex("""(?:Encrypt|Encrypted)\s*=\s*"(?:1|true|yes)"""", RegexOption.IGNORE_CASE)
    private val krcMetaTagRegex = Regex("""^\[(id|ar|ti|al|by|offset|total|hash|sign|qq|language|kana):.*]$""", RegexOption.IGNORE_CASE)

    fun parseBytes(
        bytes: ByteArray,
        fileName: String? = null,
        sourceLabel: String? = null
    ): LyricsParseResult {
        if (bytes.isEmpty()) {
            return LyricsParseResult.Error("El archivo seleccionado está vacío.")
        }
        if (looksLikeBinaryOrEncryptedBytes(bytes, fileName)) {
            return LyricsParseResult.Error(ENCRYPTED_LYRICS_ERROR, isEncrypted = true)
        }
        val decodedText = decodeBytesToString(bytes)
        if (decodedText.isBlank()) {
            return LyricsParseResult.Error("El archivo no contiene texto legible.")
        }
        return parseContent(decodedText, fileName = fileName, sourceLabel = sourceLabel)
    }

    fun parseContent(
        rawContent: String,
        fileName: String? = null,
        sourceLabel: String? = null
    ): LyricsParseResult {
        val normalized = stripBom(rawContent).replace("\r\n", "\n").replace('\r', '\n')
        if (normalized.isBlank()) {
            return LyricsParseResult.Error("El archivo de letras está vacío.")
        }

        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()

        // Validación estricta antes de intentar cualquier parseo: sin descifrado/desofuscación
        if (looksEncryptedText(normalized, ext)) {
            return LyricsParseResult.Error(ENCRYPTED_LYRICS_ERROR, isEncrypted = true)
        }

        val detectedFormat = detectFormat(normalized, ext)
        val effectiveSource = sourceLabel?.takeIf { it.isNotBlank() } ?: "import:${detectedFormat.key}"

        val doc = when (detectedFormat) {
            LyricsFileFormat.TTML -> LrcParser.parseTtml(normalized, sourceLabel = effectiveSource)
            LyricsFileFormat.RICHSYNC_JSON -> parseRichSyncJson(normalized, sourceLabel = effectiveSource)
                ?: return LyricsParseResult.Error("El archivo JSON no coincide con un formato RichSync válido.")
            LyricsFileFormat.QRC -> parsePlainQrc(normalized, sourceLabel = effectiveSource)
                ?: return LyricsParseResult.Error("No se encontraron marcas temporales QRC en texto plano válidas.")
            LyricsFileFormat.YRC -> parsePlainYrc(normalized, sourceLabel = effectiveSource)
                ?: return LyricsParseResult.Error("No se encontraron marcas temporales YRC en texto plano válidas.")
            LyricsFileFormat.KRC -> parsePlainKrc(normalized, sourceLabel = effectiveSource)
                ?: return LyricsParseResult.Error("No se encontraron marcas temporales KRC en texto plano válidas.")
            LyricsFileFormat.ENHANCED_LRC,
            LyricsFileFormat.LRC -> LrcParser.parseLrcOnly(normalized, sourceLabel = effectiveSource)
            LyricsFileFormat.PLAIN_TEXT -> LrcParser.fromPlainLyrics(normalized, sourceLabel = effectiveSource)
        }

        val finalDoc = if (doc.isEmpty && (detectedFormat == LyricsFileFormat.LRC || detectedFormat == LyricsFileFormat.ENHANCED_LRC)) {
            LrcParser.fromPlainLyrics(normalized, sourceLabel = effectiveSource)
        } else {
            doc
        }

        if (finalDoc.isEmpty) {
            return LyricsParseResult.Error("No se pudo extraer ninguna línea de letra del archivo.")
        }

        val resolvedFormat = when (detectedFormat) {
            LyricsFileFormat.LRC, LyricsFileFormat.ENHANCED_LRC -> when (finalDoc.qualityType()) {
                LyricsQualityType.WORD_BY_WORD -> LyricsFileFormat.ENHANCED_LRC
                LyricsQualityType.LINE_BY_LINE -> LyricsFileFormat.LRC
                else -> LyricsFileFormat.PLAIN_TEXT
            }
            else -> detectedFormat
        }
        val finalSource = sourceLabel?.takeIf { it.isNotBlank() } ?: "import:${resolvedFormat.key}"
        val taggedDoc = if (finalDoc.sourceLabel == finalSource) finalDoc else finalDoc.copy(sourceLabel = finalSource)

        val preview = taggedDoc.lines.asSequence()
            .map { line ->
                if (!line.secondaryText.isNullOrBlank()) "${line.text} (${line.secondaryText})"
                else line.text
            }
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "♪" }
            .take(8)
            .toList()

        return LyricsParseResult.Success(
            document = taggedDoc,
            format = resolvedFormat,
            qualityType = taggedDoc.qualityType(),
            rawNormalizedText = normalized,
            previewLines = preview
        )
    }

    fun detectFormat(rawContent: String, extensionHint: String = ""): LyricsFileFormat {
        val trimmed = rawContent.trimStart()
        val ext = extensionHint.lowercase()

        if (LrcParser.looksLikeTtml(trimmed)) {
            return LyricsFileFormat.TTML
        }
        if (looksLikeRichSyncJson(trimmed)) {
            return LyricsFileFormat.RICHSYNC_JSON
        }
        if (looksLikePlainQrc(trimmed)) {
            return LyricsFileFormat.QRC
        }
        if (looksLikePlainKrc(trimmed)) {
            return LyricsFileFormat.KRC
        }
        if (looksLikePlainYrc(trimmed)) {
            return LyricsFileFormat.YRC
        }
        val lrcProbe = LrcParser.parseLrcOnly(trimmed, sourceLabel = "probe")
        if (!lrcProbe.isEmpty) {
            return if (lrcProbe.hasEnhancedTiming) LyricsFileFormat.ENHANCED_LRC else LyricsFileFormat.LRC
        }
        return when (ext) {
            "ttml", "xml" -> LyricsFileFormat.TTML
            "json" -> LyricsFileFormat.RICHSYNC_JSON
            "qrc" -> LyricsFileFormat.QRC
            "yrc" -> LyricsFileFormat.YRC
            "krc" -> LyricsFileFormat.KRC
            "lrc" -> LyricsFileFormat.LRC
            else -> LyricsFileFormat.PLAIN_TEXT
        }
    }

    fun looksLikeBinaryOrEncryptedBytes(bytes: ByteArray, fileName: String? = null): Boolean {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (bytes.size >= 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            // KRC cifrado oficial ("krc1")
            if (b0 == 'k'.code && b1 == 'r'.code && b2 == 'c'.code && b3 == '1'.code) return true
            // ZIP / GZIP / ZLIB / QRC binario
            if (b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04) return true
            if (b0 == 0x1F && b1 == 0x8B) return true
            if (b0 == 0x78 && (b1 == 0x9C || b1 == 0x01 || b1 == 0xDA)) return true
            if (ext == "qrc" && b0 == 0x9E && b1 == 0xC6) return true
        }

        // Permitir BOM UTF-16LE/BE
        val hasUtf16Bom = bytes.size >= 2 && (
            ((bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xFE) ||
                ((bytes[0].toInt() and 0xFF) == 0xFE && (bytes[1].toInt() and 0xFF) == 0xFF)
            )
        if (!hasUtf16Bom) {
            val sampleLen = minOf(bytes.size, 1024)
            var controlCount = 0
            for (i in 0 until sampleLen) {
                val c = bytes[i].toInt() and 0xFF
                if (c == 0 || (c < 0x20 && c != 0x09 && c != 0x0A && c != 0x0D)) {
                    controlCount++
                }
            }
            if (sampleLen > 0 && controlCount.toDouble() / sampleLen.toDouble() > 0.04) {
                return true
            }
        }
        return false
    }

    fun looksEncryptedText(content: String, extensionHint: String = ""): Boolean {
        val trimmed = content.trim()
        val ext = extensionHint.lowercase()

        if (trimmed.startsWith("krc1", ignoreCase = true)) return true

        val replacementChars = trimmed.count { it == '\uFFFD' }
        if (replacementChars >= 4 && replacementChars.toDouble() / trimmed.length.coerceAtLeast(1) > 0.02) {
            return true
        }

        if (qrcXmlEncryptAttrRegex.containsMatchIn(trimmed)) return true

        // QRC XML con LyricContent hex/ofuscado sin marcas [start,dur]
        val xmlAttrMatch = qrcXmlLyricAttrRegex.find(trimmed)
        if (xmlAttrMatch != null) {
            val inner = xmlAttrMatch.groupValues[1].trim()
            if (inner.isNotEmpty() && (pureHexBlobRegex.matches(inner) || pureBase64BlobRegex.matches(inner))) {
                return true
            }
        }

        // Blob hex o base64 sin saltos de texto normal en formatos propietarios o cuando no hay marcas legibles
        val noWhitespace = trimmed.replace(Regex("""\s+"""), "")
        if (pureHexBlobRegex.matches(noWhitespace) ||
            ((ext in setOf("qrc", "yrc", "krc")) && pureBase64BlobRegex.matches(noWhitespace))
        ) {
            return true
        }

        // JSON envuelto con bandera explícita encrypted=true o payload cifrado sin líneas legibles
        if (trimmed.startsWith("{")) {
            val obj = runCatching { JSONObject(trimmed) }.getOrNull()
            if (obj != null) {
                if (obj.optBoolean("encrypted", false) || obj.optBoolean("isEncrypted", false)) {
                    return true
                }
                val qrcRaw = obj.optString("qrc", "").trim()
                if (qrcRaw.isNotEmpty() && (pureHexBlobRegex.matches(qrcRaw) || pureBase64BlobRegex.matches(qrcRaw))) {
                    return true
                }
                val krcRaw = obj.optString("krc", "").trim()
                if (krcRaw.startsWith("krc1", ignoreCase = true) || pureBase64BlobRegex.matches(krcRaw)) {
                    return true
                }
            }
        }
        return false
    }

    fun looksLikeRichSyncJson(raw: String): Boolean {
        val t = raw.trimStart()
        val looksStructuralJson = when {
            t.startsWith("{") -> true
            t.startsWith("[") -> t.drop(1).trimStart().let { it.startsWith("{") || it.startsWith("]") }
            else -> false
        }
        if (!looksStructuralJson) return false
        return parseRichSyncJson(t) != null
    }

    fun looksLikePlainQrc(raw: String): Boolean {
        val t = raw.trimStart()
        if (t.contains("<QrcInfos", ignoreCase = true) || t.contains("<Lyric_1", ignoreCase = true)) {
            val attr = qrcXmlLyricAttrRegex.find(t)?.groupValues?.getOrNull(1)
            if (attr != null && attr.contains("[") && attr.contains("(")) return true
        }
        return t.lineSequence().any { line ->
            val clean = line.trim()
            val m = qrcLineRegex.find(clean) ?: return@any false
            val body = m.groupValues[3]
            qrcWordRegex.containsMatchIn(body) && !body.trimStart().startsWith("(")
        }
    }

    fun looksLikePlainYrc(raw: String): Boolean {
        val t = raw.trimStart()
        return t.lineSequence().any { line ->
            val m = qrcLineRegex.find(line.trim()) ?: return@any false
            val body = m.groupValues[3].trimStart()
            body.startsWith("(") && yrcWordRegex.containsMatchIn(body)
        }
    }

    fun looksLikePlainKrc(raw: String): Boolean {
        val t = raw.trimStart()
        return t.lineSequence().any { line ->
            val m = qrcLineRegex.find(line.trim()) ?: return@any false
            val body = m.groupValues[3]
            krcWordRegex.containsMatchIn(body)
        }
    }

    /**
     * Parsea formato RichSync JSON en variantes comunes:
     * - Array `[ { ts, te, x, l: [{ c, o, e/d }] } ]`
     * - Objeto `{ richsync|lines|l|body|subtitles: [...] }`
     * - Variantes con `startTimeMs`/`endTimeMs` + `words`/`segments` y traducciones opcionales (`t`/`translation`/`romanization`)
     */
    fun parseRichSyncJson(rawJson: String, sourceLabel: String = "richsync"): LrcDocument? = runCatching {
        val trimmed = rawJson.trim()
        val looksStructuralJson = when {
            trimmed.startsWith("{") -> true
            trimmed.startsWith("[") -> trimmed.drop(1).trimStart().let { it.startsWith("{") || it.startsWith("]") }
            else -> false
        }
        if (!looksStructuralJson) return@runCatching null

        val parsedLines = mutableListOf<LrcLine>()
        var offsetMs = 0L

        val lineArray: JSONArray = when {
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
            trimmed.startsWith("{") -> {
                val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return@runCatching null
                offsetMs = root.optLong("offsetMs", root.optLong("offset", 0L))
                extractRichSyncArray(root)
            }
            else -> null
        } ?: return@runCatching null

        for (i in 0 until lineArray.length()) {
            val item = lineArray.optJSONObject(i) ?: continue
            val lineStart = readTimeMs(item, "ts", "startTimeMs", "startMs", "start", "begin") ?: continue
            val lineEndExplicit = readTimeMs(item, "te", "endTimeMs", "endMs", "end")
            val lineDurExplicit = readTimeMs(item, "d", "dur", "durationMs", "duration")
            val lineEnd = lineEndExplicit ?: lineDurExplicit?.let { lineStart + it }

            val wordsArr = item.optJSONArray("l")
                ?: item.optJSONArray("words")
                ?: item.optJSONArray("segments")
                ?: item.optJSONArray("w")
                ?: item.optJSONArray("chars")

            val words = mutableListOf<LrcWordSpan>()
            if (wordsArr != null && wordsArr.length() > 0) {
                for (wIdx in 0 until wordsArr.length()) {
                    val wObj = wordsArr.optJSONObject(wIdx) ?: continue
                    val wText = wObj.optString("c", "")
                        .ifEmpty { wObj.optString("text", "") }
                        .ifEmpty { wObj.optString("word", "") }
                        .ifEmpty { wObj.optString("char", "") }
                    if (wText.isEmpty()) continue

                    val relOffset = readTimeMs(wObj, "o", "offset", "offsetMs")
                    val absStart = readTimeMs(wObj, "startTimeMs", "startMs", "start", "ts")
                    val wStart = when {
                        absStart != null -> if (absStart < lineStart && lineStart >= 1000L && lineEnd != null && lineStart + absStart <= lineEnd + 250L) {
                            lineStart + absStart
                        } else absStart
                        relOffset != null -> lineStart + relOffset
                        else -> lineStart
                    }

                    val relEnd = readTimeMs(wObj, "e")
                    val absEnd = readTimeMs(wObj, "endTimeMs", "endMs", "end")
                    val durMs = readTimeMs(wObj, "d", "dur", "durationMs", "duration")
                    val wEnd = when {
                        absEnd != null -> absEnd
                        relEnd != null -> if (relEnd < lineStart && relOffset != null) lineStart + relEnd else relEnd
                        durMs != null -> wStart + durMs
                        else -> Long.MAX_VALUE
                    }.let { if (it == Long.MAX_VALUE) Long.MAX_VALUE else it.coerceAtLeast(wStart + 40L) }

                    words += LrcWordSpan(startMs = wStart, endMs = wEnd, text = wText)
                }
            }

            val rawLineText = item.optString("x", "")
                .ifBlank { item.optString("text", "") }
                .ifBlank { item.optString("line", "") }
                .ifBlank { words.joinToString("") { it.text } }
                .trim()

            if (rawLineText.isBlank() && words.isEmpty()) continue

            val translation = listOf(
                item.optString("t", ""),
                item.optString("translation", ""),
                item.optString("trans", ""),
                item.optString("romanization", ""),
                item.optString("secondaryText", "")
            ).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n").ifBlank { null }

            val finalizedWords = finalizeLineWords(words, lineEnd)
            parsedLines += LrcLine(
                timestampMs = lineStart,
                text = rawLineText.ifBlank { "♪" },
                words = finalizedWords,
                secondaryText = translation
            )
        }

        if (parsedLines.isEmpty()) return@runCatching null
        val sorted = finalizeDocumentLines(parsedLines)
        LrcDocument(
            lines = sorted,
            offsetMs = offsetMs,
            isPlainOnly = false,
            sourceLabel = sourceLabel
        )
    }.getOrNull()

    /**
     * Parsea QRC en texto plano: `[lineStartMs,lineDurMs]word(wStartMs,wDurMs)...`
     * o envoltura XML QrcInfos en texto plano (`<Lyric_1 LyricContent="..."/>`).
     */
    fun parsePlainQrc(rawContent: String, sourceLabel: String = "qrc"): LrcDocument? {
        val textToScan = extractPlainQrcBody(rawContent)
        if (pureHexBlobRegex.matches(textToScan.replace(Regex("""\s+"""), ""))) return null

        val lines = mutableListOf<LrcLine>()
        textToScan.lineSequence().forEach { rawLine ->
            val clean = rawLine.trim()
            if (clean.isEmpty() || krcMetaTagRegex.matches(clean)) return@forEach
            val lineMatch = qrcLineRegex.find(clean) ?: return@forEach
            val lineStart = lineMatch.groupValues[1].toLongOrNull() ?: return@forEach
            val lineDur = lineMatch.groupValues[2].toLongOrNull()?.coerceAtLeast(40L) ?: 0L
            val body = lineMatch.groupValues[3]
            if (body.trimStart().startsWith("(") || krcWordRegex.containsMatchIn(body)) return@forEach

            val spans = mutableListOf<LrcWordSpan>()
            qrcWordRegex.findAll(body).forEach { m ->
                val wordText = m.groupValues[1]
                val rawStart = m.groupValues[2].toLongOrNull() ?: return@forEach
                val dur = m.groupValues[3].toLongOrNull()?.coerceAtLeast(40L) ?: 40L
                if (wordText.isNotEmpty()) {
                    val absStart = if (rawStart < lineStart && lineStart >= 1000L && rawStart <= lineDur + 200L) {
                        lineStart + rawStart
                    } else rawStart
                    spans += LrcWordSpan(startMs = absStart, endMs = absStart + dur, text = wordText)
                }
            }
            if (spans.isNotEmpty()) {
                val lineText = spans.joinToString("") { it.text }.trim().ifBlank { "♪" }
                lines += LrcLine(timestampMs = lineStart, text = lineText, words = spans)
            }
        }
        if (lines.isEmpty()) return null
        return LrcDocument(lines = finalizeDocumentLines(lines), isPlainOnly = false, sourceLabel = sourceLabel)
    }

    /**
     * Parsea YRC en texto plano: `[lineStartMs,lineDurMs](wStartMs,wDurMs,unused)word...`
     */
    fun parsePlainYrc(rawContent: String, sourceLabel: String = "yrc"): LrcDocument? {
        val lines = mutableListOf<LrcLine>()
        rawContent.lineSequence().forEach { rawLine ->
            val clean = rawLine.trim()
            if (clean.isEmpty() || krcMetaTagRegex.matches(clean)) return@forEach
            val lineMatch = qrcLineRegex.find(clean) ?: return@forEach
            val lineStart = lineMatch.groupValues[1].toLongOrNull() ?: return@forEach
            val lineDur = lineMatch.groupValues[2].toLongOrNull()?.coerceAtLeast(40L) ?: 0L
            val body = lineMatch.groupValues[3]

            val spans = mutableListOf<LrcWordSpan>()
            yrcWordRegex.findAll(body).forEach { m ->
                val rawStart = m.groupValues[1].toLongOrNull() ?: return@forEach
                val dur = m.groupValues[2].toLongOrNull()?.coerceAtLeast(40L) ?: 40L
                val wordText = m.groupValues[3]
                if (wordText.isNotEmpty()) {
                    val absStart = if (rawStart < lineStart && lineStart >= 1000L && rawStart <= lineDur + 200L) {
                        lineStart + rawStart
                    } else rawStart
                    spans += LrcWordSpan(startMs = absStart, endMs = absStart + dur, text = wordText)
                }
            }
            if (spans.isNotEmpty()) {
                val lineText = spans.joinToString("") { it.text }.trim().ifBlank { "♪" }
                lines += LrcLine(timestampMs = lineStart, text = lineText, words = spans)
            }
        }
        if (lines.isEmpty()) return null
        return LrcDocument(lines = finalizeDocumentLines(lines), isPlainOnly = false, sourceLabel = sourceLabel)
    }

    /**
     * Parsea KRC en texto plano: `[lineStartMs,lineDurMs]<wordOffsetMs,wordDurMs,unused>word...`
     * Nota: en KRC el offset de palabra es relativo a `lineStartMs`.
     */
    fun parsePlainKrc(rawContent: String, sourceLabel: String = "krc"): LrcDocument? {
        var offsetMs = 0L
        val lines = mutableListOf<LrcLine>()
        rawContent.lineSequence().forEach { rawLine ->
            val clean = rawLine.trim()
            if (clean.isEmpty()) return@forEach
            if (clean.startsWith("[offset:", ignoreCase = true) && clean.endsWith("]")) {
                offsetMs = clean.substringAfter(':').substringBefore(']').trim().toLongOrNull() ?: 0L
                return@forEach
            }
            if (krcMetaTagRegex.matches(clean)) return@forEach

            val lineMatch = qrcLineRegex.find(clean) ?: return@forEach
            val lineStart = lineMatch.groupValues[1].toLongOrNull() ?: return@forEach
            val body = lineMatch.groupValues[3]

            val spans = mutableListOf<LrcWordSpan>()
            krcWordRegex.findAll(body).forEach { m ->
                val relOffset = m.groupValues[1].toLongOrNull() ?: return@forEach
                val dur = m.groupValues[2].toLongOrNull()?.coerceAtLeast(40L) ?: 40L
                val wordText = m.groupValues[3]
                if (wordText.isNotEmpty()) {
                    val absStart = lineStart + relOffset
                    spans += LrcWordSpan(startMs = absStart, endMs = absStart + dur, text = wordText)
                }
            }
            if (spans.isNotEmpty()) {
                val lineText = spans.joinToString("") { it.text }.trim().ifBlank { "♪" }
                lines += LrcLine(timestampMs = lineStart, text = lineText, words = spans)
            }
        }
        if (lines.isEmpty()) return null
        return LrcDocument(
            lines = finalizeDocumentLines(lines),
            offsetMs = offsetMs,
            isPlainOnly = false,
            sourceLabel = sourceLabel
        )
    }

    private fun extractPlainQrcBody(rawContent: String): String {
        val attr = qrcXmlLyricAttrRegex.find(rawContent)?.groupValues?.getOrNull(1) ?: return rawContent
        return attr
            .replace("&#10;", "\n")
            .replace("&#13;", "")
            .replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    private fun extractRichSyncArray(root: JSONObject): JSONArray? {
        val keys = listOf("richsync", "lines", "l", "body", "subtitles", "lyrics")
        for (key in keys) {
            root.optJSONArray(key)?.let { return it }
            root.optJSONObject(key)?.let { nested ->
                extractRichSyncArray(nested)?.let { return it }
            }
        }
        return null
    }

    private fun readTimeMs(obj: JSONObject, vararg keys: String): Long? {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.opt(key) ?: continue
            when (value) {
                is Number -> return value.toLong().coerceAtLeast(0L)
                is String -> {
                    val clean = value.trim()
                    if (clean.isEmpty()) continue
                    clean.toLongOrNull()?.let { return it.coerceAtLeast(0L) }
                    LrcParser.parseTtmlTimeMs(clean)?.let { return it }
                }
            }
        }
        return null
    }

    private fun finalizeLineWords(words: List<LrcWordSpan>, lineEndMs: Long?): List<LrcWordSpan> {
        if (words.isEmpty()) return emptyList()
        return words.mapIndexed { idx, w ->
            val nextStart = words.getOrNull(idx + 1)?.startMs
            val resolvedEnd = when {
                w.endMs != Long.MAX_VALUE -> w.endMs
                nextStart != null -> nextStart.coerceAtLeast(w.startMs + 40L)
                lineEndMs != null -> lineEndMs.coerceAtLeast(w.startMs + 40L)
                else -> Long.MAX_VALUE
            }
            w.copy(endMs = resolvedEnd)
        }
    }

    private fun finalizeDocumentLines(lines: List<LrcLine>): List<LrcLine> {
        val sorted = lines.sortedBy { it.timestampMs }.toMutableList()
        // Merge concurrent plain translation lines (±40 ms) just like LrcParser
        val merged = mutableListOf<LrcLine>()
        var i = 0
        while (i < sorted.size) {
            val primary = sorted[i]
            val extras = mutableListOf<String>()
            if (!primary.secondaryText.isNullOrBlank()) {
                extras += primary.secondaryText
            }
            var j = i + 1
            while (j < sorted.size && abs(sorted[j].timestampMs - primary.timestampMs) <= 40L) {
                val cand = sorted[j]
                val txt = cand.text.trim()
                if (txt.isNotEmpty() && txt != "♪" && txt != primary.text.trim() && !cand.hasWordTiming) {
                    extras += txt
                }
                j++
            }
            merged += if (extras.isNotEmpty()) {
                primary.copy(secondaryText = extras.distinct().joinToString("\n"))
            } else {
                primary
            }
            i = j
        }
        for (idx in merged.indices) {
            val line = merged[idx]
            if (line.words.isNotEmpty()) {
                val nextLineStartMs = merged.getOrNull(idx + 1)?.timestampMs
                merged[idx] = line.copy(
                    words = LrcParser.normalizeLineWordSpans(
                        words = line.words,
                        lineStartMs = line.timestampMs,
                        nextLineStartMs = nextLineStartMs
                    )
                )
            }
        }
        return merged
    }

    private fun decodeBytesToString(bytes: ByteArray): String {
        val charset: Charset = when {
            bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xFE -> Charsets.UTF_16LE
            bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFE && (bytes[1].toInt() and 0xFF) == 0xFF -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return stripBom(String(bytes, charset))
    }

    private fun stripBom(text: String): String =
        if (text.isNotEmpty() && text[0] == '\uFEFF') text.substring(1) else text
}
