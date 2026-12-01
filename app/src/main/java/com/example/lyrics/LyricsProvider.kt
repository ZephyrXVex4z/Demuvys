package com.example.lyrics

import com.example.model.LrcParser
import com.example.model.LyricsQualityType
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Consulta normalizada enviada a los proveedores de letras.
 */
data class LyricsSearchQuery(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val freeTextQuery: String? = null
) {
    val targetDurationSec: Int
        get() = if (durationMs > 0L) (durationMs / 1000L).toInt() else 0
}

/**
 * Resultado unificado devuelto por cualquier [LyricsProvider].
 */
data class LyricsProviderResult(
    val providerId: String,
    val providerName: String,
    val remoteId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Double,
    val instrumental: Boolean,
    val syncedLyrics: String,
    val plainLyrics: String,
    val ttmlLyrics: String = "",
    val qualityType: LyricsQualityType = detectQuality(syncedLyrics, plainLyrics, ttmlLyrics)
) {
    val isSynced: Boolean
        get() = qualityType == LyricsQualityType.WORD_BY_WORD || qualityType == LyricsQualityType.LINE_BY_LINE

    val hasWordTiming: Boolean
        get() = qualityType == LyricsQualityType.WORD_BY_WORD

    /**
     * Contenido crudo preferido según calidad disponible (TTML > sincronizada > plano).
     */
    fun bestRawContent(): String = when {
        ttmlLyrics.isNotBlank() && LrcParser.detectQualityType(ttmlLyrics).rank >= LrcParser.detectQualityType(syncedLyrics).rank -> ttmlLyrics
        syncedLyrics.isNotBlank() -> syncedLyrics
        ttmlLyrics.isNotBlank() -> ttmlLyrics
        else -> plainLyrics
    }

    /**
     * Extracto legible sin etiquetas temporales para la vista previa de resultados manuales.
     */
    fun previewSnippet(maxLines: Int = 3): String {
        val raw = bestRawContent()
        if (raw.isBlank()) return ""
        val doc = LrcParser.parseOrPlain(raw, sourceLabel = providerId)
        if (!doc.isEmpty) {
            return doc.lines.asSequence()
                .map { it.text.trim() }
                .filter { it.isNotEmpty() && it != "♪" }
                .take(maxLines)
                .joinToString(" / ")
        }
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(maxLines)
            .joinToString(" / ")
    }

    companion object {
        fun detectQuality(
            syncedLyrics: String,
            plainLyrics: String,
            ttmlLyrics: String = ""
        ): LyricsQualityType {
            val ttmlQ = LrcParser.detectQualityType(ttmlLyrics)
            val syncQ = LrcParser.detectQualityType(syncedLyrics)
            val plainQ = if (plainLyrics.isNotBlank()) LyricsQualityType.PLAIN_TEXT else LyricsQualityType.NONE
            return listOf(ttmlQ, syncQ, plainQ).maxBy { it.rank }
        }
    }
}

/**
 * Interfaz extensible para proveedores legítimos de letras (APIs públicas/oficiales abiertas).
 * Nuevos proveedores pueden registrarse en `OnlineLyricsRepository` sin cambiar la UI ni el ranking.
 */
interface LyricsProvider {
    val id: String
    val displayName: String
    val priority: Int get() = 0
    val description: String get() = ""
    val supportedFormatsLabel: String get() = "Línea (.lrc), Texto"
    val isBuiltInOfficial: Boolean get() = true

    suspend fun getBestMatch(query: LyricsSearchQuery): LyricsProviderResult?

    suspend fun search(query: LyricsSearchQuery): List<LyricsProviderResult>
}

/**
 * Proveedor por defecto usando la API pública de LRCLIB (respetando opt-in explícito y rate limiting del repositorio).
 */
class LrclibLyricsProvider(
    private val baseUrl: String = "https://lrclib.net",
    private val httpFetcher: suspend (String) -> Pair<Int, String>
) : LyricsProvider {
    override val id: String = PROVIDER_ID
    override val displayName: String = PROVIDER_NAME
    override val priority: Int = 100
    override val description: String =
        "Base de datos comunitaria abierta y gratuita. Activable opcionalmente sin telemetría."
    override val supportedFormatsLabel: String = "Palabra (LRC mejorado), Línea (.lrc), Texto"
    override val isBuiltInOfficial: Boolean = true

    override suspend fun getBestMatch(query: LyricsSearchQuery): LyricsProviderResult? {
        val exact = fetchExact(query)
        val searchCandidates = if (exact == null || exact.qualityType != LyricsQualityType.WORD_BY_WORD) {
            runCatching { search(query) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val combined = buildList {
            if (exact != null) add(exact)
            addAll(searchCandidates)
        }.distinctBy { "${it.providerId}:${it.remoteId}:${it.title}:${it.syncedLyrics.hashCode()}" }

        return LyricsCandidateRanker.pickBest(combined, query, providerPriorityMap = mapOf(id to priority))
    }

    override suspend fun search(query: LyricsSearchQuery): List<LyricsProviderResult> {
        val params = mutableListOf<String>()
        if (!query.freeTextQuery.isNullOrBlank()) {
            params += "q=${encode(query.freeTextQuery)}"
        } else {
            if (query.title.isNotBlank()) params += "track_name=${encode(query.title)}"
            if (query.artist.isNotBlank()) params += "artist_name=${encode(query.artist)}"
            if (query.album.isNotBlank()) params += "album_name=${encode(query.album)}"
        }
        if (params.isEmpty()) return emptyList()

        val url = "$baseUrl/api/search?${params.joinToString("&")}"
        val (code, body) = httpFetcher(url)
        if (code != 200 || body.isBlank()) return emptyList()
        return parseLrclibArray(body)
    }

    private suspend fun fetchExact(query: LyricsSearchQuery): LyricsProviderResult? {
        if (query.title.isBlank() || query.artist.isBlank()) return null
        val url = buildString {
            append("$baseUrl/api/get?")
            append("track_name=").append(encode(query.title))
            append("&artist_name=").append(encode(query.artist))
            if (query.album.isNotBlank()) append("&album_name=").append(encode(query.album))
            if (query.targetDurationSec > 0) append("&duration=").append(query.targetDurationSec)
        }
        val (code, body) = httpFetcher(url)
        if (code != 200 || body.isBlank()) return null
        return parseSingleRecord(JSONObject(body))
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8")

    companion object {
        const val PROVIDER_ID = "lrclib"
        const val PROVIDER_NAME = "LRCLIB"

        fun parseLrclibArray(rawJson: String): List<LyricsProviderResult> {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("[")) return emptyList()
            val arr = JSONArray(trimmed)
            val results = mutableListOf<LyricsProviderResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseSingleRecord(obj)?.let { results += it }
            }
            return results
        }

        fun parseSingleRecord(obj: JSONObject): LyricsProviderResult? {
            val id = obj.optLong("id", 0L)
            val title = obj.optString("trackName", obj.optString("name", "")).trim()
            val artist = obj.optString("artistName", "").trim()
            val album = obj.optString("albumName", "").trim()
            val duration = obj.optDouble("duration", 0.0)
            val instrumental = obj.optBoolean("instrumental", false)
            val synced = obj.optString("syncedLyrics", "").takeUnless { it == "null" }.orEmpty()
            val plain = obj.optString("plainLyrics", "").takeUnless { it == "null" }.orEmpty()
            val ttml = obj.optString("ttmlLyrics", "").takeUnless { it == "null" }.orEmpty()
            if (synced.isBlank() && plain.isBlank() && ttml.isBlank()) return null

            val resolvedTtml = if (ttml.isNotBlank()) {
                ttml
            } else if (LrcParser.looksLikeTtml(synced)) {
                synced
            } else {
                ""
            }
            val resolvedSynced = if (resolvedTtml.isNotBlank() && synced == resolvedTtml) "" else synced
            return LyricsProviderResult(
                providerId = PROVIDER_ID,
                providerName = PROVIDER_NAME,
                remoteId = id,
                title = title,
                artist = artist,
                album = album,
                durationSec = duration,
                instrumental = instrumental,
                syncedLyrics = resolvedSynced,
                plainLyrics = plain,
                ttmlLyrics = resolvedTtml
            )
        }
    }
}

/**
 * Clasificador y ordenador determinista de candidatos de letras.
 * Prioridad estricta:
 * 1) Calidad de sincronización: WORD_BY_WORD > LINE_BY_LINE > PLAIN_TEXT > NONE
 * 2) Cercanía de duración (primero dentro de ±3 s, luego menor diferencia absoluta)
 * 3) Coincidencia de título, artista y álbum
 * 4) Prioridad del proveedor
 */
object LyricsCandidateRanker {
    const val DURATION_TOLERANCE_SEC = 3.0

    data class RankedScore(
        val qualityRank: Int,
        val nonInstrumentalMatch: Boolean,
        val withinDurationTolerance: Boolean,
        val durationDeltaSec: Double,
        val metadataScore: Double,
        val providerPriority: Int
    ) : Comparable<RankedScore> {
        override fun compareTo(other: RankedScore): Int {
            // Queremos orden descendente en rankAll; compareTo retorna >0 cuando THIS es MEJOR que OTHER
            if (nonInstrumentalMatch != other.nonInstrumentalMatch) {
                return if (nonInstrumentalMatch) 1 else -1
            }
            if (qualityRank != other.qualityRank) {
                return qualityRank.compareTo(other.qualityRank)
            }
            if (withinDurationTolerance != other.withinDurationTolerance) {
                return if (withinDurationTolerance) 1 else -1
            }
            val deltaDiff = other.durationDeltaSec.compareTo(durationDeltaSec)
            if (abs(durationDeltaSec - other.durationDeltaSec) > 0.25) {
                return deltaDiff
            }
            if (abs(metadataScore - other.metadataScore) > 0.001) {
                return metadataScore.compareTo(other.metadataScore)
            }
            return providerPriority.compareTo(other.providerPriority)
        }
    }

    fun rankAll(
        candidates: List<LyricsProviderResult>,
        query: LyricsSearchQuery,
        providerPriorityMap: Map<String, Int> = emptyMap()
    ): List<LyricsProviderResult> {
        if (candidates.isEmpty()) return emptyList()
        return candidates.sortedWith { a, b ->
            val sa = scoreCandidate(a, query, providerPriorityMap[a.providerId] ?: 0)
            val sb = scoreCandidate(b, query, providerPriorityMap[b.providerId] ?: 0)
            sb.compareTo(sa)
        }
    }

    fun pickBest(
        candidates: List<LyricsProviderResult>,
        query: LyricsSearchQuery,
        providerPriorityMap: Map<String, Int> = emptyMap()
    ): LyricsProviderResult? = rankAll(candidates, query, providerPriorityMap).firstOrNull()

    fun scoreCandidate(
        candidate: LyricsProviderResult,
        query: LyricsSearchQuery,
        providerPriority: Int = 0
    ): RankedScore {
        val targetDurationSec = query.targetDurationSec.toDouble()
        val hasTargetDuration = targetDurationSec > 0.0 && candidate.durationSec > 0.0
        val deltaSec = if (hasTargetDuration) {
            abs(candidate.durationSec - targetDurationSec)
        } else {
            999.0
        }
        val withinTol = if (hasTargetDuration) {
            deltaSec <= DURATION_TOLERANCE_SEC
        } else {
            true
        }

        val queryWantsInstrumental = query.title.contains("instrumental", ignoreCase = true)
        val nonInstrumentalMatch = if (queryWantsInstrumental) true else !candidate.instrumental

        val titleSim = textSimilarity(query.title.ifBlank { query.freeTextQuery.orEmpty() }, candidate.title)
        val artistSim = if (query.artist.isBlank()) 0.5 else textSimilarity(query.artist, candidate.artist)
        val albumSim = if (query.album.isBlank() || candidate.album.isBlank()) 0.0 else textSimilarity(query.album, candidate.album)
        val metaScore = titleSim * 0.52 + artistSim * 0.36 + albumSim * 0.12

        return RankedScore(
            qualityRank = candidate.qualityType.rank,
            nonInstrumentalMatch = nonInstrumentalMatch,
            withinDurationTolerance = withinTol,
            durationDeltaSec = deltaSec,
            metadataScore = metaScore,
            providerPriority = providerPriority
        )
    }

    fun textSimilarity(expectedRaw: String, actualRaw: String): Double {
        val a = normalizeText(expectedRaw)
        val b = normalizeText(actualRaw)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (b.contains(a) || a.contains(b)) return 0.85
        val tokensA = a.split(' ').filter { it.isNotBlank() }.toSet()
        val tokensB = b.split(' ').filter { it.isNotBlank() }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val overlap = tokensA.intersect(tokensB).size.toDouble()
        val union = tokensA.union(tokensB).size.toDouble()
        return (overlap / union).coerceIn(0.0, 0.8)
    }

    private fun normalizeText(input: String): String =
        input.lowercase()
            .replace(Regex("""\([^)]*\)|\[[^]]*]"""), " ")
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
