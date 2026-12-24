package com.example.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.model.AlbumSummary
import com.example.model.ArtistParser
import com.example.model.ArtistSummary
import com.example.model.BiquadFilterType
import com.example.model.EqBandConfig
import com.example.model.EqMode
import com.example.model.EqPreset
import com.example.model.FontFamilyRecord
import com.example.model.FontOrigin
import com.example.model.FontVariantInfo
import com.example.model.GenreSummary
import com.example.model.ListeningStatsSummary
import com.example.model.MusicFolder
import com.example.model.OnlineMatchCandidateCodec
import com.example.model.OnlineRatingRecord
import com.example.model.OnlineRatingTargetType
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import com.example.model.MixTransitionEffect
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import com.example.model.ScrobbleEntry
import com.example.model.SmartPlaylist
import com.example.model.SmartRuleCodec
import com.example.model.SmartSortBy
import com.example.model.Song
import com.example.model.SongRating
import com.example.model.TopAlbumStat
import com.example.model.TopArtistStat
import com.example.model.TypographySettingsCodec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tabla principal de pistas locales indexadas.
 * Incluye índices SQLite para mantener fluidez con bibliotecas de +10,000 canciones.
 */
@Entity(
    tableName = "songs",
    indices = [
        Index(value = ["uri"], unique = true),
        Index(value = ["album"]),
        Index(value = ["artist"]),
        Index(value = ["albumArtist"]),
        Index(value = ["genre"]),
        Index(value = ["isSingle"]),
        Index(value = ["isFavorite"]),
        Index(value = ["folderUri"]),
        Index(value = ["title"]),
        Index(value = ["year"]),
        Index(value = ["durationMs"]),
        Index(value = ["dateAdded"]),
        Index(value = ["sampleRate"]),
        Index(value = ["format"]),
        Index(value = ["playCount"]),
        Index(value = ["lastPlayedAt"])
    ]
)
data class SongEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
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
    val lrcUri: String? = null,
    val isSingle: Boolean = false,
    val isFavorite: Boolean = false,
    val dateAdded: Long = System.currentTimeMillis(),
    val dateModified: Long = System.currentTimeMillis(),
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
    val artistsJson: String = "[]",
    val artistDisplay: String = ""
) {
    fun toDomain(): Song {
        val parsedList = ArtistParser.decodeArtistsJson(artistsJson)
        val resolvedDisplay = artistDisplay.ifBlank { artist }
        return Song(
            id = id,
            uri = uri,
            fileName = fileName,
            folderPath = folderPath,
            folderUri = folderUri,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            year = year,
            genre = genre,
            composer = composer,
            trackNumber = trackNumber,
            discNumber = discNumber,
            durationMs = durationMs,
            sizeBytes = sizeBytes,
            format = format,
            bitDepth = bitDepth,
            sampleRate = sampleRate,
            bitrateKbps = bitrateKbps,
            channels = channels,
            lrcUri = lrcUri,
            isSingle = isSingle,
            isFavorite = isFavorite,
            dateAdded = dateAdded,
            dateModified = dateModified,
            playCount = playCount,
            lastPlayedAt = lastPlayedAt,
            totalPlayedMs = totalPlayedMs,
            fileHash = fileHash,
            containerFormat = containerFormat,
            codecName = codecName,
            isPlayable = isPlayable,
            unsupportedReason = unsupportedReason,
            lastPlaybackError = lastPlaybackError,
            lastPlaybackErrorAt = lastPlaybackErrorAt,
            artists = parsedList,
            artistDisplay = resolvedDisplay
        )
    }

    companion object {
        fun fromDomain(song: Song): SongEntity = SongEntity(
            id = song.id,
            uri = song.uri,
            fileName = song.fileName,
            folderPath = song.folderPath,
            folderUri = song.folderUri,
            title = song.title,
            artist = song.artist,
            album = song.album,
            albumArtist = song.albumArtist,
            year = song.year,
            genre = song.genre,
            composer = song.composer,
            trackNumber = song.trackNumber,
            discNumber = song.discNumber,
            durationMs = song.durationMs,
            sizeBytes = song.sizeBytes,
            format = song.format,
            bitDepth = song.bitDepth,
            sampleRate = song.sampleRate,
            bitrateKbps = song.bitrateKbps,
            channels = song.channels,
            lrcUri = song.lrcUri,
            isSingle = song.isSingle,
            isFavorite = song.isFavorite,
            dateAdded = song.dateAdded,
            dateModified = song.dateModified,
            playCount = song.playCount,
            lastPlayedAt = song.lastPlayedAt,
            totalPlayedMs = song.totalPlayedMs,
            fileHash = song.fileHash,
            containerFormat = song.containerFormat,
            codecName = song.codecName,
            isPlayable = song.isPlayable,
            unsupportedReason = song.unsupportedReason,
            lastPlaybackError = song.lastPlaybackError,
            lastPlaybackErrorAt = song.lastPlaybackErrorAt,
            artistsJson = ArtistParser.encodeArtistsJson(song.artists),
            artistDisplay = song.artistDisplay.ifBlank { song.artist }
        )
    }
}

/**
 * Carpetas autorizadas vía Storage Access Framework (ACTION_OPEN_DOCUMENT_TREE).
 */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val songCount: Int = 0,
    val lastScannedAt: Long = System.currentTimeMillis()
) {
    fun toDomain(): MusicFolder = MusicFolder(
        treeUri = treeUri,
        displayName = displayName,
        songCount = songCount,
        lastScannedAt = lastScannedAt
    )
}

/**
 * Listas de reproducción locales.
 */
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val description: String = "",
    val coverImagePath: String = "",
    val isMixed: Boolean = false,
    val autoMixEnabled: Boolean = false,
    val autoMixSortModeKey: String = "harmonic"
)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("songId")]
)
data class PlaylistSongCrossRef(
    val playlistId: Long,
    val songId: Long,
    val position: Int
)

/**
 * Presets de ecualizador guardados localmente.
 */
@Entity(
    tableName = "eq_presets",
    indices = [Index(value = ["name"], unique = true)]
)
data class EqPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val isBuiltIn: Boolean,
    val modeKey: String,
    val bandCount: Int,
    val bandsJson: String,
    val basicBassDb: Float,
    val basicMidDb: Float,
    val basicTrebleDb: Float,
    val bassBoostPercent: Int,
    val virtualizerPercent: Int,
    val preampDb: Float,
    val limiterEnabled: Boolean,
    val balanceLr: Float
) {
    fun toDomain(): EqPreset = EqPreset(
        id = id,
        name = name,
        isBuiltIn = isBuiltIn,
        mode = if (modeKey == EqMode.BASIC.key) EqMode.BASIC else EqMode.ADVANCED,
        bandCount = bandCount,
        bands = EqPresetCodec.decodeBands(bandsJson),
        basicBassDb = basicBassDb,
        basicMidDb = basicMidDb,
        basicTrebleDb = basicTrebleDb,
        bassBoostPercent = bassBoostPercent,
        virtualizerPercent = virtualizerPercent,
        preampDb = preampDb,
        limiterEnabled = limiterEnabled,
        balanceLr = balanceLr
    )

    companion object {
        fun fromDomain(preset: EqPreset): EqPresetEntity = EqPresetEntity(
            id = preset.id,
            name = preset.name,
            isBuiltIn = preset.isBuiltIn,
            modeKey = preset.mode.key,
            bandCount = preset.bandCount,
            bandsJson = EqPresetCodec.encodeBands(preset.bands),
            basicBassDb = preset.basicBassDb,
            basicMidDb = preset.basicMidDb,
            basicTrebleDb = preset.basicTrebleDb,
            bassBoostPercent = preset.bassBoostPercent,
            virtualizerPercent = preset.virtualizerPercent,
            preampDb = preset.preampDb,
            limiterEnabled = preset.limiterEnabled,
            balanceLr = preset.balanceLr
        )
    }
}

/**
 * Asignación automática de preset por canción o por álbum.
 */
@Entity(tableName = "eq_assignments")
data class EqAssignmentEntity(
    @PrimaryKey val targetKey: String, // "song:<uri>" o "album:<albumName>"
    val presetName: String
)

/**
 * Proyecciones de Room para Álbumes, Artistas y Playlists.
 */
data class AlbumProjection(
    val albumName: String,
    val albumArtist: String,
    val year: Int,
    val trackCount: Int,
    val representativeUri: String,
    val totalDurationMs: Long
) {
    fun toDomain(): AlbumSummary = AlbumSummary(
        albumName = albumName,
        albumArtist = albumArtist,
        year = year,
        trackCount = trackCount,
        representativeUri = representativeUri,
        totalDurationMs = totalDurationMs
    )
}

data class ArtistProjection(
    val artistName: String,
    val trackCount: Int,
    val albumCount: Int,
    val representativeUri: String
) {
    fun toDomain(): ArtistSummary = ArtistSummary(
        artistName = artistName,
        trackCount = trackCount,
        albumCount = albumCount,
        representativeUri = representativeUri
    )
}

data class GenreProjection(
    val genreName: String,
    val trackCount: Int,
    val representativeUri: String
) {
    fun toDomain(): GenreSummary = GenreSummary(
        genreName = genreName,
        trackCount = trackCount,
        representativeUri = representativeUri
    )
}

data class PlaylistWithCountProjection(
    val id: Long,
    val name: String,
    val songCount: Int,
    val createdAt: Long,
    val description: String = "",
    val coverImagePath: String = "",
    val isMixed: Boolean = false,
    val autoMixEnabled: Boolean = false,
    val autoMixSortModeKey: String = "harmonic"
) {
    fun toDomain(): PlaylistSummary = PlaylistSummary(
        id = id,
        name = name,
        songCount = songCount,
        createdAt = createdAt,
        description = description,
        coverImagePath = coverImagePath,
        isMixed = isMixed,
        autoMixEnabled = autoMixEnabled,
        autoMixSortModeKey = autoMixSortModeKey
    )
}

/**
 * Parámetros persistentes por cada par consecutivo (A -> B) de una Playlist mixeada.
 */
@Entity(
    tableName = "playlist_transitions",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["playlistId", "pairIndex"], unique = true)
    ]
)
data class PlaylistTransitionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val playlistId: Long,
    val pairIndex: Int,
    val fromSongId: Long,
    val toSongId: Long,
    val transitionTypeKey: String = MixTransitionType.CROSSFADE.key,
    val transitionCurveKey: String = MixTransitionCurve.EQUAL_POWER.key,
    val effectTypeKey: String = MixTransitionEffect.NONE.key,
    val effectParam: Float = 0.55f,
    val useBeats: Boolean = true,
    val durationMs: Long = 6000L,
    val beats: Float = 16f,
    val cueOutMs: Long = 0L,
    val cueInMs: Long = 0L,
    val matchBpm: Boolean = true
) {
    fun toDomain(): PlaylistTransitionPair = PlaylistTransitionPair(
        id = id,
        playlistId = playlistId,
        pairIndex = pairIndex,
        fromSongId = fromSongId,
        toSongId = toSongId,
        transitionType = MixTransitionType.fromKey(transitionTypeKey),
        transitionCurve = MixTransitionCurve.fromKey(transitionCurveKey),
        effectType = MixTransitionEffect.fromKey(effectTypeKey),
        effectParam = effectParam.coerceIn(0f, 1f),
        useBeats = useBeats,
        durationMs = durationMs.coerceIn(300L, 24_000L),
        beats = beats.coerceIn(1f, 64f),
        cueOutMs = cueOutMs.coerceAtLeast(0L),
        cueInMs = cueInMs.coerceAtLeast(0L),
        matchBpm = matchBpm
    )

    companion object {
        fun fromDomain(pair: PlaylistTransitionPair): PlaylistTransitionEntity = PlaylistTransitionEntity(
            id = pair.id,
            playlistId = pair.playlistId,
            pairIndex = pair.pairIndex,
            fromSongId = pair.fromSongId,
            toSongId = pair.toSongId,
            transitionTypeKey = pair.transitionType.key,
            transitionCurveKey = pair.transitionCurve.key,
            effectTypeKey = pair.effectType.key,
            effectParam = pair.effectParam.coerceIn(0f, 1f),
            useBeats = pair.useBeats,
            durationMs = pair.durationMs.coerceIn(300L, 24_000L),
            beats = pair.beats.coerceIn(1f, 64f),
            cueOutMs = pair.cueOutMs.coerceAtLeast(0L),
            cueInMs = pair.cueInMs.coerceAtLeast(0L),
            matchBpm = pair.matchBpm
        )
    }
}

/**
 * Historial cronológico de reproducciones vinculadas a una canción.
 */
@Entity(
    tableName = "playback_history",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("songId"), Index("playedAt")]
)
data class PlaybackHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val songId: Long,
    val playedAt: Long = System.currentTimeMillis(),
    val listenedMs: Long = 0L
)

/**
 * Registro local de scrobbles offline exportable en formato .scrobbler.log y sincronizable opcionalmente con Last.fm.
 */
@Entity(
    tableName = "scrobbles",
    indices = [
        Index("playedAtEpochSec"),
        Index("syncStatus")
    ]
)
data class ScrobbleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val songId: Long = 0L,
    val artist: String,
    val album: String,
    val title: String,
    val trackNumber: Int = 0,
    val durationSeconds: Int,
    val playedAtEpochSec: Long,
    val rating: String = "L",
    val albumArtist: String = "",
    val sourceType: String = com.example.model.ScrobbleSourceType.LOCAL,
    val syncStatus: String = com.example.model.ScrobbleSyncStatus.LOCAL_ONLY,
    val retryCount: Int = 0,
    val lastError: String = "",
    val syncedAtEpochSec: Long = 0L
) {
    fun toDomain(): ScrobbleEntry = ScrobbleEntry(
        id = id,
        songId = songId,
        artist = artist,
        album = album,
        title = title,
        trackNumber = trackNumber,
        durationSeconds = durationSeconds,
        playedAtEpochSec = playedAtEpochSec,
        rating = rating,
        albumArtist = albumArtist,
        sourceType = sourceType,
        syncStatus = syncStatus,
        retryCount = retryCount,
        lastError = lastError,
        syncedAtEpochSec = syncedAtEpochSec
    )
}

/**
 * Cola persistente de acciones track.love / track.unlove pendientes cuando no hay red o permiso de red.
 */
@Entity(
    tableName = "pending_lastfm_actions",
    indices = [Index("createdAtEpochSec")]
)
data class PendingLastFmActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val actionType: String, // "LOVE" o "UNLOVE"
    val artist: String,
    val track: String,
    val createdAtEpochSec: Long,
    val retryCount: Int = 0,
    val lastError: String = ""
)

/**
 * Caché local en JSON para Actividad, Info de Artista/Álbum y Descubrir de Last.fm (vista sin conexión).
 */
@Entity(
    tableName = "lastfm_metadata_cache",
    indices = [Index("kind"), Index("updatedAtMs")]
)
data class LastFmCacheEntity(
    @PrimaryKey val cacheKey: String,
    val kind: String,
    val payloadJson: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Letras guardadas en base de datos local (descargadas opcionalmente desde LRCLIB o editadas por el usuario).
 */
@Entity(
    tableName = "saved_lyrics",
    indices = [
        Index(value = ["title", "artist"]),
        Index(value = ["updatedAt"])
    ]
)
data class SavedLyricsEntity(
    @PrimaryKey val songUri: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val rawLrc: String,
    val source: String = "lrclib",
    val isSynced: Boolean = true,
    val hasWordTiming: Boolean = false,
    val hasTranslation: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val qualityRank: Int = 1,
    val activeVersion: String = "ONLINE", // "LOCAL" | "ONLINE" | "ORIGINAL"
    val previousRawLrc: String = "",
    val previousSource: String = "",
    val previousQualityRank: Int = 0,
    val onlineRawLrc: String = "",
    val onlineSource: String = "",
    val onlineQualityRank: Int = 0
)

/**
 * Cola persistente de trabajos de búsqueda o auto-mejora de letras pendientes (sin red o limitados por ritmo).
 */
@Entity(
    tableName = "pending_lyrics_jobs",
    indices = [Index(value = ["nextRetryAtMs"])]
)
data class PendingLyricsJobEntity(
    @PrimaryKey val songUri: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val reason: String = "AUTO_SEARCH", // "AUTO_SEARCH" | "AUTO_UPGRADE"
    val attemptCount: Int = 0,
    val lastAttemptAtMs: Long = 0L,
    val nextRetryAtMs: Long = 0L,
    val lastError: String = ""
)

/**
 * Playlist inteligente persistida (predeterminada o creada por el usuario).
 */
@Entity(
    tableName = "smart_playlists",
    indices = [Index(value = ["name"], unique = true)]
)
data class SmartPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val matchAll: Boolean = true,
    val rulesJson: String,
    val sortBy: String = SmartSortBy.PLAY_COUNT_DESC.key,
    val limitCount: Int = 100,
    val isBuiltIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toDomain(): SmartPlaylist = SmartPlaylist(
        id = id,
        name = name,
        matchAll = matchAll,
        rules = SmartRuleCodec.decodeRules(rulesJson),
        sortBy = SmartSortBy.fromKey(sortBy),
        limitCount = limitCount,
        isBuiltIn = isBuiltIn,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(sp: SmartPlaylist): SmartPlaylistEntity = SmartPlaylistEntity(
            id = sp.id,
            name = sp.name,
            matchAll = sp.matchAll,
            rulesJson = SmartRuleCodec.encodeRules(sp.rules),
            sortBy = sp.sortBy.key,
            limitCount = sp.limitCount,
            isBuiltIn = sp.isBuiltIn,
            createdAt = sp.createdAt
        )
    }
}

data class TopArtistProjection(
    val artistName: String,
    val totalPlays: Int,
    val totalListenedMs: Long,
    val trackCount: Int,
    val representativeUri: String
) {
    fun toDomain(): TopArtistStat = TopArtistStat(
        artistName = artistName,
        totalPlays = totalPlays,
        totalListenedMs = totalListenedMs,
        trackCount = trackCount,
        representativeUri = representativeUri
    )
}

data class TopAlbumProjection(
    val albumName: String,
    val albumArtist: String,
    val totalPlays: Int,
    val totalListenedMs: Long,
    val trackCount: Int,
    val representativeUri: String
) {
    fun toDomain(): TopAlbumStat = TopAlbumStat(
        albumName = albumName,
        albumArtist = albumArtist,
        totalPlays = totalPlays,
        totalListenedMs = totalListenedMs,
        trackCount = trackCount,
        representativeUri = representativeUri
    )
}

data class ListeningAggregateProjection(
    val totalSongs: Int,
    val totalLibraryDurationMs: Long,
    val totalSizeBytes: Long,
    val totalPlays: Int,
    val totalListenedMs: Long,
    val playedUniqueSongs: Int
) {
    fun toDomain(): ListeningStatsSummary = ListeningStatsSummary(
        totalSongs = totalSongs,
        totalLibraryDurationMs = totalLibraryDurationMs,
        totalSizeBytes = totalSizeBytes,
        totalPlays = totalPlays,
        totalListenedMs = totalListenedMs,
        playedUniqueSongs = playedUniqueSongs
    )
}

data class HistoryRowProjection(
    val historyId: Long,
    val playedAt: Long,
    val listenedMs: Long,
    val songId: Long,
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
    val composer: String,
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
    val playCount: Int,
    val lastPlayedAt: Long,
    val totalPlayedMs: Long,
    val fileHash: String,
    val containerFormat: String = "",
    val codecName: String = "",
    val isPlayable: Boolean = true,
    val unsupportedReason: String? = null,
    val artistsJson: String = "[]",
    val artistDisplay: String = ""
) {
    fun toSong(): Song = Song(
        id = songId,
        uri = uri,
        fileName = fileName,
        folderPath = folderPath,
        folderUri = folderUri,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        year = year,
        genre = genre,
        composer = composer,
        trackNumber = trackNumber,
        discNumber = discNumber,
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        format = format,
        bitDepth = bitDepth,
        sampleRate = sampleRate,
        bitrateKbps = bitrateKbps,
        channels = channels,
        lrcUri = lrcUri,
        isSingle = isSingle,
        isFavorite = isFavorite,
        dateAdded = dateAdded,
        dateModified = dateModified,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
        totalPlayedMs = totalPlayedMs,
        fileHash = fileHash,
        containerFormat = containerFormat,
        codecName = codecName,
        isPlayable = isPlayable,
        unsupportedReason = unsupportedReason,
        artists = ArtistParser.decodeArtistsJson(artistsJson),
        artistDisplay = artistDisplay.ifBlank { artist }
    )
}

/**
 * Serializador JSON sin dependencias externas para bandas del ecualizador y exportación de presets.
 */
object EqPresetCodec {
    fun encodeBands(bands: List<EqBandConfig>): String {
        val arr = JSONArray()
        bands.forEach { b ->
            val obj = JSONObject()
            obj.put("i", b.index)
            obj.put("f", b.frequencyHz.toDouble())
            obj.put("g", b.gainDb.toDouble())
            obj.put("q", b.qFactor.toDouble())
            obj.put("t", b.filterType.name)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decodeBands(json: String): List<EqBandConfig> {
        val result = mutableListOf<EqBandConfig>()
        runCatching {
            val arr = JSONArray(json)
            for (idx in 0 until arr.length()) {
                val obj = arr.getJSONObject(idx)
                val type = runCatching {
                    BiquadFilterType.valueOf(obj.optString("t", BiquadFilterType.PEAKING.name))
                }.getOrDefault(BiquadFilterType.PEAKING)
                result += EqBandConfig(
                    index = obj.optInt("i", idx),
                    frequencyHz = obj.optDouble("f", 1000.0).toFloat(),
                    gainDb = obj.optDouble("g", 0.0).toFloat(),
                    qFactor = obj.optDouble("q", 1.41).toFloat(),
                    filterType = type
                )
            }
        }
        return result
    }

    fun exportPresetJson(preset: EqPreset): String {
        val obj = JSONObject()
        obj.put("zephyrEqVersion", 1)
        obj.put("name", preset.name)
        obj.put("mode", preset.mode.key)
        obj.put("bandCount", preset.bandCount)
        obj.put("basicBassDb", preset.basicBassDb.toDouble())
        obj.put("basicMidDb", preset.basicMidDb.toDouble())
        obj.put("basicTrebleDb", preset.basicTrebleDb.toDouble())
        obj.put("bassBoostPercent", preset.bassBoostPercent)
        obj.put("virtualizerPercent", preset.virtualizerPercent)
        obj.put("preampDb", preset.preampDb.toDouble())
        obj.put("limiterEnabled", preset.limiterEnabled)
        obj.put("balanceLr", preset.balanceLr.toDouble())
        obj.put("bands", JSONArray(encodeBands(preset.bands)))
        return obj.toString(2)
    }

    fun importPresetJson(rawJson: String): EqPreset? = runCatching {
        val obj = JSONObject(rawJson)
        val name = obj.getString("name").trim().ifBlank { "Importado" }
        val modeKey = obj.optString("mode", EqMode.ADVANCED.key)
        val bandsJson = obj.getJSONArray("bands").toString()
        val bands = decodeBands(bandsJson)
        if (bands.isEmpty()) return null
        EqPreset(
            name = name,
            isBuiltIn = false,
            mode = if (modeKey == EqMode.BASIC.key) EqMode.BASIC else EqMode.ADVANCED,
            bandCount = obj.optInt("bandCount", bands.size).coerceIn(10, 31),
            bands = bands,
            basicBassDb = obj.optDouble("basicBassDb", 0.0).toFloat(),
            basicMidDb = obj.optDouble("basicMidDb", 0.0).toFloat(),
            basicTrebleDb = obj.optDouble("basicTrebleDb", 0.0).toFloat(),
            bassBoostPercent = obj.optInt("bassBoostPercent", 0),
            virtualizerPercent = obj.optInt("virtualizerPercent", 0),
            preampDb = obj.optDouble("preampDb", 0.0).toFloat(),
            limiterEnabled = obj.optBoolean("limiterEnabled", true),
            balanceLr = obj.optDouble("balanceLr", 0.0).toFloat()
        )
    }.getOrNull()
}

data class HiddenPlaylistRef(
    val playlistId: Long,
    val position: Int
)

data class HiddenHistoryRef(
    val playedAt: Long,
    val listenedMs: Long
)

object HiddenSnapshotCodec {
    fun encodePlaylistRefs(refs: List<HiddenPlaylistRef>): String {
        val arr = JSONArray()
        refs.forEach { ref ->
            val obj = JSONObject()
            obj.put("playlistId", ref.playlistId)
            obj.put("position", ref.position)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decodePlaylistRefs(json: String): List<HiddenPlaylistRef> {
        if (json.isBlank()) return emptyList()
        val list = mutableListOf<HiddenPlaylistRef>()
        runCatching {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val pid = obj.optLong("playlistId", -1L)
                if (pid > 0L) {
                    list += HiddenPlaylistRef(
                        playlistId = pid,
                        position = obj.optInt("position", 0)
                    )
                }
            }
        }
        return list
    }

    fun encodeHistoryRefs(refs: List<HiddenHistoryRef>): String {
        val arr = JSONArray()
        refs.forEach { ref ->
            val obj = JSONObject()
            obj.put("playedAt", ref.playedAt)
            obj.put("listenedMs", ref.listenedMs)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decodeHistoryRefs(json: String): List<HiddenHistoryRef> {
        if (json.isBlank()) return emptyList()
        val list = mutableListOf<HiddenHistoryRef>()
        runCatching {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val playedAt = obj.optLong("playedAt", 0L)
                if (playedAt > 0L) {
                    list += HiddenHistoryRef(
                        playedAt = playedAt,
                        listenedMs = obj.optLong("listenedMs", 0L)
                    )
                }
            }
        }
        return list
    }
}

/**
 * Canciones ocultadas ("Quitar de la app") con instantánea completa de metadatos y membresías
 * para restaurar sin reescaneo y evitar su reaparición en futuros escaneos SAF.
 */
@Entity(
    tableName = "hidden_songs",
    indices = [
        Index(value = ["uri"], unique = true),
        Index(value = ["hiddenAt"])
    ]
)
data class HiddenSongEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val originalSongId: Long = 0L,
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
    val lrcUri: String? = null,
    val isSingle: Boolean = false,
    val isFavorite: Boolean = false,
    val dateAdded: Long = 0L,
    val dateModified: Long = 0L,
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
    val playlistRefsJson: String = "[]",
    val historyRefsJson: String = "[]",
    val hiddenAt: Long = System.currentTimeMillis(),
    val artistsJson: String = "[]",
    val artistDisplay: String = ""
) {
    fun toSongEntity(overrideId: Long = 0L): SongEntity = SongEntity(
        id = overrideId,
        uri = uri,
        fileName = fileName,
        folderPath = folderPath,
        folderUri = folderUri,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        year = year,
        genre = genre,
        composer = composer,
        trackNumber = trackNumber,
        discNumber = discNumber,
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        format = format,
        bitDepth = bitDepth,
        sampleRate = sampleRate,
        bitrateKbps = bitrateKbps,
        channels = channels,
        lrcUri = lrcUri,
        isSingle = isSingle,
        isFavorite = isFavorite,
        dateAdded = dateAdded,
        dateModified = dateModified,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
        totalPlayedMs = totalPlayedMs,
        fileHash = fileHash,
        containerFormat = containerFormat,
        codecName = codecName,
        isPlayable = isPlayable,
        unsupportedReason = unsupportedReason,
        lastPlaybackError = lastPlaybackError,
        lastPlaybackErrorAt = lastPlaybackErrorAt,
        artistsJson = artistsJson,
        artistDisplay = artistDisplay
    )

    fun toDomainSong(): Song = toSongEntity(overrideId = originalSongId).toDomain()

    companion object {
        fun fromSongEntity(
            song: SongEntity,
            playlistRefs: List<HiddenPlaylistRef> = emptyList(),
            historyRefs: List<HiddenHistoryRef> = emptyList(),
            hiddenAt: Long = System.currentTimeMillis()
        ): HiddenSongEntity = HiddenSongEntity(
            originalSongId = song.id,
            uri = song.uri,
            fileName = song.fileName,
            folderPath = song.folderPath,
            folderUri = song.folderUri,
            title = song.title,
            artist = song.artist,
            album = song.album,
            albumArtist = song.albumArtist,
            year = song.year,
            genre = song.genre,
            composer = song.composer,
            trackNumber = song.trackNumber,
            discNumber = song.discNumber,
            durationMs = song.durationMs,
            sizeBytes = song.sizeBytes,
            format = song.format,
            bitDepth = song.bitDepth,
            sampleRate = song.sampleRate,
            bitrateKbps = song.bitrateKbps,
            channels = song.channels,
            lrcUri = song.lrcUri,
            isSingle = song.isSingle,
            isFavorite = song.isFavorite,
            dateAdded = song.dateAdded,
            dateModified = song.dateModified,
            playCount = song.playCount,
            lastPlayedAt = song.lastPlayedAt,
            totalPlayedMs = song.totalPlayedMs,
            fileHash = song.fileHash,
            containerFormat = song.containerFormat,
            codecName = song.codecName,
            isPlayable = song.isPlayable,
            unsupportedReason = song.unsupportedReason,
            lastPlaybackError = song.lastPlaybackError,
            lastPlaybackErrorAt = song.lastPlaybackErrorAt,
            playlistRefsJson = HiddenSnapshotCodec.encodePlaylistRefs(playlistRefs),
            historyRefsJson = HiddenSnapshotCodec.encodeHistoryRefs(historyRefs),
            hiddenAt = hiddenAt,
            artistsJson = song.artistsJson,
            artistDisplay = song.artistDisplay
        )
    }
}

/**
 * Familia tipográfica registrada en Room (Sistema, Incluida, Importada o Descargada de Fontsource).
 */
@Entity(
    tableName = "font_families",
    indices = [
        Index("originKey"),
        Index("isFavorite"),
        Index("createdAt")
    ]
)
data class FontFamilyEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val familyName: String,
    val originKey: String,
    val category: String = "sans-serif",
    val subsetsCsv: String = "latin",
    val weightsCsv: String = "400",
    val supportsItalic: Boolean = false,
    val isVariable: Boolean = false,
    val axesJson: String = "[]",
    val isFavorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val sizeBytes: Long = 0L,
    val sourceUrl: String = "",
    val licenseName: String = "SIL OFL 1.1",
    val licenseUrl: String = ""
) {
    fun toDomain(variants: List<FontVariantEntity> = emptyList()): FontFamilyRecord = FontFamilyRecord(
        id = id,
        displayName = displayName,
        familyName = familyName,
        origin = FontOrigin.fromKey(originKey),
        category = category,
        subsets = subsetsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("latin") },
        weights = weightsCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.sorted().ifEmpty { listOf(400) },
        supportsItalic = supportsItalic,
        isVariable = isVariable,
        axes = TypographySettingsCodec.decodeAxes(axesJson),
        isFavorite = isFavorite,
        createdAt = createdAt,
        sizeBytes = sizeBytes,
        sourceUrl = sourceUrl,
        licenseName = licenseName,
        licenseUrl = licenseUrl,
        variants = variants.map { it.toDomain() }
    )

    companion object {
        fun fromDomain(record: FontFamilyRecord): FontFamilyEntity = FontFamilyEntity(
            id = record.id,
            displayName = record.displayName,
            familyName = record.familyName,
            originKey = record.origin.key,
            category = record.category,
            subsetsCsv = record.subsets.joinToString(","),
            weightsCsv = record.weights.distinct().sorted().joinToString(",").ifBlank { "400" },
            supportsItalic = record.supportsItalic,
            isVariable = record.isVariable,
            axesJson = TypographySettingsCodec.encodeAxes(record.axes),
            isFavorite = record.isFavorite,
            createdAt = record.createdAt,
            sizeBytes = record.sizeBytes,
            sourceUrl = record.sourceUrl,
            licenseName = record.licenseName,
            licenseUrl = record.licenseUrl
        )
    }
}

/**
 * Variante individual (.ttf / .otf / .ttc o recurso res/font) perteneciente a una familia tipográfica.
 */
@Entity(
    tableName = "font_variants",
    foreignKeys = [
        ForeignKey(
            entity = FontFamilyEntity::class,
            parentColumns = ["id"],
            childColumns = ["familyId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("familyId"),
        Index(value = ["familyId", "weight", "isItalic", "subset"], unique = false)
    ]
)
data class FontVariantEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val familyId: String,
    val weight: Int = 400,
    val isItalic: Boolean = false,
    val subset: String = "latin",
    val filePath: String? = null,
    val assetResName: String? = null,
    val sizeBytes: Long = 0L
) {
    fun toDomain(): FontVariantInfo = FontVariantInfo(
        id = id,
        familyId = familyId,
        weight = weight,
        isItalic = isItalic,
        subset = subset,
        filePath = filePath,
        assetResName = assetResName,
        sizeBytes = sizeBytes
    )

    companion object {
        fun fromDomain(v: FontVariantInfo): FontVariantEntity = FontVariantEntity(
            id = v.id,
            familyId = v.familyId,
            weight = v.weight,
            isItalic = v.isItalic,
            subset = v.subset,
            filePath = v.filePath,
            assetResName = v.assetResName,
            sizeBytes = v.sizeBytes
        )
    }
}

data class FontFamilyWithVariants(
    @Embedded val family: FontFamilyEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "familyId"
    )
    val variants: List<FontVariantEntity>
)

/**
 * Calificación offline por canción identificada mediante clave estable (SHA-256 de metadatos+duración)
 * y respaldada por URI para sobrevivir reescaneos, movimientos de archivo y ocultamiento.
 */
@Entity(
    tableName = "song_ratings",
    indices = [
        Index(value = ["fallbackUri"]),
        Index(value = ["rating"]),
        Index(value = ["ratedAtMs"])
    ]
)
data class SongRatingEntity(
    @PrimaryKey val stableKey: String,
    val fallbackUri: String,
    val rating: Float,
    val ratedAtMs: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long
) {
    fun toDomain(): SongRating = SongRating(
        stableKey = stableKey,
        fallbackUri = fallbackUri,
        rating = rating,
        ratedAtMs = ratedAtMs,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs
    )

    companion object {
        fun fromDomain(domain: SongRating): SongRatingEntity = SongRatingEntity(
            stableKey = domain.stableKey,
            fallbackUri = domain.fallbackUri,
            rating = domain.rating,
            ratedAtMs = domain.ratedAtMs,
            title = domain.title,
            artist = domain.artist,
            album = domain.album,
            durationMs = domain.durationMs
        )
    }
}

/**
 * Caché local en Room para valoraciones comunitarias (MusicBrainz/Discogs) y popularidad (Last.fm).
 */
@Entity(
    tableName = "online_ratings_cache",
    indices = [
        Index(value = ["targetType"]),
        Index(value = ["stableKey"]),
        Index(value = ["fetchedAtMs"]),
        Index(value = ["mbRating"]),
        Index(value = ["discogsRating"])
    ]
)
data class OnlineRatingCacheEntity(
    @PrimaryKey val cacheKey: String,
    val targetType: String,
    val stableKey: String,
    val displayTitle: String,
    val displayArtist: String,
    val displayAlbum: String = "",
    val mbId: String = "",
    val mbMatchedLabel: String = "",
    val mbRating: Float? = null,
    val mbVoteCount: Int = 0,
    val mbTagsJson: String = "[]",
    val mbGenresJson: String = "[]",
    val mbAmbiguous: Boolean = false,
    val lastFmListeners: Long? = null,
    val lastFmPlayCount: Long? = null,
    val lastFmTagsJson: String = "[]",
    val lastFmUrl: String = "",
    val discogsReleaseId: String = "",
    val discogsMatchedLabel: String = "",
    val discogsRating: Float? = null,
    val discogsVoteCount: Int = 0,
    val discogsAmbiguous: Boolean = false,
    val candidatesJson: String = "[]",
    val manualOverrideMbId: String = "",
    val manualOverrideDiscogsId: String = "",
    val fetchedAtMs: Long = 0L,
    val lastError: String = ""
) {
    fun toDomain(): OnlineRatingRecord = OnlineRatingRecord(
        cacheKey = cacheKey,
        targetType = OnlineRatingTargetType.fromKey(targetType),
        stableKey = stableKey,
        displayTitle = displayTitle,
        displayArtist = displayArtist,
        displayAlbum = displayAlbum,
        mbId = mbId,
        mbMatchedLabel = mbMatchedLabel,
        mbRating = mbRating,
        mbVoteCount = mbVoteCount,
        mbTags = OnlineMatchCandidateCodec.decodeStringList(mbTagsJson),
        mbGenres = OnlineMatchCandidateCodec.decodeStringList(mbGenresJson),
        mbAmbiguous = mbAmbiguous,
        lastFmListeners = lastFmListeners,
        lastFmPlayCount = lastFmPlayCount,
        lastFmTags = OnlineMatchCandidateCodec.decodeStringList(lastFmTagsJson),
        lastFmUrl = lastFmUrl,
        discogsReleaseId = discogsReleaseId,
        discogsMatchedLabel = discogsMatchedLabel,
        discogsRating = discogsRating,
        discogsVoteCount = discogsVoteCount,
        discogsAmbiguous = discogsAmbiguous,
        candidates = OnlineMatchCandidateCodec.decodeList(candidatesJson),
        manualOverrideMbId = manualOverrideMbId,
        manualOverrideDiscogsId = manualOverrideDiscogsId,
        fetchedAtMs = fetchedAtMs,
        lastError = lastError
    )

    companion object {
        fun fromDomain(record: OnlineRatingRecord): OnlineRatingCacheEntity = OnlineRatingCacheEntity(
            cacheKey = record.cacheKey,
            targetType = record.targetType.key,
            stableKey = record.stableKey,
            displayTitle = record.displayTitle,
            displayArtist = record.displayArtist,
            displayAlbum = record.displayAlbum,
            mbId = record.mbId,
            mbMatchedLabel = record.mbMatchedLabel,
            mbRating = record.mbRating,
            mbVoteCount = record.mbVoteCount,
            mbTagsJson = OnlineMatchCandidateCodec.encodeStringList(record.mbTags),
            mbGenresJson = OnlineMatchCandidateCodec.encodeStringList(record.mbGenres),
            mbAmbiguous = record.mbAmbiguous,
            lastFmListeners = record.lastFmListeners,
            lastFmPlayCount = record.lastFmPlayCount,
            lastFmTagsJson = OnlineMatchCandidateCodec.encodeStringList(record.lastFmTags),
            lastFmUrl = record.lastFmUrl,
            discogsReleaseId = record.discogsReleaseId,
            discogsMatchedLabel = record.discogsMatchedLabel,
            discogsRating = record.discogsRating,
            discogsVoteCount = record.discogsVoteCount,
            discogsAmbiguous = record.discogsAmbiguous,
            candidatesJson = OnlineMatchCandidateCodec.encodeList(record.candidates),
            manualOverrideMbId = record.manualOverrideMbId,
            manualOverrideDiscogsId = record.manualOverrideDiscogsId,
            fetchedAtMs = record.fetchedAtMs,
            lastError = record.lastError
        )
    }
}

/**
 * Registro persistente de reparaciones de acentos/codificación aplicadas "solo en la app".
 * Permite conservar el texto reparado tras reescaneos y deshacer cada cambio de forma segura.
 */
@Entity(
    tableName = "tag_text_fixes",
    indices = [
        Index(value = ["songId", "fieldName"], unique = true),
        Index(value = ["isApplied"]),
        Index(value = ["fixedAtMs"])
    ]
)
data class TagTextFixEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val songId: Long,
    val fieldName: String,
    val originalValue: String,
    val fixedValue: String,
    val fixedAtMs: Long = System.currentTimeMillis(),
    val isApplied: Boolean = true
)

/**
 * Tabla puente canción ↔ artista para agrupar artistas múltiples por separado sin alterar el texto visible.
 */
@Entity(
    tableName = "song_artists",
    primaryKeys = ["songId", "artistName", "role"],
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["songId"]),
        Index(value = ["artistName"])
    ]
)
data class SongArtistEntity(
    val songId: Long,
    val artistName: String,
    val role: String = ArtistParser.ROLE_PRIMARY
)

/**
 * Clasificación persistente de lanzamientos (Álbum vs EP) con precedencia MANUAL > TAG > AUTO.
 */
@Entity(
    tableName = "album_release_types",
    indices = [
        Index(value = ["type"]),
        Index(value = ["source"])
    ]
)
data class AlbumReleaseTypeEntity(
    @PrimaryKey val albumKey: String,
    val albumName: String,
    val albumArtist: String,
    val type: String,
    val source: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)


