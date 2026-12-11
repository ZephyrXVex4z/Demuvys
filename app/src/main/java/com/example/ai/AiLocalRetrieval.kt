// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ai

import com.example.data.repository.LibraryRepository
import com.example.model.AiCatalogIndex
import com.example.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class AiLocalSongMatch(
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val score: Double,
    val playCount: Int = 0
)

/**
 * Retrieval local previo a la consulta del LLM:
 * - Normaliza el mensaje del usuario (sin acentos, minúsculas).
 * - Prueba términos y frases contra el catálogo en memoria (`LibraryFuzzyMatcher`) y Room (`ZephyrDao.searchSongs`).
 * - Devuelve hasta 15 coincidencias locales (`id|título|artista|álbum`) sin URIs ni rutas para el bloque VARIABLE del prompt.
 */
object AiLocalRetrieval {

    private const val MAX_LOCAL_MATCHES = 15

    private val SPANISH_STOPWORDS = setOf(
        "reproduce", "reproducir", "pon", "ponme", "pone", "puedes", "quiero", "escuchar",
        "toca", "play", "busca", "encuentra", "dime", "dame", "cambia", "crea", "crear",
        "haz", "arma", "agrega", "añade", "anade", "cola", "playlist", "lista", "siguiente",
        "album", "álbum", "disco", "cancion", "canción", "tema", "pista", "artista", "banda",
        "de", "del", "la", "el", "los", "las", "un", "una", "unos", "unas", "y", "o", "e",
        "con", "sin", "para", "por", "favor", "en", "mi", "tu", "su", "que", "algo", "the"
    )

    suspend fun findLocalMatches(
        userMessage: String,
        catalog: AiCatalogIndex,
        libraryRepository: LibraryRepository? = null
    ): List<AiLocalSongMatch> {
        val cleanQuery = userMessage.trim()
        if (cleanQuery.isEmpty()) return emptyList()

        val searchTerms = withContext(Dispatchers.Default) {
            extractCandidateSearchTerms(cleanQuery)
        }
        if (searchTerms.isEmpty()) return emptyList()

        val dbHits = if (libraryRepository != null) {
            withContext(Dispatchers.IO) {
                val collected = LinkedHashMap<Long, Song>()
                searchTerms.take(5).forEach { term ->
                    val rows = runCatching { libraryRepository.searchSongs(term, limit = 15) }.getOrDefault(emptyList())
                    rows.forEach { song ->
                        collected.putIfAbsent(song.id, song)
                    }
                }
                collected.values.toList()
            }
        } else {
            emptyList()
        }

        return withContext(Dispatchers.Default) {
            scoreAndRankMatches(
                normalizedQuery = LibraryFuzzyMatcher.normalizeForSearch(cleanQuery),
                searchTerms = searchTerms,
                catalog = catalog,
                dbHits = dbHits
            )
        }
    }

    internal fun scoreAndRankMatches(
        normalizedQuery: String,
        searchTerms: List<String>,
        catalog: AiCatalogIndex,
        dbHits: List<Song> = emptyList()
    ): List<AiLocalSongMatch> {
        if (searchTerms.isEmpty() && dbHits.isEmpty()) return emptyList()

        val bestBySongId = LinkedHashMap<Long, AiLocalSongMatch>()

        fun consider(candidate: AiLocalSongMatch) {
            val prev = bestBySongId[candidate.songId]
            if (prev == null || candidate.score > prev.score) {
                bestBySongId[candidate.songId] = candidate
            }
        }

        // 1. Coincidencias contra canciones en el catálogo local en memoria
        for (song in catalog.songs) {
            val artistName = catalog.artistsById[song.artistId]?.name.orEmpty()
            val albumName = catalog.albumsById[song.albumId]?.name.orEmpty()
            val titleNorm = song.titleNorm.ifBlank { LibraryFuzzyMatcher.normalizeForSearch(song.title) }
            val artistNorm = catalog.artistsById[song.artistId]?.nameNorm.orEmpty()
            val albumNorm = catalog.albumsById[song.albumId]?.nameNorm.orEmpty()

            var bestScore = 0.0
            for (term in searchTerms) {
                if (term.length < 2) continue
                val titleScore = quickOrFuzzyScore(term, song.title, titleNorm)
                val artistScore = if (artistName.isNotBlank()) quickOrFuzzyScore(term, artistName, artistNorm) else 0.0
                val albumScore = if (albumName.isNotBlank()) quickOrFuzzyScore(term, albumName, albumNorm) else 0.0

                val combined = when {
                    titleScore >= 0.85 -> titleScore + if (artistNorm.isNotEmpty() && artistNorm in normalizedQuery) 0.12 else 0.0
                    albumScore >= 0.85 -> albumScore * 0.90 + if (artistNorm.isNotEmpty() && artistNorm in normalizedQuery) 0.10 else 0.0
                    artistScore >= 0.88 -> artistScore * 0.72
                    else -> maxOf(titleScore * 0.95, albumScore * 0.80, artistScore * 0.65)
                }
                if (combined > bestScore) {
                    bestScore = combined
                }
            }

            if (bestScore >= 0.60) {
                consider(
                    AiLocalSongMatch(
                        songId = song.id,
                        title = song.title,
                        artist = artistName,
                        album = albumName,
                        score = bestScore,
                        playCount = song.playCount
                    )
                )
            }
        }

        // 2. Coincidencias directas obtenidas vía ZephyrDao.searchSongs (Room SQL LIKE)
        for (song in dbHits) {
            val titleNorm = LibraryFuzzyMatcher.normalizeForSearch(song.title)
            val artistNorm = LibraryFuzzyMatcher.normalizeForSearch(song.artist)
            val albumNorm = LibraryFuzzyMatcher.normalizeForSearch(song.album)
            var dbScore = 0.66
            for (term in searchTerms) {
                if (term.length < 2) continue
                val ts = quickOrFuzzyScore(term, song.title, titleNorm)
                val ascore = quickOrFuzzyScore(term, song.artist, artistNorm)
                val bs = quickOrFuzzyScore(term, song.album, albumNorm)
                val boost = maxOf(ts, bs * 0.9, ascore * 0.78)
                if (boost > dbScore) dbScore = boost
            }
            if (artistNorm.isNotEmpty() && artistNorm in normalizedQuery) {
                dbScore += 0.08
            }
            consider(
                AiLocalSongMatch(
                    songId = song.id,
                    title = song.title,
                    artist = song.artist,
                    album = song.album,
                    score = dbScore,
                    playCount = song.playCount
                )
            )
        }

        return bestBySongId.values
            .sortedWith(
                compareByDescending<AiLocalSongMatch> { it.score }
                    .thenByDescending { it.playCount }
                    .thenBy { it.songId }
            )
            .take(MAX_LOCAL_MATCHES)
    }

    internal fun extractCandidateSearchTerms(rawQuery: String): List<String> {
        val out = LinkedHashSet<String>()

        // Frases entrecomilladas exactas
        Regex("\"([^\"]+)\"|'([^']+)'").findAll(rawQuery).forEach { m ->
            val q = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
            val norm = LibraryFuzzyMatcher.normalizeForSearch(q)
            if (norm.length >= 2) out.add(norm)
        }

        val fullNorm = LibraryFuzzyMatcher.normalizeForSearch(rawQuery)
        if (fullNorm.isBlank()) return emptyList()

        // Segmentos separados por " de ", " del ", " by ", " from "
        fullNorm.split(Regex("\\s+(?:de|del|by|from)\\s+"))
            .map { stripStopwords(it) }
            .filter { it.length >= 2 }
            .forEach { out.add(it) }

        val meaningfulTokens = fullNorm
            .split(' ')
            .filter { it.isNotBlank() && it !in SPANISH_STOPWORDS }

        if (meaningfulTokens.isNotEmpty()) {
            out.add(meaningfulTokens.joinToString(" "))
            // n-gramas de 3, 2 y 1 palabras significativas (ej. "bien o mal", "pumas", "trueno")
            for (size in minOf(4, meaningfulTokens.size) downTo 1) {
                for (i in 0..(meaningfulTokens.size - size)) {
                    val phrase = meaningfulTokens.subList(i, i + size).joinToString(" ")
                    if (phrase.length >= 2) {
                        out.add(phrase)
                    }
                }
            }
        }

        // También n-gramas del texto normalizado con palabras cortas como "o" ("bien o mal")
        val allTokens = fullNorm.split(' ').filter { it.isNotBlank() }
        for (size in minOf(4, allTokens.size) downTo 2) {
            for (i in 0..(allTokens.size - size)) {
                val sub = allTokens.subList(i, i + size)
                if (sub.first() !in SPANISH_STOPWORDS && sub.last() !in SPANISH_STOPWORDS) {
                    val phrase = sub.joinToString(" ")
                    if (phrase.length >= 3) out.add(phrase)
                }
            }
        }

        return out.toList()
    }

    private fun stripStopwords(segment: String): String =
        segment.split(' ')
            .filter { it.isNotBlank() && it !in SPANISH_STOPWORDS }
            .joinToString(" ")
            .trim()

    private fun quickOrFuzzyScore(termNorm: String, candidateRaw: String, candidateNorm: String): Double {
        if (candidateNorm.isEmpty() || termNorm.isEmpty()) return 0.0
        if (termNorm == candidateNorm) return 1.0
        if (termNorm.length >= 4 && (candidateNorm.contains(termNorm) || termNorm.contains(candidateNorm))) {
            return 0.88
        }
        return LibraryFuzzyMatcher.similarityScore(termNorm, candidateRaw)
    }
}
