// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ai

import com.example.model.AiCatalogAlbum
import com.example.model.AiCatalogArtist
import com.example.model.AiCatalogIndex
import com.example.model.AiCatalogSong
import com.example.model.RatingKeyHelper
import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

sealed interface FuzzyMatchResult<out T> {
    data class Found<T>(val item: T, val score: Double) : FuzzyMatchResult<T>
    data class Ambiguous<T>(val candidates: List<T>, val topScore: Double) : FuzzyMatchResult<T>
    data class NotFound<T>(val closest: List<T> = emptyList()) : FuzzyMatchResult<T>
}

data class ScoredCandidate<T>(
    val item: T,
    val score: Double,
    val exactNormalized: Boolean,
    val primaryLabel: String
)

/**
 * Emparejador tolerante de artistas, álbumes y canciones sin LLM:
 * - Reutiliza RatingKeyHelper.normalizePart y Normalizer.NFD para acentos y espacios.
 * - Quita etiquetas de edición (Remastered, Deluxe, Anniversary, Live, Explicit, feat./ft.).
 * - Colapsa puntuación para equivalencias como AC/DC <-> ACDC.
 * - Devuelve Ambiguous si hay dos o más candidatos prácticamente empatados.
 */
object LibraryFuzzyMatcher {

    private val diacriticsRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val parenEditionRegex = Regex(
        """\s*[\(\[]\s*(?:\d{4}\s*)?(?:remaster(?:ed)?|deluxe|anniversary|expanded|special|collector(?:'s)?|bonus|explicit|clean|live|mono|stereo|edition|version|reissue|\d+(?:st|nd|rd|th)\s+anniversary)[^\)\]]*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val dashEditionRegex = Regex(
        """\s*[-–—]\s*(?:\d{4}\s*)?(?:remaster(?:ed)?|deluxe(?:\s+edition)?|anniversary(?:\s+edition)?|live(?:\s+version)?|mono|stereo)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val featRegex = Regex(
        """\s*(?:[\(\[]\s*)?(?:feat\.?|ft\.?|featuring)\s+[^\)\]]*(?:[\)\]])?""",
        RegexOption.IGNORE_CASE
    )
    private val nonAlphaNumSpacesRegex = Regex("[^\\p{L}\\p{Nd}\\s]+")
    private val multiSpaceRegex = Regex("\\s+")
    private val nonAlphaNumCompactRegex = Regex("[^\\p{L}\\p{Nd}]+")

    fun normalizeForSearch(raw: String, stripLeadingThe: Boolean = false): String {
        if (raw.isBlank()) return ""
        val base = RatingKeyHelper.normalizePart(raw)
        val nfd = Normalizer.normalize(base, Normalizer.Form.NFD)
        var text = diacriticsRegex.replace(nfd, "")
        text = featRegex.replace(text, " ")
        var prev: String
        do {
            prev = text
            text = parenEditionRegex.replace(text, " ")
            text = dashEditionRegex.replace(text, "")
        } while (text != prev)
        text = nonAlphaNumSpacesRegex.replace(text, " ")
        text = multiSpaceRegex.replace(text, " ").trim()
        if (stripLeadingThe && text.startsWith("the ") && text.length > 4) {
            text = text.removePrefix("the ").trim()
        }
        return text
    }

    fun compactKey(raw: String): String {
        val norm = normalizeForSearch(raw, stripLeadingThe = false)
        return nonAlphaNumCompactRegex.replace(norm, "")
    }

    fun stripEditionsOnly(raw: String): String {
        if (raw.isBlank()) return ""
        var text = RatingKeyHelper.normalizePart(raw)
        var prev: String
        do {
            prev = text
            text = parenEditionRegex.replace(text, " ")
            text = dashEditionRegex.replace(text, "")
        } while (text != prev)
        return multiSpaceRegex.replace(text, " ").trim()
    }

    fun similarityScore(queryRaw: String, candidateRaw: String): Double {
        if (queryRaw.isBlank() || candidateRaw.isBlank()) return 0.0
        val qRawLower = RatingKeyHelper.normalizePart(queryRaw)
        val cRawLower = RatingKeyHelper.normalizePart(candidateRaw)
        val qNorm = normalizeForSearch(queryRaw)
        val cNorm = normalizeForSearch(candidateRaw)
        val qCompact = compactKey(queryRaw)
        val cCompact = compactKey(candidateRaw)
        val qNoThe = normalizeForSearch(queryRaw, stripLeadingThe = true)
        val cNoThe = normalizeForSearch(candidateRaw, stripLeadingThe = true)

        if (qNorm.isEmpty() || cNorm.isEmpty()) return 0.0

        if (qRawLower == cRawLower) return 1.0
        if (qNorm == cNorm || (qCompact.isNotEmpty() && qCompact == cCompact) || (qNoThe.isNotEmpty() && qNoThe == cNoThe)) {
            return 0.995
        }

        val tokenJaccard = computeTokenJaccard(qNorm, cNorm)
        val jw = jaroWinkler(qNorm, cNorm)
        val lev = normalizedLevenshtein(qNorm, cNorm)
        val levCompact = if (qCompact.isNotEmpty() && cCompact.isNotEmpty()) {
            normalizedLevenshtein(qCompact, cCompact)
        } else 0.0

        val containsBonus = when {
            cNorm.startsWith("$qNorm ") || qNorm.startsWith("$cNorm ") -> 0.89
            cNorm.contains(qNorm) || qNorm.contains(cNorm) -> 0.84
            cCompact.contains(qCompact) && qCompact.length >= 4 -> 0.82
            else -> 0.0
        }

        val blended = 0.40 * max(jw, levCompact) + 0.35 * tokenJaccard + 0.25 * lev
        return max(containsBonus, blended).coerceIn(0.0, 0.985)
    }

    fun matchArtist(
        catalog: AiCatalogIndex,
        artistQuery: String,
        artistId: String? = null
    ): FuzzyMatchResult<AiCatalogArtist> {
        if (!artistId.isNullOrBlank()) {
            catalog.artistsById[artistId.trim()]?.let {
                return FuzzyMatchResult.Found(it, 1.0)
            }
        }
        return matchGeneric(
            query = artistQuery,
            items = catalog.artists,
            labelProvider = { it.name }
        ) { artist ->
            similarityScore(artistQuery, artist.name)
        }
    }

    fun matchAlbum(
        catalog: AiCatalogIndex,
        albumQuery: String,
        artistQuery: String = "",
        albumId: String? = null
    ): FuzzyMatchResult<AiCatalogAlbum> {
        if (!albumId.isNullOrBlank()) {
            catalog.albumsById[albumId.trim()]?.let {
                return FuzzyMatchResult.Found(it, 1.0)
            }
        }
        if (albumQuery.isBlank()) return FuzzyMatchResult.NotFound()

        val hasArtistHint = artistQuery.isNotBlank()
        val scored = catalog.albums.mapNotNull { album ->
            val albumScore = similarityScore(albumQuery, album.name)
            if (albumScore < 0.42) return@mapNotNull null

            val artistName = catalog.artistsById[album.artistId]?.name
                ?: album.albumArtist
            val combinedScore = if (hasArtistHint && artistName.isNotBlank()) {
                val artistScore = similarityScore(artistQuery, artistName)
                if (artistScore < 0.45) {
                    albumScore * 0.72 + artistScore * 0.28
                } else {
                    albumScore * 0.78 + artistScore * 0.22
                }
            } else {
                albumScore
            }
            val exactNorm = normalizeForSearch(albumQuery) == normalizeForSearch(album.name) &&
                (!hasArtistHint || similarityScore(artistQuery, artistName) >= 0.85)
            ScoredCandidate(
                item = album,
                score = combinedScore,
                exactNormalized = exactNorm,
                primaryLabel = album.name
            )
        }
        return resolveScoredCandidates(scored)
    }

    fun matchSong(
        catalog: AiCatalogIndex,
        titleQuery: String,
        artistQuery: String = "",
        albumQuery: String = "",
        songId: Long? = null
    ): FuzzyMatchResult<AiCatalogSong> {
        if (songId != null && songId > 0L) {
            catalog.songsById[songId]?.let {
                return FuzzyMatchResult.Found(it, 1.0)
            }
        }
        if (titleQuery.isBlank()) return FuzzyMatchResult.NotFound()

        val hasArtist = artistQuery.isNotBlank()
        val hasAlbum = albumQuery.isNotBlank()
        val scored = catalog.songs.mapNotNull { song ->
            val titleScore = similarityScore(titleQuery, song.title)
            if (titleScore < 0.45) return@mapNotNull null

            val artistName = catalog.artistsById[song.artistId]?.name.orEmpty()
            val albumName = catalog.albumsById[song.albumId]?.name.orEmpty()

            var score = titleScore
            if (hasArtist && artistName.isNotBlank()) {
                val artistScore = similarityScore(artistQuery, artistName)
                score = titleScore * 0.72 + artistScore * 0.28
            }
            if (hasAlbum && albumName.isNotBlank()) {
                val albumScore = similarityScore(albumQuery, albumName)
                score = score * 0.85 + albumScore * 0.15
            }
            val exactNorm = normalizeForSearch(titleQuery) == normalizeForSearch(song.title) &&
                (!hasArtist || similarityScore(artistQuery, artistName) >= 0.85)
            ScoredCandidate(
                item = song,
                score = score,
                exactNormalized = exactNorm,
                primaryLabel = song.title
            )
        }
        return resolveScoredCandidates(scored)
    }

    fun <T> matchGeneric(
        query: String,
        items: List<T>,
        labelProvider: (T) -> String,
        scorer: (T) -> Double = { similarityScore(query, labelProvider(it)) }
    ): FuzzyMatchResult<T> {
        if (query.isBlank() || items.isEmpty()) return FuzzyMatchResult.NotFound()
        val qNorm = normalizeForSearch(query)
        val qCompact = compactKey(query)
        val scored = items.mapNotNull { item ->
            val s = scorer(item)
            if (s < 0.42) return@mapNotNull null
            val label = labelProvider(item)
            val exact = (qNorm.isNotEmpty() && normalizeForSearch(label) == qNorm) ||
                (qCompact.isNotEmpty() && compactKey(label) == qCompact)
            ScoredCandidate(
                item = item,
                score = s,
                exactNormalized = exact,
                primaryLabel = label
            )
        }
        return resolveScoredCandidates(scored)
    }

    private fun <T> resolveScoredCandidates(scored: List<ScoredCandidate<T>>): FuzzyMatchResult<T> {
        if (scored.isEmpty()) return FuzzyMatchResult.NotFound()
        val sorted = scored.sortedWith(
            compareByDescending<ScoredCandidate<T>> { it.score }
                .thenByDescending { it.exactNormalized }
                .thenBy { it.primaryLabel.lowercase(Locale.ROOT) }
        )
        val top = sorted.first()
        if (top.score < 0.58) {
            return FuzzyMatchResult.NotFound(sorted.take(3).map { it.item })
        }

        // Exact normalized tie across distinct items (e.g. two albums named "Discovery") -> Ambiguous
        val exactGroup = sorted.filter { it.exactNormalized && it.score >= 0.97 }
        if (exactGroup.size > 1) {
            val distinctLabels = exactGroup.map { normalizeForSearch(it.primaryLabel) }.distinct()
            if (distinctLabels.size == 1 && exactGroup.size > 1) {
                return FuzzyMatchResult.Ambiguous(exactGroup.take(5).map { it.item }, top.score)
            }
        }
        if (top.exactNormalized && exactGroup.size == 1) {
            return FuzzyMatchResult.Found(top.item, top.score)
        }

        // Near-tie among high-scoring non-exact candidates -> Ambiguous (never guess!)
        val closeCompetitors = sorted.filter { cand ->
            (top.score - cand.score) <= 0.045 && cand.score >= 0.60
        }
        if (closeCompetitors.size > 1) {
            return FuzzyMatchResult.Ambiguous(closeCompetitors.take(5).map { it.item }, top.score)
        }

        return FuzzyMatchResult.Found(top.item, top.score)
    }

    private fun computeTokenJaccard(a: String, b: String): Double {
        val ta = a.split(' ').filter { it.isNotEmpty() }.toSet()
        val tb = b.split(' ').filter { it.isNotEmpty() }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val intersection = ta.count { it in tb }
        val union = ta.size + tb.size - intersection
        return if (union == 0) 0.0 else intersection.toDouble() / union.toDouble()
    }

    private fun normalizedLevenshtein(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1.0
        val dist = levenshteinDistance(a, b)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        if (m == 0) return n
        if (n == 0) return m
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..n) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }

    private fun jaroWinkler(s1: String, s2: String): Double {
        if (s1 == s2) return 1.0
        val len1 = s1.length
        val len2 = s2.length
        if (len1 == 0 || len2 == 0) return 0.0

        val matchDist = max(0, max(len1, len2) / 2 - 1)
        val s1Matches = BooleanArray(len1)
        val s2Matches = BooleanArray(len2)
        var matches = 0
        for (i in 0 until len1) {
            val start = max(0, i - matchDist)
            val end = min(i + matchDist + 1, len2)
            for (j in start until end) {
                if (s2Matches[j] || s1[i] != s2[j]) continue
                s1Matches[i] = true
                s2Matches[j] = true
                matches++
                break
            }
        }
        if (matches == 0) return 0.0
        var transpositions = 0
        var k = 0
        for (i in 0 until len1) {
            if (!s1Matches[i]) continue
            while (!s2Matches[k]) k++
            if (s1[i] != s2[k]) transpositions++
            k++
        }
        val m = matches.toDouble()
        val jaro = ((m / len1) + (m / len2) + ((m - transpositions / 2.0) / m)) / 3.0
        var prefix = 0
        val maxPrefix = min(4, min(len1, len2))
        while (prefix < maxPrefix && s1[prefix] == s2[prefix]) prefix++
        return (jaro + prefix * 0.1 * (1.0 - jaro)).coerceIn(0.0, 1.0)
    }
}
