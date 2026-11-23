package com.example.model

/**
 * Línea individual de letra sincronizada (.lrc).
 */
data class LrcLine(
    val timestampMs: Long,
    val text: String
)

/**
 * Documento LRC parseado.
 */
data class LrcDocument(
    val lines: List<LrcLine> = emptyList(),
    val offsetMs: Long = 0L
) {
    val isEmpty: Boolean get() = lines.isEmpty()

    /** Índice activo según la posición actual del reproductor. */
    fun activeLineIndex(positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        val adjusted = positionMs - offsetMs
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
 * Parser robusto de archivos .lrc estándar y extendido (múltiples marcas por línea, [offset:]).
 */
object LrcParser {
    private val timeRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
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

            val lyricText = timeRegex.replace(line, "").trim()
            matches.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                val fractionRaw = match.groupValues.getOrNull(3).orEmpty()
                val millis = when (fractionRaw.length) {
                    0 -> 0L
                    1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fractionRaw.take(3).toLongOrNull() ?: 0L
                }
                val totalMs = minutes * 60_000L + seconds * 1_000L + millis
                parsedLines += LrcLine(
                    timestampMs = totalMs,
                    text = lyricText.ifBlank { "♪" }
                )
            }
        }

        return LrcDocument(
            lines = parsedLines.sortedBy { it.timestampMs },
            offsetMs = offsetMs
        )
    }
}
