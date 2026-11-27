package com.example.model

/**
 * Estado de sincronización de un scrobble local respecto a Last.fm / Audioscrobbler.
 */
object ScrobbleSyncStatus {
    const val LOCAL_ONLY = "LOCAL_ONLY"
    const val PENDING = "PENDING"
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
}

/**
 * Origen de la pista scrobbleada.
 */
object ScrobbleSourceType {
    const val LOCAL = "LOCAL"
    const val ONLINE = "ONLINE"
}

/**
 * Entrada individual del registro local de scrobbles (compatible con .scrobbler.log offline
 * y sincronización opcional en lotes con Last.fm).
 */
data class ScrobbleEntry(
    val id: Long = 0L,
    val songId: Long = 0L,
    val artist: String,
    val album: String,
    val title: String,
    val trackNumber: Int,
    val durationSeconds: Int,
    val playedAtEpochSec: Long,
    val rating: String = "L",
    val albumArtist: String = "",
    val sourceType: String = ScrobbleSourceType.LOCAL,
    val syncStatus: String = ScrobbleSyncStatus.LOCAL_ONLY,
    val retryCount: Int = 0,
    val lastError: String = "",
    val syncedAtEpochSec: Long = 0L
)

/**
 * Regla estándar de Audioscrobbler / Last.fm / Libre.fm para validar una reproducción como scrobble:
 * - Duración mínima de la pista: 30 segundos (o umbral configurado por el usuario >= minTrackDurationSec).
 * - Tiempo escuchado mínimo: 50% de la pista o 4 minutos (240 s), lo que ocurra primero.
 */
object ScrobbleRecordRule {
    const val MIN_TRACK_DURATION_MS = 30_000L
    const val MAX_REQUIRED_PLAY_MS = 240_000L

    fun isValidScrobble(
        durationMs: Long,
        playedMs: Long,
        minDurationMs: Long = MIN_TRACK_DURATION_MS
    ): Boolean {
        val effectiveMin = maxOf(MIN_TRACK_DURATION_MS, minDurationMs)
        if (durationMs < effectiveMin) return false
        val thresholdMs = minOf(durationMs / 2L, MAX_REQUIRED_PLAY_MS)
        return playedMs >= thresholdMs
    }
}

/**
 * Formateador estándar de archivo .scrobbler.log (Audioscrobbler Portable Player Log v1.1),
 * compatible con Last.fm, Libre.fm, Rockbox, Audacious y herramientas de importación manual offline.
 */
object ScrobblerLogFormatter {

    fun format(entries: List<ScrobbleEntry>): String = buildString {
        appendLine("#AUDIOSCROBBLER/1.1")
        appendLine("#TZ/UTC")
        appendLine("#CLIENT/Zephyr Offline 1.0")
        entries
            .sortedBy { it.playedAtEpochSec }
            .forEach { entry ->
                val artist = sanitizeField(entry.artist).ifBlank { "Unknown Artist" }
                val album = sanitizeField(entry.album)
                val title = sanitizeField(entry.title).ifBlank { "Unknown Track" }
                val trackNum = entry.trackNumber.coerceAtLeast(0)
                val durSec = entry.durationSeconds.coerceAtLeast(30)
                val rating = if (entry.rating == "S") "S" else "L"
                val ts = entry.playedAtEpochSec.coerceAtLeast(0L)
                // 8 columnas TSV estándar terminando en campo MBID vacío (\t al final)
                append(artist).append('\t')
                append(album).append('\t')
                append(title).append('\t')
                append(trackNum).append('\t')
                append(durSec).append('\t')
                append(rating).append('\t')
                append(ts).append('\t')
                append('\n')
            }
    }

    private fun sanitizeField(raw: String): String =
        raw.replace('\t', ' ')
            .replace('\r', ' ')
            .replace('\n', ' ')
            .trim()
}
