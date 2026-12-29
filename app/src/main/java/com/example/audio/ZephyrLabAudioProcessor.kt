package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.model.LufsTelemetry
import com.example.model.ZephyrLabSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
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

data class OfflineLufsReport(
    val integratedLufs: Float,
    val shortTermMaxLufs: Float,
    val momentaryMaxLufs: Float,
    val truePeakDbTp: Float,
    val dynamicRangeLu: Float,
    val sampleRateHz: Int,
    val channelCount: Int,
    val durationMs: Long
)

internal class BiquadKFilter {
    var b0 = 1.0
    var b1 = 0.0
    var b2 = 0.0
    var a1 = 0.0
    var a2 = 0.0
    private var z1 = 0.0
    private var z2 = 0.0

    fun setCoeffs(b0: Double, b1: Double, b2: Double, a1: Double, a2: Double) {
        this.b0 = b0
        this.b1 = b1
        this.b2 = b2
        this.a1 = a1
        this.a2 = a2
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }
}

/**
 * Medidor ITU-R BS.1770-4 K-weighted LUFS + True Peak sin asignaciones en la ruta crítica.
 */
internal class Bs1770LufsMeter(private var sampleRateHz: Int = 48000, private var channelCount: Int = 2) {
    private val maxChannels = PcmFloatIo.MAX_CHANNELS
    private val stage1 = Array(maxChannels) { BiquadKFilter() }
    private val stage2 = Array(maxChannels) { BiquadKFilter() }

    private var samplesPer100Ms = 4800
    private var blockSampleCounter = 0
    private val blockEnergyPerCh = DoubleArray(maxChannels)

    // Ventana circular de bloques de 100ms: 30 bloques = 3.0s (Short-term), 4 bloques = 400ms (Momentary)
    private val stRing = DoubleArray(30)
    private var stRingIdx = 0
    private var stRingCount = 0

    // Histograma para gating relativo ITU-R BS.1770-4 (-70 a +10 LUFS en pasos de 0.5 LU)
    private val binCount = 160
    private val binSums = DoubleArray(binCount)
    private val binCounts = IntArray(binCount)

    private var momentaryLufs = -70f
    private var shortTermLufs = -70f
    private var shortTermMaxLufs = -70f
    private var momentaryMaxLufs = -70f
    private var integratedLufs = -70f
    private var maxSamplePeak = 1e-6f
    private val prevSamples = FloatArray(maxChannels)

    init {
        configure(sampleRateHz, channelCount)
    }

    fun configure(sampleRate: Int, channels: Int) {
        val sr = sampleRate.coerceIn(8000, 384000).toDouble()
        sampleRateHz = sr.toInt()
        channelCount = channels.coerceIn(1, maxChannels)
        samplesPer100Ms = (sr * 0.1).toInt().coerceAtLeast(128)

        // Etapa 1: High-shelf K-weighting (+4 dB @ 1681.97 Hz, Q = 0.707175)
        val db = 3.999843853973347
        val f0 = 1681.974450955533
        val q1 = 0.7071752369554196
        val k1 = kotlin.math.tan(PI * f0 / sr)
        val vh = 10.0.pow(db / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val a0_1 = 1.0 + k1 / q1 + k1 * k1
        val s1b0 = (vh + vb * k1 / q1 + k1 * k1) / a0_1
        val s1b1 = 2.0 * (k1 * k1 - vh) / a0_1
        val s1b2 = (vh - vb * k1 / q1 + k1 * k1) / a0_1
        val s1a1 = 2.0 * (k1 * k1 - 1.0) / a0_1
        val s1a2 = (1.0 - k1 / q1 + k1 * k1) / a0_1

        // Etapa 2: RLB High-pass @ 38.1354 Hz, Q = 0.500327
        val f2 = 38.13547087602444
        val q2 = 0.5003270373238773
        val k2 = kotlin.math.tan(PI * f2 / sr)
        val a0_2 = 1.0 + k2 / q2 + k2 * k2
        val s2b0 = 1.0 / a0_2
        val s2b1 = -2.0 / a0_2
        val s2b2 = 1.0 / a0_2
        val s2a1 = 2.0 * (k2 * k2 - 1.0) / a0_2
        val s2a2 = (1.0 - k2 / q2 + k2 * k2) / a0_2

        for (c in 0 until maxChannels) {
            stage1[c].setCoeffs(s1b0, s1b1, s1b2, s1a1, s1a2)
            stage2[c].setCoeffs(s2b0, s2b1, s2b2, s2a1, s2a2)
        }
        reset()
    }

    fun reset() {
        for (c in 0 until maxChannels) {
            stage1[c].reset()
            stage2[c].reset()
            blockEnergyPerCh[c] = 0.0
            prevSamples[c] = 0f
        }
        blockSampleCounter = 0
        stRing.fill(0.0)
        stRingIdx = 0
        stRingCount = 0
        binSums.fill(0.0)
        binCounts.fill(0)
        momentaryLufs = -70f
        shortTermLufs = -70f
        shortTermMaxLufs = -70f
        momentaryMaxLufs = -70f
        integratedLufs = -70f
        maxSamplePeak = 1e-6f
    }

    fun pushFrame(samples: FloatArray, activeChannels: Int) {
        val chCount = activeChannels.coerceIn(1, maxChannels)
        for (ch in 0 until chCount) {
            val s = samples[ch]
            val absS = abs(s)
            if (absS > maxSamplePeak) maxSamplePeak = absS
            // Estimación inter-sample peak 2x por interpolación Hermite/media cuadrática ligera
            val mid = 0.5f * (prevSamples[ch] + s)
            val absMid = abs(mid)
            if (absMid > maxSamplePeak) maxSamplePeak = absMid
            prevSamples[ch] = s

            val k1 = stage1[ch].process(s.toDouble())
            val k2 = stage2[ch].process(k1)
            blockEnergyPerCh[ch] += k2 * k2
        }

        blockSampleCounter++
        if (blockSampleCounter >= samplesPer100Ms) {
            commit100MsBlock(chCount)
        }
    }

    private fun commit100MsBlock(chCount: Int) {
        val invN = 1.0 / blockSampleCounter.coerceAtLeast(1)
        var weightedEnergy = 0.0
        for (ch in 0 until chCount) {
            val weight = if (ch == 3 || ch == 4) 1.41 else 1.0
            weightedEnergy += weight * (blockEnergyPerCh[ch] * invN)
            blockEnergyPerCh[ch] = 0.0
        }
        blockSampleCounter = 0

        stRing[stRingIdx] = weightedEnergy
        stRingIdx = (stRingIdx + 1) % 30
        if (stRingCount < 30) stRingCount++

        // Momentary = últimos 4 bloques (400ms)
        val mCount = min(4, stRingCount)
        var mSum = 0.0
        for (i in 0 until mCount) {
            val idx = (stRingIdx - 1 - i + 30) % 30
            mSum += stRing[idx]
        }
        val mMean = mSum / mCount.coerceAtLeast(1)
        momentaryLufs = energyToLufs(mMean)
        if (momentaryLufs > momentaryMaxLufs) momentaryMaxLufs = momentaryLufs

        // Short-term = últimos 30 bloques (3.0s)
        var stSum = 0.0
        for (i in 0 until stRingCount) {
            stSum += stRing[i]
        }
        val stMean = stSum / stRingCount.coerceAtLeast(1)
        shortTermLufs = energyToLufs(stMean)
        if (shortTermLufs > shortTermMaxLufs) shortTermMaxLufs = shortTermLufs

        // Gating BS.1770-4 sobre bloques de 400ms
        if (mCount == 4 && momentaryLufs > -70f) {
            val bin = ((momentaryLufs + 70f) * 2f).toInt().coerceIn(0, binCount - 1)
            binSums[bin] += mMean
            binCounts[bin] += 1
            integratedLufs = computeGatedIntegrated()
        }
    }

    private fun computeGatedIntegrated(): Float {
        var absSum = 0.0
        var absCount = 0
        for (i in 0 until binCount) {
            if (binCounts[i] > 0) {
                absSum += binSums[i]
                absCount += binCounts[i]
            }
        }
        if (absCount == 0) return -70f
        val absLufs = energyToLufs(absSum / absCount)
        val relGateLufs = absLufs - 10f
        val minBin = ((relGateLufs + 70f) * 2f).toInt().coerceIn(0, binCount - 1)

        var relSum = 0.0
        var relCount = 0
        for (i in minBin until binCount) {
            if (binCounts[i] > 0) {
                relSum += binSums[i]
                relCount += binCounts[i]
            }
        }
        return if (relCount > 0) energyToLufs(relSum / relCount) else absLufs
    }

    private fun energyToLufs(energy: Double): Float {
        if (energy <= 1e-12) return -70f
        return (-0.691 + 10.0 * log10(energy)).toFloat().coerceIn(-70f, 12f)
    }

    fun snapshot(
        leftPeak: Float,
        rightPeak: Float,
        leftRms: Float,
        rightRms: Float,
        convolverActive: Boolean,
        irSamples: Int,
        irSampleRate: Int
    ): LufsTelemetry {
        val tpDb = (20.0 * log10(max(maxSamplePeak.toDouble(), 1e-6))).toFloat().coerceIn(-70f, 6f)
        return LufsTelemetry(
            momentaryLufs = momentaryLufs,
            shortTermLufs = shortTermLufs,
            integratedLufs = integratedLufs,
            truePeakDbTp = tpDb,
            leftPeak = leftPeak,
            rightPeak = rightPeak,
            leftRms = leftRms,
            rightRms = rightRms,
            convolverActive = convolverActive,
            irSampleCount = irSamples,
            irSampleRateHz = irSampleRate
        )
    }

    fun buildOfflineReport(durationMs: Long): OfflineLufsReport {
        val tpDb = (20.0 * log10(max(maxSamplePeak.toDouble(), 1e-6))).toFloat().coerceIn(-70f, 6f)
        val dr = (shortTermMaxLufs - integratedLufs).coerceIn(0f, 36f)
        return OfflineLufsReport(
            integratedLufs = integratedLufs,
            shortTermMaxLufs = shortTermMaxLufs,
            momentaryMaxLufs = momentaryMaxLufs,
            truePeakDbTp = tpDb,
            dynamicRangeLu = dr,
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            durationMs = durationMs
        )
    }
}

internal object Radix2Fft {
    fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        val dir = if (inverse) 1.0 else -1.0
        while (len <= n) {
            val half = len shr 1
            val ang = dir * 2.0 * PI / len
            val wLenRe = cos(ang)
            val wLenIm = sin(ang)
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) {
            val invN = 1.0 / n
            for (i in 0 until n) {
                re[i] *= invN
                im[i] *= invN
            }
        }
    }
}

internal class PreparedImpulseResponse(
    val name: String,
    val sampleRateHz: Int,
    val totalSamples: Int,
    val partitionCount: Int,
    val irPartLRe: Array<DoubleArray>,
    val irPartLIm: Array<DoubleArray>,
    val irPartRRe: Array<DoubleArray>,
    val irPartRIm: Array<DoubleArray>,
    val rawLeft: FloatArray,
    val rawRight: FloatArray
)

/**
 * Demuvys Lab AudioProcessor (32-bit float):
 * 1) Convolucionador FFT particionado por bloques para respuestas al impulso (.wav IR o presets sintéticos).
 * 2) Análisis en vivo ITU-R BS.1770-4 LUFS, True Peak, VU L/R y tap PCM para visualizadores experimentales.
 */
@OptIn(UnstableApi::class)
class ZephyrLabAudioProcessor : BaseAudioProcessor() {

    companion object {
        const val BLOCK_SIZE = 512
        const val FFT_SIZE = 1024
        const val MAX_PARTITIONS = 24 // Hasta 12,288 muestras (~256ms @ 48kHz)
        const val WAVEFORM_TAP_SIZE = 128
    }

    @Volatile
    private var labSettings: ZephyrLabSettings = ZephyrLabSettings()

    @Volatile
    private var preparedIr: PreparedImpulseResponse? = null

    private var rawIrLeftSource: FloatArray = FloatArray(0)
    private var rawIrRightSource: FloatArray = FloatArray(0)
    private var rawIrSampleRate: Int = 48000
    private var rawIrName: String = ""

    // Búferes preasignados para convolución FFT overlap-add (cero asignaciones en queueInput)
    private val inRingL = FloatArray(BLOCK_SIZE)
    private val inRingR = FloatArray(BLOCK_SIZE)
    private var inBlockPos = 0
    private val outReadyL = FloatArray(BLOCK_SIZE)
    private val outReadyR = FloatArray(BLOCK_SIZE)
    private val overlapL = DoubleArray(BLOCK_SIZE)
    private val overlapR = DoubleArray(BLOCK_SIZE)

    // Frequency Delay Line (FDL) circular de bloques FFT
    private val fdlLRe = Array(MAX_PARTITIONS) { DoubleArray(FFT_SIZE) }
    private val fdlLIm = Array(MAX_PARTITIONS) { DoubleArray(FFT_SIZE) }
    private val fdlRRe = Array(MAX_PARTITIONS) { DoubleArray(FFT_SIZE) }
    private val fdlRIm = Array(MAX_PARTITIONS) { DoubleArray(FFT_SIZE) }
    private var fdlHead = 0

    // Búferes temporales reutilizados
    private val scratchAccRe = DoubleArray(FFT_SIZE)
    private val scratchAccIm = DoubleArray(FFT_SIZE)
    private val scratchTmpRe = DoubleArray(FFT_SIZE)
    private val scratchTmpIm = DoubleArray(FFT_SIZE)

    private val lufsMeter = Bs1770LufsMeter()
    private val frameScratch = FloatArray(PcmFloatIo.MAX_CHANNELS)

    // Tap de forma de onda PCM en tiempo real
    private val waveformTap = FloatArray(WAVEFORM_TAP_SIZE)
    private var waveformWriteIdx = 0
    private var waveformSampleStride = 0

    private var uiThrottleCounter = 0
    private var lastLPeak = 0f
    private var lastRPeak = 0f
    private var lastLRmsSq = 0f
    private var lastRRmsSq = 0f

    private val _lufsTelemetry = MutableStateFlow(LufsTelemetry())
    val lufsTelemetry: StateFlow<LufsTelemetry> = _lufsTelemetry.asStateFlow()

    private val _waveformSamples = MutableStateFlow(FloatArray(WAVEFORM_TAP_SIZE))
    val waveformSamples: StateFlow<FloatArray> = _waveformSamples.asStateFlow()

    fun updateSettings(newSettings: ZephyrLabSettings) {
        labSettings = newSettings
        if (!newSettings.convolverEnabled || newSettings.convolverIrUri.isBlank()) {
            // Conservamos el IR cargado si simplemente se desactivó el switch, salvo que no haya ninguno
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmFloatIo.isSupportedInputFormat(inputAudioFormat)) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        lufsMeter.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        if (rawIrLeftSource.isNotEmpty()) {
            preparedIr = compilePartitions(
                name = rawIrName,
                left = rawIrLeftSource,
                right = rawIrRightSource,
                srcSampleRate = rawIrSampleRate,
                targetSampleRate = inputAudioFormat.sampleRate
            )
        }
        resetConvolverBuffers()
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
    }

    override fun onFlush() {
        resetConvolverBuffers()
        lufsMeter.reset()
        lastLPeak = 0f
        lastRPeak = 0f
        lastLRmsSq = 0f
        lastRRmsSq = 0f
        _lufsTelemetry.value = lufsMeter.snapshot(
            0f, 0f, 0f, 0f,
            convolverActive = labSettings.convolverEnabled && preparedIr != null,
            irSamples = preparedIr?.totalSamples ?: 0,
            irSampleRate = preparedIr?.sampleRateHz ?: 0
        )
    }

    private fun resetConvolverBuffers() {
        inRingL.fill(0f)
        inRingR.fill(0f)
        outReadyL.fill(0f)
        outReadyR.fill(0f)
        overlapL.fill(0.0)
        overlapR.fill(0.0)
        inBlockPos = 0
        fdlHead = 0
        for (p in 0 until MAX_PARTITIONS) {
            fdlLRe[p].fill(0.0)
            fdlLIm[p].fill(0.0)
            fdlRRe[p].fill(0.0)
            fdlRIm[p].fill(0.0)
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val inEnc = inputAudioFormat.encoding
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val bps = PcmFloatIo.bytesPerSample(inEnc).coerceAtLeast(1)
        val frameCount = remaining / (bps * channels)
        if (frameCount <= 0) return

        val output = replaceOutputBuffer(frameCount * channels * 4).order(ByteOrder.LITTLE_ENDIAN)
        val s = labSettings
        val ir = preparedIr
        val runConvolver = s.convolverEnabled && ir != null && ir.partitionCount > 0
        val measureLufs = s.lufsAnalysisEnabled || s.experimentalVisualizerStyle != com.example.model.ExperimentalVisualizerStyle.SPECTRUM

        val wet = (s.convolverMixPercent / 100f).coerceIn(0f, 1f)
        val dry = 1f - wet * 0.65f
        val preamp = PcmFloatIo.dbToLinear(s.convolverPreampDb).coerceIn(0.2f, 4.0f)

        var framePeakL = lastLPeak * 0.88f
        var framePeakR = lastRPeak * 0.88f

        for (f in 0 until frameCount) {
            for (ch in 0 until min(channels, frameScratch.size)) {
                frameScratch[ch] = PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc)
            }
            for (ch in frameScratch.size until channels) {
                PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc)
            }

            if (runConvolver && ir != null) {
                val dryL = frameScratch[0]
                val dryR = if (channels >= 2) frameScratch[1] else dryL

                inRingL[inBlockPos] = dryL
                inRingR[inBlockPos] = dryR
                val wetL = outReadyL[inBlockPos]
                val wetR = outReadyR[inBlockPos]
                inBlockPos++

                if (inBlockPos >= BLOCK_SIZE) {
                    processConvolverBlock(ir)
                    inBlockPos = 0
                }

                frameScratch[0] = ((dryL * dry + wetL * wet) * preamp).coerceIn(-0.99f, 0.99f)
                if (channels >= 2) {
                    frameScratch[1] = ((dryR * dry + wetR * wet) * preamp).coerceIn(-0.99f, 0.99f)
                }
            }

            val outL = frameScratch[0]
            val outR = if (channels >= 2) frameScratch[1] else outL
            framePeakL = max(framePeakL, abs(outL))
            framePeakR = max(framePeakR, abs(outR))
            lastLRmsSq = lastLRmsSq * 0.996f + outL * outL * 0.004f
            lastRRmsSq = lastRRmsSq * 0.996f + outR * outR * 0.004f

            if (measureLufs) {
                lufsMeter.pushFrame(frameScratch, channels)
            }

            // Captura para Osciloscopio / Dual Mirror (~1 de cada 8 frames)
            if ((waveformSampleStride++ and 7) == 0) {
                waveformTap[waveformWriteIdx] = (outL + outR) * 0.5f
                waveformWriteIdx = (waveformWriteIdx + 1) % WAVEFORM_TAP_SIZE
            }

            for (ch in 0 until channels) {
                val sample = if (ch < frameScratch.size) PcmFloatIo.sanitizeFloat(frameScratch[ch]) else 0f
                output.putFloat(sample)
            }
        }

        lastLPeak = framePeakL
        lastRPeak = framePeakR

        uiThrottleCounter++
        if ((uiThrottleCounter and 3) == 0) {
            if (measureLufs) {
                _lufsTelemetry.value = lufsMeter.snapshot(
                    leftPeak = lastLPeak,
                    rightPeak = lastRPeak,
                    leftRms = sqrt(max(lastLRmsSq, 0f)),
                    rightRms = sqrt(max(lastRRmsSq, 0f)),
                    convolverActive = runConvolver,
                    irSamples = ir?.totalSamples ?: 0,
                    irSampleRate = ir?.sampleRateHz ?: 0
                )
            } else if (runConvolver != _lufsTelemetry.value.convolverActive) {
                _lufsTelemetry.value = _lufsTelemetry.value.copy(
                    convolverActive = runConvolver,
                    irSampleCount = ir?.totalSamples ?: 0,
                    irSampleRateHz = ir?.sampleRateHz ?: 0
                )
            }
            val ordered = FloatArray(WAVEFORM_TAP_SIZE)
            for (i in 0 until WAVEFORM_TAP_SIZE) {
                ordered[i] = waveformTap[(waveformWriteIdx + i) % WAVEFORM_TAP_SIZE]
            }
            _waveformSamples.value = ordered
        }

        output.flip()
    }

    private fun processConvolverBlock(ir: PreparedImpulseResponse) {
        // 1. FFT del bloque entrante (512 muestras + 512 ceros) para L y R en FDL[fdlHead]
        val curLRe = fdlLRe[fdlHead]
        val curLIm = fdlLIm[fdlHead]
        val curRRe = fdlRRe[fdlHead]
        val curRIm = fdlRIm[fdlHead]

        for (i in 0 until BLOCK_SIZE) {
            curLRe[i] = inRingL[i].toDouble()
            curLRe[i + BLOCK_SIZE] = 0.0
            curLIm[i] = 0.0
            curLIm[i + BLOCK_SIZE] = 0.0

            curRRe[i] = inRingR[i].toDouble()
            curRRe[i + BLOCK_SIZE] = 0.0
            curRIm[i] = 0.0
            curRIm[i + BLOCK_SIZE] = 0.0
        }
        Radix2Fft.fft(curLRe, curLIm, inverse = false)
        Radix2Fft.fft(curRRe, curRIm, inverse = false)

        // 2. Acumular multiplicación compleja por cada partición IR para canal L
        scratchAccRe.fill(0.0)
        scratchAccIm.fill(0.0)
        for (p in 0 until ir.partitionCount) {
            val fdlIdx = (fdlHead - p + MAX_PARTITIONS) % MAX_PARTITIONS
            val xRe = fdlLRe[fdlIdx]
            val xIm = fdlLIm[fdlIdx]
            val hRe = ir.irPartLRe[p]
            val hIm = ir.irPartLIm[p]
            for (k in 0 until FFT_SIZE) {
                scratchAccRe[k] += xRe[k] * hRe[k] - xIm[k] * hIm[k]
                scratchAccIm[k] += xRe[k] * hIm[k] + xIm[k] * hRe[k]
            }
        }
        Radix2Fft.fft(scratchAccRe, scratchAccIm, inverse = true)
        for (i in 0 until BLOCK_SIZE) {
            outReadyL[i] = (scratchAccRe[i] + overlapL[i]).toFloat()
            overlapL[i] = scratchAccRe[i + BLOCK_SIZE]
        }

        // 3. Canal R
        scratchAccRe.fill(0.0)
        scratchAccIm.fill(0.0)
        for (p in 0 until ir.partitionCount) {
            val fdlIdx = (fdlHead - p + MAX_PARTITIONS) % MAX_PARTITIONS
            val xRe = fdlRRe[fdlIdx]
            val xIm = fdlRIm[fdlIdx]
            val hRe = ir.irPartRRe[p]
            val hIm = ir.irPartRIm[p]
            for (k in 0 until FFT_SIZE) {
                scratchAccRe[k] += xRe[k] * hRe[k] - xIm[k] * hIm[k]
                scratchAccIm[k] += xRe[k] * hIm[k] + xIm[k] * hRe[k]
            }
        }
        Radix2Fft.fft(scratchAccRe, scratchAccIm, inverse = true)
        for (i in 0 until BLOCK_SIZE) {
            outReadyR[i] = (scratchAccRe[i] + overlapR[i]).toFloat()
            overlapR[i] = scratchAccRe[i + BLOCK_SIZE]
        }

        fdlHead = (fdlHead + 1) % MAX_PARTITIONS
    }

    /**
     * Carga un archivo WAV Impulse Response desde URI SAF.
     */
    fun loadImpulseResponseFromUri(context: Context, uri: Uri, displayName: String? = null): Result<String> {
        return runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("No se pudo abrir el archivo IR.")
            val name = displayName?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: "Custom IR.wav"
            loadImpulseResponseBytes(bytes, name).getOrThrow()
        }
    }

    fun loadImpulseResponseBytes(wavBytes: ByteArray, name: String): Result<String> = runCatching {
        val decoded = decodeWavImpulseResponse(wavBytes)
        val targetSr = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: decoded.sampleRate
        rawIrLeftSource = decoded.left
        rawIrRightSource = decoded.right
        rawIrSampleRate = decoded.sampleRate
        rawIrName = name
        val compiled = compilePartitions(
            name = name,
            left = decoded.left,
            right = decoded.right,
            srcSampleRate = decoded.sampleRate,
            targetSampleRate = targetSr
        )
        preparedIr = compiled
        resetConvolverBuffers()
        _lufsTelemetry.value = _lufsTelemetry.value.copy(
            convolverActive = labSettings.convolverEnabled,
            irSampleCount = compiled.totalSamples,
            irSampleRateHz = compiled.sampleRateHz
        )
        "IR cargado: $name (${compiled.totalSamples} muestras @ ${compiled.sampleRateHz} Hz)"
    }

    /**
     * Presets sintéticos integrados de Impulso (Sala Acústica, Hall Catedral, Calidez Analógica).
     */
    fun loadSyntheticPresetIr(presetKey: String): String {
        val sr = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: 48000
        val clean = presetKey.trim().lowercase()
        val (name, lenSamples, builder) = when (clean) {
            "hall", "catedral" -> Triple("Preset: Sala Sinfónica", (sr * 0.24f).toInt()) { i: Int, ch: Int ->
                val t = i.toFloat() / sr
                val env = exp(-t * 14f)
                val comb = sin(i * (0.19f + ch * 0.03f)) * 0.4f + cos(i * (0.073f - ch * 0.01f)) * 0.35f
                if (i == 0) 0.75f else env * comb * 0.16f
            }
            "warm", "tape", "valvula" -> Triple("Preset: Calidez Analógica", 512) { i: Int, ch: Int ->
                val x = (i - 12).toFloat()
                val sinc = if (x == 0f) 1f else sin(x * 1.9f) / (x * 1.9f)
                val win = 0.54f - 0.46f * cos((2.0 * PI * i / 512.0).toFloat())
                val sat = if (i == 13) 0.08f * (if (ch == 0) 1f else -1f) else 0f
                (sinc * win * 0.68f) + sat
            }
            else -> Triple("Preset: Estudio Acústico", (sr * 0.11f).toInt()) { i: Int, ch: Int ->
                val t = i.toFloat() / sr
                val early = when (i) {
                    0 -> 0.82f
                    (sr * 0.011f).toInt() -> 0.22f
                    (sr * 0.019f).toInt() -> if (ch == 0) 0.16f else -0.14f
                    (sr * 0.031f).toInt() -> 0.11f
                    else -> 0f
                }
                val tail = exp(-t * 28f) * sin(i * (0.27f + ch * 0.02f)) * 0.07f
                early + tail
            }
        }

        val cappedLen = lenSamples.coerceIn(64, BLOCK_SIZE * MAX_PARTITIONS)
        val left = FloatArray(cappedLen) { idx -> builder(idx, 0) }
        val right = FloatArray(cappedLen) { idx -> builder(idx, 1) }

        rawIrLeftSource = left
        rawIrRightSource = right
        rawIrSampleRate = sr
        rawIrName = name
        val compiled = compilePartitions(name, left, right, sr, sr)
        preparedIr = compiled
        resetConvolverBuffers()
        _lufsTelemetry.value = _lufsTelemetry.value.copy(
            convolverActive = labSettings.convolverEnabled,
            irSampleCount = compiled.totalSamples,
            irSampleRateHz = compiled.sampleRateHz
        )
        return name
    }

    fun clearImpulseResponse() {
        rawIrLeftSource = FloatArray(0)
        rawIrRightSource = FloatArray(0)
        preparedIr = null
        resetConvolverBuffers()
        _lufsTelemetry.value = _lufsTelemetry.value.copy(
            convolverActive = false,
            irSampleCount = 0,
            irSampleRateHz = 0
        )
    }

    private fun compilePartitions(
        name: String,
        left: FloatArray,
        right: FloatArray,
        srcSampleRate: Int,
        targetSampleRate: Int
    ): PreparedImpulseResponse {
        val (resL, resR) = if (srcSampleRate == targetSampleRate || srcSampleRate <= 0 || targetSampleRate <= 0) {
            left to right
        } else {
            val ratio = srcSampleRate.toDouble() / targetSampleRate.toDouble()
            val outLen = ((left.size / ratio).toInt()).coerceIn(1, BLOCK_SIZE * MAX_PARTITIONS)
            val newL = FloatArray(outLen)
            val newR = FloatArray(outLen)
            for (i in 0 until outLen) {
                val srcPos = i * ratio
                val idx0 = srcPos.toInt().coerceIn(0, left.lastIndex)
                val idx1 = (idx0 + 1).coerceIn(0, left.lastIndex)
                val frac = (srcPos - idx0).toFloat()
                newL[i] = left[idx0] * (1f - frac) + left[idx1] * frac
                newR[i] = right[idx0] * (1f - frac) + right[idx1] * frac
            }
            newL to newR
        }

        val cappedTotal = min(resL.size, BLOCK_SIZE * MAX_PARTITIONS)
        // Normalización energética suave para evitar saturación en pistas con ganancia completa
        var sumSq = 0.0
        for (i in 0 until cappedTotal) {
            sumSq += 0.5 * (resL[i] * resL[i] + resR[i] * resR[i])
        }
        val rmsScale = sqrt(max(sumSq, 1e-6))
        val normFactor = if (rmsScale > 1.25) (1.15 / rmsScale).toFloat() else 1.0f

        val partitions = ((cappedTotal + BLOCK_SIZE - 1) / BLOCK_SIZE).coerceIn(1, MAX_PARTITIONS)
        val pLRe = Array(partitions) { DoubleArray(FFT_SIZE) }
        val pLIm = Array(partitions) { DoubleArray(FFT_SIZE) }
        val pRRe = Array(partitions) { DoubleArray(FFT_SIZE) }
        val pRIm = Array(partitions) { DoubleArray(FFT_SIZE) }

        for (p in 0 until partitions) {
            val start = p * BLOCK_SIZE
            for (i in 0 until BLOCK_SIZE) {
                val idx = start + i
                if (idx < cappedTotal) {
                    pLRe[p][i] = (resL[idx] * normFactor).toDouble()
                    pRRe[p][i] = (resR[idx] * normFactor).toDouble()
                }
            }
            Radix2Fft.fft(pLRe[p], pLIm[p], inverse = false)
            Radix2Fft.fft(pRRe[p], pRIm[p], inverse = false)
        }

        return PreparedImpulseResponse(
            name = name,
            sampleRateHz = targetSampleRate,
            totalSamples = cappedTotal,
            partitionCount = partitions,
            irPartLRe = pLRe,
            irPartLIm = pLIm,
            irPartRRe = pRRe,
            irPartRIm = pRIm,
            rawLeft = resL.copyOf(cappedTotal),
            rawRight = resR.copyOf(cappedTotal)
        )
    }

    private data class DecodedWav(
        val sampleRate: Int,
        val left: FloatArray,
        val right: FloatArray
    )

    private fun decodeWavImpulseResponse(bytes: ByteArray): DecodedWav {
        require(bytes.size >= 44) { "Archivo WAV demasiado pequeño o inválido." }
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") {
            "Solo se admiten impulsos .wav RIFF/WAVE sin comprimir."
        }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var audioFormat = 0
        var channels = 1
        var sampleRate = 48000
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = bb.getInt(pos + 4).coerceAtLeast(0)
            val payload = pos + 8
            if (id == "fmt " && payload + 16 <= bytes.size) {
                audioFormat = bb.getShort(payload).toInt() and 0xFFFF
                channels = (bb.getShort(payload + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sampleRate = bb.getInt(payload + 4).coerceIn(8000, 384000)
                bitsPerSample = bb.getShort(payload + 14).toInt() and 0xFFFF
                if (audioFormat == 0xFFFE && payload + 26 <= bytes.size) {
                    audioFormat = bb.getShort(payload + 24).toInt() and 0xFFFF
                }
            } else if (id == "data" && payload <= bytes.size) {
                dataOffset = payload
                dataSize = min(size, bytes.size - payload)
                break
            }
            pos += 8 + size + (size and 1)
        }

        require(dataOffset >= 0 && dataSize > 0) { "No se encontró bloque 'data' válido en el WAV." }
        require(audioFormat == 1 || audioFormat == 3) {
            "Formato WAV no soportado (código $audioFormat). Usa PCM entero o 32-bit float."
        }

        val bytesPerSample = (bitsPerSample / 8).coerceIn(1, 4)
        val frameStride = bytesPerSample * channels
        val totalFrames = (dataSize / frameStride).coerceAtMost(BLOCK_SIZE * MAX_PARTITIONS * 4)
        require(totalFrames > 0) { "El archivo IR no contiene muestras válidas." }

        val left = FloatArray(totalFrames)
        val right = FloatArray(totalFrames)
        bb.position(dataOffset)

        fun readOneSample(): Float = when {
            audioFormat == 3 && bitsPerSample == 32 -> bb.float
            bitsPerSample == 16 -> bb.short.toFloat() / 32768f
            bitsPerSample == 24 -> {
                val b0 = bb.get().toInt() and 0xFF
                val b1 = bb.get().toInt() and 0xFF
                val b2 = bb.get().toInt()
                ((b2 shl 16) or (b1 shl 8) or b0).toFloat() / 8388608f
            }
            bitsPerSample == 32 -> (bb.int.toDouble() / 2147483648.0).toFloat()
            bitsPerSample == 8 -> ((bb.get().toInt() and 0xFF) - 128) / 128f
            else -> 0f
        }

        for (f in 0 until totalFrames) {
            val s0 = readOneSample()
            val s1 = if (channels >= 2) readOneSample() else s0
            for (extra in 2 until channels) {
                readOneSample()
            }
            left[f] = s0
            right[f] = s1
        }
        return DecodedWav(sampleRate, left, right)
    }

    /**
     * Analizador Offline completo de sonoridad BS.1770-4 para una canción completa.
     */
    suspend fun analyzeTrackLufsOffline(context: Context, uri: Uri): OfflineLufsReport? =
        withContext(Dispatchers.IO) {
            runCatching {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    var trackIndex = -1
                    var format: MediaFormat? = null
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("audio/")) {
                            trackIndex = i
                            format = fmt
                            break
                        }
                    }
                    val audioFmt = format ?: return@runCatching null
                    val mime = audioFmt.getString(MediaFormat.KEY_MIME) ?: return@runCatching null
                    val sr = if (audioFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        audioFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    } else 44100
                    val ch = if (audioFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        audioFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else 2

                    extractor.selectTrack(trackIndex)
                    val meter = Bs1770LufsMeter(sr, ch)
                    val scratch = FloatArray(6)

                    if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                        val encoding = if (audioFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            audioFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else android.media.AudioFormat.ENCODING_PCM_16BIT
                        val buf = ByteBuffer.allocateDirect(65536).order(ByteOrder.LITTLE_ENDIAN)
                        var totalFrames = 0L
                        while (true) {
                            buf.clear()
                            val read = extractor.readSampleData(buf, 0)
                            if (read <= 0) break
                            buf.limit(read)
                            totalFrames += feedBufferToMeter(buf, encoding, ch, meter, scratch)
                            extractor.advance()
                        }
                        val durMs = (totalFrames * 1000L) / sr.coerceAtLeast(1)
                        return@runCatching meter.buildOfflineReport(durMs)
                    }

                    val codec = MediaCodec.createDecoderByType(mime)
                    var curSr = sr
                    var curCh = ch
                    var curEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT
                    var totalFrames = 0L
                    try {
                        codec.configure(audioFmt, null, null, 0)
                        codec.start()
                        val info = MediaCodec.BufferInfo()
                        var inputDone = false
                        var outputDone = false
                        while (!outputDone) {
                            if (!inputDone) {
                                val inIdx = codec.dequeueInputBuffer(5000)
                                if (inIdx >= 0) {
                                    val inBuf = codec.getInputBuffer(inIdx)
                                    if (inBuf != null) {
                                        val sampleSize = extractor.readSampleData(inBuf, 0)
                                        if (sampleSize < 0) {
                                            codec.queueInputBuffer(
                                                inIdx, 0, 0, 0L,
                                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                            )
                                            inputDone = true
                                        } else {
                                            codec.queueInputBuffer(
                                                inIdx, 0, sampleSize,
                                                extractor.sampleTime.coerceAtLeast(0L), 0
                                            )
                                            extractor.advance()
                                        }
                                    }
                                }
                            }

                            val outIdx = codec.dequeueOutputBuffer(info, 5000)
                            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                val outFmt = codec.outputFormat
                                curSr = if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                } else curSr
                                curCh = if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                } else curCh
                                curEncoding = if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                    outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                } else android.media.AudioFormat.ENCODING_PCM_16BIT
                                meter.configure(curSr, curCh)
                            } else if (outIdx >= 0) {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0) {
                                    outBuf.position(info.offset)
                                    outBuf.limit(info.offset + info.size)
                                    outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                    totalFrames += feedBufferToMeter(outBuf, curEncoding, curCh, meter, scratch)
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }
                        }
                        val durMs = (totalFrames * 1000L) / curSr.coerceAtLeast(1)
                        meter.buildOfflineReport(durMs)
                    } finally {
                        runCatching { codec.stop() }
                        runCatching { codec.release() }
                    }
                } finally {
                    runCatching { extractor.release() }
                }
            }.getOrNull()
        }

    private fun feedBufferToMeter(
        buf: ByteBuffer,
        androidEncoding: Int,
        channels: Int,
        meter: Bs1770LufsMeter,
        scratch: FloatArray
    ): Int {
        val bps = when (androidEncoding) {
            android.media.AudioFormat.ENCODING_PCM_FLOAT -> 4
            android.media.AudioFormat.ENCODING_PCM_32BIT -> 4
            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            else -> 2
        }
        val ch = channels.coerceAtLeast(1)
        val frames = buf.remaining() / (bps * ch)
        for (f in 0 until frames) {
            for (c in 0 until ch) {
                val sample = when (androidEncoding) {
                    android.media.AudioFormat.ENCODING_PCM_FLOAT -> buf.float
                    android.media.AudioFormat.ENCODING_PCM_32BIT -> (buf.int.toDouble() / 2147483648.0).toFloat()
                    android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val b0 = buf.get().toInt() and 0xFF
                        val b1 = buf.get().toInt() and 0xFF
                        val b2 = buf.get().toInt()
                        ((b2 shl 16) or (b1 shl 8) or b0).toFloat() / 8388608f
                    }
                    else -> buf.short.toFloat() / 32768f
                }
                if (c < scratch.size) scratch[c] = sample
            }
            meter.pushFrame(scratch, ch)
        }
        return frames
    }

    /**
     * Construye un impulso sintético WAV válido en memoria para pruebas o exportación.
     */
    fun buildTestSinePcmFloatBuffer(freqHz: Float, sampleRateHz: Int, durationSec: Float): FloatArray {
        val total = (sampleRateHz * durationSec).toInt().coerceAtLeast(1)
        return FloatArray(total) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRateHz) * 0.5).toFloat()
        }
    }
}
