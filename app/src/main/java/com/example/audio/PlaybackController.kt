package com.example.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.cast.CastPrepareOutcome
import com.example.cast.ZephyrCastManager
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.LastFmRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioHeaderParser
import com.example.data.scanner.M4aDiagnostics
import com.example.data.scanner.PlaybackFailureNotice
import com.example.dj.model.MixTransitionCurve
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.AudioDiagnosticsReport
import com.example.model.AudioDspSettings
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.LufsTelemetry
import com.example.model.ManualTransitionMode
import com.example.model.NaturalTransitionMode
import com.example.model.PlaybackSessionSnapshot
import com.example.model.PlaybackUiState
import com.example.model.ReplayGainMetadata
import com.example.model.RepeatMode
import com.example.model.ScrobbleRecordRule
import com.example.model.Song
import com.example.model.TransitionSettings
import com.example.widget.ZephyrWidgetUpdater
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Solicitud interactiva al intentar reproducir una pista marcada como no reproducible.
 */
data class PlayabilityAttemptPrompt(
    val queue: List<Song>,
    val targetIndex: Int,
    val song: Song,
    val reason: String
)

/**
 * Controlador central de reproducción conectado vía MediaController a PlaybackService.
 * Gestiona cola editable, restauración automática de sesión, manejo de archivos faltantes/dañados,
 * registro de historial/estadísticas de escucha, crossfade, shuffle, repeat, temporizador y Cast.
 */
class PlaybackController(
    private val context: Context,
    private val equalizerProcessor: ZephyrEqualizerAudioProcessor,
    private val settingsRepository: SettingsRepository,
    private val libraryRepository: LibraryRepository,
    private val dspCoordinator: ZephyrDspCoordinator,
    private val audioDeviceMonitor: AudioDeviceMonitor,
    private val logManager: ZephyrLogManager? = null,
    private val lastFmRepository: LastFmRepository? = null,
    private val castManager: ZephyrCastManager? = null,
    private val hearingProtectionManager: HearingProtectionManager? = null,
    private val autoConnectToService: Boolean = true
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var playerForTesting: Player? = null
    private val activePlayer: Player?
        get() = mediaController ?: playerForTesting

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val _playbackEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val playbackEvents: SharedFlow<String> = _playbackEvents.asSharedFlow()

    private val _playbackFailureNotices = MutableSharedFlow<PlaybackFailureNotice>(extraBufferCapacity = 4)
    val playbackFailureNotices: SharedFlow<PlaybackFailureNotice> = _playbackFailureNotices.asSharedFlow()

    private val _playabilityPromptRequests = MutableSharedFlow<PlayabilityAttemptPrompt>(extraBufferCapacity = 4)
    val playabilityPromptRequests: SharedFlow<PlayabilityAttemptPrompt> = _playabilityPromptRequests.asSharedFlow()

    private val _dspAutoBypassNotices = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val dspAutoBypassNotices: SharedFlow<String> = _dspAutoBypassNotices.asSharedFlow()

    private val _dspBypassedActive = MutableStateFlow(false)
    val dspBypassedActive: StateFlow<Boolean> = _dspBypassedActive.asStateFlow()

    @OptIn(FlowPreview::class)
    val visualizerBars: StateFlow<FloatArray> = equalizerProcessor.visualizerBars
        .sample(33L)
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = equalizerProcessor.visualizerBars.value
        )

    @OptIn(FlowPreview::class)
    val waveformSamples: StateFlow<FloatArray> = dspCoordinator.waveformSamples
        .sample(33L)
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = dspCoordinator.waveformSamples.value
        )

    val lufsTelemetry: StateFlow<LufsTelemetry> = dspCoordinator.lufsTelemetry
    val dspSettings: StateFlow<AudioDspSettings> = dspCoordinator.dspSettings
    val dspTelemetry: StateFlow<DspLiveTelemetry> = dspCoordinator.telemetry
    val activeOutputDevice: StateFlow<DetectedAudioDeviceInfo?> = audioDeviceMonitor.activeDevice
    val connectedOutputDevices: StateFlow<List<DetectedAudioDeviceInfo>> = audioDeviceMonitor.connectedDevices
    val deviceEvents: SharedFlow<String> = audioDeviceMonitor.deviceEvents

    private var currentQueue: MutableList<Song> = mutableListOf()
    private var crossfadeSeconds: Int = 0
    private var transitionSettings: TransitionSettings = TransitionSettings()
    private var sleepTimerJob: Job? = null
    private var positionTickerJob: Job? = null
    private var manualTransitionJob: Job? = null
    private var pureFallbackVolumeJob: Job? = null
    private var pendingManualQueueIndex: Int? = null
    private var suppressAutoFadeResetUntilMs: Long = 0L
    private var naturalSimpleFadeOutSongId: Long? = null
    private var onMixedPlaybackTakeoverCallback: (() -> Unit)? = null
    private var onTrackChangedCallback: (suspend (Song) -> Unit)? = null

    // Estado para restauración de última sesión sin sobrescribir al iniciar
    private var sessionRestoreAttempted = false
    private var lastSessionSavedAtMs = 0L
    private var lastWidgetUpdatedAtMs = 0L
    private var lastTelemetryRefreshedAtMs = 0L

    // Seguimiento preciso de reproducción para historial y estadísticas
    private var activeTrackingSongId: Long? = null
    private var activeHistoryId: Long? = null
    private var accumulatedTrackPlayMs: Long = 0L
    private var pendingFlushPlayMs: Long = 0L
    private var countedCurrentTrackPlay: Boolean = false
    private var scrobbledCurrentTrack: Boolean = false
    private var nowPlayingSentForSongId: Long? = null
    private var consecutiveErrors = 0
    private var consecutiveAudioTrackInitErrors = 0
    private var attemptedPureRetryForCurrentTrack = false

    // Política y conteo de consumidores del visualizador/FFT (0 CPU cuando está apagado o inactivo)
    private val visualizerConsumers = AtomicInteger(0)
    @Volatile private var vizMasterEnabled: Boolean = true
    @Volatile private var vizForeground: Boolean = true
    @Volatile private var vizPowerSave: Boolean = false
    @Volatile private var vizEffectsAllowed: Boolean = true
    @Volatile private var vizMinIntervalMs: Long = 33L
    @Volatile private var vizExternalPlaying: Boolean = false
    @Volatile private var vizPlayerPlaying: Boolean = false

    init {
        if (autoConnectToService) {
            connectToService()
        }
        observeSettings()
        observeSampleRate()
        observeActiveDeviceForWidgets()
        observeCastState()
        observeRealCrossfadeFallbackNotices()
    }

    private fun observeRealCrossfadeFallbackNotices() {
        scope.launch {
            PlaybackService.realCrossfadeFallbackEvents.collect { msg ->
                _playbackEvents.tryEmit(msg)
            }
        }
    }

    fun setOnMixedPlaybackTakeoverCallback(callback: (() -> Unit)?) {
        onMixedPlaybackTakeoverCallback = callback
    }

    private fun observeCastState() {
        val manager = castManager ?: return
        scope.launch {
            manager.uiState.collect { cast ->
                _uiState.update {
                    it.copy(
                        isCasting = cast.isCasting,
                        castDeviceName = cast.connectedDeviceName
                    )
                }
                hearingProtectionManager?.onPlaybackStateChanged(
                    isPlaying = mediaController?.isPlaying == true,
                    isCasting = cast.isCasting
                )
                refreshWidgets(force = true)
            }
        }
    }

    fun setOnTrackChangedListener(listener: suspend (Song) -> Unit) {
        onTrackChangedCallback = listener
    }

    private fun observeSettings() {
        scope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                transitionSettings = settings.transition
                crossfadeSeconds = settings.crossfadeSeconds
                vizMasterEnabled = settings.visualizerMasterEnabled
                vizMinIntervalMs = settings.visualizerQuality.minIntervalMs
                syncSpectrumCaptureState()
                _uiState.update {
                    it.copy(outputEncodingLabel = settings.audioDsp.outputEncodingPreference.label)
                }
            }
        }
    }

    fun acquireVisualizer() {
        visualizerConsumers.incrementAndGet()
        syncSpectrumCaptureState()
    }

    fun releaseVisualizer() {
        val next = visualizerConsumers.decrementAndGet()
        if (next < 0) visualizerConsumers.set(0)
        syncSpectrumCaptureState()
    }

    fun updateVisualizerPolicy(
        masterEnabled: Boolean,
        foreground: Boolean,
        powerSave: Boolean,
        effectsAllowed: Boolean,
        minIntervalMs: Long
    ) {
        vizMasterEnabled = masterEnabled
        vizForeground = foreground
        vizPowerSave = powerSave
        vizEffectsAllowed = effectsAllowed
        vizMinIntervalMs = minIntervalMs.coerceAtLeast(33L)
        syncSpectrumCaptureState()
    }

    fun setExternalVisualizerPlaying(playing: Boolean) {
        if (vizExternalPlaying != playing) {
            vizExternalPlaying = playing
            syncSpectrumCaptureState()
        }
    }

    private fun syncSpectrumCaptureState() {
        val shouldCapture = visualizerConsumers.get() > 0 &&
            vizMasterEnabled &&
            vizForeground &&
            !vizPowerSave &&
            vizEffectsAllowed &&
            (vizPlayerPlaying || vizExternalPlaying)
        equalizerProcessor.setSpectrumCaptureConfig(
            enabled = shouldCapture,
            minIntervalMs = vizMinIntervalMs
        )
    }

    private fun observeSampleRate() {
        scope.launch {
            equalizerProcessor.activeSampleRateHz.collect { sr ->
                if (sr > 0) {
                    _uiState.update { it.copy(outputSampleRateHz = sr) }
                }
            }
        }
    }

    private fun observeActiveDeviceForWidgets() {
        scope.launch {
            audioDeviceMonitor.activeDevice.collect {
                refreshWidgets(force = true)
            }
        }
    }

    private fun connectToService() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val controller = future.get()
                mediaController = controller
                attachPlayerListener(controller)
                syncFromPlayer(controller)
                startPositionTicker()
                if (!sessionRestoreAttempted && currentQueue.isEmpty()) {
                    restoreLastSession()
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    internal fun setPlayerForTesting(player: Player?) {
        playerForTesting = player
        if (player != null) {
            attachPlayerListener(player)
            syncFromPlayer(player)
        }
    }

    internal fun isDefinitiveUnplayable(song: Song): Boolean =
        !song.isPlayable && AudioHeaderParser.isDefinitiveUnsupportedReason(song.unsupportedReason)

    private fun findNextAutoPlayableIndex(fromIndex: Int, repeatMode: Int): Int? {
        if (currentQueue.isEmpty()) return null
        for (i in (fromIndex + 1) until currentQueue.size) {
            if (!isDefinitiveUnplayable(currentQueue[i])) return i
        }
        if (repeatMode == Player.REPEAT_MODE_ALL) {
            for (i in 0 until fromIndex.coerceAtMost(currentQueue.size)) {
                if (!isDefinitiveUnplayable(currentQueue[i])) return i
            }
        }
        return null
    }

    private fun restoreLastSession() {
        sessionRestoreAttempted = true
        val controller = activePlayer ?: return
        scope.launch {
            val snapshot = settingsRepository.getPlaybackSession()
            if (snapshot.queueUris.isEmpty()) return@launch
            if (currentQueue.isNotEmpty() || controller.mediaItemCount > 0) return@launch

            val validSongs = libraryRepository.resolveSongsByUris(snapshot.queueUris)
            if (validSongs.isEmpty()) {
                settingsRepository.clearPlaybackSession()
                return@launch
            }

            val removedCount = snapshot.queueUris.size - validSongs.size
            val targetUri = snapshot.queueUris.getOrNull(snapshot.currentIndex)
            val resolvedIndex = targetUri?.let { u -> validSongs.indexOfFirst { it.uri == u } }
                ?.takeIf { it >= 0 }
                ?: snapshot.currentIndex.coerceIn(0, validSongs.lastIndex)

            val safePos = snapshot.positionMs.coerceIn(
                0L,
                (validSongs[resolvedIndex].durationMs - 500L).coerceAtLeast(0L)
            )

            currentQueue = validSongs.toMutableList()
            castManager?.updateActiveQueueSnapshot(currentQueue.toList())
            controller.shuffleModeEnabled = snapshot.shuffleEnabled
            controller.repeatMode = when (snapshot.repeatMode) {
                RepeatMode.ALL -> Player.REPEAT_MODE_ALL
                RepeatMode.ONE -> Player.REPEAT_MODE_ONE
                RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            }
            controller.setMediaItems(validSongs.map { it.toMediaItem() }, resolvedIndex, safePos)
            controller.prepare()
            controller.playWhenReady = false

            resetPlayTracking(validSongs[resolvedIndex].id)
            equalizerProcessor.setTrackGenre(validSongs[resolvedIndex].genre)
            syncReplayGainForSong(validSongs[resolvedIndex])
            syncFromPlayer(controller)
            onTrackChangedCallback?.invoke(validSongs[resolvedIndex])
            refreshWidgets(force = true)

            if (removedCount > 0) {
                _playbackEvents.tryEmit("Sesión restaurada ($removedCount pistas eliminadas omitidas).")
            }
        }
    }

    private fun attachPlayerListener(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val isCasting = castManager?.uiState?.value?.isCasting == true
                if (isPlaying) {
                    consecutiveErrors = 0
                    consecutiveAudioTrackInitErrors = 0
                    attemptedPureRetryForCurrentTrack = false
                    val activeIdx = player.currentMediaItemIndex
                    val activeSong = currentQueue.getOrNull(activeIdx)
                    if (activeSong != null &&
                        (!activeSong.isPlayable || activeSong.unsupportedReason != null || activeSong.lastPlaybackError != null)
                    ) {
                        val cleared = activeSong.copy(
                            isPlayable = true,
                            unsupportedReason = null,
                            lastPlaybackError = null,
                            lastPlaybackErrorAt = 0L
                        )
                        currentQueue[activeIdx] = cleared
                        updateSongInQueue(cleared)
                        if (activeSong.id > 0L) {
                            scope.launch {
                                libraryRepository.clearPlaybackFailureAndMarkPlayable(activeSong.id)
                                persistSessionSnapshot()
                            }
                        } else {
                            persistSessionSnapshot()
                        }
                    }
                    hearingProtectionManager?.onPlaybackStateChanged(isPlaying = true, isCasting = isCasting)
                    hearingProtectionManager?.onPlaybackStartedOrSeeked(reason = "play_state")
                } else {
                    hearingProtectionManager?.onPlaybackStateChanged(isPlaying = false, isCasting = isCasting)
                    flushPendingListeningTime()
                    persistSessionSnapshot()
                }
                vizPlayerPlaying = isPlaying
                syncSpectrumCaptureState()
                _uiState.update { it.copy(isPlaying = isPlaying) }
                refreshWidgets(force = true)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                attemptedPureRetryForCurrentTrack = false
                flushPendingListeningTime()
                val idx = player.currentMediaItemIndex
                val song = currentQueue.getOrNull(idx)

                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    song != null &&
                    isDefinitiveUnplayable(song)
                ) {
                    val nextPlayableIdx = findNextAutoPlayableIndex(idx, player.repeatMode)
                    _playbackEvents.tryEmit("Omitida pista incompatible: '${song.title}'")
                    if (nextPlayableIdx != null && nextPlayableIdx != idx) {
                        player.seekToDefaultPosition(nextPlayableIdx)
                    } else {
                        player.pause()
                    }
                    return
                }

                resetPlayTracking(song?.id)
                equalizerProcessor.setTrackGenre(song?.genre)
                syncReplayGainForSong(song)
                syncFromPlayer(player)
                persistSessionSnapshot()
                refreshWidgets(force = true)

                if (_uiState.value.sleepAfterCurrentTrack &&
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                ) {
                    player.pause()
                    _uiState.update { it.copy(sleepAfterCurrentTrack = false) }
                }

                val nowMs = System.currentTimeMillis()
                val manualSuppressActive = nowMs < suppressAutoFadeResetUntilMs
                val naturalSimpleWindowSec = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    transitionSettings.naturalMode == NaturalTransitionMode.SIMPLE_FADE &&
                    castManager?.uiState?.value?.isCasting != true
                ) transitionSettings.realCrossfadeSeconds.coerceIn(1, 12) else 0

                if (!manualSuppressActive) {
                    if (hearingProtectionManager != null) {
                        hearingProtectionManager.onPlaybackStartedOrSeeked(
                            reason = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) "auto_track" else "manual_track",
                            crossfadeMinSeconds = naturalSimpleWindowSec
                        )
                    } else if (naturalSimpleWindowSec > 0) {
                        equalizerProcessor.rampFadeGain(
                            targetGain = 1.0f,
                            durationMs = naturalSimpleWindowSec * 500,
                            curve = transitionSettings.manualCurve,
                            fromImmediateGain = 0.02f
                        )
                    } else if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && !player.isPlaying) {
                        equalizerProcessor.setFadeGain(1.0f)
                    }
                }

                if (song != null) {
                    scope.launch { onTrackChangedCallback?.invoke(song) }
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _uiState.update { it.copy(repeatMode = mapRepeatMode(repeatMode)) }
                persistSessionSnapshot()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _uiState.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
                persistSessionSnapshot()
                refreshWidgets(force = true)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncFromPlayer(player)
                refreshWidgets(force = true)
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                _uiState.update {
                    it.copy(playbackSpeed = playbackParameters.speed.coerceAtLeast(0.1f))
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val failingIdx = player.currentMediaItemIndex
                val savedPos = player.currentPosition.coerceAtLeast(0L)
                val failingSong = currentQueue.getOrNull(failingIdx)
                consecutiveErrors++

                val isSinkError = isAudioSinkOrFormatError(error)
                if (isSinkError) {
                    val failingStage = ZephyrDspCoordinator.identifyFailingProcessor(error)
                    logManager?.e(
                        LogCategory.AUDIO,
                        "PlaybackController",
                        "Error AudioTrack/AudioProcessor en [$failingStage] (${error.errorCodeName}) para '${failingSong?.title ?: "pista"}'",
                        error
                    )
                    consecutiveAudioTrackInitErrors++

                    if (consecutiveAudioTrackInitErrors >= 3 && !dspSettings.value.audioSafeModeEnabled) {
                        scope.launch {
                            settingsRepository.setAudioSafeModeEnabled(true)
                        }
                        _dspBypassedActive.value = true
                        _playbackEvents.tryEmit("Modo seguro de audio activado automáticamente tras 3 fallos seguidos.")
                    }

                    if (!attemptedPureRetryForCurrentTrack && !dspSettings.value.audioSafeModeEnabled) {
                        attemptedPureRetryForCurrentTrack = true
                        _dspBypassedActive.value = true
                        val args = Bundle().apply {
                            putInt(PlaybackService.EXTRA_RETRY_INDEX, failingIdx.coerceAtLeast(0))
                            putLong(PlaybackService.EXTRA_RETRY_POSITION_MS, savedPos)
                        }
                        mediaController?.sendCustomCommand(
                            SessionCommand(PlaybackService.CUSTOM_ACTION_AUDIO_BYPASS_RETRY, Bundle.EMPTY),
                            args
                        )
                        _dspAutoBypassNotices.tryEmit("Se desactivó el procesamiento por un error de audio")
                        return
                    }
                }

                scope.launch {
                    if (failingSong != null) {
                        val decoderPref = dspSettings.value.decoderPreference
                        val diagnosedOutcome = withContext(Dispatchers.IO) {
                            val accessible = libraryRepository.isUriAccessible(failingSong.uri)
                            if (!accessible) {
                                if (failingSong.id > 0L) {
                                    libraryRepository.removeSongsByIds(listOf(failingSong.id))
                                }
                                null
                            } else {
                                val notice = M4aDiagnostics.diagnosePlaybackFailure(
                                    context = context,
                                    song = failingSong,
                                    error = error,
                                    decoderPreference = decoderPref
                                )
                                val nowMs = System.currentTimeMillis()
                                if (failingSong.id > 0L) {
                                    libraryRepository.recordPlaybackError(
                                        songId = failingSong.id,
                                        error = notice.summaryMessage,
                                        errorAt = nowMs
                                    )
                                }
                                notice to nowMs
                            }
                        }
                        if (diagnosedOutcome == null) {
                            val msg = "Archivo eliminado o inaccesible: '${failingSong.title}'. Se omitió de la cola."
                            logManager?.w(LogCategory.AUDIO, "PlaybackController", msg)
                            _playbackEvents.tryEmit(msg)
                            if (failingIdx in currentQueue.indices) {
                                currentQueue.removeAt(failingIdx)
                                player.removeMediaItem(failingIdx)
                                syncFromPlayer(player)
                                persistSessionSnapshot()
                            }
                            if (currentQueue.isNotEmpty() && consecutiveErrors < 4) {
                                val nextIdx = player.currentMediaItemIndex.coerceIn(0, currentQueue.lastIndex)
                                player.seekToDefaultPosition(nextIdx)
                                player.prepare()
                                player.play()
                            }
                        } else {
                            val (notice, nowMs) = diagnosedOutcome
                            val msg = "No se puede reproducir '${failingSong.title}': ${notice.summaryMessage}"
                            logManager?.e(LogCategory.AUDIO, "PlaybackController", "${notice.diagnosticText}", error)
                            _playbackEvents.tryEmit(msg)
                            _playbackFailureNotices.tryEmit(notice)

                            // Nunca bloquear canciones (isPlayable = false) por errores de ejecución:
                            // se registra el error aparte y se mantiene la pista en la cola (en especial si es AudioSink/DSP).
                            if (failingIdx in currentQueue.indices) {
                                currentQueue[failingIdx] = currentQueue[failingIdx].copy(
                                    lastPlaybackError = notice.summaryMessage,
                                    lastPlaybackErrorAt = nowMs
                                )
                                castManager?.updateActiveQueueSnapshot(currentQueue.toList())
                                syncFromPlayer(player)
                                persistSessionSnapshot()
                            }
                            if (currentQueue.size > 1 && consecutiveErrors < 4) {
                                val nextIdx = findNextAutoPlayableIndex(failingIdx, player.repeatMode)
                                if (nextIdx != null && nextIdx != failingIdx) {
                                    player.seekToDefaultPosition(nextIdx)
                                    player.prepare()
                                    player.play()
                                }
                            }
                        }
                    } else {
                        val msg = "Error de reproducción: ${error.errorCodeName}"
                        logManager?.e(LogCategory.AUDIO, "PlaybackController", msg, error)
                        _playbackEvents.tryEmit(msg)
                    }
                }
            }
        })
    }

    fun reactivateDspAfterError() {
        _dspBypassedActive.value = false
        attemptedPureRetryForCurrentTrack = false
        consecutiveAudioTrackInitErrors = 0
        scope.launch {
            settingsRepository.setAudioSafeModeEnabled(false)
            mediaController?.sendCustomCommand(
                SessionCommand(PlaybackService.CUSTOM_ACTION_AUDIO_REACTIVATE_DSP, Bundle.EMPTY),
                Bundle.EMPTY
            )
            _playbackEvents.tryEmit("Procesamiento DSP y ecualizador reactivados.")
        }
    }

    internal fun isAudioSinkOrFormatError(error: PlaybackException): Boolean {
        if (error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED
        ) {
            return true
        }
        var cur: Throwable? = error
        while (cur != null) {
            if (cur is AudioSink.InitializationException ||
                cur is AudioSink.ConfigurationException ||
                cur is AudioProcessor.UnhandledAudioFormatException
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (true) {
                val player = activePlayer
                if (player != null) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val stateSnapshot = _uiState.value
                    val curSong = stateSnapshot.currentSong
                    val dur = player.duration.takeIf { it > 0 } ?: curSong?.durationMs ?: 0L
                    _playbackPositionMs.value = pos
                    if (stateSnapshot.durationMs != dur) {
                        _uiState.update { it.copy(durationMs = dur) }
                    }

                    if (player.isPlaying && curSong != null) {
                        if (activeTrackingSongId != curSong.id) {
                            flushPendingListeningTime()
                            resetPlayTracking(curSong.id)
                        }
                        if (nowPlayingSentForSongId != curSong.id) {
                            nowPlayingSentForSongId = curSong.id
                            val songSnapshot = curSong
                            scope.launch {
                                lastFmRepository?.onTrackStarted(songSnapshot)
                            }
                        }
                        accumulatedTrackPlayMs += 200L
                        pendingFlushPlayMs += 200L

                        val playThreshold = if (dur in 1L..4000L) 800L else 3000L
                        if (!countedCurrentTrackPlay && accumulatedTrackPlayMs >= playThreshold) {
                            countedCurrentTrackPlay = true
                            val targetId = curSong.id
                            if (targetId > 0L) {
                                scope.launch {
                                    val hid = libraryRepository.recordSongPlay(targetId)
                                    if (activeTrackingSongId == targetId) {
                                        activeHistoryId = hid
                                    }
                                }
                            }
                        }

                        if (!scrobbledCurrentTrack && ScrobbleRecordRule.isValidScrobble(dur, accumulatedTrackPlayMs)) {
                            scrobbledCurrentTrack = true
                            val songSnapshot = curSong
                            scope.launch {
                                libraryRepository.recordValidScrobble(songSnapshot)
                            }
                        }

                        if (pendingFlushPlayMs >= 3000L) {
                            flushPendingListeningTime()
                        }

                        val now = System.currentTimeMillis()
                        if (now - lastSessionSavedAtMs >= 4000L) {
                            persistSessionSnapshot()
                        }
                        if (now - lastTelemetryRefreshedAtMs >= 1000L) {
                            lastTelemetryRefreshedAtMs = now
                            dspCoordinator.refreshLiveTelemetry()
                        }
                        if (now - lastWidgetUpdatedAtMs >= 2000L) {
                            refreshWidgets(force = false)
                        }
                    }

                    val simpleNaturalActive = transitionSettings.naturalMode == NaturalTransitionMode.SIMPLE_FADE &&
                        !isPurePlaybackFallbackActive() &&
                        castManager?.uiState?.value?.isCasting != true
                    val fadeSec = transitionSettings.realCrossfadeSeconds.coerceIn(1, 12)
                    if (simpleNaturalActive &&
                        player.isPlaying &&
                        curSong != null &&
                        player.hasNextMediaItem() &&
                        dur > fadeSec * 1000L * 2L
                    ) {
                        val remainingMs = dur - pos
                        val fadeWindowMs = fadeSec * 1000L
                        if (remainingMs in 80L..fadeWindowMs && naturalSimpleFadeOutSongId != curSong.id) {
                            naturalSimpleFadeOutSongId = curSong.id
                            equalizerProcessor.rampFadeGain(
                                targetGain = 0.0f,
                                durationMs = remainingMs.toInt().coerceIn(250, fadeWindowMs.toInt()),
                                curve = transitionSettings.manualCurve
                            )
                        }
                    }
                }
                delay(200L)
            }
        }
    }

    private fun resetPlayTracking(songId: Long?) {
        activeTrackingSongId = songId
        activeHistoryId = null
        accumulatedTrackPlayMs = 0L
        pendingFlushPlayMs = 0L
        countedCurrentTrackPlay = false
        scrobbledCurrentTrack = false
        nowPlayingSentForSongId = null
    }

    private fun flushPendingListeningTime() {
        val songId = activeTrackingSongId ?: return
        if (songId <= 0L) {
            pendingFlushPlayMs = 0L
            return
        }
        val delta = pendingFlushPlayMs
        if (delta <= 0L) return
        pendingFlushPlayMs = 0L
        val hid = activeHistoryId
        scope.launch {
            libraryRepository.addListeningDuration(songId, hid, delta)
        }
    }

    private fun persistSessionSnapshot() {
        if (!sessionRestoreAttempted && currentQueue.isEmpty()) return
        val player = activePlayer ?: return
        lastSessionSavedAtMs = System.currentTimeMillis()
        val snapshot = PlaybackSessionSnapshot(
            queueUris = currentQueue.map { it.uri },
            currentIndex = player.currentMediaItemIndex.coerceAtLeast(0),
            positionMs = player.currentPosition.coerceAtLeast(0L),
            shuffleEnabled = player.shuffleModeEnabled,
            repeatMode = mapRepeatMode(player.repeatMode),
            savedAt = lastSessionSavedAtMs
        )
        scope.launch {
            settingsRepository.savePlaybackSession(snapshot)
        }
    }

    private fun isPurePlaybackFallbackActive(): Boolean =
        dspSettings.value.audioSafeModeEnabled || _dspBypassedActive.value

    private fun effectiveHpSoftStartMs(): Int {
        val hp = hearingProtectionManager?.uiState?.value?.settings ?: return 0
        return if (hp.enabled && hp.activePreset != com.example.model.SafeVolumePreset.UNLIMITED) {
            hp.softStartSeconds.coerceIn(0, 3) * 1000
        } else {
            0
        }
    }

    private fun maxAllowedPlayerVolume(): Float =
        hearingProtectionManager?.digitalGainFactor?.value?.coerceIn(0.10f, 1.0f) ?: 1.0f

    private fun startPurePlaybackVolumeRamp(fromGain: Float, toGain: Float, durationMs: Int, onFinished: (() -> Unit)? = null) {
        val player = activePlayer ?: return
        pureFallbackVolumeJob?.cancel()
        val maxVol = maxAllowedPlayerVolume()
        val startVol = (fromGain * maxVol).coerceIn(0f, maxVol)
        val targetVol = (toGain * maxVol).coerceIn(0f, maxVol)
        if (durationMs <= 0) {
            player.volume = targetVol
            onFinished?.invoke()
            return
        }
        pureFallbackVolumeJob = scope.launch {
            val steps = (durationMs / 16).coerceIn(3, 60)
            val stepDelay = (durationMs.toLong() / steps).coerceAtLeast(10L)
            for (i in 1..steps) {
                val p = (i.toDouble() / steps.toDouble())
                val v = TransitionRampController.evaluateRampValue(
                    start = startVol.toDouble(),
                    target = targetVol.toDouble(),
                    progress = p,
                    curve = transitionSettings.manualCurve
                ).toFloat().coerceIn(0f, maxVol)
                player.volume = v
                delay(stepDelay)
            }
            player.volume = targetVol
            onFinished?.invoke()
        }
    }

    private fun performManualFadeSwitch(
        player: Player,
        immediateAction: (Player) -> Unit,
        postSwitchResumePlay: Boolean = false
    ) {
        val cfg = transitionSettings
        val fadeOutMs = cfg.effectiveManualFadeOutMs()
        val fadeInMs = maxOf(cfg.effectiveManualFadeInMs(), effectiveHpSoftStartMs())
        val curve = cfg.manualCurve
        val isCasting = castManager?.uiState?.value?.isCasting == true
        val useDsp = !isPurePlaybackFallbackActive()

        if (!player.isPlaying || isCasting || cfg.manualMode == ManualTransitionMode.NONE || (fadeOutMs <= 0 && fadeInMs <= 0)) {
            manualTransitionJob?.cancel()
            pendingManualQueueIndex = null
            equalizerProcessor.setFadeGain(1.0f)
            if (!useDsp) {
                player.volume = maxAllowedPlayerVolume()
            }
            immediateAction(player)
            if (postSwitchResumePlay) player.play()
            return
        }

        manualTransitionJob?.cancel()
        manualTransitionJob = scope.launch {
            val startGain = if (useDsp) {
                equalizerProcessor.currentFadeGain().coerceIn(0.02f, 1.0f)
            } else {
                (player.volume / maxAllowedPlayerVolume()).coerceIn(0.02f, 1.0f)
            }
            val effectiveOutMs = if (fadeOutMs > 0) {
                (fadeOutMs * startGain).roundToLong().toInt().coerceIn(24, fadeOutMs)
            } else {
                0
            }

            if (effectiveOutMs > 0) {
                if (useDsp) {
                    equalizerProcessor.rampFadeGain(
                        targetGain = 0.0f,
                        durationMs = effectiveOutMs,
                        curve = curve,
                        fromImmediateGain = startGain
                    )
                } else {
                    startPurePlaybackVolumeRamp(startGain, 0.02f, effectiveOutMs)
                }
                delay(effectiveOutMs.toLong())
            }

            val finalTargetIdx = pendingManualQueueIndex
            pendingManualQueueIndex = null
            suppressAutoFadeResetUntilMs = System.currentTimeMillis() + 650L
            if (finalTargetIdx != null && finalTargetIdx in currentQueue.indices) {
                player.seekToDefaultPosition(finalTargetIdx)
            } else {
                immediateAction(player)
            }
            if (postSwitchResumePlay) {
                player.play()
            }

            if (fadeInMs > 0 && player.isPlaying) {
                if (useDsp) {
                    equalizerProcessor.rampFadeGain(
                        targetGain = 1.0f,
                        durationMs = fadeInMs,
                        curve = curve,
                        fromImmediateGain = 0.02f
                    )
                } else {
                    startPurePlaybackVolumeRamp(0.02f, 1.0f, fadeInMs)
                }
            } else {
                equalizerProcessor.setFadeGain(1.0f)
                if (!useDsp) {
                    player.volume = maxAllowedPlayerVolume()
                }
            }
        }
    }

    private fun syncFromPlayer(player: Player) {
        val idx = player.currentMediaItemIndex
        val currentSong = currentQueue.getOrNull(idx)
        _playbackPositionMs.value = player.currentPosition.coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                currentSong = currentSong,
                queue = currentQueue.toList(),
                currentIndex = idx,
                isPlaying = player.isPlaying,
                durationMs = player.duration.takeIf { d -> d > 0 } ?: currentSong?.durationMs ?: 0L,
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = mapRepeatMode(player.repeatMode),
                audioSessionActive = currentSong != null,
                playbackSpeed = player.playbackParameters.speed.coerceAtLeast(0.1f),
                isBuffering = player.playbackState == Player.STATE_BUFFERING
            )
        }
    }

    fun confirmPlayMarkedSong(prompt: PlayabilityAttemptPrompt) {
        playQueue(prompt.queue, prompt.targetIndex, forceAttemptMarked = true)
    }

    fun playQueue(
        songs: List<Song>,
        startIndex: Int = 0,
        forceAttemptMarked: Boolean = false
    ) {
        if (songs.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, songs.lastIndex)
        val target = songs[safeIndex]

        if (!target.isPlayable && !forceAttemptMarked) {
            val reason = target.unsupportedReason ?: "Códec o contenedor marcado (${target.codecName.ifBlank { target.format }})"
            _playabilityPromptRequests.tryEmit(
                PlayabilityAttemptPrompt(
                    queue = songs,
                    targetIndex = safeIndex,
                    song = target,
                    reason = reason
                )
            )
            return
        }

        val controller = activePlayer ?: return
        sessionRestoreAttempted = true
        consecutiveErrors = 0
        attemptedPureRetryForCurrentTrack = false

        scope.launch {
            val accessible = withContext(Dispatchers.IO) {
                libraryRepository.isUriAccessible(target.uri)
            }
            if (!accessible) {
                _playbackEvents.tryEmit("Archivo no disponible: '${target.title}'. Escanea o limpia tu biblioteca.")
                if (target.id > 0L) {
                    libraryRepository.removeSongsByIds(listOf(target.id))
                }
                val remaining = songs.filterNot { it.id == target.id && it.uri == target.uri }
                if (remaining.isNotEmpty()) {
                    playQueue(remaining, safeIndex.coerceAtMost(remaining.lastIndex), forceAttemptMarked = forceAttemptMarked)
                }
                return@launch
            }

            onMixedPlaybackTakeoverCallback?.invoke()
            flushPendingListeningTime()
            val wasPlayingLocally = controller.isPlaying && castManager?.uiState?.value?.isCasting != true
            val fadeOutMs = transitionSettings.effectiveManualFadeOutMs()
            val fadeInMs = maxOf(transitionSettings.effectiveManualFadeInMs(), effectiveHpSoftStartMs())
            val useManualTransition = wasPlayingLocally &&
                transitionSettings.manualMode != ManualTransitionMode.NONE &&
                (fadeOutMs > 0 || fadeInMs > 0)

            currentQueue = songs.toMutableList()
            castManager?.updateActiveQueueSnapshot(currentQueue.toList())
            val isCastingNow = castManager?.uiState?.value?.isCasting == true
            if (isCastingNow && castManager != null) {
                when (val outcome = castManager.prepareQueueForCast(songs, safeIndex, 0L)) {
                    is CastPrepareOutcome.Ready -> {
                        val prepared = outcome.prepared
                        equalizerProcessor.setFadeGain(1.0f)
                        controller.setMediaItems(prepared.mediaItems, prepared.startIndex, 0L)
                        controller.prepare()
                        controller.play()
                        if (prepared.skippedCount > 0) {
                            _playbackEvents.tryEmit("${prepared.skippedCount} pista(s) incompatible(s) omitida(s) en Cast.")
                        }
                    }
                    is CastPrepareOutcome.NeedsCompatibilityDecision -> {
                        _playbackEvents.tryEmit("La cola contiene formatos incompatibles con Cast. Revisa las opciones de Cast.")
                    }
                    is CastPrepareOutcome.Failed -> {
                        _playbackEvents.tryEmit(outcome.message)
                    }
                }
            } else {
                val mediaItems = songs.map { it.toMediaItem() }
                if (useManualTransition) {
                    manualTransitionJob?.cancel()
                    pendingManualQueueIndex = null
                    val startGain = equalizerProcessor.currentFadeGain().coerceIn(0.02f, 1.0f)
                    if (fadeOutMs > 0 && !isPurePlaybackFallbackActive()) {
                        equalizerProcessor.rampFadeGain(
                            targetGain = 0.0f,
                            durationMs = fadeOutMs,
                            curve = transitionSettings.manualCurve,
                            fromImmediateGain = startGain
                        )
                        delay((fadeOutMs * startGain).roundToLong().coerceIn(24L, fadeOutMs.toLong()))
                    }
                    suppressAutoFadeResetUntilMs = System.currentTimeMillis() + 650L
                    equalizerProcessor.setFadeGain(0.02f)
                    controller.setMediaItems(mediaItems, safeIndex, 0L)
                    controller.prepare()
                    controller.play()
                    if (fadeInMs > 0 && !isPurePlaybackFallbackActive()) {
                        equalizerProcessor.rampFadeGain(
                            targetGain = 1.0f,
                            durationMs = fadeInMs,
                            curve = transitionSettings.manualCurve,
                            fromImmediateGain = 0.02f
                        )
                    } else {
                        equalizerProcessor.setFadeGain(1.0f)
                    }
                } else {
                    equalizerProcessor.setFadeGain(1.0f)
                    controller.setMediaItems(mediaItems, safeIndex, 0L)
                    controller.prepare()
                    controller.play()
                }
            }
            resetPlayTracking(target.id)
            equalizerProcessor.setTrackGenre(target.genre)
            syncReplayGainForSong(target)
            syncFromPlayer(controller)
            persistSessionSnapshot()
            refreshWidgets(force = true)
            onTrackChangedCallback?.invoke(target)
        }
    }

    fun playNextInQueue(song: Song) {
        val controller = activePlayer ?: return
        if (currentQueue.isEmpty()) {
            playQueue(listOf(song), 0)
            return
        }
        val insertIndex = (controller.currentMediaItemIndex + 1).coerceIn(0, currentQueue.size)
        if (castManager?.uiState?.value?.isCasting == true) {
            scope.launch {
                val castItem = castManager.prepareSingleItemForActiveCast(song)
                if (castItem == null) {
                    _playbackEvents.tryEmit("Formato no compatible para añadir a la cola de Cast: '${song.title}'.")
                    return@launch
                }
                currentQueue.add(insertIndex, song)
                castManager.updateActiveQueueSnapshot(currentQueue.toList())
                controller.addMediaItem(insertIndex, castItem)
                syncFromPlayer(controller)
                persistSessionSnapshot()
            }
            return
        }
        currentQueue.add(insertIndex, song)
        castManager?.updateActiveQueueSnapshot(currentQueue.toList())
        controller.addMediaItem(insertIndex, song.toMediaItem())
        syncFromPlayer(controller)
        persistSessionSnapshot()
    }

    fun addToQueue(song: Song) {
        val controller = activePlayer ?: return
        if (currentQueue.isEmpty()) {
            playQueue(listOf(song), 0)
            return
        }
        if (castManager?.uiState?.value?.isCasting == true) {
            scope.launch {
                val castItem = castManager.prepareSingleItemForActiveCast(song)
                if (castItem == null) {
                    _playbackEvents.tryEmit("Formato no compatible para añadir a la cola de Cast: '${song.title}'.")
                    return@launch
                }
                currentQueue.add(song)
                castManager.updateActiveQueueSnapshot(currentQueue.toList())
                controller.addMediaItem(castItem)
                syncFromPlayer(controller)
                persistSessionSnapshot()
            }
            return
        }
        currentQueue.add(song)
        castManager?.updateActiveQueueSnapshot(currentQueue.toList())
        controller.addMediaItem(song.toMediaItem())
        syncFromPlayer(controller)
        persistSessionSnapshot()
    }

    fun removeFromQueue(index: Int) {
        val controller = activePlayer ?: return
        if (index !in currentQueue.indices) return
        currentQueue.removeAt(index)
        castManager?.updateActiveQueueSnapshot(currentQueue.toList())
        controller.removeMediaItem(index)
        syncFromPlayer(controller)
        persistSessionSnapshot()
    }

    /**
     * Retira de la cola activa todas las pistas cuya URI pertenezca a [uris] (por ocultar o eliminar),
     * sin alterar los nodos DSP ni el motor de ecualización.
     */
    fun removeSongsByUris(uris: Set<String>) {
        if (uris.isEmpty()) return
        val controller = activePlayer
        val indicesToRemove = currentQueue.indices.filter { currentQueue[it].uri in uris }
        if (indicesToRemove.isEmpty()) return

        val removingCurrent = activeTrackingSongId != null &&
            currentQueue.any { it.id == activeTrackingSongId && it.uri in uris }
        if (removingCurrent) {
            flushPendingListeningTime()
            resetPlayTracking(null)
        }

        for (idx in indicesToRemove.asReversed()) {
            currentQueue.removeAt(idx)
            controller?.removeMediaItem(idx)
        }
        castManager?.updateActiveQueueSnapshot(currentQueue.toList())

        if (currentQueue.isEmpty()) {
            if (controller != null) {
                controller.clearMediaItems()
                syncFromPlayer(controller)
            } else {
                _playbackPositionMs.value = 0L
                _uiState.update {
                    it.copy(
                        currentSong = null,
                        queue = emptyList(),
                        currentIndex = 0,
                        isPlaying = false,
                        durationMs = 0L
                    )
                }
            }
            scope.launch { settingsRepository.clearPlaybackSession() }
        } else if (controller != null) {
            syncFromPlayer(controller)
            persistSessionSnapshot()
        } else {
            _uiState.update { state ->
                val nextIdx = state.currentIndex.coerceIn(0, currentQueue.lastIndex)
                state.copy(
                    queue = currentQueue.toList(),
                    currentIndex = nextIdx,
                    currentSong = currentQueue.getOrNull(nextIdx)
                )
            }
        }
    }

    fun removeSongsByIds(ids: Set<Long>) {
        if (ids.isEmpty()) return
        val matchingUris = currentQueue.filter { it.id in ids }.map { it.uri }.toSet()
        removeSongsByUris(matchingUris)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val controller = activePlayer ?: return
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices) return
        if (fromIndex == toIndex) return
        val item = currentQueue.removeAt(fromIndex)
        currentQueue.add(toIndex, item)
        castManager?.updateActiveQueueSnapshot(currentQueue.toList())
        controller.moveMediaItem(fromIndex, toIndex)
        syncFromPlayer(controller)
        persistSessionSnapshot()
    }

    fun jumpToQueueIndex(index: Int, forceAttemptMarked: Boolean = false) {
        val target = currentQueue.getOrNull(index) ?: return
        if (!target.isPlayable && !forceAttemptMarked) {
            val reason = target.unsupportedReason ?: "Códec o contenedor marcado (${target.codecName.ifBlank { target.format }})"
            _playabilityPromptRequests.tryEmit(
                PlayabilityAttemptPrompt(
                    queue = currentQueue.toList(),
                    targetIndex = index,
                    song = target,
                    reason = reason
                )
            )
            return
        }
        val controller = activePlayer ?: return
        if (controller.isPlaying && tryDispatchManualRealCrossfade(index)) {
            return
        }
        pendingManualQueueIndex = index
        performManualFadeSwitch(
            player = controller,
            immediateAction = { p -> p.seekToDefaultPosition(index) },
            postSwitchResumePlay = true
        )
    }

    fun clearQueue() {
        val controller = activePlayer ?: return
        manualTransitionJob?.cancel()
        pendingManualQueueIndex = null
        flushPendingListeningTime()
        resetPlayTracking(null)
        currentQueue.clear()
        castManager?.updateActiveQueueSnapshot(emptyList())
        controller.clearMediaItems()
        syncFromPlayer(controller)
        scope.launch { settingsRepository.clearPlaybackSession() }
    }

    fun togglePlayPause() {
        val controller = activePlayer ?: return
        if (controller.isPlaying) controller.pause() else controller.play()
    }

    fun play() {
        activePlayer?.play()
    }

    fun pause() {
        activePlayer?.pause()
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        _playbackPositionMs.value = safePos
        val player = activePlayer
        player?.seekTo(safePos)
        if (player?.isPlaying == true) {
            hearingProtectionManager?.onPlaybackStartedOrSeeked(reason = "seek")
        }
        persistSessionSnapshot()
    }

    fun next() {
        val controller = activePlayer ?: return
        if (!controller.hasNextMediaItem() && pendingManualQueueIndex == null) return
        val baseIdx = pendingManualQueueIndex ?: controller.currentMediaItemIndex
        val nextIdx = (baseIdx + 1).let { cand ->
            when {
                cand < currentQueue.size -> cand
                controller.repeatMode == Player.REPEAT_MODE_ALL && currentQueue.isNotEmpty() -> 0
                else -> controller.nextMediaItemIndex
            }
        }
        if (nextIdx !in currentQueue.indices && !controller.hasNextMediaItem()) return

        if (controller.isPlaying && manualTransitionJob?.isActive == true && pendingManualQueueIndex != null && nextIdx in currentQueue.indices) {
            pendingManualQueueIndex = nextIdx
            return
        }

        if (controller.isPlaying && nextIdx in currentQueue.indices && tryDispatchManualRealCrossfade(nextIdx)) {
            return
        }
        pendingManualQueueIndex = if (nextIdx in currentQueue.indices) nextIdx else null
        performManualFadeSwitch(
            player = controller,
            immediateAction = { p ->
                if (nextIdx in currentQueue.indices && p.currentMediaItemIndex != nextIdx) {
                    p.seekToDefaultPosition(nextIdx)
                } else if (p.hasNextMediaItem()) {
                    p.seekToNextMediaItem()
                }
            }
        )
    }

    fun previous() {
        val controller = activePlayer ?: return
        if (controller.currentPosition > 3000L && manualTransitionJob?.isActive != true) {
            controller.seekTo(0L)
            return
        }
        val baseIdx = pendingManualQueueIndex ?: controller.currentMediaItemIndex
        val prevIdx = (baseIdx - 1).let { cand ->
            when {
                cand >= 0 -> cand
                controller.repeatMode == Player.REPEAT_MODE_ALL && currentQueue.isNotEmpty() -> currentQueue.lastIndex
                else -> controller.previousMediaItemIndex
            }
        }
        if (prevIdx !in currentQueue.indices && !controller.hasPreviousMediaItem()) {
            controller.seekTo(0L)
            return
        }

        if (controller.isPlaying && manualTransitionJob?.isActive == true && pendingManualQueueIndex != null && prevIdx in currentQueue.indices) {
            pendingManualQueueIndex = prevIdx
            return
        }

        if (controller.isPlaying && prevIdx in currentQueue.indices && tryDispatchManualRealCrossfade(prevIdx)) {
            return
        }
        pendingManualQueueIndex = if (prevIdx in currentQueue.indices) prevIdx else null
        performManualFadeSwitch(
            player = controller,
            immediateAction = { p ->
                if (prevIdx in currentQueue.indices && p.currentMediaItemIndex != prevIdx) {
                    p.seekToDefaultPosition(prevIdx)
                } else if (p.hasPreviousMediaItem()) {
                    p.seekToPreviousMediaItem()
                } else {
                    p.seekTo(0L)
                }
            }
        )
    }

    private fun tryDispatchManualRealCrossfade(targetIndex: Int): Boolean {
        val cfg = transitionSettings
        if (cfg.naturalMode != NaturalTransitionMode.REAL_CROSSFADE || !cfg.realCrossfadeOnManualSkip) {
            return false
        }
        if (castManager?.uiState?.value?.isCasting == true || isPurePlaybackFallbackActive()) {
            return false
        }
        val mc = mediaController ?: return false
        val args = Bundle().apply {
            putInt(PlaybackService.EXTRA_TARGET_INDEX, targetIndex)
            putInt(PlaybackService.EXTRA_CROSSFADE_DURATION_MS, cfg.realCrossfadeSeconds.coerceIn(1, 12) * 1000)
        }
        mc.sendCustomCommand(
            SessionCommand(PlaybackService.CUSTOM_ACTION_REAL_CROSSFADE_TO_INDEX, Bundle.EMPTY),
            args
        )
        return true
    }

    fun setShuffle(enabled: Boolean) {
        activePlayer?.shuffleModeEnabled = enabled
    }

    fun toggleShuffle() {
        val controller = activePlayer ?: return
        controller.shuffleModeEnabled = !controller.shuffleModeEnabled
    }

    fun setRepeatMode(mode: RepeatMode) {
        val controller = activePlayer ?: return
        controller.repeatMode = when (mode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    fun cycleRepeatMode() {
        val next = when (_uiState.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        setRepeatMode(next)
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingMs = null, sleepAfterCurrentTrack = false) }
            return
        }
        val totalMs = minutes * 60_000L
        _uiState.update { it.copy(sleepTimerRemainingMs = totalMs, sleepAfterCurrentTrack = false) }
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L) {
                delay(1000L)
                remaining -= 1000L
                _uiState.update { it.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L)) }
            }
            mediaController?.pause()
            _uiState.update { it.copy(sleepTimerRemainingMs = null) }
        }
    }

    fun setSleepAfterCurrentTrack(enabled: Boolean) {
        sleepTimerJob?.cancel()
        _uiState.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepAfterCurrentTrack = enabled
            )
        }
    }

    fun updateSongInQueue(updated: Song) {
        var changed = false
        for (i in currentQueue.indices) {
            if (currentQueue[i].id == updated.id) {
                currentQueue[i] = updated
                changed = true
            }
        }
        if (changed) {
            _uiState.update { state ->
                state.copy(
                    queue = currentQueue.toList(),
                    currentSong = if (state.currentSong?.id == updated.id) updated else state.currentSong
                )
            }
            refreshWidgets(force = true)
            if (_uiState.value.currentSong?.id == updated.id) {
                equalizerProcessor.setTrackGenre(updated.genre)
            }
        }
    }

    suspend fun refreshQueuePlayabilityFromLibrary() {
        val uris = currentQueue.map { it.uri }.distinct()
        if (uris.isEmpty()) return
        val refreshedByUri = libraryRepository.findSongsByUrisSnapshot(uris)
        if (refreshedByUri.isEmpty()) return
        var changed = false
        for (i in currentQueue.indices) {
            val latest = refreshedByUri[currentQueue[i].uri] ?: continue
            if (latest != currentQueue[i]) {
                currentQueue[i] = latest
                changed = true
            }
        }
        if (changed) {
            castManager?.updateActiveQueueSnapshot(currentQueue.toList())
            _uiState.update { state ->
                val curIdx = state.currentIndex
                val updatedCur = currentQueue.getOrNull(curIdx) ?: state.currentSong?.let { refreshedByUri[it.uri] ?: it }
                state.copy(
                    queue = currentQueue.toList(),
                    currentSong = updatedCur
                )
            }
            refreshWidgets(force = true)
        }
    }

    fun getDiagnosticsReport(): AudioDiagnosticsReport {
        val state = _uiState.value
        audioDeviceMonitor.refreshDevices(applyProfileOnChange = false)
        return audioDeviceMonitor.buildDiagnosticsReport(
            song = state.currentSong,
            sinkSampleRateHz = state.outputSampleRateHz,
            eqDiagnostics = equalizerProcessor.liveDiagnostics.value
        )
    }

    private fun syncReplayGainForSong(song: Song?) {
        if (song == null) {
            dspCoordinator.updateTrackReplayGain(ReplayGainMetadata())
            return
        }
        scope.launch {
            val rg = withContext(Dispatchers.IO) {
                AudioHeaderParser.extractReplayGainMetadata(
                    context = context,
                    uri = Uri.parse(song.uri),
                    fileName = song.fileName
                )
            }
            if (_uiState.value.currentSong?.id == song.id || currentQueue.getOrNull(_uiState.value.currentIndex)?.id == song.id) {
                dspCoordinator.updateTrackReplayGain(rg)
            }
        }
    }

    private fun refreshWidgets(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastWidgetUpdatedAtMs < 1500L) return
        lastWidgetUpdatedAtMs = now
        val state = _uiState.value
        val deviceLabel = audioDeviceMonitor.activeDevice.value?.deviceType?.label
        val snapshot = ZephyrWidgetUpdater.fromState(
            song = state.currentSong,
            isPlaying = state.isPlaying,
            shuffleEnabled = state.shuffleEnabled,
            positionMs = _playbackPositionMs.value,
            durationMs = state.durationMs,
            activeDeviceLabel = deviceLabel
        )
        ZephyrWidgetUpdater.updateAllWidgets(context, snapshot)
    }

    private fun mapRepeatMode(mode: Int): RepeatMode = when (mode) {
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    private fun Song.toMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putString(
                ZephyrMediaNotificationProvider.EXTRA_AUDIO_FORMAT_BADGE,
                formatInfo().toDisplayBadge()
            )
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(displayArtist())
            .setAlbumTitle(album)
            .setAlbumArtist(displayArtist(preferAlbumArtist = true))
            .setComposer(composer)
            .setTrackNumber(trackNumber)
            .setDiscNumber(discNumber)
            .setGenre(genre)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metadata)
            .build()
    }
}
