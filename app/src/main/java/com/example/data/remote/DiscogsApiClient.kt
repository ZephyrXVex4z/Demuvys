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

data class DiscogsHttpRequest(
    val url: String,
    val userAgent: String,
    val authorizationHeader: String
)

data class DiscogsHttpResponse(
    val statusCode: Int,
    val body: String
)

fun interface DiscogsHttpTransport {
    suspend fun execute(request: DiscogsHttpRequest): DiscogsHttpResponse
}

class DiscogsApiException(
    val statusCode: Int,
    override val message: String
) : Exception(message)

data class DiscogsLookupResult(
    val releaseId: String,
    val matchedLabel: String,
    val rating: Float?,
    val voteCount: Int,
    val ambiguous: Boolean,
    val candidates: List<OnlineMatchCandidate>
)

/**
 * Cliente oficial de Discogs API (`https://api.discogs.com/`) usando el token personal cifrado del usuario.
 *
 * Nunca incluye el token en logs ni en mensajes de excepción.
 */
class DiscogsApiClient(
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val minIntervalMs: Long = 1050L,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val delayProvider: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val transport: DiscogsHttpTransport = defaultTransport()
) {
    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs: Long = 0L

    suspend fun searchReleases(
        token: String,
        artist: String,
        titleOrAlbum: String,
        isAlbum: Boolean,
        customQuery: String = "",
        limit: Int = 6
    ): List<OnlineMatchCandidate> {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return emptyList()

        val queryParams = linkedMapOf<String, String>()
        queryParams["type"] = "release"
        queryParams["per_page"] = limit.coerceIn(1, 15).toString()

        if (customQuery.isNotBlank()) {
            queryParams["q"] = customQuery.trim()
        } else {
            val cleanArtist = artist.trim()
            val cleanTarget = titleOrAlbum.trim()
            if (cleanTarget.isEmpty() && cleanArtist.isEmpty()) return emptyList()
            if (cleanArtist.isNotEmpty() && !isUnknownArtist(cleanArtist)) {
                queryParams["artist"] = cleanArtist
            }
            if (isAlbum) {
                if (cleanTarget.isNotEmpty()) queryParams["release_title"] = cleanTarget
            } else {
                if (cleanTarget.isNotEmpty()) queryParams["track"] = cleanTarget
            }
        }

        val qs = queryParams.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, Charsets.UTF_8.name())}=${URLEncoder.encode(v, Charsets.UTF_8.name())}"
        }
        val json = executeRateLimitedGet("${baseUrl}database/search?$qs", cleanToken)
        val arr = json.optJSONArray("results") ?: JSONArray()
        return parseSearchCandidates(arr, artist, titleOrAlbum)
    }

    suspend fun fetchReleaseCommunityRating(
        token: String,
        releaseId: String,
        matchedLabelHint: String = "",
        ambiguous: Boolean = false,
        candidates: List<OnlineMatchCandidate> = emptyList()
    ): DiscogsLookupResult {
        val cleanToken = token.trim()
        val cleanId = releaseId.trim()
        val json = executeRateLimitedGet("${baseUrl}releases/$cleanId", cleanToken)
        val ratingObj = json.optJSONObject("community")?.optJSONObject("rating")
        val count = ratingObj?.optInt("count", 0) ?: 0
        val avg = if (ratingObj != null && !ratingObj.isNull("average")) {
            ratingObj.optDouble("average", -1.0).toFloat()
        } else {
            -1f
        }
        val validRating = if (count > 0 && avg > 0f) avg.coerceIn(0f, 5f) else null
        val releaseTitle = json.optString("title").trim()
        val artistSort = json.optString("artists_sort").trim()
        val year = json.optInt("year", 0)
        val computedLabel = listOfNotNull(
            releaseTitle.takeIf { it.isNotBlank() },
            artistSort.takeIf { it.isNotBlank() },
            year.takeIf { it > 0 }?.toString()
        ).joinToString(" • ")

        return DiscogsLookupResult(
            releaseId = cleanId,
            matchedLabel = matchedLabelHint.ifBlank { computedLabel.ifBlank { "Release #$cleanId" } },
            rating = validRating,
            voteCount = count.coerceAtLeast(0),
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    suspend fun resolveReleaseRating(
        token: String,
        artist: String,
        titleOrAlbum: String,
        isAlbum: Boolean,
        overrideReleaseId: String = ""
    ): DiscogsLookupResult? {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return null
        if (overrideReleaseId.isNotBlank()) {
            return fetchReleaseCommunityRating(cleanToken, overrideReleaseId)
        }
        val candidates = searchReleases(cleanToken, artist, titleOrAlbum, isAlbum)
        val best = candidates.firstOrNull() ?: return null
        val ambiguous = candidates.first().matchScore < 0.70f ||
            (candidates.size >= 2 && abs(candidates[0].matchScore - candidates[1].matchScore) < 0.08f)
        return fetchReleaseCommunityRating(
            token = cleanToken,
            releaseId = best.externalId,
            matchedLabelHint = buildCandidateLabel(best),
            ambiguous = ambiguous,
            candidates = candidates
        )
    }

    private suspend fun executeRateLimitedGet(url: String, token: String): JSONObject {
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
                DiscogsHttpRequest(
                    url = url,
                    userAgent = userAgent,
                    authorizationHeader = "Discogs token=$token"
                )
            )
        }

        if (response.statusCode == 401 || response.statusCode == 403) {
            throw DiscogsApiException(response.statusCode, "Token de Discogs inválido o sin permisos.")
        }
        if (response.statusCode == 429) {
            throw DiscogsApiException(429, "Límite de peticiones de Discogs alcanzado; espera un momento.")
        }
        if (response.statusCode == 404) {
            throw DiscogsApiException(404, "Lanzamiento no encontrado en Discogs.")
        }
        if (response.statusCode !in 200..299) {
            throw DiscogsApiException(response.statusCode, "Discogs respondió con HTTP ${response.statusCode}.")
        }
        return runCatching { JSONObject(response.body) }.getOrNull()
            ?: throw DiscogsApiException(response.statusCode, "Respuesta JSON inválida de Discogs.")
    }

    private fun parseSearchCandidates(
        arr: JSONArray,
        targetArtist: String,
        targetTitleOrAlbum: String
    ): List<OnlineMatchCandidate> {
        val list = mutableListOf<OnlineMatchCandidate>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val idLong = obj.optLong("id", 0L)
            val id = if (idLong > 0L) idLong.toString() else obj.optString("id").trim()
            val fullTitle = obj.optString("title").trim()
            if (id.isEmpty() || fullTitle.isEmpty()) continue
            val year = obj.optString("year").trim()
            val formatArr = obj.optJSONArray("format")
            val formatLabel = if (formatArr != null && formatArr.length() > 0) formatArr.optString(0) else ""
            val country = obj.optString("country").trim()

            val normFull = normalize(fullTitle)
            val normTarget = normalize(targetTitleOrAlbum)
            val normArtist = normalize(targetArtist)
            val titleMatch = when {
                normTarget.isEmpty() -> 0.5f
                normFull.contains(normTarget) -> 0.92f
                else -> tokenOverlap(normTarget, normFull)
            }
            val artistMatch = when {
                normArtist.isEmpty() || isUnknownArtist(targetArtist) -> 0.5f
                normFull.contains(normArtist) -> 0.90f
                else -> tokenOverlap(normArtist, normFull)
            }
            val score = (titleMatch * 0.60f) + (artistMatch * 0.40f)
            val subtitle = listOfNotNull(
                formatLabel.takeIf { it.isNotBlank() },
                country.takeIf { it.isNotBlank() },
                year.takeIf { it.isNotBlank() }
            ).joinToString(" • ")

            list += OnlineMatchCandidate(
                source = OnlineRatingSource.DISCOGS,
                externalId = id,
                title = fullTitle,
                subtitle = subtitle,
                matchScore = score.coerceIn(0f, 1.0f),
                releaseDate = year,
                extraInfo = formatLabel
            )
        }
        return list.sortedByDescending { it.matchScore }.take(6)
    }

    private fun buildCandidateLabel(candidate: OnlineMatchCandidate): String {
        val parts = mutableListOf(candidate.title)
        if (candidate.subtitle.isNotBlank()) parts += candidate.subtitle
        return parts.joinToString(" • ")
    }

    private fun isUnknownArtist(artist: String): Boolean {
        val norm = artist.trim().lowercase(Locale.ROOT)
        return norm.isEmpty() || norm == "desconocido" || norm == "unknown" || norm == "<unknown>"
    }

    private fun normalize(raw: String): String =
        raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun tokenOverlap(a: String, b: String): Float {
        val ta = a.split(' ').filter { it.isNotEmpty() }.toSet()
        val tb = b.split(' ').filter { it.isNotEmpty() }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0f
        return (ta.intersect(tb).size.toFloat() / ta.size.toFloat()).coerceIn(0f, 1f)
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.discogs.com/"
        val DEFAULT_USER_AGENT: String
            get() = "MuZicBit/${BuildConfig.VERSION_NAME} +https://github.com/muzicbit/muzicbit"

        fun defaultTransport(): DiscogsHttpTransport = DiscogsHttpTransport { request ->
            withContext(Dispatchers.IO) {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 9000
                        readTimeout = 12000
                        setRequestProperty("Accept", "application/json")
                        setRequestProperty("User-Agent", request.userAgent)
                        setRequestProperty("Authorization", request.authorizationHeader)
                    }
                    val statusCode = connection.responseCode
                    val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
                    val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    DiscogsHttpResponse(statusCode = statusCode, body = body)
                } catch (e: SocketTimeoutException) {
                    throw DiscogsApiException(-1, "Tiempo de espera agotado al consultar Discogs.")
                } catch (e: UnknownHostException) {
                    throw DiscogsApiException(-1, "No se pudo resolver api.discogs.com (sin conexión).")
                } catch (e: IOException) {
                    throw DiscogsApiException(-1, "Error de red con Discogs: ${e.message ?: "conexión interrumpida"}")
                } finally {
                    connection?.disconnect()
                }
            }
        }
    }
}
