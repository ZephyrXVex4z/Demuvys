package com.example.audio.alac

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoder
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DecoderAudioRenderer
import com.example.audio.DeviceAudioCodecInspector
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AlacDecoderException : DecoderException {
    constructor(message: String) : super(message)
    constructor(message: String, cause: Throwable?) : super(message, cause)
}

/**
 * SimpleDecoder de Media3 que envuelve el decodificador ALAC puro en Kotlin (Apache 2.0)
 * y entrega muestras PCM Float de 32 bits directamente al AudioSink / DSP de MuZicBit.
 */
@Suppress("UNCHECKED_CAST")
@OptIn(UnstableApi::class)
class AlacMedia3Decoder(
    format: Format,
    private val outputPcmEncoding: Int = C.ENCODING_PCM_FLOAT
) : SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, AlacDecoderException>(
    arrayOfNulls<DecoderInputBuffer>(NUM_BUFFERS) as Array<DecoderInputBuffer>,
    arrayOfNulls<SimpleDecoderOutputBuffer>(NUM_BUFFERS) as Array<SimpleDecoderOutputBuffer>
) {
    val config: AlacConfig = buildConfigFromFormat(format)
    private val alacDecoder = AlacDecoder(config)
    private var floatScratch = FloatArray(config.frameLength * config.numChannels)

    val channelCount: Int get() = config.numChannels
    val sampleRate: Int get() = config.sampleRate
    val pcmEncoding: Int get() = outputPcmEncoding

    init {
        val initialInputSize = config.maxFrameBytes.coerceIn(16_384, 262_144)
        setInitialInputBufferSize(initialInputSize)
    }

    override fun getName(): String = DECODER_NAME

    override fun createInputBuffer(): DecoderInputBuffer =
        DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT)

    override fun createOutputBuffer(): SimpleDecoderOutputBuffer =
        SimpleDecoderOutputBuffer(::releaseOutputBuffer)

    override fun createUnexpectedDecodeException(error: Throwable): AlacDecoderException =
        AlacDecoderException("Error inesperado decodificando ALAC", error)

    override fun decode(
        inputBuffer: DecoderInputBuffer,
        outputBuffer: SimpleDecoderOutputBuffer,
        reset: Boolean
    ): AlacDecoderException? {
        val inputData: ByteBuffer = inputBuffer.data
            ?: return AlacDecoderException("Buffer de entrada ALAC vacío")
        return try {
            val size = inputData.remaining()
            if (size <= 0) {
                outputBuffer.init(inputBuffer.timeUs, 0)
                return null
            }
            val packet = ByteArray(size)
            inputData.get(packet)

            val neededFloats = config.frameLength * config.numChannels
            if (floatScratch.size < neededFloats) {
                floatScratch = FloatArray(neededFloats)
            }
            val decodedSamples = alacDecoder.decodeFrameToFloat(
                packet = packet,
                packetOffset = 0,
                packetLength = size,
                outFloatInterleaved = floatScratch
            )
            val totalSamples = decodedSamples * config.numChannels
            if (outputPcmEncoding == C.ENCODING_PCM_16BIT) {
                val outBuf = outputBuffer.init(inputBuffer.timeUs, totalSamples * 2)
                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until totalSamples) {
                    val s = (floatScratch[i] * 32767.0f).toInt().coerceIn(-32768, 32767)
                    outBuf.putShort(s.toShort())
                }
                outBuf.flip()
            } else {
                val outBuf = outputBuffer.init(inputBuffer.timeUs, totalSamples * 4)
                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until totalSamples) {
                    outBuf.putFloat(floatScratch[i])
                }
                outBuf.flip()
            }
            null
        } catch (t: Throwable) {
            AlacDecoderException("Fallo al decodificar paquete ALAC: ${t.message}", t)
        }
    }

    companion object {
        const val DECODER_NAME = "ZephyrAlacDecoder"
        private const val NUM_BUFFERS = 16

        fun buildConfigFromFormat(format: Format): AlacConfig {
            val cookie = format.initializationData.firstOrNull { it.size >= 24 }
            if (cookie != null) {
                return AlacConfig.parseMagicCookie(cookie)
            }
            val bits = when (format.pcmEncoding) {
                C.ENCODING_PCM_24BIT -> 24
                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                else -> 16
            }
            return AlacConfig(
                bitDepth = bits,
                numChannels = format.channelCount.coerceIn(1, AlacConfig.MAX_CHANNELS),
                sampleRate = format.sampleRate.takeIf { it > 0 } ?: 44100
            )
        }
    }
}

/**
 * Renderer de audio Media3 para ALAC registrado DESPUÉS de los decodificadores nativos.
 * Solo reclama pistas `audio/alac` cuando el dispositivo no dispone de decodificador nativo
 * (comprobado vía [DeviceAudioCodecInspector.hasNativeAlacDecoder]).
 */
@OptIn(UnstableApi::class)
class AlacAudioRenderer(
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink,
    private val allowWhenNativeMissing: Boolean = true
) : DecoderAudioRenderer<AlacMedia3Decoder>(eventHandler, eventListener, audioSink) {

    override fun getName(): String = "AlacAudioRenderer"

    override fun supportsFormatInternal(format: Format): Int {
        if (!MimeTypes.AUDIO_ALAC.equals(format.sampleMimeType, ignoreCase = true)) {
            return C.FORMAT_UNSUPPORTED_TYPE
        }
        if (!allowWhenNativeMissing || DeviceAudioCodecInspector.hasNativeAlacDecoder()) {
            return C.FORMAT_UNSUPPORTED_TYPE
        }
        val config = runCatching { AlacMedia3Decoder.buildConfigFromFormat(format) }.getOrNull()
            ?: return C.FORMAT_UNSUPPORTED_SUBTYPE

        val floatFmt = Util.getPcmFormat(C.ENCODING_PCM_FLOAT, config.numChannels, config.sampleRate)
        if (sinkSupportsFormat(floatFmt)) {
            return C.FORMAT_HANDLED
        }
        val pcm16Fmt = Util.getPcmFormat(C.ENCODING_PCM_16BIT, config.numChannels, config.sampleRate)
        if (sinkSupportsFormat(pcm16Fmt)) {
            return C.FORMAT_HANDLED
        }
        return C.FORMAT_UNSUPPORTED_SUBTYPE
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?): AlacMedia3Decoder {
        val config = AlacMedia3Decoder.buildConfigFromFormat(format)
        val floatFmt = Util.getPcmFormat(C.ENCODING_PCM_FLOAT, config.numChannels, config.sampleRate)
        val encoding = if (sinkSupportsFormat(floatFmt)) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT
        return AlacMedia3Decoder(format, outputPcmEncoding = encoding)
    }

    override fun getOutputFormat(decoder: AlacMedia3Decoder): Format {
        return Util.getPcmFormat(decoder.pcmEncoding, decoder.channelCount, decoder.sampleRate)
    }
}
