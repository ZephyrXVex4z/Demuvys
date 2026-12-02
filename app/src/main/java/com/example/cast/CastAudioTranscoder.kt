package com.example.cast

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.example.model.CastStreamingQuality
import com.example.model.CastTranscodeFormat
import com.example.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class CastTranscodeOutput(
    val file: File,
    val mimeType: String
)

/**
 * Transcodificador opcional en BETA para convertir pistas incompatibles con Chromecast
 * (p. ej. ALAC, DSD/DSF si hay decodificador Android, WMA o alta resolución > 96kHz)
 * a AAC (M4A) o WAV/FLAC estándar usando MediaExtractor + MediaCodec en un directorio temporal aislado.
 */
class CastAudioTranscoder(private val context: Context) {

    private val cacheDir: File
        get() = File(context.cacheDir, "cast_transcode").apply { if (!exists()) mkdirs() }

    suspend fun transcodeForCast(
        song: Song,
        targetFormat: CastTranscodeFormat,
        quality: CastStreamingQuality
    ): Result<CastTranscodeOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val safeId = "${song.id}_${targetFormat.key}_${quality.key}"
            val outFile = File(cacheDir, "$safeId.${targetFormat.extension}")
            if (outFile.exists() && outFile.length() > 1024L) {
                return@runCatching CastTranscodeOutput(outFile, targetFormat.mimeType)
            }

            // Para DSD (.dsf/.dff) o cuando MediaExtractor nativo no soporta el contenedor, informar limpiamente
            val ext = song.fileName.substringAfterLast('.', "").lowercase()
            if (ext in setOf("dsf", "dff", "ape", "wv", "tta", "mid", "midi")) {
                error("La transcodificación BETA no soporta el contenedor .$ext en MediaCodec.")
            }

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, Uri.parse(song.uri), null)
                var audioTrackIndex = -1
                var inputFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        inputFormat = fmt
                        break
                    }
                }
                if (audioTrackIndex < 0 || inputFormat == null) {
                    error("No se encontró pista de audio decodificable.")
                }
                extractor.selectTrack(audioTrackIndex)

                val inputMime = inputFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                val sourceRate = runCatching { inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(44_100)
                val sourceChannels = runCatching { inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2)
                    .coerceIn(1, 2)

                val targetSampleRate = when {
                    targetFormat == CastTranscodeFormat.FLAC -> sourceRate.coerceAtMost(quality.maxSampleRateHz.coerceAtMost(96_000))
                    sourceRate > 48_000 -> 48_000
                    else -> sourceRate.coerceIn(22_050, 48_000)
                }

                when (targetFormat) {
                    CastTranscodeFormat.AAC -> transcodeToAacM4a(
                        extractor = extractor,
                        inputMime = inputMime,
                        inputFormat = inputFormat,
                        outFile = outFile,
                        channels = sourceChannels,
                        sampleRate = targetSampleRate,
                        bitrateBps = quality.targetBitrateBps
                    )
                    CastTranscodeFormat.FLAC -> transcodeToFlacOrWavFallback(
                        extractor = extractor,
                        inputMime = inputMime,
                        inputFormat = inputFormat,
                        outFile = outFile,
                        channels = sourceChannels,
                        sampleRate = targetSampleRate
                    )
                }
            } finally {
                runCatching { extractor.release() }
            }
        }
    }

    private fun transcodeToAacM4a(
        extractor: MediaExtractor,
        inputMime: String,
        inputFormat: MediaFormat,
        outFile: File,
        channels: Int,
        sampleRate: Int,
        bitrateBps: Int
    ): CastTranscodeOutput {
        val tempOut = File(cacheDir, "${outFile.name}.tmp")
        if (tempOut.exists()) tempOut.delete()

        val decoder = MediaCodec.createDecoderByType(inputMime)
        val encoderFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var muxerStarted = false
        var muxerTrackIndex = -1
        try {
            decoder.configure(inputFormat, null, null, 0)
            encoder.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            decoder.start()
            encoder.start()

            pumpAudioCodec(
                extractor = extractor,
                decoder = decoder,
                encoder = encoder,
                onEncodedFormat = { fmt ->
                    if (!muxerStarted) {
                        muxerTrackIndex = muxer.addTrack(fmt)
                        muxer.start()
                        muxerStarted = true
                    }
                },
                onEncodedSample = { data, info ->
                    if (muxerStarted && muxerTrackIndex >= 0 && info.size > 0) {
                        muxer.writeSampleData(muxerTrackIndex, data, info)
                    }
                }
            )
            if (muxerStarted) {
                muxer.stop()
            }
            if (!tempOut.exists() || tempOut.length() == 0L) {
                error("No se generó audio AAC válido.")
            }
            if (outFile.exists()) outFile.delete()
            tempOut.renameTo(outFile)
            return CastTranscodeOutput(outFile, MediaFormat.MIMETYPE_AUDIO_AAC.let { "audio/mp4" })
        } finally {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { muxer.release() }
            if (tempOut.exists()) tempOut.delete()
        }
    }

    private fun transcodeToFlacOrWavFallback(
        extractor: MediaExtractor,
        inputMime: String,
        inputFormat: MediaFormat,
        outFile: File,
        channels: Int,
        sampleRate: Int
    ): CastTranscodeOutput {
        // Chromecast soporta WAV PCM 16-bit de manera universal y sin pérdida, ideal como fallback si FLAC MediaCodec no escribe contenedor completo
        val wavFile = File(cacheDir, "${outFile.nameWithoutExtension}.wav")
        val decoder = MediaCodec.createDecoderByType(inputMime)
        try {
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()
            val pcmTemp = File(cacheDir, "${outFile.nameWithoutExtension}.pcm.tmp")
            var actualSampleRate = sampleRate
            var actualChannels = channels

            FileOutputStream(pcmTemp).use { pcmOut ->
                val bufferInfo = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = decoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = decoder.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = decoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFmt = decoder.outputFormat
                        actualSampleRate = runCatching { outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(actualSampleRate)
                        actualChannels = runCatching { outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(actualChannels).coerceIn(1, 2)
                    } else if (outIdx >= 0) {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            pcmOut.write(chunk)
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (!pcmTemp.exists() || pcmTemp.length() == 0L) {
                error("No se pudo decodificar flujo PCM para Cast.")
            }
            writeWavFromPcm(pcmTemp, wavFile, actualSampleRate.coerceAtMost(96_000), actualChannels, 16)
            pcmTemp.delete()
            return CastTranscodeOutput(wavFile, "audio/wav")
        } finally {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }
    }

    private fun pumpAudioCodec(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        encoder: MediaCodec,
        onEncodedFormat: (MediaFormat) -> Unit,
        onEncodedSample: (ByteBuffer, MediaCodec.BufferInfo) -> Unit
    ) {
        val decInfo = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()
        var extractorDone = false
        var decoderDone = false
        var encoderDone = false
        var ptsOffsetUs = 0L

        while (!encoderDone) {
            if (!extractorDone) {
                val decInIdx = decoder.dequeueInputBuffer(10_000L)
                if (decInIdx >= 0) {
                    val buf = decoder.getInputBuffer(decInIdx)!!
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(decInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        extractorDone = true
                    } else {
                        decoder.queueInputBuffer(decInIdx, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }

            if (!decoderDone) {
                val decOutIdx = decoder.dequeueOutputBuffer(decInfo, 10_000L)
                if (decOutIdx >= 0) {
                    val decOutBuf = decoder.getOutputBuffer(decOutIdx)
                    val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (decOutBuf != null && decInfo.size > 0) {
                        val encInIdx = encoder.dequeueInputBuffer(20_000L)
                        if (encInIdx >= 0) {
                            val encInBuf = encoder.getInputBuffer(encInIdx)!!
                            encInBuf.clear()
                            decOutBuf.position(decInfo.offset)
                            decOutBuf.limit(decInfo.offset + decInfo.size)
                            val copyBytes = minOf(decInfo.size, encInBuf.remaining())
                            val slice = ByteArray(copyBytes)
                            decOutBuf.get(slice)
                            encInBuf.put(slice)
                            encoder.queueInputBuffer(
                                encInIdx,
                                0,
                                copyBytes,
                                decInfo.presentationTimeUs.coerceAtLeast(ptsOffsetUs),
                                if (isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                            )
                            ptsOffsetUs = decInfo.presentationTimeUs + 1L
                        }
                    } else if (isEos) {
                        val encInIdx = encoder.dequeueInputBuffer(20_000L)
                        if (encInIdx >= 0) {
                            encoder.queueInputBuffer(encInIdx, 0, 0, ptsOffsetUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        }
                    }
                    decoder.releaseOutputBuffer(decOutIdx, false)
                    if (isEos) decoderDone = true
                }
            }

            val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 10_000L)
            when {
                encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    onEncodedFormat(encoder.outputFormat)
                }
                encOutIdx >= 0 -> {
                    val encOutBuf = encoder.getOutputBuffer(encOutIdx)
                    val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (encOutBuf != null && encInfo.size > 0 && !isConfig) {
                        encOutBuf.position(encInfo.offset)
                        encOutBuf.limit(encInfo.offset + encInfo.size)
                        onEncodedSample(encOutBuf, encInfo)
                    }
                    encoder.releaseOutputBuffer(encOutIdx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        encoderDone = true
                    }
                }
            }
        }
    }

    private fun writeWavFromPcm(
        pcmFile: File,
        wavFile: File,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        val pcmBytes = pcmFile.length()
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((36L + pcmBytes).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }.array()

        FileOutputStream(wavFile).use { out ->
            out.write(header)
            pcmFile.inputStream().use { inp ->
                inp.copyTo(out, bufferSize = 32 * 1024)
            }
        }
    }

    fun cleanupCache() {
        runCatching {
            File(context.cacheDir, "cast_transcode").listFiles()?.forEach { it.delete() }
        }
    }
}
