package com.example.model

/**
 * Información técnica de calidad del archivo de audio actual.
 */
data class AudioFormatInfo(
    val format: String = "FLAC",
    val bitDepth: Int = 24,
    val sampleRateHz: Int = 96000,
    val bitrateKbps: Int = 0,
    val channels: Int = 2,
    val isFloatPcm: Boolean = true,
    val containerFormat: String = "",
    val codecName: String = "",
    val isPlayable: Boolean = true
) {
    /** Etiqueta compacta para mostrar en el reproductor (ej. "FLAC • 24-bit • 96 kHz • 2110 kbps"). */
    fun toDisplayBadge(): String {
        if (!isPlayable) {
            return "${format.uppercase()} • No soportado"
        }
        val srFormatted = if (sampleRateHz >= 1000) {
            val khz = sampleRateHz / 1000.0
            if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format("%.1f kHz", khz)
        } else if (sampleRateHz > 0) {
            "$sampleRateHz Hz"
        } else {
            "- Hz"
        }
        val depthLabel = when {
            format.equals("DSD", ignoreCase = true) ||
                format.equals("DSF", ignoreCase = true) ||
                format.equals("DFF", ignoreCase = true) -> "1-bit DSD"
            isFloatPcm && bitDepth == 32 -> "32-bit float"
            bitDepth > 0 -> "$bitDepth-bit"
            else -> "Lossy"
        }
        val brLabel = if (bitrateKbps > 0) " • $bitrateKbps kbps" else ""
        return "${format.uppercase()} • $depthLabel • $srFormatted$brLabel"
    }

    val isHiRes: Boolean
        get() = isPlayable && (
            sampleRateHz > 48000 ||
                bitDepth > 16 ||
                format.equals("DSD", ignoreCase = true) ||
                format.equals("DSF", ignoreCase = true) ||
                format.equals("DFF", ignoreCase = true)
            )
}

/**
 * Modelo principal de canción en la biblioteca local.
 */
data class Song(
    val id: Long,
    val uri: String,
    val fileName: String,
    val folderPath: String,
    val folderUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val year: Int,
    val genre: String,
    val composer: String = "",
    val trackNumber: Int,
    val discNumber: Int,
    val durationMs: Long,
    val sizeBytes: Long,
    val format: String,
    val bitDepth: Int,
    val sampleRate: Int,
    val bitrateKbps: Int,
    val channels: Int,
    val lrcUri: String?,
    val isSingle: Boolean,
    val isFavorite: Boolean,
    val dateAdded: Long,
    val dateModified: Long,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val totalPlayedMs: Long = 0L,
    val fileHash: String = "",
    val containerFormat: String = "",
    val codecName: String = "",
    val isPlayable: Boolean = true,
    val unsupportedReason: String? = null,
    val lastPlaybackError: String? = null,
    val lastPlaybackErrorAt: Long = 0L,
    val artists: List<String> = emptyList(),
    val artistDisplay: String = ""
) {
    /** Nombre de artista listo para mostrar con respaldo centralizado. */
    fun displayArtist(preferAlbumArtist: Boolean = false): String =
        ArtistParser.resolveDisplayArtist(
            albumArtist = albumArtist,
            artistDisplay = artistDisplay,
            artist = artist,
            artists = artists,
            fileName = fileName,
            folderPath = folderPath,
            preferAlbumArtist = preferAlbumArtist
        )

    /** Artista a enviar a servicios de scrobbling según el ajuste activo. */
    fun scrobbleArtist(
        mode: ScrobbleArtistMode = ArtistParser.activeSettings.scrobbleArtistMode
    ): String = ArtistParser.resolveScrobbleArtist(
        artists = artists,
        artistDisplay = artistDisplay,
        artist = artist,
        mode = mode
    )

    fun resolvedArtists(): List<String> =
        if (artists.isNotEmpty()) artists else ArtistParser.parseSingle(artistDisplay.ifBlank { artist }).artists

    fun formatInfo(): AudioFormatInfo = AudioFormatInfo(
        format = format,
        bitDepth = bitDepth,
        sampleRateHz = sampleRate,
        bitrateKbps = bitrateKbps,
        channels = channels,
        isFloatPcm = bitDepth == 32,
        containerFormat = containerFormat.ifBlank { format },
        codecName = codecName.ifBlank { format },
        isPlayable = isPlayable
    )
}

/**
 * Entrada individual en el historial cronológico de reproducción.
 */
data class PlaybackHistoryEntry(
    val historyId: Long,
    val song: Song,
    val playedAt: Long,
    val listenedMs: Long
)

/**
 * Estadística agregada de artista más escuchado.
 */
data class TopArtistStat(
    val artistName: String,
    val totalPlays: Int,
    val totalListenedMs: Long,
    val trackCount: Int,
    val representativeUri: String
)

/**
 * Estadística agregada de álbum más escuchado.
 */
data class TopAlbumStat(
    val albumName: String,
    val albumArtist: String,
    val totalPlays: Int,
    val totalListenedMs: Long,
    val trackCount: Int,
    val representativeUri: String
)

/**
 * Resumen global de uso y escucha.
 */
data class ListeningStatsSummary(
    val totalSongs: Int = 0,
    val totalLibraryDurationMs: Long = 0L,
    val totalSizeBytes: Long = 0L,
    val totalPlays: Int = 0,
    val totalListenedMs: Long = 0L,
    val playedUniqueSongs: Int = 0
)

/**
 * Instantánea de la última sesión de reproducción para restaurar cola y posición al abrir la app.
 */
data class PlaybackSessionSnapshot(
    val queueUris: List<String> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val savedAt: Long = 0L
)

/**
 * Agrupación automática de álbum (excluye canciones marcadas como Sencillo).
 */
data class AlbumSummary(
    val albumName: String,
    val albumArtist: String,
    val year: Int,
    val trackCount: Int,
    val representativeUri: String,
    val totalDurationMs: Long,
    val releaseType: ReleaseType = ReleaseType.ALBUM,
    val releaseTypeSource: ReleaseTypeSource = ReleaseTypeSource.AUTO,
    val distinctArtistNames: List<String> = emptyList()
) {
    /** Nombre de artista listo para mostrar (Varios artistas si >3 distintos y sin albumArtist). */
    fun displayArtist(): String =
        ArtistParser.resolveAlbumDisplayArtist(
            albumArtist = albumArtist,
            distinctSongArtists = distinctArtistNames,
            fallbackSongArtist = albumArtist
        )

    /** Título del álbum respetando el ajuste opcional para ocultar el sufijo " - EP". */
    fun displayTitle(stripEpSuffix: Boolean = false): String =
        if (releaseType == ReleaseType.EP && stripEpSuffix) {
            ReleaseTypeDetector.stripEpSuffix(albumName, enabled = true)
        } else {
            albumName
        }
}

/**
 * Agrupación por artista.
 */
data class ArtistSummary(
    val artistName: String,
    val trackCount: Int,
    val albumCount: Int,
    val representativeUri: String
)

/**
 * Agrupación por género local.
 */
data class GenreSummary(
    val genreName: String,
    val trackCount: Int,
    val representativeUri: String
)

/**
 * Carpeta persistida mediante Storage Access Framework.
 */
data class MusicFolder(
    val treeUri: String,
    val displayName: String,
    val songCount: Int,
    val lastScannedAt: Long
)

/**
 * Lista de reproducción local del usuario.
 */
data class PlaylistSummary(
    val id: Long,
    val name: String,
    val songCount: Int,
    val createdAt: Long,
    val description: String = "",
    val coverImagePath: String = "",
    val isMixed: Boolean = false,
    val autoMixEnabled: Boolean = false,
    val autoMixSortModeKey: String = "harmonic"
)

/**
 * Opciones de ordenamiento dentro de pantallas de detalle (Álbum, Playlist, Artista, Género, Carpeta).
 */
enum class DetailSortOption(val key: String, val label: String) {
    ALBUM_ORDER("album_order", "Orden del álbum"),
    TITLE("title", "Título"),
    ARTIST("artist", "Artista"),
    DURATION("duration", "Duración"),
    DATE_ADDED("date_added", "Fecha de agregado"),
    RATING_DESC("rating_desc", "Mejor calificadas"),
    COMMUNITY_RATING_DESC("community_rating_desc", "Valoración comunidad")
}

/**
 * Pestañas disponibles en la biblioteca.
 */
enum class LibraryTab(val key: String, val label: String) {
    SONGS("songs", "Canciones"),
    ALBUMS("albums", "Álbumes"),
    EP("ep", "EP"),
    ARTISTS("artists", "Artistas"),
    SINGLES("singles", "Sencillos"),
    FOLDERS("folders", "Carpetas"),
    PLAYLISTS("playlists", "Playlists"),
    FAVORITES("favorites", "Favoritos"),
    NOW_PLAYING("now_playing", "Reproduciendo");

    companion object {
        fun fromKey(key: String): LibraryTab? = entries.find { it.key.equals(key.trim(), ignoreCase = true) }

        fun defaultTabs(): List<LibraryTab> = entries.filter { it != NOW_PLAYING }
    }
}

/**
 * Campos de ordenamiento soportados.
 */
enum class SortField(val label: String) {
    TITLE("Título"),
    ARTIST("Artista"),
    ALBUM("Álbum"),
    YEAR("Año"),
    DURATION("Duración"),
    DATE_ADDED("Fecha agregado"),
    QUALITY("Calidad (kHz)"),
    RATING("Calificación"),
    COMMUNITY_RATING("Valoración comunidad")
}

enum class SortOrder {
    ASC, DESC
}

enum class RepeatMode {
    OFF, ALL, ONE
}

/**
 * Estado unificado de reproducción en tiempo real.
 */
data class PlaybackUiState(
    val currentSong: Song? = null,
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val sleepTimerRemainingMs: Long? = null,
    val sleepAfterCurrentTrack: Boolean = false,
    val audioSessionActive: Boolean = false,
    val outputSampleRateHz: Int = 0,
    val outputEncodingLabel: String = "32-bit Float PCM",
    val playbackSpeed: Float = 1.0f,
    val isBuffering: Boolean = false,
    val isCasting: Boolean = false,
    val castDeviceName: String? = null
)
