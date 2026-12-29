package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.data.db.PendingLyricsDao
import com.example.data.db.PendingLyricsJobEntity
import com.example.data.db.SavedLyricsDao
import com.example.data.db.SavedLyricsEntity
import com.example.data.db.SongDao
import com.example.data.preferences.SettingsRepository
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.lyrics.LrclibLyricsProvider
import com.example.lyrics.LyricsCandidateRanker
import com.example.lyrics.LyricsProvider
import com.example.lyrics.LyricsProviderResult
import com.example.lyrics.LyricsSearchQuery
import com.example.model.LrcParser
import com.example.model.LyricsProviderPref
import com.example.model.LyricsQualityType
import com.example.model.OnlineLyricsMode
import com.example.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

data class LrclibLyricsCandidate(
    val id: Long,
    val trackName: String,
    val artistName: String,
    val albumName: String,
    val durationSeconds: Int,
    val instrumental: Boolean,
    val syncedLyrics: String?,
    val plainLyrics: String?,
    val providerId: String = LrclibLyricsProvider.PROVIDER_ID,
    val providerName: String = LrclibLyricsProvider.PROVIDER_NAME,
    val ttmlLyrics: String? = null,
    val qualityType: LyricsQualityType = LyricsProviderResult.detectQuality(
        syncedLyrics.orEmpty(),
        plainLyrics.orEmpty(),
        ttmlLyrics.orEmpty()
    ),
    val previewSnippet: String = LyricsProviderResult(
        providerId = providerId,
        providerName = providerName,
        remoteId = id,
        title = trackName,
        artist = artistName,
        album = albumName,
        durationSec = durationSeconds.toDouble(),
        instrumental = instrumental,
        syncedLyrics = syncedLyrics.orEmpty(),
        plainLyrics = plainLyrics.orEmpty(),
        ttmlLyrics = ttmlLyrics.orEmpty(),
        qualityType = qualityType
    ).previewSnippet()
) {
    val bestRawText: String
        get() {
            val ttml = ttmlLyrics?.takeIf { it.isNotBlank() }
            val synced = syncedLyrics?.takeIf { it.isNotBlank() }
            val plain = plainLyrics?.takeIf { it.isNotBlank() }
            return when {
                ttml != null && LrcParser.detectQualityType(ttml).rank >= LrcParser.detectQualityType(synced).rank -> ttml
                synced != null -> synced
                ttml != null -> ttml
                else -> plain.orEmpty()
            }
        }

    val isSynced: Boolean
        get() = qualityType == LyricsQualityType.WORD_BY_WORD || qualityType == LyricsQualityType.LINE_BY_LINE

    val hasWordTiming: Boolean
        get() = qualityType == LyricsQualityType.WORD_BY_WORD

    val hasTranslation: Boolean
        get() = isSynced && LrcParser.parse(bestRawText, sourceLabel = providerId).hasBilingualLines

    fun toProviderResult(): LyricsProviderResult = LyricsProviderResult(
        providerId = providerId,
        providerName = providerName,
        remoteId = id,
        title = trackName,
        artist = artistName,
        album = albumName,
        durationSec = durationSeconds.toDouble(),
        instrumental = instrumental,
        syncedLyrics = syncedLyrics.orEmpty(),
        plainLyrics = plainLyrics.orEmpty(),
        ttmlLyrics = ttmlLyrics.orEmpty(),
        qualityType = qualityType
    )

    companion object {
        fun fromProviderResult(r: LyricsProviderResult): LrclibLyricsCandidate = LrclibLyricsCandidate(
            id = r.remoteId,
            trackName = r.title,
            artistName = r.artist,
            albumName = r.album,
            durationSeconds = r.durationSec.roundToInt(),
            instrumental = r.instrumental,
            syncedLyrics = r.syncedLyrics.takeIf { it.isNotBlank() },
            plainLyrics = r.plainLyrics.takeIf { it.isNotBlank() },
            providerId = r.providerId,
            providerName = r.providerName,
            ttmlLyrics = r.ttmlLyrics.takeIf { it.isNotBlank() },
            qualityType = r.qualityType,
            previewSnippet = r.previewSnippet()
        )
    }
}

data class BulkLyricsProgress(
    val isRunning: Boolean = false,
    val isUpgradeScan: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val downloaded: Int = 0,
    val upgraded: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val currentTitle: String = "",
    val statusMessage: String = "",
    val finished: Boolean = false
)

class OnlineLyricsDisabledException :
    IllegalStateException("La búsqueda de letras en internet está desactivada en Ajustes.")

class OnlineLyricsNetworkBlockedException(message: String) : IllegalStateException(message)

data class LyricsProviderConfigUiState(
    val id: String,
    val displayName: String,
    val description: String,
    val supportedFormatsLabel: String,
    val enabled: Boolean,
    val priority: Int,
    val isBuiltInOfficial: Boolean
)

/**
 * Repositorio extensible de búsqueda de letras online con:
 * - Proveedores múltiples (`LyricsProvider`), con `LrclibLyricsProvider` por defecto
 * - Ranking estricto: `WORD_BY_WORD > LINE_BY_LINE > PLAIN_TEXT`, desempate por duración (±3s) y metadatos
 * - Respeto estricto de `onlineLyricsSearchEnabled`, `onlineLyricsWifiOnly` y `ExperienceMode.ADVANCED` para auto/mejora
 * - Rate-limiting, cola persistente en Room (`pending_lyrics_jobs`) y reintento al reconectar
 * - Auto-mejora no destructiva (nunca degrada; guarda versión anterior como `Original`)
 */
class OnlineLyricsRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val savedLyricsDao: SavedLyricsDao,
    private val songDao: SongDao? = null,
    private val httpFetcher: suspend (String) -> Pair<Int, String> = { urlStr -> defaultHttpGet(urlStr) },
    private val pendingLyricsDao: PendingLyricsDao? = null,
    providers: List<LyricsProvider>? = null,
    private val capabilityManager: CapabilityManager? = null,
    private val networkAvailabilityChecker: ((wifiOnly: Boolean) -> Boolean)? = null,
    externalScope: CoroutineScope? = null,
    private val minRequestIntervalMs: Long = 350L
) {
    private val repoScope: CoroutineScope = externalScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registeredProviders: MutableList<LyricsProvider> = (
        providers ?: listOf(LrclibLyricsProvider(httpFetcher = httpFetcher))
        ).toMutableList()

    private val rateLimitMutex = Mutex()
    private var lastNetworkCallAtMs: Long = 0L

    private val autoProcessMutex = Mutex()
    private val inFlightAutoUris = HashSet<String>()

    private val _bulkProgress = MutableStateFlow(BulkLyricsProgress())
    val bulkProgress: StateFlow<BulkLyricsProgress> = _bulkProgress.asStateFlow()

    private val _lyricsUpdatedEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val lyricsUpdatedEvents: SharedFlow<String> = _lyricsUpdatedEvents.asSharedFlow()

    private var bulkJob: Job? = null
    private var queueJob: Job? = null

    init {
        registerConnectivityWatcher()
    }

    fun registerProvider(provider: LyricsProvider) {
        synchronized(registeredProviders) {
            registeredProviders.removeAll { it.id == provider.id }
            registeredProviders += provider
        }
    }

    fun getProvidersSnapshot(): List<LyricsProvider> = synchronized(registeredProviders) {
        registeredProviders.sortedByDescending { it.priority }
    }

    fun getConfiguredProvidersUiState(
        prefs: List<LyricsProviderPref>
    ): List<LyricsProviderConfigUiState> {
        val prefMap = prefs.associateBy { it.id.trim().lowercase() }
        val raw = synchronized(registeredProviders) { registeredProviders.toList() }
        return raw.map { provider ->
            val p = prefMap[provider.id.trim().lowercase()]
            LyricsProviderConfigUiState(
                id = provider.id,
                displayName = provider.displayName,
                description = provider.description,
                supportedFormatsLabel = provider.supportedFormatsLabel,
                enabled = p?.enabled ?: true,
                priority = p?.priority ?: provider.priority,
                isBuiltInOfficial = provider.isBuiltInOfficial
            )
        }.sortedWith(
            compareByDescending<LyricsProviderConfigUiState> { it.enabled }
                .thenByDescending { it.priority }
                .thenBy { it.displayName }
        )
    }

    private fun resolveActiveProvidersAndPriorities(
        prefs: List<LyricsProviderPref>
    ): Pair<List<LyricsProvider>, Map<String, Int>> {
        val prefMap = prefs.associateBy { it.id.trim().lowercase() }
        val raw = synchronized(registeredProviders) { registeredProviders.toList() }
        val priorityMap = raw.associate { provider ->
            val effectivePriority = prefMap[provider.id.trim().lowercase()]?.priority ?: provider.priority
            provider.id to effectivePriority
        }
        val active = raw
            .filter { provider -> prefMap[provider.id.trim().lowercase()]?.enabled ?: true }
            .sortedByDescending { provider -> priorityMap[provider.id] ?: provider.priority }
        return active to priorityMap
    }

    suspend fun isOnlineSearchEnabled(): Boolean =
        settingsRepository.getCurrentSettings().onlineLyricsSearchEnabled

    suspend fun isAutoLyricsAllowed(): Boolean {
        val settings = settingsRepository.getCurrentSettings()
        if (!settings.onlineLyricsSearchEnabled) return false
        if (!settings.onlineLyricsMode.allowsBackgroundAuto) return false
        return capabilityManager?.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO) ?: true
    }

    suspend fun isBulkUpgradeAllowed(): Boolean {
        val settings = settingsRepository.getCurrentSettings()
        if (!settings.onlineLyricsSearchEnabled) return false
        return capabilityManager?.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO) ?: true
    }

    fun observePendingJobsCount(): Flow<Int> =
        pendingLyricsDao?.observeCount() ?: flowOf(0)

    fun isNetworkAllowed(wifiOnly: Boolean): Boolean {
        networkAvailabilityChecker?.let { return it(wifiOnly) }
        return defaultIsNetworkAllowed(context, wifiOnly)
    }

    private suspend fun throttleRequest() {
        if (minRequestIntervalMs <= 0L) return
        rateLimitMutex.withLock {
            val now = System.currentTimeMillis()
            val waitMs = (lastNetworkCallAtMs + minRequestIntervalMs) - now
            if (waitMs > 0L) {
                delay(waitMs)
            }
            lastNetworkCallAtMs = System.currentTimeMillis()
        }
    }

    /**
     * Busca la mejor coincidencia entre todos los proveedores registrados aplicando el ranking estricto.
     */
    suspend fun fetchBestForSong(song: Song): LrclibLyricsCandidate? = withContext(Dispatchers.IO) {
        val settings = settingsRepository.getCurrentSettings()
        if (!settings.onlineLyricsSearchEnabled) return@withContext null
        if (!isNetworkAllowed(settings.onlineLyricsWifiOnly)) return@withContext null

        val query = LyricsSearchQuery(
            title = song.title,
            artist = song.artist,
            album = song.album.takeUnless { it.equals("Álbum desconocido", ignoreCase = true) }.orEmpty(),
            durationMs = song.durationMs
        )

        val (providers, priorityMap) = resolveActiveProvidersAndPriorities(settings.lyricsProviderPrefs)
        if (providers.isEmpty()) return@withContext null
        val allResults = mutableListOf<LyricsProviderResult>()

        for (provider in providers) {
            throttleRequest()
            val bestFromProvider = runCatching { provider.getBestMatch(query) }.getOrNull()
            if (bestFromProvider != null) {
                allResults += bestFromProvider
            }
        }

        val winner = LyricsCandidateRanker.pickBest(allResults, query, priorityMap)
        winner?.let { LrclibLyricsCandidate.fromProviderResult(it) }
    }

    /**
     * Búsqueda manual interactiva en todos los proveedores registrados.
     * Lanza [OnlineLyricsDisabledException] si el usuario no ha activado las letras online.
     */
    suspend fun searchCandidates(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L
    ): List<LrclibLyricsCandidate> = withContext(Dispatchers.IO) {
        val settings = settingsRepository.getCurrentSettings()
        if (!settings.onlineLyricsSearchEnabled) {
            throw OnlineLyricsDisabledException()
        }
        if (!isNetworkAllowed(settings.onlineLyricsWifiOnly)) {
            throw OnlineLyricsNetworkBlockedException(
                if (settings.onlineLyricsWifiOnly) {
                    "Solo Wi-Fi activado: conéctate a una red Wi-Fi para buscar letras."
                } else {
                    "Sin conexión a internet disponible."
                }
            )
        }

        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        val cleanAlbum = album.trim().takeUnless { it.equals("Álbum desconocido", ignoreCase = true) }.orEmpty()
        if (cleanTitle.isEmpty() && cleanArtist.isEmpty()) return@withContext emptyList()

        val query = LyricsSearchQuery(
            title = cleanTitle,
            artist = cleanArtist,
            album = cleanAlbum,
            durationMs = durationMs,
            freeTextQuery = if (cleanTitle.isEmpty() || cleanArtist.isEmpty()) "$cleanArtist $cleanTitle".trim() else null
        )

        val (providers, priorityMap) = resolveActiveProvidersAndPriorities(settings.lyricsProviderPrefs)
        if (providers.isEmpty()) {
            throw OnlineLyricsNetworkBlockedException(
                "Todos los proveedores de letras están desactivados. Activa al menos uno en Proveedores de letras."
            )
        }
        val allResults = mutableListOf<LyricsProviderResult>()
        var lastNetworkError: Exception? = null

        for (provider in providers) {
            throttleRequest()
            try {
                allResults += provider.search(query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastNetworkError = e
            }
        }

        if (allResults.isEmpty() && lastNetworkError != null) {
            throw lastNetworkError
        }

        val distinct = allResults
            .filter { it.bestRawContent().isNotBlank() }
            .distinctBy { "${it.providerId}:${it.remoteId}:${it.bestRawContent().hashCode()}" }

        LyricsCandidateRanker.rankAll(distinct, query, priorityMap)
            .map { LrclibLyricsCandidate.fromProviderResult(it) }
    }

    /**
     * Aplica un candidato a una canción en Room.
     * - Si [onlyIfUpgrade] es true, NO reemplaza si la nueva calidad no es estrictamente superior a [baselineQualityRank].
     * - Preserva la versión anterior en `previous*` para permitir volver a `Original`.
     */
    suspend fun applyCandidateToSong(
        song: Song,
        candidate: LrclibLyricsCandidate,
        onlyIfUpgrade: Boolean = false,
        baselineRawLrc: String? = null,
        baselineSource: String? = null,
        baselineQualityRank: Int? = null
    ): SavedLyricsEntity? = withContext(Dispatchers.IO) {
        val raw = candidate.bestRawText
        if (raw.isBlank()) return@withContext null

        val parsed = LrcParser.parseOrPlain(raw, sourceLabel = candidate.providerId)
        val newRank = parsed.qualityType().rank
        val existing = savedLyricsDao.getBySongUri(song.uri)
            ?: savedLyricsDao.findByMetadata(song.title, song.artist)

        val currentEffectiveRank = maxOf(
            baselineQualityRank ?: 0,
            existing?.qualityRank ?: 0
        )
        if (onlyIfUpgrade && newRank <= currentEffectiveRank) {
            return@withContext null
        }

        val prevRawCandidate = when {
            existing != null && existing.previousRawLrc.isNotBlank() -> existing.previousRawLrc
            existing != null && existing.rawLrc.isNotBlank() && existing.rawLrc != raw -> existing.rawLrc
            !baselineRawLrc.isNullOrBlank() && baselineRawLrc != raw -> baselineRawLrc
            else -> existing?.previousRawLrc.orEmpty()
        }
        val prevSourceCandidate = when {
            existing != null && existing.previousRawLrc.isNotBlank() -> existing.previousSource
            existing != null && existing.rawLrc.isNotBlank() && existing.rawLrc != raw -> existing.source
            !baselineRawLrc.isNullOrBlank() && baselineRawLrc != raw -> baselineSource.orEmpty()
            else -> existing?.previousSource.orEmpty()
        }
        val prevRankCandidate = when {
            existing != null && existing.previousRawLrc.isNotBlank() -> existing.previousQualityRank
            existing != null && existing.rawLrc.isNotBlank() && existing.rawLrc != raw -> existing.qualityRank
            !baselineRawLrc.isNullOrBlank() && baselineRawLrc != raw -> baselineQualityRank ?: LrcParser.detectQualityType(baselineRawLrc).rank
            else -> existing?.previousQualityRank ?: 0
        }

        val entity = SavedLyricsEntity(
            songUri = song.uri,
            title = song.title.ifBlank { candidate.trackName },
            artist = song.artist.ifBlank { candidate.artistName },
            album = song.album.ifBlank { candidate.albumName },
            durationMs = song.durationMs,
            rawLrc = raw,
            source = candidate.providerId,
            isSynced = !parsed.isPlainOnly,
            hasWordTiming = parsed.hasEnhancedTiming,
            hasTranslation = parsed.hasBilingualLines,
            updatedAt = System.currentTimeMillis(),
            qualityRank = newRank,
            activeVersion = "ONLINE",
            previousRawLrc = prevRawCandidate,
            previousSource = prevSourceCandidate,
            previousQualityRank = prevRankCandidate,
            onlineRawLrc = raw,
            onlineSource = candidate.providerId,
            onlineQualityRank = newRank
        )
        savedLyricsDao.upsert(entity)
        pendingLyricsDao?.deleteBySongUri(song.uri)
        entity
    }

    /**
     * Versión retrocompatible para callers/tests previos que esperan [SavedLyricsEntity] no nulo cuando el candidato tiene texto.
     */
    suspend fun applyCandidateToSong(song: Song, candidate: LrclibLyricsCandidate): SavedLyricsEntity =
        applyCandidateToSong(
            song = song,
            candidate = candidate,
            onlyIfUpgrade = false,
            baselineRawLrc = null,
            baselineSource = null,
            baselineQualityRank = null
        ) ?: error("El candidato de letra no contiene texto válido.")

    /**
     * Programa en segundo plano búsqueda o auto-mejora para una canción según [OnlineLyricsMode].
     * Si no hay red compatible (Wi-Fi/celular), guarda el trabajo en Room para reintentarlo al reconectar.
     */
    fun scheduleAutoLyricsForSong(
        song: Song,
        mode: OnlineLyricsMode,
        currentRaw: String?,
        currentSource: String?,
        currentQuality: LyricsQualityType
    ) {
        if (!mode.allowsBackgroundAuto) return
        if (mode == OnlineLyricsMode.AUTO_SEARCH && currentQuality.rank >= LyricsQualityType.LINE_BY_LINE.rank) return
        if (mode == OnlineLyricsMode.AUTO_UPGRADE && currentQuality.rank >= LyricsQualityType.WORD_BY_WORD.rank) return

        synchronized(inFlightAutoUris) {
            if (!inFlightAutoUris.add(song.uri)) return
        }

        repoScope.launch {
            try {
                if (!isAutoLyricsAllowed()) return@launch
                val settings = settingsRepository.getCurrentSettings()
                val reason = if (mode == OnlineLyricsMode.AUTO_UPGRADE) "AUTO_UPGRADE" else "AUTO_SEARCH"

                if (!isNetworkAllowed(settings.onlineLyricsWifiOnly)) {
                    enqueuePendingJob(song, reason, error = "Esperando red compatible")
                    return@launch
                }

                try {
                    val candidate = fetchBestForSong(song) ?: return@launch
                    val saved = applyCandidateToSong(
                        song = song,
                        candidate = candidate,
                        onlyIfUpgrade = (mode == OnlineLyricsMode.AUTO_UPGRADE),
                        baselineRawLrc = currentRaw,
                        baselineSource = currentSource,
                        baselineQualityRank = currentQuality.rank
                    )
                    if (saved != null) {
                        _lyricsUpdatedEvents.tryEmit(song.uri)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    enqueuePendingJob(song, reason, error = e.message ?: "Error de red")
                }
            } finally {
                synchronized(inFlightAutoUris) {
                    inFlightAutoUris.remove(song.uri)
                }
            }
        }
    }

    suspend fun enqueuePendingJob(
        song: Song,
        reason: String = "AUTO_SEARCH",
        error: String = ""
    ) {
        val dao = pendingLyricsDao ?: return
        val existing = dao.getAllSnapshot().find { it.songUri == song.uri }
        val attempts = existing?.attemptCount ?: 0
        val backoffMs = when (attempts) {
            0 -> 0L
            1 -> 30_000L
            2 -> 120_000L
            3 -> 600_000L
            else -> 1_800_000L
        }
        val now = System.currentTimeMillis()
        dao.upsert(
            PendingLyricsJobEntity(
                songUri = song.uri,
                title = song.title,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs,
                reason = reason,
                attemptCount = attempts,
                lastAttemptAtMs = existing?.lastAttemptAtMs ?: 0L,
                nextRetryAtMs = now + backoffMs,
                lastError = error
            )
        )
    }

    suspend fun processPendingQueue(limit: Int = 20): Int = withContext(Dispatchers.IO) {
        val dao = pendingLyricsDao ?: return@withContext 0
        autoProcessMutex.withLock {
            val settings = settingsRepository.getCurrentSettings()
            if (!settings.onlineLyricsSearchEnabled) return@withLock 0
            val canAuto = capabilityManager?.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO) ?: true
            if (!canAuto) return@withLock 0
            if (!isNetworkAllowed(settings.onlineLyricsWifiOnly)) return@withLock 0

            val now = System.currentTimeMillis()
            val dueJobs = dao.getDueJobs(nowMs = now, limit = limit)
            var resolved = 0
            for (job in dueJobs) {
                if (!isNetworkAllowed(settings.onlineLyricsWifiOnly)) break
                val song = songDao?.getSongByUri(job.songUri)?.toDomain() ?: Song(
                    id = 0L,
                    uri = job.songUri,
                    fileName = job.title,
                    folderPath = "",
                    folderUri = "",
                    title = job.title,
                    artist = job.artist,
                    album = job.album,
                    albumArtist = job.artist,
                    year = 0,
                    genre = "",
                    composer = "",
                    trackNumber = 0,
                    discNumber = 1,
                    durationMs = job.durationMs,
                    sizeBytes = 0L,
                    format = "",
                    bitDepth = 0,
                    sampleRate = 0,
                    bitrateKbps = 0,
                    channels = 2,
                    lrcUri = null,
                    isSingle = false,
                    isFavorite = false,
                    dateAdded = 0L,
                    dateModified = 0L
                )

                val existingSaved = savedLyricsDao.getBySongUri(job.songUri)
                val baselineRank = existingSaved?.qualityRank ?: 0
                val isUpgrade = job.reason == "AUTO_UPGRADE"

                if (!isUpgrade && baselineRank >= LyricsQualityType.LINE_BY_LINE.rank) {
                    dao.deleteBySongUri(job.songUri)
                    continue
                }
                if (isUpgrade && baselineRank >= LyricsQualityType.WORD_BY_WORD.rank) {
                    dao.deleteBySongUri(job.songUri)
                    continue
                }

                try {
                    val candidate = fetchBestForSong(song)
                    if (candidate != null) {
                        val saved = applyCandidateToSong(
                            song = song,
                            candidate = candidate,
                            onlyIfUpgrade = isUpgrade,
                            baselineRawLrc = existingSaved?.rawLrc,
                            baselineSource = existingSaved?.source,
                            baselineQualityRank = baselineRank
                        )
                        if (saved != null) {
                            resolved++
                            _lyricsUpdatedEvents.tryEmit(song.uri)
                        }
                    }
                    dao.deleteBySongUri(job.songUri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    val nextAttempt = job.attemptCount + 1
                    if (nextAttempt >= 5) {
                        dao.deleteBySongUri(job.songUri)
                    } else {
                        val backoff = 30_000L * (1L shl nextAttempt.coerceAtMost(4))
                        dao.upsert(
                            job.copy(
                                attemptCount = nextAttempt,
                                lastAttemptAtMs = System.currentTimeMillis(),
                                nextRetryAtMs = System.currentTimeMillis() + backoff,
                                lastError = e.message ?: "Error de red"
                            )
                        )
                    }
                }
            }
            resolved
        }
    }

    /**
     * Descarga masiva para pistas sin letras aún.
     */
    fun startBulkDownload(songs: List<Song>, externalScope: CoroutineScope = repoScope) {
        if (bulkJob?.isActive == true) return
        bulkJob = externalScope.launch(Dispatchers.IO) {
            runBulkPass(songs = songs, upgradeMode = false)
        }
    }

    /**
     * Botón "Mejorar todas las letras": escanea la biblioteca y reemplaza SOLO si existe una versión
     * estrictamente mejor (Palabra > Línea > Texto), guardando la previa como `Original`.
     */
    fun startBulkUpgrade(songs: List<Song>, externalScope: CoroutineScope = repoScope) {
        if (bulkJob?.isActive == true) return
        bulkJob = externalScope.launch(Dispatchers.IO) {
            runBulkPass(songs = songs, upgradeMode = true)
        }
    }

    private suspend fun CoroutineScope.runBulkPass(songs: List<Song>, upgradeMode: Boolean) {
        val settings = settingsRepository.getCurrentSettings()
        if (!settings.onlineLyricsSearchEnabled) {
            _bulkProgress.value = BulkLyricsProgress(
                isRunning = false,
                isUpgradeScan = upgradeMode,
                total = songs.size,
                statusMessage = "Activa primero las letras online en Ajustes.",
                finished = true
            )
            return
        }
        if (upgradeMode && !(capabilityManager?.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO) ?: true)) {
            _bulkProgress.value = BulkLyricsProgress(
                isRunning = false,
                isUpgradeScan = true,
                total = songs.size,
                statusMessage = "La auto-mejora masiva requiere el modo Avanzado o superior.",
                finished = true
            )
            return
        }
        if (!isNetworkAllowed(settings.onlineLyricsWifiOnly)) {
            _bulkProgress.value = BulkLyricsProgress(
                isRunning = false,
                isUpgradeScan = upgradeMode,
                total = songs.size,
                statusMessage = if (settings.onlineLyricsWifiOnly) {
                    "Modo Solo Wi-Fi activo: conéctate a una red Wi-Fi."
                } else {
                    "Sin conexión a internet disponible."
                },
                finished = true
            )
            return
        }

        if (songs.isEmpty()) {
            _bulkProgress.value = BulkLyricsProgress(
                isRunning = false,
                isUpgradeScan = upgradeMode,
                statusMessage = "No hay canciones en la biblioteca para analizar.",
                finished = true
            )
            return
        }

        var processed = 0
        var downloaded = 0
        var upgraded = 0
        var skipped = 0
        var failed = 0
        var consecutiveNetworkErrors = 0

        _bulkProgress.value = BulkLyricsProgress(
            isRunning = true,
            isUpgradeScan = upgradeMode,
            total = songs.size,
            statusMessage = if (upgradeMode) {
                "Analizando biblioteca para mejorar letras..."
            } else {
                "Preparando descarga masiva..."
            }
        )

        try {
            for (song in songs) {
                val curSettings = settingsRepository.getCurrentSettings()
                if (!isActive || !curSettings.onlineLyricsSearchEnabled || !isNetworkAllowed(curSettings.onlineLyricsWifiOnly)) {
                    break
                }

                val saved = savedLyricsDao.getBySongUri(song.uri)
                val localRaw = readLocalLrcText(song)
                val localRank = LrcParser.detectQualityType(localRaw).rank
                val savedRank = saved?.qualityRank ?: 0
                val currentRank = maxOf(localRank, savedRank)
                val currentRaw = if (savedRank >= localRank && saved != null) saved.rawLrc else localRaw
                val currentSource = if (savedRank >= localRank && saved != null) saved.source else "local"

                val shouldSkip = if (upgradeMode) {
                    currentRank >= LyricsQualityType.WORD_BY_WORD.rank ||
                        (curSettings.onlineLyricsMode == OnlineLyricsMode.PREFER_LOCAL && !localRaw.isNullOrBlank())
                } else {
                    !song.lrcUri.isNullOrBlank() || saved != null
                }

                if (shouldSkip) {
                    processed++
                    skipped++
                    _bulkProgress.value = BulkLyricsProgress(
                        isRunning = true,
                        isUpgradeScan = upgradeMode,
                        processed = processed,
                        total = songs.size,
                        downloaded = downloaded,
                        upgraded = upgraded,
                        skipped = skipped,
                        failed = failed,
                        currentTitle = song.title,
                        statusMessage = if (upgradeMode) {
                            "Ya óptima (${LyricsQualityType.fromRank(currentRank).badgeLabel}): ${song.title}"
                        } else {
                            "Omitida (ya tiene letra): ${song.title}"
                        }
                    )
                    continue
                }

                _bulkProgress.value = _bulkProgress.value.copy(
                    currentTitle = "${song.artist} — ${song.title}",
                    statusMessage = if (upgradeMode) "Buscando mejora: ${song.title}..." else "Buscando: ${song.title}..."
                )

                try {
                    val candidate = fetchBestForSong(song)
                    if (candidate != null && candidate.bestRawText.isNotBlank()) {
                        val applied = applyCandidateToSong(
                            song = song,
                            candidate = candidate,
                            onlyIfUpgrade = upgradeMode,
                            baselineRawLrc = currentRaw,
                            baselineSource = currentSource,
                            baselineQualityRank = currentRank
                        )
                        if (applied != null) {
                            if (currentRank > 0) upgraded++ else downloaded++
                            _lyricsUpdatedEvents.tryEmit(song.uri)
                        } else {
                            skipped++
                        }
                        consecutiveNetworkErrors = 0
                    } else {
                        failed++
                        consecutiveNetworkErrors = 0
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    failed++
                    consecutiveNetworkErrors++
                    if (upgradeMode) {
                        enqueuePendingJob(song, reason = "AUTO_UPGRADE", error = "Red interrumpida")
                    }
                    if (consecutiveNetworkErrors >= 3) {
                        processed++
                        _bulkProgress.value = BulkLyricsProgress(
                            isRunning = false,
                            isUpgradeScan = upgradeMode,
                            processed = processed,
                            total = songs.size,
                            downloaded = downloaded,
                            upgraded = upgraded,
                            skipped = skipped,
                            failed = failed,
                            currentTitle = song.title,
                            statusMessage = "Sin conexión a internet o proveedor inaccesible. Proceso detenido.",
                            finished = true
                        )
                        return
                    }
                } catch (_: Exception) {
                    failed++
                }

                processed++
                _bulkProgress.value = BulkLyricsProgress(
                    isRunning = true,
                    isUpgradeScan = upgradeMode,
                    processed = processed,
                    total = songs.size,
                    downloaded = downloaded,
                    upgraded = upgraded,
                    skipped = skipped,
                    failed = failed,
                    currentTitle = song.title,
                    statusMessage = if (upgradeMode) {
                        "Analizadas $processed/${songs.size} • $upgraded mejoradas, $downloaded nuevas"
                    } else {
                        "Procesadas $processed/${songs.size} • $downloaded guardadas"
                    }
                )
            }

            _bulkProgress.value = BulkLyricsProgress(
                isRunning = false,
                isUpgradeScan = upgradeMode,
                processed = processed,
                total = songs.size,
                downloaded = downloaded,
                upgraded = upgraded,
                skipped = skipped,
                failed = failed,
                statusMessage = if (upgradeMode) {
                    "Mejora completada: $upgraded mejoradas, $downloaded nuevas, $skipped sin cambios."
                } else {
                    "Completado: $downloaded descargadas, $skipped omitidas, $failed sin resultado."
                },
                finished = true
            )
        } catch (_: CancellationException) {
            _bulkProgress.value = BulkLyricsProgress(
                isRunning = false,
                isUpgradeScan = upgradeMode,
                processed = processed,
                total = songs.size,
                downloaded = downloaded,
                upgraded = upgraded,
                skipped = skipped,
                failed = failed,
                statusMessage = "Proceso cancelado ($upgraded mejoradas, $downloaded descargadas).",
                finished = true
            )
        }
    }

    fun cancelBulkDownload() {
        bulkJob?.cancel()
        bulkJob = null
    }

    private fun readLocalLrcText(song: Song): String? {
        val lrcUriStr = song.lrcUri ?: return null
        return runCatching {
            context.contentResolver.openInputStream(android.net.Uri.parse(lrcUriStr))?.use { stream ->
                com.example.text.TextEncodingFixer.decodeTextFileBytes(stream.readBytes())
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun registerConnectivityWatcher() {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(
                request,
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (queueJob?.isActive == true) return
                        queueJob = repoScope.launch {
                            processPendingQueue()
                        }
                    }
                }
            )
        }
    }

    companion object {
        fun pickBestCandidate(
            candidates: List<LrclibLyricsCandidate>,
            targetDurationSec: Int,
            title: String = "",
            artist: String = "",
            album: String = ""
        ): LrclibLyricsCandidate? {
            if (candidates.isEmpty()) return null
            val query = LyricsSearchQuery(
                title = title,
                artist = artist,
                album = album,
                durationMs = targetDurationSec.coerceAtLeast(0) * 1000L
            )
            val ranked = LyricsCandidateRanker.pickBest(
                candidates.map { it.toProviderResult() },
                query
            ) ?: return null
            return LrclibLyricsCandidate.fromProviderResult(ranked)
        }

        fun parseLrclibObject(obj: JSONObject): LrclibLyricsCandidate? {
            val parsed = LrclibLyricsProvider.parseSingleRecord(obj) ?: return null
            return LrclibLyricsCandidate.fromProviderResult(parsed)
        }

        fun parseLrclibArray(rawJson: String): List<LrclibLyricsCandidate> {
            val result = mutableListOf<LrclibLyricsCandidate>()
            runCatching {
                val arr = JSONArray(rawJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseLrclibObject(obj)?.let { result += it }
                }
            }
            return result
        }

        fun defaultIsNetworkAllowed(context: Context, wifiOnly: Boolean): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val activeNetwork = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
                val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                if (!hasInternet) return false
                if (!wifiOnly) return true
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            }.getOrDefault(false)
        }

        private fun defaultHttpGet(urlStr: String): Pair<Int, String> {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Demuvys/${com.example.BuildConfig.VERSION_NAME} (https://musicfile.site/Demuvys/)")
                setRequestProperty("Accept", "application/json")
            }
            return try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                code to body
            } finally {
                conn.disconnect()
            }
        }
    }
}
