package com.example.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Campos evaluables por el motor de Playlists Inteligentes.
 */
enum class SmartField(val key: String, val label: String, val isNumeric: Boolean = false, val isBoolean: Boolean = false) {
    TITLE("title", "Título"),
    ARTIST("artist", "Artista"),
    ALBUM("album", "Álbum"),
    GENRE("genre", "Género"),
    COMPOSER("composer", "Compositor"),
    FORMAT("format", "Formato (FLAC, MP3, M4A...)"),
    SAMPLE_RATE("samplerate", "Sample rate (Hz)", isNumeric = true),
    BIT_DEPTH("bitdepth", "Profundidad (bits)", isNumeric = true),
    BITRATE("bitrate", "Bitrate (kbps)", isNumeric = true),
    YEAR("year", "Año", isNumeric = true),
    PLAY_COUNT("plays", "Reproducciones", isNumeric = true),
    ADDED_WITHIN_DAYS("added_days", "Agregada hace (días)", isNumeric = true),
    PLAYED_WITHIN_DAYS("played_days", "Reproducida hace (días)", isNumeric = true),
    IS_FAVORITE("favorite", "Favorita", isBoolean = true),
    IS_SINGLE("single", "Sencillo", isBoolean = true),
    IS_HIRES("hires", "Calidad Hi-Res", isBoolean = true),
    RATING("rating", "Calificación (estrellas)", isNumeric = true);

    companion object {
        fun fromKey(key: String): SmartField = when (key.trim().lowercase()) {
            "title", "titulo" -> TITLE
            "artist", "artista" -> ARTIST
            "album", "álbum" -> ALBUM
            "genre", "genero", "género" -> GENRE
            "composer", "compositor" -> COMPOSER
            "format", "formato", "codec" -> FORMAT
            "samplerate", "sample_rate", "hz", "khz" -> SAMPLE_RATE
            "bitdepth", "bit_depth", "bits" -> BIT_DEPTH
            "bitrate", "kbps" -> BITRATE
            "year", "anio", "año" -> YEAR
            "plays", "play_count", "playcount", "reproducciones" -> PLAY_COUNT
            "added_days", "recent_days", "reciente" -> ADDED_WITHIN_DAYS
            "played_days", "last_played_days" -> PLAYED_WITHIN_DAYS
            "favorite", "favorita", "is_favorite" -> IS_FAVORITE
            "single", "sencillo", "is_single" -> IS_SINGLE
            "hires", "hi_res", "is_hires" -> IS_HIRES
            "rating", "stars", "estrellas", "calificacion", "calificación" -> RATING
            else -> TITLE
        }
    }
}

enum class SmartOperator(val key: String, val label: String) {
    CONTAINS("contains", "Contiene"),
    NOT_CONTAINS("not_contains", "No contiene"),
    EQUALS("equals", "Es igual a"),
    NOT_EQUALS("not_equals", "Es distinto de"),
    STARTS_WITH("starts_with", "Empieza con"),
    GREATER_THAN("gt", "Mayor que (>)"),
    GREATER_OR_EQUAL("gte", "Mayor o igual (>=)"),
    LESS_THAN("lt", "Menor que (<)"),
    LESS_OR_EQUAL("lte", "Menor o igual (<=)"),
    IS_TRUE("true", "Sí / Verdadero"),
    IS_FALSE("false", "No / Falso");

    companion object {
        fun fromKey(key: String): SmartOperator = when (key.trim().lowercase()) {
            "contains", "~" -> CONTAINS
            "not_contains", "!~" -> NOT_CONTAINS
            "equals", "=", "==" -> EQUALS
            "not_equals", "!=" -> NOT_EQUALS
            "starts_with", "^" -> STARTS_WITH
            "gt", ">" -> GREATER_THAN
            "gte", ">=" -> GREATER_OR_EQUAL
            "lt", "<" -> LESS_THAN
            "lte", "<=" -> LESS_OR_EQUAL
            "true", "is_true" -> IS_TRUE
            "false", "is_false" -> IS_FALSE
            else -> CONTAINS
        }
    }
}

enum class SmartSortBy(val key: String, val label: String) {
    PLAY_COUNT_DESC("plays_desc", "Más reproducidas"),
    LAST_PLAYED_DESC("last_played_desc", "Reproducidas recientemente"),
    DATE_ADDED_DESC("date_added_desc", "Agregadas recientemente"),
    QUALITY_DESC("quality_desc", "Mayor calidad Hi-Res"),
    TITLE_ASC("title_asc", "Título (A-Z)"),
    ARTIST_ASC("artist_asc", "Artista (A-Z)"),
    YEAR_DESC("year_desc", "Año (reciente primero)"),
    RATING_DESC("rating_desc", "Mejor calificadas"),
    RANDOM("random", "Aleatorio");

    companion object {
        fun fromKey(key: String): SmartSortBy =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: PLAY_COUNT_DESC
    }
}

data class SmartRule(
    val field: SmartField,
    val operator: SmartOperator,
    val value: String = ""
) {
    fun toReadableText(): String = when {
        field.isBoolean -> "${field.label}: ${if (operator == SmartOperator.IS_FALSE) "No" else "Sí"}"
        else -> "${field.label} ${operator.label.lowercase()} \"$value\""
    }
}

data class SmartPlaylist(
    val id: Long = 0L,
    val name: String,
    val matchAll: Boolean = true,
    val rules: List<SmartRule> = emptyList(),
    val sortBy: SmartSortBy = SmartSortBy.PLAY_COUNT_DESC,
    val limitCount: Int = 100,
    val isBuiltIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun rulesSummary(): String {
        if (rules.isEmpty()) return "Todas (${sortBy.label})"
        val sep = if (matchAll) " Y " else " O "
        return rules.joinToString(sep) { it.toReadableText() }
    }
}

object SmartRuleCodec {
    fun encodeRules(rules: List<SmartRule>): String {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("f", r.field.key)
                    put("o", r.operator.key)
                    put("v", r.value)
                }
            )
        }
        return arr.toString()
    }

    fun decodeRules(json: String?): List<SmartRule> {
        if (json.isNullOrBlank()) return emptyList()
        val list = mutableListOf<SmartRule>()
        runCatching {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list += SmartRule(
                    field = SmartField.fromKey(obj.optString("f", "title")),
                    operator = SmartOperator.fromKey(obj.optString("o", "contains")),
                    value = obj.optString("v", "")
                )
            }
        }
        return list
    }
}

object DefaultSmartPlaylists {
    val builtIn: List<SmartPlaylist> = listOf(
        SmartPlaylist(
            name = "Reproducidas recientemente",
            matchAll = true,
            rules = listOf(SmartRule(SmartField.PLAY_COUNT, SmartOperator.GREATER_THAN, "0")),
            sortBy = SmartSortBy.LAST_PLAYED_DESC,
            limitCount = 50,
            isBuiltIn = true
        ),
        SmartPlaylist(
            name = "Más reproducidas",
            matchAll = true,
            rules = listOf(SmartRule(SmartField.PLAY_COUNT, SmartOperator.GREATER_THAN, "0")),
            sortBy = SmartSortBy.PLAY_COUNT_DESC,
            limitCount = 50,
            isBuiltIn = true
        ),
        SmartPlaylist(
            name = "Nunca reproducidas",
            matchAll = true,
            rules = listOf(SmartRule(SmartField.PLAY_COUNT, SmartOperator.EQUALS, "0")),
            sortBy = SmartSortBy.DATE_ADDED_DESC,
            limitCount = 150,
            isBuiltIn = true
        ),
        SmartPlaylist(
            name = "Agregadas recientemente",
            matchAll = true,
            rules = listOf(SmartRule(SmartField.ADDED_WITHIN_DAYS, SmartOperator.LESS_OR_EQUAL, "30")),
            sortBy = SmartSortBy.DATE_ADDED_DESC,
            limitCount = 100,
            isBuiltIn = true
        ),
        SmartPlaylist(
            name = "Audiófilo Hi-Res",
            matchAll = true,
            rules = listOf(SmartRule(SmartField.IS_HIRES, SmartOperator.IS_TRUE, "true")),
            sortBy = SmartSortBy.QUALITY_DESC,
            limitCount = 200,
            isBuiltIn = true
        ),
        SmartPlaylist(
            name = "Lossless puro",
            matchAll = false,
            rules = listOf(
                SmartRule(SmartField.FORMAT, SmartOperator.EQUALS, "FLAC"),
                SmartRule(SmartField.FORMAT, SmartOperator.EQUALS, "WAV"),
                SmartRule(SmartField.FORMAT, SmartOperator.EQUALS, "ALAC"),
                SmartRule(SmartField.FORMAT, SmartOperator.EQUALS, "DSD")
            ),
            sortBy = SmartSortBy.QUALITY_DESC,
            limitCount = 300,
            isBuiltIn = true
        ),
        SmartPlaylist(
            name = "4+ estrellas",
            matchAll = true,
            rules = listOf(SmartRule(SmartField.RATING, SmartOperator.GREATER_OR_EQUAL, "4")),
            sortBy = SmartSortBy.RATING_DESC,
            limitCount = 200,
            isBuiltIn = true
        ),
        SmartPlaylist(
            name = "5 estrellas",
            matchAll = true,
            rules = listOf(SmartRule(SmartField.RATING, SmartOperator.GREATER_OR_EQUAL, "5")),
            sortBy = SmartSortBy.PLAY_COUNT_DESC,
            limitCount = 200,
            isBuiltIn = true
        ),
        SmartPlaylist(
            name = "Sin calificar",
            matchAll = true,
            rules = listOf(SmartRule(SmartField.RATING, SmartOperator.LESS_OR_EQUAL, "0")),
            sortBy = SmartSortBy.DATE_ADDED_DESC,
            limitCount = 200,
            isBuiltIn = true
        )
    )
}

/**
 * Evaluador puro en memoria de Playlists Inteligentes.
 */
object SmartPlaylistEvaluator {

    private const val DAY_MS = 86_400_000L

    fun evaluate(
        playlist: SmartPlaylist,
        songs: List<Song>,
        nowMs: Long = System.currentTimeMillis(),
        ratingProvider: (Song) -> Float = { 0f }
    ): List<Song> {
        val filtered = if (playlist.rules.isEmpty()) {
            songs
        } else {
            songs.filter { song ->
                if (playlist.matchAll) {
                    playlist.rules.all { matchesRule(song, it, nowMs, ratingProvider) }
                } else {
                    playlist.rules.any { matchesRule(song, it, nowMs, ratingProvider) }
                }
            }
        }

        val sorted = when (playlist.sortBy) {
            SmartSortBy.PLAY_COUNT_DESC -> filtered.sortedWith(
                compareByDescending<Song> { it.playCount }.thenByDescending { it.lastPlayedAt }
            )
            SmartSortBy.LAST_PLAYED_DESC -> filtered.sortedByDescending { it.lastPlayedAt }
            SmartSortBy.DATE_ADDED_DESC -> filtered.sortedByDescending { it.dateAdded }
            SmartSortBy.QUALITY_DESC -> filtered.sortedWith(
                compareByDescending<Song> { it.sampleRate }
                    .thenByDescending { it.bitDepth }
                    .thenByDescending { it.bitrateKbps }
            )
            SmartSortBy.TITLE_ASC -> filtered.sortedBy { it.title.lowercase() }
            SmartSortBy.ARTIST_ASC -> filtered.sortedWith(
                compareBy<Song> { it.artist.lowercase() }
                    .thenBy { it.album.lowercase() }
                    .thenBy { it.trackNumber }
            )
            SmartSortBy.YEAR_DESC -> filtered.sortedByDescending { it.year }
            SmartSortBy.RATING_DESC -> filtered.sortedWith(
                compareByDescending<Song> { ratingProvider(it) }
                    .thenByDescending { it.playCount }
                    .thenBy { it.title.lowercase() }
            )
            SmartSortBy.RANDOM -> filtered.shuffled()
        }

        return sorted.take(playlist.limitCount.coerceIn(1, 1000))
    }

    fun matchesRule(
        song: Song,
        rule: SmartRule,
        nowMs: Long = System.currentTimeMillis(),
        ratingProvider: (Song) -> Float = { 0f }
    ): Boolean {
        val field = rule.field
        val op = rule.operator
        val rawVal = rule.value.trim()

        if (field.isBoolean) {
            val actual = when (field) {
                SmartField.IS_FAVORITE -> song.isFavorite
                SmartField.IS_SINGLE -> song.isSingle
                SmartField.IS_HIRES -> song.formatInfo().isHiRes
                else -> false
            }
            val expected = when (op) {
                SmartOperator.IS_FALSE -> false
                SmartOperator.IS_TRUE -> true
                else -> !rawVal.equals("false", ignoreCase = true)
            }
            return actual == expected
        }

        if (field == SmartField.RATING) {
            val targetRating = rawVal.replace(',', '.').toDoubleOrNull() ?: 0.0
            val actualRating = ratingProvider(song).toDouble()
            val eps = 0.01
            return when (op) {
                SmartOperator.EQUALS -> kotlin.math.abs(actualRating - targetRating) < eps
                SmartOperator.NOT_EQUALS -> kotlin.math.abs(actualRating - targetRating) >= eps
                SmartOperator.GREATER_THAN -> actualRating > targetRating + eps
                SmartOperator.GREATER_OR_EQUAL -> actualRating >= targetRating - eps
                SmartOperator.LESS_THAN -> actualRating < targetRating - eps
                SmartOperator.LESS_OR_EQUAL -> actualRating <= targetRating + eps
                else -> actualRating >= targetRating - eps
            }
        }

        if (field.isNumeric) {
            val targetNum = rawVal.toLongOrNull() ?: 0L
            val actualNum: Long = when (field) {
                SmartField.SAMPLE_RATE -> song.sampleRate.toLong()
                SmartField.BIT_DEPTH -> song.bitDepth.toLong()
                SmartField.BITRATE -> song.bitrateKbps.toLong()
                SmartField.YEAR -> song.year.toLong()
                SmartField.PLAY_COUNT -> song.playCount.toLong()
                SmartField.ADDED_WITHIN_DAYS -> ((nowMs - song.dateAdded).coerceAtLeast(0L) / DAY_MS)
                SmartField.PLAYED_WITHIN_DAYS -> {
                    if (song.lastPlayedAt <= 0L) Long.MAX_VALUE / 2
                    else ((nowMs - song.lastPlayedAt).coerceAtLeast(0L) / DAY_MS)
                }
                else -> 0L
            }
            return when (op) {
                SmartOperator.EQUALS -> actualNum == targetNum
                SmartOperator.NOT_EQUALS -> actualNum != targetNum
                SmartOperator.GREATER_THAN -> actualNum > targetNum
                SmartOperator.GREATER_OR_EQUAL -> actualNum >= targetNum
                SmartOperator.LESS_THAN -> actualNum < targetNum
                SmartOperator.LESS_OR_EQUAL -> actualNum <= targetNum
                else -> actualNum >= targetNum
            }
        }

        val actualStr = when (field) {
            SmartField.TITLE -> song.title
            SmartField.ARTIST -> song.artist
            SmartField.ALBUM -> song.album
            SmartField.GENRE -> song.genre
            SmartField.COMPOSER -> song.composer
            SmartField.FORMAT -> song.format
            else -> ""
        }

        return when (op) {
            SmartOperator.CONTAINS -> actualStr.contains(rawVal, ignoreCase = true)
            SmartOperator.NOT_CONTAINS -> !actualStr.contains(rawVal, ignoreCase = true)
            SmartOperator.EQUALS -> actualStr.equals(rawVal, ignoreCase = true)
            SmartOperator.NOT_EQUALS -> !actualStr.equals(rawVal, ignoreCase = true)
            SmartOperator.STARTS_WITH -> actualStr.startsWith(rawVal, ignoreCase = true)
            else -> actualStr.contains(rawVal, ignoreCase = true)
        }
    }

    /**
     * Parsea expresiones compactas de terminal como: format=FLAC samplerate>=96000 artist~"Pink"
     */
    fun parseRuleExpression(expr: String): SmartRule? {
        val ops = listOf("!=", ">=", "<=", "=", "~", ">", "<")
        val foundOp = ops.firstOrNull { expr.contains(it) } ?: return null
        val fieldPart = expr.substringBefore(foundOp).trim()
        val valPart = expr.substringAfter(foundOp).trim().trim('"', '\'')
        if (fieldPart.isEmpty()) return null
        val field = SmartField.fromKey(fieldPart)
        val op = when (foundOp) {
            "=" -> if (field.isBoolean) {
                if (valPart.equals("false", true) || valPart == "0") SmartOperator.IS_FALSE else SmartOperator.IS_TRUE
            } else SmartOperator.EQUALS
            "!=" -> SmartOperator.NOT_EQUALS
            "~" -> SmartOperator.CONTAINS
            ">" -> SmartOperator.GREATER_THAN
            ">=" -> SmartOperator.GREATER_OR_EQUAL
            "<" -> SmartOperator.LESS_THAN
            "<=" -> SmartOperator.LESS_OR_EQUAL
            else -> SmartOperator.CONTAINS
        }
        return SmartRule(field = field, operator = op, value = valPart)
    }
}
