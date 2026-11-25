package com.example.data.repository

import android.content.Context
import com.example.data.db.SavedLyricsDao
import com.example.data.db.SavedLyricsEntity
import com.example.data.db.SongDao
import com.example.data.preferences.SettingsRepository
import com.example.model.LrcParser
import com.example.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

data class LrclibLyricsCandidate(
    val id: Long,
    val trackName: String,
    val artistName: String,
    val albumName: String,
    val durationSeconds: Int,
    val instrumental: Boolean,
    val syncedLyrics: String?,
    val plainLyrics: String?
) {
    val bestRawText: String
        get() = syncedLyrics?.takeIf { it.isNotBlank() } ?: plainLyrics.orEmpty()

    val isSynced: Boolean
        get() = !syncedLyrics.isNullOrBlank()

    val hasWordTiming: Boolean
        get() = isSynced && LrcParser.parse(bestRawText, sourceLabel = "lrclib").hasEnhancedTiming

    val hasTranslation: Boolean
        get() = isSynced && LrcParser.parse(bestRawText, sourceLabel = "lrclib").hasBilingualLines
}

data class BulkLyricsProgress(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val downloaded: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val currentTitle: String = "",
    val statusMessage: String = "",
    val finished: Boolean = false
)

class OnlineLyricsDisabledException :
    IllegalStateException("La búsqueda de letras en internet está desactivada en Ajustes.")

/**
 * Cliente opcional y ligero para LRCLIB (`https://lrclib.net/api`).
 * Respeta estrictamente [UserSettings.onlineLyricsSearchEnabled] (desactivado por defecto):
 * si está apagado, no realiza ninguna conexión de red.
 */
class OnlineLyricsRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val savedLyricsDao: SavedLyricsDao,
    private val songDao: SongDao? = null,
    private val httpFetcher: suspend (String) -> Pair<Int, String> = { urlStr -> defaultHttpGet(urlStr) }
) {
    private val _bulkProgress = MutableStateFlow(BulkLyricsProgress())
    val bulkProgress: StateFlow<BulkLyricsProgress> = _bulkProgress.asStateFlow()

    private var bulkJob: Job? = null

    suspend fun isOnlineSearchEnabled(): Boolean =
        settingsRepository.getCurrentSettings().onlineLyricsSearchEnabled

    /**
     * Busca la mejor coincidencia en LRCLIB para una pista si el ajuste opcional está activo.
     * Si está desactivado, retorna null de inmediato sin abrir conexiones.
     */
    suspend fun fetchBestForSong(song: Song): LrclibLyricsCandidate? = withContext(Dispatchers.IO) {
        if (!isOnlineSearchEnabled()) return@withContext null

        val durationSec = (song.durationMs / 1000.0).roundToInt().coerceAtLeast(1)
        val exactUrl = buildString {
            append("$BASE_URL/get?track_name=").append(encode(song.title))
            append("&artist_name=").append(encode(song.artist))
            if (song.album.isNotBlank() && !song.album.equals("Álbum desconocido", ignoreCase = true)) {
                append("&album_name=").append(encode(song.album))
            }
            if (song.durationMs > 0L) {
                append("&duration=").append(durationSec)
            }
        }

        val exactCandidate = runCatching {
            val (code, body) = httpFetcher(exactUrl)
            if (code == 200 && body.isNotBlank()) {
                parseLrclibObject(JSONObject(body))
            } else null
        }.getOrNull()

        if (exactCandidate != null && exactCandidate.bestRawText.isNotBlank()) {
            return@withContext exactCandidate
        }

        // Respaldo mediante /api/search priorizando letras sincronizadas
        val candidates = runCatching {
            searchCandidatesInternal(song.title, song.artist, song.album)
        }.getOrNull().orEmpty()

        pickBestCandidate(candidates, durationSec)
    }

    /**
     * Búsqueda manual interactiva de letras en LRCLIB.
     * Lanza [OnlineLyricsDisabledException] si el usuario no ha activado "Buscar letras en internet".
     */
    suspend fun searchCandidates(
        title: String,
        artist: String,
        album: String = ""
    ): List<LrclibLyricsCandidate> = withContext(Dispatchers.IO) {
        if (!isOnlineSearchEnabled()) {
            throw OnlineLyricsDisabledException()
        }
        searchCandidatesInternal(title, artist, album)
    }

    private suspend fun searchCandidatesInternal(
        title: String,
        artist: String,
        album: String
    ): List<LrclibLyricsCandidate> {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        val cleanAlbum = album.trim()
        if (cleanTitle.isEmpty() && cleanArtist.isEmpty()) return emptyList()

        val url = buildString {
            append("$BASE_URL/search?")
            if (cleanTitle.isNotEmpty() && cleanArtist.isNotEmpty()) {
                append("track_name=").append(encode(cleanTitle))
                append("&artist_name=").append(encode(cleanArtist))
                if (cleanAlbum.isNotEmpty() && !cleanAlbum.equals("Álbum desconocido", ignoreCase = true)) {
                    append("&album_name=").append(encode(cleanAlbum))
                }
            } else {
                append("q=").append(encode("$cleanArtist $cleanTitle".trim()))
            }
        }

        val (code, body) = httpFetcher(url)
        if (code !in 200..299) {
            throw IOException("LRCLIB respondió con código HTTP $code")
        }
        return parseLrclibArray(body)
            .filter { !it.instrumental && it.bestRawText.isNotBlank() }
            .sortedWith(
                compareByDescending<LrclibLyricsCandidate> { it.isSynced }
                    .thenByDescending { it.hasWordTiming }
            )
    }

    suspend fun applyCandidateToSong(song: Song, candidate: LrclibLyricsCandidate): SavedLyricsEntity =
        withContext(Dispatchers.IO) {
            val raw = candidate.bestRawText
            val parsed = LrcParser.parseOrPlain(raw, sourceLabel = "lrclib")
            val entity = SavedLyricsEntity(
                songUri = song.uri,
                title = song.title.ifBlank { candidate.trackName },
                artist = song.artist.ifBlank { candidate.artistName },
                album = song.album.ifBlank { candidate.albumName },
                durationMs = song.durationMs,
                rawLrc = raw,
                source = "lrclib",
                isSynced = candidate.isSynced && !parsed.isPlainOnly,
                hasWordTiming = parsed.hasEnhancedTiming,
                hasTranslation = parsed.hasBilingualLines,
                updatedAt = System.currentTimeMillis()
            )
            savedLyricsDao.upsert(entity)
            entity
        }

    fun startBulkDownload(songs: List<Song>, externalScope: CoroutineScope) {
        if (bulkJob?.isActive == true) return
        bulkJob = externalScope.launch(Dispatchers.IO) {
            if (!isOnlineSearchEnabled()) {
                _bulkProgress.value = BulkLyricsProgress(
                    isRunning = false,
                    total = songs.size,
                    statusMessage = "Activa primero 'Buscar letras en internet' en Ajustes.",
                    finished = true
                )
                return@launch
            }

            if (songs.isEmpty()) {
                _bulkProgress.value = BulkLyricsProgress(
                    isRunning = false,
                    statusMessage = "No hay canciones en la biblioteca para descargar letras.",
                    finished = true
                )
                return@launch
            }

            var processed = 0
            var downloaded = 0
            var skipped = 0
            var failed = 0
            var consecutiveNetworkErrors = 0

            _bulkProgress.value = BulkLyricsProgress(
                isRunning = true,
                total = songs.size,
                statusMessage = "Preparando descarga masiva desde LRCLIB..."
            )

            try {
                for (song in songs) {
                    if (!isActive || !isOnlineSearchEnabled()) break

                    val alreadyLocal = !song.lrcUri.isNullOrBlank()
                    val alreadySaved = savedLyricsDao.getBySongUri(song.uri) != null
                    if (alreadyLocal || alreadySaved) {
                        processed++
                        skipped++
                        _bulkProgress.value = BulkLyricsProgress(
                            isRunning = true,
                            processed = processed,
                            total = songs.size,
                            downloaded = downloaded,
                            skipped = skipped,
                            failed = failed,
                            currentTitle = song.title,
                            statusMessage = "Omitida (ya tiene letra): ${song.title}"
                        )
                        continue
                    }

                    _bulkProgress.value = _bulkProgress.value.copy(
                        currentTitle = "${song.artist} — ${song.title}",
                        statusMessage = "Buscando: ${song.title}..."
                    )

                    try {
                        val candidate = fetchBestForSong(song)
                        if (candidate != null && candidate.bestRawText.isNotBlank()) {
                            applyCandidateToSong(song, candidate)
                            downloaded++
                            consecutiveNetworkErrors = 0
                        } else {
                            failed++
                            consecutiveNetworkErrors = 0
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: IOException) {
                        failed++
                        consecutiveNetworkErrors++
                        if (consecutiveNetworkErrors >= 3) {
                            processed++
                            _bulkProgress.value = BulkLyricsProgress(
                                isRunning = false,
                                processed = processed,
                                total = songs.size,
                                downloaded = downloaded,
                                skipped = skipped,
                                failed = failed,
                                currentTitle = song.title,
                                statusMessage = "Sin conexión a internet o LRCLIB inaccesible. Descarga detenida.",
                                finished = true
                            )
                            return@launch
                        }
                    } catch (_: Exception) {
                        failed++
                    }

                    processed++
                    _bulkProgress.value = BulkLyricsProgress(
                        isRunning = true,
                        processed = processed,
                        total = songs.size,
                        downloaded = downloaded,
                        skipped = skipped,
                        failed = failed,
                        currentTitle = song.title,
                        statusMessage = "Procesadas $processed/${songs.size} • $downloaded guardadas"
                    )

                    delay(350L)
                }

                _bulkProgress.value = BulkLyricsProgress(
                    isRunning = false,
                    processed = processed,
                    total = songs.size,
                    downloaded = downloaded,
                    skipped = skipped,
                    failed = failed,
                    statusMessage = "Completado: $downloaded descargadas, $skipped omitidas, $failed sin resultado.",
                    finished = true
                )
            } catch (_: CancellationException) {
                _bulkProgress.value = BulkLyricsProgress(
                    isRunning = false,
                    processed = processed,
                    total = songs.size,
                    downloaded = downloaded,
                    skipped = skipped,
                    failed = failed,
                    statusMessage = "Descarga masiva cancelada ($downloaded guardadas).",
                    finished = true
                )
            }
        }
    }

    fun cancelBulkDownload() {
        bulkJob?.cancel()
        bulkJob = null
    }

    companion object {
        private const val BASE_URL = "https://lrclib.net/api"

        private fun encode(value: String): String =
            URLEncoder.encode(value.trim(), "UTF-8")

        fun pickBestCandidate(
            candidates: List<LrclibLyricsCandidate>,
            targetDurationSec: Int
        ): LrclibLyricsCandidate? {
            if (candidates.isEmpty()) return null
            return candidates
                .filter { !it.instrumental && it.bestRawText.isNotBlank() }
                .minWithOrNull(
                    compareByDescending<LrclibLyricsCandidate> { it.isSynced }
                        .thenByDescending { it.hasWordTiming }
                        .thenBy { kotlin.math.abs(it.durationSeconds - targetDurationSec) }
                )
        }

        fun parseLrclibObject(obj: JSONObject): LrclibLyricsCandidate? {
            val id = obj.optLong("id", 0L)
            val trackName = obj.optString("trackName", obj.optString("name", "")).trim()
            val artistName = obj.optString("artistName", "").trim()
            val albumName = obj.optString("albumName", "").trim()
            val duration = obj.optDouble("duration", 0.0).roundToInt()
            val instrumental = obj.optBoolean("instrumental", false)
            val synced = obj.optString("syncedLyrics", "").takeIf {
                it.isNotBlank() && !it.equals("null", ignoreCase = true)
            }
            val plain = obj.optString("plainLyrics", "").takeIf {
                it.isNotBlank() && !it.equals("null", ignoreCase = true)
            }
            if (trackName.isEmpty() && synced == null && plain == null) return null
            return LrclibLyricsCandidate(
                id = id,
                trackName = trackName,
                artistName = artistName,
                albumName = albumName,
                durationSeconds = duration,
                instrumental = instrumental,
                syncedLyrics = synced,
                plainLyrics = plain
            )
        }

        fun parseLrclibArray(rawJson: String): List<LrclibLyricsCandidate> {
            val result = mutableListOf<LrclibLyricsCandidate>()
            runCatching {
                val arr = JSONArray(rawJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseLrclibObject(obj)?.let { result += it }
                }
            }
            return result
        }

        private fun defaultHttpGet(urlStr: String): Pair<Int, String> {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("User-Agent", "MuZicBit/1.5 (Android; Open Source)")
                setRequestProperty("Accept", "application/json")
            }
            return try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                code to body
            } finally {
                conn.disconnect()
            }
        }
    }
}
