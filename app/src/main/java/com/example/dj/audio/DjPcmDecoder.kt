package com.example.dj.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DecodedTrackPcm(
    val source: DjStereoAudioSource,
    val sampleRateHz: Int,
    val nativeSampleRateHz: Int,
    val nativeChannels: Int,
    val durationMs: Long,
    val resampleNote: String
)

/**
 * Decodificador propio del Modo DJ mediante MediaExtractor + MediaCodec a PCM Float 32-bit estéreo.
 * Completamente independiente de ExoPlayer/Media3PlaybackService.
 */
object DjPcmDecoder {

    private const val MAX_DECODER_TIMEOUT_US = 8_000L

    suspend fun decodeUriToStereoFloat(
        context: Context,
        uri: Uri,
        targetSampleRateHz: Int = 48_000,
        maxAnalysisDurationMs: Long? = null
    ): Result<DecodedTrackPcm> = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || trackFormat == null) {
                return@withContext Result.failure(
                    IllegalArgumentException("El archivo no contiene ninguna pista de audio reproducible.")
                )
            }

            val mime = trackFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val declaredRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else targetSampleRateHz
            val declaredChannels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            val declaredDurationMs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION) / 1000L
            } else 0L

            if (mime.equals("audio/dsd", ignoreCase = true) || mime.contains("dsf", ignoreCase = true)) {
                return@withContext Result.failure(
                    UnsupportedOperationException("El formato DSD ($mime) no es compatible con la decodificación PCM DJ en tiempo real.")
                )
            }

            extractor.selectTrack(audioTrackIndex)
            codec = try {
                MediaCodec.createDecoderByType(mime)
            } catch (e: Exception) {
                return@withContext Result.failure(
                    UnsupportedOperationException("Códec no soportado en este dispositivo: $mime", e)
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                trackFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
            }
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            var currentSampleRate = declaredRate.coerceAtLeast(8_000)
            var currentChannels = declaredChannels.coerceAtLeast(1)
            var currentPcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            val chunks = ArrayList<FloatArray>(128)
            var totalStereoFloats = 0
            val maxNativeFrames = maxAnalysisDurationMs?.let {
                ((it / 1000.0) * currentSampleRate).toLong().coerceAtLeast(currentSampleRate.toLong())
            } ?: Long.MAX_VALUE

            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var decodedNativeFrames = 0L

            while (!sawOutputEos && decodedNativeFrames < maxNativeFrames) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(MAX_DECODER_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInputEos = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, MAX_DECODER_TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            currentSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            currentChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            currentPcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val stereoBlock = convertBufferToStereoFloat(
                                buffer = outBuf,
                                encoding = currentPcmEncoding,
                                channels = currentChannels
                            )
                            if (stereoBlock.isNotEmpty()) {
                                chunks += stereoBlock
                                totalStereoFloats += stereoBlock.size
                                decodedNativeFrames += stereoBlock.size / 2L
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                    }
                }
            }

            if (totalStereoFloats <= 0) {
                return@withContext Result.failure(
                    IllegalStateException("No se pudieron extraer muestras PCM del archivo ($mime).")
                )
            }

            val nativeStereo = FloatArray(totalStereoFloats)
            var offset = 0
            for (c in chunks) {
                System.arraycopy(c, 0, nativeStereo, offset, c.size)
                offset += c.size
            }
            chunks.clear()

            val resampledStereo = if (currentSampleRate != targetSampleRateHz) {
                DjStereoResampler.resampleInterleaved(
                    input = nativeStereo,
                    sourceRateHz = currentSampleRate,
                    targetRateHz = targetSampleRateHz
                )
            } else {
                nativeStereo
            }

            val finalFrames = resampledStereo.size / 2L
            val computedDurationMs = if (maxAnalysisDurationMs == null) {
                ((finalFrames * 1000.0) / targetSampleRateHz).toLong().coerceAtLeast(declaredDurationMs)
            } else {
                declaredDurationMs.takeIf { it > 0L } ?: ((finalFrames * 1000.0) / targetSampleRateHz).toLong()
            }

            val note = buildString {
                append("${currentSampleRate / 1000.0}".removeSuffix(".0")).append(" kHz")
                if (currentSampleRate != targetSampleRateHz) {
                    append(" → ${targetSampleRateHz / 1000.0}".removeSuffix(".0")).append(" kHz (Hermite)")
                }
                if (currentChannels != 2) {
                    append(" • ${currentChannels}ch→2ch")
                }
            }

            val source = InMemoryStereoPcmSource(
                sampleRateHz = targetSampleRateHz,
                interleavedStereo = resampledStereo,
                channelCountNative = currentChannels,
                resampleNote = note
            )

            Result.success(
                DecodedTrackPcm(
                    source = source,
                    sampleRateHz = targetSampleRateHz,
                    nativeSampleRateHz = currentSampleRate,
                    nativeChannels = currentChannels,
                    durationMs = computedDurationMs,
                    resampleNote = note
                )
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("Error decodificando pista para DJ: ${e.message ?: "formato no compatible"}", e)
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    internal fun convertBufferToStereoFloat(
        buffer: ByteBuffer,
        encoding: Int,
        channels: Int
    ): FloatArray {
        val dup = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        val ch = channels.coerceAtLeast(1)
        val monoOrMulti: FloatArray = when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val fb = dup.asFloatBuffer()
                FloatArray(fb.remaining()).also { fb.get(it) }
            }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val sampleCount = dup.remaining() / 3
                FloatArray(sampleCount) {
                    val b0 = dup.get().toInt() and 0xFF
                    val b1 = dup.get().toInt() and 0xFF
                    val b2 = dup.get().toInt()
                    val v = b0 or (b1 shl 8) or (b2 shl 16)
                    (v / 8_388_608.0f).coerceIn(-1f, 1f)
                }
            }
            AudioFormat.ENCODING_PCM_32BIT -> {
                val ib = dup.asIntBuffer()
                FloatArray(ib.remaining()) { (ib.get() / 2_147_483_648.0f).coerceIn(-1f, 1f) }
            }
            else -> {
                val sb = dup.asShortBuffer()
                FloatArray(sb.remaining()) { (sb.get() / 32_768.0f).coerceIn(-1f, 1f) }
            }
        }

        val frames = monoOrMulti.size / ch
        if (frames <= 0) return FloatArray(0)
        val stereo = FloatArray(frames * 2)
        when (ch) {
            1 -> {
                for (f in 0 until frames) {
                    val v = monoOrMulti[f]
                    stereo[f * 2] = v
                    stereo[f * 2 + 1] = v
                }
            }
            2 -> {
                System.arraycopy(monoOrMulti, 0, stereo, 0, frames * 2)
            }
            else -> {
                for (f in 0 until frames) {
                    val base = f * ch
                    val l = monoOrMulti[base]
                    val r = monoOrMulti[base + 1]
                    val center = monoOrMulti[base + 2] * 0.707f
                    stereo[f * 2] = (l + center).coerceIn(-1f, 1f)
                    stereo[f * 2 + 1] = (r + center).coerceIn(-1f, 1f)
                }
            }
        }
        return stereo
    }
}
