package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.data.db.LastFmCacheEntity
import com.example.data.db.LastFmDao
import com.example.data.db.PendingLastFmActionEntity
import com.example.data.db.ScrobbleDao
import com.example.data.db.ScrobbleEntity
import com.example.data.db.SongDao
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.LastFmApiClient
import com.example.data.remote.LastFmApiException
import com.example.data.remote.LastFmScrobbleBatchItem
import com.example.data.security.LastFmCredentialStore
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.LastFmActivityData
import com.example.model.LastFmAlbumInfo
import com.example.model.LastFmArtistInfo
import com.example.model.LastFmAuthLaunch
import com.example.model.LastFmCacheCodec
import com.example.model.LastFmCredentialStatus
import com.example.model.LastFmDiscoverArtistSuggestion
import com.example.model.LastFmDiscoverData
import com.example.model.LastFmDiscoverTrackSuggestion
import com.example.model.LastFmPeriod
import com.example.model.LastFmQueueSummary
import com.example.model.LastFmScrobbleSource
import com.example.model.LastFmSettings
import com.example.model.LastFmSyncResult
import com.example.model.LastFmTitleCleaner
import com.example.model.ScrobbleSourceType
import com.example.model.ScrobbleSyncStatus
import com.example.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * Repositorio central de Last.fm / Audioscrobbler:
 * - Compuerta estricta de red: nunca realiza llamadas HTTP si `enabled == false` o `networkEnabled == false` o sin conectividad.
 * - Reutiliza la tabla `scrobbles` de Room (.scrobbler.log) con cola persistente offline y envío por lotes de hasta 50 pistas.
 * - Cola offline de Likes (`track.love` / `track.unlove`).
 * - Sincronización automática al recuperar conectividad cuando `autoSyncOnReconnect` está activo.
 * - Caché local de Actividad, Bio de artista/álbum y Descubrir para consulta offline.
 */
class LastFmRepository(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val credentialStore: LastFmCredentialStore,
    private val scrobbleDao: ScrobbleDao,
    private val lastFmDao: LastFmDao,
    private val songDao: SongDao,
    private val logManager: ZephyrLogManager? = null,
    private val apiClient: LastFmApiClient = LastFmApiClient(),
    private val onlineChecker: (() -> Boolean)? = null
) {
    private val appContext = context.applicationContext
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()

    private val _lastSyncStatus = MutableStateFlow(Pair(0L, ""))
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    val credentialStatus: StateFlow<LastFmCredentialStatus> = credentialStore.status

    val settingsFlow: Flow<LastFmSettings> = settingsRepository.settingsFlow.combine(
        MutableStateFlow(Unit)
    ) { settings, _ -> settings.lastFm }

    val queueSummary: Flow<LastFmQueueSummary> = combine(
        scrobbleDao.observePendingSyncCount(),
        scrobbleDao.observeSyncedCount(),
        scrobbleDao.observeFailedSyncCount(),
        lastFmDao.observePendingActionCount(),
        _lastSyncStatus
    ) { pending, synced, failed, actions, lastStatus ->
        LastFmQueueSummary(
            pendingScrobbles = pending,
            syncedScrobbles = synced,
            failedScrobbles = failed,
            pendingActions = actions,
            lastSyncEpochSec = lastStatus.first,
            lastSyncMessage = lastStatus.second
        )
    }

    init {
        registerConnectivityCallback()
    }

    fun isDeviceOnline(): Boolean {
        onlineChecker?.let { return it() }
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    suspend fun getSettings(): LastFmSettings = settingsRepository.getCurrentSettings().lastFm

    fun getUserApiKeyForDisplay(): String = credentialStore.getUserApiKeyForDisplay()

    fun saveUserApiCredentials(apiKey: String, apiSecret: String) {
        credentialStore.saveUserCredentials(apiKey, apiSecret)
        logManager?.i(LogCategory.SYSTEM, "LastFm", "Credenciales de usuario guardadas cifradas.")
    }

    fun clearUserApiCredentials() {
        credentialStore.clearUserCredentials()
        logManager?.i(LogCategory.SYSTEM, "LastFm", "Credenciales personalizadas eliminadas.")
    }

    fun logout() {
        credentialStore.clearSession()
        logManager?.i(LogCategory.SYSTEM, "LastFm", "Sesión de Last.fm cerrada.")
    }

    /**
     * Inicia el flujo oficial web (`auth.getToken`) respetando el interruptor estricto de red.
     */
    suspend fun startWebAuth(): Result<LastFmAuthLaunch> = withContext(Dispatchers.IO) {
        val settings = getSettings()
        if (!settings.enabled || !settings.networkEnabled) {
            return@withContext Result.failure(
                IllegalStateException("Activa Last.fm y el interruptor de red antes de conectar tu cuenta.")
            )
        }
        if (!isDeviceOnline()) {
            return@withContext Result.failure(
                IllegalStateException("No hay conexión a internet para solicitar el token de acceso.")
            )
        }
        val creds = credentialStore.getEffectiveCredentials()
            ?: return@withContext Result.failure(
                IllegalStateException("Configura API Key y Shared Secret antes de iniciar sesión.")
            )

        runCatching {
            val token = apiClient.getAuthToken(settings.apiBaseUrl, creds.apiKey, creds.apiSecret)
            credentialStore.savePendingAuthToken(token)
            val baseAuth = settings.authBaseUrl.trim().ifBlank { "https://www.last.fm/api/auth/" }
            val sep = if (baseAuth.contains("?")) "&" else "?"
            val url = "$baseAuth${sep}api_key=${URLEncoder.encode(creds.apiKey, "UTF-8")}&token=${URLEncoder.encode(token, "UTF-8")}"
            logManager?.i(LogCategory.SYSTEM, "LastFm", "Token web obtenido; esperando autorización en navegador.")
            LastFmAuthLaunch(token = token, authUrl = url)
        }.onFailure { err ->
            logManager?.e(LogCategory.SYSTEM, "LastFm", "Error al obtener token web: ${err.message}", err)
        }
    }

    /**
     * Completa la sesión tras volver del navegador (`auth.getSession`) y guarda únicamente `sessionKey` y `username`.
     */
    suspend fun completePendingWebAuth(): Result<String> = withContext(Dispatchers.IO) {
        val token = credentialStore.getPendingAuthToken()
        if (token.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No hay un inicio de sesión pendiente en curso."))
        }
        val settings = getSettings()
        if (!settings.enabled || !settings.networkEnabled) {
            return@withContext Result.failure(
                IllegalStateException("Activa Last.fm y el interruptor de red para completar la sesión.")
            )
        }
        if (!isDeviceOnline()) {
            return@withContext Result.failure(IllegalStateException("Sin conexión a internet para completar la sesión."))
        }
        val creds = credentialStore.getEffectiveCredentials()
            ?: return@withContext Result.failure(IllegalStateException("Faltan credenciales API Key / Shared Secret."))

        runCatching {
            val session = apiClient.getSession(settings.apiBaseUrl, creds.apiKey, creds.apiSecret, token)
            credentialStore.saveSession(username = session.username, sessionKey = session.sessionKey)
            logManager?.i(LogCategory.SYSTEM, "LastFm", "Conectado a Last.fm como ${session.username}.")
            if (settings.autoSyncOnReconnect) {
                repoScope.launch { syncPendingQueue() }
            }
            session.username
        }.onFailure { err ->
            logManager?.e(LogCategory.SYSTEM, "LastFm", "No se pudo completar auth.getSession: ${err.message}", err)
        }
    }

    /**
     * Determina si una canción pasa los filtros configurados de Last.fm (fuente, duración mínima, carpetas y artistas excluidos).
     */
    fun shouldScrobbleTrack(song: Song, settings: LastFmSettings): Boolean {
        if (!settings.enabled || settings.paused) return false
        val isOnlineSource = isOnlineSong(song)
        val matchesSource = when (settings.sourceFilter) {
            LastFmScrobbleSource.LOCAL -> !isOnlineSource
            LastFmScrobbleSource.ONLINE -> isOnlineSource
            LastFmScrobbleSource.BOTH -> true
        }
        if (!matchesSource) return false

        val minDurationMs = maxOf(30, settings.minTrackDurationSec) * 1000L
        if (song.durationMs < minDurationMs) return false

        val folderLower = song.folderPath.trim().lowercase()
        if (folderLower.isNotEmpty() && settings.excludedFolders.any { excluded ->
                val ex = excluded.trim().lowercase()
                ex.isNotEmpty() && (folderLower == ex || folderLower.contains(ex))
            }
        ) {
            return false
        }

        val artistLower = song.artist.trim().lowercase()
        if (artistLower.isNotEmpty() && settings.excludedArtists.any { excluded ->
                val ex = excluded.trim().lowercase()
                ex.isNotEmpty() && artistLower == ex
            }
        ) {
            return false
        }

        return true
    }

    /**
     * Envía `track.updateNowPlaying` solo si Last.fm está activado, con permiso de red, conectado y conectado en línea.
     */
    suspend fun onTrackStarted(song: Song) = withContext(Dispatchers.IO) {
        val settings = getSettings()
        if (!shouldScrobbleTrack(song, settings)) return@withContext
        if (!settings.isNetworkAllowed || !isDeviceOnline()) return@withContext

        val creds = credentialStore.getEffectiveCredentials() ?: return@withContext
        val sessionKey = credentialStore.getSessionKey()
        if (sessionKey.isBlank()) return@withContext

        val cleanTitle = LastFmTitleCleaner.clean(song.title.ifBlank { song.fileName }, settings.cleanFeaturing)
        val rawScrobbleArtist = song.scrobbleArtist()
        val cleanArtist = LastFmTitleCleaner.clean(rawScrobbleArtist.ifBlank { "Unknown Artist" }, settings.cleanFeaturing)
        val album = if (song.isSingle) "" else song.album.trim()
        val albumArtist = LastFmTitleCleaner.clean(song.albumArtist, settings.cleanFeaturing)
        val durSec = (song.durationMs / 1000L).toInt().coerceAtLeast(0)

        runCatching {
            apiClient.updateNowPlaying(
                apiBaseUrl = settings.apiBaseUrl,
                apiKey = creds.apiKey,
                apiSecret = creds.apiSecret,
                sessionKey = sessionKey,
                artist = cleanArtist,
                track = cleanTitle,
                album = album,
                albumArtist = albumArtist,
                trackNumber = song.trackNumber.coerceAtLeast(0),
                durationSeconds = durSec
            )
        }.onFailure { err ->
            if (err is LastFmApiException && err.requiresRelogin) {
                credentialStore.clearSession()
            }
            logManager?.w(LogCategory.SYSTEM, "LastFm", "NowPlaying no enviado: ${err.message}")
        }
    }

    /**
     * Guarda siempre el scrobble local en Room (`.scrobbler.log`), marcándolo `PENDING` si Last.fm está habilitado
     * y pasa los filtros del usuario. Si el interruptor de red está encendido y hay internet, intenta sincronizar el lote.
     */
    suspend fun recordPlaybackScrobble(
        song: Song,
        playedAtEpochSec: Long = System.currentTimeMillis() / 1000L
    ): Long = withContext(Dispatchers.IO) {
        val settings = getSettings()
        val eligibleForLastFm = shouldScrobbleTrack(song, settings)
        val cleanTitle = if (eligibleForLastFm) {
            LastFmTitleCleaner.clean(song.title.ifBlank { song.fileName }, settings.cleanFeaturing)
        } else {
            song.title.ifBlank { song.fileName }
        }
        val rawScrobbleArtist = song.scrobbleArtist()
        val cleanArtist = if (eligibleForLastFm) {
            LastFmTitleCleaner.clean(rawScrobbleArtist.ifBlank { "Unknown Artist" }, settings.cleanFeaturing)
        } else {
            rawScrobbleArtist.ifBlank { "Unknown Artist" }
        }
        val durSec = (song.durationMs / 1000L).toInt().coerceAtLeast(30)
        val insertedId = scrobbleDao.insertScrobble(
            ScrobbleEntity(
                songId = song.id,
                artist = cleanArtist,
                album = if (song.isSingle) "" else song.album,
                title = cleanTitle,
                trackNumber = song.trackNumber.coerceAtLeast(0),
                durationSeconds = durSec,
                playedAtEpochSec = playedAtEpochSec,
                rating = "L",
                albumArtist = if (eligibleForLastFm) {
                    LastFmTitleCleaner.clean(song.albumArtist, settings.cleanFeaturing)
                } else {
                    song.albumArtist
                },
                sourceType = if (isOnlineSong(song)) ScrobbleSourceType.ONLINE else ScrobbleSourceType.LOCAL,
                syncStatus = if (eligibleForLastFm) ScrobbleSyncStatus.PENDING else ScrobbleSyncStatus.LOCAL_ONLY
            )
        )

        if (eligibleForLastFm && settings.isNetworkAllowed && isDeviceOnline() &&
            credentialStore.getSessionKey().isNotBlank() &&
            credentialStore.getEffectiveCredentials() != null
        ) {
            repoScope.launch { syncPendingQueue() }
        }
        insertedId
    }

    /**
     * Encola o envía `track.love` / `track.unlove` al marcar favorito en MuZicBit.
     */
    suspend fun onFavoriteChanged(songs: List<Song>, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        val settings = getSettings()
        if (!settings.enabled || !settings.syncLikesEnabled) return@withContext
        val nowSec = System.currentTimeMillis() / 1000L

        songs.forEach { song ->
            val artist = LastFmTitleCleaner.clean(song.scrobbleArtist().ifBlank { "Unknown Artist" }, settings.cleanFeaturing)
            val title = LastFmTitleCleaner.clean(song.title.ifBlank { song.fileName }, settings.cleanFeaturing)
            if (artist.isBlank() || title.isBlank()) return@forEach

            lastFmDao.enqueueAction(
                PendingLastFmActionEntity(
                    actionType = if (isFavorite) ACTION_LOVE else ACTION_UNLOVE,
                    artist = artist,
                    track = title,
                    createdAtEpochSec = nowSec
                )
            )
        }

        if (settings.isNetworkAllowed && isDeviceOnline() && credentialStore.getSessionKey().isNotBlank()) {
            repoScope.launch { syncPendingQueue() }
        }
    }

    /**
     * Sincroniza la cola offline pendiente en lotes de hasta 50 scrobbles y procesa los Love/Unlove pendientes.
     * Nunca envía peticiones si el interruptor de red o Last.fm está desactivado o no hay internet.
     */
    suspend fun syncPendingQueue(): LastFmSyncResult = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val settings = getSettings()
            if (!settings.enabled) {
                return@withLock LastFmSyncResult(
                    success = false,
                    remainingPending = countAllPending(),
                    message = "La integración con Last.fm está desactivada."
                )
            }
            if (!settings.networkEnabled) {
                return@withLock LastFmSyncResult(
                    success = false,
                    remainingPending = countAllPending(),
                    message = "El interruptor de red de Last.fm está desactivado. Cola conservada offline."
                )
            }
            if (!isDeviceOnline()) {
                return@withLock LastFmSyncResult(
                    success = false,
                    remainingPending = countAllPending(),
                    message = "Sin conexión a internet. Los scrobbles se enviarán al reconectar."
                )
            }
            val creds = credentialStore.getEffectiveCredentials()
                ?: return@withLock LastFmSyncResult(
                    success = false,
                    remainingPending = countAllPending(),
                    message = "Faltan API Key y Shared Secret en Ajustes -> Servicios -> Last.fm."
                )
            val sessionKey = credentialStore.getSessionKey()
            if (sessionKey.isBlank()) {
                return@withLock LastFmSyncResult(
                    success = false,
                    remainingPending = countAllPending(),
                    requiresRelogin = true,
                    message = "Inicia sesión en Last.fm antes de sincronizar."
                )
            }

            _isSyncing.value = true
            var totalSent = 0
            var totalFailed = 0
            var syncedActions = 0
            var requiresRelogin = false
            var lastErrorMsg = ""

            try {
                // 1) Enviar scrobbles pendientes en lotes de hasta 50
                while (true) {
                    val batch = scrobbleDao.getPendingOrFailedScrobblesBatch(LastFmApiClient.MAX_SCROBBLE_BATCH_SIZE)
                    if (batch.isEmpty()) break

                    val batchItems = batch.map { row ->
                        LastFmScrobbleBatchItem(
                            localId = row.id,
                            artist = row.artist,
                            track = row.title,
                            timestampEpochSec = row.playedAtEpochSec,
                            album = row.album,
                            albumArtist = row.albumArtist,
                            trackNumber = row.trackNumber,
                            durationSeconds = row.durationSeconds
                        )
                    }
                    val ids = batch.map { it.id }

                    try {
                        apiClient.scrobbleBatch(
                            apiBaseUrl = settings.apiBaseUrl,
                            apiKey = creds.apiKey,
                            apiSecret = creds.apiSecret,
                            sessionKey = sessionKey,
                            items = batchItems
                        )
                        val nowSec = System.currentTimeMillis() / 1000L
                        scrobbleDao.markScrobblesSynced(ids, nowSec)
                        totalSent += batch.size
                    } catch (e: LastFmApiException) {
                        lastErrorMsg = e.message
                        scrobbleDao.markScrobblesFailed(ids, e.message)
                        totalFailed += batch.size
                        if (e.requiresRelogin) {
                            requiresRelogin = true
                            credentialStore.clearSession()
                        }
                        break
                    } catch (e: Throwable) {
                        lastErrorMsg = e.message ?: "Error al sincronizar lote"
                        scrobbleDao.markScrobblesFailed(ids, lastErrorMsg)
                        totalFailed += batch.size
                        break
                    }
                }

                // 2) Enviar Likes / Unlikes pendientes si la sesión sigue vigente
                if (!requiresRelogin) {
                    val actions = lastFmDao.getPendingActions(100)
                    for (action in actions) {
                        try {
                            apiClient.setTrackLoved(
                                apiBaseUrl = settings.apiBaseUrl,
                                apiKey = creds.apiKey,
                                apiSecret = creds.apiSecret,
                                sessionKey = sessionKey,
                                artist = action.artist,
                                track = action.track,
                                loved = action.actionType == ACTION_LOVE
                            )
                            lastFmDao.deleteAction(action.id)
                            syncedActions++
                        } catch (e: LastFmApiException) {
                            lastErrorMsg = e.message
                            lastFmDao.markActionFailed(action.id, e.message)
                            if (e.requiresRelogin) {
                                requiresRelogin = true
                                credentialStore.clearSession()
                                break
                            }
                            if (e.isRetryable) break
                        }
                    }
                }

                val remaining = countAllPending()
                val nowSec = System.currentTimeMillis() / 1000L
                val resultMsg = when {
                    requiresRelogin -> lastErrorMsg.ifBlank { "La sesión caducó. Inicia sesión de nuevo." }
                    totalFailed > 0 || lastErrorMsg.isNotBlank() ->
                        "Enviados $totalSent scrobbles y $syncedActions Likes; $remaining pendientes ($lastErrorMsg)."
                    totalSent == 0 && syncedActions == 0 ->
                        "Cola al día (0 elementos pendientes)."
                    else ->
                        "Sincronización completada: $totalSent scrobbles y $syncedActions Likes enviados."
                }
                _lastSyncStatus.value = nowSec to resultMsg
                logManager?.i(LogCategory.SYSTEM, "LastFm", resultMsg)

                LastFmSyncResult(
                    success = totalFailed == 0 && !requiresRelogin && lastErrorMsg.isBlank(),
                    sentScrobbles = totalSent,
                    failedScrobbles = totalFailed,
                    syncedActions = syncedActions,
                    remainingPending = remaining,
                    requiresRelogin = requiresRelogin,
                    message = resultMsg
                )
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * Carga "Tu actividad" (`user.getInfo`, `getRecentTracks`, `getTopArtists`, `getTopAlbums`, `getTopTracks`)
     * con respaldo en caché local Room para visualización sin conexión.
     */
    suspend fun loadActivity(
        period: LastFmPeriod,
        forceRefresh: Boolean = true
    ): Result<LastFmActivityData> = withContext(Dispatchers.IO) {
        val username = credentialStore.getConnectedUsername()
        val cacheKey = "activity_${username.lowercase()}_${period.apiValue}"
        val cached = lastFmDao.getCache(cacheKey)?.let {
            LastFmCacheCodec.decodeActivity(it.payloadJson, fromCache = true)
        }

        val settings = getSettings()
        val creds = credentialStore.getEffectiveCredentials()
        if (!forceRefresh || !settings.isNetworkAllowed || !isDeviceOnline() || creds == null || username.isBlank()) {
            return@withContext if (cached != null) {
                Result.success(cached)
            } else {
                val reason = when {
                    username.isBlank() -> "Conecta una cuenta de Last.fm para ver tu actividad."
                    !settings.enabled || !settings.networkEnabled ->
                        "Last.fm o su acceso a red están desactivados (sin caché guardada)."
                    !isDeviceOnline() -> "Sin conexión y sin actividad en caché para ${period.label}."
                    else -> "Configura tu API Key para consultar tu actividad."
                }
                Result.failure(IllegalStateException(reason))
            }
        }

        runCatching {
            val userInfo = apiClient.getUserInfo(settings.apiBaseUrl, creds.apiKey, username)
            val recent = apiClient.getRecentTracks(settings.apiBaseUrl, creds.apiKey, username, limit = 20)
            val topArtists = apiClient.getTopArtists(settings.apiBaseUrl, creds.apiKey, username, period, limit = 15)
            val topAlbums = apiClient.getTopAlbums(settings.apiBaseUrl, creds.apiKey, username, period, limit = 15)
            val topTracks = apiClient.getTopTracks(settings.apiBaseUrl, creds.apiKey, username, period, limit = 15)
            val fresh = LastFmActivityData(
                period = period,
                userInfo = userInfo,
                recentTracks = recent,
                topArtists = topArtists,
                topAlbums = topAlbums,
                topTracks = topTracks,
                fromCache = false,
                updatedAtMs = System.currentTimeMillis()
            )
            lastFmDao.upsertCache(
                LastFmCacheEntity(
                    cacheKey = cacheKey,
                    kind = "activity",
                    payloadJson = LastFmCacheCodec.encodeActivity(fresh),
                    updatedAtMs = fresh.updatedAtMs
                )
            )
            fresh
        }.recoverCatching { err ->
            if (cached != null) cached else throw err
        }
    }

    /**
     * Carga `artist.getInfo` con caché local Room.
     */
    suspend fun loadArtistInfo(artist: String): Result<LastFmArtistInfo> = withContext(Dispatchers.IO) {
        val cleanArtist = artist.trim()
        if (cleanArtist.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Artista vacío"))
        }
        val cacheKey = "artist_${cleanArtist.lowercase()}"
        val cached = lastFmDao.getCache(cacheKey)?.let {
            LastFmCacheCodec.decodeArtistInfo(it.payloadJson, fromCache = true)
        }
        val settings = getSettings()
        val creds = credentialStore.getEffectiveCredentials()
        if (!settings.isNetworkAllowed || !isDeviceOnline() || creds == null) {
            return@withContext if (cached != null) {
                Result.success(cached)
            } else {
                Result.failure(IllegalStateException("Activa Last.fm con red para consultar la biografía."))
            }
        }

        runCatching {
            val info = apiClient.getArtistInfo(settings.apiBaseUrl, creds.apiKey, cleanArtist)
            lastFmDao.upsertCache(
                LastFmCacheEntity(
                    cacheKey = cacheKey,
                    kind = "artist_info",
                    payloadJson = LastFmCacheCodec.encodeArtistInfo(info),
                    updatedAtMs = info.updatedAtMs
                )
            )
            info
        }.recoverCatching { err ->
            if (cached != null) cached else throw err
        }
    }

    /**
     * Carga `album.getInfo` con caché local Room.
     */
    suspend fun loadAlbumInfo(artist: String, album: String): Result<LastFmAlbumInfo> = withContext(Dispatchers.IO) {
        val cleanArtist = artist.trim()
        val cleanAlbum = album.trim()
        if (cleanArtist.isEmpty() || cleanAlbum.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Artista o álbum vacío"))
        }
        val cacheKey = "album_${cleanArtist.lowercase()}_${cleanAlbum.lowercase()}"
        val cached = lastFmDao.getCache(cacheKey)?.let {
            LastFmCacheCodec.decodeAlbumInfo(it.payloadJson, fromCache = true)
        }
        val settings = getSettings()
        val creds = credentialStore.getEffectiveCredentials()
        if (!settings.isNetworkAllowed || !isDeviceOnline() || creds == null) {
            return@withContext if (cached != null) {
                Result.success(cached)
            } else {
                Result.failure(IllegalStateException("Activa Last.fm con red para consultar la reseña del álbum."))
            }
        }

        runCatching {
            val info = apiClient.getAlbumInfo(settings.apiBaseUrl, creds.apiKey, cleanArtist, cleanAlbum)
            lastFmDao.upsertCache(
                LastFmCacheEntity(
                    cacheKey = cacheKey,
                    kind = "album_info",
                    payloadJson = LastFmCacheCodec.encodeAlbumInfo(info),
                    updatedAtMs = info.updatedAtMs
                )
            )
            info
        }.recoverCatching { err ->
            if (cached != null) cached else throw err
        }
    }

    /**
     * Carga recomendaciones similares (`artist.getSimilar` y `track.getSimilar`) y cruza coincidencias con la biblioteca local.
     */
    suspend fun loadDiscover(
        seedArtist: String,
        seedTrack: String
    ): Result<LastFmDiscoverData> = withContext(Dispatchers.IO) {
        val cleanArtist = seedArtist.trim()
        val cleanTrack = seedTrack.trim()
        if (cleanArtist.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Reproduce o elige un artista para descubrir similares."))
        }
        val allSongs = songDao.getAllSongsSnapshot().map { it.toDomain() }
        val cacheKey = "discover_${cleanArtist.lowercase()}_${cleanTrack.lowercase()}"
        val cachedBundle = lastFmDao.getCache(cacheKey)?.let {
            LastFmCacheCodec.decodeSimilarPayload(it.payloadJson)
        }

        val settings = getSettings()
        val creds = credentialStore.getEffectiveCredentials()
        if (!settings.isNetworkAllowed || !isDeviceOnline() || creds == null) {
            return@withContext if (cachedBundle != null) {
                Result.success(buildDiscoverData(cachedBundle, allSongs, fromCache = true))
            } else {
                Result.failure(IllegalStateException("Activa Last.fm y el interruptor de red para descubrir similares."))
            }
        }

        runCatching {
            val simArtists = apiClient.getSimilarArtists(settings.apiBaseUrl, creds.apiKey, cleanArtist, limit = 20)
            val simTracks = if (cleanTrack.isNotBlank()) {
                runCatching {
                    apiClient.getSimilarTracks(settings.apiBaseUrl, creds.apiKey, cleanArtist, cleanTrack, limit = 20)
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val nowMs = System.currentTimeMillis()
            val bundle = LastFmCacheCodec.CachedSimilarBundle(
                seedArtist = cleanArtist,
                seedTrack = cleanTrack,
                artists = simArtists,
                tracks = simTracks,
                updatedAtMs = nowMs
            )
            lastFmDao.upsertCache(
                LastFmCacheEntity(
                    cacheKey = cacheKey,
                    kind = "discover",
                    payloadJson = LastFmCacheCodec.encodeSimilarPayload(
                        artists = simArtists,
                        tracks = simTracks,
                        seedArtist = cleanArtist,
                        seedTrack = cleanTrack,
                        updatedAtMs = nowMs
                    ),
                    updatedAtMs = nowMs
                )
            )
            buildDiscoverData(bundle, allSongs, fromCache = false)
        }.recoverCatching { err ->
            if (cachedBundle != null) buildDiscoverData(cachedBundle, allSongs, fromCache = true) else throw err
        }
    }

    private fun buildDiscoverData(
        bundle: LastFmCacheCodec.CachedSimilarBundle,
        localSongs: List<Song>,
        fromCache: Boolean
    ): LastFmDiscoverData {
        val artistTrackCounts = localSongs.groupingBy { normalizeKey(it.artist) }.eachCount()
        val songLookup = localSongs.associateBy { "${normalizeKey(it.artist)}|${normalizeKey(it.title)}" }

        val mappedArtists = bundle.artists.map { artist ->
            LastFmDiscoverArtistSuggestion(
                name = artist.name,
                matchScore = artist.matchScore,
                url = artist.url,
                localTrackCount = artistTrackCounts[normalizeKey(artist.name)] ?: 0
            )
        }
        val mappedTracks = bundle.tracks.map { track ->
            val key = "${normalizeKey(track.artist)}|${normalizeKey(track.title)}"
            val localMatch = songLookup[key]
                ?: localSongs.find {
                    normalizeKey(it.artist) == normalizeKey(track.artist) &&
                        (normalizeKey(it.title).contains(normalizeKey(track.title)) ||
                            normalizeKey(track.title).contains(normalizeKey(it.title)))
                }
            LastFmDiscoverTrackSuggestion(
                title = track.title,
                artist = track.artist,
                matchScore = track.matchScore,
                url = track.url,
                localSongId = localMatch?.id,
                localSongUri = localMatch?.uri,
                localAlbum = localMatch?.album
            )
        }

        return LastFmDiscoverData(
            seedArtist = bundle.seedArtist,
            seedTrack = bundle.seedTrack,
            similarArtists = mappedArtists,
            similarTracks = mappedTracks,
            fromCache = fromCache,
            updatedAtMs = bundle.updatedAtMs
        )
    }

    private suspend fun countAllPending(): Int {
        val pendingScrobbles = scrobbleDao.observePendingSyncCount().first()
        val failedScrobbles = scrobbleDao.observeFailedSyncCount().first()
        val pendingActions = lastFmDao.observePendingActionCount().first()
        return pendingScrobbles + failedScrobbles + pendingActions
    }

    private fun isOnlineSong(song: Song): Boolean =
        song.uri.startsWith("http://", ignoreCase = true) ||
            song.uri.startsWith("https://", ignoreCase = true) ||
            song.folderPath.startsWith("http", ignoreCase = true)

    private fun normalizeKey(raw: String): String =
        LastFmTitleCleaner.clean(raw, enabled = true)
            .lowercase()
            .replace(Regex("""[^a-z0-9áéíóúüñ]+"""), " ")
            .trim()

    private fun registerConnectivityCallback() {
        if (onlineChecker != null) return
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(
                request,
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        repoScope.launch {
                            val settings = getSettings()
                            if (settings.enabled &&
                                settings.networkEnabled &&
                                settings.autoSyncOnReconnect &&
                                credentialStore.getSessionKey().isNotBlank() &&
                                countAllPending() > 0
                            ) {
                                syncPendingQueue()
                            }
                        }
                    }
                }
            )
        }
    }

    companion object {
        const val ACTION_LOVE = "LOVE"
        const val ACTION_UNLOVE = "UNLOVE"
    }
}
