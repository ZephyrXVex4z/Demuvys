package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.db.OnlineRatingCacheDao
import com.example.data.db.OnlineRatingCacheEntity
import com.example.data.db.SongDao
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.DiscogsApiClient
import com.example.data.remote.LastFmApiClient
import com.example.data.remote.MusicBrainzApiClient
import com.example.data.security.DiscogsCredentialStore
import com.example.data.security.LastFmCredentialStore
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.model.DiscogsCredentialStatus
import com.example.model.LibraryOnlineRefreshProgress
import com.example.model.OnlineMatchCandidate
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingRecord
import com.example.model.OnlineRatingSource
import com.example.model.OnlineRatingTargetType
import com.example.model.RatingKeyHelper
import com.example.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class OnlineNetworkStatus(
    val isOnline: Boolean,
    val isWifiOrEthernet: Boolean
)

data class OnlineRatingFetchResult(
    val record: OnlineRatingRecord?,
    val fromCache: Boolean,
    val networkSkippedReason: String? = null,
    val message: String = ""
)

/**
 * Repositorio opcional (desactivado por defecto) de valoraciones comunitarias (MusicBrainz, Discogs)
 * y popularidad (Last.fm) con caché local en Room (TTL configurable, 30 días por defecto).
 *
 * Garantía estricta de privacidad/red:
 * - Si `onlineRatingSettings.enabled == false`, realiza CERO peticiones HTTP.
 * - Si está habilitado pero sin red / Wi-Fi restringido, sirve únicamente la caché Room existente.
 */
class OnlineRatingsRepository(
    private val context: Context,
    private val cacheDao: OnlineRatingCacheDao,
    private val songDao: SongDao,
    private val settingsRepository: SettingsRepository,
    private val capabilityManager: CapabilityManager? = null,
    private val musicBrainzApiClient: MusicBrainzApiClient = MusicBrainzApiClient(),
    private val lastFmApiClient: LastFmApiClient = LastFmApiClient(),
    private val lastFmCredentialStore: LastFmCredentialStore,
    private val discogsApiClient: DiscogsApiClient = DiscogsApiClient(),
    private val discogsCredentialStore: DiscogsCredentialStore,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val networkStatusProvider: () -> OnlineNetworkStatus = { queryNetworkStatus(context) }
) {
    private val _libraryRefreshProgress = MutableStateFlow(LibraryOnlineRefreshProgress())
    val libraryRefreshProgress: StateFlow<LibraryOnlineRefreshProgress> = _libraryRefreshProgress.asStateFlow()

    private var batchRefreshJob: Job? = null

    val discogsCredentialStatus: StateFlow<DiscogsCredentialStatus> = discogsCredentialStore.status

    fun observeAllCachedRatings(): Flow<List<OnlineRatingRecord>> =
        cacheDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    fun observeCachedCount(): Flow<Int> = cacheDao.observeCount()

    fun observeRecord(cacheKey: String): Flow<OnlineRatingRecord?> =
        cacheDao.observeByCacheKey(cacheKey).map { it?.toDomain() }

    suspend fun getCachedSnapshot(): List<OnlineRatingRecord> =
        cacheDao.getAllSnapshot().map { it.toDomain() }

    suspend fun getCachedRecord(cacheKey: String): OnlineRatingRecord? =
        cacheDao.getByCacheKey(cacheKey)?.toDomain()

    fun saveDiscogsToken(token: String) {
        discogsCredentialStore.saveToken(token)
    }

    fun clearDiscogsToken() {
        discogsCredentialStore.clearToken()
    }

    suspend fun clearCache() {
        cacheDao.clearAll()
    }

    suspend fun getOrFetchSongRating(
        song: Song,
        forceRefresh: Boolean = false,
        onlySources: Set<OnlineRatingSource>? = null
    ): OnlineRatingFetchResult {
        val key = OnlineRatingKeyHelper.songCacheKey(song)
        return fetchOrServeCache(
            cacheKey = key,
            targetType = OnlineRatingTargetType.SONG,
            stableKey = RatingKeyHelper.computeStableKey(song),
            title = song.title,
            artist = song.artist,
            album = song.album,
            durationMs = song.durationMs,
            forceRefresh = forceRefresh,
            onlySources = onlySources
        )
    }

    suspend fun getOrFetchAlbumRating(
        artist: String,
        album: String,
        forceRefresh: Boolean = false,
        onlySources: Set<OnlineRatingSource>? = null
    ): OnlineRatingFetchResult {
        val key = OnlineRatingKeyHelper.albumCacheKey(artist, album)
        return fetchOrServeCache(
            cacheKey = key,
            targetType = OnlineRatingTargetType.ALBUM,
            stableKey = "${RatingKeyHelper.normalizePart(artist)}|${RatingKeyHelper.normalizePart(album)}",
            title = album,
            artist = artist,
            album = album,
            durationMs = 0L,
            forceRefresh = forceRefresh,
            onlySources = onlySources
        )
    }

    suspend fun getOrFetchArtistRating(
        artist: String,
        forceRefresh: Boolean = false,
        onlySources: Set<OnlineRatingSource>? = null
    ): OnlineRatingFetchResult {
        val key = OnlineRatingKeyHelper.artistCacheKey(artist)
        return fetchOrServeCache(
            cacheKey = key,
            targetType = OnlineRatingTargetType.ARTIST,
            stableKey = RatingKeyHelper.normalizePart(artist),
            title = artist,
            artist = artist,
            album = "",
            durationMs = 0L,
            forceRefresh = forceRefresh,
            onlySources = onlySources
        )
    }

    suspend fun searchManualCandidates(
        targetType: OnlineRatingTargetType,
        titleOrAlbum: String,
        artist: String,
        durationMs: Long = 0L,
        customQuery: String = ""
    ): Result<List<OnlineMatchCandidate>> = withContext(Dispatchers.IO) {
        val blockReason = checkNetworkPermissionReason()
        if (blockReason != null) {
            return@withContext Result.failure(IllegalStateException(blockReason))
        }
        val userSettings = settingsRepository.getCurrentSettings()
        val settings = userSettings.onlineRatingSettings
        val candidates = mutableListOf<OnlineMatchCandidate>()
        var lastErr: String? = null

        val effectiveQueryTitle = customQuery.trim().ifBlank { titleOrAlbum.trim() }
        if (settings.musicBrainzEnabled) {
            runCatching {
                when (targetType) {
                    OnlineRatingTargetType.SONG -> musicBrainzApiClient.searchRecordings(
                        title = effectiveQueryTitle,
                        artist = artist,
                        durationMs = durationMs
                    )
                    OnlineRatingTargetType.ALBUM -> musicBrainzApiClient.searchReleaseGroups(
                        album = effectiveQueryTitle,
                        artist = artist
                    )
                    OnlineRatingTargetType.ARTIST -> musicBrainzApiClient.searchArtists(
                        artist = effectiveQueryTitle
                    )
                }
            }.onSuccess { candidates += it }
                .onFailure { lastErr = it.message }
        }

        val discogsToken = discogsCredentialStore.getToken()
        if (settings.discogsEnabled && discogsToken.isNotBlank() && targetType != OnlineRatingTargetType.ARTIST) {
            runCatching {
                discogsApiClient.searchReleases(
                    token = discogsToken,
                    artist = artist,
                    titleOrAlbum = effectiveQueryTitle,
                    isAlbum = targetType == OnlineRatingTargetType.ALBUM,
                    customQuery = customQuery
                )
            }.onSuccess { candidates += it }
                .onFailure { if (lastErr == null) lastErr = it.message }
        }

        if (candidates.isEmpty() && lastErr != null) {
            Result.failure(IllegalStateException(lastErr))
        } else {
            Result.success(candidates)
        }
    }

    suspend fun applyManualMatch(
        cacheKey: String,
        targetType: OnlineRatingTargetType,
        stableKey: String,
        displayTitle: String,
        displayArtist: String,
        displayAlbum: String,
        source: OnlineRatingSource,
        externalId: String,
        matchedLabel: String
    ): OnlineRatingFetchResult = withContext(Dispatchers.IO) {
        val existing = cacheDao.getByCacheKey(cacheKey)?.toDomain()
            ?: OnlineRatingRecord(
                cacheKey = cacheKey,
                targetType = targetType,
                stableKey = stableKey,
                displayTitle = displayTitle,
                displayArtist = displayArtist,
                displayAlbum = displayAlbum
            )
        val updatedOverride = when (source) {
            OnlineRatingSource.MUSICBRAINZ -> existing.copy(
                manualOverrideMbId = externalId,
                mbId = externalId,
                mbMatchedLabel = matchedLabel,
                mbAmbiguous = false
            )
            OnlineRatingSource.DISCOGS -> existing.copy(
                manualOverrideDiscogsId = externalId,
                discogsReleaseId = externalId,
                discogsMatchedLabel = matchedLabel,
                discogsAmbiguous = false
            )
            OnlineRatingSource.LASTFM -> existing
        }
        cacheDao.upsert(OnlineRatingCacheEntity.fromDomain(updatedOverride))
        val blockReason = checkNetworkPermissionReason()
        if (blockReason != null) {
            return@withContext OnlineRatingFetchResult(
                record = updatedOverride,
                fromCache = true,
                networkSkippedReason = blockReason,
                message = "Coincidencia guardada localmente ($blockReason)."
            )
        }
        fetchOrServeCache(
            cacheKey = cacheKey,
            targetType = targetType,
            stableKey = stableKey,
            title = displayTitle,
            artist = displayArtist,
            album = displayAlbum,
            durationMs = 0L,
            forceRefresh = true,
            onlySources = setOf(source)
        )
    }

    fun startLibraryBatchRefresh(
        scope: CoroutineScope,
        onlyMissingOrExpired: Boolean = true
    ): Boolean {
        if (_libraryRefreshProgress.value.isRunning) return false
        batchRefreshJob?.cancel()
        batchRefreshJob = scope.launch(Dispatchers.IO) {
            refreshEntireLibrary(onlyMissingOrExpired = onlyMissingOrExpired)
        }
        return true
    }

    fun cancelLibraryRefresh() {
        batchRefreshJob?.cancel()
        batchRefreshJob = null
        val cur = _libraryRefreshProgress.value
        if (cur.isRunning) {
            _libraryRefreshProgress.value = cur.copy(
                isRunning = false,
                message = "Actualización cancelada (${cur.processed}/${cur.total})."
            )
        }
    }

    suspend fun refreshEntireLibrary(onlyMissingOrExpired: Boolean = true): LibraryOnlineRefreshProgress =
        withContext(Dispatchers.IO) {
            val blockReason = checkNetworkPermissionReason()
            if (blockReason != null) {
                val stopped = LibraryOnlineRefreshProgress(
                    isRunning = false,
                    message = blockReason
                )
                _libraryRefreshProgress.value = stopped
                return@withContext stopped
            }

            val allSongs = songDao.getAllSongsSnapshot().map { it.toDomain() }
            val userSettings = settingsRepository.getCurrentSettings()
            val ttlDays = userSettings.onlineRatingSettings.cacheTtlDays

            data class TargetSpec(
                val cacheKey: String,
                val type: OnlineRatingTargetType,
                val stableKey: String,
                val title: String,
                val artist: String,
                val album: String,
                val durationMs: Long
            )

            val targets = LinkedHashMap<String, TargetSpec>()
            // 1. Artistas únicos
            allSongs
                .map { it.artist.trim() }
                .filter { it.isNotEmpty() && !it.equals("Desconocido", ignoreCase = true) }
                .distinctBy { RatingKeyHelper.normalizePart(it) }
                .forEach { artistName ->
                    val key = OnlineRatingKeyHelper.artistCacheKey(artistName)
                    targets[key] = TargetSpec(
                        cacheKey = key,
                        type = OnlineRatingTargetType.ARTIST,
                        stableKey = RatingKeyHelper.normalizePart(artistName),
                        title = artistName,
                        artist = artistName,
                        album = "",
                        durationMs = 0L
                    )
                }

            // 2. Álbumes únicos
            allSongs
                .filter { !it.isSingle && it.album.isNotBlank() && !it.album.equals("Desconocido", ignoreCase = true) }
                .forEach { song ->
                    val effectiveArtist = song.albumArtist.ifBlank { song.artist }
                    val key = OnlineRatingKeyHelper.albumCacheKey(effectiveArtist, song.album)
                    if (!targets.containsKey(key)) {
                        targets[key] = TargetSpec(
                            cacheKey = key,
                            type = OnlineRatingTargetType.ALBUM,
                            stableKey = "${RatingKeyHelper.normalizePart(effectiveArtist)}|${RatingKeyHelper.normalizePart(song.album)}",
                            title = song.album,
                            artist = effectiveArtist,
                            album = song.album,
                            durationMs = 0L
                        )
                    }
                }

            // 3. Canciones
            allSongs.forEach { song ->
                val key = OnlineRatingKeyHelper.songCacheKey(song)
                if (!targets.containsKey(key)) {
                    targets[key] = TargetSpec(
                        cacheKey = key,
                        type = OnlineRatingTargetType.SONG,
                        stableKey = RatingKeyHelper.computeStableKey(song),
                        title = song.title,
                        artist = song.artist,
                        album = song.album,
                        durationMs = song.durationMs
                    )
                }
            }

            val total = targets.size
            if (total == 0) {
                val done = LibraryOnlineRefreshProgress(
                    isRunning = false,
                    message = "No hay elementos en la biblioteca para actualizar."
                )
                _libraryRefreshProgress.value = done
                return@withContext done
            }

            var processed = 0
            var succeeded = 0
            var failed = 0
            var skipped = 0
            _libraryRefreshProgress.value = LibraryOnlineRefreshProgress(
                isRunning = true,
                total = total,
                message = "Iniciando actualización de $total elementos..."
            )

            try {
                for (spec in targets.values) {
                    currentCoroutineContext().ensureActive()
                    val stopNowReason = checkNetworkPermissionReason()
                    if (stopNowReason != null) {
                        val interrupted = LibraryOnlineRefreshProgress(
                            isRunning = false,
                            processed = processed,
                            total = total,
                            succeeded = succeeded,
                            failed = failed,
                            skipped = skipped,
                            message = stopNowReason
                        )
                        _libraryRefreshProgress.value = interrupted
                        return@withContext interrupted
                    }

                    val existing = cacheDao.getByCacheKey(spec.cacheKey)?.toDomain()
                    if (onlyMissingOrExpired && existing != null && !existing.isExpired(ttlDays, nowMsProvider())) {
                        skipped++
                        processed++
                        _libraryRefreshProgress.value = LibraryOnlineRefreshProgress(
                            isRunning = true,
                            processed = processed,
                            total = total,
                            succeeded = succeeded,
                            failed = failed,
                            skipped = skipped,
                            currentLabel = "${spec.type.label}: ${spec.title}",
                            message = "En caché vigente ($processed/$total)"
                        )
                        continue
                    }

                    _libraryRefreshProgress.value = LibraryOnlineRefreshProgress(
                        isRunning = true,
                        processed = processed,
                        total = total,
                        succeeded = succeeded,
                        failed = failed,
                        skipped = skipped,
                        currentLabel = "${spec.type.label}: ${spec.title}",
                        message = "Consultando ${spec.title} ($processed/$total)..."
                    )

                    val result = fetchOrServeCache(
                        cacheKey = spec.cacheKey,
                        targetType = spec.type,
                        stableKey = spec.stableKey,
                        title = spec.title,
                        artist = spec.artist,
                        album = spec.album,
                        durationMs = spec.durationMs,
                        forceRefresh = true
                    )
                    processed++
                    if (result.record != null && result.record.lastError.isBlank()) {
                        succeeded++
                    } else if (result.record?.hasAnyData() == true) {
                        succeeded++
                    } else {
                        failed++
                    }
                    _libraryRefreshProgress.value = LibraryOnlineRefreshProgress(
                        isRunning = true,
                        processed = processed,
                        total = total,
                        succeeded = succeeded,
                        failed = failed,
                        skipped = skipped,
                        currentLabel = "${spec.type.label}: ${spec.title}",
                        message = "Progreso: $processed / $total"
                    )
                }

                val completed = LibraryOnlineRefreshProgress(
                    isRunning = false,
                    processed = processed,
                    total = total,
                    succeeded = succeeded,
                    failed = failed,
                    skipped = skipped,
                    message = "Completado: $succeeded actualizados, $skipped en caché, $failed sin coincidencia/error."
                )
                _libraryRefreshProgress.value = completed
                completed
            } catch (ce: CancellationException) {
                val cancelled = LibraryOnlineRefreshProgress(
                    isRunning = false,
                    processed = processed,
                    total = total,
                    succeeded = succeeded,
                    failed = failed,
                    skipped = skipped,
                    message = "Actualización cancelada ($processed/$total)."
                )
                _libraryRefreshProgress.value = cancelled
                throw ce
            }
        }

    private suspend fun fetchOrServeCache(
        cacheKey: String,
        targetType: OnlineRatingTargetType,
        stableKey: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        forceRefresh: Boolean,
        onlySources: Set<OnlineRatingSource>? = null
    ): OnlineRatingFetchResult = withContext(Dispatchers.IO) {
        val existing = cacheDao.getByCacheKey(cacheKey)?.toDomain()
        val userSettings = settingsRepository.getCurrentSettings()
        val settings = userSettings.onlineRatingSettings
        val nowMs = nowMsProvider()

        if (!forceRefresh && existing != null && !existing.isExpired(settings.cacheTtlDays, nowMs)) {
            return@withContext OnlineRatingFetchResult(
                record = existing,
                fromCache = true,
                message = "Mostrando datos en caché local."
            )
        }

        val blockReason = checkNetworkPermissionReason()
        if (blockReason != null) {
            return@withContext OnlineRatingFetchResult(
                record = existing,
                fromCache = existing != null,
                networkSkippedReason = blockReason,
                message = if (existing != null) "$blockReason (usando caché guardada)" else blockReason
            )
        }

        val errors = mutableListOf<String>()
        val collectedCandidates = mutableListOf<OnlineMatchCandidate>()

        var mbId = existing?.mbId.orEmpty()
        var mbMatchedLabel = existing?.mbMatchedLabel.orEmpty()
        var mbRating = existing?.mbRating
        var mbVoteCount = existing?.mbVoteCount ?: 0
        var mbTags = existing?.mbTags ?: emptyList()
        var mbGenres = existing?.mbGenres ?: emptyList()
        var mbAmbiguous = existing?.mbAmbiguous ?: false

        var lfmListeners = existing?.lastFmListeners
        var lfmPlayCount = existing?.lastFmPlayCount
        var lfmTags = existing?.lastFmTags ?: emptyList()
        var lfmUrl = existing?.lastFmUrl.orEmpty()

        var dcId = existing?.discogsReleaseId.orEmpty()
        var dcMatchedLabel = existing?.discogsMatchedLabel.orEmpty()
        var dcRating = existing?.discogsRating
        var dcVoteCount = existing?.discogsVoteCount ?: 0
        var dcAmbiguous = existing?.discogsAmbiguous ?: false

        val queryMusicBrainz = settings.musicBrainzEnabled &&
            (onlySources == null || OnlineRatingSource.MUSICBRAINZ in onlySources)
        val queryLastFm = settings.lastFmEnabled &&
            (onlySources == null || OnlineRatingSource.LASTFM in onlySources)
        val queryDiscogs = settings.discogsEnabled &&
            (onlySources == null || OnlineRatingSource.DISCOGS in onlySources)

        if (queryMusicBrainz) {
            runCatching {
                when (targetType) {
                    OnlineRatingTargetType.SONG -> musicBrainzApiClient.resolveRecordingRatings(
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = durationMs,
                        overrideMbId = existing?.manualOverrideMbId.orEmpty()
                    )
                    OnlineRatingTargetType.ALBUM -> musicBrainzApiClient.resolveReleaseGroupRatings(
                        album = album.ifBlank { title },
                        artist = artist,
                        overrideMbId = existing?.manualOverrideMbId.orEmpty()
                    )
                    OnlineRatingTargetType.ARTIST -> musicBrainzApiClient.resolveArtistRatings(
                        artist = artist.ifBlank { title },
                        overrideMbId = existing?.manualOverrideMbId.orEmpty()
                    )
                }
            }.onSuccess { res ->
                if (res != null) {
                    mbId = res.mbid
                    mbMatchedLabel = res.matchedLabel
                    mbRating = res.rating
                    mbVoteCount = res.voteCount
                    mbTags = res.tags
                    mbGenres = res.genres
                    mbAmbiguous = res.ambiguous
                    collectedCandidates += res.candidates
                } else if (onlySources == null) {
                    mbId = ""
                    mbMatchedLabel = ""
                    mbRating = null
                    mbVoteCount = 0
                    mbAmbiguous = false
                }
            }.onFailure { err ->
                errors += "MusicBrainz: ${err.message ?: "error de red"}"
            }
        }

        if (queryLastFm) {
            val apiKey = lastFmCredentialStore.getEffectiveApiKey()
            if (apiKey.isNotBlank() && artist.isNotBlank() && !artist.equals("Desconocido", ignoreCase = true)) {
                val baseUrl = userSettings.lastFm.apiBaseUrl
                runCatching {
                    when (targetType) {
                        OnlineRatingTargetType.SONG -> {
                            val info = lastFmApiClient.getTrackInfo(baseUrl, apiKey, artist, title)
                            lfmListeners = info.listeners.takeIf { it > 0L }
                            lfmPlayCount = info.playCount.takeIf { it > 0L }
                            lfmTags = info.tags
                            lfmUrl = info.url
                        }
                        OnlineRatingTargetType.ALBUM -> {
                            val info = lastFmApiClient.getAlbumInfo(baseUrl, apiKey, artist, album.ifBlank { title })
                            lfmListeners = info.listeners.takeIf { it > 0L }
                            lfmPlayCount = info.playCount.takeIf { it > 0L }
                            lfmTags = info.tags
                            lfmUrl = info.url
                        }
                        OnlineRatingTargetType.ARTIST -> {
                            val info = lastFmApiClient.getArtistInfo(baseUrl, apiKey, artist)
                            lfmListeners = info.listeners.takeIf { it > 0L }
                            lfmPlayCount = info.playCount.takeIf { it > 0L }
                            lfmTags = info.tags
                            lfmUrl = info.url
                        }
                    }
                }.onFailure { err ->
                    errors += "Last.fm: ${err.message ?: "error de red"}"
                }
            }
        }

        if (queryDiscogs) {
            val token = discogsCredentialStore.getToken()
            val overrideId = existing?.manualOverrideDiscogsId.orEmpty()
            val shouldLookupDiscogs = token.isNotBlank() &&
                (targetType != OnlineRatingTargetType.ARTIST || overrideId.isNotBlank())
            if (shouldLookupDiscogs) {
                runCatching {
                    discogsApiClient.resolveReleaseRating(
                        token = token,
                        artist = artist,
                        titleOrAlbum = if (targetType == OnlineRatingTargetType.ALBUM) album.ifBlank { title } else title,
                        isAlbum = targetType == OnlineRatingTargetType.ALBUM,
                        overrideReleaseId = overrideId
                    )
                }.onSuccess { res ->
                    if (res != null) {
                        dcId = res.releaseId
                        dcMatchedLabel = res.matchedLabel
                        dcRating = res.rating
                        dcVoteCount = res.voteCount
                        dcAmbiguous = res.ambiguous
                        collectedCandidates += res.candidates
                    }
                }.onFailure { err ->
                    errors += "Discogs: ${err.message ?: "error de red"}"
                }
            }
        }

        val mergedCandidates = if (collectedCandidates.isNotEmpty()) {
            collectedCandidates.distinctBy { "${it.source.key}:${it.externalId}" }
        } else {
            existing?.candidates ?: emptyList()
        }

        val updated = OnlineRatingRecord(
            cacheKey = cacheKey,
            targetType = targetType,
            stableKey = stableKey,
            displayTitle = title,
            displayArtist = artist,
            displayAlbum = album,
            mbId = mbId,
            mbMatchedLabel = mbMatchedLabel,
            mbRating = mbRating,
            mbVoteCount = mbVoteCount,
            mbTags = mbTags,
            mbGenres = mbGenres,
            mbAmbiguous = mbAmbiguous,
            lastFmListeners = lfmListeners,
            lastFmPlayCount = lfmPlayCount,
            lastFmTags = lfmTags,
            lastFmUrl = lfmUrl,
            discogsReleaseId = dcId,
            discogsMatchedLabel = dcMatchedLabel,
            discogsRating = dcRating,
            discogsVoteCount = dcVoteCount,
            discogsAmbiguous = dcAmbiguous,
            candidates = mergedCandidates,
            manualOverrideMbId = existing?.manualOverrideMbId.orEmpty(),
            manualOverrideDiscogsId = existing?.manualOverrideDiscogsId.orEmpty(),
            fetchedAtMs = nowMs,
            lastError = errors.joinToString(" • ")
        )
        cacheDao.upsert(OnlineRatingCacheEntity.fromDomain(updated))

        OnlineRatingFetchResult(
            record = updated,
            fromCache = false,
            message = if (errors.isEmpty()) {
                "Valoraciones actualizadas."
            } else {
                "Actualización parcial: ${errors.joinToString(" • ")}"
            }
        )
    }

    private suspend fun checkNetworkPermissionReason(): String? {
        val capabilityAllowed = capabilityManager?.isEnabled(CapabilityIds.RATINGS_ONLINE) ?: true
        if (!capabilityAllowed) {
            return "Valoraciones online desactivadas en el perfil de experiencia."
        }
        val settings = settingsRepository.getCurrentSettings().onlineRatingSettings
        if (!settings.enabled) {
            return "Valoraciones online desactivadas (modo 100% offline)."
        }
        val net = networkStatusProvider()
        if (!net.isOnline) {
            return "Sin conexión a internet."
        }
        if (settings.wifiOnly && !net.isWifiOrEthernet) {
            return "Solo Wi-Fi activado en Valoraciones online."
        }
        return null
    }

    companion object {
        fun queryNetworkStatus(context: Context): OnlineNetworkStatus {
            val cm = runCatching {
                context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            }.getOrNull() ?: return OnlineNetworkStatus(isOnline = false, isWifiOrEthernet = false)
            val network = cm.activeNetwork ?: return OnlineNetworkStatus(isOnline = false, isWifiOrEthernet = false)
            val caps = cm.getNetworkCapabilities(network) ?: return OnlineNetworkStatus(isOnline = false, isWifiOrEthernet = false)
            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val isWifiOrEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            return OnlineNetworkStatus(isOnline = hasInternet, isWifiOrEthernet = isWifiOrEth)
        }
    }
}
