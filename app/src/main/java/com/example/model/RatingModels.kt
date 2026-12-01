package com.example.model

import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Modo de visualización de las calificaciones en las filas de canciones.
 */
enum class RatingDisplayMode(val key: String, val label: String) {
    HIDDEN("hidden", "Oculta"),
    DISCREET("discreet", "Discreta"),
    VISIBLE("visible", "Visible");

    companion object {
        fun fromKey(key: String?): RatingDisplayMode =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: DISCREET
    }
}

/**
 * Filtros rápidos por calificación en la pestaña de Canciones.
 */
enum class RatingFilter(val key: String, val label: String) {
    ALL("all", "Todas"),
    RATED("rated", "Calificadas"),
    UNRATED("unrated", "Sin calificar"),
    FOUR_PLUS("4plus", "4+ ★"),
    FIVE_ONLY("5only", "5 ★");

    fun matches(rating: Float): Boolean = when (this) {
        ALL -> true
        RATED -> rating > 0f
        UNRATED -> rating <= 0f
        FOUR_PLUS -> rating >= 4f - 0.001f
        FIVE_ONLY -> rating >= 5f - 0.001f
    }

    companion object {
        fun fromKey(key: String?): RatingFilter =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: ALL
    }
}

/**
 * Preferencias locales del sistema de calificaciones con estrellas.
 */
data class RatingSettings(
    val allowHalfStars: Boolean = false,
    val rowDisplayMode: RatingDisplayMode = RatingDisplayMode.DISCREET,
    val writeRatingToFileTags: Boolean = false
)

object RatingSettingsCodec {
    fun encode(settings: RatingSettings): String = JSONObject().apply {
        put("allowHalfStars", settings.allowHalfStars)
        put("rowDisplayMode", settings.rowDisplayMode.key)
        put("writeRatingToFileTags", settings.writeRatingToFileTags)
    }.toString()

    fun decode(rawJson: String?): RatingSettings {
        if (rawJson.isNullOrBlank()) return RatingSettings()
        return runCatching {
            val obj = JSONObject(rawJson)
            RatingSettings(
                allowHalfStars = obj.optBoolean("allowHalfStars", false),
                rowDisplayMode = RatingDisplayMode.fromKey(obj.optString("rowDisplayMode", RatingDisplayMode.DISCREET.key)),
                writeRatingToFileTags = obj.optBoolean("writeRatingToFileTags", false)
            )
        }.getOrDefault(RatingSettings())
    }
}

/**
 * Calificación persistida en Room con clave estable + respaldo por URI.
 */
data class SongRating(
    val stableKey: String,
    val fallbackUri: String,
    val rating: Float,
    val ratedAtMs: Long = System.currentTimeMillis(),
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L
)

/**
 * Resumen de calificación promedio para Álbum, Artista o Playlist.
 */
data class CollectionRatingSummary(
    val ratedCount: Int = 0,
    val totalCount: Int = 0,
    val averageRating: Float = 0f
) {
    val hasRatings: Boolean get() = ratedCount > 0 && averageRating > 0f

    fun formattedAverage(): String = if (!hasRatings) {
        "—"
    } else {
        String.format(Locale.US, "%.1f", averageRating)
    }

    fun formattedSummary(): String = if (!hasRatings) {
        "Sin calificar"
    } else {
        "${formattedAverage()} ★ media ($ratedCount)"
    }
}

/**
 * Estadísticas globales y distribución de calificaciones para StatsAndHistorySheet y terminal.
 */
data class RatingStatsSummary(
    val totalSongs: Int = 0,
    val ratedCount: Int = 0,
    val unratedCount: Int = 0,
    val averageRating: Float = 0f,
    val starBuckets: Map<Int, Int> = (1..5).associateWith { 0 },
    val exactBuckets: Map<Float, Int> = emptyMap(),
    val topRatedSongs: List<Pair<Song, SongRating>> = emptyList()
)

data class RatingActionResult(
    val success: Boolean,
    val rating: Float,
    val message: String,
    val fileTagUpdated: Boolean = false
)

data class RatingBatchResult(
    val totalCount: Int,
    val savedCount: Int,
    val fileTagUpdatedCount: Int,
    val message: String
)

/**
 * Utilidades deterministas para claves estables y normalización de estrellas.
 */
object RatingKeyHelper {
    fun normalizePart(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    fun computeStableKey(
        title: String,
        artist: String,
        album: String,
        durationMs: Long
    ): String {
        val normalized = "${normalizePart(title)}|${normalizePart(artist)}|${normalizePart(album)}|${durationMs.coerceAtLeast(0L)}"
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun computeStableKey(song: Song): String =
        computeStableKey(
            title = song.title,
            artist = song.artist,
            album = song.album,
            durationMs = song.durationMs
        )

    fun normalizeRatingValue(raw: Float, allowHalfStars: Boolean): Float {
        if (raw <= 0.05f || raw.isNaN()) return 0f
        return if (allowHalfStars) {
            ((raw * 2f).roundToInt() / 2f).coerceIn(0.5f, 5.0f)
        } else {
            raw.roundToInt().coerceIn(1, 5).toFloat()
        }
    }

    fun isSameRating(a: Float, b: Float): Boolean = abs(a - b) < 0.05f

    fun formatStars(rating: Float): String {
        if (rating <= 0f) return "0"
        val halved = (rating * 2f).roundToInt()
        return if (halved % 2 == 0) {
            (halved / 2).toString()
        } else {
            String.format(Locale.US, "%.1f", halved / 2f)
        }
    }
}

/**
 * Índice rápido en memoria para resolver la calificación de cualquier canción por clave estable o URI respaldo.
 */
class RatingLookup(val entries: List<SongRating> = emptyList()) {
    val byStableKey: Map<String, SongRating> = entries.associateBy { it.stableKey }
    val byUri: Map<String, SongRating> = entries
        .filter { it.fallbackUri.isNotBlank() }
        .associateBy { it.fallbackUri }

    fun entryFor(song: Song): SongRating? {
        val stableKey = RatingKeyHelper.computeStableKey(song)
        return byStableKey[stableKey] ?: byUri[song.uri]
    }

    fun ratingFor(song: Song): Float = entryFor(song)?.rating ?: 0f

    fun summarizeCollection(songs: List<Song>): CollectionRatingSummary {
        if (songs.isEmpty()) return CollectionRatingSummary()
        val ratedValues = songs.mapNotNull { song ->
            val r = ratingFor(song)
            if (r > 0f) r else null
        }
        val avg = if (ratedValues.isEmpty()) 0f else ratedValues.sum() / ratedValues.size.toFloat()
        return CollectionRatingSummary(
            ratedCount = ratedValues.size,
            totalCount = songs.size,
            averageRating = avg
        )
    }

    companion object {
        val EMPTY = RatingLookup(emptyList())
    }
}
