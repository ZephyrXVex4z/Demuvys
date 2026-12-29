package com.example.dj.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.example.data.repository.LibraryRepository
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjRecordingState
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Utilidades compartidas de escritura de audio PCM/AAC/FLAC tanto para grabación en vivo
 * como para el renderizador offline de mezclas pregrabadas.
 */
object DjAudioFileWriter {

    fun isFlacEncoderSupported(): Boolean {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        return list.codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals("audio/flac", ignoreCase = true) }
        }
    }

    fun resolveMixOutputTarget(
        context: Context,
        desiredNameWithoutExt: String,
        format: DjExportFormat,
        safTreeUriStr: String
    ): Pair<File, DocumentFile?> {
        val safeBase = desiredNameWithoutExt.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank {
            "Demuvys_Mix_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}"
        }
        val fileName = "$safeBase.${format.extension}"
        val tempFile = File(context.cacheDir, "mix_stage_${System.nanoTime()}_${fileName}")

        if (safTreeUriStr.isNotBlank()) {
            val tree = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(safTreeUriStr)) }.getOrNull()
            if (tree != null && tree.canWrite()) {
                val created = runCatching { tree.createFile(format.mimeType, fileName) }.getOrNull()
                if (created != null) {
                    return tempFile to created
                }
            }
        }

        val musicBase = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
        val mixesDir = File(musicBase, "Demuvys Mixes").apply { if (!exists()) mkdirs() }
        val finalFile = File(mixesDir, fileName)
        return finalFile to null
    }

    fun copyFileToSafDocument(context: Context, srcFile: File, safDoc: DocumentFile): Boolean {
        return runCatching {
            context.contentResolver.openOutputStream(safDoc.uri, "wt")?.use { out ->
                srcFile.inputStream().use { inp ->
                    inp.copyTo(out, bufferSize = 32_768)
                }
                out.flush()
            } ?: return false
            true
        }.getOrDefault(false)
    }

    fun buildWavHeader(
        audioFormatTag: Short, // 1 = PCM int, 3 = IEEE float
        sampleRateHz: Int,
        channels: Short,
        bitsPerSample: Short,
        dataSizeBytes: Long
    ): ByteArray {
        val byteRate = sampleRateHz * channels * (bitsPerSample / 8)
        val blockAlign = (channels * (bitsPerSample / 8)).toShort()
        val riffSize = (36L + dataSizeBytes).coerceAtMost(0xFFFFFFFFL).toInt()
        val dataSize = dataSizeBytes.coerceAtMost(0xFFFFFFFFL).toInt()
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(riffSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(audioFormatTag)
            putShort(channels)
            putInt(sampleRateHz)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(bitsPerSample)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
    }

    fun encodeStereoFloatTo24BitLe(stereo: FloatArray, frameCount: Int, byteScratch: ByteArray): Int {
        val needed = frameCount * 6
        var outIdx = 0
        val totalSamples = frameCount * 2
        for (i in 0 until totalSamples) {
            val s = stereo[i].coerceIn(-1f, 1f)
            val scaled = (s * 8_388_607.0).roundToInt().coerceIn(-8_388_608, 8_388_607)
            byteScratch[outIdx++] = (scaled and 0xFF).toByte()
            byteScratch[outIdx++] = ((scaled ushr 8) and 0xFF).toByte()
            byteScratch[outIdx++] = ((scaled ushr 16) and 0xFF).toByte()
        }
        return needed
    }

    fun encodeStereoFloatTo32FloatLe(stereo: FloatArray, frameCount: Int, byteScratch: ByteArray): Int {
        val totalSamples = frameCount * 2
        val bb = ByteBuffer.wrap(byteScratch, 0, totalSamples * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until totalSamples) {
            bb.putFloat(stereo[i].coerceIn(-1f, 1f))
        }
        return totalSamples * 4
    }

    fun encodeStereoFloatTo16BitLe(stereo: FloatArray, frameCount: Int, byteScratch: ByteArray): Int {
        val totalSamples = frameCount * 2
        var outIdx = 0
        for (i in 0 until totalSamples) {
            val s = stereo[i].coerceIn(-1f, 1f)
            val v = (s * 32_767.0).roundToInt().coerceIn(-32_768, 32_767)
            byteScratch[outIdx++] = (v and 0xFF).toByte()
            byteScratch[outIdx++] = ((v ushr 8) and 0xFF).toByte()
        }
        return totalSamples * 2
    }
}

/**
 * Grabador en vivo de mezclas DJ post-crossfader y post-efectos:
 * - No bloquea nunca el hilo de audio en tiempo real (usa cola acotada + hilo escritor dedicado)
 * - Formatos: WAV 24-bit PCM, WAV 32-bit Float, AAC/M4A y FLAC (cuando el dispositivo soporta códec FLAC)
 * - Autonombrado con fecha/hora, medidor de nivel, limitación anti-clipping y registro en Room ("Mix")
 */
class DjAudioRecorder(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val logManager: ZephyrLogManager? = null
) {
    private val _state = MutableStateFlow(DjRecordingState())
    val state: StateFlow<DjRecordingState> = _state.asStateFlow()

    private val isRecordingFlag = AtomicBoolean(false)
    private var queue: ArrayBlockingQueue<FloatArray>? = null
    private var writerThread: Thread? = null
    private var activeFormat: DjExportFormat = DjExportFormat.WAV_24
    private var activeSampleRateHz: Int = 48_000
    private var activeTitle: String = ""
    private var activeSafUriStr: String = ""
    private var totalFramesWritten: Long = 0L

    fun isFlacSupported(): Boolean = DjAudioFileWriter.isFlacEncoderSupported()

    fun isActive(): Boolean = isRecordingFlag.get()

    fun startRecording(
        format: DjExportFormat,
        sampleRateHz: Int,
        safOutputFolderUri: String,
        customPrefix: String = "Demuvys_Mix"
    ): Result<String> {
        if (isRecordingFlag.get()) {
            return Result.failure(IllegalStateException("Ya hay una grabación en curso."))
        }
        if (format == DjExportFormat.FLAC && !DjAudioFileWriter.isFlacEncoderSupported()) {
            return Result.failure(
                UnsupportedOperationException("El dispositivo no incluye codificador MediaCodec audio/flac. Usa WAV 24-bit, WAV 32-bit Float o AAC/M4A.")
            )
        }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseName = "${customPrefix}_$stamp"
        val (localFile, safDoc) = DjAudioFileWriter.resolveMixOutputTarget(
            context = context,
            desiredNameWithoutExt = baseName,
            format = format,
            safTreeUriStr = safOutputFolderUri
        )

        activeFormat = format
        activeSampleRateHz = sampleRateHz
        activeTitle = baseName
        activeSafUriStr = safOutputFolderUri
        totalFramesWritten = 0L

        val q = ArrayBlockingQueue<FloatArray>(96)
        queue = q
        isRecordingFlag.set(true)

        _state.value = DjRecordingState(
            isRecording = true,
            format = format,
            elapsedMs = 0L,
            peakLevel = 0f,
            fileName = safDoc?.name ?: localFile.name,
            savedLocationLabel = if (safDoc != null) "Carpeta elegida SAF" else "Música/Demuvys Mixes",
            lastCompletedMessage = null,
            errorMessage = null
        )

        writerThread = thread(start = true, name = "DjRecorderWriter", priority = Thread.NORM_PRIORITY + 1) {
            runWriterLoop(
                q = q,
                localFile = localFile,
                safDoc = safDoc,
                format = format,
                sampleRateHz = sampleRateHz,
                title = baseName
            )
        }

        logManager?.i(LogCategory.AUDIO, "DjRecorder", "Grabación DJ iniciada: ${localFile.name} (${format.label} @ ${sampleRateHz}Hz)")
        return Result.success("Grabando ${safDoc?.name ?: localFile.name} (${format.label}).")
    }

    /** Llamado desde el hilo de audio en tiempo real tras el limitador master. Nunca bloquea. */
    fun offerMasterBlock(interleavedStereo: FloatArray, frameCount: Int) {
        if (!isRecordingFlag.get() || frameCount <= 0) return
        val copy = FloatArray(frameCount * 2)
        var peak = 0f
        for (i in 0 until frameCount * 2) {
            val s = interleavedStereo[i].coerceIn(-1f, 1f)
            copy[i] = s
            val a = abs(s)
            if (a > peak) peak = a
        }
        queue?.offer(copy)
        totalFramesWritten += frameCount
        val elapsedMs = ((totalFramesWritten * 1000.0) / activeSampleRateHz).toLong()
        _state.update { it.copy(elapsedMs = elapsedMs, peakLevel = peak) }
    }

    suspend fun stopRecording(): Result<String> = withContext(Dispatchers.IO) {
        if (!isRecordingFlag.get()) {
            return@withContext Result.failure(IllegalStateException("No hay ninguna grabación activa."))
        }
        isRecordingFlag.set(false)
        runCatching { writerThread?.join(5_000L) }
        writerThread = null
        queue = null
        val cur = _state.value
        val msg = cur.errorMessage?.let { return@withContext Result.failure(IllegalStateException(it)) }
            ?: (cur.lastCompletedMessage ?: "Mezcla guardada.")
        Result.success(msg)
    }

    private fun runWriterLoop(
        q: ArrayBlockingQueue<FloatArray>,
        localFile: File,
        safDoc: DocumentFile?,
        format: DjExportFormat,
        sampleRateHz: Int,
        title: String
    ) {
        var totalFrames = 0L
        var writeError: String? = null
        try {
            when (format) {
                DjExportFormat.WAV_24, DjExportFormat.WAV_32_FLOAT -> {
                    val isFloat = format == DjExportFormat.WAV_32_FLOAT
                    val bits = if (isFloat) 32.toShort() else 24.toShort()
                    val tag = if (isFloat) 3.toShort() else 1.toShort()
                    val raf = RandomAccessFile(localFile, "rw")
                    raf.setLength(0L)
                    raf.write(DjAudioFileWriter.buildWavHeader(tag, sampleRateHz, 2, bits, 0L))
                    var dataBytes = 0L
                    var scratch = ByteArray(16_384)
                    while (isRecordingFlag.get() || q.isNotEmpty()) {
                        val block = q.poll(25, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                        val frames = block.size / 2
                        val needed = frames * 2 * (bits / 8)
                        if (scratch.size < needed) scratch = ByteArray(needed)
                        val bytesWritten = if (isFloat) {
                            DjAudioFileWriter.encodeStereoFloatTo32FloatLe(block, frames, scratch)
                        } else {
                            DjAudioFileWriter.encodeStereoFloatTo24BitLe(block, frames, scratch)
                        }
                        raf.write(scratch, 0, bytesWritten)
                        dataBytes += bytesWritten
                        totalFrames += frames
                    }
                    raf.seek(0L)
                    raf.write(DjAudioFileWriter.buildWavHeader(tag, sampleRateHz, 2, bits, dataBytes))
                    raf.close()
                }

                DjExportFormat.AAC_M4A -> {
                    totalFrames = writeWithMediaCodecMuxer(
                        q = q,
                        outFile = localFile,
                        mime = MediaFormat.MIMETYPE_AUDIO_AAC,
                        sampleRateHz = sampleRateHz,
                        bitrate = 256_000,
                        isFlac = false
                    )
                }

                DjExportFormat.FLAC -> {
                    totalFrames = writeWithFlacCodec(
                        q = q,
                        outFile = localFile,
                        sampleRateHz = sampleRateHz
                    )
                }
            }

            var finalUriStr = Uri.fromFile(localFile).toString()
            var finalSize = localFile.length()
            var finalFolderPath = localFile.parentFile?.name ?: "Demuvys Mixes"
            var locationLabel = "Música/Demuvys Mixes"

            if (safDoc != null) {
                val copied = DjAudioFileWriter.copyFileToSafDocument(context, localFile, safDoc)
                runCatching { localFile.delete() }
                if (copied) {
                    finalUriStr = safDoc.uri.toString()
                    finalSize = safDoc.length().coerceAtLeast(finalSize)
                    finalFolderPath = "Mixes SAF"
                    locationLabel = "Carpeta elegida SAF"
                } else {
                    writeError = "No se pudo copiar la mezcla a la carpeta SAF seleccionada."
                }
            }

            if (writeError == null) {
                val durationMs = ((totalFrames * 1000.0) / sampleRateHz).toLong().coerceAtLeast(1000L)
                val bitDepth = when (format) {
                    DjExportFormat.WAV_24 -> 24
                    DjExportFormat.WAV_32_FLOAT -> 32
                    DjExportFormat.FLAC -> 16
                    DjExportFormat.AAC_M4A -> 16
                }
                kotlinx.coroutines.runBlocking {
                    libraryRepository.registerMixSong(
                        title = title,
                        fileUri = finalUriStr,
                        fileName = safDoc?.name ?: localFile.name,
                        folderPath = finalFolderPath,
                        folderUri = activeSafUriStr,
                        durationMs = durationMs,
                        sizeBytes = finalSize,
                        format = format.extension.uppercase(),
                        bitDepth = bitDepth,
                        sampleRateHz = sampleRateHz,
                        channels = 2
                    )
                }
                val doneMsg = "Grabación guardada en $locationLabel y añadida a Biblioteca (Mix): ${safDoc?.name ?: localFile.name}"
                _state.value = DjRecordingState(
                    isRecording = false,
                    format = format,
                    elapsedMs = durationMs,
                    peakLevel = 0f,
                    fileName = safDoc?.name ?: localFile.name,
                    savedLocationLabel = locationLabel,
                    lastCompletedMessage = doneMsg
                )
            }
        } catch (e: Exception) {
            writeError = "Error guardando grabación: ${e.message ?: "fallo de E/S"}"
            logManager?.e(LogCategory.AUDIO, "DjRecorder", writeError, e)
        }
        if (writeError != null) {
            _state.update {
                it.copy(
                    isRecording = false,
                    errorMessage = writeError
                )
            }
        }
    }

    private fun writeWithMediaCodecMuxer(
        q: ArrayBlockingQueue<FloatArray>,
        outFile: File,
        mime: String,
        sampleRateHz: Int,
        bitrate: Int,
        isFlac: Boolean
    ): Long {
        val format = MediaFormat.createAudioFormat(mime, sampleRateHz, 2).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32_768)
            if (!isFlac) {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            }
        }
        val encoder = MediaCodec.createEncoderByType(mime)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        var totalFrames = 0L
        val bufferInfo = MediaCodec.BufferInfo()
        var scratch = ByteArray(16_384)
        var sentEos = false
        var finished = false

        try {
            while (!finished) {
                if (!sentEos) {
                    val block = q.poll(25, java.util.concurrent.TimeUnit.MILLISECONDS)
                    if (block != null) {
                        val inIdx = encoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)
                            val frames = block.size / 2
                            val needed = frames * 4
                            if (scratch.size < needed) scratch = ByteArray(needed)
                            val len = DjAudioFileWriter.encodeStereoFloatTo16BitLe(block, frames, scratch)
                            inBuf?.clear()
                            inBuf?.put(scratch, 0, len)
                            val ptsUs = (totalFrames * 1_000_000L) / sampleRateHz
                            encoder.queueInputBuffer(inIdx, 0, len, ptsUs, 0)
                            totalFrames += frames
                        }
                    } else if (!isRecordingFlag.get() && q.isEmpty()) {
                        val inIdx = encoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val ptsUs = (totalFrames * 1_000_000L) / sampleRateHz
                            encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEos = true
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (muxerStarted) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                            }
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            finished = true
                        }
                    }
                }
            }
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
        return totalFrames
    }

    private fun writeWithFlacCodec(
        q: ArrayBlockingQueue<FloatArray>,
        outFile: File,
        sampleRateHz: Int
    ): Long {
        val mime = "audio/flac"
        val format = MediaFormat.createAudioFormat(mime, sampleRateHz, 2).apply {
            setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32_768)
        }
        val encoder = MediaCodec.createEncoderByType(mime)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val fos = FileOutputStream(outFile)
        var totalFrames = 0L
        val bufferInfo = MediaCodec.BufferInfo()
        var scratch = ByteArray(16_384)
        var sentEos = false
        var finished = false
        try {
            while (!finished) {
                if (!sentEos) {
                    val block = q.poll(25, java.util.concurrent.TimeUnit.MILLISECONDS)
                    if (block != null) {
                        val inIdx = encoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)
                            val frames = block.size / 2
                            val needed = frames * 4
                            if (scratch.size < needed) scratch = ByteArray(needed)
                            val len = DjAudioFileWriter.encodeStereoFloatTo16BitLe(block, frames, scratch)
                            inBuf?.clear()
                            inBuf?.put(scratch, 0, len)
                            val ptsUs = (totalFrames * 1_000_000L) / sampleRateHz
                            encoder.queueInputBuffer(inIdx, 0, len, ptsUs, 0)
                            totalFrames += frames
                        }
                    } else if (!isRecordingFlag.get() && q.isEmpty()) {
                        val inIdx = encoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val ptsUs = (totalFrames * 1_000_000L) / sampleRateHz
                            encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEos = true
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 5_000L)
                if (outIdx >= 0) {
                    val outBuf = encoder.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0) {
                        val bytes = ByteArray(bufferInfo.size)
                        outBuf.position(bufferInfo.offset)
                        outBuf.get(bytes)
                        fos.write(bytes)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        finished = true
                    }
                }
            }
            fos.flush()
        } finally {
            runCatching { fos.close() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
        }
        return totalFrames
    }
}
