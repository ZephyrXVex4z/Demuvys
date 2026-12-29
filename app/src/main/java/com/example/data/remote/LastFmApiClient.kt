package com.example.data.remote

import com.example.model.DEFAULT_LASTFM_API_URL
import com.example.model.LastFmAlbumInfo
import com.example.model.LastFmArtistInfo
import com.example.model.LastFmCacheCodec
import com.example.model.LastFmPeriod
import com.example.model.LastFmRecentTrack
import com.example.model.LastFmSimilarArtist
import com.example.model.LastFmSimilarTrack
import com.example.model.LastFmTopAlbum
import com.example.model.LastFmTopArtist
import com.example.model.LastFmTopTrack
import com.example.model.LastFmTrackInfo
import com.example.model.LastFmUserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.TreeMap

data class LastFmHttpRequest(
    val url: String,
    val method: String = "GET",
    val formBody: String? = null
)

data class LastFmHttpResponse(
    val statusCode: Int,
    val body: String
)

fun interface LastFmHttpTransport {
    suspend fun execute(request: LastFmHttpRequest): LastFmHttpResponse
}

data class LastFmSessionResult(
    val username: String,
    val sessionKey: String
)

data class LastFmScrobbleBatchItem(
    val localId: Long,
    val artist: String,
    val track: String,
    val timestampEpochSec: Long,
    val album: String = "",
    val albumArtist: String = "",
    val trackNumber: Int = 0,
    val durationSeconds: Int = 0
)

data class LastFmScrobbleBatchResponse(
    val acceptedCount: Int,
    val ignoredCount: Int
)

class LastFmApiException(
    val errorCode: Int,
    val apiMessage: String,
    override val message: String,
    val isRetryable: Boolean = false,
    val requiresRelogin: Boolean = false
) : IOException(message)

/**
 * Generador estándar de firma `api_sig` de Audioscrobbler / Last.fm:
 * - Excluye `format` y `callback`
 * - Ordena alfabéticamente por clave (UTF-8)
 * - Concatena `<clave><valor>` + `apiSecret`
 * - Calcula MD5 en minúsculas (32 dígitos hexadecimales)
 */
object LastFmSigner {
    fun computeSignature(params: Map<String, String>, apiSecret: String): String {
        val sorted = TreeMap<String, String>()
        params.forEach { (key, value) ->
            if (key != "format" && key != "callback") {
                sorted[key] = value
            }
        }
        val payload = buildString {
            sorted.forEach { (key, value) ->
                append(key)
                append(value)
            }
            append(apiSecret)
        }
        val md5Bytes = MessageDigest.getInstance("MD5").digest(payload.toByteArray(Charsets.UTF_8))
        return buildString(md5Bytes.size * 2) {
            md5Bytes.forEach { byte ->
                append("%02x".format(byte.toInt() and 0xFF))
            }
        }
    }
}

/**
 * Cliente HTTP ligero sobre `HttpURLConnection` para la API REST v2.0 de Last.fm y servidores compatibles (Libre.fm).
 * Respeta timeouts explícitos (8s conexión / 10s lectura) y nunca registra secrets ni sessionKey.
 */
class LastFmApiClient(
    private val transport: LastFmHttpTransport = defaultTransport()
) {

    suspend fun getAuthToken(
        apiBaseUrl: String,
        apiKey: String,
        apiSecret: String
    ): String {
        val params = mapOf(
            "method" to "auth.getToken",
            "api_key" to apiKey
        )
        val json = executeSignedGet(apiBaseUrl, params, apiSecret)
        val token = json.optString("token").trim()
        if (token.isEmpty()) {
            throw LastFmApiException(-1, "Empty token", "Last.fm no devolvió un token de autorización válido.", isRetryable = true)
        }
        return token
    }

    suspend fun getSession(
        apiBaseUrl: String,
        apiKey: String,
        apiSecret: String,
        token: String
    ): LastFmSessionResult {
        val params = mapOf(
            "method" to "auth.getSession",
            "api_key" to apiKey,
            "token" to token
        )
        val json = executeSignedPost(apiBaseUrl, params, apiSecret)
        val sessionObj = json.optJSONObject("session")
            ?: throw LastFmApiException(-1, "Missing session", "No se recibió sesión desde Last.fm.")
        val username = sessionObj.optString("name").trim()
        val key = sessionObj.optString("key").trim()
        if (username.isEmpty() || key.isEmpty()) {
            throw LastFmApiException(-1, "Incomplete session", "La respuesta de sesión de Last.fm está incompleta.")
        }
        return LastFmSessionResult(username = username, sessionKey = key)
    }

    suspend fun updateNowPlaying(
        apiBaseUrl: String,
        apiKey: String,
        apiSecret: String,
        sessionKey: String,
        artist: String,
        track: String,
        album: String = "",
        albumArtist: String = "",
        trackNumber: Int = 0,
        durationSeconds: Int = 0
    ) {
        val params = linkedMapOf(
            "method" to "track.updateNowPlaying",
            "api_key" to apiKey,
            "sk" to sessionKey,
            "artist" to artist,
            "track" to track
        )
        if (album.isNotBlank()) params["album"] = album
        if (albumArtist.isNotBlank()) params["albumArtist"] = albumArtist
        if (trackNumber > 0) params["trackNumber"] = trackNumber.toString()
        if (durationSeconds > 0) params["duration"] = durationSeconds.toString()
        executeSignedPost(apiBaseUrl, params, apiSecret)
    }

    /**
     * Envía hasta 50 scrobbles en un solo `track.scrobble` indexado (`artist[i]`, `track[i]`, `timestamp[i]`, etc.).
     */
    suspend fun scrobbleBatch(
        apiBaseUrl: String,
        apiKey: String,
        apiSecret: String,
        sessionKey: String,
        items: List<LastFmScrobbleBatchItem>
    ): LastFmScrobbleBatchResponse {
        require(items.isNotEmpty()) { "El lote de scrobbles no puede estar vacío." }
        val chunk = items.take(MAX_SCROBBLE_BATCH_SIZE)
        val params = linkedMapOf(
            "method" to "track.scrobble",
            "api_key" to apiKey,
            "sk" to sessionKey
        )
        chunk.forEachIndexed { idx, item ->
            params["artist[$idx]"] = item.artist
            params["track[$idx]"] = item.track
            params["timestamp[$idx]"] = item.timestampEpochSec.toString()
            if (item.album.isNotBlank()) params["album[$idx]"] = item.album
            if (item.albumArtist.isNotBlank()) params["albumArtist[$idx]"] = item.albumArtist
            if (item.trackNumber > 0) params["trackNumber[$idx]"] = item.trackNumber.toString()
            if (item.durationSeconds > 0) params["duration[$idx]"] = item.durationSeconds.toString()
        }
        val json = executeSignedPost(apiBaseUrl, params, apiSecret)
        val attr = json.optJSONObject("scrobbles")?.optJSONObject("@attr")
        return LastFmScrobbleBatchResponse(
            acceptedCount = attr?.optInt("accepted", chunk.size) ?: chunk.size,
            ignoredCount = attr?.optInt("ignored", 0) ?: 0
        )
    }

    suspend fun setTrackLoved(
        apiBaseUrl: String,
        apiKey: String,
        apiSecret: String,
        sessionKey: String,
        artist: String,
        track: String,
        loved: Boolean
    ) {
        val params = mapOf(
            "method" to if (loved) "track.love" else "track.unlove",
            "api_key" to apiKey,
            "sk" to sessionKey,
            "artist" to artist,
            "track" to track
        )
        executeSignedPost(apiBaseUrl, params, apiSecret)
    }

    suspend fun getUserInfo(
        apiBaseUrl: String,
        apiKey: String,
        username: String
    ): LastFmUserInfo {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "user.getInfo",
                "user" to username,
                "api_key" to apiKey
            )
        )
        val u = json.optJSONObject("user") ?: JSONObject()
        return LastFmUserInfo(
            name = u.optString("name", username),
            realName = u.optString("realname"),
            playCount = u.optString("playcount").toLongOrNull() ?: u.optLong("playcount", 0L),
            artistCount = u.optString("artist_count").toLongOrNull() ?: u.optLong("artist_count", 0L),
            albumCount = u.optString("album_count").toLongOrNull() ?: u.optLong("album_count", 0L),
            trackCount = u.optString("track_count").toLongOrNull() ?: u.optLong("track_count", 0L),
            country = u.optString("country"),
            imageUrl = extractBestImageUrl(u.optJSONArray("image")),
            profileUrl = u.optString("url")
        )
    }

    suspend fun getRecentTracks(
        apiBaseUrl: String,
        apiKey: String,
        username: String,
        limit: Int = 20
    ): List<LastFmRecentTrack> {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "user.getRecentTracks",
                "user" to username,
                "limit" to limit.coerceIn(1, 50).toString(),
                "api_key" to apiKey
            )
        )
        val tracks = optJsonArray(json.optJSONObject("recenttracks"), "track")
        return buildList {
            for (i in 0 until tracks.length()) {
                val item = tracks.optJSONObject(i) ?: continue
                val artist = item.optJSONObject("artist")?.optString("#text").orEmpty()
                    .ifBlank { item.optJSONObject("artist")?.optString("name").orEmpty() }
                val album = item.optJSONObject("album")?.optString("#text").orEmpty()
                val nowPlaying = item.optJSONObject("@attr")?.optString("nowplaying") == "true"
                val uts = item.optJSONObject("date")?.optString("uts")?.toLongOrNull() ?: 0L
                val title = item.optString("name").trim()
                if (title.isNotEmpty()) {
                    add(
                        LastFmRecentTrack(
                            title = title,
                            artist = artist.ifBlank { "Artista desconocido" },
                            album = album,
                            imageUrl = extractBestImageUrl(item.optJSONArray("image")),
                            nowPlaying = nowPlaying,
                            playedAtEpochSec = uts
                        )
                    )
                }
            }
        }
    }

    suspend fun getTopArtists(
        apiBaseUrl: String,
        apiKey: String,
        username: String,
        period: LastFmPeriod,
        limit: Int = 15
    ): List<LastFmTopArtist> {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "user.getTopArtists",
                "user" to username,
                "period" to period.apiValue,
                "limit" to limit.coerceIn(1, 50).toString(),
                "api_key" to apiKey
            )
        )
        val arr = optJsonArray(json.optJSONObject("topartists"), "artist")
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isNotEmpty()) {
                    add(
                        LastFmTopArtist(
                            name = name,
                            playCount = o.optString("playcount").toLongOrNull() ?: o.optLong("playcount", 0L),
                            imageUrl = extractBestImageUrl(o.optJSONArray("image")),
                            url = o.optString("url")
                        )
                    )
                }
            }
        }
    }

    suspend fun getTopAlbums(
        apiBaseUrl: String,
        apiKey: String,
        username: String,
        period: LastFmPeriod,
        limit: Int = 15
    ): List<LastFmTopAlbum> {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "user.getTopAlbums",
                "user" to username,
                "period" to period.apiValue,
                "limit" to limit.coerceIn(1, 50).toString(),
                "api_key" to apiKey
            )
        )
        val arr = optJsonArray(json.optJSONObject("topalbums"), "album")
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                val artist = o.optJSONObject("artist")?.optString("name").orEmpty()
                if (name.isNotEmpty()) {
                    add(
                        LastFmTopAlbum(
                            name = name,
                            artist = artist,
                            playCount = o.optString("playcount").toLongOrNull() ?: o.optLong("playcount", 0L),
                            imageUrl = extractBestImageUrl(o.optJSONArray("image")),
                            url = o.optString("url")
                        )
                    )
                }
            }
        }
    }

    suspend fun getTopTracks(
        apiBaseUrl: String,
        apiKey: String,
        username: String,
        period: LastFmPeriod,
        limit: Int = 15
    ): List<LastFmTopTrack> {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "user.getTopTracks",
                "user" to username,
                "period" to period.apiValue,
                "limit" to limit.coerceIn(1, 50).toString(),
                "api_key" to apiKey
            )
        )
        val arr = optJsonArray(json.optJSONObject("toptracks"), "track")
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                val artist = o.optJSONObject("artist")?.optString("name").orEmpty()
                if (name.isNotEmpty()) {
                    add(
                        LastFmTopTrack(
                            name = name,
                            artist = artist,
                            playCount = o.optString("playcount").toLongOrNull() ?: o.optLong("playcount", 0L),
                            imageUrl = extractBestImageUrl(o.optJSONArray("image")),
                            url = o.optString("url")
                        )
                    )
                }
            }
        }
    }

    suspend fun getArtistInfo(
        apiBaseUrl: String,
        apiKey: String,
        artist: String
    ): LastFmArtistInfo {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "artist.getInfo",
                "artist" to artist,
                "autocorrect" to "1",
                "lang" to "es",
                "api_key" to apiKey
            )
        )
        val a = json.optJSONObject("artist")
            ?: throw LastFmApiException(-1, "Missing artist", "No se encontró información de este artista.")
        val stats = a.optJSONObject("stats")
        val bio = a.optJSONObject("bio")
        val tagsArr = optJsonArray(a.optJSONObject("tags"), "tag")
        val tags = buildList {
            for (i in 0 until tagsArr.length()) {
                tagsArr.optJSONObject(i)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            }
        }
        val similarArr = optJsonArray(a.optJSONObject("similar"), "artist")
        val similar = buildList {
            for (i in 0 until similarArr.length()) {
                val s = similarArr.optJSONObject(i) ?: continue
                val sName = s.optString("name").trim()
                if (sName.isNotEmpty()) {
                    add(
                        LastFmSimilarArtist(
                            name = sName,
                            url = s.optString("url"),
                            imageUrl = extractBestImageUrl(s.optJSONArray("image"))
                        )
                    )
                }
            }
        }
        return LastFmArtistInfo(
            name = a.optString("name", artist),
            listeners = stats?.optString("listeners")?.toLongOrNull() ?: 0L,
            playCount = stats?.optString("playcount")?.toLongOrNull() ?: 0L,
            summary = LastFmCacheCodec.stripHtmlLinks(bio?.optString("summary").orEmpty()),
            fullBio = LastFmCacheCodec.stripHtmlLinks(bio?.optString("content").orEmpty()),
            tags = tags.distinct(),
            similarArtists = similar,
            url = a.optString("url"),
            fromCache = false,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun getAlbumInfo(
        apiBaseUrl: String,
        apiKey: String,
        artist: String,
        album: String
    ): LastFmAlbumInfo {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "album.getInfo",
                "artist" to artist,
                "album" to album,
                "autocorrect" to "1",
                "lang" to "es",
                "api_key" to apiKey
            )
        )
        val al = json.optJSONObject("album")
            ?: throw LastFmApiException(-1, "Missing album", "No se encontró información de este álbum.")
        val wiki = al.optJSONObject("wiki")
        val tagsArr = optJsonArray(al.optJSONObject("tags"), "tag")
        val tags = buildList {
            for (i in 0 until tagsArr.length()) {
                tagsArr.optJSONObject(i)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            }
        }
        return LastFmAlbumInfo(
            name = al.optString("name", album),
            artist = al.optString("artist", artist),
            listeners = al.optString("listeners").toLongOrNull() ?: al.optLong("listeners", 0L),
            playCount = al.optString("playcount").toLongOrNull() ?: al.optLong("playcount", 0L),
            summary = LastFmCacheCodec.stripHtmlLinks(wiki?.optString("summary").orEmpty()),
            fullWiki = LastFmCacheCodec.stripHtmlLinks(wiki?.optString("content").orEmpty()),
            tags = tags.distinct(),
            url = al.optString("url"),
            fromCache = false,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun getTrackInfo(
        apiBaseUrl: String,
        apiKey: String,
        artist: String,
        track: String
    ): LastFmTrackInfo {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "track.getInfo",
                "artist" to artist,
                "track" to track,
                "autocorrect" to "1",
                "api_key" to apiKey
            )
        )
        val tr = json.optJSONObject("track")
            ?: throw LastFmApiException(-1, "Missing track", "No se encontró información de esta canción.")
        val tagsArr = optJsonArray(tr.optJSONObject("toptags"), "tag")
        val tags = buildList {
            for (i in 0 until tagsArr.length()) {
                tagsArr.optJSONObject(i)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            }
        }
        val artistName = tr.optJSONObject("artist")?.optString("name")?.takeIf { it.isNotBlank() } ?: artist
        return LastFmTrackInfo(
            name = tr.optString("name", track),
            artist = artistName,
            listeners = tr.optString("listeners").toLongOrNull() ?: tr.optLong("listeners", 0L),
            playCount = tr.optString("playcount").toLongOrNull() ?: tr.optLong("playcount", 0L),
            tags = tags.distinct(),
            mbid = tr.optString("mbid").trim(),
            url = tr.optString("url"),
            fromCache = false,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun getSimilarArtists(
        apiBaseUrl: String,
        apiKey: String,
        artist: String,
        limit: Int = 20
    ): List<LastFmSimilarArtist> {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "artist.getSimilar",
                "artist" to artist,
                "autocorrect" to "1",
                "limit" to limit.coerceIn(1, 50).toString(),
                "api_key" to apiKey
            )
        )
        val arr = optJsonArray(json.optJSONObject("similarartists"), "artist")
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isNotEmpty()) {
                    add(
                        LastFmSimilarArtist(
                            name = name,
                            matchScore = o.optString("match").toFloatOrNull()
                                ?: o.optDouble("match", 0.0).toFloat(),
                            url = o.optString("url"),
                            imageUrl = extractBestImageUrl(o.optJSONArray("image"))
                        )
                    )
                }
            }
        }
    }

    suspend fun getSimilarTracks(
        apiBaseUrl: String,
        apiKey: String,
        artist: String,
        track: String,
        limit: Int = 20
    ): List<LastFmSimilarTrack> {
        val json = executeUnsignedGet(
            apiBaseUrl,
            mapOf(
                "method" to "track.getSimilar",
                "artist" to artist,
                "track" to track,
                "autocorrect" to "1",
                "limit" to limit.coerceIn(1, 50).toString(),
                "api_key" to apiKey
            )
        )
        val arr = optJsonArray(json.optJSONObject("similartracks"), "track")
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("name").trim()
                val simArtist = o.optJSONObject("artist")?.optString("name").orEmpty()
                if (title.isNotEmpty() && simArtist.isNotEmpty()) {
                    add(
                        LastFmSimilarTrack(
                            title = title,
                            artist = simArtist,
                            matchScore = o.optString("match").toFloatOrNull()
                                ?: o.optDouble("match", 0.0).toFloat(),
                            url = o.optString("url"),
                            imageUrl = extractBestImageUrl(o.optJSONArray("image"))
                        )
                    )
                }
            }
        }
    }

    private suspend fun executeUnsignedGet(
        apiBaseUrl: String,
        params: Map<String, String>
    ): JSONObject {
        val withFormat = linkedMapOf<String, String>().apply {
            putAll(params)
            put("format", "json")
        }
        val query = encodeFormBody(withFormat)
        val base = normalizeApiBaseUrl(apiBaseUrl)
        val url = if (base.contains("?")) "$base&$query" else "$base?$query"
        return executeAndParse(LastFmHttpRequest(url = url, method = "GET"))
    }

    private suspend fun executeSignedGet(
        apiBaseUrl: String,
        params: Map<String, String>,
        apiSecret: String
    ): JSONObject {
        val sig = LastFmSigner.computeSignature(params, apiSecret)
        val full = linkedMapOf<String, String>().apply {
            putAll(params)
            put("api_sig", sig)
            put("format", "json")
        }
        val query = encodeFormBody(full)
        val base = normalizeApiBaseUrl(apiBaseUrl)
        val url = if (base.contains("?")) "$base&$query" else "$base?$query"
        return executeAndParse(LastFmHttpRequest(url = url, method = "GET"))
    }

    private suspend fun executeSignedPost(
        apiBaseUrl: String,
        params: Map<String, String>,
        apiSecret: String
    ): JSONObject {
        val sig = LastFmSigner.computeSignature(params, apiSecret)
        val full = linkedMapOf<String, String>().apply {
            putAll(params)
            put("api_sig", sig)
            put("format", "json")
        }
        val formBody = encodeFormBody(full)
        val base = normalizeApiBaseUrl(apiBaseUrl)
        return executeAndParse(
            LastFmHttpRequest(
                url = base,
                method = "POST",
                formBody = formBody
            )
        )
    }

    private suspend fun executeAndParse(request: LastFmHttpRequest): JSONObject {
        val response = try {
            transport.execute(request)
        } catch (timeout: SocketTimeoutException) {
            throw LastFmApiException(
                errorCode = -2,
                apiMessage = timeout.message.orEmpty(),
                message = "Tiempo de espera agotado al conectar con Last.fm.",
                isRetryable = true
            )
        } catch (host: UnknownHostException) {
            throw LastFmApiException(
                errorCode = -3,
                apiMessage = host.message.orEmpty(),
                message = "Sin conexión o no se pudo resolver el servidor de Last.fm.",
                isRetryable = true
            )
        } catch (io: IOException) {
            throw LastFmApiException(
                errorCode = -4,
                apiMessage = io.message.orEmpty(),
                message = "Error de red al comunicarse con Last.fm.",
                isRetryable = true
            )
        }

        val json = runCatching { JSONObject(response.body) }.getOrNull()
        if (json != null && json.has("error")) {
            val code = json.optInt("error", -1)
            val apiMsg = json.optString("message", "Error $code")
            throw mapApiError(code, apiMsg)
        }

        if (response.statusCode !in 200..299 || json == null) {
            throw LastFmApiException(
                errorCode = response.statusCode,
                apiMessage = response.body.take(160),
                message = when {
                    response.statusCode == 429 -> "Límite de peticiones alcanzado en Last.fm; se reintentará luego."
                    response.statusCode >= 500 -> "El servidor de Last.fm respondió con error temporal (${response.statusCode})."
                    response.statusCode == 401 || response.statusCode == 403 ->
                        "Credenciales o sesión rechazadas por Last.fm (${response.statusCode})."
                    else -> "Respuesta inesperada del servidor Last.fm (HTTP ${response.statusCode})."
                },
                isRetryable = response.statusCode == 429 || response.statusCode >= 500
            )
        }

        return json
    }

    private fun mapApiError(code: Int, apiMessage: String): LastFmApiException = when (code) {
        9 -> LastFmApiException(
            errorCode = code,
            apiMessage = apiMessage,
            message = "La sesión de Last.fm caducó o fue revocada. Inicia sesión de nuevo.",
            isRetryable = false,
            requiresRelogin = true
        )
        4, 10 -> LastFmApiException(
            errorCode = code,
            apiMessage = apiMessage,
            message = "API Key de Last.fm no válida o deshabilitada.",
            isRetryable = false
        )
        13 -> LastFmApiException(
            errorCode = code,
            apiMessage = apiMessage,
            message = "Firma api_sig rechazada. Verifica tu Shared Secret.",
            isRetryable = false
        )
        14 -> LastFmApiException(
            errorCode = code,
            apiMessage = apiMessage,
            message = "El token aún no ha sido autorizado en el navegador.",
            isRetryable = false
        )
        15 -> LastFmApiException(
            errorCode = code,
            apiMessage = apiMessage,
            message = "El token expiró. Inicia el flujo de autorización nuevamente.",
            isRetryable = false
        )
        29 -> LastFmApiException(
            errorCode = code,
            apiMessage = apiMessage,
            message = "Límite de peticiones de Last.fm alcanzado; se reintentará automáticamente.",
            isRetryable = true
        )
        8, 11, 16 -> LastFmApiException(
            errorCode = code,
            apiMessage = apiMessage,
            message = "Servicio de Last.fm temporalmente ocupado ($code). Se reintentará más tarde.",
            isRetryable = true
        )
        else -> LastFmApiException(
            errorCode = code,
            apiMessage = apiMessage,
            message = "Error de Last.fm ($code): $apiMessage",
            isRetryable = false
        )
    }

    private fun normalizeApiBaseUrl(raw: String): String {
        val clean = raw.trim().ifEmpty { DEFAULT_LASTFM_API_URL }
        return if (clean.endsWith("/")) clean else "$clean/"
    }

    private fun encodeFormBody(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    private fun optJsonArray(parent: JSONObject?, key: String): JSONArray {
        if (parent == null || !parent.has(key)) return JSONArray()
        return when (val raw = parent.opt(key)) {
            null -> JSONArray()
            is JSONArray -> raw
            is JSONObject -> JSONArray().put(raw)
            else -> JSONArray()
        }
    }

    private fun extractBestImageUrl(arr: JSONArray?): String {
        if (arr == null || arr.length() == 0) return ""
        val preferredOrder = listOf("extralarge", "large", "medium", "small", "mega")
        preferredOrder.forEach { size ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("size").equals(size, ignoreCase = true)) {
                    val url = obj.optString("#text").trim()
                    if (url.isNotEmpty()) return url
                }
            }
        }
        for (i in arr.length() - 1 downTo 0) {
            val url = arr.optJSONObject(i)?.optString("#text").orEmpty().trim()
            if (url.isNotEmpty()) return url
        }
        return ""
    }

    companion object {
        const val MAX_SCROBBLE_BATCH_SIZE = 50
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 10_000

        fun defaultTransport(): LastFmHttpTransport = LastFmHttpTransport { request ->
            withContext(Dispatchers.IO) {
                val connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
                    requestMethod = request.method
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "Demuvys/${com.example.BuildConfig.VERSION_NAME} (https://musicfile.site/Demuvys/)")
                    if (request.method.equals("POST", ignoreCase = true)) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    }
                }
                try {
                    if (request.formBody != null && request.method.equals("POST", ignoreCase = true)) {
                        val bytes = request.formBody.toByteArray(Charsets.UTF_8)
                        connection.setFixedLengthStreamingMode(bytes.size)
                        connection.outputStream.use { os ->
                            os.write(bytes)
                            os.flush()
                        }
                    }
                    val statusCode = connection.responseCode
                    val stream = if (statusCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream ?: connection.inputStream
                    }
                    val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    LastFmHttpResponse(statusCode = statusCode, body = body)
                } finally {
                    connection.disconnect()
                }
            }
        }
    }
}
