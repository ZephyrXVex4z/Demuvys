package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.documentfile.provider.DocumentFile
import com.example.data.coil.AudioArtworkFetcher
import com.example.data.db.EqPresetDao
import com.example.data.db.FolderDao
import com.example.data.db.HiddenHistoryRef
import com.example.data.db.HiddenPlaylistRef
import com.example.data.db.HiddenSnapshotCodec
import com.example.data.db.HiddenSongDao
import com.example.data.db.HiddenSongEntity
import com.example.data.memory.UiMemoryStore
import com.example.data.db.PendingLyricsDao
import com.example.data.db.PlaybackHistoryDao
import com.example.data.db.PlaybackHistoryEntity
import com.example.data.db.PlaylistDao
import com.example.data.db.PlaylistEntity
import com.example.data.db.PlaylistSongCrossRef
import com.example.data.db.PlaylistTransitionDao
import com.example.data.db.PlaylistTransitionEntity
import com.example.data.db.SavedLyricsDao
import com.example.data.db.SavedLyricsEntity
import com.example.data.db.ScrobbleDao
import com.example.data.db.ScrobbleEntity
import com.example.data.db.SmartPlaylistDao
import com.example.data.db.SmartPlaylistEntity
import com.example.data.db.SongDao
import com.example.data.db.SongEntity
import com.example.data.db.SongQueryBuilder
import com.example.data.db.SongRatingDao
import com.example.data.db.SongRatingEntity
import com.example.data.db.AlbumReleaseTypeDao
import com.example.data.db.AlbumReleaseTypeEntity
import com.example.data.db.SongArtistDao
import com.example.data.db.SongArtistEntity
import com.example.data.db.TagTextFixDao
import com.example.data.db.TagTextFixEntity
import com.example.data.db.ZephyrDatabase
import com.example.model.ArtistGroupingMode
import com.example.model.ArtistParser
import com.example.model.EpAutoDetectMode
import com.example.model.EpSuggestion
import com.example.model.ReleaseType
import com.example.model.ReleaseTypeDetector
import com.example.model.ReleaseTypeSource
import com.example.model.TagRewriteSummary
import com.example.model.TagTextIssueReport
import com.example.text.Id3WriteVersion
import com.example.text.TextEncodingFixer
import com.example.model.ScrobbleEntry
import com.example.model.ScrobblerLogFormatter
import com.example.data.scanner.AudioHeaderParser
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.BatchAudioMetadataEdit
import com.example.data.scanner.CoverArtUpdate
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.ScanProgressState
import com.example.data.scanner.TagEditOutcome
import com.example.data.preferences.SettingsRepository
import com.example.model.DecoderPreference
import com.example.model.LyricsQualityType
import com.example.model.LyricsVersionChoice
import com.example.model.OnlineLyricsMode
import com.example.model.AlbumSummary
import com.example.model.ArtistSummary
import com.example.model.GenreSummary
import com.example.model.ListeningStatsSummary
import com.example.lyrics.BatchLyricsImportItem
import com.example.lyrics.BatchLyricsImportReport
import com.example.lyrics.BatchLyricsImportStatus
import com.example.lyrics.LyricsFileFormat
import com.example.lyrics.LyricsFilenameMatcher
import com.example.lyrics.LyricsFormatParser
import com.example.lyrics.LyricsImportPreview
import com.example.lyrics.LyricsParseResult
import com.example.model.LrcDocument
import com.example.model.LrcParser
import com.example.model.MusicFolder
import com.example.model.PlaybackHistoryEntry
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import com.example.model.RatingActionResult
import com.example.model.RatingBatchResult
import com.example.model.RatingFilter
import com.example.model.RatingKeyHelper
import com.example.model.RatingLookup
import com.example.model.RatingSettings
import com.example.model.RatingStatsSummary
import com.example.model.SmartPlaylist
import com.example.model.SmartPlaylistEvaluator
import com.example.model.Song
import com.example.model.SongRating
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.TopAlbumStat
import com.example.model.TopArtistStat
import kotlinx.coroutines.flow.flowOf
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LyricsResolutionResult(
    val document: LrcDocument = LrcDocument(),
    val rawText: String? = null,
    val qualityType: LyricsQualityType = LyricsQualityType.NONE,
    val sourceLabel: String = "",
    val activeVersion: LyricsVersionChoice? = null,
    val availableVersions: Set<LyricsVersionChoice> = emptySet(),
    val localQualityType: LyricsQualityType = LyricsQualityType.NONE,
    val onlineQualityType: LyricsQualityType = LyricsQualityType.NONE,
    val originalQualityType: LyricsQualityType = LyricsQualityType.NONE,
    val onlineSourceLabel: String = ""
)

/**
 * Objetivo de eliminación física (puede originarse en la biblioteca activa o en Canciones ocultas).
 */
data class AudioDeleteTarget(
    val song: Song,
    val hiddenEntityId: Long? = null
)

/**
 * Resultado detallado por archivo al ejecutar "Eliminar archivo".
 */
data class SongDeleteResult(
    val song: Song,
    val fileName: String,
    val folderPath: String,
    val uri: String,
    val deleted: Boolean,
    val lrcDeleted: Boolean = false,
    val errorReason: String? = null,
    val canOfferHideFallback: Boolean = false
)

/**
 * Resultado consolidado de eliminación física de uno o más archivos de audio.
 */
data class BatchDeleteResult(
    val results: List<SongDeleteResult>,
    val deletedUris: Set<String>
) {
    val totalCount: Int get() = results.size
    val deletedCount: Int get() = results.count { it.deleted }
    val failedCount: Int get() = results.count { !it.deleted }
    val failedSongsForHideFallback: List<Song>
        get() = results.filter { !it.deleted && it.canOfferHideFallback }.map { it.song }
}

/**
 * Resultado de re-evaluar las canciones marcadas como no reproducibles mediante [AudioHeaderParser].
 */
data class ResetPlayabilityReport(
    val evaluatedCount: Int = 0,
    val restoredCount: Int = 0,
    val stillUnsupportedCount: Int = 0,
    val inaccessibleCount: Int = 0
)

/**
 * Repositorio central de la biblioteca musical local (Room + SAF Scanner + Historial + Playlists Inteligentes + Editor de Metadatos + LRC).
 */
class LibraryRepository(
    private val context: Context,
    private val songDao: SongDao,
    private val folderDao: FolderDao,
    private val playlistDao: PlaylistDao,
    private val playbackHistoryDao: PlaybackHistoryDao,
    private val smartPlaylistDao: SmartPlaylistDao,
    private val scanner: LibraryScanner,
    private val tagEditor: AudioTagEditor,
    private val scrobbleDao: ScrobbleDao? = null,
    private val savedLyricsDao: SavedLyricsDao? = null,
    private val onlineLyricsRepository: OnlineLyricsRepository? = null,
    private val lastFmRepository: LastFmRepository? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val hiddenSongDao: HiddenSongDao? = null,
    private val eqPresetDao: EqPresetDao? = null,
    private val pendingLyricsDao: PendingLyricsDao? = null,
    private val songRatingDao: SongRatingDao? = null,
    private val playlistTransitionDao: PlaylistTransitionDao? = null,
    private val uiMemoryStore: UiMemoryStore? = null,
    private val tagTextFixDao: TagTextFixDao? = null,
    private val songArtistDao: SongArtistDao? = null,
    private val albumReleaseTypeDao: AlbumReleaseTypeDao? = null
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val scanState: StateFlow<ScanProgressState> = scanner.scanState

    init {
        repoScope.launch {
            runCatching {
                ZephyrDatabase.ensureDefaultSmartPlaylistsSeeded(smartPlaylistDao)
            }
        }
    }

    fun observeSongCount(): Flow<Int> = songDao.observeSongCount()

    /** Paginación Room para bibliotecas de +10,000 canciones sin consumo excesivo de RAM. */
    fun pagingSongs(
        searchQuery: String,
        sortField: SortField,
        sortOrder: SortOrder
    ): Flow<PagingData<Song>> {
        val query = SongQueryBuilder.buildQuery(searchQuery, sortField, sortOrder)
        return Pager(
            config = PagingConfig(
                pageSize = 60,
                prefetchDistance = 24,
                enablePlaceholders = false
            ),
            pagingSourceFactory = { songDao.pagingSongs(query) }
        ).flow.map { pagingData -> pagingData.map { it.toDomain() } }
    }

    fun observeSongsSorted(
        searchQuery: String,
        sortField: SortField,
        sortOrder: SortOrder
    ): Flow<List<Song>> {
        val query = SongQueryBuilder.buildQuery(searchQuery, sortField, sortOrder)
        return songDao.observeSongsSorted(query).map { list -> list.map { it.toDomain() } }
    }

    fun observeAllRatings(): Flow<List<SongRating>> =
        songRatingDao?.observeAll()?.map { list -> list.map { it.toDomain() } }
            ?: flowOf(emptyList())

    fun observeRatingLookup(): Flow<RatingLookup> =
        observeAllRatings().map { RatingLookup(it) }

    suspend fun getRatingLookupSnapshot(): RatingLookup = withContext(Dispatchers.IO) {
        RatingLookup(songRatingDao?.getAllSnapshot()?.map { it.toDomain() } ?: emptyList())
    }

    fun filterAndSortSongsByRating(
        songs: List<Song>,
        sortField: SortField,
        sortOrder: SortOrder,
        ratingFilter: RatingFilter,
        ratingLookup: RatingLookup
    ): List<Song> {
        val filtered = if (ratingFilter == RatingFilter.ALL) {
            songs
        } else {
            songs.filter { ratingFilter.matches(ratingLookup.ratingFor(it)) }
        }
        if (sortField != SortField.RATING) return filtered
        return if (sortOrder == SortOrder.DESC) {
            filtered.sortedWith(
                compareByDescending<Song> { ratingLookup.ratingFor(it) }
                    .thenBy { it.title.lowercase() }
            )
        } else {
            filtered.sortedWith(
                compareBy<Song> { ratingLookup.ratingFor(it) }
                    .thenBy { it.title.lowercase() }
            )
        }
    }

    fun observeAlbums(searchQuery: String): Flow<List<AlbumSummary>> {
        val releaseTypesFlow = albumReleaseTypeDao?.observeAll() ?: flowOf(emptyList())
        val epSettingsFlow = settingsRepository?.settingsFlow
            ?.map { it.epSettings }
            ?.distinctUntilChanged()
            ?: flowOf(com.example.model.EpSettings())
        return combine(
            songDao.observeAllSongs(),
            releaseTypesFlow,
            epSettingsFlow
        ) { allSongs, releaseRows, epSettings ->
            buildReleaseSummaries(
                allSongs = allSongs,
                releaseRows = releaseRows,
                searchQuery = searchQuery,
                onlyEps = false,
                includeEpsInAlbums = epSettings.showEpsInAlbums,
                autoMode = epSettings.autoDetectMode
            )
        }
    }

    fun observeEps(searchQuery: String): Flow<List<AlbumSummary>> {
        val releaseTypesFlow = albumReleaseTypeDao?.observeAll() ?: flowOf(emptyList())
        val epSettingsFlow = settingsRepository?.settingsFlow
            ?.map { it.epSettings }
            ?.distinctUntilChanged()
            ?: flowOf(com.example.model.EpSettings())
        return combine(
            songDao.observeAllSongs(),
            releaseTypesFlow,
            epSettingsFlow
        ) { allSongs, releaseRows, epSettings ->
            buildReleaseSummaries(
                allSongs = allSongs,
                releaseRows = releaseRows,
                searchQuery = searchQuery,
                onlyEps = true,
                includeEpsInAlbums = true,
                autoMode = epSettings.autoDetectMode
            )
        }
    }

    fun observeAlbumReleaseTypes(): Flow<Map<String, Pair<ReleaseType, ReleaseTypeSource>>> =
        (albumReleaseTypeDao?.observeAll() ?: flowOf(emptyList())).map { rows ->
            rows.associate { row ->
                row.albumKey to (ReleaseType.fromId(row.type) to ReleaseTypeSource.fromId(row.source))
            }
        }

    fun observeEpSuggestions(): Flow<List<EpSuggestion>> {
        val releaseTypesFlow = albumReleaseTypeDao?.observeAll() ?: flowOf(emptyList())
        val epSettingsFlow = settingsRepository?.settingsFlow
            ?.map { it.epSettings }
            ?.distinctUntilChanged()
            ?: flowOf(com.example.model.EpSettings())
        return combine(
            songDao.observeAllSongs(),
            releaseTypesFlow,
            epSettingsFlow
        ) { allSongs, releaseRows, epSettings ->
            if (epSettings.autoDetectMode != EpAutoDetectMode.DURATION) {
                return@combine emptyList()
            }
            val existingByKey = releaseRows.associateBy { it.albumKey }
            allSongs
                .filter { !it.isSingle }
                .groupBy { it.album }
                .mapNotNull { (albumName, tracks) ->
                    if (tracks.isEmpty()) return@mapNotNull null
                    val albumArtistRaw = tracks.firstOrNull { ArtistParser.isMeaningfulArtist(it.albumArtist) }?.albumArtist
                        ?: tracks.firstOrNull()?.artist.orEmpty()
                    val key = ReleaseTypeDetector.buildAlbumKey(albumArtistRaw, albumName)
                    if (key in epSettings.dismissedSuggestionKeys) return@mapNotNull null
                    val existing = existingByKey[key]
                    if (existing != null && ReleaseType.fromId(existing.type) == ReleaseType.EP) return@mapNotNull null
                    if (existing != null && ReleaseTypeSource.fromId(existing.source) == ReleaseTypeSource.MANUAL) return@mapNotNull null
                    val totalDur = tracks.sumOf { it.durationMs.coerceAtLeast(0L) }
                    if (!ReleaseTypeDetector.isDurationSuggestion(tracks.size, totalDur, epSettings.autoDetectMode)) {
                        return@mapNotNull null
                    }
                    val displayArtist = ArtistParser.resolveAlbumDisplayArtist(
                        albumArtist = tracks.firstOrNull { ArtistParser.isMeaningfulArtist(it.albumArtist) }?.albumArtist,
                        distinctSongArtists = tracks.flatMap {
                            ArtistParser.decodeArtistsJson(it.artistsJson).ifEmpty { listOf(it.artistDisplay.ifBlank { it.artist }) }
                        },
                        fallbackSongArtist = albumArtistRaw,
                        fileName = tracks.first().fileName,
                        folderPath = tracks.first().folderPath
                    )
                    EpSuggestion(
                        albumKey = key,
                        albumName = albumName,
                        albumArtist = displayArtist,
                        trackCount = tracks.size,
                        totalDurationMs = totalDur,
                        reason = "${tracks.size} canciones · ${ReleaseTypeDetector.formatDurationSummary(totalDur)}",
                        artworkUri = tracks.minByOrNull { it.trackNumber }?.uri
                    )
                }
                .sortedBy { it.albumName.lowercase() }
        }
    }

    suspend fun moveAlbumToEp(albumName: String, albumArtist: String) = withContext(Dispatchers.IO) {
        val dao = albumReleaseTypeDao ?: return@withContext
        val key = ReleaseTypeDetector.buildAlbumKey(albumArtist, albumName)
        dao.upsert(
            AlbumReleaseTypeEntity(
                albumKey = key,
                albumName = albumName.trim(),
                albumArtist = albumArtist.trim(),
                type = ReleaseType.EP.id,
                source = ReleaseTypeSource.MANUAL.id,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun removeAlbumFromEp(albumName: String, albumArtist: String) = withContext(Dispatchers.IO) {
        val dao = albumReleaseTypeDao ?: return@withContext
        val key = ReleaseTypeDetector.buildAlbumKey(albumArtist, albumName)
        dao.upsert(
            AlbumReleaseTypeEntity(
                albumKey = key,
                albumName = albumName.trim(),
                albumArtist = albumArtist.trim(),
                type = ReleaseType.ALBUM.id,
                source = ReleaseTypeSource.MANUAL.id,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun dismissEpSuggestion(albumKey: String) {
        settingsRepository?.updateEpSettings { current ->
            current.copy(dismissedSuggestionKeys = current.dismissedSuggestionKeys + albumKey)
        }
    }

    private fun buildReleaseSummaries(
        allSongs: List<SongEntity>,
        releaseRows: List<AlbumReleaseTypeEntity>,
        searchQuery: String,
        onlyEps: Boolean,
        includeEpsInAlbums: Boolean,
        autoMode: EpAutoDetectMode = EpAutoDetectMode.TAG_OR_NAME
    ): List<AlbumSummary> {
        val releaseByKey = releaseRows.associateBy { it.albumKey }
        val q = searchQuery.trim().lowercase()
        return allSongs
            .filter { !it.isSingle }
            .groupBy { it.album }
            .mapNotNull { (albumName, tracks) ->
                if (tracks.isEmpty()) return@mapNotNull null
                val rawAlbumArtist = tracks.firstOrNull { ArtistParser.isMeaningfulArtist(it.albumArtist) }?.albumArtist.orEmpty()
                val keyWithAlbumArtist = ReleaseTypeDetector.buildAlbumKey(rawAlbumArtist, albumName)
                val fallbackArtist = tracks.firstOrNull { ArtistParser.isMeaningfulArtist(it.artist) }?.artist.orEmpty()
                val keyFallback = ReleaseTypeDetector.buildAlbumKey(fallbackArtist, albumName)
                val row = releaseByKey[keyWithAlbumArtist]
                    ?: releaseByKey[keyFallback]
                    ?: releaseRows.firstOrNull { it.albumName.equals(albumName, ignoreCase = true) }

                val detectedByName = if (row == null && ReleaseTypeDetector.hasEpNameSuffix(albumName) && autoMode != EpAutoDetectMode.NEVER) {
                    ReleaseType.EP to ReleaseTypeSource.AUTO
                } else null

                val releaseType = when {
                    row != null -> ReleaseType.fromId(row.type)
                    detectedByName != null -> detectedByName.first
                    else -> ReleaseType.ALBUM
                }
                val releaseSource = when {
                    row != null -> ReleaseTypeSource.fromId(row.source)
                    detectedByName != null -> detectedByName.second
                    else -> ReleaseTypeSource.AUTO
                }

                if (onlyEps && releaseType != ReleaseType.EP) return@mapNotNull null
                if (!onlyEps && !includeEpsInAlbums && releaseType == ReleaseType.EP) return@mapNotNull null

                val distinctArtists = tracks.flatMap { entity ->
                    ArtistParser.decodeArtistsJson(entity.artistsJson)
                        .ifEmpty { listOf(entity.artistDisplay.ifBlank { entity.artist }) }
                }.map { it.trim() }.filter { ArtistParser.isMeaningfulArtist(it) }.distinctBy { it.lowercase() }

                val resolvedAlbumArtist = ArtistParser.resolveAlbumDisplayArtist(
                    albumArtist = rawAlbumArtist.ifBlank { null },
                    distinctSongArtists = distinctArtists,
                    fallbackSongArtist = fallbackArtist,
                    fileName = tracks.first().fileName,
                    folderPath = tracks.first().folderPath
                )

                if (q.isNotEmpty()) {
                    val matches = albumName.lowercase().contains(q) ||
                        resolvedAlbumArtist.lowercase().contains(q) ||
                        distinctArtists.any { it.lowercase().contains(q) }
                    if (!matches) return@mapNotNull null
                }

                AlbumSummary(
                    albumName = albumName,
                    albumArtist = resolvedAlbumArtist,
                    year = tracks.maxOfOrNull { it.year } ?: 0,
                    trackCount = tracks.size,
                    representativeUri = tracks.minOfOrNull { it.uri } ?: tracks.first().uri,
                    totalDurationMs = tracks.sumOf { it.durationMs.coerceAtLeast(0L) },
                    releaseType = releaseType,
                    releaseTypeSource = releaseSource,
                    distinctArtistNames = distinctArtists
                )
            }
            .sortedBy { it.albumName.lowercase() }
    }

    fun observeAlbumSongs(albumName: String): Flow<List<Song>> =
        songDao.observeAlbumSongs(albumName).map { list -> list.map { it.toDomain() } }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeArtists(searchQuery: String): Flow<List<ArtistSummary>> {
        val groupingFlow = settingsRepository?.settingsFlow
            ?.map { it.artistSettings.groupingMode }
            ?.distinctUntilChanged()
            ?: flowOf(ArtistGroupingMode.SEPARATE)
        return groupingFlow.flatMapLatest { mode ->
            val dao = songArtistDao
            if (mode == ArtistGroupingMode.SEPARATE && dao != null) {
                dao.observeSeparateArtists(searchQuery).map { list ->
                    if (list.isNotEmpty()) {
                        list.map { it.toDomain() }
                    } else {
                        emptyList()
                    }
                }.combine(songDao.observeArtists(searchQuery)) { separate, legacy ->
                    if (separate.isNotEmpty()) separate else legacy.map { it.toDomain() }
                }
            } else {
                songDao.observeArtists(searchQuery).map { list -> list.map { it.toDomain() } }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeArtistSongs(artistName: String): Flow<List<Song>> {
        val groupingFlow = settingsRepository?.settingsFlow
            ?.map { it.artistSettings.groupingMode }
            ?.distinctUntilChanged()
            ?: flowOf(ArtistGroupingMode.SEPARATE)
        return groupingFlow.flatMapLatest { mode ->
            val dao = songArtistDao
            if (mode == ArtistGroupingMode.SEPARATE && dao != null) {
                dao.observeSongsForArtist(artistName).combine(songDao.observeArtistSongs(artistName)) { separate, legacy ->
                    val merged = if (separate.isNotEmpty()) separate else legacy
                    merged.map { it.toDomain() }
                }
            } else {
                songDao.observeArtistSongs(artistName).map { list -> list.map { it.toDomain() } }
            }
        }
    }

    suspend fun reanalyzeMultiArtistsAndEps(
        recomputeEpTags: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        val settings = settingsRepository?.getCurrentSettings()
        val artistSettings = settings?.artistSettings ?: ArtistParser.activeSettings
        ArtistParser.activeSettings = artistSettings
        val epMode = settings?.epSettings?.autoDetectMode ?: EpAutoDetectMode.TAG_OR_NAME
        val allSongs = songDao.getAllSongsSnapshot()
        var updatedCount = 0
        val saDao = songArtistDao
        val epDao = albumReleaseTypeDao
        allSongs.forEach { entity ->
            val rawSource = ArtistParser.decodeArtistsJson(entity.artistsJson)
                .ifEmpty { listOf(entity.artistDisplay.ifBlank { entity.artist }) }
            val credits = ArtistParser.parse(rawSource, artistSettings)
            val display = credits.display.ifBlank { entity.artist }
            val json = ArtistParser.encodeArtistsJson(credits.artists)
            if (entity.artistsJson != json || entity.artistDisplay != display || entity.artist != display) {
                songDao.updateSongArtists(
                    songId = entity.id,
                    artist = display,
                    artistsJson = json,
                    artistDisplay = display
                )
                updatedCount++
            }
            if (saDao != null) {
                val rows = ArtistParser.parseWithRoles(rawSource, artistSettings).map { (name, role) ->
                    SongArtistEntity(songId = entity.id, artistName = name, role = role)
                }
                saDao.replaceForSong(entity.id, rows)
            }
            if (recomputeEpTags && epDao != null && !entity.isSingle && epMode != EpAutoDetectMode.NEVER) {
                val detected = ReleaseTypeDetector.detectAutoType(entity.album, emptyList(), epMode)
                if (detected != null) {
                    val key = ReleaseTypeDetector.buildAlbumKey(entity.albumArtist.ifBlank { credits.primary }, entity.album)
                    val existing = epDao.getByKey(key)
                    val existingSource = existing?.let { ReleaseTypeSource.fromId(it.source) }
                    if (ReleaseTypeDetector.shouldOverwriteExisting(existingSource, detected.second)) {
                        epDao.upsert(
                            AlbumReleaseTypeEntity(
                                albumKey = key,
                                albumName = entity.album.trim(),
                                albumArtist = entity.albumArtist.ifBlank { credits.primary }.trim(),
                                type = detected.first.id,
                                source = detected.second.id,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }
        }
        updatedCount
    }

    fun observeGenres(): Flow<List<GenreSummary>> =
        songDao.observeGenres().map { list -> list.map { it.toDomain() } }

    fun observeSongsByGenre(genreName: String): Flow<List<Song>> =
        songDao.observeSongsByGenre(genreName).map { list -> list.map { it.toDomain() } }

    fun observeSingles(searchQuery: String): Flow<List<Song>> =
        songDao.observeSingles(searchQuery).map { list -> list.map { it.toDomain() } }

    fun observeFavorites(searchQuery: String): Flow<List<Song>> =
        songDao.observeFavorites(searchQuery).map { list -> list.map { it.toDomain() } }

    fun observeFolders(): Flow<List<MusicFolder>> =
        folderDao.observeFolders().map { list -> list.map { it.toDomain() } }

    fun observeDistinctFolderPaths(): Flow<List<String>> =
        songDao.observeDistinctFolderPaths()

    fun observeSongsByFolderPath(folderPath: String): Flow<List<Song>> =
        songDao.observeSongsByFolderPath(folderPath).map { list -> list.map { it.toDomain() } }

    fun observePlaylists(): Flow<List<PlaylistSummary>> =
        playlistDao.observePlaylists().map { list -> list.map { it.toDomain() } }

    fun observePlaylistSummary(playlistId: Long): Flow<PlaylistSummary?> =
        playlistDao.observePlaylistById(playlistId).map { it?.toDomain() }

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        playlistDao.observePlaylistSongs(playlistId).map { list -> list.map { it.toDomain() } }

    // ==========================================
    // Historial y Estadísticas
    // ==========================================

    fun observeRecentlyPlayed(limit: Int = 30): Flow<List<Song>> =
        songDao.observeRecentlyPlayed(limit).map { list -> list.map { it.toDomain() } }

    fun observeTopSongs(limit: Int = 30): Flow<List<Song>> =
        songDao.observeTopSongs(limit).map { list -> list.map { it.toDomain() } }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeTopArtists(limit: Int = 20): Flow<List<TopArtistStat>> {
        val groupingFlow = settingsRepository?.settingsFlow
            ?.map { it.artistSettings.groupingMode }
            ?.distinctUntilChanged()
            ?: flowOf(ArtistGroupingMode.SEPARATE)
        return groupingFlow.flatMapLatest { mode ->
            val dao = songArtistDao
            if (mode == ArtistGroupingMode.SEPARATE && dao != null) {
                dao.observeTopArtistsSeparate(limit).combine(songDao.observeTopArtists(limit)) { separate, legacy ->
                    if (separate.isNotEmpty()) separate.map { it.toDomain() } else legacy.map { it.toDomain() }
                }
            } else {
                songDao.observeTopArtists(limit).map { list -> list.map { it.toDomain() } }
            }
        }
    }

    fun observeTopAlbums(limit: Int = 20): Flow<List<TopAlbumStat>> =
        songDao.observeTopAlbums(limit).map { list -> list.map { it.toDomain() } }

    fun observeListeningStats(): Flow<ListeningStatsSummary> =
        songDao.observeListeningStats().map { it.toDomain() }

    fun observeRecentHistory(limit: Int = 120): Flow<List<PlaybackHistoryEntry>> =
        playbackHistoryDao.observeRecentHistory(limit).map { rows ->
            rows.map { row ->
                PlaybackHistoryEntry(
                    historyId = row.historyId,
                    song = row.toSong(),
                    playedAt = row.playedAt,
                    listenedMs = row.listenedMs
                )
            }
        }

    suspend fun recordSongPlay(songId: Long, playedAt: Long = System.currentTimeMillis()): Long =
        withContext(Dispatchers.IO) {
            songDao.incrementPlayCount(songId, playedAt)
            playbackHistoryDao.insertHistory(
                PlaybackHistoryEntity(songId = songId, playedAt = playedAt, listenedMs = 0L)
            )
        }

    suspend fun addListeningDuration(songId: Long, historyId: Long?, deltaMs: Long) =
        withContext(Dispatchers.IO) {
            if (deltaMs <= 0L) return@withContext
            songDao.addPlayedDuration(songId, deltaMs)
            if (historyId != null && historyId > 0L) {
                playbackHistoryDao.addListenedMs(historyId, deltaMs)
            }
        }

    suspend fun clearPlaybackHistory() = withContext(Dispatchers.IO) {
        playbackHistoryDao.clearHistory()
    }

    // ==========================================
    // Registro local de Scrobbles (.scrobbler.log offline)
    // ==========================================

    fun observeScrobbleCount(): Flow<Int> =
        scrobbleDao?.observeScrobbleCount() ?: kotlinx.coroutines.flow.flowOf(0)

    fun observeRecentScrobbles(limit: Int = 100): Flow<List<ScrobbleEntry>> =
        scrobbleDao?.observeRecentScrobbles(limit)?.map { list -> list.map { it.toDomain() } }
            ?: kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun recordValidScrobble(
        song: Song,
        playedAtEpochSec: Long = System.currentTimeMillis() / 1000L
    ): Long = withContext(Dispatchers.IO) {
        if (lastFmRepository != null) {
            return@withContext lastFmRepository.recordPlaybackScrobble(song, playedAtEpochSec)
        }
        val dao = scrobbleDao ?: return@withContext -1L
        val durSec = (song.durationMs / 1000L).toInt().coerceAtLeast(30)
        dao.insertScrobble(
            ScrobbleEntity(
                songId = song.id,
                artist = song.artist.ifBlank { "Unknown Artist" },
                album = if (song.isSingle) "" else song.album,
                title = song.title.ifBlank { song.fileName },
                trackNumber = song.trackNumber.coerceAtLeast(0),
                durationSeconds = durSec,
                playedAtEpochSec = playedAtEpochSec,
                rating = "L"
            )
        )
    }

    suspend fun getScrobbleEntriesSnapshot(): List<ScrobbleEntry> = withContext(Dispatchers.IO) {
        scrobbleDao?.getAllScrobblesChronological()?.map { it.toDomain() } ?: emptyList()
    }

    suspend fun exportScrobblerLogContent(): String = withContext(Dispatchers.IO) {
        val entries = getScrobbleEntriesSnapshot()
        ScrobblerLogFormatter.format(entries)
    }

    suspend fun clearScrobbles() = withContext(Dispatchers.IO) {
        scrobbleDao?.clearScrobbles()
    }

    // ==========================================
    // Playlists Inteligentes
    // ==========================================

    fun observeSmartPlaylists(): Flow<List<SmartPlaylist>> =
        smartPlaylistDao.observeSmartPlaylists().map { list -> list.map { it.toDomain() } }

    fun observeSmartPlaylistSongs(smartPlaylist: SmartPlaylist): Flow<List<Song>> =
        combine(
            songDao.observeAllSongs(),
            observeRatingLookup()
        ) { entities, lookup ->
            val domain = entities.map { it.toDomain() }
            SmartPlaylistEvaluator.evaluate(
                playlist = smartPlaylist,
                songs = domain,
                ratingProvider = { lookup.ratingFor(it) }
            )
        }

    fun observeSmartPlaylistCounts(): Flow<Map<Long, Int>> =
        combine(
            smartPlaylistDao.observeSmartPlaylists(),
            songDao.observeAllSongs(),
            observeRatingLookup()
        ) { smartEntities, songEntities, lookup ->
            val songs = songEntities.map { it.toDomain() }
            smartEntities.associate { spEntity ->
                val sp = spEntity.toDomain()
                sp.id to SmartPlaylistEvaluator.evaluate(
                    playlist = sp,
                    songs = songs,
                    ratingProvider = { lookup.ratingFor(it) }
                ).size
            }
        }

    suspend fun evaluateSmartPlaylistNow(smartPlaylist: SmartPlaylist): List<Song> =
        withContext(Dispatchers.IO) {
            val all = songDao.getAllSongsSnapshot().map { it.toDomain() }
            val lookup = getRatingLookupSnapshot()
            SmartPlaylistEvaluator.evaluate(
                playlist = smartPlaylist,
                songs = all,
                ratingProvider = { lookup.ratingFor(it) }
            )
        }

    suspend fun saveSmartPlaylist(playlist: SmartPlaylist): Long = withContext(Dispatchers.IO) {
        ZephyrDatabase.ensureDefaultSmartPlaylistsSeeded(smartPlaylistDao)
        val existing = smartPlaylistDao.getByName(playlist.name.trim())
        val entity = SmartPlaylistEntity.fromDomain(
            playlist.copy(
                id = if (existing != null && !existing.isBuiltIn) existing.id else playlist.id,
                name = playlist.name.trim().ifBlank { "Playlist inteligente" },
                isBuiltIn = false
            )
        )
        smartPlaylistDao.upsert(entity)
    }

    suspend fun deleteSmartPlaylist(id: Long) = withContext(Dispatchers.IO) {
        smartPlaylistDao.deleteCustom(id)
        invalidateUiMemoryFromDb()
    }

    suspend fun deleteSmartPlaylistByName(name: String): Boolean = withContext(Dispatchers.IO) {
        val deleted = smartPlaylistDao.deleteCustomByName(name.trim()) > 0
        if (deleted) invalidateUiMemoryFromDb()
        deleted
    }

    suspend fun getSmartPlaylistByName(name: String): SmartPlaylist? = withContext(Dispatchers.IO) {
        ZephyrDatabase.ensureDefaultSmartPlaylistsSeeded(smartPlaylistDao)
        smartPlaylistDao.getByName(name.trim())?.toDomain()
    }

    // ==========================================
    // Metadatos individual y por lotes
    // ==========================================

    suspend fun editSongMetadata(
        song: Song,
        edit: AudioMetadataEdit
    ): Pair<Song?, TagEditOutcome> = withContext(Dispatchers.IO) {
        val cleanTitle = edit.title.trim().ifBlank { song.title }
        val cleanArtist = edit.artist.trim().ifBlank { "Artista desconocido" }
        val cleanAlbum = edit.album.trim().ifBlank { "Álbum desconocido" }
        val cleanAlbumArtist = edit.albumArtist.trim().ifBlank { cleanArtist }
        val cleanGenre = edit.genre.trim()
        val cleanComposer = edit.composer.trim()
        val safeTrack = edit.trackNumber.coerceAtLeast(0)
        val safeDisc = edit.discNumber.coerceAtLeast(1)
        val safeYear = edit.year.coerceAtLeast(0)

        val normalizedEdit = edit.copy(
            title = cleanTitle,
            artist = cleanArtist,
            album = cleanAlbum,
            albumArtist = cleanAlbumArtist,
            genre = cleanGenre,
            composer = cleanComposer,
            trackNumber = safeTrack,
            discNumber = safeDisc,
            year = safeYear
        )

        val id3Version = settingsRepository?.getCurrentSettings()?.id3WriteVersion ?: Id3WriteVersion.V2_3_UTF16
        val outcome = tagEditor.writeTagsToUri(
            uri = Uri.parse(song.uri),
            fileName = song.fileName,
            format = song.format,
            edit = normalizedEdit,
            folderUri = song.folderUri,
            createBackup = normalizedEdit.createBackup,
            id3WriteVersion = id3Version
        )

        if (outcome.validationFailed) {
            return@withContext song to outcome
        }

        val oldStableKey = RatingKeyHelper.computeStableKey(song)

        songDao.updateSongMetadata(
            songId = song.id,
            title = cleanTitle,
            artist = cleanArtist,
            album = cleanAlbum,
            albumArtist = cleanAlbumArtist,
            genre = cleanGenre,
            composer = cleanComposer,
            trackNumber = safeTrack,
            discNumber = safeDisc,
            year = safeYear
        )
        val parsedCredits = ArtistParser.parse(normalizedEdit.artists.ifEmpty { listOf(cleanArtist) })
        val finalDisplay = parsedCredits.display.ifBlank { cleanArtist }
        songDao.updateSongArtists(
            songId = song.id,
            artist = finalDisplay,
            artistsJson = ArtistParser.encodeArtistsJson(parsedCredits.artists),
            artistDisplay = finalDisplay
        )
        songArtistDao?.replaceForSong(
            song.id,
            ArtistParser.parseWithRoles(normalizedEdit.artists.ifEmpty { listOf(cleanArtist) }).map { (name, role) ->
                SongArtistEntity(songId = song.id, artistName = name, role = role)
            }
        )

        if (edit.coverArt !is CoverArtUpdate.Keep) {
            AudioArtworkFetcher.invalidateSongCache(context, song.uri)
        }

        val updated = songDao.getSongById(song.id)?.toDomain()
        if (updated != null && songRatingDao != null) {
            val existingRating = songRatingDao.getByStableKey(oldStableKey)
                ?: songRatingDao.getByFallbackUri(song.uri)
            if (existingRating != null) {
                val newStableKey = RatingKeyHelper.computeStableKey(updated)
                if (existingRating.stableKey != newStableKey) {
                    songRatingDao.deleteByStableKey(existingRating.stableKey)
                }
                songRatingDao.upsert(
                    existingRating.copy(
                        stableKey = newStableKey,
                        fallbackUri = updated.uri,
                        title = updated.title,
                        artist = updated.artist,
                        album = updated.album,
                        durationMs = updated.durationMs
                    )
                )
            }
        }
        updated to outcome
    }

    suspend fun editBatchMetadata(
        songs: List<Song>,
        batch: BatchAudioMetadataEdit
    ): Pair<List<Song>, String> = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) return@withContext emptyList<Song>() to "Sin canciones seleccionadas."
        val updatedSongs = mutableListOf<Song>()
        var fileWrites = 0

        songs.forEachIndexed { idx, song ->
            val edit = AudioMetadataEdit(
                title = song.title,
                artist = batch.artist?.trim()?.takeIf { it.isNotEmpty() } ?: song.artist,
                album = batch.album?.trim()?.takeIf { it.isNotEmpty() } ?: song.album,
                albumArtist = batch.albumArtist?.trim()?.takeIf { it.isNotEmpty() }
                    ?: (batch.artist?.trim()?.takeIf { it.isNotEmpty() } ?: song.albumArtist),
                genre = batch.genre?.trim() ?: song.genre,
                composer = batch.composer?.trim() ?: song.composer,
                trackNumber = if (batch.autoNumberTracks) idx + 1 else song.trackNumber,
                discNumber = batch.discNumber ?: song.discNumber,
                year = batch.year ?: song.year,
                coverArt = batch.coverArt,
                createBackup = batch.createBackup
            )
            val (updated, outcome) = editSongMetadata(song, edit)
            if (updated != null) updatedSongs += updated
            if (outcome.fileUpdated) fileWrites++
        }

        val msg = "Lote aplicado a ${updatedSongs.size} pistas ($fileWrites archivos actualizados)."
        updatedSongs to msg
    }

    // ==========================================
    // Operaciones existentes + estabilidad SAF
    // ==========================================

    suspend fun getSongById(id: Long): Song? = songDao.getSongById(id)?.toDomain()

    suspend fun getSongsByIds(ids: Collection<Long>): List<Song> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val byId = HashMap<Long, Song>()
        ids.distinct().chunked(400).forEach { chunk ->
            songDao.getSongsByIds(chunk).forEach { entity ->
                byId[entity.id] = entity.toDomain()
            }
        }
        ids.mapNotNull { byId[it] }
    }

    suspend fun getAllSongsSnapshot(): List<Song> = withContext(Dispatchers.IO) {
        songDao.getAllSongsSnapshot().map { it.toDomain() }
    }

    suspend fun searchSongs(query: String, limit: Int = 100): List<Song> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext songDao.getAllSongsSnapshot().take(limit).map { it.toDomain() }
        }
        val normQuery = TextEncodingFixer.normalizeForSearch(trimmed)
        if (normQuery.isEmpty()) return@withContext emptyList()
        val collator = TextEncodingFixer.spanishCollator()
        songDao.getAllSongsSnapshot()
            .asSequence()
            .map { it.toDomain() }
            .filter { song ->
                TextEncodingFixer.normalizeForSearch(song.title).contains(normQuery) ||
                    TextEncodingFixer.normalizeForSearch(song.artist).contains(normQuery) ||
                    TextEncodingFixer.normalizeForSearch(song.album).contains(normQuery) ||
                    TextEncodingFixer.normalizeForSearch(song.genre).contains(normQuery) ||
                    TextEncodingFixer.normalizeForSearch(song.composer).contains(normQuery) ||
                    song.format.contains(trimmed, ignoreCase = true)
            }
            .sortedWith { a, b -> collator.compare(a.title, b.title) }
            .take(limit)
            .toList()
    }

    suspend fun resolveSongsByUris(uris: List<String>): List<Song> = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext emptyList()
        val foundMap = HashMap<String, Song>()
        uris.chunked(400).forEach { chunk ->
            songDao.getSongsByUris(chunk).forEach { entity ->
                foundMap[entity.uri] = entity.toDomain()
            }
        }
        uris.mapNotNull { uri ->
            val song = foundMap[uri] ?: return@mapNotNull null
            if (isUriAccessible(uri)) song else null
        }
    }

    suspend fun findSongsByUrisSnapshot(uris: List<String>): Map<String, Song> = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext emptyMap()
        val foundMap = HashMap<String, Song>(uris.size)
        uris.distinct().chunked(400).forEach { chunk ->
            songDao.getSongsByUris(chunk).forEach { entity ->
                foundMap[entity.uri] = entity.toDomain()
            }
        }
        foundMap
    }

    fun isUriAccessible(uriStr: String): Boolean {
        return runCatching {
            val uri = Uri.parse(uriStr)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true }
                ?: context.contentResolver.openInputStream(uri)?.use { true }
                ?: false
        }.getOrDefault(false)
    }

    suspend fun removeSongsByIds(ids: List<Long>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        ids.chunked(400).forEach { songDao.deleteSongsByIds(it) }
    }

    suspend fun markSongPlayability(
        songId: Long,
        isPlayable: Boolean,
        unsupportedReason: String?
    ) = withContext(Dispatchers.IO) {
        if (songId > 0L) {
            songDao.updatePlayability(songId, isPlayable, unsupportedReason)
        }
    }

    suspend fun recordPlaybackError(
        songId: Long,
        error: String?,
        errorAt: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (songId > 0L) {
            songDao.recordPlaybackError(songId, error, errorAt)
        }
    }

    suspend fun clearPlaybackFailureAndMarkPlayable(songId: Long) = withContext(Dispatchers.IO) {
        if (songId > 0L) {
            songDao.clearPlaybackFailureAndMarkPlayable(songId)
        }
    }

    /**
     * Re-evalúa únicamente con [AudioHeaderParser] todas las canciones actualmente marcadas
     * (`isPlayable = 0`) sin alterar favoritos, calificaciones, historial ni playlists.
     */
    suspend fun resetNonPlayableSongs(): ResetPlayabilityReport = withContext(Dispatchers.IO) {
        val marked = songDao.getNonPlayableSongsSnapshot()
        if (marked.isEmpty()) return@withContext ResetPlayabilityReport()

        val decoderPref = settingsRepository?.getCurrentSettings()?.audioDsp?.decoderPreference
            ?: DecoderPreference.AUTO
        var restored = 0
        var stillUnsupported = 0
        var inaccessible = 0

        for (entity in marked) {
            val uri = Uri.parse(entity.uri)
            if (!isUriAccessible(entity.uri)) {
                inaccessible++
                continue
            }
            val parsed = AudioHeaderParser.parse(
                context = context,
                uri = uri,
                fileName = entity.fileName,
                sizeBytes = entity.sizeBytes,
                decoderPreference = decoderPref
            )
            if (parsed.isPlayable) {
                songDao.clearPlaybackFailureAndMarkPlayable(entity.id)
                restored++
            } else {
                songDao.updatePlayability(entity.id, false, parsed.unsupportedReason)
                stillUnsupported++
            }
        }

        ResetPlayabilityReport(
            evaluatedCount = marked.size,
            restoredCount = restored,
            stillUnsupportedCount = stillUnsupported,
            inaccessibleCount = inaccessible
        )
    }

    // ==========================================
    // Ocultar ("Quitar de la app") y Eliminar archivo físico (SAF)
    // ==========================================

    fun observeHiddenSongs(): Flow<List<HiddenSongEntity>> =
        hiddenSongDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())

    fun observeHiddenSongsCount(): Flow<Int> =
        hiddenSongDao?.observeCount() ?: kotlinx.coroutines.flow.flowOf(0)

    suspend fun getHiddenSongsSnapshot(): List<HiddenSongEntity> = withContext(Dispatchers.IO) {
        hiddenSongDao?.getAllSnapshot() ?: emptyList()
    }

    suspend fun getHiddenSongById(id: Long): HiddenSongEntity? = withContext(Dispatchers.IO) {
        hiddenSongDao?.getById(id)
    }

    suspend fun getHiddenSongByUri(uri: String): HiddenSongEntity? = withContext(Dispatchers.IO) {
        hiddenSongDao?.getByUri(uri)
    }

    /**
     * Oculta una o varias canciones de la biblioteca ("Quitar de la app") sin tocar los archivos en disco.
     * Guarda una instantánea completa en `hidden_songs` (incluyendo membresías de playlist e historial)
     * para poder restaurar con Deshacer o desde Ajustes sin reescaneo.
     */
    suspend fun hideSongs(songs: List<Song>): List<HiddenSongEntity> = withContext(Dispatchers.IO) {
        val dao = hiddenSongDao ?: return@withContext emptyList()
        if (songs.isEmpty()) return@withContext emptyList()

        val distinctSongs = songs.distinctBy { it.uri }
        val now = System.currentTimeMillis()
        val snapshots = mutableListOf<HiddenSongEntity>()
        val affectedFolderUris = HashSet<String>()
        val songIdsToDelete = mutableListOf<Long>()
        val folderlessUris = mutableListOf<Pair<String, String>>()

        distinctSongs.forEach { song ->
            val entity = (if (song.id > 0L) songDao.getSongById(song.id) else null)
                ?: songDao.getSongsByUris(listOf(song.uri)).firstOrNull()
                ?: SongEntity.fromDomain(song)

            val effectiveId = entity.id
            val playlistRefs = if (effectiveId > 0L) {
                playlistDao.getPlaylistRefsForSong(effectiveId)
                    .map { HiddenPlaylistRef(playlistId = it.playlistId, position = it.position) }
            } else {
                emptyList()
            }
            val historyRefs = if (effectiveId > 0L) {
                playbackHistoryDao.getHistoryForSong(effectiveId)
                    .map { HiddenHistoryRef(playedAt = it.playedAt, listenedMs = it.listenedMs) }
            } else {
                emptyList()
            }

            val snapshot = HiddenSongEntity.fromSongEntity(
                song = entity,
                playlistRefs = playlistRefs,
                historyRefs = historyRefs,
                hiddenAt = now
            )
            val insertedId = dao.upsert(snapshot)
            val persisted = dao.getByUri(entity.uri) ?: snapshot.copy(id = insertedId)
            snapshots += persisted

            if (effectiveId > 0L) {
                songIdsToDelete += effectiveId
            } else {
                folderlessUris += entity.folderUri to entity.uri
            }
            if (entity.folderUri.isNotBlank()) {
                affectedFolderUris += entity.folderUri
            }
        }

        if (songIdsToDelete.isNotEmpty()) {
            songIdsToDelete.distinct().chunked(400).forEach { chunk ->
                songDao.deleteSongsByIds(chunk)
            }
        }
        folderlessUris.groupBy({ it.first }, { it.second }).forEach { (folderUri, uris) ->
            if (folderUri.isNotBlank()) {
                uris.chunked(400).forEach { chunk -> songDao.deleteSongsByUris(folderUri, chunk) }
            }
        }

        refreshFolderSongCounts(affectedFolderUris)
        invalidateUiMemoryFromDb()
        snapshots
    }

    /**
     * Restaura canciones ocultas ("Mostrar de nuevo") desde su instantánea en `hidden_songs`,
     * reponiendo metadatos, playlists aún existentes e historial sin necesidad de reescanear.
     */
    suspend fun restoreHiddenSongs(hiddenIds: List<Long>): List<Song> = withContext(Dispatchers.IO) {
        val dao = hiddenSongDao ?: return@withContext emptyList()
        if (hiddenIds.isEmpty()) return@withContext emptyList()

        val targets = dao.getByIds(hiddenIds.distinct())
        if (targets.isEmpty()) return@withContext emptyList()
        restoreHiddenEntitiesInternal(dao, targets)
    }

    suspend fun restoreAllHiddenSongs(): List<Song> = withContext(Dispatchers.IO) {
        val dao = hiddenSongDao ?: return@withContext emptyList()
        val all = dao.getAllSnapshot()
        if (all.isEmpty()) return@withContext emptyList()
        restoreHiddenEntitiesInternal(dao, all)
    }

    private suspend fun restoreHiddenEntitiesInternal(
        dao: HiddenSongDao,
        entities: List<HiddenSongEntity>
    ): List<Song> {
        val existingPlaylistIds = playlistDao.getAllPlaylistsSnapshot().map { it.id }.toHashSet()
        val restoredSongs = mutableListOf<Song>()
        val restoredHiddenIds = mutableListOf<Long>()
        val affectedFolderUris = HashSet<String>()

        entities.forEach { hidden ->
            val alreadyActive = songDao.getSongsByUris(listOf(hidden.uri)).firstOrNull()
            val activeEntity: SongEntity = if (alreadyActive != null) {
                alreadyActive
            } else {
                val canReuseOriginalId = hidden.originalSongId > 0L &&
                    songDao.getSongById(hidden.originalSongId) == null
                val candidate = hidden.toSongEntity(
                    overrideId = if (canReuseOriginalId) hidden.originalSongId else 0L
                )
                val newId = runCatching { songDao.upsertSong(candidate) }.getOrElse {
                    songDao.upsertSong(hidden.toSongEntity(overrideId = 0L))
                }
                songDao.getSongById(newId)
                    ?: songDao.getSongsByUris(listOf(hidden.uri)).firstOrNull()
                    ?: candidate.copy(id = newId)
            }

            // Restaurar membresías en playlists que sigan existiendo
            HiddenSnapshotCodec.decodePlaylistRefs(hidden.playlistRefsJson).forEach { ref ->
                if (ref.playlistId in existingPlaylistIds) {
                    val maxPos = playlistDao.getMaxPosition(ref.playlistId)
                    val safePos = if (ref.position >= 0) ref.position else maxPos + 1
                    playlistDao.addSongToPlaylist(
                        PlaylistSongCrossRef(
                            playlistId = ref.playlistId,
                            songId = activeEntity.id,
                            position = safePos
                        )
                    )
                }
            }

            // Restaurar historial vinculado si no existía ya
            val currentHistory = playbackHistoryDao.getHistoryForSong(activeEntity.id)
            if (currentHistory.isEmpty()) {
                HiddenSnapshotCodec.decodeHistoryRefs(hidden.historyRefsJson).forEach { hist ->
                    playbackHistoryDao.insertHistory(
                        PlaybackHistoryEntity(
                            songId = activeEntity.id,
                            playedAt = hist.playedAt,
                            listenedMs = hist.listenedMs
                        )
                    )
                }
            }

            if (activeEntity.folderUri.isNotBlank()) {
                affectedFolderUris += activeEntity.folderUri
            }
            restoredSongs += activeEntity.toDomain()
            restoredHiddenIds += hidden.id
        }

        restoredHiddenIds.chunked(400).forEach { chunk ->
            dao.deleteByIds(chunk)
        }
        refreshFolderSongCounts(affectedFolderUris)
        return restoredSongs
    }

    /**
     * Elimina físicamente archivos de audio del dispositivo mediante `DocumentsContract.deleteDocument`
     * (y opcionalmente su `.lrc` asociado). Para cada archivo eliminado con éxito limpia playlists,
     * historial, letras guardadas, trabajos pendientes, asignaciones de EQ, tabla de canciones/ocultas y caché.
     */
    suspend fun deleteSongFiles(
        targets: List<AudioDeleteTarget>,
        deleteCompanionLrc: Boolean
    ): BatchDeleteResult = withContext(Dispatchers.IO) {
        if (targets.isEmpty()) return@withContext BatchDeleteResult(emptyList(), emptySet())

        val distinctTargets = targets.distinctBy { it.song.uri }
        val results = mutableListOf<SongDeleteResult>()
        val deletedUris = LinkedHashSet<String>()
        val songIdsToClean = mutableListOf<Long>()
        val folderlessToClean = mutableListOf<Pair<String, String>>()
        val hiddenIdsToDelete = mutableListOf<Long>()
        val affectedFolderUris = HashSet<String>()

        distinctTargets.forEach { target ->
            val song = target.song
            val fromActiveLibrary = target.hiddenEntityId == null
            val resolvedEntity = (if (song.id > 0L) songDao.getSongById(song.id) else null)
                ?: songDao.getSongsByUris(listOf(song.uri)).firstOrNull()

            val (deletedOk, errorReason) = deleteDocumentSafely(song.uri)
            if (deletedOk) {
                var lrcDeleted = false
                if (deleteCompanionLrc && !song.lrcUri.isNullOrBlank()) {
                    lrcDeleted = deleteDocumentSafely(song.lrcUri).first
                }

                deletedUris += song.uri
                val effectiveSongId = resolvedEntity?.id ?: song.id
                if (effectiveSongId > 0L) {
                    songIdsToClean += effectiveSongId
                } else if (song.folderUri.isNotBlank()) {
                    folderlessToClean += song.folderUri to song.uri
                }
                if (target.hiddenEntityId != null) {
                    hiddenIdsToDelete += target.hiddenEntityId
                } else {
                    hiddenSongDao?.deleteByUri(song.uri)
                }

                // Limpiar metadatos secundarios vinculados por URI
                savedLyricsDao?.deleteBySongUri(song.uri)
                pendingLyricsDao?.deleteBySongUri(song.uri)
                eqPresetDao?.clearAssignment("song:${song.uri}")
                AudioArtworkFetcher.invalidateSongCache(context, song.uri)

                val folderUri = resolvedEntity?.folderUri ?: song.folderUri
                if (folderUri.isNotBlank()) {
                    affectedFolderUris += folderUri
                }

                results += SongDeleteResult(
                    song = song,
                    fileName = song.fileName,
                    folderPath = song.folderPath,
                    uri = song.uri,
                    deleted = true,
                    lrcDeleted = lrcDeleted,
                    errorReason = null,
                    canOfferHideFallback = false
                )
            } else {
                results += SongDeleteResult(
                    song = song,
                    fileName = song.fileName,
                    folderPath = song.folderPath,
                    uri = song.uri,
                    deleted = false,
                    lrcDeleted = false,
                    errorReason = errorReason ?: "No se pudo eliminar el archivo.",
                    canOfferHideFallback = fromActiveLibrary && resolvedEntity != null
                )
            }
        }

        if (songIdsToClean.isNotEmpty()) {
            val uniqueIds = songIdsToClean.distinct()
            uniqueIds.chunked(400).forEach { chunk ->
                playlistDao.deleteCrossRefsForSongIds(chunk)
                playbackHistoryDao.deleteHistoryForSongIds(chunk)
                songDao.deleteSongsByIds(chunk)
            }
        }
        folderlessToClean.groupBy({ it.first }, { it.second }).forEach { (folderUri, uris) ->
            if (folderUri.isNotBlank()) {
                uris.chunked(400).forEach { chunk ->
                    songDao.deleteSongsByUris(folderUri, chunk)
                }
            }
        }
        if (hiddenIdsToDelete.isNotEmpty()) {
            hiddenIdsToDelete.distinct().chunked(400).forEach { chunk ->
                hiddenSongDao?.deleteByIds(chunk)
            }
        }
        if (deletedUris.isNotEmpty()) {
            refreshFolderSongCounts(affectedFolderUris)
            invalidateUiMemoryFromDb()
        }

        BatchDeleteResult(
            results = results,
            deletedUris = deletedUris
        )
    }

    private fun deleteDocumentSafely(uriStr: String): Pair<Boolean, String?> {
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull()
            ?: return false to "URI inválida."
        if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) {
            val file = java.io.File(uri.path ?: uriStr)
            if (!file.exists()) {
                return false to "El archivo ya no existe en la ruta (${file.name})."
            }
            return try {
                if (file.delete()) {
                    true to null
                } else {
                    false to "El sistema rechazó el borrado de '${file.name}'."
                }
            } catch (e: SecurityException) {
                false to "Sin permiso para eliminar '${file.name}': ${e.message ?: "SecurityException"}"
            } catch (e: Exception) {
                false to "Error al eliminar '${file.name}': ${e.message ?: e.javaClass.simpleName}"
            }
        }

        return try {
            val deleted = DocumentsContract.deleteDocument(context.contentResolver, uri)
            if (deleted) {
                true to null
            } else {
                false to "El proveedor de almacenamiento rechazó eliminar el documento (solo lectura o permiso insuficiente)."
            }
        } catch (e: SecurityException) {
            false to "Permiso SAF insuficiente o revocado. Reautoriza la carpeta o usa 'Quitar de la app'."
        } catch (e: java.io.FileNotFoundException) {
            false to "El documento ya no existe en el proveedor SAF."
        } catch (e: UnsupportedOperationException) {
            false to "Este proveedor SAF no permite eliminar archivos."
        } catch (e: Exception) {
            false to "Error SAF: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private suspend fun refreshFolderSongCounts(folderUris: Set<String>) {
        if (folderUris.isEmpty()) return
        val existingFolders = folderDao.getAllFolders().associateBy { it.treeUri }
        folderUris.forEach { folderUri ->
            val folder = existingFolders[folderUri] ?: return@forEach
            val updatedCount = songDao.countSongsInFolder(folderUri)
            folderDao.updateFolderStats(
                treeUri = folderUri,
                songCount = updatedCount,
                scannedAt = folder.lastScannedAt
            )
        }
    }

    suspend fun addAndScanFolder(treeUri: Uri): Int {
        scanner.registerFolder(treeUri)
        val count = scanner.scanSingleFolder(treeUri)
        invalidateUiMemoryFromDb()
        return count
    }

    suspend fun removeFolder(treeUri: String) {
        scanner.removeFolder(treeUri)
        invalidateUiMemoryFromDb()
    }

    suspend fun rescanAll(): Int {
        val count = scanner.scanAllFolders()
        invalidateUiMemoryFromDb()
        return count
    }

    /** Marca o desmarca una canción como Sencillo (excluida de Álbumes). */
    suspend fun setSingleStatus(songId: Long, isSingle: Boolean): Song? {
        songDao.setSingleStatus(songId, isSingle)
        return songDao.getSongById(songId)?.toDomain()
    }

    suspend fun setFavoriteStatus(songId: Long, isFavorite: Boolean): Song? {
        songDao.setFavoriteStatus(songId, isFavorite)
        val updated = songDao.getSongById(songId)?.toDomain()
        if (updated != null && lastFmRepository != null) {
            lastFmRepository.onFavoriteChanged(listOf(updated), isFavorite)
        }
        return updated
    }

    suspend fun setSongsFavoriteStatus(songIds: List<Long>, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (songIds.isEmpty()) return@withContext
        songIds.chunked(400).forEach { chunk ->
            songDao.setFavoriteStatusForIds(chunk, isFavorite)
        }
        if (lastFmRepository != null) {
            val updatedSongs = songIds.mapNotNull { id -> songDao.getSongById(id)?.toDomain() }
            if (updatedSongs.isNotEmpty()) {
                lastFmRepository.onFavoriteChanged(updatedSongs, isFavorite)
            }
        }
    }

    suspend fun createPlaylist(name: String, description: String = ""): Long {
        val clean = name.trim().ifBlank { "Nueva playlist" }
        return playlistDao.createPlaylist(PlaylistEntity(name = clean, description = description.trim()))
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) playlistDao.renamePlaylist(playlistId, clean)
    }

    suspend fun updatePlaylistDetails(playlistId: Long, newName: String, newDescription: String) =
        withContext(Dispatchers.IO) {
            val cleanName = newName.trim().ifBlank { return@withContext }
            playlistDao.updatePlaylistDetails(playlistId, cleanName, newDescription.trim())
        }

    suspend fun savePlaylistCustomCoverBitmap(playlistId: Long, bitmap: android.graphics.Bitmap): String? =
        withContext(Dispatchers.IO) {
            val coversDir = java.io.File(context.filesDir, "playlist_covers").apply { if (!exists()) mkdirs() }
            val existing = playlistDao.getPlaylistById(playlistId)?.coverImagePath
            if (!existing.isNullOrBlank()) {
                runCatching { java.io.File(existing).delete() }
            }
            val target = java.io.File(coversDir, "pl_${playlistId}_${System.currentTimeMillis()}.jpg")
            val ok = runCatching {
                target.outputStream().use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
                    out.flush()
                }
                true
            }.getOrDefault(false)
            if (!ok || !target.exists() || target.length() == 0L) return@withContext null
            playlistDao.updatePlaylistCover(playlistId, target.absolutePath)
            target.absolutePath
        }

    suspend fun clearPlaylistCustomCover(playlistId: Long) = withContext(Dispatchers.IO) {
        val existing = playlistDao.getPlaylistById(playlistId)?.coverImagePath
        if (!existing.isNullOrBlank()) {
            runCatching { java.io.File(existing).delete() }
        }
        playlistDao.updatePlaylistCover(playlistId, "")
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        val existing = playlistDao.getPlaylistById(playlistId)?.coverImagePath
        if (!existing.isNullOrBlank()) {
            runCatching { java.io.File(existing).delete() }
        }
        playlistDao.deletePlaylist(playlistId)
        invalidateUiMemoryFromDb()
    }

    private suspend fun invalidateUiMemoryFromDb() = withContext(Dispatchers.IO) {
        val store = uiMemoryStore ?: return@withContext
        if (store.mode == com.example.model.UiMemoryMode.OFF) return@withContext
        runCatching {
            val allSongs = songDao.getAllSongsSnapshot()
            val albumNames = HashSet<String>(allSongs.size)
            val artistNames = HashSet<String>(allSongs.size)
            val folderPaths = HashSet<String>()
            allSongs.forEach { song ->
                if (song.album.isNotBlank()) albumNames += song.album
                if (song.artist.isNotBlank()) artistNames += song.artist
                if (song.folderPath.isNotBlank()) folderPaths += song.folderPath
            }
            val playlistIds = playlistDao.getAllPlaylistsSnapshot().mapTo(HashSet()) { it.id }
            val smartPlaylistIds = smartPlaylistDao.getAllSmartPlaylistsSnapshot().mapTo(HashSet()) { it.id }
            store.invalidateMissingEntities(
                validAlbumNames = albumNames,
                validArtistNames = artistNames,
                validPlaylistIds = playlistIds,
                validSmartPlaylistIds = smartPlaylistIds,
                validFolderPaths = folderPaths
            )
        }
    }

    suspend fun getPlaylistByName(name: String): PlaylistSummary? = withContext(Dispatchers.IO) {
        val pl = playlistDao.getPlaylistByName(name.trim()) ?: return@withContext null
        val count = playlistDao.getPlaylistSongsSnapshot(pl.id).size
        PlaylistSummary(
            id = pl.id,
            name = pl.name,
            songCount = count,
            createdAt = pl.createdAt,
            description = pl.description,
            coverImagePath = pl.coverImagePath,
            isMixed = pl.isMixed,
            autoMixEnabled = pl.autoMixEnabled,
            autoMixSortModeKey = pl.autoMixSortModeKey
        )
    }

    suspend fun getPlaylistSongsSnapshot(playlistId: Long): List<Song> = withContext(Dispatchers.IO) {
        playlistDao.getPlaylistSongsSnapshot(playlistId).map { it.toDomain() }
    }

    fun observePlaylistTransitions(playlistId: Long): Flow<List<PlaylistTransitionPair>> =
        playlistTransitionDao?.observeTransitionsForPlaylist(playlistId)
            ?.map { list -> list.map { it.toDomain() } }
            ?: flowOf(emptyList())

    suspend fun getPlaylistTransitionsSnapshot(playlistId: Long): List<PlaylistTransitionPair> =
        withContext(Dispatchers.IO) {
            playlistTransitionDao?.getTransitionsSnapshot(playlistId)?.map { it.toDomain() } ?: emptyList()
        }

    suspend fun setPlaylistMixed(playlistId: Long, isMixed: Boolean) = withContext(Dispatchers.IO) {
        playlistDao.setPlaylistMixed(playlistId, isMixed)
    }

    suspend fun setPlaylistAutoMix(playlistId: Long, enabled: Boolean, sortModeKey: String) =
        withContext(Dispatchers.IO) {
            playlistDao.setPlaylistAutoMix(playlistId, enabled, sortModeKey)
        }

    suspend fun savePlaylistTransitions(playlistId: Long, pairs: List<PlaylistTransitionPair>) =
        withContext(Dispatchers.IO) {
            val dao = playlistTransitionDao ?: return@withContext
            val normalized = pairs.sortedBy { it.pairIndex }.mapIndexed { idx, pair ->
                PlaylistTransitionEntity.fromDomain(
                    pair.copy(
                        id = 0L,
                        playlistId = playlistId,
                        pairIndex = idx
                    )
                )
            }
            dao.replaceForPlaylist(playlistId, normalized)
        }

    suspend fun upsertPlaylistTransitionPair(pair: PlaylistTransitionPair) = withContext(Dispatchers.IO) {
        val dao = playlistTransitionDao ?: return@withContext
        val current = dao.getTransitionsSnapshot(pair.playlistId).toMutableList()
        val existingIdx = current.indexOfFirst { it.pairIndex == pair.pairIndex }
        val entity = PlaylistTransitionEntity.fromDomain(
            pair.copy(id = if (existingIdx >= 0) current[existingIdx].id else 0L)
        )
        dao.upsertTransition(entity)
    }

    suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
        val nextPos = playlistDao.getMaxPosition(playlistId) + 1
        playlistDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId, songId, nextPos))
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        playlistDao.removeSongFromPlaylist(playlistId, songId)
    }

    suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) = withContext(Dispatchers.IO) {
        playlistDao.replacePlaylistOrder(playlistId, orderedSongIds)
    }

    suspend fun insertSongInPlaylistAt(playlistId: Long, songId: Long, targetIndex: Int) = withContext(Dispatchers.IO) {
        val currentIds = playlistDao.getPlaylistSongsSnapshot(playlistId).map { it.id }.filter { it != songId }.toMutableList()
        val safeIdx = targetIndex.coerceIn(0, currentIds.size)
        currentIds.add(safeIdx, songId)
        playlistDao.replacePlaylistOrder(playlistId, currentIds)
    }

    suspend fun duplicatePlaylist(playlistId: Long): PlaylistSummary? = withContext(Dispatchers.IO) {
        val source = playlistDao.getPlaylistById(playlistId) ?: return@withContext null
        val sourceSongs = playlistDao.getPlaylistSongsSnapshot(playlistId)
        val baseName = "${source.name} (Copia)"
        var candidateName = baseName
        var counter = 2
        while (playlistDao.getPlaylistByName(candidateName) != null) {
            candidateName = "${source.name} (Copia $counter)"
            counter++
        }
        val newId = playlistDao.createPlaylist(
            PlaylistEntity(
                name = candidateName,
                description = source.description,
                createdAt = System.currentTimeMillis(),
                isMixed = source.isMixed,
                autoMixEnabled = source.autoMixEnabled,
                autoMixSortModeKey = source.autoMixSortModeKey
            )
        )
        var copiedCoverPath = ""
        if (source.coverImagePath.isNotBlank()) {
            val srcFile = java.io.File(source.coverImagePath)
            if (srcFile.exists()) {
                val coversDir = java.io.File(context.filesDir, "playlist_covers").apply { if (!exists()) mkdirs() }
                val dstFile = java.io.File(coversDir, "pl_${newId}_${System.currentTimeMillis()}.jpg")
                if (runCatching { srcFile.copyTo(dstFile, overwrite = true); true }.getOrDefault(false)) {
                    copiedCoverPath = dstFile.absolutePath
                    playlistDao.updatePlaylistCover(newId, copiedCoverPath)
                }
            }
        }
        if (sourceSongs.isNotEmpty()) {
            playlistDao.replacePlaylistOrder(newId, sourceSongs.map { it.id })
        }
        val sourceTransitions = playlistTransitionDao?.getTransitionsSnapshot(playlistId).orEmpty()
        if (sourceTransitions.isNotEmpty()) {
            playlistTransitionDao?.replaceForPlaylist(
                newId,
                sourceTransitions.map { it.copy(id = 0L, playlistId = newId) }
            )
        }
        PlaylistSummary(
            id = newId,
            name = candidateName,
            songCount = sourceSongs.size,
            createdAt = System.currentTimeMillis(),
            description = source.description,
            coverImagePath = copiedCoverPath,
            isMixed = source.isMixed,
            autoMixEnabled = source.autoMixEnabled,
            autoMixSortModeKey = source.autoMixSortModeKey
        )
    }

    suspend fun getRandomSongs(limit: Int = 100): List<Song> =
        songDao.getRandomSongs(limit).map { it.toDomain() }

    /**
     * Registra en Room una grabación en vivo o mezcla renderizada del Modo DJ bajo el género "Mix".
     */
    suspend fun registerMixSong(
        title: String,
        fileUri: String,
        fileName: String,
        folderPath: String,
        folderUri: String,
        durationMs: Long,
        sizeBytes: Long,
        format: String,
        bitDepth: Int,
        sampleRateHz: Int,
        channels: Int = 2
    ): Song = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifBlank { fileName.substringBeforeLast('.') }
        val existing = songDao.getSongByUri(fileUri)
        val safeDurSec = (durationMs / 1000.0).coerceAtLeast(1.0)
        val estimatedKbps = ((sizeBytes * 8.0) / safeDurSec / 1000.0).toInt().coerceAtLeast(128)
        val now = System.currentTimeMillis()
        val entity = com.example.data.db.SongEntity(
            id = existing?.id ?: 0L,
            uri = fileUri,
            fileName = fileName,
            folderPath = folderPath,
            folderUri = folderUri,
            title = cleanTitle,
            artist = "Demuvys DJ",
            album = "DJ Mixes",
            albumArtist = "Demuvys DJ",
            year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR),
            genre = "Mix",
            composer = "Demuvys DJ Engine",
            trackNumber = existing?.trackNumber ?: 1,
            discNumber = 1,
            durationMs = durationMs.coerceAtLeast(0L),
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            format = format.uppercase(),
            bitDepth = bitDepth,
            sampleRate = sampleRateHz,
            bitrateKbps = estimatedKbps,
            channels = channels.coerceAtLeast(1),
            lrcUri = existing?.lrcUri,
            isSingle = true,
            isFavorite = existing?.isFavorite ?: false,
            dateAdded = existing?.dateAdded ?: now,
            dateModified = now,
            playCount = existing?.playCount ?: 0,
            lastPlayedAt = existing?.lastPlayedAt ?: 0L,
            totalPlayedMs = existing?.totalPlayedMs ?: 0L,
            fileHash = existing?.fileHash ?: "",
            containerFormat = format.uppercase(),
            codecName = if (format.equals("FLAC", true)) "FLAC" else "PCM",
            isPlayable = true,
            unsupportedReason = null
        )
        val rowId = songDao.upsertSong(entity)
        songDao.getSongByUri(fileUri)?.toDomain() ?: entity.copy(id = rowId).toDomain()
    }

    private fun readLocalLrcRaw(song: Song): String? {
        val lrcUriStr = song.lrcUri ?: return null
        if (lrcUriStr.isBlank()) return null
        return runCatching {
            context.contentResolver.openInputStream(Uri.parse(lrcUriStr))?.use { stream ->
                val rawBytes = stream.readBytes()
                com.example.text.TextEncodingFixer.decodeTextFileBytes(rawBytes)
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun isLocalOrImportedSource(source: String): Boolean {
        val clean = source.trim().lowercase()
        return clean == "local" || clean == "manual" || clean.startsWith("import:")
    }

    /**
     * Resuelve las letras activas para [song] respetando el modo online (`MANUAL`, `AUTO_SEARCH`,
     * `AUTO_UPGRADE`, `PREFER_LOCAL`), las versiones guardadas (`Local`, `Online`, `Original`)
     * y disparando búsqueda/auto-mejora en segundo plano cuando corresponda.
     */
    suspend fun resolveLyricsForSong(
        song: Song,
        triggerBackgroundAuto: Boolean = true
    ): LyricsResolutionResult = withContext(Dispatchers.IO) {
        val cached = savedLyricsDao?.getBySongUri(song.uri)
            ?: savedLyricsDao?.findByMetadata(song.title, song.artist)

        val sidecarRaw = readLocalLrcRaw(song)
        val importedLocalEntry = cached?.takeIf { isLocalOrImportedSource(it.source) && it.rawLrc.isNotBlank() }
        val localRaw = when {
            importedLocalEntry != null -> importedLocalEntry.rawLrc
            else -> sidecarRaw
        }
        val localSource = when {
            importedLocalEntry != null -> importedLocalEntry.source
            else -> "local"
        }
        val localDoc = localRaw?.let { LrcParser.parseOrPlain(it, sourceLabel = localSource) }?.takeIf { !it.isEmpty }
        val localQuality = localDoc?.qualityType() ?: LyricsQualityType.NONE

        val onlineRaw: String?
        val onlineSource: String
        if (cached != null) {
            val candidateOnline = cached.onlineRawLrc.ifBlank {
                if (!isLocalOrImportedSource(cached.source)) cached.rawLrc else ""
            }
            onlineRaw = candidateOnline.takeIf { it.isNotBlank() }
            onlineSource = cached.onlineSource.ifBlank {
                cached.source.takeIf { !isLocalOrImportedSource(it) } ?: "lrclib"
            }
        } else {
            onlineRaw = null
            onlineSource = ""
        }
        val onlineDoc = onlineRaw?.let { LrcParser.parseOrPlain(it, sourceLabel = onlineSource) }?.takeIf { !it.isEmpty }
        val onlineQuality = onlineDoc?.qualityType() ?: LyricsQualityType.NONE

        val originalRaw = cached?.previousRawLrc?.takeIf { it.isNotBlank() }
        val originalSource = cached?.previousSource?.ifBlank { "local" } ?: "local"
        val originalDoc = originalRaw?.let { LrcParser.parseOrPlain(it, sourceLabel = originalSource) }?.takeIf { !it.isEmpty }
        val originalQuality = originalDoc?.qualityType() ?: LyricsQualityType.NONE

        val availableVersions = buildSet {
            if (localDoc != null) add(LyricsVersionChoice.LOCAL)
            if (onlineDoc != null) add(LyricsVersionChoice.ONLINE)
            if (originalDoc != null) add(LyricsVersionChoice.ORIGINAL)
        }

        val settings = settingsRepository?.getCurrentSettings()
        val mode = settings?.onlineLyricsMode ?: OnlineLyricsMode.MANUAL
        val onlineEnabled = settings?.onlineLyricsSearchEnabled ?: false

        var chosenDoc: LrcDocument? = null
        var chosenRaw: String? = null
        var chosenSource = ""
        var chosenVersion: LyricsVersionChoice? = null

        val explicitFlag = cached?.activeVersion.orEmpty()
        when {
            explicitFlag == "ORIGINAL" && originalDoc != null -> {
                chosenDoc = originalDoc
                chosenRaw = originalRaw
                chosenSource = originalSource
                chosenVersion = LyricsVersionChoice.ORIGINAL
            }
            explicitFlag == "LOCAL" && localDoc != null -> {
                chosenDoc = localDoc
                chosenRaw = localRaw
                chosenSource = localSource
                chosenVersion = LyricsVersionChoice.LOCAL
            }
            explicitFlag == "ONLINE_PINNED" && onlineDoc != null -> {
                chosenDoc = onlineDoc
                chosenRaw = onlineRaw
                chosenSource = onlineSource
                chosenVersion = LyricsVersionChoice.ONLINE
            }
            mode == OnlineLyricsMode.PREFER_LOCAL -> {
                when {
                    localDoc != null -> {
                        chosenDoc = localDoc
                        chosenRaw = localRaw
                        chosenSource = localSource
                        chosenVersion = LyricsVersionChoice.LOCAL
                    }
                    onlineDoc != null -> {
                        chosenDoc = onlineDoc
                        chosenRaw = onlineRaw
                        chosenSource = onlineSource
                        chosenVersion = LyricsVersionChoice.ONLINE
                    }
                    originalDoc != null -> {
                        chosenDoc = originalDoc
                        chosenRaw = originalRaw
                        chosenSource = originalSource
                        chosenVersion = LyricsVersionChoice.ORIGINAL
                    }
                }
            }
            else -> {
                when {
                    explicitFlag == "ONLINE" && onlineDoc != null -> {
                        if (localDoc != null && localQuality.rank > onlineQuality.rank && mode == OnlineLyricsMode.AUTO_UPGRADE) {
                            chosenDoc = localDoc
                            chosenRaw = localRaw
                            chosenSource = localSource
                            chosenVersion = LyricsVersionChoice.LOCAL
                        } else {
                            chosenDoc = onlineDoc
                            chosenRaw = onlineRaw
                            chosenSource = onlineSource
                            chosenVersion = LyricsVersionChoice.ONLINE
                        }
                    }
                    localDoc != null && onlineDoc != null -> {
                        if (onlineQuality.rank > localQuality.rank) {
                            chosenDoc = onlineDoc
                            chosenRaw = onlineRaw
                            chosenSource = onlineSource
                            chosenVersion = LyricsVersionChoice.ONLINE
                        } else {
                            chosenDoc = localDoc
                            chosenRaw = localRaw
                            chosenSource = localSource
                            chosenVersion = LyricsVersionChoice.LOCAL
                        }
                    }
                    localDoc != null -> {
                        chosenDoc = localDoc
                        chosenRaw = localRaw
                        chosenSource = localSource
                        chosenVersion = LyricsVersionChoice.LOCAL
                    }
                    onlineDoc != null -> {
                        chosenDoc = onlineDoc
                        chosenRaw = onlineRaw
                        chosenSource = onlineSource
                        chosenVersion = LyricsVersionChoice.ONLINE
                    }
                    originalDoc != null -> {
                        chosenDoc = originalDoc
                        chosenRaw = originalRaw
                        chosenSource = originalSource
                        chosenVersion = LyricsVersionChoice.ORIGINAL
                    }
                }
            }
        }

        // Fallback heredado si el repositorio se instanció sin SettingsRepository
        if (chosenDoc == null && settingsRepository == null) {
            val candidate = onlineLyricsRepository?.fetchBestForSong(song)
            if (candidate != null && candidate.bestRawText.isNotBlank()) {
                val saved = onlineLyricsRepository.applyCandidateToSong(song, candidate)
                val doc = LrcParser.parseOrPlain(saved.rawLrc, sourceLabel = saved.source)
                return@withContext LyricsResolutionResult(
                    document = doc,
                    rawText = saved.rawLrc,
                    qualityType = doc.qualityType(),
                    sourceLabel = saved.source,
                    activeVersion = LyricsVersionChoice.ONLINE,
                    availableVersions = setOf(LyricsVersionChoice.ONLINE),
                    onlineQualityType = doc.qualityType(),
                    onlineSourceLabel = saved.source
                )
            }
        }

        val resolvedDoc = chosenDoc ?: LrcDocument()
        val resolvedQuality = resolvedDoc.qualityType()

        if (triggerBackgroundAuto && onlineEnabled && mode.allowsBackgroundAuto) {
            onlineLyricsRepository?.scheduleAutoLyricsForSong(
                song = song,
                mode = mode,
                currentRaw = chosenRaw,
                currentSource = chosenSource,
                currentQuality = resolvedQuality
            )
        }

        LyricsResolutionResult(
            document = resolvedDoc,
            rawText = chosenRaw,
            qualityType = resolvedQuality,
            sourceLabel = chosenSource,
            activeVersion = chosenVersion,
            availableVersions = availableVersions,
            localQualityType = localQuality,
            onlineQualityType = onlineQuality,
            originalQualityType = originalQuality,
            onlineSourceLabel = onlineSource
        )
    }

    /**
     * Cambia activamente entre versiones (`Local`, `Online`, `Original`) para [song].
     */
    suspend fun switchLyricsVersion(song: Song, choice: LyricsVersionChoice): LyricsResolutionResult =
        withContext(Dispatchers.IO) {
            val cached = savedLyricsDao?.getBySongUri(song.uri)
                ?: savedLyricsDao?.findByMetadata(song.title, song.artist)
            val settings = settingsRepository?.getCurrentSettings()
            val mode = settings?.onlineLyricsMode ?: OnlineLyricsMode.MANUAL

            when (choice) {
                LyricsVersionChoice.LOCAL -> {
                    val localRaw = readLocalLrcRaw(song)
                        ?: cached?.takeIf { isLocalOrImportedSource(it.source) }?.rawLrc?.takeIf { it.isNotBlank() }
                    if (localRaw != null && cached != null) {
                        savedLyricsDao?.updateActiveVersion(cached.songUri, "LOCAL")
                    }
                }
                LyricsVersionChoice.ONLINE -> {
                    if (cached != null) {
                        val onlineRaw = cached.onlineRawLrc.ifBlank {
                            if (!isLocalOrImportedSource(cached.source)) cached.rawLrc else ""
                        }
                        if (onlineRaw.isNotBlank()) {
                            val onlineSrc = cached.onlineSource.ifBlank {
                                cached.source.takeIf { !isLocalOrImportedSource(it) } ?: "lrclib"
                            }
                            val parsed = LrcParser.parseOrPlain(onlineRaw, sourceLabel = onlineSrc)
                            val flag = if (mode == OnlineLyricsMode.PREFER_LOCAL) "ONLINE_PINNED" else "ONLINE"
                            savedLyricsDao?.upsert(
                                cached.copy(
                                    rawLrc = onlineRaw,
                                    source = onlineSrc,
                                    qualityRank = parsed.qualityType().rank,
                                    isSynced = !parsed.isPlainOnly,
                                    hasWordTiming = parsed.hasEnhancedTiming,
                                    hasTranslation = parsed.hasBilingualLines,
                                    activeVersion = flag,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
                LyricsVersionChoice.ORIGINAL -> {
                    if (cached != null && cached.previousRawLrc.isNotBlank()) {
                        val prevSrc = cached.previousSource.ifBlank { "local" }
                        val parsed = LrcParser.parseOrPlain(cached.previousRawLrc, sourceLabel = prevSrc)
                        val rank = cached.previousQualityRank.takeIf { it > 0 } ?: parsed.qualityType().rank
                        savedLyricsDao?.upsert(
                            cached.copy(
                                rawLrc = cached.previousRawLrc,
                                source = prevSrc,
                                qualityRank = rank,
                                isSynced = !parsed.isPlainOnly,
                                hasWordTiming = parsed.hasEnhancedTiming,
                                hasTranslation = parsed.hasBilingualLines,
                                activeVersion = "ORIGINAL",
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }
            resolveLyricsForSong(song, triggerBackgroundAuto = false)
        }

    /**
     * API compatible previa que devuelve el [LrcDocument] resuelto para [song].
     */
    suspend fun loadLyricsForSong(song: Song): LrcDocument =
        resolveLyricsForSong(song, triggerBackgroundAuto = true).document

    suspend fun getRawLyricsForSong(song: Song): String? =
        resolveLyricsForSong(song, triggerBackgroundAuto = false).rawText

    fun observeSavedLyrics(): Flow<List<SavedLyricsEntity>> =
        savedLyricsDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())

    fun observeSavedLyricsCount(): Flow<Int> =
        savedLyricsDao?.observeCount() ?: kotlinx.coroutines.flow.flowOf(0)

    suspend fun saveSavedLyrics(
        songUri: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        rawLrc: String,
        source: String = "manual"
    ): SavedLyricsEntity = withContext(Dispatchers.IO) {
        val parsed = LrcParser.parseOrPlain(rawLrc, sourceLabel = source)
        val newRank = parsed.qualityType().rank
        val existing = savedLyricsDao?.getBySongUri(songUri)
        val prevRaw = when {
            existing != null && existing.previousRawLrc.isNotBlank() -> existing.previousRawLrc
            existing != null && existing.rawLrc.isNotBlank() && existing.rawLrc != rawLrc -> existing.rawLrc
            else -> ""
        }
        val prevSource = when {
            existing != null && existing.previousRawLrc.isNotBlank() -> existing.previousSource
            existing != null && existing.rawLrc.isNotBlank() && existing.rawLrc != rawLrc -> existing.source
            else -> ""
        }
        val prevRank = when {
            existing != null && existing.previousRawLrc.isNotBlank() -> existing.previousQualityRank
            existing != null && existing.rawLrc.isNotBlank() && existing.rawLrc != rawLrc -> existing.qualityRank
            else -> 0
        }
        val isLocalSource = isLocalOrImportedSource(source)
        val keepExistingOnline = isLocalSource && existing != null && existing.onlineRawLrc.isNotBlank()
        val entity = SavedLyricsEntity(
            songUri = songUri,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            rawLrc = rawLrc,
            source = source,
            isSynced = !parsed.isPlainOnly,
            hasWordTiming = parsed.hasEnhancedTiming,
            hasTranslation = parsed.hasBilingualLines,
            updatedAt = System.currentTimeMillis(),
            qualityRank = newRank,
            activeVersion = if (isLocalSource) "LOCAL" else "ONLINE",
            previousRawLrc = prevRaw,
            previousSource = prevSource,
            previousQualityRank = prevRank,
            onlineRawLrc = if (keepExistingOnline) existing!!.onlineRawLrc else if (!isLocalSource) rawLrc else "",
            onlineSource = if (keepExistingOnline) existing!!.onlineSource else if (!isLocalSource) source else "",
            onlineQualityRank = if (keepExistingOnline) existing!!.onlineQualityRank else if (!isLocalSource) newRank else 0
        )
        savedLyricsDao?.upsert(entity)
        entity
    }

    suspend fun deleteSavedLyrics(songUri: String) = withContext(Dispatchers.IO) {
        savedLyricsDao?.deleteBySongUri(songUri)
    }

    /**
     * Inspecciona un archivo de letras seleccionado mediante SAF (sin modificar la carpeta de música),
     * detecta su formato real por contenido/extensión, rechaza formatos cifrados y devuelve una vista previa.
     */
    suspend fun inspectLyricsUri(uri: Uri): Result<LyricsImportPreview> = withContext(Dispatchers.IO) {
        val displayName = resolveDocumentDisplayName(uri)
        val bytesResult = readSafFileBytes(uri, maxBytes = 2 * 1024 * 1024)
        val bytes = bytesResult.getOrElse { err ->
            return@withContext Result.failure(err)
        }
        when (val parsed = LyricsFormatParser.parseBytes(bytes, fileName = displayName)) {
            is LyricsParseResult.Success -> {
                Result.success(
                    LyricsImportPreview(
                        uriString = uri.toString(),
                        fileName = displayName,
                        format = parsed.format,
                        qualityType = parsed.qualityType,
                        document = parsed.document,
                        rawNormalizedText = parsed.rawNormalizedText,
                        lineCount = parsed.document.lines.size,
                        hasBilingualLines = parsed.document.hasBilingualLines,
                        previewLines = parsed.previewLines
                    )
                )
            }
            is LyricsParseResult.Error -> {
                Result.failure(IllegalArgumentException(parsed.message))
            }
        }
    }

    /**
     * Asocia una letra importada y previsualizada a [song] guardándola en Room (`saved_lyrics`)
     * sin alterar archivos de música salvo que [alsoSaveLrcBesideSong] sea true.
     */
    suspend fun applyImportedLyricsToSong(
        song: Song,
        preview: LyricsImportPreview,
        alsoSaveLrcBesideSong: Boolean = false
    ): Result<SavedLyricsEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceTag = "import:${preview.format.key}"
            val saved = saveSavedLyrics(
                songUri = song.uri,
                title = song.title,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs,
                rawLrc = preview.rawNormalizedText,
                source = sourceTag
            )
            if (alsoSaveLrcBesideSong) {
                val exportLrc = LrcParser.toEnhancedLrc(preview.document)
                if (exportLrc.isNotBlank()) {
                    saveLyricsBesideSong(song, exportLrc).getOrThrow()
                }
            }
            saved
        }
    }

    /**
     * Importa múltiples archivos de letras elegidos mediante SAF (`OpenMultipleDocuments`),
     * emparejando cada archivo por nombre/título/artista contra la biblioteca en Room y
     * rechazando archivos cifrados sin interrumpir el lote.
     */
    suspend fun importLyricsBatch(uris: List<Uri>): BatchLyricsImportReport = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext BatchLyricsImportReport()
        val allSongs = songDao.getAllSongsSnapshot().map { it.toDomain() }
        val items = mutableListOf<BatchLyricsImportItem>()
        var imported = 0
        var encrypted = 0
        var noMatch = 0
        var errors = 0

        for (uri in uris) {
            val displayName = resolveDocumentDisplayName(uri)
            val bytes = readSafFileBytes(uri, maxBytes = 2 * 1024 * 1024).getOrElse { err ->
                errors++
                items += BatchLyricsImportItem(
                    uriString = uri.toString(),
                    fileName = displayName,
                    status = BatchLyricsImportStatus.ERROR,
                    message = err.message ?: "No se pudo leer el archivo."
                )
                continue
            }
            when (val parsed = LyricsFormatParser.parseBytes(bytes, fileName = displayName)) {
                is LyricsParseResult.Error -> {
                    if (parsed.isEncrypted) {
                        encrypted++
                        items += BatchLyricsImportItem(
                            uriString = uri.toString(),
                            fileName = displayName,
                            status = BatchLyricsImportStatus.ENCRYPTED,
                            message = parsed.message
                        )
                    } else {
                        errors++
                        items += BatchLyricsImportItem(
                            uriString = uri.toString(),
                            fileName = displayName,
                            status = BatchLyricsImportStatus.ERROR,
                            message = parsed.message
                        )
                    }
                }
                is LyricsParseResult.Success -> {
                    val matched = LyricsFilenameMatcher.findBestSongMatch(displayName, allSongs)
                    if (matched == null) {
                        noMatch++
                        items += BatchLyricsImportItem(
                            uriString = uri.toString(),
                            fileName = displayName,
                            format = parsed.format,
                            qualityType = parsed.qualityType,
                            status = BatchLyricsImportStatus.NO_MATCH,
                            message = "Sin coincidencia clara con una canción de la biblioteca."
                        )
                    } else {
                        saveSavedLyrics(
                            songUri = matched.uri,
                            title = matched.title,
                            artist = matched.artist,
                            album = matched.album,
                            durationMs = matched.durationMs,
                            rawLrc = parsed.rawNormalizedText,
                            source = "import:${parsed.format.key}"
                        )
                        imported++
                        items += BatchLyricsImportItem(
                            uriString = uri.toString(),
                            fileName = displayName,
                            matchedSongTitle = matched.title,
                            matchedSongArtist = matched.artist,
                            matchedSongUri = matched.uri,
                            format = parsed.format,
                            qualityType = parsed.qualityType,
                            status = BatchLyricsImportStatus.IMPORTED,
                            message = "Asignada a '${matched.title}' (${parsed.format.displayLabel})."
                        )
                    }
                }
            }
        }

        BatchLyricsImportReport(
            totalFiles = uris.size,
            importedCount = imported,
            encryptedCount = encrypted,
            noMatchCount = noMatch,
            errorCount = errors,
            items = items
        )
    }

    private fun resolveDocumentDisplayName(uri: Uri): String {
        val fromCursor = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return fromCursor ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "letra.txt"
    }

    private fun readSafFileBytes(uri: Uri, maxBytes: Int): Result<ByteArray> = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val raw = input.readBytes()
            if (raw.size > maxBytes) {
                error("El archivo supera el límite máximo permitido (${maxBytes / 1024} KB).")
            }
            raw
        } ?: error("No se pudo abrir el archivo seleccionado.")
    }

    /**
     * Escribe explícitamente un archivo `<nombreBase>.lrc` junto a la pista de audio dentro
     * de su árbol SAF autorizado y actualiza `songs.lrcUri`.
     */
    suspend fun saveLyricsBesideSong(song: Song, rawLrc: String): Result<String> = withContext(Dispatchers.IO) {
        if (rawLrc.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("No hay texto de letra para guardar."))
        }
        if (song.folderUri.isBlank()) {
            return@withContext Result.failure(IllegalStateException("La pista no pertenece a una carpeta SAF autorizada."))
        }

        runCatching {
            val treeRoot = DocumentFile.fromTreeUri(context, Uri.parse(song.folderUri))
                ?: error("No se pudo acceder a la carpeta autorizada.")

            var targetDir: DocumentFile = treeRoot
            val segments = song.folderPath.split('/').filter { it.isNotBlank() }
            val subSegments = if (segments.isNotEmpty() && segments.first().equals(treeRoot.name, ignoreCase = true)) {
                segments.drop(1)
            } else {
                emptyList()
            }
            for (seg in subSegments) {
                val child = targetDir.findFile(seg)
                if (child != null && child.isDirectory) {
                    targetDir = child
                }
            }

            val baseName = song.fileName.substringBeforeLast('.').ifBlank { song.title }
            val lrcFileName = "$baseName.lrc"
            val existing = targetDir.findFile(lrcFileName)
            val lrcDoc = existing ?: targetDir.createFile("application/octet-stream", lrcFileName)
                ?: error("Permiso SAF insuficiente para crear $lrcFileName en la carpeta.")

            context.contentResolver.openOutputStream(lrcDoc.uri, "wt")?.use { out ->
                out.write(TextEncodingFixer.encodeUtf8NoBom(rawLrc))
                out.flush()
            } ?: error("No se pudo escribir $lrcFileName.")

            val lrcUriStr = lrcDoc.uri.toString()
            if (song.id > 0L) {
                songDao.updateLrcUri(song.id, lrcUriStr)
            }
            saveSavedLyrics(
                songUri = song.uri,
                title = song.title,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs,
                rawLrc = rawLrc,
                source = "local"
            )
            lrcUriStr
        }
    }

    // ==========================================
    // Calificaciones locales con estrellas (100% offline)
    // ==========================================

    suspend fun rateSong(song: Song, rawStars: Float): RatingActionResult = withContext(Dispatchers.IO) {
        val dao = songRatingDao ?: return@withContext RatingActionResult(
            success = false,
            rating = 0f,
            message = "Almacenamiento de calificaciones no disponible."
        )
        val ratingSettings = settingsRepository?.getCurrentSettings()?.ratingSettings ?: RatingSettings()
        val normalized = RatingKeyHelper.normalizeRatingValue(rawStars, ratingSettings.allowHalfStars)
        val stableKey = RatingKeyHelper.computeStableKey(song)
        val existingByKey = dao.getByStableKey(stableKey)
        val existingByUri = if (existingByKey == null && song.uri.isNotBlank()) {
            dao.getByFallbackUri(song.uri)
        } else null
        val existing = existingByKey ?: existingByUri

        if (normalized <= 0f) {
            dao.deleteByStableKey(stableKey)
            if (existing != null && existing.stableKey != stableKey) {
                dao.deleteByStableKey(existing.stableKey)
            }
            if (song.uri.isNotBlank()) {
                dao.deleteByFallbackUri(song.uri)
            }
            var tagUpdated = false
            var suffix = ""
            if (ratingSettings.writeRatingToFileTags && song.uri.isNotBlank()) {
                val outcome = tagEditor.writeRatingToUri(
                    uri = Uri.parse(song.uri),
                    fileName = song.fileName,
                    format = song.format,
                    ratingStars = 0f
                )
                tagUpdated = outcome.fileUpdated
                if (outcome.fileUpdated) suffix = " (etiqueta de archivo limpiada)"
            }
            return@withContext RatingActionResult(
                success = true,
                rating = 0f,
                message = "Calificación quitada de '${song.title}'$suffix.",
                fileTagUpdated = tagUpdated
            )
        }

        if (existingByUri != null && existingByUri.stableKey != stableKey) {
            dao.deleteByStableKey(existingByUri.stableKey)
        }
        dao.upsert(
            SongRatingEntity(
                stableKey = stableKey,
                fallbackUri = song.uri,
                rating = normalized,
                ratedAtMs = System.currentTimeMillis(),
                title = song.title,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs
            )
        )

        var tagUpdated = false
        var tagNote = ""
        if (ratingSettings.writeRatingToFileTags && song.uri.isNotBlank()) {
            val outcome = tagEditor.writeRatingToUri(
                uri = Uri.parse(song.uri),
                fileName = song.fileName,
                format = song.format,
                ratingStars = normalized
            )
            tagUpdated = outcome.fileUpdated
            tagNote = if (outcome.fileUpdated) {
                " · etiqueta escrita"
            } else {
                " · solo en app"
            }
        }
        val label = RatingKeyHelper.formatStars(normalized)
        RatingActionResult(
            success = true,
            rating = normalized,
            message = "'${song.title}' calificada con $label ★$tagNote.",
            fileTagUpdated = tagUpdated
        )
    }

    suspend fun rateSongs(songs: List<Song>, rawStars: Float): RatingBatchResult = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) {
            return@withContext RatingBatchResult(0, 0, 0, "Sin canciones seleccionadas.")
        }
        val ratingSettings = settingsRepository?.getCurrentSettings()?.ratingSettings ?: RatingSettings()
        val normalized = RatingKeyHelper.normalizeRatingValue(rawStars, ratingSettings.allowHalfStars)
        var savedCount = 0
        var tagUpdatedCount = 0
        for (song in songs) {
            val res = rateSong(song, normalized)
            if (res.success) savedCount++
            if (res.fileTagUpdated) tagUpdatedCount++
        }
        val message = if (normalized <= 0f) {
            "Calificación quitada en $savedCount canciones."
        } else {
            val label = RatingKeyHelper.formatStars(normalized)
            val tagExtra = if (tagUpdatedCount > 0) " ($tagUpdatedCount etiquetas en archivo)" else ""
            "$savedCount canciones calificadas con $label ★$tagExtra."
        }
        RatingBatchResult(
            totalCount = songs.size,
            savedCount = savedCount,
            fileTagUpdatedCount = tagUpdatedCount,
            message = message
        )
    }

    fun buildRatingStats(songs: List<Song>, lookup: RatingLookup): RatingStatsSummary {
        val buckets = (1..5).associateWith { 0 }.toMutableMap()
        val exactBuckets = linkedMapOf<Float, Int>()
        val ratedPairs = mutableListOf<Pair<Song, SongRating>>()
        var sum = 0f

        for (song in songs) {
            val entry = lookup.entryFor(song)
            if (entry != null && entry.rating > 0f) {
                ratedPairs += song to entry
                sum += entry.rating
                val wholeBucket = entry.rating.toInt().coerceIn(1, 5)
                buckets[wholeBucket] = (buckets[wholeBucket] ?: 0) + 1
                val roundedHalf = (entry.rating * 2f).roundToInt() / 2f
                exactBuckets[roundedHalf] = (exactBuckets[roundedHalf] ?: 0) + 1
            }
        }
        val ratedCount = ratedPairs.size
        val unratedCount = (songs.size - ratedCount).coerceAtLeast(0)
        val avg = if (ratedCount == 0) 0f else sum / ratedCount.toFloat()
        val topRated = ratedPairs.sortedWith(
            compareByDescending<Pair<Song, SongRating>> { it.second.rating }
                .thenByDescending { it.second.ratedAtMs }
                .thenByDescending { it.first.playCount }
        ).take(25)

        return RatingStatsSummary(
            totalSongs = songs.size,
            ratedCount = ratedCount,
            unratedCount = unratedCount,
            averageRating = avg,
            starBuckets = buckets,
            exactBuckets = exactBuckets,
            topRatedSongs = topRated
        )
    }

    suspend fun getRatingStatsSnapshot(): RatingStatsSummary = withContext(Dispatchers.IO) {
        val songs = songDao.getAllSongsSnapshot().map { it.toDomain() }
        val lookup = getRatingLookupSnapshot()
        buildRatingStats(songs, lookup)
    }

    suspend fun exportRatingsJson(): String = withContext(Dispatchers.IO) {
        val entries = songRatingDao?.getAllSnapshot()?.map { it.toDomain() } ?: emptyList()
        val root = JSONObject().apply {
            put("app", "Demuvys")
            put("exportedAtMs", System.currentTimeMillis())
            put("count", entries.size)
            put("songRatings", JSONArray().apply {
                entries.forEach { item ->
                    put(
                        JSONObject()
                            .put("stableKey", item.stableKey)
                            .put("fallbackUri", item.fallbackUri)
                            .put("rating", item.rating.toDouble())
                            .put("ratedAtMs", item.ratedAtMs)
                            .put("title", item.title)
                            .put("artist", item.artist)
                            .put("album", item.album)
                            .put("durationMs", item.durationMs)
                    )
                }
            })
        }
        root.toString(2)
    }

    // ==========================================
    // Reparación de acentos / codificación de etiquetas
    // ==========================================

    fun observeAppliedTagFixes(): Flow<List<TagTextFixEntity>> =
        tagTextFixDao?.observeApplied() ?: flowOf(emptyList())

    suspend fun getAppliedTagFixesSnapshot(): List<TagTextFixEntity> = withContext(Dispatchers.IO) {
        tagTextFixDao?.getAppliedSnapshot().orEmpty()
    }

    /**
     * Aplica reparaciones recuperables únicamente en Room y las registra en `tag_text_fixes`
     * para que no se reviertan en reescaneos y puedan deshacerse.
     */
    suspend fun applyAppOnlyTagFixes(reports: List<TagTextIssueReport>): TagRewriteSummary =
        withContext(Dispatchers.IO) {
            if (reports.isEmpty()) return@withContext TagRewriteSummary()
            var repaired = 0
            var unchanged = 0
            var failed = 0
            val details = mutableListOf<String>()
            val fixEntities = mutableListOf<TagTextFixEntity>()
            val now = System.currentTimeMillis()

            for (report in reports) {
                val song = songDao.getSongById(report.song.id)?.toDomain() ?: report.song
                val recoverable = report.issues.filter { it.isRecoverable && it.before != it.after }
                if (recoverable.isEmpty()) {
                    unchanged++
                    continue
                }
                var title = song.title
                var artist = song.artist
                var album = song.album
                var albumArtist = song.albumArtist
                var genre = song.genre
                var composer = song.composer

                recoverable.forEach { issue ->
                    when (issue.fieldKey) {
                        "title" -> title = issue.after
                        "artist" -> artist = issue.after
                        "album" -> album = issue.after
                        "albumArtist" -> albumArtist = issue.after
                        "genre" -> genre = issue.after
                        "composer" -> composer = issue.after
                    }
                    fixEntities += TagTextFixEntity(
                        songId = song.id,
                        fieldName = issue.fieldKey,
                        originalValue = issue.before,
                        fixedValue = issue.after,
                        fixedAtMs = now,
                        isApplied = true
                    )
                }

                runCatching {
                    songDao.updateSongMetadata(
                        songId = song.id,
                        title = title,
                        artist = artist,
                        album = album,
                        albumArtist = albumArtist,
                        genre = genre,
                        composer = composer,
                        trackNumber = song.trackNumber,
                        discNumber = song.discNumber,
                        year = song.year,
                        modifiedAt = song.dateModified
                    )
                    repaired++
                }.onFailure { err ->
                    failed++
                    details += "${song.fileName}: ${err.message ?: "error al guardar"}"
                }
            }

            if (fixEntities.isNotEmpty()) {
                tagTextFixDao?.upsertAll(fixEntities)
            }
            TagRewriteSummary(
                repairedCount = repaired,
                unchangedCount = unchanged,
                failedCount = failed,
                details = details
            )
        }

    /**
     * Revierte reparaciones aplicadas "solo en la app" restaurando los valores originales.
     */
    suspend fun undoAppOnlyTagFixes(songId: Long? = null): Int = withContext(Dispatchers.IO) {
        val dao = tagTextFixDao ?: return@withContext 0
        val entries = if (songId != null) {
            dao.getForSong(songId).filter { it.isApplied }
        } else {
            dao.getAppliedSnapshot()
        }
        if (entries.isEmpty()) return@withContext 0

        var restoredSongs = 0
        entries.groupBy { it.songId }.forEach { (sid, fixes) ->
            val entity = songDao.getSongById(sid) ?: return@forEach
            var title = entity.title
            var artist = entity.artist
            var album = entity.album
            var albumArtist = entity.albumArtist
            var genre = entity.genre
            var composer = entity.composer
            fixes.forEach { fix ->
                when (fix.fieldName) {
                    "title" -> title = fix.originalValue
                    "artist" -> artist = fix.originalValue
                    "album" -> album = fix.originalValue
                    "albumArtist" -> albumArtist = fix.originalValue
                    "genre" -> genre = fix.originalValue
                    "composer" -> composer = fix.originalValue
                }
            }
            songDao.updateSongMetadata(
                songId = entity.id,
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                genre = genre,
                composer = composer,
                trackNumber = entity.trackNumber,
                discNumber = entity.discNumber,
                year = entity.year,
                modifiedAt = entity.dateModified
            )
            restoredSongs++
        }

        if (songId != null) {
            dao.deleteForSong(songId)
        } else {
            dao.deleteAll()
        }
        restoredSongs
    }

    /**
     * Reaplica reparaciones guardadas en `tag_text_fixes` para garantizar que ningún reescaneo las revierta.
     */
    suspend fun reapplySavedTagFixes(): Int = withContext(Dispatchers.IO) {
        val fixes = tagTextFixDao?.getAppliedSnapshot().orEmpty()
        if (fixes.isEmpty()) return@withContext 0
        var count = 0
        fixes.groupBy { it.songId }.forEach { (sid, songFixes) ->
            val entity = songDao.getSongById(sid) ?: return@forEach
            var title = entity.title
            var artist = entity.artist
            var album = entity.album
            var albumArtist = entity.albumArtist
            var genre = entity.genre
            var composer = entity.composer
            var changed = false
            songFixes.forEach { fix ->
                when (fix.fieldName) {
                    "title" -> if (title != fix.fixedValue) { title = fix.fixedValue; changed = true }
                    "artist" -> if (artist != fix.fixedValue) { artist = fix.fixedValue; changed = true }
                    "album" -> if (album != fix.fixedValue) { album = fix.fixedValue; changed = true }
                    "albumArtist" -> if (albumArtist != fix.fixedValue) { albumArtist = fix.fixedValue; changed = true }
                    "genre" -> if (genre != fix.fixedValue) { genre = fix.fixedValue; changed = true }
                    "composer" -> if (composer != fix.fixedValue) { composer = fix.fixedValue; changed = true }
                }
            }
            if (changed) {
                songDao.updateSongMetadata(
                    songId = entity.id,
                    title = title,
                    artist = artist,
                    album = album,
                    albumArtist = albumArtist,
                    genre = genre,
                    composer = composer,
                    trackNumber = entity.trackNumber,
                    discNumber = entity.discNumber,
                    year = entity.year,
                    modifiedAt = entity.dateModified
                )
                count++
            }
        }
        count
    }

    /**
     * Reescribe físicamente en archivo las etiquetas reparadas de las canciones seleccionadas,
     * usando la versión ID3 configurada (ID3v2.3 UTF-16 o ID3v2.4 UTF-8), validación previa
     * y respaldo `.bak` opcional.
     */
    suspend fun rewriteFixedTagsToFiles(
        reports: List<TagTextIssueReport>,
        createBackup: Boolean,
        onProgress: ((current: Int, total: Int, title: String) -> Unit)? = null
    ): TagRewriteSummary = withContext(Dispatchers.IO) {
        if (reports.isEmpty()) return@withContext TagRewriteSummary()
        val id3Version = settingsRepository?.getCurrentSettings()?.id3WriteVersion ?: Id3WriteVersion.V2_3_UTF16
        var repaired = 0
        var unchanged = 0
        var failed = 0
        val details = mutableListOf<String>()

        reports.forEachIndexed { idx, report ->
            val song = songDao.getSongById(report.song.id)?.toDomain() ?: report.song
            onProgress?.invoke(idx + 1, reports.size, song.title)
            val recoverable = report.issues.filter { it.isRecoverable && it.before != it.after }
            if (recoverable.isEmpty()) {
                unchanged++
                return@forEachIndexed
            }

            var title = song.title
            var artist = song.artist
            var album = song.album
            var albumArtist = song.albumArtist
            var genre = song.genre
            var composer = song.composer
            recoverable.forEach { issue ->
                when (issue.fieldKey) {
                    "title" -> title = issue.after
                    "artist" -> artist = issue.after
                    "album" -> album = issue.after
                    "albumArtist" -> albumArtist = issue.after
                    "genre" -> genre = issue.after
                    "composer" -> composer = issue.after
                }
            }

            val edit = AudioMetadataEdit(
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                genre = genre,
                composer = composer,
                trackNumber = song.trackNumber,
                discNumber = song.discNumber,
                year = song.year,
                coverArt = CoverArtUpdate.Keep,
                createBackup = createBackup
            )

            val outcome = tagEditor.writeTagsToUri(
                uri = Uri.parse(song.uri),
                fileName = song.fileName,
                format = song.format,
                edit = edit,
                folderUri = song.folderUri,
                createBackup = createBackup,
                id3WriteVersion = id3Version
            )

            if (outcome.fileUpdated) {
                songDao.updateSongMetadata(
                    songId = song.id,
                    title = title,
                    artist = artist,
                    album = album,
                    albumArtist = albumArtist,
                    genre = genre,
                    composer = composer,
                    trackNumber = song.trackNumber,
                    discNumber = song.discNumber,
                    year = song.year
                )
                tagTextFixDao?.deleteForSong(song.id)
                repaired++
            } else {
                failed++
                details += "${song.fileName}: ${outcome.message}"
            }
        }

        TagRewriteSummary(
            repairedCount = repaired,
            unchangedCount = unchanged,
            failedCount = failed,
            details = details
        )
    }

    /**
     * Migración única en segundo plano: vuelve a leer las cabeceras de texto de cada canción con el
     * nuevo decodificador respetando los arreglos guardados en `tag_text_fixes`, sin bloquear la UI.
     */
    suspend fun reanalyzeLibraryTagsForEncoding(
        onProgress: ((current: Int, total: Int) -> Unit)? = null
    ): TagRewriteSummary = withContext(Dispatchers.IO) {
        val entities = songDao.getAllSongsSnapshot()
        val total = entities.size
        val existingFixes = tagTextFixDao?.getAppliedSnapshot()
            ?.groupBy { it.songId }
            .orEmpty()
        val decoderPref = settingsRepository?.getCurrentSettings()?.audioDsp?.decoderPreference
            ?: DecoderPreference.AUTO
        var repaired = 0
        var unchanged = 0
        var failed = 0
        val details = mutableListOf<String>()

        entities.forEachIndexed { idx, entity ->
            if (idx % 10 == 0 || idx == total - 1) {
                onProgress?.invoke(idx + 1, total)
            }
            val fixedFields = existingFixes[entity.id]?.map { it.fieldName }?.toSet().orEmpty()
            val parsed = runCatching {
                AudioHeaderParser.parse(
                    context = context,
                    uri = Uri.parse(entity.uri),
                    fileName = entity.fileName,
                    sizeBytes = entity.sizeBytes,
                    decoderPreference = decoderPref
                )
            }.getOrNull()

            if (parsed == null) {
                failed++
                return@forEachIndexed
            }

            val baseName = entity.fileName.substringBeforeLast('.').ifBlank { entity.fileName }
            fun pick(field: String, current: String, fresh: String, defaultPlaceholder: String? = null): String {
                if (field in fixedFields) return current
                val isSuspicious = TextEncodingFixer.isSuspiciousText(current)
                val isPlaceholder = current.isBlank() || (defaultPlaceholder != null && current == defaultPlaceholder)
                if (!isSuspicious && !isPlaceholder) {
                    // Respeta ediciones manuales limpias hechas desde el editor de metadatos
                    return current
                }
                val candidate = if (fresh.isNotBlank() && (!isSuspicious || !TextEncodingFixer.isSuspiciousText(fresh))) {
                    fresh
                } else {
                    TextEncodingFixer.repairMojibake(current)
                }
                return if (candidate.isNotBlank()) candidate else current
            }

            val newTitle = pick("title", entity.title, parsed.title, defaultPlaceholder = baseName)
            val newArtist = pick("artist", entity.artist, parsed.artist, defaultPlaceholder = "Artista desconocido")
            val newAlbum = pick("album", entity.album, parsed.album, defaultPlaceholder = "Álbum desconocido")
            val newAlbumArtist = pick("albumArtist", entity.albumArtist, parsed.albumArtist, defaultPlaceholder = "Artista desconocido")
            val newGenre = pick("genre", entity.genre, parsed.genre)
            val newComposer = pick("composer", entity.composer, parsed.composer)

            val changed = newTitle != entity.title ||
                newArtist != entity.artist ||
                newAlbum != entity.album ||
                newAlbumArtist != entity.albumArtist ||
                newGenre != entity.genre ||
                newComposer != entity.composer

            if (changed) {
                songDao.updateSongMetadata(
                    songId = entity.id,
                    title = newTitle,
                    artist = newArtist,
                    album = newAlbum,
                    albumArtist = newAlbumArtist,
                    genre = newGenre,
                    composer = newComposer,
                    trackNumber = entity.trackNumber,
                    discNumber = entity.discNumber,
                    year = entity.year,
                    modifiedAt = entity.dateModified
                )
                repaired++
            } else {
                unchanged++
            }
        }

        reapplySavedTagFixes()
        settingsRepository?.setTagTextReviewPending(false)

        TagRewriteSummary(
            repairedCount = repaired,
            unchangedCount = unchanged,
            failedCount = failed,
            details = details
        )
    }
}

