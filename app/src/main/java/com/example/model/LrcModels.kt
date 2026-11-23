package com.example.model

/**
 * Segmento o palabra individual con sincronización precisa (<mm:ss.xx>) para LRC mejorado.
 */
data class LrcWordSpan(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

/**
 * Línea individual de letra sincronizada (.lrc).
 */
data class LrcLine(
    val timestampMs: Long,
    val text: String,
    val words: List<LrcWordSpan> = emptyList()
) {
    val hasWordTiming: Boolean get() = words.isNotEmpty()
}

/**
 * Documento LRC parseado con soporte estándar y mejorado (palabra por palabra).
 */
data class LrcDocument(
    val lines: List<LrcLine> = emptyList(),
    val offsetMs: Long = 0L
) {
    val isEmpty: Boolean get() = lines.isEmpty()
    val hasEnhancedTiming: Boolean get() = lines.any { it.words.isNotEmpty() }

    /** Posición ajustada descontando el offset del archivo .lrc y el offset manual por canción. */
    fun adjustedPositionMs(positionMs: Long, extraOffsetMs: Long = 0L): Long =
        positionMs - (offsetMs + extraOffsetMs)

    /** Índice activo según la posición actual del reproductor y el offset combinado. */
    fun activeLineIndex(positionMs: Long, extraOffsetMs: Long = 0L): Int {
        if (lines.isEmpty()) return -1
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
 * Parser robusto de archivos .lrc estándar y mejorado (múltiples marcas [mm:ss.xx], [offset:] y palabras <mm:ss.xx>).
 */
object LrcParser {
    private val timeRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordTimeRegex = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    private val offsetRegex = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    fun parse(rawContent: String): LrcDocument {
        if (rawContent.isBlank()) return LrcDocument()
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

            val matches = timeRegex.findAll(line).toList()
            if (matches.isEmpty()) return@forEach

            val rawBody = timeRegex.replace(line, "").trim()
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
        // Ajustar el endMs de la última palabra de cada línea usando el inicio de la siguiente línea
        for (i in sorted.indices) {
            val current = sorted[i]
            if (current.words.isNotEmpty() && i + 1 < sorted.size) {
                val nextStart = sorted[i + 1].timestampMs
                val updatedWords = current.words.toMutableList()
                val last = updatedWords.last()
                if (nextStart > last.startMs && last.endMs == Long.MAX_VALUE) {
                    updatedWords[updatedWords.lastIndex] = last.copy(endMs = nextStart)
                    sorted[i] = current.copy(words = updatedWords)
                }
            }
            if (sorted[i].words.isNotEmpty()) {
                val finalized = sorted[i].words.map { w ->
                    if (w.endMs == Long.MAX_VALUE) w.copy(endMs = w.startMs + 800L) else w
                }
                sorted[i] = sorted[i].copy(words = finalized)
            }
        }

        return LrcDocument(
            lines = sorted,
            offsetMs = offsetMs
        )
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
                    endMs = firstTagMs.coerceAtLeast(lineStartMs),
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
                parseTimestampMs(wordMatches[i + 1]).coerceAtLeast(startMs)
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

    private fun parseTimestampMs(match: MatchResult): Long {
        val minutes = match.groupValues[1].toLongOrNull() ?: 0L
        val seconds = match.groupValues[2].toLongOrNull() ?: 0L
        val fractionRaw = match.groupValues.getOrNull(3).orEmpty()
        val millis = when (fractionRaw.length) {
            0 -> 0L
            1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10L
            else -> fractionRaw.take(3).toLongOrNull() ?: 0L
        }
        return minutes * 60_000L + seconds * 1_000L + millis
    }
}
