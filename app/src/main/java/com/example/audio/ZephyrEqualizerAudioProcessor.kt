package com.example.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.dj.model.MixTransitionCurve
import com.example.model.AdaptiveEqBands
import com.example.model.AdaptiveEqMode
import com.example.model.AdaptiveEqSettings
import com.example.model.AdaptiveGenreProfile
import com.example.model.BiquadFilterType
import com.example.model.EqBandConfig
import com.example.model.EqState
import com.example.model.EqualizerLiveDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Procesador DSP propietario de Media3 en coma flotante de 32 bits (PCM Float).
 *
 * Características:
 * - Cascada completa y siempre activa: bandas paramétricas (10..31) + controles básicos
 *   (graves, medios, agudos) + Bass Boost + capa adaptativa dinámica (5 bandas),
 *   independientemente de EqMode (EqMode solo controla la vista de la UI).
 * - Actualización atómica de coeficientes vía snapshot inmutable (@Volatile), conservando
 *   los estados de los filtros (z1/z2) ante cambios de ganancia para evitar chasquidos.
 * - Suavizado exponencial rápido (~5 ms tau) de ganancias y coeficientes sin asignaciones en queueInput().
 * - Analizador espectral de 5 bandas en tiempo real con ventana larga (2–5 s) para EQ adaptativo.
 */
@OptIn(UnstableApi::class)
class ZephyrEqualizerAudioProcessor : BaseAudioProcessor() {

    private class BiquadState(maxChannels: Int = MAX_CHANNELS) {
        val z1 = DoubleArray(maxChannels)
        val z2 = DoubleArray(maxChannels)

        fun reset() {
            z1.fill(0.0)
            z2.fill(0.0)
        }
    }

    /**
     * Instantánea inmutable y atómica de los parámetros y coeficientes del EQ del usuario.
     * Slots 0..30: bandas paramétricas (hasta 31)
     * Slots 31..33: graves básicos (110 Hz), medios (1 kHz), agudos (7.5 kHz)
     * Slot 34: Bass Boost (80 Hz)
     */
    private class UserEqFilterSnapshot(
        val sampleRate: Int,
        val enabled: Boolean,
        val userBandCount: Int,
        val topologyKey: Int,
        val activeUserFilterCount: Int,
        val preampLinear: Double,
        val leftGain: Double,
        val rightGain: Double,
        val widthFactor: Double,
        val virtualizerActive: Boolean,
        val limiterActive: Boolean,
        val limiterThreshold: Double,
        val targetGainDb: DoubleArray,
        val slotSinW0: DoubleArray,
        val slotCosW0: DoubleArray,
        val slotQ: DoubleArray,
        val slotType: Array<BiquadFilterType>,
        val targetB0: DoubleArray,
        val targetB1: DoubleArray,
        val targetB2: DoubleArray,
        val targetA1: DoubleArray,
        val targetA2: DoubleArray,
        val slotNonUnity: BooleanArray
    )

    @Volatile
    private var currentEqState: EqState = EqState()

    @Volatile
    private var currentTrackGenre: String = ""

    @Volatile
    private var adaptiveCapabilityEnabled: Boolean = true

    @Volatile
    private var configuredSampleRateHz: Int = 0

    @Volatile
    private var configuredEncoding: Int = C.ENCODING_INVALID

    @Volatile
    private var userSnapshot: UserEqFilterSnapshot = createFlatUserSnapshot(0, EqState())

    val transitionRampController = TransitionRampController()

    @Volatile
    private var activeDelegate: ZephyrEqualizerAudioProcessor? = null

    @Volatile
    var mirrorHost: ZephyrEqualizerAudioProcessor? = null

    // Buffers preasignados de la cadena biquad (cero asignaciones en el hilo de audio)
    private val biquadStates = Array(TOTAL_BIQUAD_SLOTS) { BiquadState(MAX_CHANNELS) }
    private val currUserGainDb = DoubleArray(USER_SLOT_COUNT)
    private val userSmoothTempCoeffs = DoubleArray(5)
    private val currB0 = DoubleArray(TOTAL_BIQUAD_SLOTS) { 1.0 }
    private val currB1 = DoubleArray(TOTAL_BIQUAD_SLOTS)
    private val currB2 = DoubleArray(TOTAL_BIQUAD_SLOTS)
    private val currA1 = DoubleArray(TOTAL_BIQUAD_SLOTS)
    private val currA2 = DoubleArray(TOTAL_BIQUAD_SLOTS)
    private val slotNeedsProcessing = BooleanArray(TOTAL_BIQUAD_SLOTS)

    private var currPreampLinear = 1.0
    private var currLeftGain = 1.0
    private var currRightGain = 1.0
    private var currWidthFactor = 1.0
    private var currAdaptiveCompLinear = 1.0
    private var lastAppliedTopologyKey = 0

    // Buffer de muestra por frame reutilizable (hasta 8 canales)
    private val frameScratch = DoubleArray(MAX_CHANNELS)

    // Estado del analizador y capa adaptativa de 5 bandas (cero asignaciones en queueInput)
    private val analyzerB0 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val analyzerB1 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val analyzerB2 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val analyzerA1 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val analyzerA2 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val analyzerZ1 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val analyzerZ2 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private var analyzerConfiguredRate = 0

    private val adaptiveEnergyAvg = DoubleArray(ADAPTIVE_BAND_COUNT) { 1e-6 }
    private var adaptiveEnergySeeded = false
    private val adaptiveBandDb = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val adaptiveCurrentDb = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val adaptiveLastBuiltDb = DoubleArray(ADAPTIVE_BAND_COUNT) { Double.NaN }
    private val adaptiveTargetB0 = DoubleArray(ADAPTIVE_BAND_COUNT) { 1.0 }
    private val adaptiveTargetB1 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val adaptiveTargetB2 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val adaptiveTargetA1 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val adaptiveTargetA2 = DoubleArray(ADAPTIVE_BAND_COUNT)
    private val adaptiveSlotNonUnity = BooleanArray(ADAPTIVE_BAND_COUNT)
    private val adaptiveTempCoeffs = DoubleArray(5)
    private var targetAdaptiveCompLinear = 1.0
    private var currentAdaptiveCompDb = 0.0
    private var adaptiveControlFrameAccum = 0
    private var adaptiveDiagFrameAccum = 0
    private val lastPublishedAdaptiveDb = DoubleArray(ADAPTIVE_BAND_COUNT) { Double.NaN }

    // Visualizador FFT doble-buffer sin asignaciones en queueInput
    private val visBarsA = FloatArray(SPECTRUM_BAR_COUNT)
    private val visBarsB = FloatArray(SPECTRUM_BAR_COUNT)
    private var visUseBufferA = true
    private val _visualizerBars = MutableStateFlow(visBarsA)
    val visualizerBars: StateFlow<FloatArray> = _visualizerBars.asStateFlow()

    private val _activeSampleRateHz = MutableStateFlow(0)
    val activeSampleRateHz: StateFlow<Int> = _activeSampleRateHz.asStateFlow()

    private val _liveDiagnostics = MutableStateFlow(EqualizerLiveDiagnostics())
    val liveDiagnostics: StateFlow<EqualizerLiveDiagnostics> = _liveDiagnostics.asStateFlow()

    private var visFrameCounter = 0
    @Volatile
    private var spectrumCaptureEnabled: Boolean = false
    @Volatile
    private var spectrumMinIntervalMs: Long = 33L
    @Volatile
    private var fftDataReady: Boolean = false
    @Volatile
    private var fftWorkerRunning: Boolean = false
    @Volatile
    private var lastFftSampleRate: Int = 44100
    private val fftWorkerLock = Object()
    private var fftWorkerThread: Thread? = null

    private val fftRingBuffer = FloatArray(FFT_SIZE)
    @Volatile
    private var fftWriteIndex = 0
    private val fftReal = DoubleArray(FFT_SIZE)
    private val fftImag = DoubleArray(FFT_SIZE)
    private val fftMagnitudes = FloatArray(FFT_SIZE / 2)
    private val prevSpectrum = FloatArray(SPECTRUM_BAR_COUNT) { 0.03f }

    fun setSpectrumCaptureConfig(enabled: Boolean, minIntervalMs: Long = 33L) {
        val clampedInterval = minIntervalMs.coerceIn(33L, 100L)
        spectrumMinIntervalMs = clampedInterval
        val changed = spectrumCaptureEnabled != enabled
        spectrumCaptureEnabled = enabled
        activeDelegate?.setSpectrumCaptureConfig(enabled, clampedInterval)
        if (enabled) {
            ensureFftWorkerStarted()
        } else if (changed) {
            fftDataReady = false
            prevSpectrum.fill(0.03f)
            val outBars = if (visUseBufferA) visBarsA else visBarsB
            visUseBufferA = !visUseBufferA
            outBars.fill(0.03f)
            _visualizerBars.value = outBars
            mirrorHost?.receiveForwardedSpectrum(outBars, lastFftSampleRate)
            synchronized(fftWorkerLock) {
                fftWorkerLock.notifyAll()
            }
        }
    }

    private fun ensureFftWorkerStarted() {
        synchronized(fftWorkerLock) {
            if (fftWorkerRunning && fftWorkerThread?.isAlive == true) {
                fftWorkerLock.notifyAll()
                return
            }
            fftWorkerRunning = true
            fftWorkerThread = Thread({
                var lastComputeMs = 0L
                while (fftWorkerRunning) {
                    val waitForWork = !spectrumCaptureEnabled || !fftDataReady
                    if (waitForWork) {
                        synchronized(fftWorkerLock) {
                            if (fftWorkerRunning && (!spectrumCaptureEnabled || !fftDataReady)) {
                                try {
                                    fftWorkerLock.wait(250L)
                                } catch (_: InterruptedException) {
                                    return@Thread
                                }
                            }
                        }
                        continue
                    }
                    val nowMs = System.currentTimeMillis()
                    val elapsed = nowMs - lastComputeMs
                    val minInterval = spectrumMinIntervalMs
                    if (elapsed < minInterval) {
                        try {
                            Thread.sleep((minInterval - elapsed).coerceAtLeast(1L))
                        } catch (_: InterruptedException) {
                            return@Thread
                        }
                        continue
                    }
                    lastComputeMs = System.currentTimeMillis()
                    fftDataReady = false
                    if (spectrumCaptureEnabled) {
                        computeSpectrumSnapshot(lastFftSampleRate)
                    }
                }
            }, "ZephyrSpectrumFFT").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
                start()
            }
        }
    }

    fun setActiveDelegate(delegate: ZephyrEqualizerAudioProcessor?) {
        activeDelegate = delegate
        delegate?.mirrorHost = this
        if (delegate != null) {
            delegate.updateEqState(currentEqState)
            delegate.setTrackGenre(currentTrackGenre)
            delegate.setAdaptiveCapabilityEnabled(adaptiveCapabilityEnabled)
            delegate.setSpectrumCaptureConfig(spectrumCaptureEnabled, spectrumMinIntervalMs)
        }
    }

    fun updateEqState(newState: EqState) {
        currentEqState = newState
        activeDelegate?.updateEqState(newState)
        val sr = configuredSampleRateHz.takeIf { it > 0 } ?: inputAudioFormat.sampleRate
        if (sr > 0) {
            configuredSampleRateHz = sr
            recomputeCoefficients(sr)
        } else {
            userSnapshot = createFlatUserSnapshot(0, newState)
            publishDiagnosticsSnapshot()
        }
    }

    fun setTrackGenre(genre: String?) {
        val clean = genre?.trim().orEmpty()
        activeDelegate?.setTrackGenre(clean)
        if (clean != currentTrackGenre) {
            currentTrackGenre = clean
            adaptiveEnergySeeded = false
            adaptiveEnergyAvg.fill(1e-6)
            publishDiagnosticsSnapshot()
        }
    }

    fun setAdaptiveCapabilityEnabled(enabled: Boolean) {
        activeDelegate?.setAdaptiveCapabilityEnabled(enabled)
        if (adaptiveCapabilityEnabled != enabled) {
            adaptiveCapabilityEnabled = enabled
            publishDiagnosticsSnapshot()
        }
    }

    fun getCurrentAdaptiveOffsetsList(): List<Float> =
        activeDelegate?.getCurrentAdaptiveOffsetsList() ?: List(ADAPTIVE_BAND_COUNT) { idx ->
            ((adaptiveCurrentDb[idx] * 100.0).roundToInt() / 100.0f)
        }

    fun setFadeGain(gain: Float) {
        val delegate = activeDelegate
        if (delegate != null) {
            delegate.setFadeGain(gain)
        } else {
            transitionRampController.setImmediateGain(gain)
        }
    }

    fun setDirectFadeGain(gain: Float) {
        transitionRampController.setImmediateGain(gain)
    }

    fun rampFadeGain(
        targetGain: Float,
        durationMs: Int,
        curve: MixTransitionCurve = MixTransitionCurve.EQUAL_POWER,
        fromImmediateGain: Float? = null
    ) {
        val delegate = activeDelegate
        if (delegate != null) {
            delegate.rampFadeGain(targetGain, durationMs, curve, fromImmediateGain)
        } else {
            transitionRampController.scheduleRamp(
                targetGain = targetGain,
                durationMs = durationMs,
                curve = curve,
                fromImmediateGain = fromImmediateGain
            )
        }
    }

    fun rampDirectFadeGain(
        targetGain: Float,
        durationMs: Int,
        curve: MixTransitionCurve = MixTransitionCurve.EQUAL_POWER,
        fromImmediateGain: Float? = null
    ) {
        transitionRampController.scheduleRamp(
            targetGain = targetGain,
            durationMs = durationMs,
            curve = curve,
            fromImmediateGain = fromImmediateGain
        )
    }

    fun scheduleSoftStartRamp(durationMs: Int) {
        val delegate = activeDelegate
        if (delegate != null) {
            delegate.scheduleSoftStartRamp(durationMs)
        } else {
            transitionRampController.scheduleSoftStart(durationMs)
        }
    }

    fun currentFadeGain(): Float = activeDelegate?.currentFadeGain() ?: transitionRampController.activeGain

    internal fun receiveForwardedSpectrum(bars: FloatArray, sampleRateHz: Int) {
        _visualizerBars.value = bars
        if (sampleRateHz > 0 && _activeSampleRateHz.value != sampleRateHz) {
            _activeSampleRateHz.value = sampleRateHz
        }
    }

    internal fun receiveForwardedDiagnostics(diag: EqualizerLiveDiagnostics) {
        _liveDiagnostics.value = diag
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmFloatIo.isSupportedInputFormat(inputAudioFormat)) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val encoding = inputAudioFormat.encoding

        configuredSampleRateHz = inputAudioFormat.sampleRate
        configuredEncoding = encoding
        _activeSampleRateHz.value = inputAudioFormat.sampleRate
        configureAdaptiveAnalyzers(inputAudioFormat.sampleRate)
        recomputeCoefficients(inputAudioFormat.sampleRate)

        // Salimos siempre en PCM Float de 32 bits conservando la frecuencia de muestreo original
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
    }

    override fun onFlush() {
        for (i in biquadStates.indices) {
            biquadStates[i].reset()
        }
        analyzerZ1.fill(0.0)
        analyzerZ2.fill(0.0)
        limiterEnvelope = 1.0
        publishDiagnosticsSnapshot()
    }

    override fun onReset() {
        configuredSampleRateHz = 0
        configuredEncoding = C.ENCODING_INVALID
        lastAppliedTopologyKey = 0
        for (i in biquadStates.indices) {
            biquadStates[i].reset()
        }
        currUserGainDb.fill(0.0)
        currB0.fill(1.0)
        currB1.fill(0.0)
        currB2.fill(0.0)
        currA1.fill(0.0)
        currA2.fill(0.0)
        slotNeedsProcessing.fill(false)
        analyzerZ1.fill(0.0)
        analyzerZ2.fill(0.0)
        analyzerConfiguredRate = 0
        adaptiveEnergyAvg.fill(1e-6)
        adaptiveEnergySeeded = false
        adaptiveCurrentDb.fill(0.0)
        adaptiveLastBuiltDb.fill(Double.NaN)
        adaptiveTargetB0.fill(1.0)
        adaptiveTargetB1.fill(0.0)
        adaptiveTargetB2.fill(0.0)
        adaptiveTargetA1.fill(0.0)
        adaptiveTargetA2.fill(0.0)
        adaptiveSlotNonUnity.fill(false)
        targetAdaptiveCompLinear = 1.0
        currAdaptiveCompLinear = 1.0
        currentAdaptiveCompDb = 0.0
        currPreampLinear = 1.0
        currLeftGain = 1.0
        currRightGain = 1.0
        currWidthFactor = 1.0
        limiterEnvelope = 1.0
        fftRingBuffer.fill(0f)
        fftWriteIndex = 0
        prevSpectrum.fill(0.03f)
        visBarsA.fill(0f)
        visBarsB.fill(0f)
        _visualizerBars.value = visBarsA
        _activeSampleRateHz.value = 0
        userSnapshot = createFlatUserSnapshot(0, currentEqState)
        publishDiagnosticsSnapshot()
    }

    private var limiterEnvelope = 1.0

    private fun recomputeCoefficients(sampleRate: Int) {
        if (sampleRate <= 0) return
        val state = currentEqState
        userSnapshot = createUserSnapshot(sampleRate, state)
        publishDiagnosticsSnapshot()
    }

    private fun configureAdaptiveAnalyzers(sampleRate: Int) {
        if (sampleRate <= 0 || sampleRate == analyzerConfiguredRate) return
        analyzerConfiguredRate = sampleRate
        analyzerZ1.fill(0.0)
        analyzerZ2.fill(0.0)
        adaptiveEnergyAvg.fill(1e-6)
        adaptiveEnergySeeded = false
        adaptiveLastBuiltDb.fill(Double.NaN)
        val coeffs = DoubleArray(5)
        val fs = sampleRate.toDouble().coerceAtLeast(8000.0)
        for (b in 0 until ADAPTIVE_BAND_COUNT) {
            val f0 = AdaptiveEqBands.BAND_FREQUENCIES_HZ[b].toDouble().coerceIn(20.0, fs * 0.44)
            computeBandpassCoeffs(f0, ANALYZER_Q, fs, coeffs)
            analyzerB0[b] = coeffs[0]
            analyzerB1[b] = coeffs[1]
            analyzerB2[b] = coeffs[2]
            analyzerA1[b] = coeffs[3]
            analyzerA2[b] = coeffs[4]
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val inEncoding = inputAudioFormat.encoding
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val bytesPerInputSample = when (inEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }

        val frameCount = remaining / (bytesPerInputSample * channels)
        if (frameCount <= 0) return

        if (analyzerConfiguredRate != sampleRate) {
            configureAdaptiveAnalyzers(sampleRate)
        }

        val outBytes = frameCount * channels * 4
        val output = replaceOutputBuffer(outBytes).order(ByteOrder.LITTLE_ENDIAN)
        val src = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)

        // Lectura atómica única del snapshot de usuario y estado adaptativo
        val snap = userSnapshot
        val eq = currentEqState
        val adaptiveCfg = eq.adaptive
        val adaptiveAllowed = snap.enabled && adaptiveCapabilityEnabled && adaptiveCfg.enabled
        val genreProfile = AdaptiveGenreProfile.fromMetadataGenre(currentTrackGenre)

        // Si cambió sampleRate o número de bandas paramétricas, reiniciar estados sin tocar en cambios de ganancia
        if (snap.topologyKey != lastAppliedTopologyKey) {
            val isFirstInit = lastAppliedTopologyKey == 0
            lastAppliedTopologyKey = snap.topologyKey
            for (i in 0 until USER_SLOT_COUNT) {
                biquadStates[i].reset()
                currUserGainDb[i] = snap.targetGainDb[i]
                currB0[i] = snap.targetB0[i]
                currB1[i] = snap.targetB1[i]
                currB2[i] = snap.targetB2[i]
                currA1[i] = snap.targetA1[i]
                currA2[i] = snap.targetA2[i]
                slotNeedsProcessing[i] = snap.slotNonUnity[i]
            }
            if (isFirstInit) {
                currPreampLinear = snap.preampLinear
                currLeftGain = snap.leftGain
                currRightGain = snap.rightGain
                currWidthFactor = snap.widthFactor
                if (adaptiveAllowed && adaptiveCfg.frozen) {
                    applyFrozenTargetsImmediate(adaptiveCfg, sampleRate)
                }
            }
        }

        val smoothBlockAlpha = 1.0 - exp(-SMOOTH_BLOCK_SIZE.toDouble() / (GAIN_SMOOTH_TAU_SEC * sampleRate))
        val integrationTau = adaptiveCfg.speed.integrationSec.coerceIn(1.5, 6.0)
        val energyAlpha = 1.0 - exp(-1.0 / (integrationTau * sampleRate))
        val activeUserSlots = min(snap.userBandCount, MAX_PARAMETRIC_BANDS)
        val safeChannels = min(channels, MAX_CHANNELS)
        val invChannels = 1.0 / channels.toDouble()

        var blockFrameCounter = 0

        for (frame in 0 until frameCount) {
            val fade = transitionRampController.nextFrameGain(sampleRate)
            // Actualizar suavizado cada SMOOTH_BLOCK_SIZE muestras (~0.17 ms a 96 kHz) para ahorro de CPU y 0 chasquidos
            if (blockFrameCounter == 0) {
                currPreampLinear += smoothBlockAlpha * (snap.preampLinear - currPreampLinear)
                currLeftGain += smoothBlockAlpha * (snap.leftGain - currLeftGain)
                currRightGain += smoothBlockAlpha * (snap.rightGain - currRightGain)
                currWidthFactor += smoothBlockAlpha * (snap.widthFactor - currWidthFactor)
                currAdaptiveCompLinear += smoothBlockAlpha * (targetAdaptiveCompLinear - currAdaptiveCompLinear)

                updateUserSmoothBlock(snap, activeUserSlots, smoothBlockAlpha)
                updateAdaptiveSmoothBlock(adaptiveAllowed, smoothBlockAlpha)
            }
            blockFrameCounter++
            if (blockFrameCounter >= SMOOTH_BLOCK_SIZE) {
                blockFrameCounter = 0
            }

            // 1. Decodificar frame en scratch preasignado + acumular mono pre-EQ para análisis adaptativo
            var preMonoSum = 0.0
            for (ch in 0 until channels) {
                val decoded = when (inEncoding) {
                    C.ENCODING_PCM_FLOAT -> src.float.toDouble()
                    C.ENCODING_PCM_16BIT -> src.short.toDouble() / 32768.0
                    C.ENCODING_PCM_24BIT -> {
                        val b0 = src.get().toInt() and 0xFF
                        val b1 = src.get().toInt() and 0xFF
                        val b2 = src.get().toInt()
                        ((b2 shl 16) or (b1 shl 8) or b0).toDouble() / 8388608.0
                    }
                    C.ENCODING_PCM_32BIT -> src.int.toDouble() / 2147483648.0
                    else -> 0.0
                }
                val sample = if (decoded.isFinite()) decoded else 0.0
                preMonoSum += sample
                if (ch < MAX_CHANNELS) {
                    frameScratch[ch] = sample
                }
            }
            val preMono = preMonoSum * invChannels

            // 2. Analizador espectral de 5 bandas en tiempo real (solo si el modo usa análisis y no está congelado)
            if (adaptiveAllowed && !adaptiveCfg.frozen && adaptiveCfg.mode != AdaptiveEqMode.GENRE) {
                if (abs(preMono) > SILENCE_GATE_THRESHOLD) {
                    for (b in 0 until ADAPTIVE_BAND_COUNT) {
                        val y = analyzerB0[b] * preMono + analyzerZ1[b]
                        analyzerZ1[b] = analyzerB1[b] * preMono - analyzerA1[b] * y + analyzerZ2[b]
                        analyzerZ2[b] = analyzerB2[b] * preMono - analyzerA2[b] * y
                        val sq = y * y
                        if (!adaptiveEnergySeeded) {
                            adaptiveEnergyAvg[b] = max(sq, 1e-10)
                        } else {
                            adaptiveEnergyAvg[b] += energyAlpha * (sq - adaptiveEnergyAvg[b])
                        }
                    }
                    adaptiveEnergySeeded = true
                }
            }

            // 3. Actualizar ganancias adaptativas objetivo periódicamente (~21 ms a 96 kHz)
            adaptiveControlFrameAccum++
            if (adaptiveControlFrameAccum >= ADAPTIVE_CONTROL_STEP_FRAMES) {
                val elapsedSec = adaptiveControlFrameAccum.toDouble() / sampleRate.toDouble()
                adaptiveControlFrameAccum = 0
                stepAdaptiveController(adaptiveAllowed, adaptiveCfg, genreProfile, elapsedSec, sampleRate)
            }

            // 4. Cascada DSP por canal: Preamp -> Bandas paramétricas -> Básicos (Bass/Mid/Treble) -> Bass Boost -> Capa Adaptativa
            val totalPreGain = currPreampLinear * currAdaptiveCompLinear
            for (ch in 0 until safeChannels) {
                var s = frameScratch[ch] * totalPreGain

                // 4a. Bandas paramétricas del usuario (0 until activeUserSlots)
                for (i in 0 until activeUserSlots) {
                    if (slotNeedsProcessing[i]) {
                        val st = biquadStates[i]
                        val y = currB0[i] * s + st.z1[ch]
                        st.z1[ch] = currB1[i] * s - currA1[i] * y + st.z2[ch]
                        st.z2[ch] = currB2[i] * s - currA2[i] * y
                        s = y
                    }
                }

                // 4b. Controles básicos (31..33) y Bass Boost (34) SIEMPRE en cascada
                for (i in BASIC_BASS_SLOT..BASS_BOOST_SLOT) {
                    if (slotNeedsProcessing[i]) {
                        val st = biquadStates[i]
                        val y = currB0[i] * s + st.z1[ch]
                        st.z1[ch] = currB1[i] * s - currA1[i] * y + st.z2[ch]
                        st.z2[ch] = currB2[i] * s - currA2[i] * y
                        s = y
                    }
                }

                // 4c. Capa adaptativa dinámica de 5 bandas (35..39) por encima del EQ del usuario
                for (i in ADAPTIVE_SLOT_START until TOTAL_BIQUAD_SLOTS) {
                    if (slotNeedsProcessing[i]) {
                        val st = biquadStates[i]
                        val y = currB0[i] * s + st.z1[ch]
                        st.z1[ch] = currB1[i] * s - currA1[i] * y + st.z2[ch]
                        st.z2[ch] = currB2[i] * s - currA2[i] * y
                        s = y
                    }
                }

                frameScratch[ch] = if (s.isFinite()) s else 0.0
            }

            // 5. Virtualizer estéreo Mid/Side + Balance L/R suave
            if (safeChannels >= 2) {
                var l = frameScratch[0]
                var r = frameScratch[1]
                if (abs(currWidthFactor - 1.0) > 1e-4) {
                    val mid = 0.5 * (l + r)
                    val side = 0.5 * (l - r) * currWidthFactor
                    l = mid + side
                    r = mid - side
                }
                l *= currLeftGain
                r *= currRightGain
                frameScratch[0] = l
                frameScratch[1] = r
            }

            // 6. Limitador suave anti-clipping + crossfade + salida float 32-bit + ring FFT
            var postMonoSum = 0.0
            for (ch in 0 until channels) {
                val safeCh = min(ch, safeChannels - 1)
                var sample = frameScratch[safeCh] * fade
                if (snap.limiterActive) {
                    val absS = abs(sample)
                    if (absS > snap.limiterThreshold) {
                        val targetGain = snap.limiterThreshold / absS
                        limiterEnvelope = min(limiterEnvelope, targetGain)
                    } else {
                        limiterEnvelope += (1.0 - limiterEnvelope) * 0.002
                    }
                    sample *= limiterEnvelope
                    if (abs(sample) > 0.995) {
                        sample = tanh(sample)
                    }
                }
                val safeOut = PcmFloatIo.sanitizeFloat(sample.toFloat())
                postMonoSum += safeOut
                output.putFloat(safeOut)
            }

            if (spectrumCaptureEnabled) {
                fftRingBuffer[fftWriteIndex] = (postMonoSum * invChannels).toFloat()
                fftWriteIndex = (fftWriteIndex + 1) and (FFT_SIZE - 1)
            }

            adaptiveDiagFrameAccum++
        }

        if (spectrumCaptureEnabled) {
            lastFftSampleRate = sampleRate
            fftDataReady = true
            visFrameCounter++
            if (visFrameCounter >= 2) {
                visFrameCounter = 0
                synchronized(fftWorkerLock) {
                    fftWorkerLock.notifyAll()
                }
            }
        }

        // Publicar telemetría en vivo cada ~180 ms solo si cambió de forma apreciable
        val diagStepFrames = (sampleRate / 5).coerceAtLeast(4096)
        if (adaptiveDiagFrameAccum >= diagStepFrames) {
            adaptiveDiagFrameAccum = 0
            maybePublishAdaptiveDiagnostics(adaptiveAllowed)
        }

        transitionRampController.publishSnapshotAfterBlock()
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    private fun updateUserSmoothBlock(
        snap: UserEqFilterSnapshot,
        activeUserSlots: Int,
        alpha: Double
    ) {
        // Actualizar slots paramétricos 0 until activeUserSlots con suavizado en dB (sin barrido de polos)
        for (i in 0 until activeUserSlots) {
            stepUserGainSlotSmoothing(snap, i, alpha)
        }
        for (i in activeUserSlots until MAX_PARAMETRIC_BANDS) {
            currUserGainDb[i] = 0.0
            slotNeedsProcessing[i] = false
        }
        // Actualizar slots básicos (31..33) y bass boost (34)
        for (i in BASIC_BASS_SLOT..BASS_BOOST_SLOT) {
            stepUserGainSlotSmoothing(snap, i, alpha)
        }
    }

    private fun stepUserGainSlotSmoothing(
        snap: UserEqFilterSnapshot,
        slot: Int,
        alpha: Double
    ) {
        val targetGain = snap.targetGainDb[slot]
        val diff = targetGain - currUserGainDb[slot]
        if (abs(diff) > GAIN_SMOOTH_EPSILON_DB) {
            val nextGain = currUserGainDb[slot] + alpha * diff
            currUserGainDb[slot] = nextGain
            computeBiquadCoeffsFromTrigInto(
                sinW0 = snap.slotSinW0[slot],
                cosW0 = snap.slotCosW0[slot],
                qFactor = snap.slotQ[slot],
                filterType = snap.slotType[slot],
                gainDb = nextGain,
                out = userSmoothTempCoeffs
            )
            currB0[slot] = userSmoothTempCoeffs[0]
            currB1[slot] = userSmoothTempCoeffs[1]
            currB2[slot] = userSmoothTempCoeffs[2]
            currA1[slot] = userSmoothTempCoeffs[3]
            currA2[slot] = userSmoothTempCoeffs[4]
            slotNeedsProcessing[slot] = true
        } else if (currUserGainDb[slot] != targetGain || slotNeedsProcessing[slot] != snap.slotNonUnity[slot]) {
            currUserGainDb[slot] = targetGain
            currB0[slot] = snap.targetB0[slot]
            currB1[slot] = snap.targetB1[slot]
            currB2[slot] = snap.targetB2[slot]
            currA1[slot] = snap.targetA1[slot]
            currA2[slot] = snap.targetA2[slot]
            slotNeedsProcessing[slot] = snap.slotNonUnity[slot]
        }
    }

    private fun updateAdaptiveSmoothBlock(adaptiveAllowed: Boolean, alpha: Double) {
        for (b in 0 until ADAPTIVE_BAND_COUNT) {
            val slot = ADAPTIVE_SLOT_START + b
            val activeTarget = adaptiveAllowed && adaptiveSlotNonUnity[b]
            stepSlotSmoothing(
                slot = slot,
                tB0 = if (adaptiveAllowed) adaptiveTargetB0[b] else 1.0,
                tB1 = if (adaptiveAllowed) adaptiveTargetB1[b] else 0.0,
                tB2 = if (adaptiveAllowed) adaptiveTargetB2[b] else 0.0,
                tA1 = if (adaptiveAllowed) adaptiveTargetA1[b] else 0.0,
                tA2 = if (adaptiveAllowed) adaptiveTargetA2[b] else 0.0,
                targetActive = activeTarget,
                alpha = alpha
            )
        }
    }

    private fun stepSlotSmoothing(
        slot: Int,
        tB0: Double,
        tB1: Double,
        tB2: Double,
        tA1: Double,
        tA2: Double,
        targetActive: Boolean,
        alpha: Double
    ) {
        val db0 = tB0 - currB0[slot]
        val db1 = tB1 - currB1[slot]
        val db2 = tB2 - currB2[slot]
        val da1 = tA1 - currA1[slot]
        val da2 = tA2 - currA2[slot]
        val maxDiff = max(max(abs(db0), abs(db1)), max(abs(db2), max(abs(da1), abs(da2))))
        if (maxDiff > COEFF_EPSILON) {
            currB0[slot] += alpha * db0
            currB1[slot] += alpha * db1
            currB2[slot] += alpha * db2
            currA1[slot] += alpha * da1
            currA2[slot] += alpha * da2
            slotNeedsProcessing[slot] = true
        } else {
            currB0[slot] = tB0
            currB1[slot] = tB1
            currB2[slot] = tB2
            currA1[slot] = tA1
            currA2[slot] = tA2
            slotNeedsProcessing[slot] = targetActive
        }
    }

    private fun applyFrozenTargetsImmediate(cfg: AdaptiveEqSettings, sampleRate: Int) {
        for (b in 0 until ADAPTIVE_BAND_COUNT) {
            val gain = cfg.frozenOffsetsDb.getOrElse(b) { 0f }.toDouble()
                .coerceIn(-AdaptiveEqBands.MAX_CORRECTION_DB.toDouble(), AdaptiveEqBands.MAX_CORRECTION_DB.toDouble())
            adaptiveCurrentDb[b] = gain
            adaptiveLastBuiltDb[b] = gain
            if (abs(gain) > 0.05) {
                computeBiquadCoeffsInto(
                    frequencyHz = AdaptiveEqBands.BAND_FREQUENCIES_HZ[b].toDouble(),
                    gainDb = gain,
                    qFactor = AdaptiveEqBands.BAND_Q_FACTORS[b].toDouble(),
                    filterType = AdaptiveEqBands.BAND_FILTER_TYPES[b],
                    sampleRate = sampleRate,
                    out = adaptiveTempCoeffs
                )
                adaptiveTargetB0[b] = adaptiveTempCoeffs[0]
                adaptiveTargetB1[b] = adaptiveTempCoeffs[1]
                adaptiveTargetB2[b] = adaptiveTempCoeffs[2]
                adaptiveTargetA1[b] = adaptiveTempCoeffs[3]
                adaptiveTargetA2[b] = adaptiveTempCoeffs[4]
                adaptiveSlotNonUnity[b] = true
            } else {
                adaptiveTargetB0[b] = 1.0
                adaptiveTargetB1[b] = 0.0
                adaptiveTargetB2[b] = 0.0
                adaptiveTargetA1[b] = 0.0
                adaptiveTargetA2[b] = 0.0
                adaptiveSlotNonUnity[b] = false
            }
            val slot = ADAPTIVE_SLOT_START + b
            currB0[slot] = adaptiveTargetB0[b]
            currB1[slot] = adaptiveTargetB1[b]
            currB2[slot] = adaptiveTargetB2[b]
            currA1[slot] = adaptiveTargetA1[b]
            currA2[slot] = adaptiveTargetA2[b]
            slotNeedsProcessing[slot] = adaptiveSlotNonUnity[b]
        }
        val weightedMean = computeAdaptiveWeightedMeanDb()
        currentAdaptiveCompDb = (-weightedMean).coerceIn(-6.0, 4.0)
        targetAdaptiveCompLinear = dbToLinear(currentAdaptiveCompDb.toFloat())
        currAdaptiveCompLinear = targetAdaptiveCompLinear
    }

    private fun stepAdaptiveController(
        adaptiveAllowed: Boolean,
        cfg: AdaptiveEqSettings,
        genreProfile: AdaptiveGenreProfile,
        elapsedSec: Double,
        sampleRate: Int
    ) {
        if (!adaptiveAllowed) {
            var anyNonZero = false
            val releaseAlpha = 1.0 - exp(-elapsedSec / 0.12)
            for (b in 0 until ADAPTIVE_BAND_COUNT) {
                if (abs(adaptiveCurrentDb[b]) > 0.02) {
                    adaptiveCurrentDb[b] *= (1.0 - releaseAlpha)
                    anyNonZero = true
                } else {
                    adaptiveCurrentDb[b] = 0.0
                }
                adaptiveTargetB0[b] = 1.0
                adaptiveTargetB1[b] = 0.0
                adaptiveTargetB2[b] = 0.0
                adaptiveTargetA1[b] = 0.0
                adaptiveTargetA2[b] = 0.0
                adaptiveSlotNonUnity[b] = false
            }
            if (!anyNonZero) {
                currentAdaptiveCompDb = 0.0
                targetAdaptiveCompLinear = 1.0
            } else {
                currentAdaptiveCompDb *= (1.0 - releaseAlpha)
                targetAdaptiveCompLinear = dbToLinear(currentAdaptiveCompDb.toFloat())
            }
            return
        }

        val intensity = (cfg.intensityPercent / 100.0).coerceIn(0.0, 1.0)
        val attackAlpha = 1.0 - exp(-elapsedSec / cfg.speed.attackSec)
        val releaseAlpha = 1.0 - exp(-elapsedSec / cfg.speed.releaseSec)
        val freezeAlpha = 1.0 - exp(-elapsedSec / 0.04)

        // Calcular perfil espectral relativo (dB respecto a la media de las 5 bandas)
        var sumDb = 0.0
        for (b in 0 until ADAPTIVE_BAND_COUNT) {
            val db = 10.0 * log10(max(adaptiveEnergyAvg[b], 1e-12))
            adaptiveBandDb[b] = db
            sumDb += db
        }
        val meanDb = sumDb / ADAPTIVE_BAND_COUNT.toDouble()

        for (b in 0 until ADAPTIVE_BAND_COUNT) {
            val targetDelta = if (cfg.frozen) {
                cfg.frozenOffsetsDb.getOrElse(b) { 0f }.toDouble()
            } else {
                val genreTarget = genreProfile.targetCurveDb[b].toDouble()
                val relMeasured = if (adaptiveEnergySeeded) adaptiveBandDb[b] - meanDb else 0.0
                when (cfg.mode) {
                    AdaptiveEqMode.GENRE -> genreTarget * intensity
                    AdaptiveEqMode.ANALYSIS -> (-relMeasured) * 0.65 * intensity
                    AdaptiveEqMode.BOTH -> (genreTarget - relMeasured) * 0.65 * intensity
                }
            }.coerceIn(-AdaptiveEqBands.MAX_CORRECTION_DB.toDouble(), AdaptiveEqBands.MAX_CORRECTION_DB.toDouble())

            val prev = adaptiveCurrentDb[b]
            val rateAlpha = if (cfg.frozen) {
                freezeAlpha
            } else if (abs(targetDelta) > abs(prev)) {
                attackAlpha
            } else {
                releaseAlpha
            }
            val next = (prev + rateAlpha * (targetDelta - prev))
                .coerceIn(-AdaptiveEqBands.MAX_CORRECTION_DB.toDouble(), AdaptiveEqBands.MAX_CORRECTION_DB.toDouble())
            adaptiveCurrentDb[b] = next

            val lastBuilt = adaptiveLastBuiltDb[b]
            if (lastBuilt.isNaN() || abs(next - lastBuilt) > 0.03) {
                adaptiveLastBuiltDb[b] = next
                if (abs(next) > 0.05) {
                    computeBiquadCoeffsInto(
                        frequencyHz = AdaptiveEqBands.BAND_FREQUENCIES_HZ[b].toDouble(),
                        gainDb = next,
                        qFactor = AdaptiveEqBands.BAND_Q_FACTORS[b].toDouble(),
                        filterType = AdaptiveEqBands.BAND_FILTER_TYPES[b],
                        sampleRate = sampleRate,
                        out = adaptiveTempCoeffs
                    )
                    adaptiveTargetB0[b] = adaptiveTempCoeffs[0]
                    adaptiveTargetB1[b] = adaptiveTempCoeffs[1]
                    adaptiveTargetB2[b] = adaptiveTempCoeffs[2]
                    adaptiveTargetA1[b] = adaptiveTempCoeffs[3]
                    adaptiveTargetA2[b] = adaptiveTempCoeffs[4]
                    adaptiveSlotNonUnity[b] = true
                } else {
                    adaptiveTargetB0[b] = 1.0
                    adaptiveTargetB1[b] = 0.0
                    adaptiveTargetB2[b] = 0.0
                    adaptiveTargetA1[b] = 0.0
                    adaptiveTargetA2[b] = 0.0
                    adaptiveSlotNonUnity[b] = false
                }
            }
        }

        // Compensación de ganancia / sonoridad para mantener volumen percibido estable
        val weightedMean = computeAdaptiveWeightedMeanDb()
        currentAdaptiveCompDb = (-weightedMean).coerceIn(-6.0, 4.0)
        targetAdaptiveCompLinear = dbToLinear(currentAdaptiveCompDb.toFloat())
    }

    private fun computeAdaptiveWeightedMeanDb(): Double =
        adaptiveCurrentDb[0] * 0.15 +
            adaptiveCurrentDb[1] * 0.22 +
            adaptiveCurrentDb[2] * 0.30 +
            adaptiveCurrentDb[3] * 0.22 +
            adaptiveCurrentDb[4] * 0.11

    private fun maybePublishAdaptiveDiagnostics(adaptiveAllowed: Boolean) {
        if (!adaptiveAllowed) {
            if (_liveDiagnostics.value.adaptiveFilterCount != 0) {
                publishDiagnosticsSnapshot()
            }
            return
        }
        var changed = false
        for (b in 0 until ADAPTIVE_BAND_COUNT) {
            val prev = lastPublishedAdaptiveDb[b]
            if (prev.isNaN() || abs(adaptiveCurrentDb[b] - prev) > 0.08) {
                changed = true
                break
            }
        }
        if (changed) {
            publishDiagnosticsSnapshot()
        }
    }

    private fun publishDiagnosticsSnapshot() {
        val snap = userSnapshot
        val eq = currentEqState
        val cfg = eq.adaptive
        val adaptiveActive = snap.enabled && adaptiveCapabilityEnabled && cfg.enabled
        val adaptiveCount = if (adaptiveActive) {
            var c = 0
            for (b in 0 until ADAPTIVE_BAND_COUNT) {
                if (abs(adaptiveCurrentDb[b]) > 0.05) c++
            }
            c
        } else 0

        for (b in 0 until ADAPTIVE_BAND_COUNT) {
            lastPublishedAdaptiveDb[b] = adaptiveCurrentDb[b]
        }

        val sr = configuredSampleRateHz.takeIf { it > 0 } ?: snap.sampleRate
        val enc = configuredEncoding
        val isProcActive = sr > 0 && (isActive || enc != C.ENCODING_INVALID)
        val totalFilters = if (snap.enabled) snap.activeUserFilterCount + adaptiveCount else 0
        val profile = AdaptiveGenreProfile.fromMetadataGenre(currentTrackGenre)

        val diag = EqualizerLiveDiagnostics(
            processorActive = isProcActive,
            eqEnabled = eq.enabled,
            sampleRateHz = sr,
            inputEncodingLabel = if (enc != C.ENCODING_INVALID) PcmFloatIo.encodingLabel(enc) else "Sin configurar",
            activeFilterCount = totalFilters,
            userFilterCount = if (snap.enabled) snap.activeUserFilterCount else 0,
            adaptiveFilterCount = adaptiveCount,
            adaptiveEnabled = adaptiveActive,
            adaptiveFrozen = adaptiveActive && cfg.frozen,
            adaptiveProfileName = profile.label,
            adaptiveBandOffsetsDb = List(ADAPTIVE_BAND_COUNT) { idx ->
                if (!adaptiveActive) 0f
                else ((adaptiveCurrentDb[idx] * 100.0).roundToInt() / 100.0f)
            },
            adaptiveCompensationDb = if (adaptiveActive) ((currentAdaptiveCompDb * 100.0).roundToInt() / 100.0f) else 0f
        )
        _liveDiagnostics.value = diag
        mirrorHost?.receiveForwardedDiagnostics(diag)
    }

    private fun computeSpectrumSnapshot(sampleRate: Int) {
        for (i in 0 until FFT_SIZE) {
            val ringIdx = (fftWriteIndex + i) and (FFT_SIZE - 1)
            fftReal[i] = fftRingBuffer[ringIdx] * HANN_WINDOW[i]
            fftImag[i] = 0.0
        }

        var j = 0
        for (i in 1 until FFT_SIZE) {
            var bit = FFT_SIZE shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tmpR = fftReal[i]
                fftReal[i] = fftReal[j]
                fftReal[j] = tmpR
            }
        }

        var len = 2
        while (len <= FFT_SIZE) {
            val half = len shr 1
            val angleStep = -2.0 * PI / len
            val wLenCos = cos(angleStep)
            val wLenSin = sin(angleStep)
            var start = 0
            while (start < FFT_SIZE) {
                var wCos = 1.0
                var wSin = 0.0
                for (k in 0 until half) {
                    val uR = fftReal[start + k]
                    val uI = fftImag[start + k]
                    val evenIdx = start + k + half
                    val tR = fftReal[evenIdx] * wCos - fftImag[evenIdx] * wSin
                    val tI = fftReal[evenIdx] * wSin + fftImag[evenIdx] * wCos
                    fftReal[evenIdx] = uR - tR
                    fftImag[evenIdx] = uI - tI
                    fftReal[start + k] = uR + tR
                    fftImag[start + k] = uI + tI
                    val nextCos = wCos * wLenCos - wSin * wLenSin
                    wSin = wCos * wLenSin + wSin * wLenCos
                    wCos = nextCos
                }
                start += len
            }
            len = len shl 1
        }

        val halfSize = FFT_SIZE / 2
        val invNorm = 2.0 / FFT_SIZE
        for (bin in 1 until halfSize) {
            val re = fftReal[bin]
            val im = fftImag[bin]
            fftMagnitudes[bin] = (sqrt(re * re + im * im) * invNorm).toFloat()
        }

        val minFreq = 45.0
        val maxFreq = min(18000.0, sampleRate * 0.46)
        val freqRatio = maxFreq / minFreq
        val nyquistBins = halfSize - 1

        // Alternar buffers preasignados para emitir nueva referencia a StateFlow sin asignaciones en audio thread
        val outBars = if (visUseBufferA) visBarsA else visBarsB
        visUseBufferA = !visUseBufferA

        for (bar in 0 until SPECTRUM_BAR_COUNT) {
            val fLow = minFreq * freqRatio.pow(bar.toDouble() / SPECTRUM_BAR_COUNT)
            val fHigh = minFreq * freqRatio.pow((bar + 1).toDouble() / SPECTRUM_BAR_COUNT)
            val binLow = ((fLow * FFT_SIZE) / sampleRate).toInt().coerceIn(1, nyquistBins)
            val binHigh = ((fHigh * FFT_SIZE) / sampleRate).toInt().coerceIn(binLow, nyquistBins)

            var peak = 0f
            for (b in binLow..binHigh) {
                if (fftMagnitudes[b] > peak) peak = fftMagnitudes[b]
            }
            val tilt = 1.0f + (bar.toFloat() / SPECTRUM_BAR_COUNT) * 0.75f
            val db = 20f * log10((peak * tilt).coerceAtLeast(1e-5f))
            val normalized = ((db + 54f) / 48f).coerceIn(0.03f, 1.0f)
            val smoothed = prevSpectrum[bar] * 0.28f + normalized * 0.72f
            prevSpectrum[bar] = smoothed
            outBars[bar] = smoothed
        }
        _visualizerBars.value = outBars
        mirrorHost?.receiveForwardedSpectrum(outBars, sampleRate)
    }

    companion object {
        const val FFT_SIZE = 256
        const val SPECTRUM_BAR_COUNT = 64

        private const val MAX_CHANNELS = 8
        private const val MAX_PARAMETRIC_BANDS = 31
        private const val BASIC_BASS_SLOT = 31
        private const val BASIC_MID_SLOT = 32
        private const val BASIC_TREBLE_SLOT = 33
        private const val BASS_BOOST_SLOT = 34
        private const val USER_SLOT_COUNT = 35
        private const val ADAPTIVE_BAND_COUNT = 5
        private const val ADAPTIVE_SLOT_START = 35
        private const val TOTAL_BIQUAD_SLOTS = USER_SLOT_COUNT + ADAPTIVE_BAND_COUNT

        private const val SMOOTH_BLOCK_SIZE = 16
        private const val GAIN_SMOOTH_TAU_SEC = 0.004
        private const val GAIN_SMOOTH_EPSILON_DB = 0.01
        private const val COEFF_EPSILON = 1e-7
        private const val ANALYZER_Q = 1.0
        private const val SILENCE_GATE_THRESHOLD = 1.5e-4
        private const val ADAPTIVE_CONTROL_STEP_FRAMES = 2048

        private val HANN_WINDOW = DoubleArray(FFT_SIZE) { i ->
            0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))
        }

        private fun dbToLinear(db: Float): Double = 10.0.pow(db.toDouble() / 20.0)

        private fun createFlatUserSnapshot(sampleRate: Int, state: EqState): UserEqFilterSnapshot =
            UserEqFilterSnapshot(
                sampleRate = sampleRate,
                enabled = state.enabled,
                userBandCount = state.bands.size.coerceAtMost(MAX_PARAMETRIC_BANDS),
                topologyKey = 0,
                activeUserFilterCount = 0,
                preampLinear = 1.0,
                leftGain = 1.0,
                rightGain = 1.0,
                widthFactor = 1.0,
                virtualizerActive = false,
                limiterActive = state.enabled && state.limiterEnabled,
                limiterThreshold = dbToLinear(state.limiterThresholdDb).coerceIn(0.3, 0.99),
                targetGainDb = DoubleArray(USER_SLOT_COUNT),
                slotSinW0 = DoubleArray(USER_SLOT_COUNT),
                slotCosW0 = DoubleArray(USER_SLOT_COUNT) { 1.0 },
                slotQ = DoubleArray(USER_SLOT_COUNT) { 1.0 },
                slotType = Array(USER_SLOT_COUNT) { BiquadFilterType.PEAKING },
                targetB0 = DoubleArray(USER_SLOT_COUNT) { 1.0 },
                targetB1 = DoubleArray(USER_SLOT_COUNT),
                targetB2 = DoubleArray(USER_SLOT_COUNT),
                targetA1 = DoubleArray(USER_SLOT_COUNT),
                targetA2 = DoubleArray(USER_SLOT_COUNT),
                slotNonUnity = BooleanArray(USER_SLOT_COUNT)
            )

        private fun createUserSnapshot(sampleRate: Int, state: EqState): UserEqFilterSnapshot {
            val targetGainDb = DoubleArray(USER_SLOT_COUNT)
            val slotSinW0 = DoubleArray(USER_SLOT_COUNT)
            val slotCosW0 = DoubleArray(USER_SLOT_COUNT) { 1.0 }
            val slotQ = DoubleArray(USER_SLOT_COUNT) { 1.0 }
            val slotType = Array(USER_SLOT_COUNT) { BiquadFilterType.PEAKING }
            val targetB0 = DoubleArray(USER_SLOT_COUNT) { 1.0 }
            val targetB1 = DoubleArray(USER_SLOT_COUNT)
            val targetB2 = DoubleArray(USER_SLOT_COUNT)
            val targetA1 = DoubleArray(USER_SLOT_COUNT)
            val targetA2 = DoubleArray(USER_SLOT_COUNT)
            val nonUnity = BooleanArray(USER_SLOT_COUNT)
            val bandCount = state.bands.size.coerceAtMost(MAX_PARAMETRIC_BANDS)
            val coeffs = DoubleArray(5)
            val fs = sampleRate.toDouble().coerceAtLeast(8000.0)
            var activeFilters = 0

            fun fillSlot(slot: Int, band: EqBandConfig) {
                val f0 = band.frequencyHz.toDouble().coerceIn(15.0, fs * 0.45)
                val w0 = 2.0 * PI * f0 / fs
                slotSinW0[slot] = sin(w0)
                slotCosW0[slot] = cos(w0)
                slotQ[slot] = band.qFactor.toDouble().coerceIn(0.25, 12.0)
                slotType[slot] = band.filterType
                val effectiveGain = if (state.enabled && band.frequencyHz < sampleRate * 0.48f) band.gainDb.toDouble() else 0.0
                targetGainDb[slot] = effectiveGain
                if (state.enabled && abs(effectiveGain) > 0.05 && band.frequencyHz < sampleRate * 0.48f) {
                    computeBiquadCoeffsFromTrigInto(
                        sinW0 = slotSinW0[slot],
                        cosW0 = slotCosW0[slot],
                        qFactor = slotQ[slot],
                        filterType = slotType[slot],
                        gainDb = effectiveGain,
                        out = coeffs
                    )
                    targetB0[slot] = coeffs[0]
                    targetB1[slot] = coeffs[1]
                    targetB2[slot] = coeffs[2]
                    targetA1[slot] = coeffs[3]
                    targetA2[slot] = coeffs[4]
                    nonUnity[slot] = true
                    activeFilters++
                }
            }

            // Cascada obligatoria SIEMPRE: bandas paramétricas + básicos (graves, medios, agudos) + bass boost,
            // sin depender de EqMode (BASIC / ADVANCED).
            for (i in 0 until bandCount) {
                fillSlot(i, state.bands[i])
            }
            fillSlot(BASIC_BASS_SLOT, EqBandConfig(0, 110f, state.basicBassDb, 0.707f, BiquadFilterType.LOW_SHELF))
            fillSlot(BASIC_MID_SLOT, EqBandConfig(1, 1000f, state.basicMidDb, 0.9f, BiquadFilterType.PEAKING))
            fillSlot(BASIC_TREBLE_SLOT, EqBandConfig(2, 7500f, state.basicTrebleDb, 0.707f, BiquadFilterType.HIGH_SHELF))

            val bbGain = if (state.enabled && state.bassBoostPercent > 0) (state.bassBoostPercent / 100f) * 9.0f else 0f
            fillSlot(BASS_BOOST_SLOT, EqBandConfig(99, 80f, bbGain, 0.707f, BiquadFilterType.LOW_SHELF))

            val topologyKey = (sampleRate * 397) xor (bandCount + 1)
            return UserEqFilterSnapshot(
                sampleRate = sampleRate,
                enabled = state.enabled,
                userBandCount = bandCount,
                topologyKey = topologyKey,
                activeUserFilterCount = activeFilters,
                preampLinear = if (state.enabled) dbToLinear(state.preampDb) else 1.0,
                leftGain = if (state.enabled && state.balanceLr > 0f) (1f - state.balanceLr).toDouble() else 1.0,
                rightGain = if (state.enabled && state.balanceLr < 0f) (1f + state.balanceLr).toDouble() else 1.0,
                widthFactor = if (state.enabled) 1.0 + (state.virtualizerPercent / 100.0) * 0.85 else 1.0,
                virtualizerActive = state.enabled && state.virtualizerPercent > 0,
                limiterActive = state.enabled && state.limiterEnabled,
                limiterThreshold = dbToLinear(state.limiterThresholdDb).coerceIn(0.3, 0.99),
                targetGainDb = targetGainDb,
                slotSinW0 = slotSinW0,
                slotCosW0 = slotCosW0,
                slotQ = slotQ,
                slotType = slotType,
                targetB0 = targetB0,
                targetB1 = targetB1,
                targetB2 = targetB2,
                targetA1 = targetA1,
                targetA2 = targetA2,
                slotNonUnity = nonUnity
            )
        }

        private fun computeBandpassCoeffs(f0: Double, q: Double, fs: Double, out: DoubleArray) {
            val w0 = 2.0 * PI * f0 / fs
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2.0 * q)
            val a0 = 1.0 + alpha
            out[0] = alpha / a0
            out[1] = 0.0
            out[2] = -alpha / a0
            out[3] = (-2.0 * cosW0) / a0
            out[4] = (1.0 - alpha) / a0
        }

        private fun computeBiquadCoeffsInto(
            frequencyHz: Double,
            gainDb: Double,
            qFactor: Double,
            filterType: BiquadFilterType,
            sampleRate: Int,
            out: DoubleArray
        ) {
            val fs = sampleRate.toDouble().coerceAtLeast(8000.0)
            val f0 = frequencyHz.coerceIn(15.0, fs * 0.45)
            val w0 = 2.0 * PI * f0 / fs
            computeBiquadCoeffsFromTrigInto(
                sinW0 = sin(w0),
                cosW0 = cos(w0),
                qFactor = qFactor.coerceIn(0.25, 12.0),
                filterType = filterType,
                gainDb = gainDb,
                out = out
            )
        }

        private fun computeBiquadCoeffsFromTrigInto(
            sinW0: Double,
            cosW0: Double,
            qFactor: Double,
            filterType: BiquadFilterType,
            gainDb: Double,
            out: DoubleArray
        ) {
            val a = 10.0.pow(gainDb / 40.0)
            val q = qFactor.coerceIn(0.25, 12.0)

            var b0 = 1.0
            var b1 = 0.0
            var b2 = 0.0
            var a0 = 1.0
            var a1 = 0.0
            var a2 = 0.0

            when (filterType) {
                BiquadFilterType.PEAKING -> {
                    val alpha = sinW0 / (2.0 * q)
                    b0 = 1.0 + alpha * a
                    b1 = -2.0 * cosW0
                    b2 = 1.0 - alpha * a
                    a0 = 1.0 + alpha / a
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha / a
                }
                BiquadFilterType.LOW_SHELF -> {
                    val alpha = sinW0 / 2.0 * sqrt((a + 1.0 / a) * (1.0 / 0.9 - 1.0) + 2.0)
                    val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                    b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                    b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                    b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                    a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                    a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                    a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
                }
                BiquadFilterType.HIGH_SHELF -> {
                    val alpha = sinW0 / 2.0 * sqrt((a + 1.0 / a) * (1.0 / 0.9 - 1.0) + 2.0)
                    val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                    b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                    b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                    b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                    a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                    a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                    a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
                }
            }

            out[0] = b0 / a0
            out[1] = b1 / a0
            out[2] = b2 / a0
            out[3] = a1 / a0
            out[4] = a2 / a0
        }

        private data class ResponseBiquad(
            val b0: Double,
            val b1: Double,
            val b2: Double,
            val a1: Double,
            val a2: Double
        )

        /**
         * Calcula la respuesta en frecuencia en cascada del EQ del usuario (bandas + básicos + bass boost) en dB.
         */
        fun computeFrequencyResponseDb(
            state: EqState,
            frequenciesHz: FloatArray,
            sampleRate: Int = 96000
        ): FloatArray {
            if (!state.enabled) return FloatArray(frequenciesHz.size) { 0f }

            val allBands = ArrayList<EqBandConfig>(state.bands.size + 4).apply {
                addAll(state.bands)
                add(EqBandConfig(0, 110f, state.basicBassDb, 0.707f, BiquadFilterType.LOW_SHELF))
                add(EqBandConfig(1, 1000f, state.basicMidDb, 0.9f, BiquadFilterType.PEAKING))
                add(EqBandConfig(2, 7500f, state.basicTrebleDb, 0.707f, BiquadFilterType.HIGH_SHELF))
                if (state.bassBoostPercent > 0) {
                    add(
                        EqBandConfig(
                            99,
                            80f,
                            (state.bassBoostPercent / 100f) * 9.0f,
                            0.707f,
                            BiquadFilterType.LOW_SHELF
                        )
                    )
                }
            }

            val scratch = DoubleArray(5)
            val coeffs = allBands
                .filter { abs(it.gainDb) > 0.01f && it.frequencyHz < sampleRate * 0.48f }
                .map { band ->
                    computeBiquadCoeffsInto(
                        band.frequencyHz.toDouble(),
                        band.gainDb.toDouble(),
                        band.qFactor.toDouble(),
                        band.filterType,
                        sampleRate,
                        scratch
                    )
                    ResponseBiquad(scratch[0], scratch[1], scratch[2], scratch[3], scratch[4])
                }

            return evaluateBiquadsResponse(coeffs, state.preampDb.toDouble(), frequenciesHz, sampleRate)
        }

        /**
         * Calcula la curva de corrección adaptativa de 5 bandas (+ compensación de ganancia) en dB para la gráfica.
         */
        fun computeAdaptiveResponseDb(
            bandOffsetsDb: List<Float>,
            compensationDb: Float,
            frequenciesHz: FloatArray,
            sampleRate: Int = 96000
        ): FloatArray {
            if (bandOffsetsDb.isEmpty()) return FloatArray(frequenciesHz.size) { 0f }
            val scratch = DoubleArray(5)
            val coeffs = ArrayList<ResponseBiquad>(ADAPTIVE_BAND_COUNT)
            for (b in 0 until min(bandOffsetsDb.size, ADAPTIVE_BAND_COUNT)) {
                val gain = bandOffsetsDb[b].coerceIn(-AdaptiveEqBands.MAX_CORRECTION_DB, AdaptiveEqBands.MAX_CORRECTION_DB)
                if (abs(gain) > 0.01f) {
                    computeBiquadCoeffsInto(
                        AdaptiveEqBands.BAND_FREQUENCIES_HZ[b].toDouble(),
                        gain.toDouble(),
                        AdaptiveEqBands.BAND_Q_FACTORS[b].toDouble(),
                        AdaptiveEqBands.BAND_FILTER_TYPES[b],
                        sampleRate,
                        scratch
                    )
                    coeffs += ResponseBiquad(scratch[0], scratch[1], scratch[2], scratch[3], scratch[4])
                }
            }
            return evaluateBiquadsResponse(coeffs, compensationDb.toDouble(), frequenciesHz, sampleRate)
        }

        private fun evaluateBiquadsResponse(
            coeffs: List<ResponseBiquad>,
            offsetDb: Double,
            frequenciesHz: FloatArray,
            sampleRate: Int
        ): FloatArray {
            return FloatArray(frequenciesHz.size) { idx ->
                val f = frequenciesHz[idx].toDouble()
                val w = 2.0 * PI * f / sampleRate.toDouble()
                val cosW = cos(w)
                val sinW = sin(w)
                val cos2W = cos(2.0 * w)
                val sin2W = sin(2.0 * w)

                var totalDb = offsetDb
                for (c in coeffs) {
                    val numRe = c.b0 + c.b1 * cosW + c.b2 * cos2W
                    val numIm = -(c.b1 * sinW + c.b2 * sin2W)
                    val denRe = 1.0 + c.a1 * cosW + c.a2 * cos2W
                    val denIm = -(c.a1 * sinW + c.a2 * sin2W)
                    val magSq = (numRe * numRe + numIm * numIm) /
                        (denRe * denRe + denIm * denIm).coerceAtLeast(1e-12)
                    totalDb += 10.0 * log10(magSq.coerceAtLeast(1e-12))
                }
                totalDb.toFloat().coerceIn(-18f, 18f)
            }
        }
    }
}
