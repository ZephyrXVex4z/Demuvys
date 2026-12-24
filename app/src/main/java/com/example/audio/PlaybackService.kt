package com.example.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import com.example.MainActivity
import com.example.R
import com.example.audio.alac.AlacAudioRenderer
import com.example.audio.alac.AlacMedia3Decoder
import com.example.cast.CastPrepareOutcome
import com.example.cast.CastPreparedQueue
import com.example.cast.ZephyrCastManager
import com.example.data.db.DjDao
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.dj.model.MixTransitionCurve
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.DecoderPreference
import com.example.model.NaturalTransitionMode
import com.example.model.NotificationCustomizationSettings
import com.example.model.OutputEncodingPreference
import com.example.model.Song
import com.example.model.TransitionSettings
import com.example.shortcut.ZephyrShortcutManager
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/**
 * Servicio en segundo plano basado en Media3 MediaLibraryService:
 * - Configura ExoPlayer con cadena completa de AudioProcessors en 32-bit float (sin alteraciones).
 * - Prioriza decodificador nativo (MediaCodec) con modos de extensión estándar de Media3 según preferencia.
 * - Integra CastPlayer de Media3 manteniendo sesión multimedia, notificación y pantalla de bloqueo.
 * - Provee árbol navegable y búsqueda offline para Android Auto.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private val equalizerProcessor: ZephyrEqualizerAudioProcessor by inject()
    private val dspCoordinator: ZephyrDspCoordinator by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val libraryRepository: LibraryRepository by inject()
    private val eqRepository: EqRepository by inject()
    private val djDao: DjDao by inject()
    private val capabilityManager: CapabilityManager by inject()
    private val castManager: ZephyrCastManager by inject()
    private val hearingProtectionManager: HearingProtectionManager by inject()
    private val logManager: ZephyrLogManager by inject()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var localExoPlayer: ExoPlayer? = null
    private var activeLocalEq: ZephyrEqualizerAudioProcessor? = null
    private var activeLocalMirroredBundle: ZephyrDspCoordinator.MirroredDspBundle? = null
    private var secondaryCrossfadePlayer: ExoPlayer? = null
    private var secondaryCrossfadeBundle: ZephyrDspCoordinator.MirroredDspBundle? = null
    private var externalMixedSessionPlayer: Player? = null
    private var crossfadeMonitorJob: Job? = null
    private var activeCrossfadeJob: Job? = null
    private var castPlayer: CastPlayer? = null
    private var castSnapshotJob: Job? = null

    @Volatile
    private var lastKnownCastIndex: Int = 0

    @Volatile
    private var lastKnownCastPositionMs: Long = 0L

    @Volatile
    private var lastKnownCastPlayWhenReady: Boolean = false

    @Volatile
    private var lastKnownCastShuffle: Boolean = false

    @Volatile
    private var lastKnownCastRepeat: Int = Player.REPEAT_MODE_OFF

    @Volatile
    private var currentNotifSettings: NotificationCustomizationSettings = NotificationCustomizationSettings()

    @Volatile
    private var currentTransitionSettings: TransitionSettings = TransitionSettings()

    @Volatile
    private var realCrossfadeCapabilityEnabled: Boolean = false

    @Volatile
    private var currentTrackIsFavorite: Boolean = false

    @Volatile
    private var activeDecoderPref: DecoderPreference = DecoderPreference.AUTO

    @Volatile
    private var activeOutputEncodingPref: OutputEncodingPreference = OutputEncodingPreference.FLOAT_32

    @Volatile
    private var activeAudioSafeMode: Boolean = false

    @Volatile
    private var dspBypassedForRecovery: Boolean = false

    @Volatile
    private var isRealCrossfadeRunning: Boolean = false

    @Volatile
    private var crossfadeTriggeredForItemKey: String = ""

    override fun onCreate() {
        super.onCreate()

        val initialDsp = dspCoordinator.dspSettings.value
        activeDecoderPref = initialDsp.decoderPreference
        activeOutputEncodingPref = initialDsp.outputEncodingPreference
        activeAudioSafeMode = initialDsp.audioSafeModeEnabled
        activeLocalEq = equalizerProcessor
        val player = buildConfiguredExoPlayer(
            decoderPref = activeDecoderPref,
            outputPref = activeOutputEncodingPref,
            usePurePlayback = activeAudioSafeMode || dspBypassedForRecovery
        )
        localExoPlayer = player

        val notificationProvider = ZephyrMediaNotificationProvider(this) {
            currentNotifSettings
        }
        setMediaNotificationProvider(notificationProvider)

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                action = ZephyrShortcutManager.ACTION_OPEN_NOW_PLAYING
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callback = ZephyrLibrarySessionCallback()
        mediaLibrarySession = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(sessionActivityIntent)
            .build()

        initializeCastIntegration()
        registerMixedSessionBridge()

        serviceScope.launch {
            hearingProtectionManager.digitalGainFactor.collect { gain ->
                val clamped = gain.coerceIn(0.10f, 1.0f)
                if (!isRealCrossfadeRunning) {
                    localExoPlayer?.volume = clamped
                } else {
                    localExoPlayer?.volume = clamped * OVERLAP_CEILING_ATTENUATION
                    secondaryCrossfadePlayer?.volume = clamped * OVERLAP_CEILING_ATTENUATION
                }
            }
        }

        serviceScope.launch {
            capabilityManager.capabilitiesFlow.collect { caps ->
                realCrossfadeCapabilityEnabled = caps.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE)
            }
        }

        serviceScope.launch {
            settingsRepository.settingsFlow.collect { userSettings ->
                currentNotifSettings = userSettings.notificationSettings
                currentTransitionSettings = userSettings.transition
                val newPref = userSettings.audioDsp.decoderPreference
                val newOutPref = userSettings.audioDsp.outputEncodingPreference
                val newSafeMode = userSettings.audioDsp.audioSafeModeEnabled
                if (newPref != activeDecoderPref ||
                    newOutPref != activeOutputEncodingPref ||
                    newSafeMode != activeAudioSafeMode
                ) {
                    activeDecoderPref = newPref
                    activeOutputEncodingPref = newOutPref
                    activeAudioSafeMode = newSafeMode
                    if (!newSafeMode) {
                        dspBypassedForRecovery = false
                    }
                    rebuildLocalPlayerPreservingQueue()
                } else {
                    mediaLibrarySession?.player?.let { updateSessionCustomLayout(it) }
                }
            }
        }

        startRealCrossfadeMonitor()
    }

    private fun initializeCastIntegration() {
        castManager.serviceBridge = object : ZephyrCastManager.CastServiceBridge {
            override fun onExternalCastPreparedAndReady(prepared: CastPreparedQueue) {
                val cast = castPlayer ?: return
                if (mediaLibrarySession?.player === cast) {
                    cast.setMediaItems(prepared.mediaItems, prepared.startIndex, prepared.startPositionMs)
                    cast.prepare()
                }
            }

            override fun onDisconnectCastRequested() {
                if (mediaLibrarySession?.player === castPlayer) {
                    transferFromCastToLocal()
                }
            }

            override fun onQueueUpdatedWhileCasting(prepared: CastPreparedQueue) {
                val cast = castPlayer ?: return
                if (mediaLibrarySession?.player === cast) {
                    val curPos = cast.currentPosition.coerceAtLeast(0L)
                    val curIdx = cast.currentMediaItemIndex.coerceIn(0, prepared.mediaItems.lastIndex)
                    val playing = cast.playWhenReady
                    cast.setMediaItems(prepared.mediaItems, curIdx, curPos)
                    cast.prepare()
                    cast.playWhenReady = playing
                }
            }
        }

        castManager.ensureCastSdkInitialized { castContext ->
            if (castContext == null || castPlayer != null) return@ensureCastSdkInitialized
            runCatching {
                val createdCastPlayer = CastPlayer(castContext)
                createdCastPlayer.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        snapshotCastState(createdCastPlayer)
                        refreshFavoriteAndLayout(createdCastPlayer)
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        snapshotCastState(createdCastPlayer)
                        updateSessionCustomLayout(createdCastPlayer)
                    }

                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                        lastKnownCastShuffle = shuffleModeEnabled
                        updateSessionCustomLayout(createdCastPlayer)
                    }

                    override fun onRepeatModeChanged(repeatMode: Int) {
                        lastKnownCastRepeat = repeatMode
                    }
                })
                createdCastPlayer.setSessionAvailabilityListener(object : SessionAvailabilityListener {
                    override fun onCastSessionAvailable() {
                        transferFromLocalToCast()
                    }

                    override fun onCastSessionUnavailable() {
                        transferFromCastToLocal()
                    }
                })
                castPlayer = createdCastPlayer
                if (createdCastPlayer.isCastSessionAvailable) {
                    transferFromLocalToCast()
                }
            }
        }
    }

    private fun snapshotCastState(player: CastPlayer) {
        if (player.mediaItemCount > 0) {
            lastKnownCastIndex = player.currentMediaItemIndex.coerceAtLeast(0)
            lastKnownCastPositionMs = player.currentPosition.coerceAtLeast(0L)
            lastKnownCastPlayWhenReady = player.playWhenReady
            lastKnownCastShuffle = player.shuffleModeEnabled
            lastKnownCastRepeat = player.repeatMode
        }
    }

    private fun startCastPositionSnapshotTicker(player: CastPlayer) {
        castSnapshotJob?.cancel()
        castSnapshotJob = serviceScope.launch {
            while (mediaLibrarySession?.player === player) {
                snapshotCastState(player)
                delay(500L)
            }
        }
    }

    private fun transferFromLocalToCast() {
        val session = mediaLibrarySession ?: return
        val exo = localExoPlayer ?: return
        val cast = castPlayer ?: return
        if (session.player === cast) return

        val savedIdx = exo.currentMediaItemIndex.coerceAtLeast(0)
        val savedPos = exo.currentPosition.coerceAtLeast(0L)
        val savedShuffle = exo.shuffleModeEnabled
        val savedRepeat = exo.repeatMode
        val wasPlaying = exo.playWhenReady

        val activeSongs = castManager.activeQueue.value
        serviceScope.launch {
            val queueToCast = if (activeSongs.isNotEmpty()) {
                activeSongs
            } else {
                // Reconstruir desde IDs si el servicio estaba aislado en segundo plano
                (0 until exo.mediaItemCount).mapNotNull { i ->
                    extractSongId(exo.getMediaItemAt(i).mediaId)?.let { libraryRepository.getSongById(it) }
                }
            }

            if (queueToCast.isEmpty()) {
                exo.pause()
                session.player = cast
                updateSessionCustomLayout(cast)
                return@launch
            }

            when (val outcome = castManager.prepareQueueForCast(queueToCast, savedIdx, savedPos)) {
                is CastPrepareOutcome.Ready -> {
                    val prepared = outcome.prepared
                    exo.pause()
                    cast.shuffleModeEnabled = savedShuffle
                    cast.repeatMode = savedRepeat
                    cast.setMediaItems(prepared.mediaItems, prepared.startIndex, prepared.startPositionMs)
                    cast.prepare()
                    cast.playWhenReady = wasPlaying
                    session.player = cast
                    lastKnownCastIndex = prepared.startIndex
                    lastKnownCastPositionMs = prepared.startPositionMs
                    lastKnownCastPlayWhenReady = wasPlaying
                    lastKnownCastShuffle = savedShuffle
                    lastKnownCastRepeat = savedRepeat
                    startCastPositionSnapshotTicker(cast)
                    hearingProtectionManager.onPlaybackStateChanged(isPlaying = wasPlaying, isCasting = true)
                    refreshFavoriteAndLayout(cast)
                }
                is CastPrepareOutcome.NeedsCompatibilityDecision -> {
                    castManager.disconnect()
                }
                is CastPrepareOutcome.Failed -> {
                    castManager.disconnect()
                }
            }
        }
    }

    private fun transferFromCastToLocal() {
        castSnapshotJob?.cancel()
        val session = mediaLibrarySession ?: return
        val exo = localExoPlayer ?: return
        val cast = castPlayer

        if (cast != null && cast.mediaItemCount > 0) {
            snapshotCastState(cast)
        }

        castManager.localServer.stopSession()
        castManager.transcoder.cleanupCache()

        if (session.player === exo) return

        val targetIdx = lastKnownCastIndex.coerceAtLeast(0)
        val targetPos = lastKnownCastPositionMs.coerceAtLeast(0L)
        val savedShuffle = lastKnownCastShuffle
        val savedRepeat = lastKnownCastRepeat
        val wasPlaying = lastKnownCastPlayWhenReady

        val localSongs = castManager.activeQueue.value
        if (localSongs.isNotEmpty()) {
            val localItems = localSongs.map { it.toAutoPlayableMediaItem() }
            val safeIdx = targetIdx.coerceIn(0, localItems.lastIndex)
            exo.setMediaItems(localItems, safeIdx, targetPos)
        } else if (exo.mediaItemCount > 0) {
            val safeIdx = targetIdx.coerceIn(0, exo.mediaItemCount - 1)
            exo.seekTo(safeIdx, targetPos)
        }
        exo.shuffleModeEnabled = savedShuffle
        exo.repeatMode = savedRepeat
        exo.prepare()
        exo.playWhenReady = wasPlaying

        session.player = exo
        hearingProtectionManager.onPlaybackStateChanged(isPlaying = wasPlaying, isCasting = false)
        refreshFavoriteAndLayout(exo)
    }

    private fun buildConfiguredExoPlayer(
        decoderPref: DecoderPreference,
        outputPref: OutputEncodingPreference = dspCoordinator.dspSettings.value.outputEncodingPreference,
        usePurePlayback: Boolean = activeAudioSafeMode || dspBypassedForRecovery,
        customEqualizer: ZephyrEqualizerAudioProcessor = equalizerProcessor,
        customMirroredChain: ZephyrAudioProcessorChain? = null
    ): ExoPlayer {
        val preferFloatSink = !usePurePlayback && (
            outputPref == OutputEncodingPreference.FLOAT_32 ||
                outputPref == OutputEncodingPreference.AUTO
            )

        val extensionMode = when (decoderPref) {
            DecoderPreference.AUTO -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            DecoderPreference.NATIVE_ONLY -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            DecoderPreference.PREFER_FFMPEG -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }

        val allowIntegratedAlac = decoderPref != DecoderPreference.NATIVE_ONLY

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val builder = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(preferFloatSink)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                if (usePurePlayback) {
                    builder.setAudioProcessors(emptyArray())
                } else {
                    builder.setAudioProcessorChain(
                        customMirroredChain ?: dspCoordinator.buildSafeProcessorChain(
                            equalizerProcessor = customEqualizer,
                            forcePcm16 = outputPref == OutputEncodingPreference.PCM_16
                        )
                    )
                }
                return builder.build()
            }

            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>
            ) {
                super.buildAudioRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    audioSink,
                    eventHandler,
                    eventListener,
                    out
                )
                if (allowIntegratedAlac && !DeviceAudioCodecInspector.hasNativeAlacDecoder()) {
                    out.add(
                        AlacAudioRenderer(
                            eventHandler = eventHandler,
                            eventListener = eventListener,
                            audioSink = audioSink,
                            allowWhenNativeMissing = true
                        )
                    )
                }
            }
        }.setExtensionRendererMode(extensionMode)

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DsdAwareDataSource.Factory(this), extractorsFactory)
            )
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        exoPlayer.volume = hearingProtectionManager.digitalGainFactor.value.coerceIn(0.10f, 1.0f)
        attachPlayerTelemetryListeners(exoPlayer)
        return exoPlayer
    }

    private fun attachPlayerTelemetryListeners(player: ExoPlayer) {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                refreshFavoriteAndLayout(player)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                updateSessionCustomLayout(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                hearingProtectionManager.onPlaybackStateChanged(
                    isPlaying = isPlaying,
                    isCasting = mediaLibrarySession?.player === castPlayer
                )
                updateSessionCustomLayout(player)
            }
        })

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                val lower = decoderName.lowercase()
                val isFfmpeg = lower.contains("ffmpeg") || lower.contains("libav")
                val isIntegratedAlac = decoderName.equals(AlacMedia3Decoder.DECODER_NAME, ignoreCase = true) ||
                    lower.contains("zephyralac")
                val friendlyLabel = when {
                    isIntegratedAlac -> "Decodificador ALAC integrado"
                    isFfmpeg -> "FFmpeg Audio ($decoderName)"
                    lower.contains("raw") || lower.contains("pcm") -> "MediaCodec PCM / Bridge ($decoderName)"
                    else -> "MediaCodec Nativo ($decoderName)"
                }
                dspCoordinator.updateActiveDecoder(friendlyLabel, isFfmpeg)
            }

            override fun onAudioSinkError(
                eventTime: AnalyticsListener.EventTime,
                audioSinkError: Exception
            ) {
                val failingStage = ZephyrDspCoordinator.identifyFailingProcessor(audioSinkError)
                logManager.e(
                    LogCategory.AUDIO,
                    "PlaybackService",
                    "Error de AudioSink en componente [$failingStage]: ${audioSinkError.message}",
                    audioSinkError
                )
            }
        })
    }

    private fun startRealCrossfadeMonitor() {
        crossfadeMonitorJob?.cancel()
        crossfadeMonitorJob = serviceScope.launch {
            while (true) {
                val player = localExoPlayer
                val sessionPlayer = mediaLibrarySession?.player
                val settings = currentTransitionSettings
                val fadeSec = settings.realCrossfadeSeconds.coerceIn(1, 12)
                val isEligible = realCrossfadeCapabilityEnabled &&
                    settings.naturalMode == NaturalTransitionMode.REAL_CROSSFADE &&
                    !activeAudioSafeMode &&
                    !dspBypassedForRecovery &&
                    externalMixedSessionPlayer == null &&
                    sessionPlayer === player &&
                    player != null &&
                    player.isPlaying &&
                    !isRealCrossfadeRunning &&
                    player.repeatMode != Player.REPEAT_MODE_ONE

                if (isEligible && player != null) {
                    val dur = player.duration
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val fadeMs = fadeSec * 1000L
                    val nextIdx = player.nextMediaItemIndex
                    val itemKey = "${player.currentMediaItemIndex}:${player.currentMediaItem?.mediaId.orEmpty()}"
                    if (nextIdx != C.INDEX_UNSET &&
                        dur > fadeMs * 2L + 1500L &&
                        (dur - pos) in 120L..fadeMs &&
                        crossfadeTriggeredForItemKey != itemKey
                    ) {
                        crossfadeTriggeredForItemKey = itemKey
                        launchRealCrossfade(
                            targetIndex = nextIdx,
                            requestedDurationMs = (dur - pos).coerceIn(800L, fadeMs).toInt(),
                            allowFallbackNotice = true
                        )
                    }
                }
                delay(140L)
            }
        }
    }

    private fun launchRealCrossfade(
        targetIndex: Int,
        requestedDurationMs: Int,
        allowFallbackNotice: Boolean
    ) {
        val outgoingExo = localExoPlayer ?: return
        val session = mediaLibrarySession ?: return
        if (isRealCrossfadeRunning || session.player !== outgoingExo || targetIndex !in 0 until outgoingExo.mediaItemCount) {
            return
        }
        val outgoingEq = activeLocalEq ?: equalizerProcessor
        val outgoingBundle = activeLocalMirroredBundle
        val targetItem = outgoingExo.getMediaItemAt(targetIndex)
        val targetUri = targetItem.localConfiguration?.uri?.toString().orEmpty()
        val fadeMs = requestedDurationMs.coerceIn(500, 12_000)

        activeCrossfadeJob?.cancel()
        isRealCrossfadeRunning = true
        activeCrossfadeJob = serviceScope.launch {
            var incomingExo: ExoPlayer? = null
            var incomingBundle: ZephyrDspCoordinator.MirroredDspBundle? = null
            var incomingFailed = false
            try {
                val introSkipMs = if (currentTransitionSettings.realCrossfadeSkipIntroSilence && targetUri.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        val analysis = djDao.getTrackAnalysis(targetUri)
                        val firstBeat = analysis?.firstBeatMs ?: 0L
                        if (firstBeat in 180L..8000L) firstBeat else 0L
                    }
                } else {
                    0L
                }

                val incomingEq = ZephyrEqualizerAudioProcessor().apply {
                    updateEqState(eqRepository.eqState.value)
                    setTrackGenre(targetItem.mediaMetadata.genre?.toString())
                    setAdaptiveCapabilityEnabled(capabilityManager.getCurrentSnapshot().isEnabled(CapabilityIds.EQ_ADAPTIVE))
                    setDirectFadeGain(0.0f)
                }
                val forcePcm16 = activeOutputEncodingPref == OutputEncodingPreference.PCM_16
                incomingBundle = dspCoordinator.createMirroredProcessorChain(incomingEq, forcePcm16)

                incomingExo = buildConfiguredExoPlayer(
                    decoderPref = activeDecoderPref,
                    outputPref = activeOutputEncodingPref,
                    usePurePlayback = activeAudioSafeMode || dspBypassedForRecovery,
                    customEqualizer = incomingEq,
                    customMirroredChain = incomingBundle.chain
                )
                val items = (0 until outgoingExo.mediaItemCount).map { outgoingExo.getMediaItemAt(it) }
                incomingExo.shuffleModeEnabled = outgoingExo.shuffleModeEnabled
                incomingExo.repeatMode = outgoingExo.repeatMode
                incomingExo.addListener(object : Player.Listener {
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        incomingFailed = true
                    }
                })
                incomingExo.setMediaItems(items, targetIndex, introSkipMs)
                incomingExo.prepare()
                incomingExo.playWhenReady = true

                var waitedMs = 0L
                while (waitedMs < 1800L && !incomingFailed && incomingExo.playbackState == Player.STATE_BUFFERING) {
                    delay(40L)
                    waitedMs += 40L
                }
                if (incomingFailed || incomingExo.playbackState == Player.STATE_IDLE || externalMixedSessionPlayer != null || session.player === castPlayer) {
                    throw IllegalStateException("El reproductor entrante no pudo prepararse a tiempo")
                }

                val baseHpGain = hearingProtectionManager.digitalGainFactor.value.coerceIn(0.10f, 1.0f)
                val overlapVol = (baseHpGain * OVERLAP_CEILING_ATTENUATION).coerceIn(0.10f, 1.0f)
                outgoingExo.volume = overlapVol
                incomingExo.volume = overlapVol

                val curve = currentTransitionSettings.manualCurve
                outgoingEq.rampDirectFadeGain(0.0f, fadeMs, curve, fromImmediateGain = outgoingEq.currentFadeGain())
                incomingEq.rampDirectFadeGain(1.0f, fadeMs, curve, fromImmediateGain = 0.0f)

                session.player = incomingExo
                refreshFavoriteAndLayout(incomingExo)
                equalizerProcessor.setActiveDelegate(if (incomingEq === equalizerProcessor) null else incomingEq)
                dspCoordinator.bindActiveDeckEqualizer(incomingEq)

                var elapsed = 0L
                while (elapsed < fadeMs && !incomingFailed && session.player === incomingExo && externalMixedSessionPlayer == null) {
                    delay(80L)
                    elapsed += 80L
                }
                if (incomingFailed) {
                    throw IllegalStateException("Fallo en pista entrante durante crossfade")
                }

                // Promover reproductor entrante como reproductor local principal
                if (session.player === incomingExo) {
                    localExoPlayer = incomingExo
                    activeLocalEq = incomingEq
                    activeLocalMirroredBundle = incomingBundle
                    incomingExo.volume = hearingProtectionManager.digitalGainFactor.value.coerceIn(0.10f, 1.0f)
                    outgoingExo.pause()
                    outgoingExo.release()
                    dspCoordinator.releaseMirroredChain(outgoingBundle)
                } else {
                    incomingExo.release()
                    dspCoordinator.releaseMirroredChain(incomingBundle)
                }
            } catch (t: Throwable) {
                logManager.w(
                    LogCategory.AUDIO,
                    "PlaybackService",
                    "Fallback de Crossfade real BETA a transición simple: ${t.message}"
                )
                runCatching { incomingExo?.release() }
                dspCoordinator.releaseMirroredChain(incomingBundle)
                if (session.player !== outgoingExo && externalMixedSessionPlayer == null && session.player !== castPlayer) {
                    session.player = outgoingExo
                }
                equalizerProcessor.setActiveDelegate(if (outgoingEq === equalizerProcessor) null else outgoingEq)
                dspCoordinator.bindActiveDeckEqualizer(outgoingEq)
                outgoingExo.volume = hearingProtectionManager.digitalGainFactor.value.coerceIn(0.10f, 1.0f)
                outgoingEq.rampDirectFadeGain(1.0f, 220, MixTransitionCurve.EQUAL_POWER)
                if (allowFallbackNotice) {
                    val title = targetItem.mediaMetadata.title?.toString().orEmpty().ifBlank { "siguiente pista" }
                    _realCrossfadeFallbackEvents.tryEmit(
                        "Crossfade real no disponible para '$title'; se aplicó fundido simple."
                    )
                }
                if (targetIndex in 0 until outgoingExo.mediaItemCount && outgoingExo.currentMediaItemIndex != targetIndex) {
                    outgoingExo.seekToDefaultPosition(targetIndex)
                    outgoingExo.play()
                }
            } finally {
                isRealCrossfadeRunning = false
            }
        }
    }

    private fun cancelActiveCrossfadeAndRestorePrimary() {
        activeCrossfadeJob?.cancel()
        isRealCrossfadeRunning = false
        secondaryCrossfadePlayer?.let { sec ->
            runCatching { sec.release() }
            secondaryCrossfadePlayer = null
        }
        dspCoordinator.releaseMirroredChain(secondaryCrossfadeBundle)
        secondaryCrossfadeBundle = null
        val curEq = activeLocalEq ?: equalizerProcessor
        curEq.setDirectFadeGain(1.0f)
        localExoPlayer?.volume = hearingProtectionManager.digitalGainFactor.value.coerceIn(0.10f, 1.0f)
    }

    private fun registerMixedSessionBridge() {
        mixedSessionBridge = object : MixedSessionHostBridge {
            override fun attachMixedSessionPlayer(player: Player) {
                val session = mediaLibrarySession ?: return
                if (session.player === castPlayer) return
                cancelActiveCrossfadeAndRestorePrimary()
                localExoPlayer?.pause()
                externalMixedSessionPlayer = player
                session.player = player
                updateSessionCustomLayout(player)
                hearingProtectionManager.onPlaybackStateChanged(isPlaying = player.isPlaying, isCasting = false)
            }

            override fun detachMixedSessionPlayer() {
                val session = mediaLibrarySession ?: return
                externalMixedSessionPlayer = null
                val exo = localExoPlayer ?: return
                if (session.player !== exo && session.player !== castPlayer) {
                    session.player = exo
                    refreshFavoriteAndLayout(exo)
                    hearingProtectionManager.onPlaybackStateChanged(isPlaying = exo.isPlaying, isCasting = false)
                }
            }
        }
    }

    private fun rebuildLocalPlayerPreservingQueue(
        overrideIndex: Int? = null,
        overridePositionMs: Long? = null,
        forcePlayWhenReady: Boolean? = null
    ) {
        val session = mediaLibrarySession ?: return
        val oldExo = localExoPlayer ?: return
        val wasCasting = session.player === castPlayer
        cancelActiveCrossfadeAndRestorePrimary()

        val count = oldExo.mediaItemCount
        val savedItems = if (count > 0) (0 until count).map { oldExo.getMediaItemAt(it) } else emptyList()
        val savedIndex = if (savedItems.isNotEmpty()) {
            (overrideIndex ?: oldExo.currentMediaItemIndex).coerceIn(0, savedItems.lastIndex)
        } else 0
        val savedPos = (overridePositionMs ?: oldExo.currentPosition).coerceAtLeast(0L)
        val savedShuffle = oldExo.shuffleModeEnabled
        val savedRepeat = oldExo.repeatMode
        val wasPlaying = forcePlayWhenReady ?: (oldExo.playWhenReady && !wasCasting)

        equalizerProcessor.setActiveDelegate(null)
        dspCoordinator.bindActiveDeckEqualizer(null)
        dspCoordinator.releaseMirroredChain(activeLocalMirroredBundle)
        activeLocalMirroredBundle = null
        activeLocalEq = equalizerProcessor

        val newExo = buildConfiguredExoPlayer(
            decoderPref = activeDecoderPref,
            outputPref = activeOutputEncodingPref,
            usePurePlayback = activeAudioSafeMode || dspBypassedForRecovery
        )
        newExo.shuffleModeEnabled = savedShuffle
        newExo.repeatMode = savedRepeat
        if (savedItems.isNotEmpty()) {
            newExo.setMediaItems(savedItems, savedIndex, savedPos)
            newExo.prepare()
            newExo.playWhenReady = wasPlaying
        }

        localExoPlayer = newExo
        if (!wasCasting && externalMixedSessionPlayer == null) {
            session.player = newExo
            updateSessionCustomLayout(newExo)
        }
        oldExo.release()
    }

    private fun refreshFavoriteAndLayout(player: Player) {
        val songId = extractSongId(player.currentMediaItem?.mediaId)
        if (songId == null) {
            currentTrackIsFavorite = false
            updateSessionCustomLayout(player)
            return
        }
        serviceScope.launch {
            val song = libraryRepository.getSongById(songId)
            currentTrackIsFavorite = song?.isFavorite ?: false
            updateSessionCustomLayout(player)
        }
    }

    private fun updateSessionCustomLayout(player: Player) {
        val session = mediaLibrarySession ?: return
        val layout = ZephyrMediaNotificationProvider.buildCustomLayout(
            settings = currentNotifSettings,
            isFavorite = currentTrackIsFavorite,
            shuffleEnabled = player.shuffleModeEnabled
        )
        session.setCustomLayout(layout)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mixedSessionBridge = null
        crossfadeMonitorJob?.cancel()
        activeCrossfadeJob?.cancel()
        castSnapshotJob?.cancel()
        castManager.serviceBridge = null
        castManager.localServer.stopSession()
        castManager.transcoder.cleanupCache()
        mediaLibrarySession?.run {
            release()
            mediaLibrarySession = null
        }
        castPlayer?.release()
        castPlayer = null
        secondaryCrossfadePlayer?.release()
        secondaryCrossfadePlayer = null
        dspCoordinator.releaseMirroredChain(secondaryCrossfadeBundle)
        secondaryCrossfadeBundle = null
        localExoPlayer?.release()
        localExoPlayer = null
        dspCoordinator.releaseMirroredChain(activeLocalMirroredBundle)
        activeLocalMirroredBundle = null
        equalizerProcessor.setActiveDelegate(null)
        serviceScope.cancel()
        super.onDestroy()
    }

    private inner class ZephyrLibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val base = super.onConnect(session, controller)
            val cmds = base.availableSessionCommands.buildUpon()
                .add(SessionCommand(ZephyrMediaNotificationProvider.CUSTOM_ACTION_FAVORITE, Bundle.EMPTY))
                .add(SessionCommand(ZephyrMediaNotificationProvider.CUSTOM_ACTION_SHUFFLE, Bundle.EMPTY))
                .add(SessionCommand(CUSTOM_ACTION_AUDIO_BYPASS_RETRY, Bundle.EMPTY))
                .add(SessionCommand(CUSTOM_ACTION_AUDIO_REACTIVATE_DSP, Bundle.EMPTY))
                .add(SessionCommand(CUSTOM_ACTION_REAL_CROSSFADE_TO_INDEX, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(cmds)
                .setAvailablePlayerCommands(base.availablePlayerCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CUSTOM_ACTION_REAL_CROSSFADE_TO_INDEX -> {
                    val targetIdx = args.getInt(EXTRA_TARGET_INDEX, -1)
                    val fadeMs = args.getInt(EXTRA_CROSSFADE_DURATION_MS, currentTransitionSettings.realCrossfadeSeconds * 1000)
                    val eligible = realCrossfadeCapabilityEnabled &&
                        !activeAudioSafeMode &&
                        !dspBypassedForRecovery &&
                        session.player === localExoPlayer &&
                        externalMixedSessionPlayer == null &&
                        targetIdx >= 0
                    if (eligible) {
                        launchRealCrossfade(
                            targetIndex = targetIdx,
                            requestedDurationMs = fadeMs,
                            allowFallbackNotice = true
                        )
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
                }
                CUSTOM_ACTION_AUDIO_BYPASS_RETRY -> {
                    dspBypassedForRecovery = true
                    val idx = if (args.containsKey(EXTRA_RETRY_INDEX)) args.getInt(EXTRA_RETRY_INDEX) else null
                    val pos = if (args.containsKey(EXTRA_RETRY_POSITION_MS)) args.getLong(EXTRA_RETRY_POSITION_MS) else null
                    rebuildLocalPlayerPreservingQueue(
                        overrideIndex = idx,
                        overridePositionMs = pos,
                        forcePlayWhenReady = true
                    )
                    logManager.w(
                        LogCategory.AUDIO,
                        "PlaybackService",
                        "Reintento automático en modo de reproducción pura (procesadores desactivados) para índice=${idx ?: -1}."
                    )
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                CUSTOM_ACTION_AUDIO_REACTIVATE_DSP -> {
                    dspBypassedForRecovery = false
                    activeAudioSafeMode = false
                    rebuildLocalPlayerPreservingQueue()
                    logManager.i(
                        LogCategory.AUDIO,
                        "PlaybackService",
                        "Cadena DSP y ecualizador reactivados tras recuperación."
                    )
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ZephyrMediaNotificationProvider.CUSTOM_ACTION_SHUFFLE -> {
                    session.player.shuffleModeEnabled = !session.player.shuffleModeEnabled
                    updateSessionCustomLayout(session.player)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ZephyrMediaNotificationProvider.CUSTOM_ACTION_FAVORITE -> {
                    val songId = extractSongId(session.player.currentMediaItem?.mediaId)
                    if (songId != null) {
                        val future = SettableFuture.create<SessionResult>()
                        serviceScope.launch {
                            runCatching {
                                val song = libraryRepository.getSongById(songId)
                                if (song != null) {
                                    val updated = libraryRepository.setFavoriteStatus(song.id, !song.isFavorite)
                                    currentTrackIsFavorite = updated?.isFavorite ?: !song.isFavorite
                                    updateSessionCustomLayout(session.player)
                                }
                            }
                            future.set(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        return future
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            val future = SettableFuture.create<List<MediaItem>>()
            serviceScope.launch {
                val resolved = mediaItems.map { item ->
                    if (item.localConfiguration != null) {
                        item
                    } else {
                        val songId = extractSongId(item.mediaId)
                        val song = songId?.let { libraryRepository.getSongById(it) }
                        song?.toAutoPlayableMediaItem() ?: item
                    }
                }
                future.set(resolved)
            }
            return future
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = browsableFolderItem(NODE_ROOT, "MuZicBit", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val songId = extractSongId(mediaId)
            if (songId != null) {
                return suspendToLibraryFuture {
                    val song = libraryRepository.getSongById(songId)
                    if (song != null) {
                        LibraryResult.ofItem(song.toAutoPlayableMediaItem(), null)
                    } else {
                        LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                    }
                }
            }
            val title = when (mediaId) {
                NODE_ROOT -> "MuZicBit"
                NODE_RECENT -> "Recientes"
                NODE_SONGS -> "Canciones"
                NODE_ALBUMS -> "Álbumes"
                NODE_ARTISTS -> "Artistas"
                NODE_PLAYLISTS -> "Playlists"
                NODE_SMART_PLAYLISTS -> "Playlists inteligentes"
                NODE_FAVORITES -> "Favoritos"
                else -> mediaId.substringAfter(':', mediaId)
            }
            return Futures.immediateFuture(
                LibraryResult.ofItem(
                    browsableFolderItem(mediaId, title, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                    null
                )
            )
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            return suspendToLibraryFuture {
                val items: List<MediaItem> = when {
                    parentId == NODE_ROOT -> listOf(
                        browsableFolderItem(NODE_RECENT, "Reproducidas recientemente", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, artworkResId = R.drawable.ic_zephyr_history),
                        browsableFolderItem(NODE_FAVORITES, "Favoritos", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, artworkResId = R.drawable.ic_zephyr_fav_filled),
                        browsableFolderItem(NODE_PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, artworkResId = R.drawable.ic_zephyr_playlist),
                        browsableFolderItem(NODE_SMART_PLAYLISTS, "Playlists inteligentes", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, artworkResId = R.drawable.ic_zephyr_smart),
                        browsableFolderItem(NODE_ALBUMS, "Álbumes", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, artworkResId = R.drawable.ic_zephyr_album),
                        browsableFolderItem(NODE_ARTISTS, "Artistas", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, artworkResId = R.drawable.ic_zephyr_artist),
                        browsableFolderItem(NODE_SONGS, "Todas las canciones", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, artworkResId = R.drawable.ic_zephyr_music)
                    )
                    parentId == NODE_RECENT -> libraryRepository.observeRecentlyPlayed(40).first()
                        .map { it.toAutoPlayableMediaItem() }
                    parentId == NODE_FAVORITES -> libraryRepository.observeFavorites("").first()
                        .map { it.toAutoPlayableMediaItem() }
                    parentId == NODE_SONGS -> libraryRepository.getAllSongsSnapshot()
                        .map { it.toAutoPlayableMediaItem() }
                    parentId == NODE_ALBUMS -> libraryRepository.observeAlbums("").first().map { alb ->
                        browsableFolderItem(
                            "$PREFIX_ALBUM${alb.albumName}",
                            alb.albumName,
                            MediaMetadata.MEDIA_TYPE_ALBUM,
                            subtitle = "${alb.displayArtist()} • ${alb.trackCount} pistas",
                            artworkResId = R.drawable.ic_zephyr_album
                        )
                    }
                    parentId == NODE_ARTISTS -> libraryRepository.observeArtists("").first().map { art ->
                        browsableFolderItem(
                            "$PREFIX_ARTIST${art.artistName}",
                            art.artistName,
                            MediaMetadata.MEDIA_TYPE_ARTIST,
                            subtitle = "${art.albumCount} álbumes • ${art.trackCount} pistas",
                            artworkResId = R.drawable.ic_zephyr_artist
                        )
                    }
                    parentId == NODE_PLAYLISTS -> libraryRepository.observePlaylists().first().map { pl ->
                        browsableFolderItem(
                            "$PREFIX_PLAYLIST${pl.id}",
                            pl.name,
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            subtitle = "${pl.songCount} canciones",
                            artworkResId = R.drawable.ic_zephyr_playlist
                        )
                    }
                    parentId == NODE_SMART_PLAYLISTS -> libraryRepository.observeSmartPlaylists().first().map { sp ->
                        browsableFolderItem(
                            "$PREFIX_SMART${sp.id}",
                            sp.name,
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            subtitle = sp.rulesSummary(),
                            artworkResId = R.drawable.ic_zephyr_smart
                        )
                    }
                    parentId.startsWith(PREFIX_ALBUM) -> {
                        val albumName = parentId.removePrefix(PREFIX_ALBUM)
                        libraryRepository.observeAlbumSongs(albumName).first()
                            .map { it.toAutoPlayableMediaItem() }
                    }
                    parentId.startsWith(PREFIX_ARTIST) -> {
                        val artistName = parentId.removePrefix(PREFIX_ARTIST)
                        libraryRepository.observeArtistSongs(artistName).first()
                            .map { it.toAutoPlayableMediaItem() }
                    }
                    parentId.startsWith(PREFIX_PLAYLIST) -> {
                        val plId = parentId.removePrefix(PREFIX_PLAYLIST).toLongOrNull() ?: -1L
                        libraryRepository.getPlaylistSongsSnapshot(plId)
                            .map { it.toAutoPlayableMediaItem() }
                    }
                    parentId.startsWith(PREFIX_SMART) -> {
                        val spId = parentId.removePrefix(PREFIX_SMART).toLongOrNull() ?: -1L
                        val sp = libraryRepository.observeSmartPlaylists().first().find { it.id == spId }
                        if (sp != null) {
                            libraryRepository.evaluateSmartPlaylistNow(sp).map { it.toAutoPlayableMediaItem() }
                        } else emptyList()
                    }
                    else -> emptyList()
                }

                val safePage = page.coerceAtLeast(0)
                val safeSize = pageSize.coerceAtLeast(1)
                val from = safePage * safeSize
                val paged = if (from >= items.size) emptyList() else items.subList(from, minOf(items.size, from + safeSize))
                LibraryResult.ofItemList(paged, params)
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch {
                val count = runCatching { libraryRepository.searchSongs(query, 80).size }.getOrDefault(0)
                session.notifySearchResultChanged(browser, query, count, params)
                future.set(LibraryResult.ofVoid(params))
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            return suspendToLibraryFuture {
                val results = libraryRepository.searchSongs(query, 80)
                    .map { it.toAutoPlayableMediaItem() }
                val safePage = page.coerceAtLeast(0)
                val safeSize = pageSize.coerceAtLeast(1)
                val from = safePage * safeSize
                val paged = if (from >= results.size) emptyList() else results.subList(from, minOf(results.size, from + safeSize))
                LibraryResult.ofItemList(paged, params)
            }
        }
    }

    private fun <T : Any> suspendToLibraryFuture(
        block: suspend () -> LibraryResult<T>
    ): ListenableFuture<LibraryResult<T>> {
        val future = SettableFuture.create<LibraryResult<T>>()
        serviceScope.launch {
            val res: LibraryResult<T> = try {
                block()
            } catch (_: Throwable) {
                LibraryResult.ofError<T>(LibraryResult.RESULT_ERROR_UNKNOWN)
            }
            future.set(res)
        }
        return future
    }

    private fun browsableFolderItem(
        mediaId: String,
        title: String,
        mediaType: Int,
        subtitle: String? = null,
        artworkResId: Int = R.drawable.ic_zephyr_folder
    ): MediaItem {
        val artworkUri = Uri.parse("android.resource://$packageName/$artworkResId")
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun Song.toAutoPlayableMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putString(
                ZephyrMediaNotificationProvider.EXTRA_AUDIO_FORMAT_BADGE,
                formatInfo().toDisplayBadge()
            )
        }
        val fallbackCoverUri = Uri.parse("android.resource://$packageName/${R.drawable.ic_zephyr_cover_vector}")
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(displayArtist())
            .setAlbumTitle(album)
            .setAlbumArtist(displayArtist(preferAlbumArtist = true))
            .setComposer(composer)
            .setTrackNumber(trackNumber)
            .setDiscNumber(discNumber)
            .setGenre(genre)
            .setArtworkUri(fallbackCoverUri)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun extractSongId(mediaId: String?): Long? {
        if (mediaId.isNullOrBlank()) return null
        return mediaId.removePrefix(PREFIX_SONG).toLongOrNull()
    }

    interface MixedSessionHostBridge {
        fun attachMixedSessionPlayer(player: Player)
        fun detachMixedSessionPlayer()
    }

    companion object {
        const val CUSTOM_ACTION_AUDIO_BYPASS_RETRY = "com.example.action.AUDIO_BYPASS_RETRY"
        const val CUSTOM_ACTION_AUDIO_REACTIVATE_DSP = "com.example.action.AUDIO_REACTIVATE_DSP"
        const val CUSTOM_ACTION_REAL_CROSSFADE_TO_INDEX = "com.example.action.REAL_CROSSFADE_TO_INDEX"
        const val EXTRA_RETRY_INDEX = "retry_index"
        const val EXTRA_RETRY_POSITION_MS = "retry_position_ms"
        const val EXTRA_TARGET_INDEX = "target_index"
        const val EXTRA_CROSSFADE_DURATION_MS = "crossfade_duration_ms"
        private const val OVERLAP_CEILING_ATTENUATION = 0.78f

        @Volatile
        internal var mixedSessionBridge: MixedSessionHostBridge? = null

        private val _realCrossfadeFallbackEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val realCrossfadeFallbackEvents: SharedFlow<String> = _realCrossfadeFallbackEvents.asSharedFlow()

        private const val NODE_ROOT = "zephyr_root"
        private const val NODE_RECENT = "zephyr_recent"
        private const val NODE_SONGS = "zephyr_songs"
        private const val NODE_ALBUMS = "zephyr_albums"
        private const val NODE_ARTISTS = "zephyr_artists"
        private const val NODE_PLAYLISTS = "zephyr_playlists"
        private const val NODE_SMART_PLAYLISTS = "zephyr_smart_playlists"
        private const val NODE_FAVORITES = "zephyr_favorites"

        private const val PREFIX_ALBUM = "album:"
        private const val PREFIX_ARTIST = "artist:"
        private const val PREFIX_PLAYLIST = "playlist:"
        private const val PREFIX_SMART = "smart:"
        private const val PREFIX_SONG = "song:"
    }
}
