package com.example.model

import androidx.compose.runtime.Immutable
import com.example.lyrics.LyricsFormatParser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

/**
 * Clasificación estricta de calidad de letras para ranking y selección de versión:
 * WORD_BY_WORD > LINE_BY_LINE > PLAIN_TEXT > NONE.
 */
@Immutable
enum class LyricsQualityType(
    val rank: Int,
    val badgeLabel: String,
    val description: String
) {
    NONE(0, "Sin letra", "Sin contenido de letras"),
    PLAIN_TEXT(1, "Texto", "Letra sin marcas de tiempo"),
    LINE_BY_LINE(2, "Línea", "Sincronización por línea (.lrc / TTML)"),
    WORD_BY_WORD(3, "Palabra", "Sincronización palabra por palabra");

    companion object {
        fun fromRank(rank: Int): LyricsQualityType =
            entries.find { it.rank == rank } ?: NONE
    }
}

/**
 * Segmento o palabra individual con sincronización precisa (inicio y fin en ms)
 * compatible con LRC mejorado (<mm:ss.xx>), TTML (<span begin end>), RichSync JSON,
 * QRC/YRC/KRC en texto plano y formatos Metrolist / Apple Music.
 */
@Immutable
data class LrcWordSpan(
    val startMs: Long,
    val endMs: Long,
    val text: String
) {
    /**
     * Progreso continuo 0f..1f de esta palabra en la posición [positionMs] para relleno progresivo.
     */
    fun progressAt(positionMs: Long): Float {
        if (positionMs <= startMs) return 0f
        if (positionMs >= endMs) return 1f
        val span = (endMs - startMs).coerceAtLeast(1L)
        return ((positionMs - startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }
}

/**
 * Línea individual de letra sincronizada (.lrc / TTML / RichSync / QRC / YRC / KRC) o texto plano,
 * con soporte opcional de segunda línea traducida / romanizada.
 */
@Immutable
data class LrcLine(
    val timestampMs: Long,
    val text: String,
    val words: List<LrcWordSpan> = emptyList(),
    val secondaryText: String? = null
) {
    val hasWordTiming: Boolean get() = words.isNotEmpty()
}

/**
 * Documento LRC/TTML/RichSync/QRC/YRC/KRC parseado con soporte estándar, palabra por palabra,
 * líneas traducidas/romanizadas y respaldo en texto plano.
 */
@Immutable
data class LrcDocument(
    val lines: List<LrcLine> = emptyList(),
    val offsetMs: Long = 0L,
    val isPlainOnly: Boolean = false,
    val sourceLabel: String = "local"
) {
    val isEmpty: Boolean get() = lines.isEmpty()
    val hasEnhancedTiming: Boolean get() = lines.any { it.words.isNotEmpty() }
    val hasBilingualLines: Boolean get() = lines.any { !it.secondaryText.isNullOrBlank() }

    fun qualityType(): LyricsQualityType = when {
        lines.isEmpty() -> LyricsQualityType.NONE
        hasEnhancedTiming -> LyricsQualityType.WORD_BY_WORD
        !isPlainOnly -> LyricsQualityType.LINE_BY_LINE
        else -> LyricsQualityType.PLAIN_TEXT
    }

    /** Posición ajustada descontando el offset del archivo .lrc y el offset manual por canción. */
    fun adjustedPositionMs(positionMs: Long, extraOffsetMs: Long = 0L): Long =
        positionMs - (offsetMs + extraOffsetMs)

    /** Índice activo según la posición actual del reproductor y el offset combinado. */
    fun activeLineIndex(positionMs: Long, extraOffsetMs: Long = 0L): Int {
        if (lines.isEmpty() || isPlainOnly) return -1
        val adjusted = adjustedPositionMs(positionMs, extraOffsetMs)
        var active = -1
        for (i in lines.indices) {
            if (lines[i].timestampMs <= adjusted) {
                active = i
            } else {
                break
            }
        }
        return active
    }
}

/**
 * Parser robusto de letras compatible con:
 * - LRC estándar: `[mm:ss.xx] Línea` y múltiples marcas `[mm:ss.xx][mm:ss.yy] Coro`
 * - LRC mejorado: `[mm:ss.xx] <mm:ss.xx>Palabra <mm:ss.yy>otra`
 * - TTML (`<tt> ... <p begin="..." end="..."><span begin="..." end="...">palabra</span></p>`)
 * - RichSync JSON y QRC/YRC/KRC en texto plano (sin descifrado)
 * - Metrolist / Apple Music rango explícito: `<mm:ss.xx-mm:ss.yy>Palabra`, `[mm:ss.xx-mm:ss.yy]Palabra`,
 *   `<mm:ss.xx,mm:ss.yy>Palabra` o `<mm:ss.xx>Palabra</mm:ss.yy>`
 * - Pares consecutivos de palabra: `[mm:ss.xx]Palabra[mm:ss.yy] [mm:ss.yy]otra[mm:ss.zz]`
 * - Letras traducidas o romanizadas en segunda línea con marca de tiempo idéntica o ±40 ms
 * - Etiqueta `[offset:+/-ms]`
 */
object LrcParser {
    private val lineTimeRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordTimeRegex = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    private val rangeWordRegex = Regex(
        """[<\[](?:(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?)\s*[-–,]\s*(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?[>\]]([^<\[]*)"""
    )
    private val xmlWordRegex = Regex(
        """<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>([^<]+)</(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>"""
    )
    private val pairedBracketWordRegex = Regex(
        """\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]([^\[\]]+)\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]"""
    )
    private val offsetRegex = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val ttmlTagRegex = Regex("""<\s*(?:\w+:)?tt\b""", RegexOption.IGNORE_CASE)

    fun looksLikeTtml(rawContent: String): Boolean {
        val trimmed = rawContent.trimStart()
        return trimmed.startsWith("<") && (ttmlTagRegex.containsMatchIn(trimmed) ||
            (trimmed.contains("<body", ignoreCase = true) && trimmed.contains("begin=", ignoreCase = true)))
    }

    fun detectQualityType(rawContent: String?): LyricsQualityType {
        if (rawContent.isNullOrBlank()) return LyricsQualityType.NONE
        if (LyricsFormatParser.looksEncryptedText(rawContent)) return LyricsQualityType.NONE
        val doc = parseOrPlain(rawContent, sourceLabel = "detect")
        return doc.qualityType()
    }

    fun parse(rawContent: String, sourceLabel: String = "local"): LrcDocument {
        if (rawContent.isBlank()) return LrcDocument(sourceLabel = sourceLabel)
        if (LyricsFormatParser.looksEncryptedText(rawContent)) {
            return LrcDocument(sourceLabel = sourceLabel)
        }
        if (looksLikeTtml(rawContent)) {
            val ttmlDoc = parseTtml(rawContent, sourceLabel = sourceLabel)
            if (!ttmlDoc.isEmpty) return ttmlDoc
        }
        if (LyricsFormatParser.looksLikeRichSyncJson(rawContent)) {
            LyricsFormatParser.parseRichSyncJson(rawContent, sourceLabel = sourceLabel)?.let { return it }
        }
        if (LyricsFormatParser.looksLikePlainKrc(rawContent)) {
            LyricsFormatParser.parsePlainKrc(rawContent, sourceLabel = sourceLabel)?.let { return it }
        }
        if (LyricsFormatParser.looksLikePlainYrc(rawContent)) {
            LyricsFormatParser.parsePlainYrc(rawContent, sourceLabel = sourceLabel)?.let { return it }
        }
        if (LyricsFormatParser.looksLikePlainQrc(rawContent)) {
            LyricsFormatParser.parsePlainQrc(rawContent, sourceLabel = sourceLabel)?.let { return it }
        }
        return parseLrcOnly(rawContent, sourceLabel)
    }

    internal fun parseLrcOnly(rawContent: String, sourceLabel: String = "local"): LrcDocument {
        if (rawContent.isBlank()) return LrcDocument(sourceLabel = sourceLabel)
        var offsetMs = 0L
        val parsedLines = mutableListOf<LrcLine>()

        rawContent.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            val offsetMatch = offsetRegex.find(line)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }

            // 1) Formato rango explícito a nivel de línea completa: <mm:ss.xx-mm:ss.yy>palabra ... o [mm:ss.xx-mm:ss.yy]palabra ...
            val rangeMatches = rangeWordRegex.findAll(line).toList()
            if (rangeMatches.isNotEmpty()) {
                val spans = rangeMatches.mapNotNull { m ->
                    val s = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                    val e = toMs(m.groupValues[4], m.groupValues[5], m.groupValues[6]).coerceAtLeast(s + 40L)
                    val txt = m.groupValues[7]
                    if (txt.isEmpty()) null else LrcWordSpan(startMs = s, endMs = e, text = txt)
                }
                if (spans.isNotEmpty()) {
                    val clean = spans.joinToString("") { it.text }.trim().ifBlank { "♪" }
                    parsedLines += LrcLine(
                        timestampMs = spans.first().startMs,
                        text = clean,
                        words = spans
                    )
                    return@forEach
                }
            }

            // 2) Formato estilo Apple/XML con cierre <mm:ss.xx>palabra</mm:ss.yy> (opcionalmente precedido por [mm:ss.xx])
            val xmlMatches = xmlWordRegex.findAll(line).toList()
            if (xmlMatches.isNotEmpty()) {
                val leadLineTime = lineTimeRegex.find(line)?.let { parseTimestampMs(it) }
                val spans = xmlMatches.map { m ->
                    val s = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                    val e = toMs(m.groupValues[5], m.groupValues[6], m.groupValues[7]).coerceAtLeast(s + 40L)
                    LrcWordSpan(startMs = s, endMs = e, text = m.groupValues[4])
                }
                val clean = spans.joinToString("") { it.text }.trim().ifBlank { "♪" }
                parsedLines += LrcLine(
                    timestampMs = leadLineTime ?: spans.first().startMs,
                    text = clean,
                    words = spans
                )
                return@forEach
            }

            // 3) Formato por pares de corchetes en la misma línea: [00:12.00]Hola [00:12.40] [00:12.45]mundo[00:13.00]
            val pairedMatches = pairedBracketWordRegex.findAll(line).toList()
            if (pairedMatches.size >= 2 || (pairedMatches.size == 1 && lineTimeRegex.findAll(line).count() >= 2 && pairedMatches.first().groupValues[4].isNotBlank())) {
                val allTagMatches = lineTimeRegex.findAll(line).toList()
                // Comprobar si efectivamente alterna [inicio]texto[fin] sin texto fuera
                val looksLikeWordPairs = pairedMatches.sumOf { it.groupValues[4].trim().length } > 0 &&
                    allTagMatches.size >= 2 &&
                    !line.contains("<")
                if (looksLikeWordPairs && isWordPairedLine(line, allTagMatches)) {
                    val spans = mutableListOf<LrcWordSpan>()
                    var lineStart = parseTimestampMs(allTagMatches.first())
                    for (idx in 0 until allTagMatches.size - 1 step 2) {
                        val openTag = allTagMatches[idx]
                        val closeTag = allTagMatches[idx + 1]
                        val s = parseTimestampMs(openTag)
                        val e = parseTimestampMs(closeTag).coerceAtLeast(s + 40L)
                        val seg = line.substring(openTag.range.last + 1, closeTag.range.first)
                        if (seg.isNotEmpty()) {
                            spans += LrcWordSpan(startMs = s, endMs = e, text = seg)
                        }
                    }
                    if (spans.isNotEmpty()) {
                        lineStart = spans.first().startMs
                        val clean = spans.joinToString("") { it.text }.trim().ifBlank { "♪" }
                        parsedLines += LrcLine(timestampMs = lineStart, text = clean, words = spans)
                        return@forEach
                    }
                }
            }

            // 4) LRC estándar y LRC mejorado (<mm:ss.xx>)
            val matches = lineTimeRegex.findAll(line).toList()
            if (matches.isEmpty()) return@forEach

            val rawBody = lineTimeRegex.replace(line, "").trim()
            val cleanText = wordTimeRegex.replace(rawBody, "").trim()

            matches.forEach { match ->
                val totalMs = parseTimestampMs(match)
                val wordSpans = if (matches.size == 1) {
                    parseWordSpans(rawBody, totalMs)
                } else {
                    emptyList()
                }
                parsedLines += LrcLine(
                    timestampMs = totalMs,
                    text = cleanText.ifBlank { "♪" },
                    words = wordSpans
                )
            }
        }

        val sorted = parsedLines.sortedBy { it.timestampMs }.toMutableList()
        val merged = mergeTranslationLines(sorted)

        for (i in merged.indices) {
            val current = merged[i]
            if (current.words.isNotEmpty()) {
                val nextStart = merged.getOrNull(i + 1)?.timestampMs
                merged[i] = current.copy(
                    words = normalizeLineWordSpans(
                        words = current.words,
                        lineStartMs = current.timestampMs,
                        nextLineStartMs = nextStart
                    )
                )
            }
        }

        return LrcDocument(
            lines = merged,
            offsetMs = offsetMs,
            isPlainOnly = false,
            sourceLabel = sourceLabel
        )
    }

    /**
     * Normaliza marcas palabra por palabra para garantizar orden estrictamente monótono,
     * duración mínima de 40 ms, ausencia de solapamientos y acotado inteligente en la última palabra.
     */
    internal fun normalizeLineWordSpans(
        words: List<LrcWordSpan>,
        lineStartMs: Long,
        nextLineStartMs: Long?
    ): List<LrcWordSpan> {
        if (words.isEmpty()) return emptyList()
        val ordered = words.withIndex()
            .sortedWith(compareBy<IndexedValue<LrcWordSpan>> { it.value.startMs }.thenBy { it.index })
            .map { it.value }

        val explicitDurations = ordered.mapNotNull { w ->
            if (w.endMs != Long.MAX_VALUE && w.endMs > w.startMs) {
                (w.endMs - w.startMs).coerceIn(40L, 1500L)
            } else {
                null
            }
        }
        val avgWordDurationMs = if (explicitDurations.isNotEmpty()) {
            (explicitDurations.sum() / explicitDurations.size).coerceIn(80L, 900L)
        } else {
            420L
        }

        val result = ArrayList<LrcWordSpan>(ordered.size)
        var cursorMs = lineStartMs.coerceAtLeast(0L)
        val lastIdx = ordered.lastIndex

        for (idx in ordered.indices) {
            val w = ordered[idx]
            val safeStart = maxOf(w.startMs.coerceAtLeast(0L), cursorMs)
            val rawEnd = w.endMs
            val safeEnd = when {
                idx < lastIdx -> {
                    val nextOriginalStart = ordered[idx + 1].startMs
                    val targetEnd = when {
                        rawEnd != Long.MAX_VALUE -> rawEnd
                        nextOriginalStart > safeStart -> nextOriginalStart
                        else -> safeStart + avgWordDurationMs
                    }
                    val cappedEnd = if (
                        rawEnd != Long.MAX_VALUE &&
                        nextOriginalStart > safeStart + 40L &&
                        rawEnd > nextOriginalStart + 40L
                    ) {
                        nextOriginalStart
                    } else {
                        targetEnd
                    }
                    maxOf(cappedEnd, safeStart + 40L)
                }
                rawEnd == Long.MAX_VALUE -> {
                    if (nextLineStartMs != null && nextLineStartMs > safeStart) {
                        val gapToNext = nextLineStartMs - safeStart
                        if (gapToNext <= 2_500L) {
                            nextLineStartMs
                        } else {
                            minOf(nextLineStartMs, safeStart + maxOf(avgWordDurationMs, 900L))
                                .coerceAtMost(safeStart + 1_500L)
                        }
                    } else {
                        (safeStart + avgWordDurationMs).coerceAtMost(safeStart + 1_500L)
                    }.coerceAtLeast(safeStart + 40L)
                }
                else -> {
                    val cappedByNext = if (nextLineStartMs != null && nextLineStartMs > safeStart + 40L) {
                        val maxByNext = if (nextLineStartMs - safeStart > 2_500L) {
                            minOf(nextLineStartMs, safeStart + 1_500L)
                        } else {
                            nextLineStartMs
                        }
                        rawEnd.coerceAtMost(maxByNext)
                    } else {
                        rawEnd
                    }
                    maxOf(cappedByNext, safeStart + 40L)
                }
            }
            result += if (safeStart == w.startMs && safeEnd == w.endMs) {
                w
            } else {
                w.copy(startMs = safeStart, endMs = safeEnd)
            }
            cursorMs = safeEnd
        }
        return result
    }

    /**
     * Convierte letra sin marcas de tiempo (texto plano) en un documento legible.
     */
    fun fromPlainLyrics(rawText: String, sourceLabel: String = "lrclib"): LrcDocument {
        val plainLines = rawText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { LrcLine(timestampMs = 0L, text = it) }
            .toList()
        return LrcDocument(
            lines = plainLines,
            offsetMs = 0L,
            isPlainOnly = true,
            sourceLabel = sourceLabel
        )
    }

    /**
     * Intenta parsear como LRC sincronizado; si no contiene marcas de tiempo, degrada a texto plano.
     */
    fun parseOrPlain(rawContent: String, sourceLabel: String = "local"): LrcDocument {
        val synced = parse(rawContent, sourceLabel)
        if (!synced.isEmpty) return synced
        return if (rawContent.isNotBlank()) fromPlainLyrics(rawContent, sourceLabel) else synced
    }

    private fun isWordPairedLine(line: String, tags: List<MatchResult>): Boolean {
        if (tags.size < 4 || tags.size % 2 != 0) return false
        // Si hay texto significativo después del último corchete, probablemente son marcas repetidas [00:10][01:20]Estribillo
        val afterLast = line.substring(tags.last().range.last + 1).trim()
        if (afterLast.isNotEmpty()) return false
        for (i in 0 until tags.size - 1 step 2) {
            val between = line.substring(tags[i].range.last + 1, tags[i + 1].range.first)
            if (between.isBlank()) return false
        }
        return true
    }

    /**
     * Agrupa líneas consecutivas con timestamps iguales o muy próximos (±40ms) para representar
     * traducción / romanización en [LrcLine.secondaryText].
     */
    private fun mergeTranslationLines(sorted: List<LrcLine>): MutableList<LrcLine> {
        if (sorted.size <= 1) return sorted.toMutableList()
        val result = mutableListOf<LrcLine>()
        var i = 0
        while (i < sorted.size) {
            val primary = sorted[i]
            val extras = mutableListOf<String>()
            var j = i + 1
            while (j < sorted.size && abs(sorted[j].timestampMs - primary.timestampMs) <= 40L) {
                val candidate = sorted[j]
                val candidateText = candidate.text.trim()
                if (candidateText.isNotEmpty() &&
                    candidateText != "♪" &&
                    !candidateText.equals(primary.text.trim(), ignoreCase = false) &&
                    !candidate.hasWordTiming
                ) {
                    extras += candidateText
                }
                j++
            }
            if (extras.isNotEmpty()) {
                result += primary.copy(
                    secondaryText = extras.joinToString("\n")
                )
                i = j
            } else {
                result += primary
                i++
            }
        }
        return result
    }

    private fun parseWordSpans(rawBody: String, lineStartMs: Long): List<LrcWordSpan> {
        val wordMatches = wordTimeRegex.findAll(rawBody).toList()
        if (wordMatches.isEmpty()) return emptyList()

        val spans = mutableListOf<LrcWordSpan>()
        val firstTagStart = wordMatches.first().range.first
        if (firstTagStart > 0) {
            val prefixText = rawBody.substring(0, firstTagStart)
            if (prefixText.isNotBlank()) {
                val firstTagMs = parseTimestampMs(wordMatches.first())
                spans += LrcWordSpan(
                    startMs = lineStartMs,
                    endMs = firstTagMs.coerceAtLeast(lineStartMs + 40L),
                    text = prefixText
                )
            }
        }

        for (i in wordMatches.indices) {
            val tag = wordMatches[i]
            val startMs = parseTimestampMs(tag)
            val textStart = tag.range.last + 1
            val textEnd = if (i + 1 < wordMatches.size) wordMatches[i + 1].range.first else rawBody.length
            val endMs = if (i + 1 < wordMatches.size) {
                parseTimestampMs(wordMatches[i + 1]).coerceAtLeast(startMs + 40L)
            } else {
                Long.MAX_VALUE
            }
            if (textEnd > textStart) {
                val segment = rawBody.substring(textStart, textEnd)
                if (segment.isNotEmpty()) {
                    spans += LrcWordSpan(startMs = startMs, endMs = endMs, text = segment)
                }
            }
        }
        return spans
    }

    private fun parseTimestampMs(match: MatchResult): Long =
        toMs(match.groupValues[1], match.groupValues[2], match.groupValues.getOrNull(3).orEmpty())

    private fun toMs(minRaw: String, secRaw: String, fracRaw: String): Long {
        val minutes = minRaw.toLongOrNull() ?: 0L
        val seconds = secRaw.toLongOrNull() ?: 0L
        val millis = when (fracRaw.length) {
            0 -> 0L
            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
            else -> fracRaw.take(3).toLongOrNull() ?: 0L
        }
        return minutes * 60_000L + seconds * 1_000L + millis
    }

    /**
     * Parsea letras en formato TTML (`<tt> ... <p begin="..." end="..."><span begin="..." end="...">palabra</span></p>`)
     * con protección XXE y soporte de traducciones/romanizaciones (`ttm:role` o `<p>` simultáneo).
     */
    fun parseTtml(rawXml: String, sourceLabel: String = "ttml"): LrcDocument {
        if (rawXml.isBlank()) return LrcDocument(sourceLabel = sourceLabel)
        // Rechazar DOCTYPE / ENTITY para prevenir XXE incluso en parsers livianos
        val loweredHeader = rawXml.take(4096).lowercase()
        if (loweredHeader.contains("<!doctype") || loweredHeader.contains("<!entity")) {
            return LrcDocument(sourceLabel = sourceLabel)
        }

        val parsedLines = parseTtmlWithDom(rawXml) ?: parseTtmlWithPullParser(rawXml)
        if (parsedLines.isEmpty()) return LrcDocument(sourceLabel = sourceLabel)

        val sorted = parsedLines.sortedBy { it.timestampMs }.toMutableList()
        val merged = mergeTranslationLines(sorted)

        for (i in merged.indices) {
            val current = merged[i]
            if (current.words.isNotEmpty()) {
                val nextStart = merged.getOrNull(i + 1)?.timestampMs
                merged[i] = current.copy(
                    words = normalizeLineWordSpans(
                        words = current.words,
                        lineStartMs = current.timestampMs,
                        nextLineStartMs = nextStart
                    )
                )
            }
        }

        return LrcDocument(
            lines = merged,
            offsetMs = 0L,
            isPlainOnly = false,
            sourceLabel = sourceLabel
        )
    }

    private fun parseTtmlWithDom(rawXml: String): List<LrcLine>? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            isXIncludeAware = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(org.xml.sax.InputSource(StringReader(rawXml)))
        val pNodes = doc.getElementsByTagNameNS("*", "p")
        val targetNodes = if (pNodes.length > 0) pNodes else doc.getElementsByTagName("p")

        val lines = mutableListOf<LrcLine>()
        for (i in 0 until targetNodes.length) {
            val pElem = targetNodes.item(i) as? org.w3c.dom.Element ?: continue
            val lineStartMs = parseTtmlTimeMs(pElem.getAttribute("begin")) ?: continue
            val lineDurMs = parseTtmlTimeMs(pElem.getAttribute("dur"))
            val lineEndMs = parseTtmlTimeMs(pElem.getAttribute("end"))
                ?: lineDurMs?.let { lineStartMs + it }

            val words = mutableListOf<LrcWordSpan>()
            val secondaryParts = mutableListOf<String>()
            val plainFallback = StringBuilder()

            val children = pElem.childNodes
            for (c in 0 until children.length) {
                val child = children.item(c)
                when (child.nodeType) {
                    org.w3c.dom.Node.TEXT_NODE, org.w3c.dom.Node.CDATA_SECTION_NODE -> {
                        val txt = collapseSpacesPreservingEdge(child.nodeValue.orEmpty())
                        if (txt.isNotEmpty()) {
                            plainFallback.append(txt)
                            if (txt.isBlank() && words.isNotEmpty()) {
                                val last = words.last()
                                if (!last.text.endsWith(" ")) {
                                    words[words.lastIndex] = last.copy(text = last.text + " ")
                                }
                            }
                        }
                    }
                    org.w3c.dom.Node.ELEMENT_NODE -> {
                        val el = child as org.w3c.dom.Element
                        val localName = (el.localName ?: el.tagName).substringAfter(':').lowercase()
                        if (localName == "br") {
                            plainFallback.append(' ')
                            continue
                        }
                        if (localName == "span") {
                            val role = getAttrIgnoreNs(el, "role").lowercase()
                            val spanText = collapseWhitespace(el.textContent.orEmpty())
                            if (role.contains("translation") || role.contains("roman")) {
                                if (spanText.isNotEmpty()) secondaryParts += spanText
                            } else {
                                val wStart = parseTtmlTimeMs(el.getAttribute("begin"))
                                val wDur = parseTtmlTimeMs(el.getAttribute("dur"))
                                val wEnd = parseTtmlTimeMs(el.getAttribute("end"))
                                    ?: wDur?.let { (wStart ?: lineStartMs) + it }
                                if (wStart != null && spanText.isNotEmpty()) {
                                    val resolvedEnd = (wEnd ?: lineEndMs ?: Long.MAX_VALUE)
                                        .let { if (it == Long.MAX_VALUE) Long.MAX_VALUE else it.coerceAtLeast(wStart + 40L) }
                                    words += LrcWordSpan(startMs = wStart, endMs = resolvedEnd, text = spanText)
                                }
                                if (spanText.isNotEmpty()) {
                                    if (plainFallback.isNotEmpty() && !plainFallback.endsWith(" ")) {
                                        plainFallback.append(' ')
                                    }
                                    plainFallback.append(spanText)
                                }
                            }
                        } else {
                            val nestedText = collapseWhitespace(el.textContent.orEmpty())
                            if (nestedText.isNotEmpty()) {
                                if (plainFallback.isNotEmpty() && !plainFallback.endsWith(" ")) {
                                    plainFallback.append(' ')
                                }
                                plainFallback.append(nestedText)
                            }
                        }
                    }
                }
            }

            // Garantizar espacios limpios entre palabras consecutivas del span si TTML separó con nodos texto
            val normalizedWords = normalizeTtmlWordSpacing(words, lineEndMs)
            val lineText = if (normalizedWords.isNotEmpty()) {
                normalizedWords.joinToString("") { it.text }.trim()
            } else {
                collapseWhitespace(plainFallback.toString()).trim()
            }
            if (lineText.isNotBlank() || normalizedWords.isNotEmpty()) {
                lines += LrcLine(
                    timestampMs = lineStartMs,
                    text = lineText.ifBlank { "♪" },
                    words = normalizedWords,
                    secondaryText = secondaryParts.takeIf { it.isNotEmpty() }?.joinToString("\n")
                )
            }
        }
        lines
    }.getOrNull()

    private fun parseTtmlWithPullParser(rawXml: String): List<LrcLine> = runCatching {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(rawXml))

        val lines = mutableListOf<LrcLine>()
        var inP = false
        var lineStartMs = 0L
        var lineEndMs: Long? = null
        var words = mutableListOf<LrcWordSpan>()
        var secondaryParts = mutableListOf<String>()
        var plainFallback = StringBuilder()

        var inSpan = false
        var spanStartMs: Long? = null
        var spanEndMs: Long? = null
        var spanRole = ""
        var spanTextBuilder = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.substringAfter(':').lowercase()
                    if (name == "p") {
                        val begin = parseTtmlTimeMs(parser.getAttributeValue(null, "begin").orEmpty())
                        if (begin != null) {
                            inP = true
                            lineStartMs = begin
                            val dur = parseTtmlTimeMs(parser.getAttributeValue(null, "dur").orEmpty())
                            lineEndMs = parseTtmlTimeMs(parser.getAttributeValue(null, "end").orEmpty())
                                ?: dur?.let { begin + it }
                            words = mutableListOf()
                            secondaryParts = mutableListOf()
                            plainFallback = StringBuilder()
                        }
                    } else if (inP && name == "span") {
                        inSpan = true
                        spanStartMs = parseTtmlTimeMs(parser.getAttributeValue(null, "begin").orEmpty())
                        val dur = parseTtmlTimeMs(parser.getAttributeValue(null, "dur").orEmpty())
                        spanEndMs = parseTtmlTimeMs(parser.getAttributeValue(null, "end").orEmpty())
                            ?: dur?.let { (spanStartMs ?: lineStartMs) + it }
                        spanRole = (0 until parser.attributeCount).firstNotNullOfOrNull { idx ->
                            val attrName = parser.getAttributeName(idx).substringAfter(':').lowercase()
                            if (attrName == "role") parser.getAttributeValue(idx) else null
                        }.orEmpty().lowercase()
                        spanTextBuilder = StringBuilder()
                    } else if (inP && name == "br") {
                        plainFallback.append(' ')
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSpan) {
                        spanTextBuilder.append(parser.text.orEmpty())
                    } else if (inP) {
                        val txt = collapseSpacesPreservingEdge(parser.text.orEmpty())
                        if (txt.isNotEmpty()) {
                            plainFallback.append(txt)
                            if (txt.isBlank() && words.isNotEmpty()) {
                                val last = words.last()
                                if (!last.text.endsWith(" ")) {
                                    words[words.lastIndex] = last.copy(text = last.text + " ")
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.substringAfter(':').lowercase()
                    if (name == "span" && inSpan) {
                        val spanText = collapseWhitespace(spanTextBuilder.toString())
                        if (spanRole.contains("translation") || spanRole.contains("roman")) {
                            if (spanText.isNotEmpty()) secondaryParts += spanText
                        } else {
                            val wStart = spanStartMs
                            if (wStart != null && spanText.isNotEmpty()) {
                                val wEnd = (spanEndMs ?: lineEndMs ?: Long.MAX_VALUE)
                                    .let { if (it == Long.MAX_VALUE) Long.MAX_VALUE else it.coerceAtLeast(wStart + 40L) }
                                words += LrcWordSpan(startMs = wStart, endMs = wEnd, text = spanText)
                            }
                            if (spanText.isNotEmpty()) {
                                if (plainFallback.isNotEmpty() && !plainFallback.endsWith(" ")) {
                                    plainFallback.append(' ')
                                }
                                plainFallback.append(spanText)
                            }
                        }
                        inSpan = false
                    } else if (name == "p" && inP) {
                        val normalizedWords = normalizeTtmlWordSpacing(words, lineEndMs)
                        val text = if (normalizedWords.isNotEmpty()) {
                            normalizedWords.joinToString("") { it.text }.trim()
                        } else {
                            collapseWhitespace(plainFallback.toString()).trim()
                        }
                        if (text.isNotBlank() || normalizedWords.isNotEmpty()) {
                            lines += LrcLine(
                                timestampMs = lineStartMs,
                                text = text.ifBlank { "♪" },
                                words = normalizedWords,
                                secondaryText = secondaryParts.takeIf { it.isNotEmpty() }?.joinToString("\n")
                            )
                        }
                        inP = false
                    }
                }
            }
            event = parser.next()
        }
        lines
    }.getOrDefault(emptyList())

    private fun getAttrIgnoreNs(el: org.w3c.dom.Element, localName: String): String {
        val direct = el.getAttribute(localName)
        if (direct.isNotBlank()) return direct
        val attrs = el.attributes
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i)
            val name = (attr.localName ?: attr.nodeName).substringAfter(':')
            if (name.equals(localName, ignoreCase = true)) {
                return attr.nodeValue.orEmpty()
            }
        }
        return ""
    }

    private fun normalizeTtmlWordSpacing(
        words: List<LrcWordSpan>,
        lineEndMs: Long?
    ): List<LrcWordSpan> {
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

    private fun collapseWhitespace(raw: String): String =
        raw.replace(Regex("""\s+"""), " ").trim()

    private fun collapseSpacesPreservingEdge(raw: String): String {
        if (raw.isEmpty()) return ""
        val collapsed = raw.replace(Regex("""\s+"""), " ")
        return collapsed
    }

    /**
     * Parsea marcas de tiempo TTML: `HH:MM:SS.mmm`, `MM:SS.mmm`, `SS.mmm`, `12.5s`, `1250ms` o `HH:MM:SS:FF`.
     */
    fun parseTtmlTimeMs(raw: String?): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        if (s.endsWith("ms", ignoreCase = true)) {
            val num = s.dropLast(2).toDoubleOrNull() ?: return null
            return num.toLong().coerceAtLeast(0L)
        }
        if (s.endsWith("s", ignoreCase = true)) {
            val num = s.dropLast(1).toDoubleOrNull() ?: return null
            return (num * 1000.0).toLong().coerceAtLeast(0L)
        }
        if (s.endsWith("m", ignoreCase = true)) {
            val num = s.dropLast(1).toDoubleOrNull() ?: return null
            return (num * 60_000.0).toLong().coerceAtLeast(0L)
        }
        if (s.endsWith("h", ignoreCase = true)) {
            val num = s.dropLast(1).toDoubleOrNull() ?: return null
            return (num * 3_600_000.0).toLong().coerceAtLeast(0L)
        }
        val parts = s.split(':')
        return when (parts.size) {
            1 -> {
                val sec = parts[0].toDoubleOrNull() ?: return null
                (sec * 1000.0).toLong().coerceAtLeast(0L)
            }
            2 -> {
                val min = parts[0].toLongOrNull() ?: return null
                val sec = parts[1].toDoubleOrNull() ?: return null
                (min * 60_000L + (sec * 1000.0).toLong()).coerceAtLeast(0L)
            }
            3 -> {
                val hrs = parts[0].toLongOrNull() ?: return null
                val min = parts[1].toLongOrNull() ?: return null
                val sec = parts[2].toDoubleOrNull() ?: return null
                (hrs * 3_600_000L + min * 60_000L + (sec * 1000.0).toLong()).coerceAtLeast(0L)
            }
            4 -> {
                val hrs = parts[0].toLongOrNull() ?: return null
                val min = parts[1].toLongOrNull() ?: return null
                val sec = parts[2].toLongOrNull() ?: return null
                val frames = parts[3].toLongOrNull() ?: 0L
                (hrs * 3_600_000L + min * 60_000L + sec * 1_000L + frames * 33L).coerceAtLeast(0L)
            }
            else -> null
        }
    }

    fun formatLrcTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalCentis = safe / 10L
        val centis = totalCentis % 100L
        val totalSec = totalCentis / 100L
        val sec = totalSec % 60L
        val min = totalSec / 60L
        return "%02d:%02d.%02d".format(min, sec, centis)
    }

    /**
     * Convierte un [LrcDocument] (incluido TTML) a formato LRC estándar o LRC mejorado `<mm:ss.xx>` para exportarlo como `.lrc`.
     */
    fun toEnhancedLrc(doc: LrcDocument): String {
        if (doc.lines.isEmpty()) return ""
        val sb = StringBuilder()
        if (doc.offsetMs != 0L) {
            sb.append("[offset:").append(doc.offsetMs).append("]\n")
        }
        doc.lines.forEach { line ->
            if (doc.isPlainOnly) {
                sb.append(line.text).append('\n')
            } else {
                val lineTag = "[${formatLrcTimestamp(line.timestampMs)}]"
                if (line.words.isNotEmpty()) {
                    sb.append(lineTag)
                    line.words.forEachIndexed { idx, w ->
                        sb.append('<').append(formatLrcTimestamp(w.startMs)).append('>')
                        sb.append(w.text)
                        if (idx == line.words.lastIndex && w.endMs > w.startMs && w.endMs < Long.MAX_VALUE) {
                            sb.append('<').append(formatLrcTimestamp(w.endMs)).append('>')
                        }
                    }
                    sb.append('\n')
                } else {
                    sb.append(lineTag).append(line.text).append('\n')
                }
                if (!line.secondaryText.isNullOrBlank()) {
                    line.secondaryText.lineSequence().filter { it.isNotBlank() }.forEach { sec ->
                        sb.append(lineTag).append(sec.trim()).append('\n')
                    }
                }
            }
        }
        return sb.toString().trimEnd()
    }
}
