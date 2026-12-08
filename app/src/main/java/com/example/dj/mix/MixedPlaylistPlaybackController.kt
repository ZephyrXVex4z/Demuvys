package com.example.dj.mix

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Process
import com.example.audio.HearingProtectionManager
import com.example.audio.MixedPlaylistSessionPlayer
import com.example.audio.PlaybackController
import com.example.audio.PlaybackService
import com.example.data.db.DjDao
import com.example.dj.audio.DeckFxRackUnit
import com.example.dj.audio.DjPcmDecoder
import com.example.dj.audio.DjPitchAndTempoDeckReader
import com.example.dj.audio.DjStereoAudioSource
import com.example.dj.audio.DjStereoBiquad
import com.example.dj.audio.MasterLimiterUnit
import com.example.dj.model.DjEffectSettings
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.MixTransitionType
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.MixTransitionEffect
import com.example.model.MixedPlaybackUiState
import com.example.model.MixedTimelineMarker
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import com.example.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Motor en tiempo real para reproducir Playlists Mixeadas y Mezclas Automáticas:
 * - Reutiliza DjPcmDecoder, DjPitchAndTempoDeckReader, DeckFxRackUnit, DjStereoBiquad,
 *   MasterLimiterUnit y MixOfflineRenderer.computeCurveGains.
 * - Decodifica por ventana deslizante (pista actual + siguiente) para mantener baja la memoria.
 * - Respeta límites de volumen, soft-start y techo digital de HearingProtectionManager.
 * - Se integra en PlaybackService vía MixedPlaylistSessionPlayer para mantener notificación y controles.
 */
class MixedPlaylistPlaybackController(
    private val context: Context,
    private val djDao: DjDao,
    private val hearingProtectionManager: HearingProtectionManager,
    private val playbackController: PlaybackController,
    private val logManager: ZephyrLogManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(MixedPlaybackUiState())
    val uiState: StateFlow<MixedPlaybackUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private data class TimelinePlan(
        val playlistId: Long,
        val playlistName: String,
        val songs: List<Song>,
        val pairs: List<PlaylistTransitionPair>,
        val analyses: Map<String, DjTrackAnalysis>,
        val cueInMs: LongArray,
        val cueOutMs: LongArray,
        val overlapMs: LongArray,
        val trackMixStartMs: LongArray,
        val markers: List<MixedTimelineMarker>,
        val totalMixDurationMs: Long
    )

    private sealed interface EngineCommand {
        data class JumpTo(val trackIndex: Int, val localTrackPosMs: Long, val autoPlay: Boolean = true) : EngineCommand
    }

    private val decodedCache = ConcurrentHashMap<Int, DjStereoAudioSource>()
    private val decodingIndices = ConcurrentHashMap.newKeySet<Int>()
    private val pendingCommand = AtomicReference<EngineCommand?>(null)
    private val isRunning = AtomicBoolean(false)
    private val isPlayingFlag = AtomicBoolean(false)

    @Volatile private var activePlan: TimelinePlan? = null
    @Volatile private var currentTrackIdx: Int = 0
    @Volatile private var currentLocalPosMs: Long = 0L
    private var audioThread: Thread? = null
    private var preloadJob: Job? = null

    private val sessionPlayer: MixedPlaylistSessionPlayer by lazy {
        MixedPlaylistSessionPlayer(
            stateProvider = {
                val st = _uiState.value
                MixedPlaylistSessionPlayer.Snapshot(
                    isActive = st.isActive,
                    isPlaying = st.isPlaying,
                    songs = st.songs,
                    currentIndex = st.currentSongIndex,
                    positionMs = st.trackPositionMs,
                    durationMs = st.trackDurationMs,
                    transitionBadge = if (st.isTransitioning && st.activeTransitionLabel.isNotBlank()) {
                        st.activeTransitionLabel
                    } else {
                        "MIX • ${st.playlistName.ifBlank { "Playlist" }}"
                    }
                )
            },
            onPlayPauseRequested = { play ->
                if (play) resume() else pause()
            },
            onSeekRequested = { index, posMs ->
                val plan = activePlan ?: return@MixedPlaylistSessionPlayer
                val safeIdx = index.coerceIn(0, plan.songs.lastIndex)
                val targetMs = posMs.coerceIn(0L, plan.cueOutMs[safeIdx] - plan.cueInMs[safeIdx]) + plan.cueInMs[safeIdx]
                issueJump(safeIdx, targetMs, autoPlay = isPlayingFlag.get())
            },
            onNextRequested = { skipToNextTrack() },
            onPreviousRequested = { skipToPrevTrack() },
            onStopRequested = { stop(detachSession = true) }
        )
    }

    init {
        playbackController.setOnMixedPlaybackTakeoverCallback {
            stop(detachSession = false)
        }
    }

    suspend fun playPlaylistMix(
        playlist: PlaylistSummary,
        songs: List<Song>,
        transitions: List<PlaylistTransitionPair>,
        startIndex: Int = 0
    ) {
        if (songs.isEmpty()) {
            _events.tryEmit("La playlist '${playlist.name}' está vacía.")
            return
        }
        stopInternal(detachSession = false, joinThread = true)

        val analyses = withContext(Dispatchers.IO) {
            songs.mapNotNull { s ->
                djDao.getTrackAnalysis(s.uri)?.toDomain()?.let { s.uri to it }
            }.toMap()
        }
        val normalizedPairs = normalizePairsForSongs(playlist.id, songs, transitions)
        val plan = buildTimelinePlan(playlist.id, playlist.name, songs, normalizedPairs, analyses)
        activePlan = plan

        val safeStartIdx = startIndex.coerceIn(0, songs.lastIndex)
        currentTrackIdx = safeStartIdx
        currentLocalPosMs = plan.cueInMs[safeStartIdx]

        // Pausar cola estándar sin detener app y tomar MediaSession
        playbackController.pause()
        PlaybackService.mixedSessionBridge?.attachMixedSessionPlayer(sessionPlayer)

        val startMixMs = plan.trackMixStartMs[safeStartIdx]
        _uiState.value = MixedPlaybackUiState(
            isActive = true,
            playlistId = playlist.id,
            playlistName = playlist.name,
            songs = songs,
            transitions = normalizedPairs,
            currentSongIndex = safeStartIdx,
            currentSong = songs[safeStartIdx],
            nextSong = songs.getOrNull(safeStartIdx + 1),
            isPlaying = true,
            trackPositionMs = 0L,
            trackDurationMs = (plan.cueOutMs[safeStartIdx] - plan.cueInMs[safeStartIdx]).coerceAtLeast(1000L),
            mixPositionMs = startMixMs,
            mixTotalDurationMs = plan.totalMixDurationMs,
            markers = plan.markers
        )

        // Decodificar pista inicial antes de arrancar audioThread para entrada instantánea
        decodeTrackIntoCache(plan, safeStartIdx)
        scheduleNextTrackPreload(plan, safeStartIdx)

        if (decodedCache[safeStartIdx] == null) {
            _uiState.update { it.copy(isActive = false, isPlaying = false, errorMessage = "No se pudo decodificar '${songs[safeStartIdx].title}'.") }
            PlaybackService.mixedSessionBridge?.detachMixedSessionPlayer()
            _events.tryEmit("No se pudo iniciar la mezcla para '${songs[safeStartIdx].title}'.")
            return
        }

        isPlayingFlag.set(true)
        isRunning.set(true)
        hearingProtectionManager.onPlaybackStateChanged(isPlaying = true, isCasting = false)
        sessionPlayer.notifyStateUpdated()
        audioThread = thread(start = true, name = "MuZicBitMixedAudio") {
            runMixedPlaybackLoop(plan, safeStartIdx)
        }
    }

    fun pause() {
        if (!_uiState.value.isActive) return
        isPlayingFlag.set(false)
        _uiState.update { it.copy(isPlaying = false) }
        hearingProtectionManager.onPlaybackStateChanged(isPlaying = false, isCasting = false)
        sessionPlayer.notifyStateUpdated()
    }

    fun resume() {
        if (!_uiState.value.isActive || activePlan == null) return
        isPlayingFlag.set(true)
        _uiState.update { it.copy(isPlaying = true) }
        hearingProtectionManager.onPlaybackStateChanged(isPlaying = true, isCasting = false)
        sessionPlayer.notifyStateUpdated()
    }

    fun togglePlayPause() {
        if (_uiState.value.isPlaying) pause() else resume()
    }

    fun skipToNextTrack() {
        val plan = activePlan ?: return
        val next = (currentTrackIdx + 1).coerceAtMost(plan.songs.lastIndex)
        if (next != currentTrackIdx) {
            issueJump(next, plan.cueInMs[next], autoPlay = true)
        }
    }

    fun skipToPrevTrack() {
        val plan = activePlan ?: return
        val elapsedInTrack = (currentLocalPosMs - plan.cueInMs[currentTrackIdx]).coerceAtLeast(0L)
        if (elapsedInTrack > 3500L || currentTrackIdx == 0) {
            issueJump(currentTrackIdx, plan.cueInMs[currentTrackIdx], autoPlay = isPlayingFlag.get())
        } else {
            val prev = (currentTrackIdx - 1).coerceAtLeast(0)
            issueJump(prev, plan.cueInMs[prev], autoPlay = isPlayingFlag.get())
        }
    }

    fun jumpToPairTransition(pairIndex: Int) {
        val plan = activePlan ?: return
        val safePair = pairIndex.coerceIn(0, (plan.songs.lastIndex - 1).coerceAtLeast(0))
        val leadStart = (plan.cueOutMs[safePair] - plan.overlapMs[safePair] - 2_000L)
            .coerceIn(plan.cueInMs[safePair], plan.cueOutMs[safePair] - 500L)
        issueJump(safePair, leadStart, autoPlay = true)
    }

    fun seekToMixPosition(targetMixMs: Long) {
        val plan = activePlan ?: return
        val clampedMix = targetMixMs.coerceIn(0L, plan.totalMixDurationMs.coerceAtLeast(1L))
        var chosenIdx = 0
        for (i in plan.songs.indices) {
            val segStart = plan.trackMixStartMs[i]
            val segPlayable = (plan.cueOutMs[i] - plan.cueInMs[i]).coerceAtLeast(1000L)
            if (clampedMix >= segStart && (i == plan.songs.lastIndex || clampedMix < plan.trackMixStartMs[i + 1])) {
                chosenIdx = i
                break
            }
            if (clampedMix >= segStart + segPlayable) {
                chosenIdx = i
            }
        }
        val offsetInTrack = (clampedMix - plan.trackMixStartMs[chosenIdx]).coerceAtLeast(0L)
        val localTargetMs = (plan.cueInMs[chosenIdx] + offsetInTrack)
            .coerceIn(plan.cueInMs[chosenIdx], plan.cueOutMs[chosenIdx] - 300L)
        issueJump(chosenIdx, localTargetMs, autoPlay = isPlayingFlag.get())
    }

    fun stop(detachSession: Boolean = true) {
        stopInternal(detachSession = detachSession, joinThread = false)
    }

    private fun stopInternal(detachSession: Boolean, joinThread: Boolean) {
        isRunning.set(false)
        isPlayingFlag.set(false)
        preloadJob?.cancel()
        preloadJob = null
        if (joinThread) {
            runCatching { audioThread?.join(1200L) }
            audioThread = null
        }
        clearDecodedCache()
        activePlan = null
        pendingCommand.set(null)
        _uiState.value = MixedPlaybackUiState(isActive = false, isPlaying = false)
        hearingProtectionManager.onPlaybackStateChanged(isPlaying = false, isCasting = false)
        if (detachSession) {
            PlaybackService.mixedSessionBridge?.detachMixedSessionPlayer()
        }
    }

    private fun issueJump(trackIdx: Int, localMs: Long, autoPlay: Boolean) {
        val plan = activePlan ?: return
        val safeIdx = trackIdx.coerceIn(0, plan.songs.lastIndex)
        pendingCommand.set(EngineCommand.JumpTo(safeIdx, localMs, autoPlay))
        scope.launch(Dispatchers.IO) {
            decodeTrackIntoCache(plan, safeIdx)
            scheduleNextTrackPreload(plan, safeIdx)
        }
    }

    private suspend fun decodeTrackIntoCache(plan: TimelinePlan, idx: Int) {
        if (idx !in plan.songs.indices || decodedCache.containsKey(idx)) return
        if (!decodingIndices.add(idx)) return
        try {
            val song = plan.songs[idx]
            val res = DjPcmDecoder.decodeUriToStereoFloat(context, Uri.parse(song.uri), SAMPLE_RATE_HZ)
            res.onSuccess { decoded ->
                decodedCache[idx] = decoded.source
            }.onFailure { err ->
                logManager?.w(LogCategory.AUDIO, "MixedPlay", "Error decodificando '${song.title}': ${err.message}")
            }
        } finally {
            decodingIndices.remove(idx)
        }
    }

    private fun scheduleNextTrackPreload(plan: TimelinePlan, currentIdx: Int) {
        preloadJob?.cancel()
        preloadJob = scope.launch(Dispatchers.IO) {
            val nextIdx = currentIdx + 1
            if (nextIdx in plan.songs.indices) {
                decodeTrackIntoCache(plan, nextIdx)
            }
            evictCacheOutsideWindow(currentIdx)
        }
    }

    private fun evictCacheOutsideWindow(currentIdx: Int) {
        val keys = decodedCache.keys.toList()
        for (k in keys) {
            if (k < currentIdx - 1 || k > currentIdx + 1) {
                decodedCache.remove(k)?.close()
            }
        }
    }

    private fun clearDecodedCache() {
        val values = decodedCache.values.toList()
        decodedCache.clear()
        decodingIndices.clear()
        values.forEach { runCatching { it.close() } }
    }

    private fun runMixedPlaybackLoop(plan: TimelinePlan, initialIndex: Int) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val blockFrames = 1024
        val minBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_FLOAT
        ).coerceAtLeast(blockFrames * 2 * 4 * 2)

        val audioTrack = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE_HZ)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minBytes, blockFrames * 2 * 4 * 4))
                .build()
        } catch (e: Exception) {
            logManager?.e(LogCategory.AUDIO, "MixedPlay", "Fallo creando AudioTrack de mezcla", e)
            stopFromAudioThread("No se pudo abrir AudioTrack de mezcla.")
            return
        }

        var idx = initialIndex
        var sourceA = decodedCache[idx]
        if (sourceA == null) {
            audioTrack.release()
            stopFromAudioThread("Sin pista decodificada para reproducir mezcla.")
            return
        }

        var readerA = DjPitchAndTempoDeckReader(SAMPLE_RATE_HZ)
        var readerB = DjPitchAndTempoDeckReader(SAMPLE_RATE_HZ)
        var cursorFrameA = msToFrames(plan.cueInMs[idx], SAMPLE_RATE_HZ).toDouble()
        var cursorFrameB = 0.0
        readerA.resetAt(cursorFrameA)

        var overlapActive = false
        var sourceB: DjStereoAudioSource? = null
        var overlapTotalFrames = 0L
        var overlapElapsedFrames = 0L
        var activeTempoRatio = 1.0f
        var tempoRelaxTotalFrames = 0
        var tempoRelaxRemainingFrames = 0
        var lastPublishAtMs = 0L

        val transitionFilter = DjStereoBiquad()
        val transitionFx = DeckFxRackUnit(SAMPLE_RATE_HZ)
        val masterLimiter = MasterLimiterUnit(SAMPLE_RATE_HZ)

        val hpSettings = hearingProtectionManager.uiState.value.settings
        val softStartFrames = if (hpSettings.enabled && hpSettings.softStartSeconds > 0) {
            hpSettings.softStartSeconds * SAMPLE_RATE_HZ
        } else 0
        var softStartElapsed = 0

        val blockA = FloatArray(blockFrames * 2)
        val blockB = FloatArray(blockFrames * 2)
        val mixBlock = FloatArray(blockFrames * 2)

        try {
            audioTrack.play()
            while (isRunning.get()) {
                val cmd = pendingCommand.getAndSet(null)
                if (cmd is EngineCommand.JumpTo) {
                    val waitSrc = decodedCache[cmd.trackIndex]
                    if (waitSrc != null) {
                        idx = cmd.trackIndex
                        sourceA = waitSrc
                        cursorFrameA = msToFrames(cmd.localTrackPosMs, SAMPLE_RATE_HZ).toDouble()
                        readerA.resetAt(cursorFrameA)
                        overlapActive = false
                        sourceB = null
                        activeTempoRatio = 1.0f
                        tempoRelaxRemainingFrames = 0
                        transitionFilter.resetState()
                        transitionFx.reset()
                        isPlayingFlag.set(cmd.autoPlay)
                        currentTrackIdx = idx
                        currentLocalPosMs = cmd.localTrackPosMs
                        publishPlaybackProgress(plan, idx, cmd.localTrackPosMs, false, 0f, activeTempoRatio, forceSession = true)
                    } else {
                        pendingCommand.compareAndSet(null, cmd)
                    }
                }

                if (!isPlayingFlag.get()) {
                    Thread.sleep(25L)
                    continue
                }

                val curSrcA = sourceA ?: break
                val localPosMs = framesToMs(cursorFrameA, SAMPLE_RATE_HZ)
                currentTrackIdx = idx
                currentLocalPosMs = localPosMs

                // Detectar inicio de zona de transición hacia la pista siguiente
                val hasNext = idx < plan.songs.lastIndex
                val pair = if (hasNext) plan.pairs[idx] else null
                val ovMs = plan.overlapMs[idx]
                val overlapTriggerMs = (plan.cueOutMs[idx] - ovMs).coerceAtLeast(plan.cueInMs[idx] + 200L)
                if (!overlapActive && hasNext && ovMs > 0L && pair != null && localPosMs >= overlapTriggerMs) {
                    val candB = decodedCache[idx + 1]
                    if (candB != null) {
                        sourceB = candB
                        cursorFrameB = msToFrames(plan.cueInMs[idx + 1], SAMPLE_RATE_HZ).toDouble()
                        readerB.resetAt(cursorFrameB)
                        overlapActive = true
                        overlapTotalFrames = msToFrames(ovMs, SAMPLE_RATE_HZ).coerceAtLeast(blockFrames.toLong())
                        overlapElapsedFrames = 0L
                        transitionFilter.resetState()
                        transitionFx.reset()
                        val bpmA = plan.analyses[plan.songs[idx].uri]?.bpm ?: 120f
                        val bpmB = plan.analyses[plan.songs[idx + 1].uri]?.bpm ?: 120f
                        activeTempoRatio = if (pair.matchBpm && bpmA > 20f && bpmB > 20f) {
                            val ratio = bpmA / bpmB
                            if (ratio in 0.92f..1.08f) ratio else 1.0f
                        } else 1.0f
                        tempoRelaxTotalFrames = 0
                        tempoRelaxRemainingFrames = 0
                    }
                }

                // Renderizar pista saliente A
                cursorFrameA = readerA.renderFrames(
                    source = curSrcA,
                    destInterleaved = blockA,
                    outFrames = blockFrames,
                    tempoRatio = if (!overlapActive && tempoRelaxRemainingFrames > 0) {
                        val frac = tempoRelaxRemainingFrames.toFloat() / tempoRelaxTotalFrames.coerceAtLeast(1)
                        tempoRelaxRemainingFrames = (tempoRelaxRemainingFrames - blockFrames).coerceAtLeast(0)
                        1.0f + (activeTempoRatio - 1.0f) * frac
                    } else 1.0f,
                    keyLock = true,
                    pitchSemitones = 0f,
                    loopEnabled = false,
                    loopStartFrame = 0L,
                    loopEndFrame = 0L
                )

                var transProgress = 0f
                val curSrcB = sourceB
                if (overlapActive && curSrcB != null && pair != null) {
                    cursorFrameB = readerB.renderFrames(
                        source = curSrcB,
                        destInterleaved = blockB,
                        outFrames = blockFrames,
                        tempoRatio = activeTempoRatio,
                        keyLock = true,
                        pitchSemitones = 0f,
                        loopEnabled = false,
                        loopStartFrame = 0L,
                        loopEndFrame = 0L
                    )

                    val midProgress = ((overlapElapsedFrames + blockFrames / 2f) / overlapTotalFrames.toFloat()).coerceIn(0f, 1f)
                    transProgress = midProgress
                    val applyFilter = pair.transitionType == MixTransitionType.FILTER || pair.effectType == MixTransitionEffect.FILTER
                    val applyEcho = pair.transitionType == MixTransitionType.ECHO || pair.effectType == MixTransitionEffect.ECHO
                    val applyReverb = pair.effectType == MixTransitionEffect.REVERB

                    if (applyFilter) {
                        val freq = 85f * (7_500f / 85f).pow(midProgress)
                        transitionFilter.setHighPass(SAMPLE_RATE_HZ, freq, q = 1.35f)
                        for (f in 0 until blockFrames) {
                            val res = transitionFilter.processSample(blockA[f * 2], blockA[f * 2 + 1])
                            blockA[f * 2] = res.first
                            blockA[f * 2 + 1] = res.second
                        }
                    }

                    if (applyEcho || applyReverb) {
                        transitionFx.processBlock(
                            interleaved = blockA,
                            frameCount = blockFrames,
                            fx = DjEffectSettings(
                                echoEnabled = applyEcho,
                                echoWet = (midProgress * (0.32f + 0.48f * pair.effectParam)).coerceIn(0f, 0.85f),
                                echoTimeMs = 310f + pair.effectParam * 180f,
                                echoFeedback = (0.35f + 0.30f * pair.effectParam).coerceIn(0f, 0.75f),
                                reverbEnabled = applyReverb,
                                reverbWet = (midProgress * (0.28f + 0.50f * pair.effectParam)).coerceIn(0f, 0.82f),
                                reverbRoomSize = 0.68f,
                                reverbDamping = 0.45f
                            )
                        )
                    }

                    for (f in 0 until blockFrames) {
                        val p = ((overlapElapsedFrames + f).toFloat() / overlapTotalFrames.toFloat()).coerceIn(0f, 1f)
                        val (gOut, gIn) = MixOfflineRenderer.computeCurveGains(p, pair.transitionCurve, pair.transitionType)
                        mixBlock[f * 2] = (blockA[f * 2] * gOut + blockB[f * 2] * gIn).coerceIn(-1.2f, 1.2f)
                        mixBlock[f * 2 + 1] = (blockA[f * 2 + 1] * gOut + blockB[f * 2 + 1] * gIn).coerceIn(-1.2f, 1.2f)
                    }

                    overlapElapsedFrames += blockFrames
                    if (overlapElapsedFrames >= overlapTotalFrames) {
                        // Promover Deck B -> Deck A preservando estado WSOLA sin salto
                        val tmpReader = readerA
                        readerA = readerB
                        readerB = tmpReader
                        sourceA = curSrcB
                        sourceB = null
                        cursorFrameA = cursorFrameB
                        overlapActive = false
                        idx++
                        currentTrackIdx = idx
                        if (kotlin.math.abs(activeTempoRatio - 1.0f) > 0.005f) {
                            tempoRelaxTotalFrames = SAMPLE_RATE_HZ * 4
                            tempoRelaxRemainingFrames = tempoRelaxTotalFrames
                        }
                        scheduleNextTrackPreload(plan, idx)
                        publishPlaybackProgress(plan, idx, framesToMs(cursorFrameA, SAMPLE_RATE_HZ), false, 0f, activeTempoRatio, forceSession = true)
                    }
                } else {
                    System.arraycopy(blockA, 0, mixBlock, 0, blockFrames * 2)
                    if (localPosMs >= plan.cueOutMs[idx] || cursorFrameA >= curSrcA.frameCount - blockFrames) {
                        if (hasNext) {
                            val candNext = decodedCache[idx + 1]
                            if (candNext != null) {
                                idx++
                                sourceA = candNext
                                cursorFrameA = msToFrames(plan.cueInMs[idx], SAMPLE_RATE_HZ).toDouble()
                                readerA.resetAt(cursorFrameA)
                                currentTrackIdx = idx
                                scheduleNextTrackPreload(plan, idx)
                                publishPlaybackProgress(plan, idx, plan.cueInMs[idx], false, 0f, 1.0f, forceSession = true)
                            } else {
                                break
                            }
                        } else {
                            break
                        }
                    }
                }

                // Limitador master + techo digital y soft-start de Protección Auditiva
                masterLimiter.processBlock(mixBlock, blockFrames, masterGainDb = 0f)
                val hpGain = hearingProtectionManager.digitalGainFactor.value.coerceIn(0.10f, 1.0f)
                for (f in 0 until blockFrames) {
                    val softGain = if (softStartFrames > 0 && softStartElapsed < softStartFrames) {
                        val s = (softStartElapsed.toFloat() / softStartFrames.toFloat()).coerceIn(0f, 1f)
                        softStartElapsed++
                        s
                    } else 1f
                    val totalGain = hpGain * softGain
                    if (totalGain < 0.999f) {
                        mixBlock[f * 2] *= totalGain
                        mixBlock[f * 2 + 1] *= totalGain
                    }
                }

                audioTrack.write(mixBlock, 0, blockFrames * 2, AudioTrack.WRITE_BLOCKING)

                val now = System.currentTimeMillis()
                if (now - lastPublishAtMs >= 65L) {
                    lastPublishAtMs = now
                    publishPlaybackProgress(plan, idx, framesToMs(cursorFrameA, SAMPLE_RATE_HZ), overlapActive, transProgress, activeTempoRatio, forceSession = false)
                }
            }
        } finally {
            runCatching { audioTrack.pause() }
            runCatching { audioTrack.flush() }
            runCatching { audioTrack.release() }
            if (isRunning.getAndSet(false)) {
                scope.launch {
                    stop(detachSession = true)
                }
            }
        }
    }

    private fun stopFromAudioThread(message: String) {
        _events.tryEmit(message)
        scope.launch { stop(detachSession = true) }
    }

    private fun publishPlaybackProgress(
        plan: TimelinePlan,
        trackIndex: Int,
        localPosMs: Long,
        isTransitioning: Boolean,
        transProgress: Float,
        tempoRatio: Float,
        forceSession: Boolean
    ) {
        val cueIn = plan.cueInMs[trackIndex]
        val cueOut = plan.cueOutMs[trackIndex]
        val relPos = (localPosMs - cueIn).coerceIn(0L, (cueOut - cueIn).coerceAtLeast(1000L))
        val trackDur = (cueOut - cueIn).coerceAtLeast(1000L)
        val mixPos = (plan.trackMixStartMs[trackIndex] + relPos).coerceIn(0L, plan.totalMixDurationMs)
        val activePair = if (isTransitioning) plan.pairs.getOrNull(trackIndex) else null

        _uiState.update { cur ->
            cur.copy(
                currentSongIndex = trackIndex,
                currentSong = plan.songs[trackIndex],
                nextSong = plan.songs.getOrNull(trackIndex + 1),
                isPlaying = isPlayingFlag.get(),
                trackPositionMs = relPos,
                trackDurationMs = trackDur,
                mixPositionMs = mixPos,
                isTransitioning = isTransitioning,
                transitionProgress = transProgress,
                activeTransitionType = activePair?.transitionType,
                activeTransitionLabel = if (activePair != null) {
                    val fxSuffix = if (activePair.effectType != MixTransitionEffect.NONE) " + ${activePair.effectType.label}" else ""
                    "${activePair.transitionType.label}$fxSuffix"
                } else "",
                tempoMatchRatio = tempoRatio
            )
        }
        if (forceSession) {
            sessionPlayer.notifyStateUpdated()
        }
    }

    private fun normalizePairsForSongs(
        playlistId: Long,
        songs: List<Song>,
        rawPairs: List<PlaylistTransitionPair>
    ): List<PlaylistTransitionPair> {
        if (songs.size < 2) return emptyList()
        val byIndex = rawPairs.associateBy { it.pairIndex }
        return (0 until songs.lastIndex).map { idx ->
            val from = songs[idx]
            val to = songs[idx + 1]
            val existing = byIndex[idx]
            if (existing != null && existing.fromSongId == from.id && existing.toSongId == to.id) {
                existing
            } else if (existing != null) {
                existing.copy(playlistId = playlistId, pairIndex = idx, fromSongId = from.id, toSongId = to.id)
            } else {
                PlaylistTransitionPair(
                    playlistId = playlistId,
                    pairIndex = idx,
                    fromSongId = from.id,
                    toSongId = to.id
                )
            }
        }
    }

    private fun buildTimelinePlan(
        playlistId: Long,
        playlistName: String,
        songs: List<Song>,
        pairs: List<PlaylistTransitionPair>,
        analyses: Map<String, DjTrackAnalysis>
    ): TimelinePlan {
        val count = songs.size
        val cueIn = LongArray(count)
        val cueOut = LongArray(count)
        val overlap = LongArray(count)
        val mixStart = LongArray(count)
        val markers = ArrayList<MixedTimelineMarker>((count - 1).coerceAtLeast(0))
        var runningMixMs = 0L

        for (i in 0 until count) {
            val song = songs[i]
            val an = analyses[song.uri]
            val dur = (an?.durationMs ?: song.durationMs).coerceAtLeast(4_000L)
            val prevPair = if (i > 0) pairs.getOrNull(i - 1) else null
            val pair = pairs.getOrNull(i)

            val defaultIn = (an?.firstBeatMs ?: 0L).coerceIn(0L, (dur * 0.15f).toLong())
            cueIn[i] = (prevPair?.cueInMs?.takeIf { it > 0L } ?: defaultIn).coerceIn(0L, (dur - 1_200L).coerceAtLeast(0L))
            cueOut[i] = (pair?.cueOutMs?.takeIf { it > cueIn[i] + 1_000L } ?: dur).coerceIn((cueIn[i] + 1_000L).coerceAtMost(dur), dur)

            val playable = (cueOut[i] - cueIn[i]).coerceAtLeast(1_000L)
            mixStart[i] = runningMixMs

            if (i < count - 1 && pair != null) {
                val fromBpm = an?.bpm ?: 120f
                val toBpm = analyses[songs[i + 1].uri]?.bpm ?: 120f
                val ov = pair.resolvedDurationMs(fromBpm, toBpm, playable)
                overlap[i] = ov
                markers += MixedTimelineMarker(
                    pairIndex = i,
                    startMsInMix = (runningMixMs + playable - ov).coerceAtLeast(runningMixMs),
                    durationMs = ov,
                    fromTitle = song.title,
                    toTitle = songs[i + 1].title,
                    transitionType = pair.transitionType
                )
                runningMixMs = (runningMixMs + playable - ov).coerceAtLeast(runningMixMs + 500L)
            } else {
                runningMixMs += playable
            }
        }

        return TimelinePlan(
            playlistId = playlistId,
            playlistName = playlistName,
            songs = songs,
            pairs = pairs,
            analyses = analyses,
            cueInMs = cueIn,
            cueOutMs = cueOut,
            overlapMs = overlap,
            trackMixStartMs = mixStart,
            markers = markers,
            totalMixDurationMs = runningMixMs.coerceAtLeast(1_000L)
        )
    }

    private fun msToFrames(ms: Long, sampleRateHz: Int): Long =
        ((ms.coerceAtLeast(0L) / 1000.0) * sampleRateHz).roundToLong()

    private fun framesToMs(frames: Double, sampleRateHz: Int): Long =
        ((frames.coerceAtLeast(0.0) * 1000.0) / sampleRateHz).roundToLong()

    companion object {
        private const val SAMPLE_RATE_HZ = 48_000
    }
}
