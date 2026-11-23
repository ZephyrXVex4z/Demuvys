package com.example.model

/**
 * Grupo de archivos duplicados detectados por hash SHA-256 de contenido.
 */
data class DuplicateGroup(
    val hash: String,
    val sizeBytes: Long,
    val songs: List<Song>
) {
    val wastedBytes: Long
        get() = sizeBytes * (songs.size - 1).coerceAtLeast(0)
}

/**
 * Álbum detectado como incompleto (pistas faltantes en secuencia o sin número de pista).
 */
data class IncompleteAlbumReport(
    val albumName: String,
    val albumArtist: String,
    val presentTracks: Int,
    val expectedMaxTrack: Int,
    val missingTrackNumbers: List<Int>,
    val unnumberedTracks: Int,
    val representativeUri: String
)

/**
 * Pista con campos de metadatos vacíos o genéricos.
 */
data class MissingMetadataReport(
    val song: Song,
    val missingFields: List<String>
)

/**
 * Pista inaccesible o con cabecera/flujo de audio dañado.
 */
data class BrokenFileReport(
    val song: Song,
    val reason: String,
    val isMissingFile: Boolean
)

/**
 * Estadística de un formato específico (FLAC, MP3, M4A, etc.).
 */
data class FormatQualityStat(
    val format: String,
    val count: Int,
    val totalSizeBytes: Long,
    val percentage: Float
)

/**
 * Nivel de calidad audiófila de la biblioteca.
 */
data class QualityTierStat(
    val label: String,
    val count: Int,
    val percentage: Float
)

/**
 * Distribución completa de calidad de audio en la biblioteca.
 */
data class QualityDistributionReport(
    val totalSongs: Int = 0,
    val totalSizeBytes: Long = 0L,
    val formats: List<FormatQualityStat> = emptyList(),
    val tiers: List<QualityTierStat> = emptyList(),
    val sampleRates: Map<String, Int> = emptyMap(),
    val bitDepths: Map<String, Int> = emptyMap()
)

/**
 * Informe completo de herramientas offline de diagnóstico de biblioteca.
 */
data class LibraryHealthSummary(
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val incompleteAlbums: List<IncompleteAlbumReport> = emptyList(),
    val missingMetadata: List<MissingMetadataReport> = emptyList(),
    val brokenFiles: List<BrokenFileReport> = emptyList(),
    val quality: QualityDistributionReport = QualityDistributionReport(),
    val lastAnalyzedAt: Long = 0L
)
