package com.example.model

import org.json.JSONArray
import org.json.JSONObject

const val LASTFM_PRIVACY_DISCLOSURE =
    "Los datos de escucha se envían a Last.fm solo si activas esta función"

enum class LastFmScrobbleSource(val key: String, val label: String) {
    LOCAL("local", "Solo música local"),
    ONLINE("online", "Solo fuentes online"),
    BOTH("both", "Local y online");

    companion object {
        fun fromKey(key: String?): LastFmScrobbleSource =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: BOTH
    }
}

enum class LastFmPeriod(val apiValue: String, val label: String) {
    OVERALL("overall", "Histórico"),
    SEVEN_DAYS("7day", "7 días"),
    ONE_MONTH("1month", "1 mes"),
    THREE_MONTHS("3month", "3 meses"),
    SIX_MONTHS("6month", "6 meses"),
    TWELVE_MONTHS("12month", "12 meses");

    companion object {
        fun fromApiValue(value: String?): LastFmPeriod =
            entries.find { it.apiValue.equals(value?.trim(), ignoreCase = true) } ?: OVERALL
    }
}

enum class LastFmServerPreset(
    val key: String,
    val label: String,
    val apiBaseUrl: String,
    val authBaseUrl: String
) {
    LAST_FM(
        key = "lastfm",
        label = "Last.fm oficial",
        apiBaseUrl = DEFAULT_LASTFM_API_URL,
        authBaseUrl = DEFAULT_LASTFM_AUTH_URL
    ),
    LIBRE_FM(
        key = "librefm",
        label = "Libre.fm",
        apiBaseUrl = "https://libre.fm/2.0/",
        authBaseUrl = "https://libre.fm/api/auth/"
    ),
    CUSTOM(
        key = "custom",
        label = "Servidor personalizado",
        apiBaseUrl = DEFAULT_LASTFM_API_URL,
        authBaseUrl = DEFAULT_LASTFM_AUTH_URL
    );

    companion object {
        fun detect(apiUrl: String, authUrl: String): LastFmServerPreset = when {
            apiUrl.trim().equals(LAST_FM.apiBaseUrl, ignoreCase = true) &&
                authUrl.trim().equals(LAST_FM.authBaseUrl, ignoreCase = true) -> LAST_FM
            apiUrl.trim().equals(LIBRE_FM.apiBaseUrl, ignoreCase = true) &&
                authUrl.trim().equals(LIBRE_FM.authBaseUrl, ignoreCase = true) -> LIBRE_FM
            else -> CUSTOM
        }
    }
}

const val DEFAULT_LASTFM_API_URL = "https://ws.audioscrobbler.com/2.0/"
const val DEFAULT_LASTFM_AUTH_URL = "https://www.last.fm/api/auth/"

/**
 * Preferencias no sensibles de integración opcional con Last.fm / servidores compatibles.
 * Todas las credenciales (apiKey, apiSecret, sessionKey) se almacenan aparte cifradas con Keystore.
 */
data class LastFmSettings(
    val enabled: Boolean = false,
    val networkEnabled: Boolean = false,
    val paused: Boolean = false,
    val apiBaseUrl: String = DEFAULT_LASTFM_API_URL,
    val authBaseUrl: String = DEFAULT_LASTFM_AUTH_URL,
    val sourceFilter: LastFmScrobbleSource = LastFmScrobbleSource.BOTH,
    val minTrackDurationSec: Int = 30,
    val cleanFeaturing: Boolean = true,
    val excludedFolders: List<String> = emptyList(),
    val excludedArtists: List<String> = emptyList(),
    val autoSyncOnReconnect: Boolean = true,
    val syncLikesEnabled: Boolean = true
) {
    val isNetworkAllowed: Boolean
        get() = enabled && networkEnabled
}

/**
 * Estado seguro (sin secretos ni sessionKey en texto plano) expuesto a UI y diagnósticos.
 */
data class LastFmCredentialStatus(
    val hasUserApiKey: Boolean = false,
    val hasUserApiSecret: Boolean = false,
    val hasBuildConfigApiKey: Boolean = false,
    val hasBuildConfigApiSecret: Boolean = false,
    val hasEffectiveCredentials: Boolean = false,
    val isConnected: Boolean = false,
    val connectedUsername: String = "",
    val hasPendingToken: Boolean = false,
    val usingUserOverride: Boolean = false,
    val encryptionMethod: String = "AndroidKeyStore AES-GCM"
)

data class LastFmQueueSummary(
    val pendingScrobbles: Int = 0,
    val syncedScrobbles: Int = 0,
    val failedScrobbles: Int = 0,
    val pendingActions: Int = 0,
    val lastSyncEpochSec: Long = 0L,
    val lastSyncMessage: String = ""
) {
    val totalPending: Int
        get() = pendingScrobbles + failedScrobbles + pendingActions
}

data class LastFmSyncResult(
    val success: Boolean,
    val sentScrobbles: Int = 0,
    val failedScrobbles: Int = 0,
    val syncedActions: Int = 0,
    val remainingPending: Int = 0,
    val requiresRelogin: Boolean = false,
    val message: String
)

data class LastFmAuthLaunch(
    val token: String,
    val authUrl: String
)

data class LastFmUserInfo(
    val name: String = "",
    val realName: String = "",
    val playCount: Long = 0L,
    val artistCount: Long = 0L,
    val albumCount: Long = 0L,
    val trackCount: Long = 0L,
    val country: String = "",
    val imageUrl: String = "",
    val profileUrl: String = ""
)

data class LastFmRecentTrack(
    val title: String,
    val artist: String,
    val album: String = "",
    val imageUrl: String = "",
    val nowPlaying: Boolean = false,
    val playedAtEpochSec: Long = 0L
)

data class LastFmTopArtist(
    val name: String,
    val playCount: Long,
    val imageUrl: String = "",
    val url: String = ""
)

data class LastFmTopAlbum(
    val name: String,
    val artist: String,
    val playCount: Long,
    val imageUrl: String = "",
    val url: String = ""
)

data class LastFmTopTrack(
    val name: String,
    val artist: String,
    val playCount: Long,
    val imageUrl: String = "",
    val url: String = ""
)

data class LastFmActivityData(
    val period: LastFmPeriod = LastFmPeriod.OVERALL,
    val userInfo: LastFmUserInfo = LastFmUserInfo(),
    val recentTracks: List<LastFmRecentTrack> = emptyList(),
    val topArtists: List<LastFmTopArtist> = emptyList(),
    val topAlbums: List<LastFmTopAlbum> = emptyList(),
    val topTracks: List<LastFmTopTrack> = emptyList(),
    val fromCache: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class LastFmArtistInfo(
    val name: String,
    val listeners: Long = 0L,
    val playCount: Long = 0L,
    val summary: String = "",
    val fullBio: String = "",
    val tags: List<String> = emptyList(),
    val similarArtists: List<LastFmSimilarArtist> = emptyList(),
    val url: String = "",
    val fromCache: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class LastFmAlbumInfo(
    val name: String,
    val artist: String,
    val listeners: Long = 0L,
    val playCount: Long = 0L,
    val summary: String = "",
    val fullWiki: String = "",
    val tags: List<String> = emptyList(),
    val url: String = "",
    val fromCache: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class LastFmTrackInfo(
    val name: String,
    val artist: String,
    val listeners: Long = 0L,
    val playCount: Long = 0L,
    val tags: List<String> = emptyList(),
    val mbid: String = "",
    val url: String = "",
    val fromCache: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class LastFmSimilarArtist(
    val name: String,
    val matchScore: Float = 0f,
    val url: String = "",
    val imageUrl: String = ""
)

data class LastFmSimilarTrack(
    val title: String,
    val artist: String,
    val matchScore: Float = 0f,
    val url: String = "",
    val imageUrl: String = ""
)

data class LastFmDiscoverTrackSuggestion(
    val title: String,
    val artist: String,
    val matchScore: Float = 0f,
    val url: String = "",
    val localSongId: Long? = null,
    val localSongUri: String? = null,
    val localAlbum: String? = null
) {
    val isPlayableLocally: Boolean
        get() = localSongId != null && !localSongUri.isNullOrBlank()
}

data class LastFmDiscoverArtistSuggestion(
    val name: String,
    val matchScore: Float = 0f,
    val url: String = "",
    val localTrackCount: Int = 0
)

data class LastFmDiscoverData(
    val seedArtist: String = "",
    val seedTrack: String = "",
    val similarArtists: List<LastFmDiscoverArtistSuggestion> = emptyList(),
    val similarTracks: List<LastFmDiscoverTrackSuggestion> = emptyList(),
    val fromCache: Boolean = false,
    val updatedAtMs: Long = 0L
)

/**
 * Limpiador de etiquetas "(feat. ...)", "[feat. ...]" y "ft. ..." en títulos o artistas.
 */
object LastFmTitleCleaner {
    private val bracketedFeatRegex = Regex(
        pattern = """\s*[\(\[]\s*(?:feat\.?|featuring|ft\.?)\s+[^\)\]]+[\)\]]""",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val trailingFeatRegex = Regex(
        pattern = """\s+(?:feat\.?|featuring|ft\.?)\s+.+$""",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val multiSpacesRegex = Regex("""\s{2,}""")

    fun clean(raw: String, enabled: Boolean = true): String {
        val trimmed = raw.trim()
        if (!enabled || trimmed.isEmpty()) return trimmed
        val withoutBrackets = bracketedFeatRegex.replace(trimmed, "")
        val withoutTrailing = trailingFeatRegex.replace(withoutBrackets, "")
        val collapsed = multiSpacesRegex.replace(withoutTrailing, " ")
            .trim()
            .trimEnd('-', '•', '/', '|')
            .trim()
        return if (collapsed.isNotEmpty()) collapsed else trimmed
    }
}

object LastFmSettingsCodec {
    fun encode(s: LastFmSettings): JSONObject = JSONObject().apply {
        put("enabled", s.enabled)
        put("networkEnabled", s.networkEnabled)
        put("paused", s.paused)
        put("apiBaseUrl", s.apiBaseUrl)
        put("authBaseUrl", s.authBaseUrl)
        put("sourceFilter", s.sourceFilter.key)
        put("minTrackDurationSec", s.minTrackDurationSec.coerceIn(10, 600))
        put("cleanFeaturing", s.cleanFeaturing)
        put("excludedFolders", JSONArray().apply { s.excludedFolders.forEach { put(it) } })
        put("excludedArtists", JSONArray().apply { s.excludedArtists.forEach { put(it) } })
        put("autoSyncOnReconnect", s.autoSyncOnReconnect)
        put("syncLikesEnabled", s.syncLikesEnabled)
    }

    fun decode(obj: JSONObject?): LastFmSettings {
        if (obj == null) return LastFmSettings()
        val folders = mutableListOf<String>()
        obj.optJSONArray("excludedFolders")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { folders += it }
            }
        }
        val artists = mutableListOf<String>()
        obj.optJSONArray("excludedArtists")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { artists += it }
            }
        }
        return LastFmSettings(
            enabled = obj.optBoolean("enabled", false),
            networkEnabled = obj.optBoolean("networkEnabled", false),
            paused = obj.optBoolean("paused", false),
            apiBaseUrl = normalizeBaseUrl(obj.optString("apiBaseUrl", DEFAULT_LASTFM_API_URL), DEFAULT_LASTFM_API_URL),
            authBaseUrl = normalizeBaseUrl(obj.optString("authBaseUrl", DEFAULT_LASTFM_AUTH_URL), DEFAULT_LASTFM_AUTH_URL),
            sourceFilter = LastFmScrobbleSource.fromKey(obj.optString("sourceFilter", LastFmScrobbleSource.BOTH.key)),
            minTrackDurationSec = obj.optInt("minTrackDurationSec", 30).coerceIn(10, 600),
            cleanFeaturing = obj.optBoolean("cleanFeaturing", true),
            excludedFolders = folders.distinct(),
            excludedArtists = artists.distinct(),
            autoSyncOnReconnect = obj.optBoolean("autoSyncOnReconnect", true),
            syncLikesEnabled = obj.optBoolean("syncLikesEnabled", true)
        )
    }

    fun normalizeBaseUrl(raw: String, fallback: String): String {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return fallback
        return if (cleaned.endsWith("/")) cleaned else "$cleaned/"
    }
}

object LastFmCacheCodec {
    fun stripHtmlLinks(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex("""<a\s+href="[^"]*">Read more on Last\.fm</a>\.?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    fun encodeActivity(data: LastFmActivityData): String = JSONObject().apply {
        put("period", data.period.apiValue)
        put("updatedAtMs", data.updatedAtMs)
        put("userInfo", JSONObject().apply {
            put("name", data.userInfo.name)
            put("realName", data.userInfo.realName)
            put("playCount", data.userInfo.playCount)
            put("artistCount", data.userInfo.artistCount)
            put("albumCount", data.userInfo.albumCount)
            put("trackCount", data.userInfo.trackCount)
            put("country", data.userInfo.country)
            put("imageUrl", data.userInfo.imageUrl)
            put("profileUrl", data.userInfo.profileUrl)
        })
        put("recentTracks", JSONArray().apply {
            data.recentTracks.forEach { t ->
                put(JSONObject().apply {
                    put("title", t.title)
                    put("artist", t.artist)
                    put("album", t.album)
                    put("imageUrl", t.imageUrl)
                    put("nowPlaying", t.nowPlaying)
                    put("playedAtEpochSec", t.playedAtEpochSec)
                })
            }
        })
        put("topArtists", JSONArray().apply {
            data.topArtists.forEach { a ->
                put(JSONObject().apply {
                    put("name", a.name)
                    put("playCount", a.playCount)
                    put("imageUrl", a.imageUrl)
                    put("url", a.url)
                })
            }
        })
        put("topAlbums", JSONArray().apply {
            data.topAlbums.forEach { al ->
                put(JSONObject().apply {
                    put("name", al.name)
                    put("artist", al.artist)
                    put("playCount", al.playCount)
                    put("imageUrl", al.imageUrl)
                    put("url", al.url)
                })
            }
        })
        put("topTracks", JSONArray().apply {
            data.topTracks.forEach { tr ->
                put(JSONObject().apply {
                    put("name", tr.name)
                    put("artist", tr.artist)
                    put("playCount", tr.playCount)
                    put("imageUrl", tr.imageUrl)
                    put("url", tr.url)
                })
            }
        })
    }.toString()

    fun decodeActivity(raw: String, fromCache: Boolean = true): LastFmActivityData? = runCatching {
        val obj = JSONObject(raw)
        val uObj = obj.optJSONObject("userInfo") ?: JSONObject()
        val userInfo = LastFmUserInfo(
            name = uObj.optString("name"),
            realName = uObj.optString("realName"),
            playCount = uObj.optLong("playCount", 0L),
            artistCount = uObj.optLong("artistCount", 0L),
            albumCount = uObj.optLong("albumCount", 0L),
            trackCount = uObj.optLong("trackCount", 0L),
            country = uObj.optString("country"),
            imageUrl = uObj.optString("imageUrl"),
            profileUrl = uObj.optString("profileUrl")
        )
        val recent = buildList {
            val arr = obj.optJSONArray("recentTracks") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    LastFmRecentTrack(
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        album = o.optString("album"),
                        imageUrl = o.optString("imageUrl"),
                        nowPlaying = o.optBoolean("nowPlaying", false),
                        playedAtEpochSec = o.optLong("playedAtEpochSec", 0L)
                    )
                )
            }
        }
        val artists = buildList {
            val arr = obj.optJSONArray("topArtists") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    LastFmTopArtist(
                        name = o.optString("name"),
                        playCount = o.optLong("playCount", 0L),
                        imageUrl = o.optString("imageUrl"),
                        url = o.optString("url")
                    )
                )
            }
        }
        val albums = buildList {
            val arr = obj.optJSONArray("topAlbums") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    LastFmTopAlbum(
                        name = o.optString("name"),
                        artist = o.optString("artist"),
                        playCount = o.optLong("playCount", 0L),
                        imageUrl = o.optString("imageUrl"),
                        url = o.optString("url")
                    )
                )
            }
        }
        val tracks = buildList {
            val arr = obj.optJSONArray("topTracks") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    LastFmTopTrack(
                        name = o.optString("name"),
                        artist = o.optString("artist"),
                        playCount = o.optLong("playCount", 0L),
                        imageUrl = o.optString("imageUrl"),
                        url = o.optString("url")
                    )
                )
            }
        }
        LastFmActivityData(
            period = LastFmPeriod.fromApiValue(obj.optString("period")),
            userInfo = userInfo,
            recentTracks = recent,
            topArtists = artists,
            topAlbums = albums,
            topTracks = tracks,
            fromCache = fromCache,
            updatedAtMs = obj.optLong("updatedAtMs", 0L)
        )
    }.getOrNull()

    fun encodeArtistInfo(info: LastFmArtistInfo): String = JSONObject().apply {
        put("name", info.name)
        put("listeners", info.listeners)
        put("playCount", info.playCount)
        put("summary", info.summary)
        put("fullBio", info.fullBio)
        put("tags", JSONArray().apply { info.tags.forEach { put(it) } })
        put("similarArtists", JSONArray().apply {
            info.similarArtists.forEach { s ->
                put(JSONObject().apply {
                    put("name", s.name)
                    put("matchScore", s.matchScore.toDouble())
                    put("url", s.url)
                    put("imageUrl", s.imageUrl)
                })
            }
        })
        put("url", info.url)
        put("updatedAtMs", info.updatedAtMs)
    }.toString()

    fun decodeArtistInfo(raw: String, fromCache: Boolean = true): LastFmArtistInfo? = runCatching {
        val obj = JSONObject(raw)
        val tags = buildList {
            val arr = obj.optJSONArray("tags") ?: return@buildList
            for (i in 0 until arr.length()) add(arr.optString(i))
        }
        val similar = buildList {
            val arr = obj.optJSONArray("similarArtists") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    LastFmSimilarArtist(
                        name = o.optString("name"),
                        matchScore = o.optDouble("matchScore", 0.0).toFloat(),
                        url = o.optString("url"),
                        imageUrl = o.optString("imageUrl")
                    )
                )
            }
        }
        LastFmArtistInfo(
            name = obj.optString("name"),
            listeners = obj.optLong("listeners", 0L),
            playCount = obj.optLong("playCount", 0L),
            summary = obj.optString("summary"),
            fullBio = obj.optString("fullBio"),
            tags = tags.filter { it.isNotBlank() },
            similarArtists = similar,
            url = obj.optString("url"),
            fromCache = fromCache,
            updatedAtMs = obj.optLong("updatedAtMs", 0L)
        )
    }.getOrNull()

    fun encodeAlbumInfo(info: LastFmAlbumInfo): String = JSONObject().apply {
        put("name", info.name)
        put("artist", info.artist)
        put("listeners", info.listeners)
        put("playCount", info.playCount)
        put("summary", info.summary)
        put("fullWiki", info.fullWiki)
        put("tags", JSONArray().apply { info.tags.forEach { put(it) } })
        put("url", info.url)
        put("updatedAtMs", info.updatedAtMs)
    }.toString()

    fun decodeAlbumInfo(raw: String, fromCache: Boolean = true): LastFmAlbumInfo? = runCatching {
        val obj = JSONObject(raw)
        val tags = buildList {
            val arr = obj.optJSONArray("tags") ?: return@buildList
            for (i in 0 until arr.length()) add(arr.optString(i))
        }
        LastFmAlbumInfo(
            name = obj.optString("name"),
            artist = obj.optString("artist"),
            listeners = obj.optLong("listeners", 0L),
            playCount = obj.optLong("playCount", 0L),
            summary = obj.optString("summary"),
            fullWiki = obj.optString("fullWiki"),
            tags = tags.filter { it.isNotBlank() },
            url = obj.optString("url"),
            fromCache = fromCache,
            updatedAtMs = obj.optLong("updatedAtMs", 0L)
        )
    }.getOrNull()

    fun encodeSimilarPayload(
        artists: List<LastFmSimilarArtist>,
        tracks: List<LastFmSimilarTrack>,
        seedArtist: String,
        seedTrack: String,
        updatedAtMs: Long
    ): String = JSONObject().apply {
        put("seedArtist", seedArtist)
        put("seedTrack", seedTrack)
        put("updatedAtMs", updatedAtMs)
        put("artists", JSONArray().apply {
            artists.forEach { a ->
                put(JSONObject().apply {
                    put("name", a.name)
                    put("matchScore", a.matchScore.toDouble())
                    put("url", a.url)
                    put("imageUrl", a.imageUrl)
                })
            }
        })
        put("tracks", JSONArray().apply {
            tracks.forEach { t ->
                put(JSONObject().apply {
                    put("title", t.title)
                    put("artist", t.artist)
                    put("matchScore", t.matchScore.toDouble())
                    put("url", t.url)
                    put("imageUrl", t.imageUrl)
                })
            }
        })
    }.toString()

    fun decodeSimilarPayload(raw: String): CachedSimilarBundle? = runCatching {
        val obj = JSONObject(raw)
        val artists = buildList {
            val arr = obj.optJSONArray("artists") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    LastFmSimilarArtist(
                        name = o.optString("name"),
                        matchScore = o.optDouble("matchScore", 0.0).toFloat(),
                        url = o.optString("url"),
                        imageUrl = o.optString("imageUrl")
                    )
                )
            }
        }
        val tracks = buildList {
            val arr = obj.optJSONArray("tracks") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    LastFmSimilarTrack(
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        matchScore = o.optDouble("matchScore", 0.0).toFloat(),
                        url = o.optString("url"),
                        imageUrl = o.optString("imageUrl")
                    )
                )
            }
        }
        CachedSimilarBundle(
            seedArtist = obj.optString("seedArtist"),
            seedTrack = obj.optString("seedTrack"),
            artists = artists,
            tracks = tracks,
            updatedAtMs = obj.optLong("updatedAtMs", 0L)
        )
    }.getOrNull()

    data class CachedSimilarBundle(
        val seedArtist: String,
        val seedTrack: String,
        val artists: List<LastFmSimilarArtist>,
        val tracks: List<LastFmSimilarTrack>,
        val updatedAtMs: Long
    )
}
