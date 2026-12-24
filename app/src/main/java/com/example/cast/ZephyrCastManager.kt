package com.example.cast

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.example.audio.ZephyrMediaNotificationProvider
import com.example.data.preferences.SettingsRepository
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.CastConnectionStatus
import com.example.model.CastDiscoveredDevice
import com.example.model.CastErrorKind
import com.example.model.CastIncompatibleSongEntry
import com.example.model.CastQueueCompatibilityPrompt
import com.example.model.CastSettings
import com.example.model.CastStreamingQuality
import com.example.model.CastUiState
import com.example.model.Song
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CastPreparedQueue(
    val servedTracks: List<CastServedTrack>,
    val mediaItems: List<MediaItem>,
    val startIndex: Int,
    val startPositionMs: Long,
    val skippedCount: Int,
    val skippedOriginalIndices: Set<Int>
)

sealed class CastPrepareOutcome {
    data class Ready(val prepared: CastPreparedQueue) : CastPrepareOutcome()
    data class NeedsCompatibilityDecision(val prompt: CastQueueCompatibilityPrompt) : CastPrepareOutcome()
    data class Failed(val errorKind: CastErrorKind, val message: String) : CastPrepareOutcome()
}

/**
 * Orquestador central de Google Cast / Chromecast para MuZicBit:
 * - Verifica Google Play Services y oculta Cast sin errores si no está disponible.
 * - Descubre dispositivos vía MediaRouter sin alterar el motor local 32-bit float.
 * - Controla volumen remoto, reconexión, compatibilidad de códecs, servidor HTTP seguro
 *   y transferencia bidireccional de cola/posición con PlaybackService.
 */
class ZephyrCastManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val capabilityManager: CapabilityManager,
    val localServer: CastLocalMediaServer,
    val transcoder: CastAudioTranscoder,
    private val logManager: ZephyrLogManager? = null,
    private val playServicesAvailabilityCheck: (() -> Boolean)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(CastUiState())
    val uiState: StateFlow<CastUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _activeQueue = MutableStateFlow<List<Song>>(emptyList())
    val activeQueue: StateFlow<List<Song>> = _activeQueue.asStateFlow()

    @Volatile
    private var castSettingsSnapshot: CastSettings = CastSettings()

    @Volatile
    private var capabilityEnabled: Boolean = true

    @Volatile
    private var castContext: CastContext? = null

    @Volatile
    private var activeCastSession: CastSession? = null

    @Volatile
    private var mediaRouter: MediaRouter? = null

    @Volatile
    private var routeSelector: MediaRouteSelector? = null

    @Volatile
    private var lastAttemptedDevice: CastDiscoveredDevice? = null

    @Volatile
    var pendingCompatibilityResolution: CastPreparedQueue? = null
        private set

    @Volatile
    private var skipIncompatibleConfirmed: Boolean = false

    @Volatile
    private var transcodeIncompatibleConfirmed: Boolean = false

    @Volatile
    private var userInitiatedDisconnect: Boolean = false

    @Volatile
    var serviceBridge: CastServiceBridge? = null

    interface CastServiceBridge {
        fun onExternalCastPreparedAndReady(prepared: CastPreparedQueue)
        fun onDisconnectCastRequested()
        fun onQueueUpdatedWhileCasting(prepared: CastPreparedQueue)
    }

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutesFromRouter()
        }

        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutesFromRouter()
        }

        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutesFromRouter()
        }

        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            refreshRoutesFromRouter()
        }

        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            refreshRoutesFromRouter()
        }

        override fun onRouteVolumeChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
            if (route.isSelected && _uiState.value.isCasting) {
                val maxVol = route.volumeMax.coerceAtLeast(1)
                _uiState.update { it.copy(castVolume = (route.volume.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)) }
            }
        }
    }

    private val sessionManagerListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {
            userInitiatedDisconnect = false
            val dev = session.castDevice
            _uiState.update {
                it.copy(
                    connectionStatus = CastConnectionStatus.CONNECTING,
                    connectedDeviceName = dev?.friendlyName ?: lastAttemptedDevice?.name ?: "Chromecast",
                    connectedDeviceId = dev?.deviceId ?: lastAttemptedDevice?.id,
                    errorKind = CastErrorKind.NONE,
                    errorMessage = null,
                    canRetryConnection = false
                )
            }
        }

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            onCastSessionReady(session)
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            val deviceName = session.castDevice?.friendlyName ?: lastAttemptedDevice?.name ?: "Chromecast"
            _uiState.update {
                it.copy(
                    connectionStatus = CastConnectionStatus.ERROR,
                    connectedDeviceName = null,
                    connectedDeviceId = null,
                    connectedDeviceIp = null,
                    errorKind = CastErrorKind.CONNECTION_LOST,
                    errorMessage = "No se pudo conectar con $deviceName (código $error).",
                    canRetryConnection = true
                )
            }
            localServer.stopSession()
            transcoder.cleanupCache()
        }

        override fun onSessionEnding(session: CastSession) = Unit

        override fun onSessionEnded(session: CastSession, error: Int) {
            activeCastSession = null
            localServer.stopSession()
            transcoder.cleanupCache()
            val prevName = _uiState.value.connectedDeviceName
            val lostUnexpectedly = !userInitiatedDisconnect && error != 0
            userInitiatedDisconnect = false
            _uiState.update {
                it.copy(
                    connectionStatus = if (lostUnexpectedly) CastConnectionStatus.ERROR else CastConnectionStatus.DISCONNECTED,
                    connectedDeviceId = null,
                    connectedDeviceName = null,
                    connectedDeviceIp = null,
                    activeServerPort = 0,
                    activeServerHost = null,
                    errorKind = if (lostUnexpectedly) CastErrorKind.CONNECTION_LOST else CastErrorKind.NONE,
                    errorMessage = if (lostUnexpectedly) {
                        "Se perdió la conexión con ${prevName ?: "el dispositivo Cast"}."
                    } else null,
                    canRetryConnection = lostUnexpectedly
                )
            }
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {
            _uiState.update {
                it.copy(
                    connectionStatus = CastConnectionStatus.RECONNECTING,
                    errorKind = CastErrorKind.NONE,
                    errorMessage = "Reconectando con ${session.castDevice?.friendlyName ?: "Chromecast"}..."
                )
            }
        }

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            onCastSessionReady(session)
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            onSessionEnded(session, error)
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) {
            _uiState.update {
                it.copy(
                    connectionStatus = CastConnectionStatus.RECONNECTING,
                    errorKind = CastErrorKind.CONNECTION_LOST,
                    errorMessage = "Conexión pausada temporalmente con Cast. Intentando reconectar...",
                    canRetryConnection = true
                )
            }
        }
    }

    init {
        val playServicesOk = checkPlayServicesAvailable()
        _uiState.update {
            it.copy(
                isPlayServicesAvailable = playServicesOk,
                isWifiConnected = CastLocalMediaServer.isWifiConnected(context)
            )
        }

        scope.launch {
            settingsRepository.settingsFlow
                .map { it.castSettings }
                .distinctUntilChanged()
                .collect { settings ->
                    castSettingsSnapshot = settings
                    _uiState.update {
                        it.copy(
                            castEnabled = settings.enabled && capabilityEnabled,
                            lastDeviceName = settings.lastDeviceName
                        )
                    }
                    if (!settings.enabled && _uiState.value.isCasting) {
                        disconnect()
                    } else if (settings.enabled && capabilityEnabled && _uiState.value.isPlayServicesAvailable) {
                        ensureCastSdkInitialized()
                    }
                }
        }

        scope.launch {
            capabilityManager.capabilitiesFlow
                .map { it.isEnabled(CapabilityIds.CAST_STREAMING) }
                .distinctUntilChanged()
                .collect { enabled ->
                    capabilityEnabled = enabled
                    _uiState.update {
                        it.copy(castEnabled = enabled && castSettingsSnapshot.enabled)
                    }
                    if (!enabled && _uiState.value.isCasting) {
                        disconnect()
                    } else if (enabled && castSettingsSnapshot.enabled && _uiState.value.isPlayServicesAvailable) {
                        ensureCastSdkInitialized()
                    }
                }
        }
    }

    private fun checkPlayServicesAvailable(): Boolean {
        playServicesAvailabilityCheck?.let { return runCatching { it() }.getOrDefault(false) }
        return runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        }.getOrDefault(false)
    }

    fun ensureCastSdkInitialized(onReady: ((CastContext?) -> Unit)? = null) {
        if (!_uiState.value.isPlayServicesAvailable || !_uiState.value.isCastVisible) {
            onReady?.invoke(null)
            return
        }
        castContext?.let {
            onReady?.invoke(it)
            return
        }

        runCatching {
            if (routeSelector == null) {
                routeSelector = MediaRouteSelector.Builder()
                    .addControlCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK)
                    .addControlCategory(
                        CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
                    )
                    .build()
            }
            if (mediaRouter == null) {
                mediaRouter = MediaRouter.getInstance(context)
            }
        }

        runCatching {
            CastContext.getSharedInstance(context, ContextCompat.getMainExecutor(context))
                .addOnSuccessListener { ctx ->
                    castContext = ctx
                    runCatching {
                        ctx.sessionManager.addSessionManagerListener(sessionManagerListener, CastSession::class.java)
                        ctx.sessionManager.currentCastSession?.let { existing ->
                            if (existing.isConnected) {
                                onCastSessionReady(existing)
                            }
                        }
                    }
                    startPassiveRouteDiscovery()
                    onReady?.invoke(ctx)
                }
                .addOnFailureListener { err ->
                    logManager?.w(LogCategory.SYSTEM, "Cast", "CastContext no disponible: ${err.message}")
                    _uiState.update {
                        it.copy(isPlayServicesAvailable = false)
                    }
                    onReady?.invoke(null)
                }
        }.onFailure { err ->
            logManager?.w(LogCategory.SYSTEM, "Cast", "Google Play Services Cast no disponible: ${err.message}")
            _uiState.update { it.copy(isPlayServicesAvailable = false) }
            onReady?.invoke(null)
        }
    }

    private fun onCastSessionReady(session: CastSession) {
        activeCastSession = session
        val dev = session.castDevice
        val peerIp = runCatching { dev?.inetAddress?.hostAddress }.getOrNull()
        localServer.setPinnedCastPeerIp(peerIp)

        val friendlyName = dev?.friendlyName ?: lastAttemptedDevice?.name ?: "Chromecast"
        val deviceId = dev?.deviceId ?: lastAttemptedDevice?.id ?: ""
        val remoteVol = runCatching { session.volume.toFloat().coerceIn(0f, 1f) }.getOrDefault(0.5f)
        val muted = runCatching { session.isMute }.getOrDefault(false)

        if (castSettingsSnapshot.rememberLastDevice && deviceId.isNotBlank()) {
            scope.launch {
                settingsRepository.updateCastSettings {
                    it.copy(lastDeviceId = deviceId, lastDeviceName = friendlyName)
                }
            }
        }

        _uiState.update {
            it.copy(
                connectionStatus = CastConnectionStatus.CONNECTED,
                connectedDeviceId = deviceId,
                connectedDeviceName = friendlyName,
                connectedDeviceIp = peerIp,
                castVolume = remoteVol,
                isMuted = muted,
                errorKind = CastErrorKind.NONE,
                errorMessage = null,
                canRetryConnection = false
            )
        }
        refreshRoutesFromRouter()
        _events.tryEmit("Conectado a $friendlyName")
        logManager?.i(LogCategory.AUDIO, "Cast", "Sesión Cast iniciada en $friendlyName (${peerIp ?: "IP pendiente"})")
    }

    fun startPassiveRouteDiscovery() {
        val router = mediaRouter ?: runCatching { MediaRouter.getInstance(context) }.getOrNull()?.also { mediaRouter = it }
            ?: return
        val selector = routeSelector ?: runCatching {
            MediaRouteSelector.Builder()
                .addControlCategory(
                    CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
                )
                .build()
        }.getOrNull()?.also { routeSelector = it } ?: return

        runCatching {
            router.removeCallback(routeCallback)
            router.addCallback(
                selector,
                routeCallback,
                MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN or MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY
            )
            refreshRoutesFromRouter()
        }
    }

    fun stopRouteDiscovery() {
        runCatching { mediaRouter?.removeCallback(routeCallback) }
    }

    fun refreshDevices(): List<CastDiscoveredDevice> {
        if (!_uiState.value.isPlayServicesAvailable) return emptyList()
        if (!_uiState.value.isCastVisible) {
            _uiState.update {
                it.copy(
                    discoveredDevices = emptyList(),
                    errorKind = CastErrorKind.DISABLED,
                    errorMessage = "Google Cast está desactivado en Ajustes."
                )
            }
            return emptyList()
        }
        val wifiOk = CastLocalMediaServer.isWifiConnected(context)
        _uiState.update { it.copy(isWifiConnected = wifiOk, isScanningDevices = true) }
        if (!wifiOk) {
            _uiState.update {
                it.copy(
                    isScanningDevices = false,
                    discoveredDevices = emptyList(),
                    errorKind = CastErrorKind.WRONG_WIFI,
                    errorMessage = "Conéctate a una red Wi-Fi para detectar dispositivos Chromecast."
                )
            }
            return emptyList()
        }
        ensureCastSdkInitialized()
        startPassiveRouteDiscovery()
        val list = refreshRoutesFromRouter()
        _uiState.update {
            it.copy(
                isScanningDevices = false,
                errorKind = if (list.isEmpty()) CastErrorKind.NO_DEVICES else CastErrorKind.NONE,
                errorMessage = if (list.isEmpty()) {
                    "No se encontraron dispositivos Chromecast en esta red Wi-Fi."
                } else null
            )
        }
        return list
    }

    private fun refreshRoutesFromRouter(): List<CastDiscoveredDevice> {
        val router = mediaRouter ?: return emptyList()
        val selector = routeSelector ?: return emptyList()
        val mapped = router.routes
            .filter { route ->
                !route.isDefault && route.isEnabled && route.matchesSelector(selector)
            }
            .map { route ->
                val castDev = runCatching { CastDevice.getFromBundle(route.extras) }.getOrNull()
                val maxV = route.volumeMax.coerceAtLeast(1)
                CastDiscoveredDevice(
                    id = castDev?.deviceId ?: route.id,
                    name = route.name,
                    description = route.description?.toString().orEmpty(),
                    isConnecting = route.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTING,
                    isConnected = route.isSelected && route.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTED,
                    volume = (route.volume.toFloat() / maxV.toFloat()).coerceIn(0f, 1f),
                    isCastGroup = route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER ||
                        route.name.contains("grupo", ignoreCase = true) ||
                        route.name.contains("group", ignoreCase = true)
                )
            }
        _uiState.update { it.copy(discoveredDevices = mapped) }
        return mapped
    }

    /**
     * Inicia conexión hacia un dispositivo por nombre o id.
     * Si la cola activa contiene formatos incompatibles y no se eligió aún transcodificar/omitir,
     * abre el aviso previo al usuario antes de conectar.
     */
    fun connectToDevice(
        device: CastDiscoveredDevice,
        currentPositionMs: Long = 0L,
        currentIndex: Int = 0
    ): Boolean {
        if (!_uiState.value.isPlayServicesAvailable || !_uiState.value.isCastVisible) return false
        if (!CastLocalMediaServer.isWifiConnected(context)) {
            _uiState.update {
                it.copy(
                    isWifiConnected = false,
                    errorKind = CastErrorKind.WRONG_WIFI,
                    errorMessage = "Tu teléfono y el Chromecast deben estar en la misma red Wi-Fi."
                )
            }
            return false
        }

        val queue = _activeQueue.value
        if (queue.isNotEmpty() && !skipIncompatibleConfirmed && !transcodeIncompatibleConfirmed) {
            val incompatible = queue.mapNotNull { song ->
                val check = CastCompatibilityAnalyzer.assess(song, castSettingsSnapshot.quality)
                if (!check.isCompatible) {
                    CastIncompatibleSongEntry(song, check.reason ?: "Formato no compatible con Cast")
                } else null
            }
            if (incompatible.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        compatibilityPrompt = CastQueueCompatibilityPrompt(
                            device = device,
                            queue = queue,
                            startIndex = currentIndex.coerceIn(0, queue.lastIndex),
                            positionMs = currentPositionMs.coerceAtLeast(0L),
                            incompatibleEntries = incompatible
                        )
                    )
                }
                return false
            }
        }

        val router = mediaRouter ?: MediaRouter.getInstance(context).also { mediaRouter = it }
        val route = router.routes.firstOrNull { r ->
            val castId = runCatching { CastDevice.getFromBundle(r.extras)?.deviceId }.getOrNull()
            r.id == device.id || castId == device.id || r.name.equals(device.name, ignoreCase = true)
        }
        if (route == null) {
            _uiState.update {
                it.copy(
                    errorKind = CastErrorKind.NO_DEVICES,
                    errorMessage = "El dispositivo '${device.name}' ya no está disponible en la red Wi-Fi.",
                    canRetryConnection = true
                )
            }
            return false
        }

        lastAttemptedDevice = device
        userInitiatedDisconnect = false
        _uiState.update {
            it.copy(
                connectionStatus = CastConnectionStatus.CONNECTING,
                connectedDeviceName = device.name,
                connectedDeviceId = device.id,
                compatibilityPrompt = null,
                errorKind = CastErrorKind.NONE,
                errorMessage = null
            )
        }
        route.select()
        return true
    }

    fun connectByNameOrId(query: String, currentPositionMs: Long = 0L, currentIndex: Int = 0): Result<CastDiscoveredDevice> {
        val clean = query.trim()
        if (clean.isBlank()) {
            return Result.failure(IllegalArgumentException("Especifica el nombre del dispositivo Cast."))
        }
        val devices = refreshDevices()
        val match = devices.firstOrNull { it.id.equals(clean, ignoreCase = true) }
            ?: devices.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?: devices.firstOrNull { it.name.contains(clean, ignoreCase = true) }
            ?: return Result.failure(
                IllegalStateException(
                    _uiState.value.errorMessage
                        ?: "No se encontró ningún dispositivo Cast que coincida con '$clean'."
                )
            )
        connectToDevice(match, currentPositionMs = currentPositionMs, currentIndex = currentIndex)
        return Result.success(match)
    }

    fun resolveCompatibilityPrompt(
        transcodeWithBeta: Boolean,
        skipIncompatible: Boolean
    ) {
        val prompt = _uiState.value.compatibilityPrompt ?: return
        _uiState.update { it.copy(compatibilityPrompt = null) }
        skipIncompatibleConfirmed = skipIncompatible
        transcodeIncompatibleConfirmed = transcodeWithBeta

        val targetDevice = prompt.device
        if (targetDevice != null) {
            connectToDevice(
                device = targetDevice,
                currentPositionMs = prompt.positionMs,
                currentIndex = prompt.startIndex
            )
        }
    }

    fun dismissCompatibilityPrompt() {
        _uiState.update { it.copy(compatibilityPrompt = null) }
    }

    fun retryLastConnection() {
        val target = lastAttemptedDevice ?: _uiState.value.discoveredDevices.firstOrNull {
            it.id == castSettingsSnapshot.lastDeviceId || it.name == castSettingsSnapshot.lastDeviceName
        }
        if (target != null) {
            connectToDevice(target)
        } else {
            refreshDevices()
        }
    }

    fun disconnect() {
        userInitiatedDisconnect = true
        skipIncompatibleConfirmed = false
        transcodeIncompatibleConfirmed = false
        serviceBridge?.onDisconnectCastRequested()
        runCatching {
            castContext?.sessionManager?.endCurrentSession(true)
        }
        runCatching {
            mediaRouter?.unselect(MediaRouter.UNSELECT_REASON_DISCONNECTED)
        }
        localServer.stopSession()
        transcoder.cleanupCache()
        activeCastSession = null
        _uiState.update {
            it.copy(
                connectionStatus = CastConnectionStatus.DISCONNECTED,
                connectedDeviceId = null,
                connectedDeviceName = null,
                connectedDeviceIp = null,
                activeServerPort = 0,
                activeServerHost = null,
                errorKind = CastErrorKind.NONE,
                errorMessage = null,
                canRetryConnection = false
            )
        }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _uiState.update { it.copy(castVolume = clamped, isMuted = clamped <= 0.001f) }
        runCatching {
            activeCastSession?.volume = clamped.toDouble()
        }
        runCatching {
            val router = mediaRouter
            val selected = router?.selectedRoute
            if (selected != null && !selected.isDefault && selected.volumeHandling == MediaRouter.RouteInfo.PLAYBACK_VOLUME_VARIABLE) {
                selected.requestSetVolume((clamped * selected.volumeMax).toInt())
            }
        }
    }

    fun toggleMute() {
        val nextMuted = !_uiState.value.isMuted
        _uiState.update { it.copy(isMuted = nextMuted) }
        runCatching { activeCastSession?.isMute = nextMuted }
    }

    fun dismissError() {
        _uiState.update {
            it.copy(
                errorKind = CastErrorKind.NONE,
                errorMessage = null,
                canRetryConnection = false
            )
        }
    }

    fun updateActiveQueueSnapshot(queue: List<Song>) {
        _activeQueue.value = queue
    }

    suspend fun prepareSingleItemForActiveCast(song: Song): MediaItem? {
        if (CastCompatibilityAnalyzer.isRemoteUri(song.uri)) {
            return buildCastMediaItem(
                CastServedTrack(song, CastCompatibilityAnalyzer.assess(song, castSettingsSnapshot.quality).mimeType)
            )
        }
        val assessment = CastCompatibilityAnalyzer.assess(song, castSettingsSnapshot.quality)
        val served = if (assessment.isCompatible) {
            CastServedTrack(song, assessment.mimeType)
        } else if (castSettingsSnapshot.transcodeIncompatibleBeta || transcodeIncompatibleConfirmed) {
            val out = transcoder.transcodeForCast(song, castSettingsSnapshot.transcodeFormat, castSettingsSnapshot.quality)
                .getOrNull() ?: return null
            CastServedTrack(song, out.mimeType, out.file)
        } else {
            return null
        }
        localServer.registerOrUpdateTrack(served)
        return buildCastMediaItem(served)
    }

    fun syncActiveQueue(queue: List<Song>) {
        _activeQueue.value = queue
        if (_uiState.value.isCasting && localServer.isRunning) {
            scope.launch {
                when (val outcome = prepareQueueForCast(queue, 0, 0L, forceTranscode = castSettingsSnapshot.transcodeIncompatibleBeta)) {
                    is CastPrepareOutcome.Ready -> {
                        serviceBridge?.onQueueUpdatedWhileCasting(outcome.prepared)
                    }
                    else -> Unit
                }
            }
        }
    }

    /**
     * Prepara las pistas locales (levantando el servidor HTTP seguro) y remotas para enviarlas a CastPlayer.
     */
    suspend fun prepareQueueForCast(
        queue: List<Song>,
        startIndex: Int,
        startPositionMs: Long,
        forceTranscode: Boolean = castSettingsSnapshot.transcodeIncompatibleBeta || transcodeIncompatibleConfirmed,
        forceSkipIncompatible: Boolean = skipIncompatibleConfirmed,
        bindLoopbackForTests: Boolean = false
    ): CastPrepareOutcome {
        if (queue.isEmpty()) {
            return CastPrepareOutcome.Failed(CastErrorKind.NO_DEVICES, "La cola está vacía.")
        }

        val settings = castSettingsSnapshot
        val servedTracks = mutableListOf<CastServedTrack>()
        val skippedIndices = mutableSetOf<Int>()
        val incompatibleFound = mutableListOf<CastIncompatibleSongEntry>()

        for ((idx, song) in queue.withIndex()) {
            val assessment = CastCompatibilityAnalyzer.assess(song, settings.quality)
            if (assessment.isCompatible) {
                servedTracks += CastServedTrack(song = song, mimeType = assessment.mimeType)
            } else if (forceTranscode) {
                _uiState.update {
                    it.copy(
                        isTranscoding = true,
                        transcodeProgressLabel = "Transcodificando ${song.title}..."
                    )
                }
                val result = transcoder.transcodeForCast(song, settings.transcodeFormat, settings.quality)
                val out = result.getOrNull()
                if (out != null) {
                    servedTracks += CastServedTrack(song = song, mimeType = out.mimeType, overrideFile = out.file)
                } else {
                    skippedIndices += idx
                    incompatibleFound += CastIncompatibleSongEntry(
                        song,
                        result.exceptionOrNull()?.message ?: assessment.reason ?: "No compatible"
                    )
                }
            } else if (forceSkipIncompatible) {
                skippedIndices += idx
            } else {
                incompatibleFound += CastIncompatibleSongEntry(song, assessment.reason ?: "Formato no compatible")
            }
        }

        _uiState.update { it.copy(isTranscoding = false, transcodeProgressLabel = null) }

        if (!forceTranscode && !forceSkipIncompatible && incompatibleFound.isNotEmpty()) {
            return CastPrepareOutcome.NeedsCompatibilityDecision(
                CastQueueCompatibilityPrompt(
                    device = lastAttemptedDevice,
                    queue = queue,
                    startIndex = startIndex,
                    positionMs = startPositionMs,
                    incompatibleEntries = incompatibleFound
                )
            )
        }

        if (servedTracks.isEmpty()) {
            val msg = "Ninguna pista de la cola es compatible con Chromecast."
            _uiState.update {
                it.copy(errorKind = CastErrorKind.UNSUPPORTED_FORMAT, errorMessage = msg)
            }
            return CastPrepareOutcome.Failed(CastErrorKind.UNSUPPORTED_FORMAT, msg)
        }

        val localTracks = servedTracks.filterNot { CastCompatibilityAnalyzer.isRemoteUri(it.song.uri) }
        if (localTracks.isNotEmpty()) {
            val startRes = withContext(Dispatchers.IO) {
                localServer.startSession(
                    requestedPort = settings.serverPort,
                    tracks = localTracks,
                    peerIp = _uiState.value.connectedDeviceIp,
                    bindLoopbackForTests = bindLoopbackForTests
                )
            }
            if (!startRes.success) {
                val errMsg = startRes.errorMessage ?: "El servidor HTTP local no pudo iniciarse."
                _uiState.update {
                    it.copy(
                        connectionStatus = CastConnectionStatus.ERROR,
                        errorKind = CastErrorKind.SERVER_BLOCKED,
                        errorMessage = errMsg,
                        canRetryConnection = true
                    )
                }
                return CastPrepareOutcome.Failed(CastErrorKind.SERVER_BLOCKED, errMsg)
            }
            _uiState.update {
                it.copy(activeServerPort = startRes.port, activeServerHost = startRes.hostIp)
            }
        }

        val castMediaItems = servedTracks.mapNotNull { served ->
            buildCastMediaItem(served)
        }
        if (castMediaItems.isEmpty()) {
            localServer.stopSession()
            return CastPrepareOutcome.Failed(CastErrorKind.SERVER_BLOCKED, "No se pudieron preparar las URLs para Cast.")
        }

        val adjustedIndex = computeAdjustedStartIndex(queue, startIndex, skippedIndices)
        val result = CastPreparedQueue(
            servedTracks = servedTracks,
            mediaItems = castMediaItems,
            startIndex = adjustedIndex.coerceIn(0, castMediaItems.lastIndex),
            startPositionMs = startPositionMs.coerceAtLeast(0L),
            skippedCount = skippedIndices.size,
            skippedOriginalIndices = skippedIndices
        )
        pendingCompatibilityResolution = null
        return CastPrepareOutcome.Ready(result)
    }

    private fun buildCastMediaItem(served: CastServedTrack): MediaItem? {
        val song = served.song
        val isRemote = CastCompatibilityAnalyzer.isRemoteUri(song.uri)
        val mediaUrl = if (isRemote) {
            song.uri
        } else {
            localServer.buildMediaUrl(song.id) ?: return null
        }
        val artworkUrl = if (isRemote) {
            null
        } else {
            localServer.buildArtworkUrl(song.id)
        }

        val extras = Bundle().apply {
            putString(ZephyrMediaNotificationProvider.EXTRA_AUDIO_FORMAT_BADGE, song.formatInfo().toDisplayBadge())
        }
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.displayArtist())
            .setAlbumTitle(song.album)
            .setAlbumArtist(song.displayArtist(preferAlbumArtist = true))
            .setTrackNumber(song.trackNumber)
            .setDiscNumber(song.discNumber)
            .setGenre(song.genre)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
        if (!artworkUrl.isNullOrBlank()) {
            metadataBuilder.setArtworkUri(Uri.parse(artworkUrl))
        }

        return MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setUri(Uri.parse(mediaUrl))
            .setMimeType(served.mimeType)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun computeAdjustedStartIndex(
        original: List<Song>,
        startIndex: Int,
        skippedIndices: Set<Int>
    ): Int {
        var idx = 0
        for (i in original.indices) {
            if (i in skippedIndices) continue
            if (i >= startIndex) return idx
            idx++
        }
        return 0
    }

    fun getCurrentCastContext(): CastContext? = castContext

    fun statusSummary(): String {
        val state = _uiState.value
        return when {
            !state.isPlayServicesAvailable -> "Google Play Services no disponible (Cast oculto)."
            !state.isCastVisible -> "Cast desactivado en Ajustes."
            state.isCasting -> buildString {
                append("Conectado a: ${state.connectedDeviceName}")
                append(" • Volumen: ${(state.castVolume * 100).toInt()}%")
                if (state.activeServerPort > 0) {
                    append(" • Servidor HTTP local: ${state.activeServerHost}:${state.activeServerPort}")
                }
            }
            state.connectionStatus == CastConnectionStatus.CONNECTING ->
                "Conectando a ${state.connectedDeviceName ?: "dispositivo Cast"}..."
            state.connectionStatus == CastConnectionStatus.RECONNECTING ->
                "Reconectando con ${state.connectedDeviceName ?: "dispositivo Cast"}..."
            else -> "Desconectado. Dispositivos detectados: ${state.discoveredDevices.size}"
        }
    }
}
