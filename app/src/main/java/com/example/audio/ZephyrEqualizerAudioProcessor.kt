package com.example.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.model.BiquadFilterType
import com.example.model.EqBandConfig
import com.example.model.EqMode
import com.example.model.EqState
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
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Procesador DSP propietario de Media3 en coma flotante de 32 bits (PCM Float).
 *
 * Implementa:
 * - Filtros Biquad IIR en cascada (cálculo de coeficientes en Double, audio en Float 32-bit)
 * - Soporte de hasta 31 bandas paramétricas (Frecuencia, Ganancia, Q) + modo básico
 * - Refuerzo de graves (Low-Shelf 80 Hz)
 * - Virtualizer estéreo (matriz Mid/Side)
 * - Preamp, Balance L/R y Limitador anti-clipping
 * - Tapping ligero sin asignaciones para el visualizador de espectro en tiempo real
 */
@OptIn(UnstableApi::class)
class ZephyrEqualizerAudioProcessor : BaseAudioProcessor() {

    private data class BiquadCoeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    )

    private class BiquadState(maxChannels: Int = 8) {
        val z1 = DoubleArray(maxChannels)
        val z2 = DoubleArray(maxChannels)

        fun reset() {
            z1.fill(0.0)
            z2.fill(0.0)
        }
    }

    @Volatile
    private var currentEqState: EqState = EqState()

    @Volatile
    private var activeCoeffs: Array<BiquadCoeffs> = emptyArray()

    @Volatile
    private var activeBassBoostCoeffs: BiquadCoeffs? = null

    @Volatile
    private var fadeGainLinear: Float = 1.0f

    private var activeStates: Array<BiquadState> = emptyArray()
    private var bassBoostState = BiquadState()
    private var limiterEnvelope = 1.0

    // Buffer de visualización FFT de 64 bandas logarítmicas (0f..1f) actualizado sin allocs en el loop PCM
    private val _visualizerBars = MutableStateFlow(FloatArray(SPECTRUM_BAR_COUNT))
    val visualizerBars: StateFlow<FloatArray> = _visualizerBars.asStateFlow()

    private val _activeSampleRateHz = MutableStateFlow(0)
    val activeSampleRateHz: StateFlow<Int> = _activeSampleRateHz.asStateFlow()

    private var visFrameCounter = 0
    private val fftRingBuffer = FloatArray(FFT_SIZE)
    private var fftWriteIndex = 0
    private val fftReal = DoubleArray(FFT_SIZE)
    private val fftImag = DoubleArray(FFT_SIZE)
    private val fftMagnitudes = FloatArray(FFT_SIZE / 2)
    private val prevSpectrum = FloatArray(SPECTRUM_BAR_COUNT) { 0.03f }

    fun updateEqState(newState: EqState) {
        currentEqState = newState
        recomputeCoefficients(inputAudioFormat.sampleRate)
    }

    fun setFadeGain(gain: Float) {
        fadeGainLinear = gain.coerceIn(0f, 1f)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_FLOAT &&
            encoding != C.ENCODING_PCM_16BIT &&
            encoding != C.ENCODING_PCM_24BIT &&
            encoding != C.ENCODING_PCM_32BIT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }

        _activeSampleRateHz.value = inputAudioFormat.sampleRate
        recomputeCoefficients(inputAudioFormat.sampleRate)

        // Salimos siempre en PCM Float de 32 bits conservando la frecuencia de muestreo original (sin remuestreo)
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
    }

    override fun onFlush() {
        activeStates.forEach { it.reset() }
        bassBoostState.reset()
        limiterEnvelope = 1.0
    }

    override fun onReset() {
        activeStates = emptyArray()
        bassBoostState.reset()
        limiterEnvelope = 1.0
        fftRingBuffer.fill(0f)
        fftWriteIndex = 0
        prevSpectrum.fill(0.03f)
        _visualizerBars.value = FloatArray(SPECTRUM_BAR_COUNT)
    }

    private fun recomputeCoefficients(sampleRate: Int) {
        if (sampleRate <= 0) return
        val state = currentEqState
        val bandsToBuild: List<EqBandConfig> = if (state.mode == EqMode.BASIC) {
            listOf(
                EqBandConfig(0, 110f, state.basicBassDb, 0.707f, BiquadFilterType.LOW_SHELF),
                EqBandConfig(1, 1000f, state.basicMidDb, 0.9f, BiquadFilterType.PEAKING),
                EqBandConfig(2, 7500f, state.basicTrebleDb, 0.707f, BiquadFilterType.HIGH_SHELF)
            )
        } else {
            state.bands
        }

        val coeffsList = bandsToBuild
            .filter { abs(it.gainDb) > 0.05f && it.frequencyHz < sampleRate * 0.48f }
            .map { buildBiquad(it, sampleRate) }
            .toTypedArray()

        activeCoeffs = coeffsList
        if (activeStates.size != coeffsList.size) {
            activeStates = Array(coeffsList.size) { BiquadState(8) }
        }

        activeBassBoostCoeffs = if (state.bassBoostPercent > 0) {
            val db = (state.bassBoostPercent / 100f) * 9.0f
            buildBiquad(
                EqBandConfig(99, 80f, db, 0.707f, BiquadFilterType.LOW_SHELF),
                sampleRate
            )
        } else {
            null
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val inEncoding = inputAudioFormat.encoding
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val bytesPerInputSample = when (inEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }

        val frameCount = remaining / (bytesPerInputSample * channels)
        if (frameCount <= 0) return

        val outBytes = frameCount * channels * 4
        val output = replaceOutputBuffer(outBytes).order(ByteOrder.LITTLE_ENDIAN)
        val src = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)

        val eq = currentEqState
        val coeffs = activeCoeffs
        val states = activeStates
        val bassCoeff = activeBassBoostCoeffs
        val preampLinear = if (eq.enabled) dbToLinear(eq.preampDb) else 1.0
        val fade = fadeGainLinear.toDouble()
        val leftGain = (if (eq.balanceLr > 0f) 1f - eq.balanceLr else 1f).toDouble()
        val rightGain = (if (eq.balanceLr < 0f) 1f + eq.balanceLr else 1f).toDouble()
        val widthFactor = 1.0 + (eq.virtualizerPercent / 100.0) * 0.85
        val limiterThreshold = dbToLinear(eq.limiterThresholdDb).coerceIn(0.3, 0.99)
        val limiterActive = eq.enabled && eq.limiterEnabled

        val frameSamples = DoubleArray(channels)

        for (frame in 0 until frameCount) {
            for (ch in 0 until channels) {
                var s = when (inEncoding) {
                    C.ENCODING_PCM_FLOAT -> src.float.toDouble()
                    C.ENCODING_PCM_16BIT -> src.short.toDouble() / 32768.0
                    C.ENCODING_PCM_24BIT -> {
                        val b0 = src.get().toInt() and 0xFF
                        val b1 = src.get().toInt() and 0xFF
                        val b2 = src.get().toInt()
                        val v = (b2 shl 16) or (b1 shl 8) or b0
                        v.toDouble() / 8388608.0
                    }
                    C.ENCODING_PCM_32BIT -> src.int.toDouble() / 2147483648.0
                    else -> 0.0
                }

                if (eq.enabled) {
                    s *= preampLinear

                    // Cascada de filtros Biquad IIR (Direct Form II Transposed)
                    val safeCh = ch.coerceAtMost(7)
                    for (i in coeffs.indices) {
                        if (i < states.size) {
                            val c = coeffs[i]
                            val st = states[i]
                            val y = c.b0 * s + st.z1[safeCh]
                            st.z1[safeCh] = c.b1 * s - c.a1 * y + st.z2[safeCh]
                            st.z2[safeCh] = c.b2 * s - c.a2 * y
                            s = y
                        }
                    }

                    // Bass Boost dedicado
                    if (bassCoeff != null) {
                        val y = bassCoeff.b0 * s + bassBoostState.z1[safeCh]
                        bassBoostState.z1[safeCh] = bassCoeff.b1 * s - bassCoeff.a1 * y + bassBoostState.z2[safeCh]
                        bassBoostState.z2[safeCh] = bassCoeff.b2 * s - bassCoeff.a2 * y
                        s = y
                    }
                }

                frameSamples[ch] = s
            }

            // Virtualizer estéreo Mid/Side + Balance L/R
            if (channels == 2) {
                var l = frameSamples[0]
                var r = frameSamples[1]
                if (eq.enabled && eq.virtualizerPercent > 0) {
                    val mid = 0.5 * (l + r)
                    val side = 0.5 * (l - r) * widthFactor
                    l = mid + side
                    r = mid - side
                }
                if (eq.enabled) {
                    l *= leftGain
                    r *= rightGain
                }
                frameSamples[0] = l
                frameSamples[1] = r
            }

            // Limitador suave anti-clipping + crossfade + tapping mono para FFT
            var monoSum = 0.0
            for (ch in 0 until channels) {
                var sample = frameSamples[ch] * fade
                if (limiterActive) {
                    val absS = abs(sample)
                    if (absS > limiterThreshold) {
                        val targetGain = limiterThreshold / absS
                        limiterEnvelope = min(limiterEnvelope, targetGain)
                    } else {
                        limiterEnvelope = limiterEnvelope + (1.0 - limiterEnvelope) * 0.002
                    }
                    sample *= limiterEnvelope
                    if (abs(sample) > 0.995) {
                        sample = tanh(sample)
                    }
                }
                monoSum += sample
                output.putFloat(sample.toFloat().coerceIn(-1.0f, 1.0f))
            }

            fftRingBuffer[fftWriteIndex] = (monoSum / channels).toFloat()
            fftWriteIndex = (fftWriteIndex + 1) and (FFT_SIZE - 1)
        }

        visFrameCounter++
        if (visFrameCounter >= 2) {
            visFrameCounter = 0
            computeSpectrumSnapshot()
        }

        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    private fun computeSpectrumSnapshot() {
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(44100)
        // Copiar anillo aplicando ventana de Hann precalculada
        for (i in 0 until FFT_SIZE) {
            val ringIdx = (fftWriteIndex + i) and (FFT_SIZE - 1)
            fftReal[i] = fftRingBuffer[ringIdx] * HANN_WINDOW[i]
            fftImag[i] = 0.0
        }

        // Bit-reversal + FFT radix-2 iterativa in-place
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
            val mag = sqrt(re * re + im * im) * invNorm
            fftMagnitudes[bin] = mag.toFloat()
        }

        val minFreq = 45.0
        val maxFreq = min(18000.0, sampleRate * 0.46)
        val freqRatio = maxFreq / minFreq
        val nyquistBins = halfSize - 1
        val outBars = FloatArray(SPECTRUM_BAR_COUNT)

        for (bar in 0 until SPECTRUM_BAR_COUNT) {
            val fLow = minFreq * freqRatio.pow(bar.toDouble() / SPECTRUM_BAR_COUNT)
            val fHigh = minFreq * freqRatio.pow((bar + 1).toDouble() / SPECTRUM_BAR_COUNT)
            val binLow = ((fLow * FFT_SIZE) / sampleRate).toInt().coerceIn(1, nyquistBins)
            val binHigh = ((fHigh * FFT_SIZE) / sampleRate).toInt().coerceIn(binLow, nyquistBins)

            var peak = 0f
            for (b in binLow..binHigh) {
                if (fftMagnitudes[b] > peak) peak = fftMagnitudes[b]
            }
            // Escala perceptual log-dB con ligero realce en medios-agudos (estilo CAVA)
            val tilt = 1.0f + (bar.toFloat() / SPECTRUM_BAR_COUNT) * 0.75f
            val db = 20f * log10((peak * tilt).coerceAtLeast(1e-5f))
            val normalized = ((db + 54f) / 48f).coerceIn(0.03f, 1.0f)
            val smoothed = prevSpectrum[bar] * 0.28f + normalized * 0.72f
            prevSpectrum[bar] = smoothed
            outBars[bar] = smoothed
        }
        _visualizerBars.value = outBars
    }

    companion object {
        const val FFT_SIZE = 256
        const val SPECTRUM_BAR_COUNT = 64

        private val HANN_WINDOW = DoubleArray(FFT_SIZE) { i ->
            0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))
        }

        private fun dbToLinear(db: Float): Double = 10.0.pow(db.toDouble() / 20.0)

        private fun buildBiquad(band: EqBandConfig, sampleRate: Int): BiquadCoeffs {
            val fs = sampleRate.toDouble().coerceAtLeast(8000.0)
            val f0 = band.frequencyHz.toDouble().coerceIn(15.0, fs * 0.45)
            val a = 10.0.pow(band.gainDb.toDouble() / 40.0)
            val w0 = 2.0 * PI * f0 / fs
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val q = band.qFactor.toDouble().coerceIn(0.25, 12.0)

            var b0 = 1.0
            var b1 = 0.0
            var b2 = 0.0
            var a0 = 1.0
            var a1 = 0.0
            var a2 = 0.0

            when (band.filterType) {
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

            return BiquadCoeffs(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0
            )
        }

        /**
         * Calcula la respuesta en frecuencia combinada (en dB) para la gráfica en tiempo real.
         */
        fun computeFrequencyResponseDb(
            state: EqState,
            frequenciesHz: FloatArray,
            sampleRate: Int = 96000
        ): FloatArray {
            if (!state.enabled) return FloatArray(frequenciesHz.size) { 0f }
            val bands = if (state.mode == EqMode.BASIC) {
                listOf(
                    EqBandConfig(0, 110f, state.basicBassDb, 0.707f, BiquadFilterType.LOW_SHELF),
                    EqBandConfig(1, 1000f, state.basicMidDb, 0.9f, BiquadFilterType.PEAKING),
                    EqBandConfig(2, 7500f, state.basicTrebleDb, 0.707f, BiquadFilterType.HIGH_SHELF)
                )
            } else {
                state.bands
            }

            val allBands = if (state.bassBoostPercent > 0) {
                bands + EqBandConfig(
                    99,
                    80f,
                    (state.bassBoostPercent / 100f) * 9.0f,
                    0.707f,
                    BiquadFilterType.LOW_SHELF
                )
            } else {
                bands
            }

            val coeffs = allBands
                .filter { abs(it.gainDb) > 0.01f }
                .map { buildBiquad(it, sampleRate) }

            return FloatArray(frequenciesHz.size) { idx ->
                val f = frequenciesHz[idx].toDouble()
                val w = 2.0 * PI * f / sampleRate.toDouble()
                val cosW = cos(w)
                val sinW = sin(w)
                val cos2W = cos(2.0 * w)
                val sin2W = sin(2.0 * w)

                var totalDb = state.preampDb.toDouble()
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
