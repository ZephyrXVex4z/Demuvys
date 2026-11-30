package com.example.audio

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.data.preferences.SettingsRepository
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.model.AudioDspSettings
import com.example.model.LufsTelemetry
import com.example.model.ReplayGainMetadata
import com.example.model.ReplayGainMode
import com.example.model.ZephyrLabSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Telemetría en vivo de la cadena DSP de 32 bits en coma flotante.
 */
data class DspLiveTelemetry(
    val decoderSampleRateHz: Int = 0,
    val decoderEncoding: Int = C.ENCODING_INVALID,
    val decoderChannelCount: Int = 0,
    val pipelineSampleRateHz: Int = 0,
    val appliedReplayGainDb: Float = 0f,
    val normalizationGainDb: Float = 0f,
    val compressorReductionDb: Float = 0f,
    val activeDecoderName: String = "",
    val activeDecoderIsFfmpeg: Boolean = false
)

internal object PcmFloatIo {
    fun isSupportedEncoding(encoding: Int): Boolean =
        encoding == C.ENCODING_PCM_FLOAT ||
            encoding == C.ENCODING_PCM_16BIT ||
            encoding == C.ENCODING_PCM_24BIT ||
            encoding == C.ENCODING_PCM_32BIT

    fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 0
    }

    fun readSampleAsFloat(src: ByteBuffer, encoding: Int): Float = when (encoding) {
        C.ENCODING_PCM_FLOAT -> src.float
        C.ENCODING_PCM_16BIT -> src.short.toFloat() / 32768.0f
        C.ENCODING_PCM_24BIT -> {
            val b0 = src.get().toInt() and 0xFF
            val b1 = src.get().toInt() and 0xFF
            val b2 = src.get().toInt()
            val v = (b2 shl 16) or (b1 shl 8) or b0
            v.toFloat() / 8388608.0f
        }
        C.ENCODING_PCM_32BIT -> (src.int.toDouble() / 2147483648.0).toFloat()
        else -> 0f
    }

    fun passthroughToFloat(inputBuffer: ByteBuffer, inEncoding: Int, outBuffer: ByteBuffer) {
        if (inEncoding == C.ENCODING_PCM_FLOAT) {
            outBuffer.put(inputBuffer)
            return
        }
        val bps = bytesPerSample(inEncoding).coerceAtLeast(1)
        val count = inputBuffer.remaining() / bps
        for (i in 0 until count) {
            outBuffer.putFloat(readSampleAsFloat(inputBuffer, inEncoding))
        }
    }

    fun dbToLinear(db: Float): Float = 10.0f.pow(db / 20.0f)

    fun linearToDb(linear: Float): Float = 20.0f * log10(max(linear, 1e-6f))

    fun encodingLabel(encoding: Int): String = when (encoding) {
        C.ENCODING_PCM_FLOAT -> "PCM Float 32-bit"
        C.ENCODING_PCM_32BIT -> "PCM 32-bit Int"
        C.ENCODING_PCM_24BIT -> "PCM 24-bit"
        C.ENCODING_PCM_16BIT -> "PCM 16-bit"
        else -> "PCM Estándar"
    }
}

/**
 * 1. ReplayGain AudioProcessor (32-bit float).
 * Aplica ganancia ReplayGain por pista o álbum con preamplificador y protección contra clipping usando peak.
 */
@OptIn(UnstableApi::class)
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var settings: AudioDspSettings = AudioDspSettings()

    @Volatile
    private var trackMeta: ReplayGainMetadata = ReplayGainMetadata()

    @Volatile
    var lastAppliedGainDb: Float = 0f
        private set

    var onDecoderFormatConfigured: ((AudioProcessor.AudioFormat) -> Unit)? = null

    fun updateSettings(newSettings: AudioDspSettings) {
        settings = newSettings
    }

    fun updateTrackMetadata(meta: ReplayGainMetadata) {
        trackMeta = meta
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmFloatIo.isSupportedEncoding(inputAudioFormat.encoding)) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        onDecoderFormatConfigured?.invoke(inputAudioFormat)
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
    }

    fun computeEffectiveLinearGain(): Float {
        val s = settings
        if (!s.replayGainEnabled) {
            lastAppliedGainDb = 0f
            return 1.0f
        }
        val m = trackMeta
        val tagGain = when (s.replayGainMode) {
            ReplayGainMode.ALBUM -> m.albumGainDb ?: m.trackGainDb
            ReplayGainMode.TRACK -> m.trackGainDb ?: m.albumGainDb
        }
        val totalDb = (tagGain ?: s.replayGainFallbackDb) + s.replayGainPreampDb
        var linear = PcmFloatIo.dbToLinear(totalDb).coerceIn(0.05f, 6.0f)
        val peak = when (s.replayGainMode) {
            ReplayGainMode.ALBUM -> m.albumPeak ?: m.trackPeak
            ReplayGainMode.TRACK -> m.trackPeak ?: m.albumPeak
        }
        if (s.replayGainPreventClipping && peak != null && peak > 0f && linear * peak > 0.99f) {
            linear = (0.99f / peak).coerceAtLeast(0.05f)
        }
        lastAppliedGainDb = PcmFloatIo.linearToDb(linear)
        return linear
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val inEnc = inputAudioFormat.encoding
        val bps = PcmFloatIo.bytesPerSample(inEnc).coerceAtLeast(1)
        val sampleCount = remaining / bps
        val output = replaceOutputBuffer(sampleCount * 4).order(ByteOrder.LITTLE_ENDIAN)

        val gain = computeEffectiveLinearGain()
        if (abs(gain - 1.0f) < 0.0005f) {
            PcmFloatIo.passthroughToFloat(inputBuffer, inEnc, output)
        } else {
            for (i in 0 until sampleCount) {
                val s = PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc) * gain
                output.putFloat(s.coerceIn(-1.2f, 1.2f))
            }
        }
        output.flip()
    }
}

/**
 * 2. Normalizador dinámico RMS en tiempo real (32-bit float).
 * Estima la sonoridad RMS en ventanas de ~400 ms y ajusta suavemente hacia el nivel objetivo en dBFS.
 */
@OptIn(UnstableApi::class)
class NormalizationAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var settings: AudioDspSettings = AudioDspSettings()

    @Volatile
    var currentAppliedGainDb: Float = 0f
        private set

    private var rmsSqEnvelope = 0.02
    private var smoothedGain = 1.0

    fun updateSettings(newSettings: AudioDspSettings) {
        settings = newSettings
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmFloatIo.isSupportedEncoding(inputAudioFormat.encoding)) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
    }

    override fun onFlush() {
        rmsSqEnvelope = 0.02
        smoothedGain = 1.0
        currentAppliedGainDb = 0f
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
        val s = settings
        if (!s.normalizationEnabled) {
            currentAppliedGainDb = 0f
            PcmFloatIo.passthroughToFloat(inputBuffer, inEnc, output)
            output.flip()
            return
        }

        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8000).toDouble()
        val rmsAlpha = 1.0 - exp(-1.0 / (0.40 * sr))
        val gainAlpha = 1.0 - exp(-1.0 / (0.18 * sr))
        val targetRms = PcmFloatIo.dbToLinear(s.normalizationTargetDb).toDouble()

        val frameVals = FloatArray(channels)
        for (f in 0 until frameCount) {
            var powerSum = 0.0
            for (ch in 0 until channels) {
                val sample = PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc)
                frameVals[ch] = sample
                powerSum += (sample * sample).toDouble()
            }
            val meanPower = powerSum / channels
            rmsSqEnvelope += rmsAlpha * (meanPower - rmsSqEnvelope)
            val currentRms = sqrt(max(rmsSqEnvelope, 1e-7))
            val desiredGain = if (meanPower < 1e-8) {
                smoothedGain
            } else {
                (targetRms / currentRms).coerceIn(0.25, 3.8)
            }
            smoothedGain += gainAlpha * (desiredGain - smoothedGain)

            val g = smoothedGain.toFloat()
            for (ch in 0 until channels) {
                val out = (frameVals[ch] * g).coerceIn(-0.98f, 0.98f)
                output.putFloat(out)
            }
        }
        currentAppliedGainDb = PcmFloatIo.linearToDb(smoothedGain.toFloat())
        output.flip()
    }
}

/**
 * 3. Procesador de Canales (32-bit float): Mono/Estéreo, Intercambio L/R e Inversión de Polaridad.
 */
@OptIn(UnstableApi::class)
class ChannelProcessingAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var settings: AudioDspSettings = AudioDspSettings()

    fun updateSettings(newSettings: AudioDspSettings) {
        settings = newSettings
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmFloatIo.isSupportedEncoding(inputAudioFormat.encoding)) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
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
        val s = settings
        val anyActive = s.monoEnabled || s.swapChannels || s.invertPhaseLeft || s.invertPhaseRight
        if (!anyActive) {
            PcmFloatIo.passthroughToFloat(inputBuffer, inEnc, output)
            output.flip()
            return
        }

        val frameVals = FloatArray(channels)
        for (f in 0 until frameCount) {
            for (ch in 0 until channels) {
                frameVals[ch] = PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc)
            }
            if (s.monoEnabled && channels >= 2) {
                var sum = 0f
                for (ch in 0 until channels) sum += frameVals[ch]
                val mono = sum / channels.toFloat()
                for (ch in 0 until channels) frameVals[ch] = mono
            } else if (s.swapChannels && channels == 2) {
                val tmp = frameVals[0]
                frameVals[0] = frameVals[1]
                frameVals[1] = tmp
            }

            if (s.invertPhaseLeft && channels >= 1) {
                frameVals[0] = -frameVals[0]
            }
            if (s.invertPhaseRight) {
                if (channels >= 2) {
                    frameVals[1] = -frameVals[1]
                } else if (channels == 1) {
                    frameVals[0] = -frameVals[0]
                }
            }

            for (ch in 0 until channels) {
                output.putFloat(frameVals[ch].coerceIn(-1.0f, 1.0f))
            }
        }
        output.flip()
    }
}

/**
 * 4. Crossfeed acústico para auriculares (32-bit float).
 * Simula la diafonía acústica natural entre altavoces aplicando filtro paso-bajo + retardo interaural.
 */
@OptIn(UnstableApi::class)
class CrossfeedAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var settings: AudioDspSettings = AudioDspSettings()

    private val maxDelaySamples = 512
    private val delayL = FloatArray(maxDelaySamples)
    private val delayR = FloatArray(maxDelaySamples)
    private var delayWriteIdx = 0
    private var lpL = 0.0
    private var lpR = 0.0

    fun updateSettings(newSettings: AudioDspSettings) {
        settings = newSettings
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmFloatIo.isSupportedEncoding(inputAudioFormat.encoding)) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
    }

    override fun onFlush() {
        delayL.fill(0f)
        delayR.fill(0f)
        delayWriteIdx = 0
        lpL = 0.0
        lpR = 0.0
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
        val s = settings
        if (!s.crossfeedEnabled || channels != 2 || s.crossfeedLevelPercent <= 0) {
            PcmFloatIo.passthroughToFloat(inputBuffer, inEnc, output)
            output.flip()
            return
        }

        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8000).toDouble()
        val preset = s.crossfeedPreset
        val lpAlpha = 1.0 - exp(-2.0 * PI * preset.cutoffHz.toDouble() / sr)
        val delaySamples = ((sr * preset.delayUs.toDouble()) / 1_000_000.0)
            .roundToInt()
            .coerceIn(1, maxDelaySamples - 2)
        val mix = (s.crossfeedLevelPercent / 100.0) * (preset.feedLevel / 0.45).coerceIn(0.4, 1.4) * 0.5
        val directGain = 1.0 / (1.0 + mix * 0.65)

        for (f in 0 until frameCount) {
            val l = PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc)
            val r = PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc)

            delayL[delayWriteIdx] = l
            delayR[delayWriteIdx] = r
            val readIdx = (delayWriteIdx - delaySamples + maxDelaySamples) % maxDelaySamples
            delayWriteIdx = (delayWriteIdx + 1) % maxDelaySamples

            lpL += lpAlpha * (delayL[readIdx].toDouble() - lpL)
            lpR += lpAlpha * (delayR[readIdx].toDouble() - lpR)

            val outL = (l * directGain + lpR * mix).toFloat().coerceIn(-1.0f, 1.0f)
            val outR = (r * directGain + lpL * mix).toFloat().coerceIn(-1.0f, 1.0f)
            output.putFloat(outL)
            output.putFloat(outR)
        }
        output.flip()
    }
}

/**
 * 5. Compresor de Rango Dinámico (32-bit float) con umbral, ratio, ataque, liberación y makeup gain.
 */
@OptIn(UnstableApi::class)
class DynamicRangeCompressorAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var settings: AudioDspSettings = AudioDspSettings()

    @Volatile
    var currentGainReductionDb: Float = 0f
        private set

    private var envDb = -60.0

    fun updateSettings(newSettings: AudioDspSettings) {
        settings = newSettings
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmFloatIo.isSupportedEncoding(inputAudioFormat.encoding)) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
    }

    override fun onFlush() {
        envDb = -60.0
        currentGainReductionDb = 0f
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
        val s = settings
        if (!s.compressorEnabled) {
            currentGainReductionDb = 0f
            PcmFloatIo.passthroughToFloat(inputBuffer, inEnc, output)
            output.flip()
            return
        }

        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8000).toDouble()
        val attackCoeff = exp(-1.0 / ((s.compressorAttackMs.coerceAtLeast(1f) / 1000.0) * sr))
        val releaseCoeff = exp(-1.0 / ((s.compressorReleaseMs.coerceAtLeast(10f) / 1000.0) * sr))
        val threshold = s.compressorThresholdDb.toDouble()
        val ratio = s.compressorRatio.coerceAtLeast(1.1f).toDouble()
        val makeupLinear = PcmFloatIo.dbToLinear(s.compressorMakeupGainDb).toDouble()

        val frameVals = FloatArray(channels)
        var lastGrDb = 0.0

        for (f in 0 until frameCount) {
            var peak = 0f
            for (ch in 0 until channels) {
                val sample = PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc)
                frameVals[ch] = sample
                peak = max(peak, abs(sample))
            }

            val inputDb = PcmFloatIo.linearToDb(peak).toDouble()
            envDb = if (inputDb > envDb) {
                attackCoeff * envDb + (1.0 - attackCoeff) * inputDb
            } else {
                releaseCoeff * envDb + (1.0 - releaseCoeff) * inputDb
            }

            val overDb = envDb - threshold
            val reductionDb = if (overDb > 0.0) {
                overDb * (1.0 - 1.0 / ratio)
            } else {
                0.0
            }
            lastGrDb = reductionDb
            val totalGain = PcmFloatIo.dbToLinear((-reductionDb).toFloat()).toDouble() * makeupLinear

            for (ch in 0 until channels) {
                val out = (frameVals[ch] * totalGain).toFloat().coerceIn(-0.99f, 0.99f)
                output.putFloat(out)
            }
        }
        currentGainReductionDb = lastGrDb.toFloat()
        output.flip()
    }
}

/**
 * 6. Dither TPDF + Noise Shaping (32-bit float).
 * Reduce la distorsión armónica de cuantización al salir hacia DACs/Bluetooth de 16, 20 o 24 bits.
 */
@OptIn(UnstableApi::class)
class DitherAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var settings: AudioDspSettings = AudioDspSettings()

    private val prevError = DoubleArray(8)
    private var rngState: Long = 0x5DEECE66DL

    var onOutputFormatConfigured: ((AudioProcessor.AudioFormat) -> Unit)? = null

    fun updateSettings(newSettings: AudioDspSettings) {
        settings = newSettings
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!PcmFloatIo.isSupportedEncoding(inputAudioFormat.encoding)) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        val outFmt = AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT
        )
        onOutputFormatConfigured?.invoke(outFmt)
        return outFmt
    }

    override fun onFlush() {
        prevError.fill(0.0)
    }

    private fun nextUniformFloat(): Double {
        // Xorshift64 rápido sin asignaciones de memoria
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 7)
        x = x xor (x shl 17)
        rngState = x
        val normalized = ((x ushr 11) and 0x1FFFFFL).toDouble() / 0x200000L.toDouble()
        return normalized - 0.5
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
        val s = settings
        if (!s.ditherEnabled) {
            PcmFloatIo.passthroughToFloat(inputBuffer, inEnc, output)
            output.flip()
            return
        }

        val bits = s.ditherTargetBits.coerceIn(16, 24)
        val scale = (1L shl (bits - 1)).toDouble()
        val invScale = 1.0 / scale
        val shape = s.ditherNoiseShaping

        for (f in 0 until frameCount) {
            for (ch in 0 until channels) {
                val safeCh = ch.coerceAtMost(7)
                val x = PcmFloatIo.readSampleAsFloat(inputBuffer, inEnc).toDouble()
                val shapedInput = if (shape) x - 0.5 * prevError[safeCh] else x
                val tpdf = (nextUniformFloat() + nextUniformFloat()) * invScale
                val quantized = round((shapedInput + tpdf) * scale) * invScale
                if (shape) {
                    prevError[safeCh] = (quantized - shapedInput).coerceIn(-invScale * 4.0, invScale * 4.0)
                }
                output.putFloat(quantized.toFloat().coerceIn(-1.0f, 1.0f))
            }
        }
        output.flip()
    }
}

/**
 * Coordinador central de la cadena DSP completa en coma flotante de 32 bits.
 */
@OptIn(UnstableApi::class)
class ZephyrDspCoordinator(
    private val settingsRepository: SettingsRepository,
    private val appContext: Context? = null,
    private val capabilityManager: CapabilityManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val replayGainProcessor = ReplayGainAudioProcessor()
    val normalizationProcessor = NormalizationAudioProcessor()
    val channelProcessor = ChannelProcessingAudioProcessor()
    val crossfeedProcessor = CrossfeedAudioProcessor()
    val compressorProcessor = DynamicRangeCompressorAudioProcessor()
    val zephyrLabProcessor = ZephyrLabAudioProcessor()
    val ditherProcessor = DitherAudioProcessor()

    private val _dspSettings = MutableStateFlow(AudioDspSettings())
    val dspSettings: StateFlow<AudioDspSettings> = _dspSettings.asStateFlow()

    private val _labSettings = MutableStateFlow(ZephyrLabSettings())
    val labSettings: StateFlow<ZephyrLabSettings> = _labSettings.asStateFlow()

    private val _replayGainMetadata = MutableStateFlow(ReplayGainMetadata())
    val replayGainMetadata: StateFlow<ReplayGainMetadata> = _replayGainMetadata.asStateFlow()

    private val _telemetry = MutableStateFlow(DspLiveTelemetry())
    val telemetry: StateFlow<DspLiveTelemetry> = _telemetry.asStateFlow()

    val lufsTelemetry: StateFlow<LufsTelemetry> = zephyrLabProcessor.lufsTelemetry
    val waveformSamples: StateFlow<FloatArray> = zephyrLabProcessor.waveformSamples

    private var lastLoadedIrUri: String = ""

    init {
        replayGainProcessor.onDecoderFormatConfigured = { fmt ->
            _telemetry.value = _telemetry.value.copy(
                decoderSampleRateHz = fmt.sampleRate,
                decoderEncoding = fmt.encoding,
                decoderChannelCount = fmt.channelCount
            )
        }
        ditherProcessor.onOutputFormatConfigured = { fmt ->
            _telemetry.value = _telemetry.value.copy(
                pipelineSampleRateHz = fmt.sampleRate
            )
        }
        if (capabilityManager != null) {
            scope.launch {
                combine(
                    settingsRepository.settingsFlow,
                    capabilityManager.capabilitiesFlow
                ) { userSettings, caps ->
                    val effectiveLab = userSettings.zephyrLab.copy(
                        lufsAnalysisEnabled = userSettings.zephyrLab.lufsAnalysisEnabled && caps.isEnabled(CapabilityIds.LAB_LUFS),
                        convolverEnabled = userSettings.zephyrLab.convolverEnabled && caps.isEnabled(CapabilityIds.LAB_CONVOLVER_IR)
                    )
                    userSettings.audioDsp to effectiveLab
                }.collect { (dsp, effectiveLab) ->
                    applySettings(dsp)
                    applyLabSettings(effectiveLab)
                }
            }
        } else {
            scope.launch {
                settingsRepository.settingsFlow.collect { userSettings ->
                    applySettings(userSettings.audioDsp)
                    applyLabSettings(userSettings.zephyrLab)
                }
            }
        }
    }

    fun applySettings(settings: AudioDspSettings) {
        _dspSettings.value = settings
        replayGainProcessor.updateSettings(settings)
        normalizationProcessor.updateSettings(settings)
        channelProcessor.updateSettings(settings)
        crossfeedProcessor.updateSettings(settings)
        compressorProcessor.updateSettings(settings)
        ditherProcessor.updateSettings(settings)
    }

    fun applyLabSettings(lab: ZephyrLabSettings) {
        _labSettings.value = lab
        zephyrLabProcessor.updateSettings(lab)
        val uriStr = lab.convolverIrUri
        if (uriStr.isNotBlank() && uriStr != lastLoadedIrUri) {
            lastLoadedIrUri = uriStr
            when {
                uriStr.startsWith("builtin://") -> {
                    val presetKey = uriStr.removePrefix("builtin://")
                    zephyrLabProcessor.loadSyntheticPresetIr(presetKey)
                }
                appContext != null -> {
                    zephyrLabProcessor.loadImpulseResponseFromUri(
                        context = appContext,
                        uri = Uri.parse(uriStr),
                        displayName = lab.convolverIrName
                    )
                }
            }
        } else if (uriStr.isBlank() && lastLoadedIrUri.isNotBlank()) {
            lastLoadedIrUri = ""
            zephyrLabProcessor.clearImpulseResponse()
        }
    }

    fun updateTrackReplayGain(metadata: ReplayGainMetadata) {
        _replayGainMetadata.value = metadata
        replayGainProcessor.updateTrackMetadata(metadata)
    }

    fun updateActiveDecoder(decoderName: String, isFfmpeg: Boolean) {
        _telemetry.value = _telemetry.value.copy(
            activeDecoderName = decoderName,
            activeDecoderIsFfmpeg = isFfmpeg
        )
    }

    fun refreshLiveTelemetry(): DspLiveTelemetry {
        val current = _telemetry.value.copy(
            appliedReplayGainDb = replayGainProcessor.lastAppliedGainDb,
            normalizationGainDb = normalizationProcessor.currentAppliedGainDb,
            compressorReductionDb = compressorProcessor.currentGainReductionDb
        )
        _telemetry.value = current
        return current
    }

    fun buildOrderedProcessors(equalizerProcessor: ZephyrEqualizerAudioProcessor): Array<AudioProcessor> =
        arrayOf(
            replayGainProcessor,
            normalizationProcessor,
            equalizerProcessor,
            channelProcessor,
            crossfeedProcessor,
            compressorProcessor,
            zephyrLabProcessor,
            ditherProcessor
        )

    fun activeModulesList(eqEnabled: Boolean): List<String> {
        val s = _dspSettings.value
        val l = _labSettings.value
        val active = mutableListOf<String>()
        if (s.replayGainEnabled) active += "ReplayGain (${s.replayGainMode.key})"
        if (s.normalizationEnabled) active += "Normalización (${s.normalizationTargetDb.toInt()} dBFS)"
        if (eqEnabled) active += "EQ Biquad 32-bit"
        if (s.monoEnabled) active += "Mono"
        if (s.swapChannels) active += "Swap L↔R"
        if (s.invertPhaseLeft || s.invertPhaseRight) {
            val side = when {
                s.invertPhaseLeft && s.invertPhaseRight -> "L+R"
                s.invertPhaseLeft -> "L"
                else -> "R"
            }
            active += "Fase invertida ($side)"
        }
        if (s.crossfeedEnabled) active += "Crossfeed (${s.crossfeedPreset.label} ${s.crossfeedLevelPercent}%)"
        if (s.compressorEnabled) active += "Compresor (${String.format("%.1f", s.compressorRatio)}:1)"
        if (l.lufsAnalysisEnabled) active += "Lab: Análisis LUFS BS.1770"
        if (l.convolverEnabled && l.convolverIrUri.isNotBlank()) {
            active += "Lab: Convolver IR (${l.convolverMixPercent}%)"
        }
        if (s.ditherEnabled) active += "Dither TPDF ${s.ditherTargetBits}-bit"
        return active
    }
}
