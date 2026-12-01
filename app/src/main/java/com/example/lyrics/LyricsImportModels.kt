package com.example.lyrics

import com.example.model.LrcDocument
import com.example.model.LyricsQualityType
import com.example.model.Song

/**
 * Vista previa de un archivo de letras inspeccionado desde SAF antes de aplicarlo a una canción.
 */
data class LyricsImportPreview(
    val uriString: String,
    val fileName: String,
    val format: LyricsFileFormat,
    val qualityType: LyricsQualityType,
    val document: LrcDocument,
    val rawNormalizedText: String,
    val lineCount: Int = document.lines.size,
    val hasBilingualLines: Boolean = document.hasBilingualLines,
    val previewLines: List<String> = emptyList()
)

enum class BatchLyricsImportStatus(val label: String) {
    IMPORTED("Importada"),
    ENCRYPTED("Cifrada (no soportada)"),
    NO_MATCH("Sin coincidencia"),
    ERROR("Error de formato/lectura")
}

data class BatchLyricsImportItem(
    val uriString: String,
    val fileName: String,
    val matchedSongTitle: String? = null,
    val matchedSongArtist: String? = null,
    val matchedSongUri: String? = null,
    val format: LyricsFileFormat? = null,
    val qualityType: LyricsQualityType = LyricsQualityType.NONE,
    val status: BatchLyricsImportStatus,
    val message: String
)

data class BatchLyricsImportReport(
    val totalFiles: Int = 0,
    val importedCount: Int = 0,
    val encryptedCount: Int = 0,
    val noMatchCount: Int = 0,
    val errorCount: Int = 0,
    val items: List<BatchLyricsImportItem> = emptyList()
)

/**
 * Utilidad pura para emparejar nombres de archivo de letras (en lote por SAF) contra las canciones
 * existentes en biblioteca por nombre de archivo, título o "Artista - Título".
 */
object LyricsFilenameMatcher {

    private val trackPrefixRegex = Regex("""^\s*\d{1,3}[\s._-]+""")
    private val parenBracketRegex = Regex("""\([^)]*\)|\[[^]]*]""")
    private val nonWordRegex = Regex("""[^\p{L}\p{N}\s]""")
    private val multiSpaceRegex = Regex("""\s+""")

    fun findBestSongMatch(fileName: String, songs: List<Song>): Song? {
        if (fileName.isBlank() || songs.isEmpty()) return null
        val base = fileName.substringBeforeLast('.').trim()
        val normBaseExact = normalizeExact(base)
        val normBaseLoose = normalizeLoose(base)
        val normBaseNoTrack = normalizeLoose(stripTrackNumber(base))

        if (normBaseExact.isEmpty() && normBaseLoose.isEmpty()) return null

        var bestSong: Song? = null
        var bestScore = 0

        for (song in songs) {
            val songFileBase = song.fileName.substringBeforeLast('.').trim()
            val songFileExact = normalizeExact(songFileBase)
            val songFileLoose = normalizeLoose(songFileBase)
            val songTitleLoose = normalizeLoose(song.title)
            val songArtistTitle = normalizeLoose("${song.artist} ${song.title}")
            val songTitleArtist = normalizeLoose("${song.title} ${song.artist}")

            val score = when {
                normBaseExact.isNotEmpty() && normBaseExact == songFileExact -> 100
                normBaseLoose.isNotEmpty() && normBaseLoose == songFileLoose -> 94
                normBaseNoTrack.isNotEmpty() && normBaseNoTrack == normalizeLoose(stripTrackNumber(songFileBase)) -> 90
                normBaseLoose.isNotEmpty() && (normBaseLoose == songArtistTitle || normBaseLoose == songTitleArtist) -> 88
                normBaseNoTrack.isNotEmpty() && normBaseNoTrack == songTitleLoose -> 84
                normBaseLoose.isNotEmpty() && songTitleLoose.isNotEmpty() && normBaseLoose == songTitleLoose -> 82
                normBaseNoTrack.length >= 4 && songTitleLoose.length >= 4 &&
                    (normBaseNoTrack.contains(songTitleLoose) || songTitleLoose.contains(normBaseNoTrack)) &&
                    (song.artist.isBlank() || normalizeLoose(song.artist) in normBaseLoose || normBaseNoTrack == songTitleLoose) -> 70
                else -> 0
            }

            if (score > bestScore) {
                bestScore = score
                bestSong = song
            }
        }
        return if (bestScore >= 70) bestSong else null
    }

    private fun stripTrackNumber(raw: String): String =
        raw.replace(trackPrefixRegex, "").trim()

    private fun normalizeExact(raw: String): String =
        raw.lowercase().trim().replace(multiSpaceRegex, " ")

    private fun normalizeLoose(raw: String): String =
        raw.lowercase()
            .replace(parenBracketRegex, " ")
            .replace(nonWordRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
}
