package com.example.dj.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Process
import com.example.data.db.DjDao
import com.example.data.db.DjTrackAnalysisEntity
import com.example.dj.model.CrossfaderCurve
import com.example.dj.model.DeckId
import com.example.dj.model.DeckUiState
import com.example.dj.model.DjBufferPreset
import com.example.dj.model.DjBufferProfile
import com.example.dj.model.DjEffectSettings
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjMixerState
import com.example.dj.model.DjRecordingState
import com.example.dj.model.DjTempoRange
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.HotCuePoint
import com.example.dj.model.LoopState
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Motor de audio exclusivo y completamente independiente del reproductor principal de MuZicBit.
 * - Decodifica pistas con MediaExtractor + MediaCodec a PCM float 32-bit
 * - Mezcla dos decks (A y B) en un hilo dedicado de audio de alta prioridad
 * - Reproduce vía AudioTrack en modo de baja latencia (ENCODING_PCM_FLOAT)
 * - No toca ni altera ExoPlayer, PlaybackService ni ZephyrEqualizerAudioProcessor
 */
class DjAudioEngine(
    private val context: Context,
    private val djDao: DjDao,
    private val recorder: DjAudioRecorder,
    private val logManager: ZephyrLogManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _deckA = MutableStateFlow(DeckUiState(DeckId.A))
    val deckA: StateFlow<DeckUiState> = _deckA.asStateFlow()

    private val _deckB = MutableStateFlow(DeckUiState(DeckId.B))
    val deckB: StateFlow<DeckUiState> = _deckB.asStateFlow()

    private val _mixer = MutableStateFlow(
        DjMixerState(flacEncodingSupported = recorder.isFlacSupported())
    )
    val mixer: StateFlow<DjMixerState> = _mixer.asStateFlow()

    val recordingState: StateFlow<DjRecordingState> = recorder.state

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private class DeckAudioRuntime(
        val id: DeckId,
        sampleRateHz: Int
    ) {
        @Volatile var source: DjStereoAudioSource? = null
        @Volatile var currentFrame: Double = 0.0
        @Volatile var isPlaying: Boolean = false
        @Volatile var tempoPercent: Float = 0f
        @Volatile var keyLock: Boolean = true
        @Volatile var pitchSemitones: Float = 0f
        @Volatile var gainDb: Float = 0f
        @Volatile var volumeFader: Float = 0.85f
        @Volatile var eqLow: Float = 0f
        @Volatile var eqMid: Float = 0f
        @Volatile var eqHigh: Float = 0f
        @Volatile var killLow: Boolean = false
        @Volatile var killMid: Boolean = false
        @Volatile var killHigh: Boolean = false
        @Volatile var filterSweep: Float = 0f
        @Volatile var effects: DjEffectSettings = DjEffectSettings()
        @Volatile var loopEnabled: Boolean = false
        @Volatile var loopStartFrame: Long = 0L
        @Volatile var loopEndFrame: Long = 0L
        @Volatile var pendingSeekFrame: Double? = null

        val reader = DjPitchAndTempoDeckReader(sampleRateHz)
        val eqUnit = DeckEqAndFilterUnit(sampleRateHz)
        val fxUnit = DeckFxRackUnit(sampleRateHz)
        var turntableDeg: Float = 0f
    }

    @Volatile private var engineSampleRateHz = 48_000
    @Volatile private var runtimeA = DeckAudioRuntime(DeckId.A, 48_000)
    @Volatile private var runtimeB = DeckAudioRuntime(DeckId.B, 48_000)
    @Volatile private var masterLimiter = MasterLimiterUnit(48_000)

    private val mixerRunning = AtomicBoolean(false)
    private var mixerThread: Thread? = null

    private fun deckFlow(id: DeckId): MutableStateFlow<DeckUiState> =
        if (id == DeckId.A) _deckA else _deckB

    private fun runtimeFor(id: DeckId): DeckAudioRuntime =
        if (id == DeckId.A) runtimeA else runtimeB

    fun startEngineIfNeeded() {
        if (mixerRunning.getAndSet(true)) return
        val profile = _mixer.value.bufferProfile
        engineSampleRateHz = profile.sampleRateHz
        mixerThread = thread(start = true, name = "MuZicBitDjMixer") {
            runMixerLoop()
        }
    }

    fun releaseEngine() {
        mixerRunning.set(false)
        runCatching { mixerThread?.join(1500L) }
        mixerThread = null
        runtimeA.source?.close()
        runtimeB.source?.close()
        runtimeA.source = null
        runtimeB.source = null
    }

    suspend fun loadTrackToDeck(deckId: DeckId, song: Song): Result<DjTrackAnalysis> {
        startEngineIfNeeded()
        val flow = deckFlow(deckId)
        flow.update {
            it.copy(
                song = song,
                isLoading = true,
                isPlaying = false,
                errorMessage = null,
                loadMessage = "Decodificando PCM 32-bit..."
            )
        }
        runtimeFor(deckId).isPlaying = false

        val targetRate = engineSampleRateHz
        val decodeRes = DjPcmDecoder.decodeUriToStereoFloat(
            context = context,
            uri = Uri.parse(song.uri),
            targetSampleRateHz = targetRate
        )
        val decoded = decodeRes.getOrElse { err ->
            val msg = err.message ?: "No se pudo decodificar '${song.title}'."
            flow.update {
                it.copy(
                    isLoading = false,
                    loadMessage = null,
                    errorMessage = msg
                )
            }
            _events.tryEmit(msg)
            return Result.failure(err)
        }

        flow.update { it.copy(loadMessage = "Analizando BPM y beatgrid...") }
        val existing = withContext(Dispatchers.IO) {
            djDao.getTrackAnalysis(song.uri)?.toDomain()
        }
        val analysis = if (existing != null && existing.beatGridMs.isNotEmpty() && existing.waveformPeaks.isNotEmpty()) {
            existing
        } else {
            val rawInterleaved = (decoded.source as InMemoryStereoPcmSource).rawInterleaved()
            val computed = withContext(Dispatchers.Default) {
                DjTrackAnalyzer.analyzeInterleavedPcm(
                    songUri = song.uri,
                    interleavedStereo = rawInterleaved,
                    sampleRateHz = decoded.sampleRateHz,
                    durationMsOverride = decoded.durationMs
                )
            }.copy(hotCues = existing?.hotCues ?: emptyList())
            withContext(Dispatchers.IO) {
                djDao.upsertTrackAnalysis(DjTrackAnalysisEntity.fromDomain(computed))
            }
            computed
        }

        val rt = runtimeFor(deckId)
        rt.source?.close()
        rt.source = decoded.source
        rt.currentFrame = msToFrames(analysis.firstBeatMs, decoded.sampleRateHz).toDouble().coerceAtMost(0.0)
        rt.pendingSeekFrame = 0.0
        rt.loopEnabled = false
        rt.loopStartFrame = 0L
        rt.loopEndFrame = 0L
        rt.tempoPercent = 0f
        rt.pitchSemitones = 0f
        rt.eqUnit.reset()
        rt.fxUnit.reset()

        val initialBarBeat = DjTrackAnalyzer.computeBarAndBeat(0L, analysis.bpm, analysis.firstBeatMs)
        flow.update { cur ->
            cur.copy(
                song = song,
                isLoading = false,
                loadMessage = null,
                errorMessage = null,
                isPlaying = false,
                positionMs = 0L,
                durationMs = decoded.durationMs.coerceAtLeast(song.durationMs),
                nativeBpm = analysis.bpm,
                effectiveBpm = analysis.bpm,
                tempoPercent = 0f,
                pitchSemitones = 0f,
                musicalKey = analysis.musicalKey,
                energyScore = analysis.energyScore,
                cuePointMs = analysis.firstBeatMs.coerceIn(0L, decoded.durationMs),
                hotCues = analysis.hotCues,
                loop = LoopState(),
                pendingManualLoopInMs = null,
                waveformPeaks = analysis.waveformPeaks,
                beatGridMs = analysis.beatGridMs,
                firstBeatMs = analysis.firstBeatMs,
                currentBar = initialBarBeat.first,
                currentBeatInBar = initialBarBeat.second,
                resampleNote = decoded.resampleNote
            )
        }
        logManager?.i(LogCategory.AUDIO, "DjEngine", "${deckId.label}: cargado '${song.title}' (${analysis.bpm} BPM, ${analysis.musicalKey})")
        return Result.success(analysis)
    }

    fun setPlaying(deckId: DeckId, playing: Boolean) {
        val st = deckFlow(deckId).value
        if (st.song == null || runtimeFor(deckId).source == null) {
            if (playing) _events.tryEmit("Carga una canción en ${deckId.label} primero.")
            return
        }
        startEngineIfNeeded()
        runtimeFor(deckId).isPlaying = playing
        deckFlow(deckId).update { it.copy(isPlaying = playing) }
    }

    fun togglePlayPause(deckId: DeckId) {
        setPlaying(deckId, !deckFlow(deckId).value.isPlaying)
    }

    fun seekToMs(deckId: DeckId, posMs: Long) {
        val st = deckFlow(deckId).value
        val dur = st.durationMs.coerceAtLeast(1L)
        val clamped = posMs.coerceIn(0L, dur)
        val frame = msToFrames(clamped, engineSampleRateHz).toDouble()
        runtimeFor(deckId).pendingSeekFrame = frame
        val (bar, beat) = DjTrackAnalyzer.computeBarAndBeat(clamped, st.nativeBpm, st.firstBeatMs)
        deckFlow(deckId).update {
            it.copy(positionMs = clamped, currentBar = bar, currentBeatInBar = beat)
        }
    }

    fun nudgePitchBend(deckId: DeckId, deltaMs: Long) {
        val cur = deckFlow(deckId).value
        seekToMs(deckId, cur.positionMs + deltaMs)
    }

    fun cueDeck(deckId: DeckId, setCuePointIfPaused: Boolean = false) {
        val cur = deckFlow(deckId).value
        if (cur.song == null) return
        if (setCuePointIfPaused && !cur.isPlaying) {
            deckFlow(deckId).update { it.copy(cuePointMs = cur.positionMs) }
            _events.tryEmit("${deckId.label}: punto CUE fijado en ${formatTimeMs(cur.positionMs)}")
        } else {
            setPlaying(deckId, false)
            seekToMs(deckId, cur.cuePointMs)
        }
    }

    fun setCuePointAtCurrent(deckId: DeckId) {
        val cur = deckFlow(deckId).value
        if (cur.song == null) return
        deckFlow(deckId).update { it.copy(cuePointMs = cur.positionMs) }
        _events.tryEmit("${deckId.label}: punto CUE guardado en ${formatTimeMs(cur.positionMs)}")
    }

    fun setTempoRange(deckId: DeckId, range: DjTempoRange) {
        val cur = deckFlow(deckId).value
        val clampedTempo = cur.tempoPercent.coerceIn(-range.maxFraction, range.maxFraction)
        runtimeFor(deckId).tempoPercent = clampedTempo
        deckFlow(deckId).update {
            it.copy(
                tempoRange = range,
                tempoPercent = clampedTempo,
                effectiveBpm = it.nativeBpm * (1f + clampedTempo)
            )
        }
    }

    fun setTempoPercent(deckId: DeckId, tempoFraction: Float) {
        val cur = deckFlow(deckId).value
        val maxF = cur.tempoRange.maxFraction
        val clamped = tempoFraction.coerceIn(-maxF, maxF)
        runtimeFor(deckId).tempoPercent = clamped
        deckFlow(deckId).update {
            it.copy(
                tempoPercent = clamped,
                effectiveBpm = it.nativeBpm * (1f + clamped)
            )
        }
    }

    fun setKeyLock(deckId: DeckId, enabled: Boolean) {
        runtimeFor(deckId).keyLock = enabled
        deckFlow(deckId).update { it.copy(keyLockEnabled = enabled) }
    }

    fun setPitchSemitones(deckId: DeckId, semitones: Float) {
        val clamped = semitones.coerceIn(-6f, 6f)
        runtimeFor(deckId).pitchSemitones = clamped
        deckFlow(deckId).update { it.copy(pitchSemitones = clamped) }
    }

    /**
     * SYNC: ajusta el tempo del deck destino al BPM efectivo del otro deck y alinea fase del beat más cercano.
     */
    fun syncDeck(targetDeck: DeckId) {
        val sourceDeck = targetDeck.other()
        val srcState = deckFlow(sourceDeck).value
        val dstState = deckFlow(targetDeck).value
        if (srcState.song == null || dstState.song == null) {
            _events.tryEmit("Se necesitan canciones cargadas en Deck A y Deck B para SYNC.")
            return
        }
        val targetBpm = srcState.effectiveBpm.coerceIn(50f, 220f)
        val requiredTempo = ((targetBpm / dstState.nativeBpm.coerceAtLeast(40f)) - 1f)
            .coerceIn(-DjTempoRange.PERCENT_16.maxFraction, DjTempoRange.PERCENT_16.maxFraction)
        val rangeNeeded = if (abs(requiredTempo) > DjTempoRange.PERCENT_8.maxFraction) {
            DjTempoRange.PERCENT_16
        } else {
            dstState.tempoRange
        }

        // Alinear fase de beat respecto al otro deck
        val errSrc = DjTrackAnalyzer.nearestBeatErrorMs(srcState.positionMs, srcState.nativeBpm, srcState.firstBeatMs)
        val errDst = DjTrackAnalyzer.nearestBeatErrorMs(dstState.positionMs, dstState.nativeBpm, dstState.firstBeatMs)
        val scale = dstState.nativeBpm / srcState.nativeBpm.coerceAtLeast(40f)
        val phaseShiftMs = (errSrc * scale - errDst).roundToInt().toLong()
        val alignedPosMs = (dstState.positionMs + phaseShiftMs).coerceIn(0L, dstState.durationMs.coerceAtLeast(1L))

        val rt = runtimeFor(targetDeck)
        rt.tempoPercent = requiredTempo
        rt.pendingSeekFrame = msToFrames(alignedPosMs, engineSampleRateHz).toDouble()

        deckFlow(targetDeck).update {
            it.copy(
                tempoRange = rangeNeeded,
                tempoPercent = requiredTempo,
                effectiveBpm = it.nativeBpm * (1f + requiredTempo),
                positionMs = alignedPosMs
            )
        }
        _mixer.update { it.copy(syncMaster = sourceDeck) }
        _events.tryEmit(
            "${targetDeck.label} sincronizado con ${sourceDeck.label} (${String.format(java.util.Locale.US, "%.1f", targetBpm)} BPM)"
        )
    }

    fun setGainDb(deckId: DeckId, gainDb: Float) {
        val clamped = gainDb.coerceIn(-12f, 12f)
        runtimeFor(deckId).gainDb = clamped
        deckFlow(deckId).update { it.copy(gainDb = clamped) }
    }

    fun setVolumeFader(deckId: DeckId, value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        runtimeFor(deckId).volumeFader = clamped
        deckFlow(deckId).update { it.copy(volumeFader = clamped) }
    }

    fun setEq(deckId: DeckId, low: Float? = null, mid: Float? = null, high: Float? = null) {
        val rt = runtimeFor(deckId)
        deckFlow(deckId).update { cur ->
            val l = (low ?: cur.eqLow).coerceIn(-1f, 1f)
            val m = (mid ?: cur.eqMid).coerceIn(-1f, 1f)
            val h = (high ?: cur.eqHigh).coerceIn(-1f, 1f)
            rt.eqLow = l; rt.eqMid = m; rt.eqHigh = h
            cur.copy(eqLow = l, eqMid = m, eqHigh = h)
        }
    }

    fun toggleKill(deckId: DeckId, band: String) {
        val rt = runtimeFor(deckId)
        deckFlow(deckId).update { cur ->
            when (band.lowercase()) {
                "low" -> {
                    val v = !cur.killLow; rt.killLow = v; cur.copy(killLow = v)
                }
                "mid" -> {
                    val v = !cur.killMid; rt.killMid = v; cur.copy(killMid = v)
                }
                "high" -> {
                    val v = !cur.killHigh; rt.killHigh = v; cur.copy(killHigh = v)
                }
                else -> cur
            }
        }
    }

    fun setFilterSweep(deckId: DeckId, sweep: Float) {
        val clamped = sweep.coerceIn(-1f, 1f)
        runtimeFor(deckId).filterSweep = clamped
        deckFlow(deckId).update { it.copy(filterSweep = clamped) }
    }

    fun updateEffects(deckId: DeckId, transform: (DjEffectSettings) -> DjEffectSettings) {
        val rt = runtimeFor(deckId)
        deckFlow(deckId).update { cur ->
            val next = transform(cur.effects)
            rt.effects = next
            cur.copy(effects = next)
        }
    }

    fun triggerOrSetHotCue(deckId: DeckId, index: Int) {
        val idx = index.coerceIn(0, 7)
        val cur = deckFlow(deckId).value
        val song = cur.song ?: return
        val existing = cur.hotCues.find { it.index == idx }
        if (existing != null) {
            seekToMs(deckId, existing.positionMs)
            if (!cur.isPlaying) setPlaying(deckId, true)
        } else {
            val newCue = HotCuePoint(index = idx, positionMs = cur.positionMs)
            val updatedList = (cur.hotCues + newCue).distinctBy { it.index }.sortedBy { it.index }
            deckFlow(deckId).update { it.copy(hotCues = updatedList) }
            persistHotCues(song.uri, updatedList)
            _events.tryEmit("${deckId.label}: Hot Cue ${idx + 1} guardado en ${formatTimeMs(cur.positionMs)}")
        }
    }

    fun clearHotCue(deckId: DeckId, index: Int) {
        val idx = index.coerceIn(0, 7)
        val cur = deckFlow(deckId).value
        val song = cur.song ?: return
        val updatedList = cur.hotCues.filterNot { it.index == idx }
        deckFlow(deckId).update { it.copy(hotCues = updatedList) }
        persistHotCues(song.uri, updatedList)
    }

    private fun persistHotCues(songUri: String, cues: List<HotCuePoint>) {
        scope.launch(Dispatchers.IO) {
            val encoded = com.example.dj.model.MixProjectCodec.encodeHotCues(cues)
            val existing = djDao.getTrackAnalysis(songUri)
            if (existing != null) {
                djDao.updateHotCues(songUri, encoded)
            }
        }
    }

    fun toggleAutoLoop(deckId: DeckId, beats: Float) {
        val cur = deckFlow(deckId).value
        if (cur.song == null) return
        if (cur.loop.enabled && cur.loop.beats == beats) {
            clearLoop(deckId)
            return
        }
        val beatMs = 60_000.0 / cur.nativeBpm.coerceIn(50f, 220f)
        val loopSpanMs = (beatMs * beats).roundToInt().toLong().coerceAtLeast(180L)
        // Cuantizar inicio al beat más cercano
        val err = DjTrackAnalyzer.nearestBeatErrorMs(cur.positionMs, cur.nativeBpm, cur.firstBeatMs)
        val quantizedStart = (cur.positionMs + err.roundToInt()).coerceIn(0L, (cur.durationMs - loopSpanMs).coerceAtLeast(0L))
        val endMs = (quantizedStart + loopSpanMs).coerceAtMost(cur.durationMs.coerceAtLeast(quantizedStart + 200L))
        applyLoop(deckId, LoopState(enabled = true, beats = beats, startMs = quantizedStart, endMs = endMs))
    }

    fun setManualLoopIn(deckId: DeckId) {
        val cur = deckFlow(deckId).value
        if (cur.song == null) return
        deckFlow(deckId).update { it.copy(pendingManualLoopInMs = cur.positionMs) }
        _events.tryEmit("${deckId.label}: Loop IN en ${formatTimeMs(cur.positionMs)}")
    }

    fun setManualLoopOut(deckId: DeckId) {
        val cur = deckFlow(deckId).value
        if (cur.song == null) return
        val start = cur.pendingManualLoopInMs ?: (cur.positionMs - 2000L).coerceAtLeast(0L)
        val end = cur.positionMs.coerceAtLeast(start + 250L)
        applyLoop(deckId, LoopState(enabled = true, beats = null, startMs = start, endMs = end))
    }

    fun clearLoop(deckId: DeckId) {
        val rt = runtimeFor(deckId)
        rt.loopEnabled = false
        deckFlow(deckId).update { it.copy(loop = LoopState(), pendingManualLoopInMs = null) }
    }

    private fun applyLoop(deckId: DeckId, loop: LoopState) {
        val rt = runtimeFor(deckId)
        rt.loopStartFrame = msToFrames(loop.startMs, engineSampleRateHz)
        rt.loopEndFrame = msToFrames(loop.endMs, engineSampleRateHz)
        rt.loopEnabled = loop.enabled
        deckFlow(deckId).update { it.copy(loop = loop, pendingManualLoopInMs = null) }
    }

    fun setCrossfader(value: Float) {
        _mixer.update { it.copy(crossfader = value.coerceIn(0f, 1f)) }
    }

    fun setCrossfaderCurve(curve: CrossfaderCurve) {
        _mixer.update { it.copy(crossfaderCurve = curve) }
    }

    fun setMasterGainDb(db: Float) {
        _mixer.update { it.copy(masterGainDb = db.coerceIn(-24f, 6f)) }
    }

    fun setWaveformZoom(zoom: Float) {
        _mixer.update { it.copy(waveformZoom = zoom.coerceIn(1f, 8f)) }
    }

    fun setShowTurntables(show: Boolean) {
        _mixer.update { it.copy(showTurntables = show) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        _mixer.update { it.copy(hapticsEnabled = enabled) }
    }

    fun setLowLoadMode(enabled: Boolean) {
        _mixer.update { it.copy(lowLoadMode = enabled) }
    }

    fun setOutputFolderUri(uri: String) {
        _mixer.update { it.copy(outputFolderUri = uri) }
    }

    fun setBufferProfile(preset: DjBufferPreset, sampleRateHz: Int = _mixer.value.bufferProfile.sampleRateHz) {
        val safeRate = if (sampleRateHz == 44_100) 44_100 else 48_000
        _mixer.update {
            it.copy(
                bufferProfile = DjBufferProfile(
                    preset = preset,
                    sampleRateHz = safeRate,
                    customFramesPerBuffer = preset.framesPerBuffer
                ),
                underrunCount = 0
            )
        }
        // Reiniciar bucle de mezcla con nuevo buffer / frecuencia si estaba activo
        if (mixerRunning.get()) {
            mixerRunning.set(false)
            runCatching { mixerThread?.join(1000L) }
            mixerThread = null
            startEngineIfNeeded()
        }
    }

    fun startRecording(format: DjExportFormat): Result<String> {
        startEngineIfNeeded()
        return recorder.startRecording(
            format = format,
            sampleRateHz = engineSampleRateHz,
            safOutputFolderUri = _mixer.value.outputFolderUri
        )
    }

    suspend fun stopRecording(): Result<String> = recorder.stopRecording()

    private fun runMixerLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val profile = _mixer.value.bufferProfile
        val sampleRate = profile.sampleRateHz
        val blockFrames = profile.effectiveFramesPerBuffer
        val bufferBytes = blockFrames * profile.preset.trackBufferMultiplier * 2 * 4 // 2ch * 4B float

        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_FLOAT
        ).coerceAtLeast(blockFrames * 2 * 4 * 2)

        val finalTrackBufBytes = bufferBytes.coerceAtLeast(minBufBytes)

        val trackBuilder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(finalTrackBufBytes)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val audioTrack = try {
            trackBuilder.build()
        } catch (e: Exception) {
            logManager?.e(LogCategory.AUDIO, "DjEngine", "Error creando AudioTrack DJ", e)
            mixerRunning.set(false)
            return
        }

        val blockA = FloatArray(blockFrames * 2)
        val blockB = FloatArray(blockFrames * 2)
        val mixBlock = FloatArray(blockFrames * 2)
        var uiPublishCounter = 0

        try {
            audioTrack.play()
            while (mixerRunning.get()) {
                val mixState = _mixer.value
                val (cfGainA, cfGainB) = CrossfaderMath.computeGains(mixState.crossfader, mixState.crossfaderCurve)

                val peakA = processDeckBlock(runtimeA, _deckA, blockA, blockFrames, sampleRate)
                val peakB = processDeckBlock(runtimeB, _deckB, blockB, blockFrames, sampleRate)

                val volA = runtimeA.volumeFader * cfGainA
                val volB = runtimeB.volumeFader * cfGainB
                for (i in 0 until blockFrames * 2) {
                    mixBlock[i] = blockA[i] * volA + blockB[i] * volB
                }

                val masterReading = masterLimiter.processBlock(mixBlock, blockFrames, mixState.masterGainDb)

                // Enviar copia al grabador en vivo (post-crossfader & post-FX)
                if (recorder.isActive()) {
                    recorder.offerMasterBlock(mixBlock, blockFrames)
                }

                audioTrack.write(mixBlock, 0, blockFrames * 2, AudioTrack.WRITE_BLOCKING)

                uiPublishCounter++
                val publishPeriod = if (mixState.lowLoadMode) 4 else 2
                if (uiPublishCounter >= publishPeriod) {
                    uiPublishCounter = 0
                    publishTelemetry(runtimeA, _deckA, peakA, sampleRate)
                    publishTelemetry(runtimeB, _deckB, peakB, sampleRate)
                    val underruns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        audioTrack.underrunCount
                    } else 0
                    _mixer.update {
                        it.copy(
                            masterMeterL = masterReading.peakL,
                            masterMeterR = masterReading.peakR,
                            masterPeakHold = maxOf(it.masterPeakHold * 0.92f, maxOf(masterReading.peakL, masterReading.peakR)),
                            limiterActive = masterReading.limitingApplied,
                            underrunCount = underruns
                        )
                    }
                }
            }
        } catch (e: Exception) {
            logManager?.e(LogCategory.AUDIO, "DjEngine", "Error en hilo mezclador DJ", e)
        } finally {
            runCatching { audioTrack.pause() }
            runCatching { audioTrack.flush() }
            runCatching { audioTrack.release() }
        }
    }

    private fun processDeckBlock(
        rt: DeckAudioRuntime,
        flow: MutableStateFlow<DeckUiState>,
        dest: FloatArray,
        frames: Int,
        sampleRate: Int
    ): Pair<Float, Float> {
        val pending = rt.pendingSeekFrame
        if (pending != null) {
            rt.currentFrame = pending
            rt.reader.resetAt(pending)
            rt.pendingSeekFrame = null
        }

        val src = rt.source
        if (!rt.isPlaying || src == null) {
            dest.fill(0f)
            return 0f to 0f
        }

        val tempoRatio = 1f + rt.tempoPercent
        val nextFrame = rt.reader.renderFrames(
            source = src,
            destInterleaved = dest,
            outFrames = frames,
            tempoRatio = tempoRatio,
            keyLock = rt.keyLock,
            pitchSemitones = rt.pitchSemitones,
            loopEnabled = rt.loopEnabled,
            loopStartFrame = rt.loopStartFrame,
            loopEndFrame = rt.loopEndFrame
        )
        rt.currentFrame = nextFrame

        // Detectar fin de pista si no hay bucle activo
        if (!rt.loopEnabled && nextFrame >= (src.frameCount - 4L).coerceAtLeast(0L)) {
            rt.isPlaying = false
            flow.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
        }

        val gainLin = 10.0.pow(rt.gainDb / 20.0).toFloat()
        rt.eqUnit.updateParams(
            eqLow = rt.eqLow,
            eqMid = rt.eqMid,
            eqHigh = rt.eqHigh,
            killLow = rt.killLow,
            killMid = rt.killMid,
            killHigh = rt.killHigh,
            filterSweep = rt.filterSweep
        )
        rt.eqUnit.processBlock(dest, frames, gainLin)
        rt.fxUnit.processBlock(dest, frames, rt.effects)

        // Avanzar ángulo visual de plato giradiscos (33.3 RPM = 200°/s)
        val deltaSec = frames.toFloat() / sampleRate.toFloat()
        rt.turntableDeg = (rt.turntableDeg + deltaSec * 200f * tempoRatio) % 360f

        var pL = 0f
        var pR = 0f
        var i = 0
        while (i < frames * 2) {
            val l = abs(dest[i])
            val r = abs(dest[i + 1])
            if (l > pL) pL = l
            if (r > pR) pR = r
            i += 4
        }
        return pL.coerceIn(0f, 1f) to pR.coerceIn(0f, 1f)
    }

    private fun publishTelemetry(
        rt: DeckAudioRuntime,
        flow: MutableStateFlow<DeckUiState>,
        peaks: Pair<Float, Float>,
        sampleRate: Int
    ) {
        val posMs = ((rt.currentFrame * 1000.0) / sampleRate).roundToInt().toLong().coerceAtLeast(0L)
        flow.update { cur ->
            val (bar, beat) = if (cur.song != null) {
                DjTrackAnalyzer.computeBarAndBeat(posMs, cur.nativeBpm, cur.firstBeatMs)
            } else cur.currentBar to cur.currentBeatInBar
            cur.copy(
                positionMs = posMs.coerceAtMost(cur.durationMs.coerceAtLeast(posMs)),
                currentBar = bar,
                currentBeatInBar = beat,
                meterLevelL = if (rt.isPlaying) peaks.first else cur.meterLevelL * 0.7f,
                meterLevelR = if (rt.isPlaying) peaks.second else cur.meterLevelR * 0.7f,
                turntableAngleDeg = rt.turntableDeg
            )
        }
    }

    private fun msToFrames(ms: Long, sampleRate: Int): Long =
        ((ms.coerceAtLeast(0L) / 1000.0) * sampleRate).roundToInt().toLong()

    private fun formatTimeMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}
