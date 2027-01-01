package com.example.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.audio.PlaybackController
import com.example.data.db.DjDao
import com.example.data.db.HiddenSongEntity
import com.example.data.memory.UiMemoryStore
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.AudioDeleteTarget
import com.example.data.repository.BatchDeleteResult
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.BatchAudioMetadataEdit
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.data.scanner.ScanProgressState
import com.example.dj.mix.AutoDjPlanner
import com.example.dj.mix.DjMixRenderService
import com.example.dj.mix.MixOfflineRenderer
import com.example.dj.mix.MixRenderCoordinator
import com.example.dj.mix.MixedPlaylistPlaybackController
import com.example.dj.model.AutoDjSortMode
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.MixProject
import com.example.dj.model.MixRenderState
import com.example.dj.model.MixTimelineTrack
import com.example.model.AlbumSummary
import com.example.model.ArtistSummary
import com.example.model.AutoMixIntensity
import com.example.model.GenreSummary
import com.example.model.LibraryHealthSummary
import com.example.model.ListeningStatsSummary
import com.example.model.MusicFolder
import com.example.model.PlaybackHistoryEntry
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import com.example.model.ScrobbleEntry
import com.example.model.TransitionPresetKind
import com.example.data.repository.LastFmRepository
import com.example.data.repository.OnlineRatingsRepository
import com.example.model.CollectionCommunitySort
import com.example.model.CommunityRatingFilter
import com.example.model.LastFmAlbumInfo
import com.example.model.LastFmArtistInfo
import com.example.model.LastFmSettings
import com.example.model.OnlineMatchCandidate
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingLookup
import com.example.model.OnlineRatingRecord
import com.example.model.OnlineRatingSettings
import com.example.model.OnlineRatingSource
import com.example.model.OnlineRatingTargetType
import com.example.model.RatingFilter
import com.example.model.RatingLookup
import com.example.model.RatingSettings
import com.example.model.RatingStatsSummary
import com.example.model.SmartPlaylist
import com.example.model.Song
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.TopAlbumStat
import com.example.model.TopArtistStat
import com.example.model.TagRewriteSummary
import com.example.model.TagTextIssueReport
import com.example.model.UiMemoryMode
import com.example.text.Id3WriteVersion
import com.example.text.TextEncodingFixer
import com.example.ui.screens.AlphaIndexData
import com.example.ui.screens.buildAlphaIndexData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel principal de la biblioteca local por carpetas.
 * Soporta paginación para +10,000 canciones, estadísticas/historial, playlists inteligentes,
 * editor de metadatos individual y por lotes, y herramientas offline de diagnóstico.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val settingsRepository: SettingsRepository,
    private val toolsAnalyzer: LibraryToolsAnalyzer,
    private val lastFmRepository: LastFmRepository? = null,
    private val onlineRatingsRepository: OnlineRatingsRepository? = null,
    private val mixedPlaylistPlaybackController: MixedPlaylistPlaybackController? = null,
    private val autoDjPlanner: AutoDjPlanner? = null,
    private val mixRenderCoordinator: MixRenderCoordinator? = null,
    private val djDao: DjDao? = null,
    private val appContext: Context? = null,
    private val uiMemoryStore: UiMemoryStore? = null
) : ViewModel() {

    private var userModifiedFilters = false

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortField = MutableStateFlow(SortField.TITLE)
    val sortField: StateFlow<SortField> = _sortField.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.ASC)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _statusMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val statusMessages: SharedFlow<String> = _statusMessages.asSharedFlow()

    private val _selectedSongIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedSongIds: StateFlow<Set<Long>> = _selectedSongIds.asStateFlow()

    data class HideUndoPrompt(
        val hiddenEntities: List<HiddenSongEntity>,
        val message: String,
        val timestampMs: Long = System.currentTimeMillis()
    )

    private val _hideUndoPrompts = MutableSharedFlow<HideUndoPrompt>(extraBufferCapacity = 4)
    val hideUndoPrompts: SharedFlow<HideUndoPrompt> = _hideUndoPrompts.asSharedFlow()

    private val _batchDeleteResult = MutableStateFlow<BatchDeleteResult?>(null)
    val batchDeleteResult: StateFlow<BatchDeleteResult?> = _batchDeleteResult.asStateFlow()

    private val _healthSummary = MutableStateFlow(LibraryHealthSummary())
    val healthSummary: StateFlow<LibraryHealthSummary> = _healthSummary.asStateFlow()

    private val _isAnalyzingHealth = MutableStateFlow(false)
    val isAnalyzingHealth: StateFlow<Boolean> = _isAnalyzingHealth.asStateFlow()

    private val _encodingIssues = MutableStateFlow<List<TagTextIssueReport>>(emptyList())
    val encodingIssues: StateFlow<List<TagTextIssueReport>> = _encodingIssues.asStateFlow()

    private val _isScanningEncoding = MutableStateFlow(false)
    val isScanningEncoding: StateFlow<Boolean> = _isScanningEncoding.asStateFlow()

    private val _isRewritingTags = MutableStateFlow(false)
    val isRewritingTags: StateFlow<Boolean> = _isRewritingTags.asStateFlow()

    private val _tagRewriteProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val tagRewriteProgress: StateFlow<Pair<Int, Int>?> = _tagRewriteProgress.asStateFlow()

    private val _tagRewriteSummary = MutableStateFlow<TagRewriteSummary?>(null)
    val tagRewriteSummary: StateFlow<TagRewriteSummary?> = _tagRewriteSummary.asStateFlow()

    val appliedTagFixCount: StateFlow<Int> = libraryRepository.observeAppliedTagFixes()
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val tagTextReviewPending: StateFlow<Boolean> = settingsRepository.settingsFlow
        .map { it.tagTextReviewPending }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val id3WriteVersion: StateFlow<Id3WriteVersion> = settingsRepository.settingsFlow
        .map { it.id3WriteVersion }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Id3WriteVersion.V2_3_UTF16)

    private val _ratingFilter = MutableStateFlow(RatingFilter.ALL)
    val ratingFilter: StateFlow<RatingFilter> = _ratingFilter.asStateFlow()

    private val _communityRatingFilter = MutableStateFlow(CommunityRatingFilter.ALL)
    val communityRatingFilter: StateFlow<CommunityRatingFilter> = _communityRatingFilter.asStateFlow()

    private val _albumCollectionSort = MutableStateFlow(CollectionCommunitySort.NAME)
    val albumCollectionSort: StateFlow<CollectionCommunitySort> = _albumCollectionSort.asStateFlow()

    private val _artistCollectionSort = MutableStateFlow(CollectionCommunitySort.NAME)
    val artistCollectionSort: StateFlow<CollectionCommunitySort> = _artistCollectionSort.asStateFlow()

    private val _onlineLoadingKeys = MutableStateFlow<Set<String>>(emptySet())
    val onlineLoadingKeys: StateFlow<Set<String>> = _onlineLoadingKeys.asStateFlow()

    private val _autoMixProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val autoMixProgress: StateFlow<Pair<Int, Int>?> = _autoMixProgress.asStateFlow()

    private val _autoMixStatusText = MutableStateFlow<String?>(null)
    val autoMixStatusText: StateFlow<String?> = _autoMixStatusText.asStateFlow()

    val mixRenderState: StateFlow<MixRenderState> =
        mixRenderCoordinator?.renderState ?: MutableStateFlow(MixRenderState()).asStateFlow()

    val lastFmSettings: StateFlow<LastFmSettings> = settingsRepository.settingsFlow
        .map { it.lastFm }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LastFmSettings())

    val ratingSettings: StateFlow<RatingSettings> = settingsRepository.settingsFlow
        .map { it.ratingSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RatingSettings())

    val artistSettings: StateFlow<com.example.model.ArtistSettings> = settingsRepository.settingsFlow
        .map { it.artistSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.example.model.ArtistSettings())

    val epSettings: StateFlow<com.example.model.EpSettings> = settingsRepository.settingsFlow
        .map { it.epSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.example.model.EpSettings())

    val albumReleaseTypes: StateFlow<Map<String, Pair<com.example.model.ReleaseType, com.example.model.ReleaseTypeSource>>> =
        libraryRepository.observeAlbumReleaseTypes()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val epSuggestions: StateFlow<List<com.example.model.EpSuggestion>> =
        libraryRepository.observeEpSuggestions()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val onlineRatingSettings: StateFlow<OnlineRatingSettings> = settingsRepository.settingsFlow
        .map { it.onlineRatingSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OnlineRatingSettings())

    val ratingLookup: StateFlow<RatingLookup> = libraryRepository.observeRatingLookup()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RatingLookup.EMPTY)

    val onlineRatingLookup: StateFlow<OnlineRatingLookup> = (
        onlineRatingsRepository?.observeAllCachedRatings()?.map { OnlineRatingLookup(it) }
            ?: flowOf(OnlineRatingLookup.EMPTY)
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OnlineRatingLookup.EMPTY)

    val scanState: StateFlow<ScanProgressState> = libraryRepository.scanState

    val songCount: StateFlow<Int> = libraryRepository.observeSongCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private data class SongQueryParams(
        val query: String,
        val sortField: SortField,
        val sortOrder: SortOrder,
        val ratingFilter: RatingFilter,
        val communityFilter: CommunityRatingFilter
    )

    val pagedSongs: Flow<PagingData<Song>> = combine(
        _searchQuery,
        _sortField,
        _sortOrder,
        _ratingFilter,
        _communityRatingFilter
    ) { q, f, o, rf, cf ->
        SongQueryParams(q, f, o, rf, cf)
    }.flatMapLatest { params ->
        val needsInMemoryRatings = params.sortField == SortField.RATING ||
            params.sortField == SortField.COMMUNITY_RATING ||
            params.ratingFilter != RatingFilter.ALL ||
            params.communityFilter != CommunityRatingFilter.ALL
        val needsSpanishTextHandling = params.query.isNotBlank() ||
            params.sortField in setOf(SortField.TITLE, SortField.ARTIST, SortField.ALBUM)
        if (!needsInMemoryRatings && !needsSpanishTextHandling) {
            libraryRepository.pagingSongs(params.query, params.sortField, params.sortOrder)
        } else {
            val baseField = if (params.sortField == SortField.RATING || params.sortField == SortField.COMMUNITY_RATING) {
                SortField.TITLE
            } else {
                params.sortField
            }
            combine(
                libraryRepository.observeSongsSorted("", baseField, params.sortOrder),
                libraryRepository.observeRatingLookup(),
                onlineRatingLookup
            ) { list, lookup, onlineLookup ->
                val textFiltered = applySpanishSearchAndSort(
                    songs = list,
                    query = params.query,
                    sortField = params.sortField,
                    sortOrder = params.sortOrder
                )
                PagingData.from(
                    filterAndSortSongsCombined(
                        songs = textFiltered,
                        sortField = params.sortField,
                        sortOrder = params.sortOrder,
                        ratingFilter = params.ratingFilter,
                        communityFilter = params.communityFilter,
                        ratingLookup = lookup,
                        onlineLookup = onlineLookup
                    )
                )
            }
        }
    }.flowOn(Dispatchers.Default).cachedIn(viewModelScope)

    val allSongsForQueue: StateFlow<List<Song>> = combine(
        _searchQuery,
        _sortField,
        _sortOrder,
        _ratingFilter,
        _communityRatingFilter
    ) { q, f, o, rf, cf ->
        SongQueryParams(q, f, o, rf, cf)
    }.flatMapLatest { params ->
        val baseField = if (params.sortField == SortField.RATING || params.sortField == SortField.COMMUNITY_RATING) {
            SortField.TITLE
        } else {
            params.sortField
        }
        combine(
            libraryRepository.observeSongsSorted("", baseField, params.sortOrder),
            libraryRepository.observeRatingLookup(),
            onlineRatingLookup
        ) { list, lookup, onlineLookup ->
            val textFiltered = applySpanishSearchAndSort(
                songs = list,
                query = params.query,
                sortField = params.sortField,
                sortOrder = params.sortOrder
            )
            filterAndSortSongsCombined(
                songs = textFiltered,
                sortField = params.sortField,
                sortOrder = params.sortOrder,
                ratingFilter = params.ratingFilter,
                communityFilter = params.communityFilter,
                ratingLookup = lookup,
                onlineLookup = onlineLookup
            )
        }
    }.conflate().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun applySpanishSearchAndSort(
        songs: List<Song>,
        query: String,
        sortField: SortField,
        sortOrder: SortOrder
    ): List<Song> {
        val normQuery = TextEncodingFixer.normalizeForSearch(query)
        val filtered = if (normQuery.isEmpty()) {
            songs
        } else {
            songs.filter { song ->
                TextEncodingFixer.normalizeForSearch(song.title).contains(normQuery) ||
                    TextEncodingFixer.normalizeForSearch(song.artist).contains(normQuery) ||
                    TextEncodingFixer.normalizeForSearch(song.displayArtist()).contains(normQuery) ||
                    song.artists.any { TextEncodingFixer.normalizeForSearch(it).contains(normQuery) } ||
                    TextEncodingFixer.normalizeForSearch(song.album).contains(normQuery) ||
                    TextEncodingFixer.normalizeForSearch(song.genre).contains(normQuery) ||
                    TextEncodingFixer.normalizeForSearch(song.composer).contains(normQuery) ||
                    song.format.contains(query.trim(), ignoreCase = true)
            }
        }
        val collator = TextEncodingFixer.spanishCollator()
        return when (sortField) {
            SortField.TITLE -> if (sortOrder == SortOrder.ASC) {
                filtered.sortedWith { a, b -> collator.compare(a.title, b.title) }
            } else {
                filtered.sortedWith { a, b -> collator.compare(b.title, a.title) }
            }
            SortField.ARTIST -> if (sortOrder == SortOrder.ASC) {
                filtered.sortedWith { a, b ->
                    val c = collator.compare(a.artist, b.artist)
                    if (c != 0) c else {
                        val c2 = collator.compare(a.album, b.album)
                        if (c2 != 0) c2 else a.trackNumber.compareTo(b.trackNumber)
                    }
                }
            } else {
                filtered.sortedWith { a, b ->
                    val c = collator.compare(b.artist, a.artist)
                    if (c != 0) c else collator.compare(a.album, b.album)
                }
            }
            SortField.ALBUM -> if (sortOrder == SortOrder.ASC) {
                filtered.sortedWith { a, b ->
                    val c = collator.compare(a.album, b.album)
                    if (c != 0) c else {
                        val d = a.discNumber.compareTo(b.discNumber)
                        if (d != 0) d else a.trackNumber.compareTo(b.trackNumber)
                    }
                }
            } else {
                filtered.sortedWith { a, b ->
                    val c = collator.compare(b.album, a.album)
                    if (c != 0) c else a.trackNumber.compareTo(b.trackNumber)
                }
            }
            else -> filtered
        }
    }

    private val _songAlphaIndexRequested = MutableStateFlow(false)
    val songAlphaIndex: StateFlow<AlphaIndexData> = combine(
        _songAlphaIndexRequested,
        allSongsForQueue
    ) { requested, songs ->
        if (!requested || songs.size < 60) {
            AlphaIndexData()
        } else {
            val names = ArrayList<String>(songs.size)
            for (i in songs.indices) {
                names.add(songs[i].title)
            }
            buildAlphaIndexData(names)
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AlphaIndexData())

    fun requestSongAlphaIndex() {
        if (!_songAlphaIndexRequested.value) {
            _songAlphaIndexRequested.value = true
        }
    }

    val ratingStats: StateFlow<RatingStatsSummary> = combine(
        libraryRepository.observeSongsSorted("", SortField.TITLE, SortOrder.ASC),
        libraryRepository.observeRatingLookup()
    ) { allSongs, lookup ->
        libraryRepository.buildRatingStats(allSongs, lookup)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RatingStatsSummary())

    val albums: StateFlow<List<AlbumSummary>> = combine(
        libraryRepository.observeAlbums(""),
        _searchQuery,
        _albumCollectionSort,
        _communityRatingFilter,
        onlineRatingLookup
    ) { list, query, sort, filter, onlineLookup ->
        val normQuery = TextEncodingFixer.normalizeForSearch(query)
        val collator = TextEncodingFixer.spanishCollator()
        val filtered = list.filter { alb ->
            val matchesQuery = normQuery.isEmpty() ||
                TextEncodingFixer.normalizeForSearch(alb.albumName).contains(normQuery) ||
                TextEncodingFixer.normalizeForSearch(alb.albumArtist).contains(normQuery) ||
                TextEncodingFixer.normalizeForSearch(alb.displayArtist()).contains(normQuery) ||
                alb.distinctArtistNames.any { TextEncodingFixer.normalizeForSearch(it).contains(normQuery) }
            val matchesCommunity = filter == CommunityRatingFilter.ALL ||
                filter.matches(onlineLookup.forAlbum(alb.albumArtist, alb.albumName))
            matchesQuery && matchesCommunity
        }
        when (sort) {
            CollectionCommunitySort.NAME -> filtered.sortedWith { a, b -> collator.compare(a.albumName, b.albumName) }
            CollectionCommunitySort.COMMUNITY_RATING_DESC -> filtered.sortedWith { a, b ->
                val c = onlineLookup.communityRatingForAlbum(b.albumArtist, b.albumName)
                    .compareTo(onlineLookup.communityRatingForAlbum(a.albumArtist, a.albumName))
                if (c != 0) c else collator.compare(a.albumName, b.albumName)
            }
            CollectionCommunitySort.POPULARITY_DESC -> filtered.sortedWith { a, b ->
                val c = onlineLookup.popularityForAlbum(b.albumArtist, b.albumName)
                    .compareTo(onlineLookup.popularityForAlbum(a.albumArtist, a.albumName))
                if (c != 0) c else collator.compare(a.albumName, b.albumName)
            }
        }
    }.conflate().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val eps: StateFlow<List<AlbumSummary>> = combine(
        libraryRepository.observeEps(""),
        _searchQuery,
        _albumCollectionSort,
        _communityRatingFilter,
        onlineRatingLookup
    ) { list, query, sort, filter, onlineLookup ->
        val normQuery = TextEncodingFixer.normalizeForSearch(query)
        val collator = TextEncodingFixer.spanishCollator()
        val filtered = list.filter { alb ->
            val matchesQuery = normQuery.isEmpty() ||
                TextEncodingFixer.normalizeForSearch(alb.albumName).contains(normQuery) ||
                TextEncodingFixer.normalizeForSearch(alb.albumArtist).contains(normQuery) ||
                TextEncodingFixer.normalizeForSearch(alb.displayArtist()).contains(normQuery) ||
                alb.distinctArtistNames.any { TextEncodingFixer.normalizeForSearch(it).contains(normQuery) }
            val matchesCommunity = filter == CommunityRatingFilter.ALL ||
                filter.matches(onlineLookup.forAlbum(alb.albumArtist, alb.albumName))
            matchesQuery && matchesCommunity
        }
        when (sort) {
            CollectionCommunitySort.NAME -> filtered.sortedWith { a, b -> collator.compare(a.albumName, b.albumName) }
            CollectionCommunitySort.COMMUNITY_RATING_DESC -> filtered.sortedWith { a, b ->
                val c = onlineLookup.communityRatingForAlbum(b.albumArtist, b.albumName)
                    .compareTo(onlineLookup.communityRatingForAlbum(a.albumArtist, a.albumName))
                if (c != 0) c else collator.compare(a.albumName, b.albumName)
            }
            CollectionCommunitySort.POPULARITY_DESC -> filtered.sortedWith { a, b ->
                val c = onlineLookup.popularityForAlbum(b.albumArtist, b.albumName)
                    .compareTo(onlineLookup.popularityForAlbum(a.albumArtist, a.albumName))
                if (c != 0) c else collator.compare(a.albumName, b.albumName)
            }
        }
    }.conflate().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<ArtistSummary>> = combine(
        libraryRepository.observeArtists(""),
        _searchQuery,
        _artistCollectionSort,
        _communityRatingFilter,
        onlineRatingLookup
    ) { list, query, sort, filter, onlineLookup ->
        val normQuery = TextEncodingFixer.normalizeForSearch(query)
        val collator = TextEncodingFixer.spanishCollator()
        val filtered = list.filter { art ->
            val matchesQuery = normQuery.isEmpty() ||
                TextEncodingFixer.normalizeForSearch(art.artistName).contains(normQuery)
            val matchesCommunity = filter == CommunityRatingFilter.ALL ||
                filter.matches(onlineLookup.forArtist(art.artistName))
            matchesQuery && matchesCommunity
        }
        when (sort) {
            CollectionCommunitySort.NAME -> filtered.sortedWith { a, b -> collator.compare(a.artistName, b.artistName) }
            CollectionCommunitySort.COMMUNITY_RATING_DESC -> filtered.sortedWith { a, b ->
                val c = onlineLookup.communityRatingForArtist(b.artistName)
                    .compareTo(onlineLookup.communityRatingForArtist(a.artistName))
                if (c != 0) c else collator.compare(a.artistName, b.artistName)
            }
            CollectionCommunitySort.POPULARITY_DESC -> filtered.sortedWith { a, b ->
                val c = onlineLookup.popularityForArtist(b.artistName)
                    .compareTo(onlineLookup.popularityForArtist(a.artistName))
                if (c != 0) c else collator.compare(a.artistName, b.artistName)
            }
        }
    }.conflate().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val genres: StateFlow<List<GenreSummary>> = libraryRepository.observeGenres()
        .map { list ->
            val collator = TextEncodingFixer.spanishCollator()
            list.sortedWith { a, b -> collator.compare(a.genreName, b.genreName) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val singles: StateFlow<List<Song>> = combine(
        libraryRepository.observeSingles(""),
        _searchQuery
    ) { list, query ->
        applySpanishSearchAndSort(list, query, SortField.TITLE, SortOrder.ASC)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favorites: StateFlow<List<Song>> = combine(
        libraryRepository.observeFavorites(""),
        _searchQuery
    ) { list, query ->
        applySpanishSearchAndSort(list, query, SortField.TITLE, SortOrder.ASC)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<MusicFolder>> = libraryRepository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folderPaths: StateFlow<List<String>> = libraryRepository.observeDistinctFolderPaths()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Historial y estadísticas
    val recentlyPlayed: StateFlow<List<Song>> = libraryRepository.observeRecentlyPlayed(25)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val topSongs: StateFlow<List<Song>> = libraryRepository.observeTopSongs(25)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val topArtists: StateFlow<List<TopArtistStat>> = libraryRepository.observeTopArtists(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val topAlbums: StateFlow<List<TopAlbumStat>> = libraryRepository.observeTopAlbums(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val listeningStats: StateFlow<ListeningStatsSummary> = libraryRepository.observeListeningStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ListeningStatsSummary())

    val recentHistory: StateFlow<List<PlaybackHistoryEntry>> = libraryRepository.observeRecentHistory(100)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scrobbleCount: StateFlow<Int> = libraryRepository.observeScrobbleCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val recentScrobbles: StateFlow<List<ScrobbleEntry>> = libraryRepository.observeRecentScrobbles(50)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Playlists inteligentes
    val smartPlaylists: StateFlow<List<SmartPlaylist>> = libraryRepository.observeSmartPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val smartPlaylistCounts: StateFlow<Map<Long, Int>> = libraryRepository.observeSmartPlaylistCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    init {
        applyUiMemoryIfPristine()
        viewModelScope.launch {
            uiMemoryStore?.revision?.collect {
                applyUiMemoryIfPristine()
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            delay(1200L)
            val settings = settingsRepository.getCurrentSettings()
            if (settings.autoScanOnLaunch) {
                libraryRepository.rescanAll()
            }
        }
    }

    private fun applyUiMemoryIfPristine() {
        val store = uiMemoryStore ?: return
        if (store.mode == UiMemoryMode.OFF || userModifiedFilters) return
        val mem = store.getLibraryMemory()
        if (mem.searchQuery.isNotEmpty() && _searchQuery.value.isEmpty()) {
            _searchQuery.value = mem.searchQuery
        }
        mem.sortFieldKey?.let { key ->
            SortField.entries.find { it.name == key }?.let { _sortField.value = it }
        }
        mem.sortOrderKey?.let { key ->
            SortOrder.entries.find { it.name == key }?.let { _sortOrder.value = it }
        }
        mem.ratingFilterKey?.let { key ->
            _ratingFilter.value = RatingFilter.fromKey(key)
        }
        mem.communityFilterKey?.let { key ->
            _communityRatingFilter.value = CommunityRatingFilter.fromKey(key)
        }
        mem.albumCollectionSortKey?.let { key ->
            _albumCollectionSort.value = CollectionCommunitySort.fromKey(key)
        }
        mem.artistCollectionSortKey?.let { key ->
            _artistCollectionSort.value = CollectionCommunitySort.fromKey(key)
        }
    }

    fun setSearchQuery(query: String) {
        userModifiedFilters = true
        _searchQuery.value = query
        uiMemoryStore?.updateLibraryMemory { it.copy(searchQuery = query) }
    }

    fun setSort(field: SortField, order: SortOrder = _sortOrder.value) {
        userModifiedFilters = true
        _sortField.value = field
        _sortOrder.value = order
        uiMemoryStore?.updateLibraryMemory {
            it.copy(sortFieldKey = field.name, sortOrderKey = order.name)
        }
    }

    fun toggleSortOrder() {
        userModifiedFilters = true
        val next = if (_sortOrder.value == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
        _sortOrder.value = next
        uiMemoryStore?.updateLibraryMemory { it.copy(sortOrderKey = next.name) }
    }

    fun setRatingFilter(filter: RatingFilter) {
        userModifiedFilters = true
        _ratingFilter.value = filter
        uiMemoryStore?.updateLibraryMemory { it.copy(ratingFilterKey = filter.key) }
    }

    fun setCommunityRatingFilter(filter: CommunityRatingFilter) {
        userModifiedFilters = true
        _communityRatingFilter.value = filter
        uiMemoryStore?.updateLibraryMemory { it.copy(communityFilterKey = filter.key) }
    }

    fun setAlbumCollectionSort(sort: CollectionCommunitySort) {
        userModifiedFilters = true
        _albumCollectionSort.value = sort
        uiMemoryStore?.updateLibraryMemory { it.copy(albumCollectionSortKey = sort.key) }
    }

    fun setArtistCollectionSort(sort: CollectionCommunitySort) {
        userModifiedFilters = true
        _artistCollectionSort.value = sort
        uiMemoryStore?.updateLibraryMemory { it.copy(artistCollectionSortKey = sort.key) }
    }

    private fun filterAndSortSongsCombined(
        songs: List<Song>,
        sortField: SortField,
        sortOrder: SortOrder,
        ratingFilter: RatingFilter,
        communityFilter: CommunityRatingFilter,
        ratingLookup: RatingLookup,
        onlineLookup: OnlineRatingLookup
    ): List<Song> {
        val afterUser = libraryRepository.filterAndSortSongsByRating(
            songs = songs,
            sortField = if (sortField == SortField.COMMUNITY_RATING) SortField.TITLE else sortField,
            sortOrder = sortOrder,
            ratingFilter = ratingFilter,
            ratingLookup = ratingLookup
        )
        val afterCommunity = if (communityFilter == CommunityRatingFilter.ALL) {
            afterUser
        } else {
            afterUser.filter { s -> communityFilter.matches(onlineLookup.forSong(s)) }
        }
        return if (sortField == SortField.COMMUNITY_RATING) {
            val comp = compareBy<Song>(
                { onlineLookup.communityRatingForSong(it) },
                { onlineLookup.popularityForSong(it) },
                { it.title.lowercase() }
            )
            if (sortOrder == SortOrder.ASC) {
                afterCommunity.sortedWith(comp)
            } else {
                afterCommunity.sortedWith(
                    compareByDescending<Song> { onlineLookup.communityRatingForSong(it) }
                        .thenByDescending { onlineLookup.popularityForSong(it) }
                        .thenBy { it.title.lowercase() }
                )
            }
        } else {
            afterCommunity
        }
    }

    fun loadOrRefreshSongOnlineRating(song: Song, forceRefresh: Boolean = false) {
        val repo = onlineRatingsRepository ?: return
        val key = OnlineRatingKeyHelper.songCacheKey(song)
        viewModelScope.launch {
            _onlineLoadingKeys.update { it + key }
            try {
                val res = repo.getOrFetchSongRating(song, forceRefresh = forceRefresh)
                if (forceRefresh && res.message.isNotBlank()) {
                    _statusMessages.tryEmit(res.message)
                }
            } finally {
                _onlineLoadingKeys.update { it - key }
            }
        }
    }

    fun loadOrRefreshAlbumOnlineRating(artist: String, album: String, forceRefresh: Boolean = false) {
        val repo = onlineRatingsRepository ?: return
        val key = OnlineRatingKeyHelper.albumCacheKey(artist, album)
        viewModelScope.launch {
            _onlineLoadingKeys.update { it + key }
            try {
                val res = repo.getOrFetchAlbumRating(artist = artist, album = album, forceRefresh = forceRefresh)
                if (forceRefresh && res.message.isNotBlank()) {
                    _statusMessages.tryEmit(res.message)
                }
            } finally {
                _onlineLoadingKeys.update { it - key }
            }
        }
    }

    fun loadOrRefreshArtistOnlineRating(artist: String, forceRefresh: Boolean = false) {
        val repo = onlineRatingsRepository ?: return
        val key = OnlineRatingKeyHelper.artistCacheKey(artist)
        viewModelScope.launch {
            _onlineLoadingKeys.update { it + key }
            try {
                val res = repo.getOrFetchArtistRating(artist = artist, forceRefresh = forceRefresh)
                if (forceRefresh && res.message.isNotBlank()) {
                    _statusMessages.tryEmit(res.message)
                }
            } finally {
                _onlineLoadingKeys.update { it - key }
            }
        }
    }

    suspend fun searchManualOnlineCandidates(
        targetType: OnlineRatingTargetType,
        titleOrAlbum: String,
        artist: String,
        durationMs: Long = 0L,
        customQuery: String = ""
    ): Result<List<OnlineMatchCandidate>> {
        val repo = onlineRatingsRepository
            ?: return Result.failure(IllegalStateException("Repositorio de valoraciones online no disponible."))
        return repo.searchManualCandidates(
            targetType = targetType,
            titleOrAlbum = titleOrAlbum,
            artist = artist,
            durationMs = durationMs,
            customQuery = customQuery
        )
    }

    fun applyManualOnlineMatch(
        cacheKey: String,
        targetType: OnlineRatingTargetType,
        stableKey: String,
        displayTitle: String,
        displayArtist: String,
        displayAlbum: String,
        candidate: OnlineMatchCandidate
    ) {
        val repo = onlineRatingsRepository ?: return
        viewModelScope.launch {
            _onlineLoadingKeys.update { it + cacheKey }
            try {
                val res = repo.applyManualMatch(
                    cacheKey = cacheKey,
                    targetType = targetType,
                    stableKey = stableKey,
                    displayTitle = displayTitle,
                    displayArtist = displayArtist,
                    displayAlbum = displayAlbum,
                    source = candidate.source,
                    externalId = candidate.externalId,
                    matchedLabel = listOfNotNull(
                        candidate.title.takeIf { it.isNotBlank() },
                        candidate.subtitle.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                )
                if (res.message.isNotBlank()) {
                    _statusMessages.tryEmit(res.message)
                }
            } finally {
                _onlineLoadingKeys.update { it - cacheKey }
            }
        }
    }

    fun rateSong(song: Song, stars: Float) {
        viewModelScope.launch {
            val res = libraryRepository.rateSong(song, stars)
            _statusMessages.tryEmit(res.message)
        }
    }

    fun rateSongs(songs: List<Song>, stars: Float) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val res = libraryRepository.rateSongs(songs, stars)
            _statusMessages.tryEmit(res.message)
        }
    }

    fun rateSelectedSongs(stars: Float) {
        val ids = _selectedSongIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val resolved = libraryRepository.getSongsByIds(ids)
            if (resolved.isNotEmpty()) {
                val res = libraryRepository.rateSongs(resolved, stars)
                _statusMessages.tryEmit(res.message)
            }
            _selectedSongIds.value = emptySet()
        }
    }

    fun addFolderAndScan(treeUri: Uri) {
        viewModelScope.launch {
            libraryRepository.addAndScanFolder(treeUri)
        }
    }

    fun removeFolder(treeUri: String) {
        viewModelScope.launch {
            libraryRepository.removeFolder(treeUri)
        }
    }

    fun rescanAll() {
        viewModelScope.launch {
            libraryRepository.rescanAll()
        }
    }

    fun playSongFromList(songs: List<Song>, index: Int) {
        playbackController.playQueue(songs, index)
    }

    fun playSongSoloOrWithLibrary(song: Song) {
        val currentList = allSongsForQueue.value
        val idx = currentList.indexOfFirst { it.id == song.id }
        if (idx >= 0) {
            playbackController.playQueue(currentList, idx)
        } else {
            playbackController.playQueue(listOf(song), 0)
        }
    }

    fun shuffleAll() {
        viewModelScope.launch {
            val songs = allSongsForQueue.value.ifEmpty { libraryRepository.getRandomSongs(200) }
            if (songs.isNotEmpty()) {
                playbackController.setShuffle(true)
                playbackController.playQueue(songs.shuffled(), 0)
            }
        }
    }

    fun playNext(song: Song) = playbackController.playNextInQueue(song)

    fun addToQueue(song: Song) = playbackController.addToQueue(song)

    fun shufflePlaySongs(songs: List<Song>) {
        if (songs.isEmpty()) return
        playbackController.setShuffle(true)
        playbackController.playQueue(songs.shuffled(), 0)
    }

    fun playSongsNext(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (playbackController.uiState.value.queue.isEmpty()) {
            playbackController.playQueue(songs, 0)
        } else {
            songs.asReversed().forEach { playbackController.playNextInQueue(it) }
        }
        _statusMessages.tryEmit("${songs.size} pistas añadidas a continuación.")
    }

    fun addSongsToQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (playbackController.uiState.value.queue.isEmpty()) {
            playbackController.playQueue(songs, 0)
        } else {
            songs.forEach { playbackController.addToQueue(it) }
        }
        _statusMessages.tryEmit("${songs.size} pistas añadidas a la cola.")
    }

    suspend fun loadLastFmArtistInfo(artistName: String): Result<LastFmArtistInfo>? =
        lastFmRepository?.loadArtistInfo(artistName)

    suspend fun loadLastFmAlbumInfo(artistName: String, albumName: String): Result<LastFmAlbumInfo>? =
        lastFmRepository?.loadAlbumInfo(artistName, albumName)

    fun playLocalSongById(songId: Long) {
        viewModelScope.launch {
            val song = libraryRepository.getSongById(songId)
            if (song != null) {
                playbackController.playQueue(listOf(song), 0)
            } else {
                _statusMessages.tryEmit("La canción ya no está en la biblioteca local.")
            }
        }
    }

    fun toggleSingle(song: Song) {
        viewModelScope.launch {
            val updated = libraryRepository.setSingleStatus(song.id, !song.isSingle)
            if (updated != null) playbackController.updateSongInQueue(updated)
        }
    }

    fun toggleFavorite(song: Song) {
        viewModelScope.launch {
            val updated = libraryRepository.setFavoriteStatus(song.id, !song.isFavorite)
            if (updated != null) playbackController.updateSongInQueue(updated)
        }
    }

    fun toggleCollectionFavorite(songs: List<Song>) {
        if (songs.isEmpty()) return
        val makeFavorite = songs.any { !it.isFavorite }
        viewModelScope.launch {
            libraryRepository.setSongsFavoriteStatus(songs.map { it.id }, makeFavorite)
            songs.forEach { song ->
                playbackController.updateSongInQueue(song.copy(isFavorite = makeFavorite))
            }
            _statusMessages.tryEmit(
                if (makeFavorite) "${songs.size} pistas marcadas como favoritas."
                else "${songs.size} pistas quitadas de favoritos."
            )
        }
    }

    fun observeAlbumSongs(albumName: String): Flow<List<Song>> =
        libraryRepository.observeAlbumSongs(albumName)

    fun observeArtistSongs(artistName: String): Flow<List<Song>> =
        libraryRepository.observeArtistSongs(artistName)

    fun observeGenreSongs(genreName: String): Flow<List<Song>> =
        libraryRepository.observeSongsByGenre(genreName)

    fun observeFolderSongs(folderPath: String): Flow<List<Song>> =
        libraryRepository.observeSongsByFolderPath(folderPath)

    fun observePlaylistSummary(playlistId: Long): Flow<PlaylistSummary?> =
        libraryRepository.observePlaylistSummary(playlistId)

    fun observePlaylistSongs(playlistId: Long): Flow<List<Song>> =
        libraryRepository.observePlaylistSongs(playlistId)

    fun observeSmartPlaylistSongs(smartPlaylist: SmartPlaylist): Flow<List<Song>> =
        libraryRepository.observeSmartPlaylistSongs(smartPlaylist)

    fun createPlaylist(name: String, description: String = "") {
        viewModelScope.launch { libraryRepository.createPlaylist(name, description) }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch { libraryRepository.renamePlaylist(playlistId, newName) }
    }

    fun updatePlaylistDetails(playlistId: Long, newName: String, newDescription: String) {
        viewModelScope.launch {
            libraryRepository.updatePlaylistDetails(playlistId, newName, newDescription)
            _statusMessages.tryEmit("Playlist actualizada.")
        }
    }

    fun setPlaylistCustomCoverBitmap(playlistId: Long, bitmap: Bitmap) {
        viewModelScope.launch {
            val savedPath = libraryRepository.savePlaylistCustomCoverBitmap(playlistId, bitmap)
            _statusMessages.tryEmit(
                if (savedPath != null) "Portada de playlist actualizada."
                else "No se pudo guardar la imagen seleccionada."
            )
        }
    }

    fun clearPlaylistCustomCover(playlistId: Long) {
        viewModelScope.launch {
            libraryRepository.clearPlaylistCustomCover(playlistId)
            _statusMessages.tryEmit("Portada personalizada eliminada (usando mosaico automático).")
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch { libraryRepository.deletePlaylist(playlistId) }
    }

    fun duplicatePlaylist(playlistId: Long, onDuplicated: (PlaylistSummary) -> Unit = {}) {
        viewModelScope.launch {
            val created = libraryRepository.duplicatePlaylist(playlistId)
            if (created != null) {
                _statusMessages.tryEmit("Playlist duplicada: '${created.name}'.")
                onDuplicated(created)
            }
        }
    }

    fun addSongToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { libraryRepository.addSongToPlaylist(playlistId, songId) }
    }

    fun addSongsToPlaylist(playlistId: Long, songs: List<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            songs.forEach { libraryRepository.addSongToPlaylist(playlistId, it.id) }
            _statusMessages.tryEmit("${songs.size} pistas añadidas a la playlist.")
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch { libraryRepository.removeSongFromPlaylist(playlistId, songId) }
    }

    fun restoreSongToPlaylist(playlistId: Long, songId: Long, index: Int) {
        viewModelScope.launch { libraryRepository.insertSongInPlaylistAt(playlistId, songId, index) }
    }

    fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) {
        viewModelScope.launch { libraryRepository.reorderPlaylistSongs(playlistId, orderedSongIds) }
    }

    // ==========================================
    // Playlists Mixeadas y Mezcla Automática (BETA)
    // ==========================================

    fun observePlaylistTransitions(playlistId: Long): Flow<List<PlaylistTransitionPair>> =
        libraryRepository.observePlaylistTransitions(playlistId)

    suspend fun loadCachedAnalysesForSongs(songs: List<Song>): Map<String, DjTrackAnalysis> {
        val dao = djDao ?: return emptyMap()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            songs.mapNotNull { s ->
                dao.getTrackAnalysis(s.uri)?.toDomain()?.let { s.uri to it }
            }.toMap()
        }
    }

    fun setPlaylistMixed(playlistId: Long, enabled: Boolean) {
        viewModelScope.launch {
            libraryRepository.setPlaylistMixed(playlistId, enabled)
            _statusMessages.tryEmit(
                if (enabled) "Playlist marcada como mixeada."
                else "Playlist en modo normal."
            )
        }
    }

    fun savePlaylistTransitionPair(pair: PlaylistTransitionPair) {
        viewModelScope.launch {
            libraryRepository.upsertPlaylistTransitionPair(pair)
        }
    }

    fun applyTransitionPresetToAll(
        playlistId: Long,
        songs: List<Song>,
        preset: TransitionPresetKind
    ) {
        if (songs.size < 2) return
        viewModelScope.launch {
            val pairs = (0 until songs.lastIndex).map { idx ->
                PlaylistTransitionPair(
                    playlistId = playlistId,
                    pairIndex = idx,
                    fromSongId = songs[idx].id,
                    toSongId = songs[idx + 1].id,
                    transitionType = preset.type,
                    transitionCurve = preset.curve,
                    effectType = preset.effect,
                    effectParam = preset.effectParam,
                    useBeats = false,
                    durationMs = preset.durationMs,
                    beats = preset.beats,
                    matchBpm = preset.matchBpm
                )
            }
            libraryRepository.setPlaylistMixed(playlistId, true)
            libraryRepository.savePlaylistTransitions(playlistId, pairs)
            _statusMessages.tryEmit("Preset '${preset.label}' aplicado a ${pairs.size} transiciones.")
        }
    }

    fun previewPlaylistTransition(
        songs: List<Song>,
        pair: PlaylistTransitionPair,
        playlistName: String
    ) {
        val coordinator = mixRenderCoordinator ?: return
        val fromSong = songs.getOrNull(pair.pairIndex) ?: return
        val toSong = songs.getOrNull(pair.pairIndex + 1) ?: return
        if (coordinator.renderState.value.isPreviewingTransition) {
            coordinator.stopPreview()
            return
        }
        viewModelScope.launch {
            val analyses = loadCachedAnalysesForSongs(listOf(fromSong, toSong))
            val project = MixOfflineRenderer.buildMixProjectFromPlaylist(
                playlist = PlaylistSummary(
                    id = pair.playlistId,
                    name = playlistName,
                    songCount = 2,
                    createdAt = 0L,
                    isMixed = true
                ),
                songs = listOf(fromSong, toSong),
                transitions = listOf(pair.copy(pairIndex = 0)),
                analyses = analyses
            )
            coordinator.previewTransition(project, 0)
        }
    }

    fun stopPlaylistTransitionPreview() {
        mixRenderCoordinator?.stopPreview()
    }

    fun playMixedPlaylist(playlist: PlaylistSummary, startIndex: Int = 0) {
        val controller = mixedPlaylistPlaybackController
        viewModelScope.launch {
            val songs = libraryRepository.getPlaylistSongsSnapshot(playlist.id)
            if (songs.isEmpty()) {
                _statusMessages.tryEmit("La playlist '${playlist.name}' está vacía.")
                return@launch
            }
            if (controller == null) {
                playbackController.playQueue(songs, startIndex.coerceIn(0, songs.lastIndex))
                return@launch
            }
            val pairs = libraryRepository.getPlaylistTransitionsSnapshot(playlist.id)
            controller.playPlaylistMix(
                playlist = playlist,
                songs = songs,
                transitions = pairs,
                startIndex = startIndex
            )
        }
    }

    fun generatePlaylistAutoMix(
        playlist: PlaylistSummary,
        sortMode: AutoDjSortMode,
        intensity: AutoMixIntensity,
        maxTransitionSec: Int,
        forceReanalyze: Boolean,
        playAfter: Boolean
    ) {
        val planner = autoDjPlanner ?: run {
            _statusMessages.tryEmit("AutoMix no disponible en este perfil.")
            return
        }
        if (_autoMixProgress.value != null) return
        viewModelScope.launch {
            try {
                val songs = libraryRepository.getPlaylistSongsSnapshot(playlist.id)
                if (songs.size < 2) {
                    _statusMessages.tryEmit("La playlist '${playlist.name}' necesita al menos 2 canciones.")
                    return@launch
                }
                _autoMixProgress.value = 0 to songs.size
                _autoMixStatusText.value = "Iniciando análisis de ${songs.size} pistas..."
                val res = planner.generatePlaylistAutoMix(
                    playlistId = playlist.id,
                    songs = songs,
                    sortMode = sortMode,
                    intensity = intensity,
                    maxTransitionSec = maxTransitionSec,
                    forceReanalyze = forceReanalyze,
                    onProgress = { cur, total, msg ->
                        _autoMixProgress.value = cur to total
                        _autoMixStatusText.value = msg
                    }
                )
                if (res.orderedSongs.map { it.id } != songs.map { it.id }) {
                    libraryRepository.reorderPlaylistSongs(playlist.id, res.orderedSongs.map { it.id })
                }
                libraryRepository.setPlaylistMixed(playlist.id, true)
                libraryRepository.setPlaylistAutoMix(playlist.id, true, sortMode.key)
                libraryRepository.savePlaylistTransitions(playlist.id, res.pairs)
                _statusMessages.tryEmit(
                    "Mezcla automática aplicada a '${playlist.name}' (${res.pairs.size} transiciones, ${intensity.label})."
                )
                if (playAfter && mixedPlaylistPlaybackController != null) {
                    mixedPlaylistPlaybackController.playPlaylistMix(
                        playlist = playlist.copy(isMixed = true, autoMixEnabled = true, autoMixSortModeKey = sortMode.key),
                        songs = res.orderedSongs,
                        transitions = res.pairs,
                        startIndex = 0
                    )
                }
            } finally {
                _autoMixProgress.value = null
                _autoMixStatusText.value = null
            }
        }
    }

    fun renderMixedPlaylistToFile(
        playlist: PlaylistSummary,
        format: DjExportFormat,
        safFolderUri: String = ""
    ) {
        val coordinator = mixRenderCoordinator
        val ctx = appContext
        if (coordinator == null || ctx == null) {
            _statusMessages.tryEmit("Renderizado de mezcla no disponible.")
            return
        }
        if (coordinator.renderState.value.isRendering) {
            _statusMessages.tryEmit("Ya hay un renderizado en progreso.")
            return
        }
        viewModelScope.launch {
            val songs = libraryRepository.getPlaylistSongsSnapshot(playlist.id)
            if (songs.size < 2) {
                _statusMessages.tryEmit("Necesitas al menos 2 canciones en la playlist para renderizar una mezcla.")
                return@launch
            }
            val pairs = libraryRepository.getPlaylistTransitionsSnapshot(playlist.id)
            val analyses = loadCachedAnalysesForSongs(songs)
            val project = MixOfflineRenderer.buildMixProjectFromPlaylist(
                playlist = playlist,
                songs = songs,
                transitions = pairs,
                analyses = analyses,
                targetSampleRateHz = 48_000,
                exportFormat = format
            )
            coordinator.prepareRender(project, safFolderUri)
            DjMixRenderService.startRender(ctx)
            _statusMessages.tryEmit("Exportando '${playlist.name}' (${format.label}) en segundo plano...")
        }
    }

    fun cancelMixedPlaylistRender() {
        mixRenderCoordinator?.requestCancel()
    }

    fun saveSmartPlaylist(playlist: SmartPlaylist) {
        viewModelScope.launch {
            libraryRepository.saveSmartPlaylist(playlist)
            _statusMessages.tryEmit("Playlist inteligente '${playlist.name}' guardada.")
        }
    }

    fun deleteSmartPlaylist(id: Long) {
        viewModelScope.launch {
            libraryRepository.deleteSmartPlaylist(id)
            _statusMessages.tryEmit("Playlist inteligente eliminada.")
        }
    }

    fun playSmartPlaylist(playlist: SmartPlaylist) {
        viewModelScope.launch {
            val songs = libraryRepository.evaluateSmartPlaylistNow(playlist)
            if (songs.isNotEmpty()) {
                playbackController.playQueue(songs, 0)
            } else {
                _statusMessages.tryEmit("La playlist '${playlist.name}' no tiene coincidencias.")
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            libraryRepository.clearPlaybackHistory()
            _statusMessages.tryEmit("Historial de reproducción limpiado.")
        }
    }

    suspend fun exportScrobblerLogContent(): String = libraryRepository.exportScrobblerLogContent()

    fun clearScrobbles() {
        viewModelScope.launch {
            libraryRepository.clearScrobbles()
            _statusMessages.tryEmit("Registro local de scrobbles limpiado.")
        }
    }

    fun emitStatus(message: String) {
        _statusMessages.tryEmit(message)
    }

    // Selección múltiple para edición por lotes
    fun toggleSongSelection(songId: Long) {
        _selectedSongIds.update { current ->
            if (songId in current) current - songId else current + songId
        }
    }

    fun selectSongs(ids: Collection<Long>) {
        _selectedSongIds.update { it + ids }
    }

    fun clearSelection() {
        _selectedSongIds.value = emptySet()
    }

    fun editSongMetadata(song: Song, edit: AudioMetadataEdit) {
        viewModelScope.launch {
            val (updated, outcome) = libraryRepository.editSongMetadata(song, edit)
            if (updated != null) {
                playbackController.updateSongInQueue(updated)
            }
            _statusMessages.tryEmit(outcome.message)
        }
    }

    fun editBatchMetadata(songs: List<Song>, batch: BatchAudioMetadataEdit) {
        viewModelScope.launch {
            val (updatedList, msg) = libraryRepository.editBatchMetadata(songs, batch)
            updatedList.forEach { playbackController.updateSongInQueue(it) }
            _selectedSongIds.value = emptySet()
            _statusMessages.tryEmit(msg)
        }
    }

    // Herramientas offline
    fun runHealthCheck(checkBrokenFiles: Boolean = true, checkEmbeddedCovers: Boolean = false) {
        if (_isAnalyzingHealth.value) return
        viewModelScope.launch {
            _isAnalyzingHealth.value = true
            try {
                _healthSummary.value = toolsAnalyzer.runFullHealthCheck(
                    checkBrokenFiles = checkBrokenFiles,
                    checkEmbeddedCovers = checkEmbeddedCovers
                )
            } finally {
                _isAnalyzingHealth.value = false
            }
        }
    }

    fun pruneBrokenSongs(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            libraryRepository.removeSongsByIds(ids)
            _statusMessages.tryEmit("${ids.size} pistas inaccesibles eliminadas de la biblioteca.")
            runHealthCheck()
        }
    }

    suspend fun resolveSongsByIds(ids: Set<Long>): List<Song> {
        if (ids.isEmpty()) return emptyList()
        return libraryRepository.getSongsByIds(ids)
    }

    fun hideSongs(songs: List<Song>) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val saved = libraryRepository.hideSongs(songs)
            val uris = songs.map { it.uri }.toSet()
            playbackController.removeSongsByUris(uris)
            val hiddenOrigIds = saved.map { it.originalSongId }.toSet() + songs.map { it.id }.toSet()
            _selectedSongIds.update { it - hiddenOrigIds }
            if (saved.isNotEmpty()) {
                val msg = if (saved.size == 1) {
                    "'${saved.first().title}' quitada de la app."
                } else {
                    "${saved.size} canciones quitadas de la app."
                }
                _hideUndoPrompts.tryEmit(HideUndoPrompt(hiddenEntities = saved, message = msg))
            }
        }
    }

    fun hideSelectedSongs() {
        val ids = _selectedSongIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val resolved = libraryRepository.getSongsByIds(ids)
            if (resolved.isNotEmpty()) {
                val saved = libraryRepository.hideSongs(resolved)
                playbackController.removeSongsByUris(resolved.map { it.uri }.toSet())
                _selectedSongIds.value = emptySet()
                if (saved.isNotEmpty()) {
                    val msg = if (saved.size == 1) {
                        "'${saved.first().title}' quitada de la app."
                    } else {
                        "${saved.size} canciones quitadas de la app."
                    }
                    _hideUndoPrompts.tryEmit(HideUndoPrompt(hiddenEntities = saved, message = msg))
                }
            } else {
                _selectedSongIds.value = emptySet()
            }
        }
    }

    fun undoHideSongs(prompt: HideUndoPrompt) {
        val ids = prompt.hiddenEntities.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val restored = libraryRepository.restoreHiddenSongs(ids)
            if (restored.isNotEmpty()) {
                val msg = if (restored.size == 1) {
                    "'${restored.first().title}' restaurada en la biblioteca."
                } else {
                    "${restored.size} canciones restauradas en la biblioteca."
                }
                _statusMessages.tryEmit(msg)
            }
        }
    }

    fun deleteSongsPhysically(songs: List<Song>, deleteCompanionLrc: Boolean) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val targets = songs.distinctBy { it.uri }.map { AudioDeleteTarget(song = it, hiddenEntityId = null) }
            val result = libraryRepository.deleteSongFiles(targets, deleteCompanionLrc = deleteCompanionLrc)
            if (result.deletedUris.isNotEmpty()) {
                playbackController.removeSongsByUris(result.deletedUris)
            }
            val deletedIds = result.results.filter { it.deleted }.map { it.song.id }.toSet()
            _selectedSongIds.update { it - deletedIds }
            _batchDeleteResult.value = result
        }
    }

    fun dismissBatchDeleteResult() {
        _batchDeleteResult.value = null
    }

    fun hideFailedDeletedSongs(failedSongs: List<Song>) {
        _batchDeleteResult.value = null
        if (failedSongs.isNotEmpty()) {
            hideSongs(failedSongs)
        }
    }

    // ==========================================
    // Reparación de acentos / codificación de etiquetas
    // ==========================================

    fun scanEncodingIssues() {
        if (_isScanningEncoding.value) return
        viewModelScope.launch {
            _isScanningEncoding.value = true
            try {
                _encodingIssues.value = toolsAnalyzer.findEncodingIssuesFromDb()
            } finally {
                _isScanningEncoding.value = false
            }
        }
    }

    fun applyAppOnlyTagFixes(selectedReports: List<TagTextIssueReport>) {
        if (selectedReports.isEmpty() || _isRewritingTags.value) return
        viewModelScope.launch {
            _isRewritingTags.value = true
            _tagRewriteProgress.value = 0 to selectedReports.size
            try {
                val summary = libraryRepository.applyAppOnlyTagFixes(selectedReports)
                _tagRewriteSummary.value = summary
                _statusMessages.tryEmit(
                    "Reparadas ${summary.repairedCount} canciones solo en la app (puedes deshacer)."
                )
                _encodingIssues.value = toolsAnalyzer.findEncodingIssuesFromDb()
            } finally {
                _isRewritingTags.value = false
                _tagRewriteProgress.value = null
            }
        }
    }

    fun undoAppOnlyTagFixes() {
        if (_isRewritingTags.value) return
        viewModelScope.launch {
            val restored = libraryRepository.undoAppOnlyTagFixes()
            if (restored > 0) {
                _statusMessages.tryEmit("Se revirtieron los arreglos de texto en $restored canciones.")
            } else {
                _statusMessages.tryEmit("No hay arreglos 'solo en la app' para deshacer.")
            }
            _encodingIssues.value = toolsAnalyzer.findEncodingIssuesFromDb()
        }
    }

    fun rewriteSelectedTagFiles(selectedReports: List<TagTextIssueReport>, createBackup: Boolean) {
        if (selectedReports.isEmpty() || _isRewritingTags.value) return
        viewModelScope.launch {
            _isRewritingTags.value = true
            _tagRewriteProgress.value = 0 to selectedReports.size
            try {
                val summary = libraryRepository.rewriteFixedTagsToFiles(
                    reports = selectedReports,
                    createBackup = createBackup
                ) { cur, total, _ ->
                    _tagRewriteProgress.value = cur to total
                }
                _tagRewriteSummary.value = summary
                _statusMessages.tryEmit(
                    "Reescritura lista: ${summary.repairedCount} reparadas, ${summary.unchangedCount} sin cambios, ${summary.failedCount} fallidas."
                )
                _encodingIssues.value = toolsAnalyzer.findEncodingIssuesFromDb()
            } finally {
                _isRewritingTags.value = false
                _tagRewriteProgress.value = null
            }
        }
    }

    fun reanalyzeLibraryTagsForEncoding() {
        if (_isRewritingTags.value) return
        viewModelScope.launch {
            _isRewritingTags.value = true
            _tagRewriteProgress.value = null
            try {
                val summary = libraryRepository.reanalyzeLibraryTagsForEncoding { cur, total ->
                    _tagRewriteProgress.value = cur to total
                }
                _tagRewriteSummary.value = summary
                _statusMessages.tryEmit(
                    "Reanálisis completado: ${summary.repairedCount} actualizadas, ${summary.unchangedCount} sin cambios."
                )
                _encodingIssues.value = toolsAnalyzer.findEncodingIssuesFromDb()
            } finally {
                _isRewritingTags.value = false
                _tagRewriteProgress.value = null
            }
        }
    }

    // ==========================================
    // EP y artistas múltiples
    // ==========================================

    fun moveAlbumToEp(albumName: String, albumArtist: String) {
        viewModelScope.launch {
            libraryRepository.moveAlbumToEp(albumName, albumArtist)
            _statusMessages.tryEmit("'$albumName' movido a EP.")
        }
    }

    fun removeAlbumFromEp(albumName: String, albumArtist: String) {
        viewModelScope.launch {
            libraryRepository.removeAlbumFromEp(albumName, albumArtist)
            _statusMessages.tryEmit("'$albumName' quitado de EP.")
        }
    }

    fun dismissEpSuggestion(albumKey: String) {
        viewModelScope.launch {
            libraryRepository.dismissEpSuggestion(albumKey)
            _statusMessages.tryEmit("Sugerencia de EP descartada.")
        }
    }

    fun enableEpDurationDetection() {
        viewModelScope.launch {
            settingsRepository.updateEpSettings {
                it.copy(autoDetectMode = com.example.model.EpAutoDetectMode.DURATION)
            }
            _statusMessages.tryEmit("Detección de sugerencias de EP por duración activada.")
        }
    }

    fun reanalyzeMultiArtists() {
        viewModelScope.launch {
            val updated = libraryRepository.reanalyzeMultiArtistsAndEps(recomputeEpTags = true)
            _statusMessages.tryEmit("Reanálisis completado: $updated pista(s) actualizada(s).")
        }
    }
}
