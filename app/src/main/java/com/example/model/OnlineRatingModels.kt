package com.example.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

const val ONLINE_RATINGS_ATTRIBUTION_NOTICE =
    "Datos de MusicBrainz, Last.fm y Discogs; la cobertura puede ser limitada"

enum class OnlineRatingTargetType(val key: String, val label: String) {
    SONG("song", "Canción"),
    ALBUM("album", "Álbum"),
    ARTIST("artist", "Artista");

    companion object {
        fun fromKey(key: String?): OnlineRatingTargetType =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: SONG
    }
}

enum class OnlineRatingSource(val key: String, val label: String) {
    MUSICBRAINZ("musicbrainz", "MusicBrainz"),
    LASTFM("lastfm", "Last.fm"),
    DISCOGS("discogs", "Discogs");

    companion object {
        fun fromKey(key: String?): OnlineRatingSource? =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) }
    }
}

/**
 * Preferencias de valoraciones y popularidad online (apagadas por defecto).
 */
data class OnlineRatingSettings(
    val enabled: Boolean = false,
    val musicBrainzEnabled: Boolean = true,
    val lastFmEnabled: Boolean = true,
    val discogsEnabled: Boolean = true,
    val cacheTtlDays: Int = 30,
    val wifiOnly: Boolean = false
)

object OnlineRatingSettingsCodec {
    fun encode(settings: OnlineRatingSettings): String = JSONObject().apply {
        put("enabled", settings.enabled)
        put("musicBrainzEnabled", settings.musicBrainzEnabled)
        put("lastFmEnabled", settings.lastFmEnabled)
        put("discogsEnabled", settings.discogsEnabled)
        put("cacheTtlDays", settings.cacheTtlDays.coerceIn(1, 365))
        put("wifiOnly", settings.wifiOnly)
    }.toString()

    fun decode(rawJson: String?): OnlineRatingSettings {
        if (rawJson.isNullOrBlank()) return OnlineRatingSettings()
        return runCatching {
            val obj = JSONObject(rawJson)
            OnlineRatingSettings(
                enabled = obj.optBoolean("enabled", false),
                musicBrainzEnabled = obj.optBoolean("musicBrainzEnabled", true),
                lastFmEnabled = obj.optBoolean("lastFmEnabled", true),
                discogsEnabled = obj.optBoolean("discogsEnabled", true),
                cacheTtlDays = obj.optInt("cacheTtlDays", 30).coerceIn(1, 365),
                wifiOnly = obj.optBoolean("wifiOnly", false)
            )
        }.getOrDefault(OnlineRatingSettings())
    }
}

data class DiscogsCredentialStatus(
    val hasToken: Boolean = false,
    val encryptionMethod: String = "AndroidKeyStore AES-256-GCM"
)

data class OnlineMatchCandidate(
    val source: OnlineRatingSource,
    val externalId: String,
    val title: String,
    val subtitle: String = "",
    val durationMs: Long = 0L,
    val matchScore: Float = 0f,
    val exactDurationMatch: Boolean = false,
    val releaseDate: String = "",
    val extraInfo: String = ""
)

object OnlineMatchCandidateCodec {
    fun encodeList(items: List<OnlineMatchCandidate>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("source", item.source.key)
                    put("externalId", item.externalId)
                    put("title", item.title)
                    put("subtitle", item.subtitle)
                    put("durationMs", item.durationMs)
                    put("matchScore", item.matchScore.toDouble())
                    put("exactDurationMatch", item.exactDurationMatch)
                    put("releaseDate", item.releaseDate)
                    put("extraInfo", item.extraInfo)
                }
            )
        }
        return arr.toString()
    }

    fun decodeList(rawJson: String?): List<OnlineMatchCandidate> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val source = OnlineRatingSource.fromKey(obj.optString("source")) ?: continue
                    val id = obj.optString("externalId").trim()
                    if (id.isNotEmpty()) {
                        add(
                            OnlineMatchCandidate(
                                source = source,
                                externalId = id,
                                title = obj.optString("title"),
                                subtitle = obj.optString("subtitle"),
                                durationMs = obj.optLong("durationMs", 0L),
                                matchScore = obj.optDouble("matchScore", 0.0).toFloat(),
                                exactDurationMatch = obj.optBoolean("exactDurationMatch", false),
                                releaseDate = obj.optString("releaseDate"),
                                extraInfo = obj.optString("extraInfo")
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun encodeStringList(items: List<String>): String {
        val arr = JSONArray()
        items.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { arr.put(it) }
        return arr.toString()
    }

    fun decodeStringList(rawJson: String?): List<String> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                }
            }.distinct()
        }.getOrDefault(emptyList())
    }
}

/**
 * Registro cacheado en Room de valoraciones comunitarias y popularidad por canción, álbum o artista.
 */
data class OnlineRatingRecord(
    val cacheKey: String,
    val targetType: OnlineRatingTargetType,
    val stableKey: String,
    val displayTitle: String,
    val displayArtist: String,
    val displayAlbum: String = "",
    // MusicBrainz
    val mbId: String = "",
    val mbMatchedLabel: String = "",
    val mbRating: Float? = null,
    val mbVoteCount: Int = 0,
    val mbTags: List<String> = emptyList(),
    val mbGenres: List<String> = emptyList(),
    val mbAmbiguous: Boolean = false,
    // Last.fm
    val lastFmListeners: Long? = null,
    val lastFmPlayCount: Long? = null,
    val lastFmTags: List<String> = emptyList(),
    val lastFmUrl: String = "",
    // Discogs
    val discogsReleaseId: String = "",
    val discogsMatchedLabel: String = "",
    val discogsRating: Float? = null,
    val discogsVoteCount: Int = 0,
    val discogsAmbiguous: Boolean = false,
    // Candidatos alternativos y overrides manuales
    val candidates: List<OnlineMatchCandidate> = emptyList(),
    val manualOverrideMbId: String = "",
    val manualOverrideDiscogsId: String = "",
    val fetchedAtMs: Long = 0L,
    val lastError: String = ""
) {
    val hasMusicBrainzRating: Boolean
        get() = mbRating != null && mbRating > 0f && mbVoteCount > 0

    val hasDiscogsRating: Boolean
        get() = discogsRating != null && discogsRating > 0f && discogsVoteCount > 0

    val hasLastFmPopularity: Boolean
        get() = (lastFmListeners ?: 0L) > 0L || (lastFmPlayCount ?: 0L) > 0L

    val isAmbiguous: Boolean
        get() = mbAmbiguous || discogsAmbiguous || candidates.size > 1

    fun bestCommunityRating(): Float? {
        val mbValid = mbRating?.takeIf { it > 0f && mbVoteCount > 0 }
        val dcValid = discogsRating?.takeIf { it > 0f && discogsVoteCount > 0 }
        return when {
            mbValid != null && dcValid != null -> {
                val totalVotes = (mbVoteCount + discogsVoteCount).coerceAtLeast(1)
                ((mbValid * mbVoteCount) + (dcValid * discogsVoteCount)) / totalVotes.toFloat()
            }
            mbValid != null -> mbValid
            dcValid != null -> dcValid
            else -> null
        }
    }

    fun totalVoteCount(): Int =
        (if (hasMusicBrainzRating) mbVoteCount else 0) +
            (if (hasDiscogsRating) discogsVoteCount else 0)

    fun totalPopularityScore(): Long = lastFmListeners ?: lastFmPlayCount ?: 0L

    fun hasAnyData(): Boolean =
        hasMusicBrainzRating ||
            hasDiscogsRating ||
            hasLastFmPopularity ||
            combinedGenresAndTags().isNotEmpty() ||
            mbId.isNotBlank() ||
            discogsReleaseId.isNotBlank()

    fun isExpired(ttlDays: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (fetchedAtMs <= 0L) return true
        val ttlMs = ttlDays.coerceIn(1, 365).toLong() * 24L * 60L * 60L * 1000L
        return (nowMs - fetchedAtMs) >= ttlMs
    }

    fun combinedGenresAndTags(): List<String> =
        (mbGenres + mbTags + lastFmTags)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(12)

    fun formattedBestCommunityRating(): String {
        val value = bestCommunityRating() ?: return "Sin datos"
        return String.format(Locale.US, "%.1f", value)
    }
}

object OnlineRatingKeyHelper {
    fun songCacheKey(song: Song): String =
        "song:${RatingKeyHelper.computeStableKey(song)}"

    fun albumCacheKey(artist: String, album: String): String =
        "album:${RatingKeyHelper.normalizePart(artist)}|${RatingKeyHelper.normalizePart(album)}"

    fun artistCacheKey(artist: String): String =
        "artist:${RatingKeyHelper.normalizePart(artist)}"

    fun formatCompactCount(count: Long?): String {
        if (count == null || count < 0L) return "Sin datos"
        return when {
            count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
            count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
            else -> count.toString()
        }
    }
}

class OnlineRatingLookup(val entries: List<OnlineRatingRecord> = emptyList()) {
    val byCacheKey: Map<String, OnlineRatingRecord> = entries.associateBy { it.cacheKey }

    fun forSong(song: Song): OnlineRatingRecord? =
        byCacheKey[OnlineRatingKeyHelper.songCacheKey(song)]

    fun forAlbum(artist: String, album: String): OnlineRatingRecord? {
        val exact = byCacheKey[OnlineRatingKeyHelper.albumCacheKey(artist, album)]
        if (exact != null) return exact
        val normAlbum = RatingKeyHelper.normalizePart(album)
        val normArtist = RatingKeyHelper.normalizePart(artist)
        return entries.firstOrNull { rec ->
            rec.targetType == OnlineRatingTargetType.ALBUM &&
                RatingKeyHelper.normalizePart(rec.displayAlbum) == normAlbum &&
                (normArtist.isEmpty() || RatingKeyHelper.normalizePart(rec.displayArtist) == normArtist)
        }
    }

    fun forArtist(artist: String): OnlineRatingRecord? =
        byCacheKey[OnlineRatingKeyHelper.artistCacheKey(artist)]

    fun communityRatingForSong(song: Song): Float =
        forSong(song)?.bestCommunityRating() ?: 0f

    fun communityRatingForAlbum(artist: String, album: String): Float =
        forAlbum(artist, album)?.bestCommunityRating() ?: 0f

    fun communityRatingForArtist(artist: String): Float =
        forArtist(artist)?.bestCommunityRating() ?: 0f

    fun popularityForSong(song: Song): Long =
        forSong(song)?.totalPopularityScore() ?: 0L

    fun popularityForAlbum(artist: String, album: String): Long =
        forAlbum(artist, album)?.totalPopularityScore() ?: 0L

    fun popularityForArtist(artist: String): Long =
        forArtist(artist)?.totalPopularityScore() ?: 0L

    companion object {
        val EMPTY = OnlineRatingLookup(emptyList())
    }
}

enum class CommunityRatingFilter(val key: String, val label: String) {
    ALL("all", "Todas (comunidad)"),
    HAS_DATA("has_data", "Con datos online"),
    THREE_HALF_PLUS("3_5_plus", "Comunidad 3.5+ ★"),
    FOUR_PLUS("4_plus", "Comunidad 4.0+ ★"),
    POPULAR("popular", "Populares (Last.fm)");

    fun matches(record: OnlineRatingRecord?): Boolean = when (this) {
        ALL -> true
        HAS_DATA -> record?.hasAnyData() == true
        THREE_HALF_PLUS -> (record?.bestCommunityRating() ?: 0f) >= 3.5f - 0.001f
        FOUR_PLUS -> (record?.bestCommunityRating() ?: 0f) >= 4.0f - 0.001f
        POPULAR -> (record?.totalPopularityScore() ?: 0L) > 0L
    }

    companion object {
        fun fromKey(key: String?): CommunityRatingFilter =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: ALL
    }
}

enum class CollectionCommunitySort(val key: String, val label: String) {
    NAME("name", "Nombre"),
    COMMUNITY_RATING_DESC("community_desc", "Mejor valorados (comunidad)"),
    POPULARITY_DESC("popularity_desc", "Más populares (Last.fm)");

    companion object {
        fun fromKey(key: String?): CollectionCommunitySort =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: NAME
    }
}

data class LibraryOnlineRefreshProgress(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val succeeded: Int = 0,
    val failed: Int = 0,
    val skipped: Int = 0,
    val currentLabel: String = "",
    val message: String = ""
) {
    val progressFraction: Float
        get() = if (total <= 0) 0f else (processed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}
