package com.example.model

import kotlin.math.abs

/**
 * Segmento o palabra individual con sincronización precisa (inicio y fin en ms)
 * compatible con LRC mejorado (<mm:ss.xx>) y formatos Metrolist / Apple Music.
 */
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
 * Línea individual de letra sincronizada (.lrc) o texto plano, con soporte opcional
 * de segunda línea traducida / romanizada.
 */
data class LrcLine(
    val timestampMs: Long,
    val text: String,
    val words: List<LrcWordSpan> = emptyList(),
    val secondaryText: String? = null
) {
    val hasWordTiming: Boolean get() = words.isNotEmpty()
}

/**
 * Documento LRC parseado con soporte estándar, mejorado palabra por palabra (LRC / Metrolist / Apple Music),
 * líneas traducidas/romanizadas y respaldo en texto plano.
 */
data class LrcDocument(
    val lines: List<LrcLine> = emptyList(),
    val offsetMs: Long = 0L,
    val isPlainOnly: Boolean = false,
    val sourceLabel: String = "local"
) {
    val isEmpty: Boolean get() = lines.isEmpty()
    val hasEnhancedTiming: Boolean get() = lines.any { it.words.isNotEmpty() }
    val hasBilingualLines: Boolean get() = lines.any { !it.secondaryText.isNullOrBlank() }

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

    fun parse(rawContent: String, sourceLabel: String = "local"): LrcDocument {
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

        // Ajustar el endMs de la última palabra de cada línea usando el inicio de la siguiente línea
        for (i in merged.indices) {
            val current = merged[i]
            if (current.words.isNotEmpty() && i + 1 < merged.size) {
                val nextStart = merged[i + 1].timestampMs
                val updatedWords = current.words.toMutableList()
                val last = updatedWords.last()
                if (nextStart > last.startMs && last.endMs == Long.MAX_VALUE) {
                    updatedWords[updatedWords.lastIndex] = last.copy(endMs = nextStart)
                    merged[i] = current.copy(words = updatedWords)
                }
            }
            if (merged[i].words.isNotEmpty()) {
                val finalized = merged[i].words.map { w ->
                    if (w.endMs == Long.MAX_VALUE) w.copy(endMs = w.startMs + 800L) else w
                }
                merged[i] = merged[i].copy(words = finalized)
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
}
