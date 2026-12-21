package com.example.data.scanner

import android.content.Context
import android.net.Uri
import com.example.data.coil.AudioArtworkFetcher
import com.example.data.db.SongDao
import com.example.model.BrokenFileReport
import com.example.model.DuplicateGroup
import com.example.model.FormatQualityStat
import com.example.model.IncompleteAlbumReport
import com.example.model.LibraryHealthSummary
import com.example.model.MissingMetadataReport
import com.example.model.QualityDistributionReport
import com.example.model.QualityTierStat
import com.example.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.MessageDigest

/**
 * Herramientas de diagnóstico offline para la biblioteca local:
 * - Duplicados por hash SHA-256
 * - Álbumes incompletos (pistas faltantes o sin numerar)
 * - Metadatos faltantes
 * - Archivos dañados o inaccesibles
 * - Distribución de calidad y formatos
 */
class LibraryToolsAnalyzer(
    private val context: Context,
    private val songDao: SongDao
) {

    suspend fun runFullHealthCheck(
        checkBrokenFiles: Boolean = true,
        checkEmbeddedCovers: Boolean = false
    ): LibraryHealthSummary = withContext(Dispatchers.IO) {
        val songs = songDao.getAllSongsSnapshot().map { it.toDomain() }
        LibraryHealthSummary(
            duplicateGroups = findDuplicatesByHash(songs),
            incompleteAlbums = findIncompleteAlbums(songs),
            missingMetadata = findMissingMetadata(songs, checkEmbeddedCovers),
            brokenFiles = if (checkBrokenFiles) findBrokenFiles(songs) else emptyList(),
            quality = analyzeQualityDistribution(songs),
            lastAnalyzedAt = System.currentTimeMillis()
        )
    }

    suspend fun findDuplicatesByHash(
        songsInput: List<Song>? = null,
        computeAll: Boolean = false
    ): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        val songs = songsInput ?: songDao.getAllSongsSnapshot().map { it.toDomain() }
        // Pre-agrupamos por tamaño idéntico para evitar leer miles de archivos innecesariamente
        val candidates = if (computeAll) {
            songs
        } else {
            songs.filter { it.sizeBytes > 0L }
                .groupBy { it.sizeBytes }
                .values
                .filter { it.size > 1 }
                .flatten()
        }

        val byHash = LinkedHashMap<String, MutableList<Song>>()
        for (song in candidates) {
            val hash = song.fileHash.ifBlank {
                val computed = computeHashForUri(Uri.parse(song.uri)).orEmpty()
                if (computed.isNotEmpty()) {
                    songDao.updateSongHash(song.id, computed)
                }
                computed
            }
            if (hash.isNotBlank()) {
                byHash.getOrPut(hash) { mutableListOf() }.add(song.copy(fileHash = hash))
            }
        }

        byHash.entries
            .filter { it.value.size > 1 }
            .map { (hash, list) ->
                DuplicateGroup(
                    hash = hash,
                    sizeBytes = list.firstOrNull()?.sizeBytes ?: 0L,
                    songs = list
                )
            }
            .sortedByDescending { it.wastedBytes }
    }

    suspend fun findBrokenFiles(songsInput: List<Song>? = null): List<BrokenFileReport> =
        withContext(Dispatchers.IO) {
            val songs = songsInput ?: songDao.getAllSongsSnapshot().map { it.toDomain() }
            val broken = mutableListOf<BrokenFileReport>()
            for (song in songs) {
                if (!song.isPlayable) {
                    val isAccessible = context.contentResolver.openInputStream(Uri.parse(song.uri))?.use { true } ?: false
                    broken += BrokenFileReport(
                        song = song,
                        reason = song.unsupportedReason ?: "Códec o contenedor no soportado (${song.codecName.ifBlank { song.format }})",
                        isMissingFile = !isAccessible
                    )
                    continue
                }
                val issue = AudioHeaderParser.validateAudioFile(
                    context = context,
                    uri = Uri.parse(song.uri),
                    fileName = song.fileName,
                    sizeBytes = song.sizeBytes
                )
                if (issue != null) {
                    broken += BrokenFileReport(
                        song = song,
                        reason = issue.second,
                        isMissingFile = issue.first
                    )
                }
            }
            broken
        }

    fun findIncompleteAlbums(songs: List<Song>): List<IncompleteAlbumReport> {
        val albumGroups = songs
            .filter { !it.isSingle && it.album.isNotBlank() && !it.album.equals("Álbum desconocido", true) }
            .groupBy { it.album }

        val reports = mutableListOf<IncompleteAlbumReport>()
        for ((albumName, tracks) in albumGroups) {
            val byDisc = tracks.groupBy { it.discNumber.coerceAtLeast(1) }
            val missingAll = mutableListOf<Int>()
            var unnumbered = 0
            var overallMax = 0

            for ((_, discTracks) in byDisc) {
                val numbered = discTracks.mapNotNull { t -> t.trackNumber.takeIf { it > 0 } }.toSet()
                unnumbered += discTracks.count { it.trackNumber <= 0 }
                val maxTrack = numbered.maxOrNull() ?: 0
                if (maxTrack > overallMax) overallMax = maxTrack
                if (maxTrack > 1) {
                    for (n in 1..maxTrack) {
                        if (n !in numbered) missingAll += n
                    }
                }
            }

            if (missingAll.isNotEmpty() || (unnumbered > 0 && tracks.size > 1) || (tracks.size == 1 && overallMax > 1)) {
                val first = tracks.first()
                reports += IncompleteAlbumReport(
                    albumName = albumName,
                    albumArtist = first.albumArtist.ifBlank { first.artist },
                    presentTracks = tracks.size,
                    expectedMaxTrack = maxOf(overallMax, tracks.size),
                    missingTrackNumbers = missingAll.distinct().sorted(),
                    unnumberedTracks = unnumbered,
                    representativeUri = first.uri
                )
            }
        }
        return reports.sortedByDescending { it.missingTrackNumbers.size + it.unnumberedTracks }
    }

    fun findMissingMetadata(songs: List<Song>, checkEmbeddedCover: Boolean = false): List<MissingMetadataReport> {
        val reports = mutableListOf<MissingMetadataReport>()
        for (song in songs) {
            val missing = mutableListOf<String>()
            if (song.title.isBlank() || song.title == song.fileName.substringBeforeLast('.')) {
                missing += "Título"
            }
            if (song.artist.isBlank() || song.artist.equals("Artista desconocido", true)) {
                missing += "Artista"
            }
            if (!song.isSingle && (song.album.isBlank() || song.album.equals("Álbum desconocido", true))) {
                missing += "Álbum"
            }
            if (song.genre.isBlank()) missing += "Género"
            if (song.year <= 0) missing += "Año"
            if (song.trackNumber <= 0 && !song.isSingle) missing += "Nº de pista"
            if (song.composer.isBlank()) missing += "Compositor"
            if (checkEmbeddedCover && AudioArtworkFetcher.extractEmbeddedPicture(context, song.uri) == null) {
                missing += "Portada"
            }
            if (missing.isNotEmpty()) {
                reports += MissingMetadataReport(song = song, missingFields = missing)
            }
        }
        return reports.sortedByDescending { it.missingFields.size }
    }

    /**
     * Escanea los metadatos de texto de la biblioteca buscando mojibake recuperable,
     * caracteres  (U+FFFD) o signos '?' sospechosos dentro de palabras.
     */
    fun findEncodingIssues(songsInput: List<Song>): List<com.example.model.TagTextIssueReport> {
        val reports = mutableListOf<com.example.model.TagTextIssueReport>()
        for (song in songsInput) {
            val fields = listOf(
                Triple("title", "Título", song.title),
                Triple("artist", "Artista", song.artist),
                Triple("album", "Álbum", song.album),
                Triple("albumArtist", "Artista del álbum", song.albumArtist),
                Triple("genre", "Género", song.genre),
                Triple("composer", "Compositor", song.composer)
            )
            val issues = fields.mapNotNull { (key, label, value) ->
                com.example.text.TextEncodingFixer.analyzeFieldIssue(key, label, value)
            }
            if (issues.isNotEmpty()) {
                reports += com.example.model.TagTextIssueReport(song = song, issues = issues)
            }
        }
        return reports.sortedWith(
            compareByDescending<com.example.model.TagTextIssueReport> { it.hasRecoverable }
                .thenBy { com.example.text.TextEncodingFixer.normalizeForSearch(it.song.title) }
        )
    }

    suspend fun findEncodingIssuesFromDb(): List<com.example.model.TagTextIssueReport> =
        withContext(Dispatchers.IO) {
            val songs = songDao.getAllSongsSnapshot().map { it.toDomain() }
            findEncodingIssues(songs)
        }

    fun analyzeQualityDistribution(songs: List<Song>): QualityDistributionReport {
        val total = songs.size
        if (total == 0) return QualityDistributionReport()
        val totalSize = songs.sumOf { it.sizeBytes.coerceAtLeast(0L) }

        val formatStats = songs.groupBy { it.format.uppercase().ifBlank { "OTRO" } }
            .entries
            .map { (fmt, list) ->
                FormatQualityStat(
                    format = fmt,
                    count = list.size,
                    totalSizeBytes = list.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                    percentage = (list.size * 100f) / total.toFloat()
                )
            }
            .sortedByDescending { it.count }

        val losslessFormats = setOf("FLAC", "WAV", "AIFF", "AIF", "AIFC", "ALAC", "DSD", "DSF", "DFF", "PCM")
        var hiResCount = 0
        var cdLosslessCount = 0
        var lossyHighCount = 0
        var lossyStdCount = 0

        val sampleRateMap = linkedMapOf<String, Int>()
        val bitDepthMap = linkedMapOf<String, Int>()

        for (s in songs) {
            val fmt = s.format.uppercase()
            val isLossless = fmt in losslessFormats
            when {
                s.formatInfo().isHiRes -> hiResCount++
                isLossless -> cdLosslessCount++
                s.bitrateKbps >= 256 -> lossyHighCount++
                else -> lossyStdCount++
            }

            val srLabel = if (s.sampleRate >= 1_000_000) {
                String.format("%.1f MHz", s.sampleRate / 1_000_000.0)
            } else if (s.sampleRate >= 1000) {
                val khz = s.sampleRate / 1000.0
                if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format("%.1f kHz", khz)
            } else "${s.sampleRate} Hz"
            sampleRateMap[srLabel] = (sampleRateMap[srLabel] ?: 0) + 1

            val bdLabel = when {
                fmt in setOf("DSD", "DSF", "DFF") -> "1-bit DSD"
                s.bitDepth > 0 -> "${s.bitDepth}-bit"
                else -> "Lossy"
            }
            bitDepthMap[bdLabel] = (bitDepthMap[bdLabel] ?: 0) + 1
        }

        val tiers = listOf(
            QualityTierStat("Hi-Res (>48kHz / 24-32bit / DSD)", hiResCount, (hiResCount * 100f) / total),
            QualityTierStat("CD Lossless (16-bit / 44.1-48kHz)", cdLosslessCount, (cdLosslessCount * 100f) / total),
            QualityTierStat("Lossy Alta (≥256 kbps)", lossyHighCount, (lossyHighCount * 100f) / total),
            QualityTierStat("Lossy Estándar (<256 kbps)", lossyStdCount, (lossyStdCount * 100f) / total)
        ).filter { it.count > 0 }

        return QualityDistributionReport(
            totalSongs = total,
            totalSizeBytes = totalSize,
            formats = formatStats,
            tiers = tiers,
            sampleRates = sampleRateMap,
            bitDepths = bitDepthMap
        )
    }

    private fun computeHashForUri(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            computeSha256(stream)
        }
    }.getOrNull()

    companion object {
        fun computeSha256(stream: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16_384)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
