package com.example.data.remote

import com.example.BuildConfig
import com.example.model.OnlineMatchCandidate
import com.example.model.OnlineRatingSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
import kotlin.math.abs

data class MusicBrainzHttpRequest(
    val url: String,
    val userAgent: String
)

data class MusicBrainzHttpResponse(
    val statusCode: Int,
    val body: String
)

fun interface MusicBrainzHttpTransport {
    suspend fun execute(request: MusicBrainzHttpRequest): MusicBrainzHttpResponse
}

class MusicBrainzApiException(
    val statusCode: Int,
    override val message: String
) : Exception(message)

data class MusicBrainzLookupResult(
    val mbid: String,
    val matchedLabel: String,
    val rating: Float?,
    val voteCount: Int,
    val tags: List<String>,
    val genres: List<String>,
    val ambiguous: Boolean,
    val candidates: List<OnlineMatchCandidate>
)

/**
 * Cliente oficial JSON v2 de MusicBrainz (`https://musicbrainz.org/ws/2/`).
 *
 * Cumple obligatoriamente:
 * - Cabecera User-Agent descriptiva (`MuZicBit/<versión> ( contacto )`)
 * - Cola estricta de 1 petición por segundo (Mutex + espaciado mínimo >= 1050 ms)
 * - Sin API key ni scraping
 */
class MusicBrainzApiClient(
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val minIntervalMs: Long = 1050L,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val delayProvider: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val transport: MusicBrainzHttpTransport = defaultTransport()
) {
    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs: Long = 0L

    suspend fun searchRecordings(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        limit: Int = 6
    ): List<OnlineMatchCandidate> {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty()) return emptyList()

        val parts = mutableListOf("recording:\"${escapeLucene(cleanTitle)}\"")
        if (cleanArtist.isNotEmpty() && !isUnknownArtist(cleanArtist)) {
            parts += "artist:\"${escapeLucene(cleanArtist)}\""
        }
        val query = parts.joinToString(" AND ")
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = "${baseUrl}recording?query=$encoded&fmt=json&limit=${limit.coerceIn(1, 15)}"
        val json = executeRateLimitedGet(url)
        val arr = json.optJSONArray("recordings") ?: JSONArray()
        return parseRecordingCandidates(arr, cleanTitle, cleanArtist, album, durationMs)
    }

    suspend fun searchReleaseGroups(
        album: String,
        artist: String,
        limit: Int = 6
    ): List<OnlineMatchCandidate> {
        val cleanAlbum = album.trim()
        val cleanArtist = artist.trim()
        if (cleanAlbum.isEmpty()) return emptyList()

        val parts = mutableListOf("releasegroup:\"${escapeLucene(cleanAlbum)}\"")
        if (cleanArtist.isNotEmpty() && !isUnknownArtist(cleanArtist)) {
            parts += "artist:\"${escapeLucene(cleanArtist)}\""
        }
        val query = parts.joinToString(" AND ")
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = "${baseUrl}release-group?query=$encoded&fmt=json&limit=${limit.coerceIn(1, 15)}"
        val json = executeRateLimitedGet(url)
        val arr = json.optJSONArray("release-groups") ?: JSONArray()
        return parseReleaseGroupCandidates(arr, cleanAlbum, cleanArtist)
    }

    suspend fun searchArtists(
        artist: String,
        limit: Int = 6
    ): List<OnlineMatchCandidate> {
        val cleanArtist = artist.trim()
        if (cleanArtist.isEmpty() || isUnknownArtist(cleanArtist)) return emptyList()

        val query = "artist:\"${escapeLucene(cleanArtist)}\""
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = "${baseUrl}artist?query=$encoded&fmt=json&limit=${limit.coerceIn(1, 15)}"
        val json = executeRateLimitedGet(url)
        val arr = json.optJSONArray("artists") ?: JSONArray()
        return parseArtistCandidates(arr, cleanArtist)
    }

    suspend fun fetchRecordingWithRatings(
        mbid: String,
        matchedLabelHint: String = "",
        ambiguous: Boolean = false,
        candidates: List<OnlineMatchCandidate> = emptyList()
    ): MusicBrainzLookupResult {
        val cleanId = mbid.trim()
        val url = "${baseUrl}recording/$cleanId?inc=ratings+tags+genres&fmt=json"
        val json = executeRateLimitedGet(url)
        val title = json.optString("title").trim()
        val label = matchedLabelHint.ifBlank { title.ifBlank { cleanId } }
        return parseRatedEntity(
            json = json,
            mbid = cleanId,
            matchedLabel = label,
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    suspend fun fetchReleaseGroupWithRatings(
        mbid: String,
        matchedLabelHint: String = "",
        ambiguous: Boolean = false,
        candidates: List<OnlineMatchCandidate> = emptyList()
    ): MusicBrainzLookupResult {
        val cleanId = mbid.trim()
        val url = "${baseUrl}release-group/$cleanId?inc=ratings+tags+genres&fmt=json"
        val json = executeRateLimitedGet(url)
        val title = json.optString("title").trim()
        val label = matchedLabelHint.ifBlank { title.ifBlank { cleanId } }
        return parseRatedEntity(
            json = json,
            mbid = cleanId,
            matchedLabel = label,
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    suspend fun fetchArtistWithRatings(
        mbid: String,
        matchedLabelHint: String = "",
        ambiguous: Boolean = false,
        candidates: List<OnlineMatchCandidate> = emptyList()
    ): MusicBrainzLookupResult {
        val cleanId = mbid.trim()
        val url = "${baseUrl}artist/$cleanId?inc=ratings+tags+genres&fmt=json"
        val json = executeRateLimitedGet(url)
        val name = json.optString("name").trim()
        val label = matchedLabelHint.ifBlank { name.ifBlank { cleanId } }
        return parseRatedEntity(
            json = json,
            mbid = cleanId,
            matchedLabel = label,
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    suspend fun resolveRecordingRatings(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        overrideMbId: String = ""
    ): MusicBrainzLookupResult? {
        if (overrideMbId.isNotBlank()) {
            return fetchRecordingWithRatings(overrideMbId)
        }
        val candidates = searchRecordings(title, artist, album, durationMs)
        val best = candidates.firstOrNull() ?: return null
        val ambiguous = isCandidateListAmbiguous(candidates)
        return fetchRecordingWithRatings(
            mbid = best.externalId,
            matchedLabelHint = buildCandidateLabel(best),
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    suspend fun resolveReleaseGroupRatings(
        album: String,
        artist: String,
        overrideMbId: String = ""
    ): MusicBrainzLookupResult? {
        if (overrideMbId.isNotBlank()) {
            return fetchReleaseGroupWithRatings(overrideMbId)
        }
        val candidates = searchReleaseGroups(album, artist)
        val best = candidates.firstOrNull() ?: return null
        val ambiguous = isCandidateListAmbiguous(candidates)
        return fetchReleaseGroupWithRatings(
            mbid = best.externalId,
            matchedLabelHint = buildCandidateLabel(best),
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    suspend fun resolveArtistRatings(
        artist: String,
        overrideMbId: String = ""
    ): MusicBrainzLookupResult? {
        if (overrideMbId.isNotBlank()) {
            return fetchArtistWithRatings(overrideMbId)
        }
        val candidates = searchArtists(artist)
        val best = candidates.firstOrNull() ?: return null
        val ambiguous = isCandidateListAmbiguous(candidates)
        return fetchArtistWithRatings(
            mbid = best.externalId,
            matchedLabelHint = buildCandidateLabel(best),
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    private suspend fun executeRateLimitedGet(url: String): JSONObject {
        val response = rateLimitMutex.withLock {
            val now = nowMsProvider()
            if (lastRequestAtMs > 0L) {
                val elapsed = now - lastRequestAtMs
                val remaining = minIntervalMs - elapsed
                if (remaining > 0L) {
                    delayProvider(remaining)
                }
            }
            lastRequestAtMs = nowMsProvider()
            transport.execute(
                MusicBrainzHttpRequest(
                    url = url,
                    userAgent = userAgent
                )
            )
        }

        if (response.statusCode == 503 || response.statusCode == 429) {
            throw MusicBrainzApiException(
                response.statusCode,
                "MusicBrainz limitó temporalmente las peticiones (${response.statusCode}). Intenta de nuevo en unos segundos."
            )
        }
        if (response.statusCode !in 200..299) {
            throw MusicBrainzApiException(
                response.statusCode,
                "MusicBrainz respondió con HTTP ${response.statusCode}."
            )
        }
        val json = runCatching { JSONObject(response.body) }.getOrNull()
            ?: throw MusicBrainzApiException(response.statusCode, "Respuesta JSON inválida de MusicBrainz.")
        if (json.has("error")) {
            throw MusicBrainzApiException(response.statusCode, json.optString("error", "Error de MusicBrainz"))
        }
        return json
    }

    private fun parseRatedEntity(
        json: JSONObject,
        mbid: String,
        matchedLabel: String,
        ambiguous: Boolean,
        candidates: List<OnlineMatchCandidate>
    ): MusicBrainzLookupResult {
        val ratingObj = json.optJSONObject("rating")
        val votes = ratingObj?.optInt("votes-count", 0) ?: 0
        val rawValue = if (ratingObj != null && !ratingObj.isNull("value")) {
            ratingObj.optDouble("value", -1.0).toFloat()
        } else {
            -1f
        }
        val validRating = if (votes > 0 && rawValue > 0f) rawValue.coerceIn(0f, 5f) else null
        val tags = parseNameList(json.optJSONArray("tags"))
        val genres = parseNameList(json.optJSONArray("genres"))
        return MusicBrainzLookupResult(
            mbid = mbid,
            matchedLabel = matchedLabel,
            rating = validRating,
            voteCount = votes.coerceAtLeast(0),
            tags = tags,
            genres = genres,
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    private fun parseNameList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val scored = mutableListOf<Pair<String, Int>>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            val count = obj.optInt("count", 1)
            if (name.isNotEmpty()) {
                scored += name to count
            }
        }
        return scored
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(10)
    }

    private fun parseRecordingCandidates(
        arr: JSONArray,
        targetTitle: String,
        targetArtist: String,
        targetAlbum: String,
        targetDurationMs: Long
    ): List<OnlineMatchCandidate> {
        val list = mutableListOf<OnlineMatchCandidate>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val title = obj.optString("title").trim()
            if (id.isEmpty() || title.isEmpty()) continue
            val artistCredit = extractArtistCredit(obj.optJSONArray("artist-credit"))
            val mbScore = (obj.optInt("score", 50).coerceIn(0, 100)) / 100f
            val lengthMs = obj.optLong("length", 0L).coerceAtLeast(0L)
            val releases = obj.optJSONArray("releases")
            val releaseTitle = releases?.optJSONObject(0)?.optString("title").orEmpty()
            val releaseDate = releases?.optJSONObject(0)?.optString("date").orEmpty()

            val titleSim = textSimilarity(targetTitle, title)
            val artistSim = if (targetArtist.isBlank() || isUnknownArtist(targetArtist)) 0.6f else textSimilarity(targetArtist, artistCredit)
            val albumSim = if (targetAlbum.isBlank() || releaseTitle.isBlank()) 0f else textSimilarity(targetAlbum, releaseTitle) * 0.1f
            val durationDiff = if (targetDurationMs > 0L && lengthMs > 0L) abs(targetDurationMs - lengthMs) else Long.MAX_VALUE
            val exactDuration = durationDiff <= 3_000L
            val durationBonus = when {
                durationDiff <= 3_000L -> 0.25f
                durationDiff <= 10_000L -> 0.10f
                else -> 0f
            }
            val combinedScore = (titleSim * 0.42f) + (artistSim * 0.28f) + (mbScore * 0.15f) + albumSim + durationBonus
            val subtitle = listOfNotNull(
                artistCredit.takeIf { it.isNotBlank() },
                releaseTitle.takeIf { it.isNotBlank() }
            ).joinToString(" • ")

            list += OnlineMatchCandidate(
                source = OnlineRatingSource.MUSICBRAINZ,
                externalId = id,
                title = title,
                subtitle = subtitle,
                durationMs = lengthMs,
                matchScore = combinedScore.coerceIn(0f, 1.25f),
                exactDurationMatch = exactDuration,
                releaseDate = releaseDate,
                extraInfo = if (lengthMs > 0L) "${lengthMs / 1000L}s" else ""
            )
        }
        return list.sortedByDescending { it.matchScore }.take(6)
    }

    private fun parseReleaseGroupCandidates(
        arr: JSONArray,
        targetAlbum: String,
        targetArtist: String
    ): List<OnlineMatchCandidate> {
        val list = mutableListOf<OnlineMatchCandidate>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val title = obj.optString("title").trim()
            if (id.isEmpty() || title.isEmpty()) continue
            val artistCredit = extractArtistCredit(obj.optJSONArray("artist-credit"))
            val mbScore = (obj.optInt("score", 50).coerceIn(0, 100)) / 100f
            val primaryType = obj.optString("primary-type").trim()
            val firstRelease = obj.optString("first-release-date").trim()
            val titleSim = textSimilarity(targetAlbum, title)
            val artistSim = if (targetArtist.isBlank() || isUnknownArtist(targetArtist)) 0.6f else textSimilarity(targetArtist, artistCredit)
            val typeBonus = if (primaryType.equals("Album", ignoreCase = true)) 0.08f else 0f
            val combinedScore = (titleSim * 0.50f) + (artistSim * 0.30f) + (mbScore * 0.15f) + typeBonus
            val subtitle = listOfNotNull(
                artistCredit.takeIf { it.isNotBlank() },
                primaryType.takeIf { it.isNotBlank() }
            ).joinToString(" • ")

            list += OnlineMatchCandidate(
                source = OnlineRatingSource.MUSICBRAINZ,
                externalId = id,
                title = title,
                subtitle = subtitle,
                matchScore = combinedScore.coerceIn(0f, 1.2f),
                releaseDate = firstRelease,
                extraInfo = primaryType
            )
        }
        return list.sortedByDescending { it.matchScore }.take(6)
    }

    private fun parseArtistCandidates(
        arr: JSONArray,
        targetArtist: String
    ): List<OnlineMatchCandidate> {
        val list = mutableListOf<OnlineMatchCandidate>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val name = obj.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val disambiguation = obj.optString("disambiguation").trim()
            val country = obj.optString("country").trim()
            val mbScore = (obj.optInt("score", 50).coerceIn(0, 100)) / 100f
            val nameSim = textSimilarity(targetArtist, name)
            val combinedScore = (nameSim * 0.72f) + (mbScore * 0.28f)
            val subtitle = listOfNotNull(
                disambiguation.takeIf { it.isNotBlank() },
                country.takeIf { it.isNotBlank() }
            ).joinToString(" • ")

            list += OnlineMatchCandidate(
                source = OnlineRatingSource.MUSICBRAINZ,
                externalId = id,
                title = name,
                subtitle = subtitle,
                matchScore = combinedScore.coerceIn(0f, 1.2f),
                extraInfo = disambiguation
            )
        }
        return list.sortedByDescending { it.matchScore }.take(6)
    }

    private fun extractArtistCredit(arr: JSONArray?): String {
        if (arr == null) return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val name = item.optString("name").ifBlank {
                item.optJSONObject("artist")?.optString("name").orEmpty()
            }
            sb.append(name)
            sb.append(item.optString("joinphrase"))
        }
        return sb.toString().trim()
    }

    private fun isCandidateListAmbiguous(candidates: List<OnlineMatchCandidate>): Boolean {
        if (candidates.isEmpty()) return false
        val first = candidates[0]
        if (first.matchScore < 0.72f) return true
        if (candidates.size >= 2) {
            val second = candidates[1]
            if (abs(first.matchScore - second.matchScore) < 0.08f && !first.exactDurationMatch) {
                return true
            }
        }
        return false
    }

    private fun buildCandidateLabel(candidate: OnlineMatchCandidate): String {
        val parts = mutableListOf(candidate.title)
        if (candidate.subtitle.isNotBlank()) parts += candidate.subtitle
        if (candidate.releaseDate.isNotBlank()) parts += candidate.releaseDate
        return parts.joinToString(" • ")
    }

    private fun escapeLucene(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").trim()

    private fun isUnknownArtist(artist: String): Boolean {
        val norm = artist.trim().lowercase(Locale.ROOT)
        return norm.isEmpty() || norm == "desconocido" || norm == "unknown" || norm == "<unknown>" || norm == "unknown artist"
    }

    private fun textSimilarity(a: String, b: String): Float {
        val na = normalizeForMatch(a)
        val nb = normalizeForMatch(b)
        if (na.isEmpty() || nb.isEmpty()) return 0f
        if (na == nb) return 1.0f
        if (na.contains(nb) || nb.contains(na)) return 0.85f
        val tokensA = na.split(' ').filter { it.isNotEmpty() }.toSet()
        val tokensB = nb.split(' ').filter { it.isNotEmpty() }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0f
        val intersection = tokensA.intersect(tokensB).size.toFloat()
        val union = tokensA.union(tokensB).size.toFloat()
        return (intersection / union).coerceIn(0f, 1f)
    }

    private fun normalizeForMatch(raw: String): String =
        raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("""[\(\[].*?[\)\]]"""), " ")
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    companion object {
        const val DEFAULT_BASE_URL = "https://musicbrainz.org/ws/2/"
        val DEFAULT_USER_AGENT: String
            get() = "MuZicBit/${BuildConfig.VERSION_NAME} (https://github.com/muzicbit/muzicbit)"

        fun defaultTransport(): MusicBrainzHttpTransport = MusicBrainzHttpTransport { request ->
            withContext(Dispatchers.IO) {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 9000
                        readTimeout = 12000
                        setRequestProperty("Accept", "application/json")
                        setRequestProperty("User-Agent", request.userAgent)
                    }
                    val statusCode = connection.responseCode
                    val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
                    val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    MusicBrainzHttpResponse(statusCode = statusCode, body = body)
                } catch (e: SocketTimeoutException) {
                    throw MusicBrainzApiException(-1, "Tiempo de espera agotado al consultar MusicBrainz.")
                } catch (e: UnknownHostException) {
                    throw MusicBrainzApiException(-1, "No se pudo resolver musicbrainz.org (sin conexión).")
                } catch (e: IOException) {
                    throw MusicBrainzApiException(-1, "Error de red con MusicBrainz: ${e.message ?: "conexión interrumpida"}")
                } finally {
                    connection?.disconnect()
                }
            }
        }
    }
}
