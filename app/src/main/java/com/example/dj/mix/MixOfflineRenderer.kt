package com.example.dj.mix

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import com.example.audio.HearingProtectionManager
import com.example.data.repository.LibraryRepository
import com.example.dj.audio.DeckFxRackUnit
import com.example.dj.audio.DjAudioFileWriter
import com.example.dj.audio.DjPcmDecoder
import com.example.dj.audio.DjPitchAndTempoDeckReader
import com.example.dj.audio.DjStereoBiquad
import com.example.dj.audio.InMemoryStereoPcmSource
import com.example.dj.audio.MasterLimiterUnit
import com.example.dj.model.DjEffectSettings
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.MixProject
import com.example.dj.model.MixTimelineTrack
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import com.example.model.MixTransitionEffect
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import com.example.model.Song
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class MixRenderResult(
    val outputUriOrPath: String,
    val displayName: String,
    val durationMs: Long,
    val locationLabel: String
)

/**
 * Renderizador offline en 32-bit float para el Constructor de Mezclas y AutoDJ:
 * - Decodifica cada pista de la línea temporal al sample rate destino
 * - Ajusta tempo durante las transiciones para igualar beats cuando están cerca en BPM
 * - Aplica curvas (LINEAL, EQUAL_POWER, S_CURVE) y efectos (CROSSFADE, FILTER, ECHO, CUT)
 * - Limita picos master y exporta a WAV 24-bit, WAV 32-bit Float, AAC/M4A o FLAC
 * - Permite preescuchar una transición individual al instante
 */
class MixOfflineRenderer(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val logManager: ZephyrLogManager? = null,
    private val hearingProtectionManager: HearingProtectionManager? = null
) {
    private val previewCancelled = AtomicBoolean(false)
    @Volatile private var previewTrack: AudioTrack? = null

    suspend fun renderMixProject(
        project: MixProject,
        safOutputFolderUri: String,
        onProgress: (Float, String) -> Unit,
        isCancelled: () -> Boolean
    ): Result<MixRenderResult> = withContext(Dispatchers.IO) {
        if (project.tracks.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("El proyecto de mezcla no contiene canciones."))
        }
        if (project.exportFormat == DjExportFormat.FLAC && !DjAudioFileWriter.isFlacEncoderSupported()) {
            return@withContext Result.failure(
                UnsupportedOperationException("El dispositivo no incluye codificador FLAC; elige WAV 24-bit, WAV 32-bit Float o AAC/M4A.")
            )
        }

        val sr = if (project.targetSampleRateHz == 44_100) 44_100 else 48_000
        val tracks = project.tracks
        val overlapsMs = LongArray((tracks.size - 1).coerceAtLeast(0))
        var totalFrames = 0L

        for (i in tracks.indices) {
            val playableFrames = ((tracks[i].effectivePlayableMs() / 1000.0) * sr).roundToInt().toLong()
            totalFrames += playableFrames
            if (i < tracks.lastIndex) {
                val ovMs = tracks[i].resolvedTransitionMs(tracks[i + 1].bpm)
                overlapsMs[i] = ovMs
                val ovFrames = ((ovMs / 1000.0) * sr).roundToInt().toLong()
                totalFrames = (totalFrames - ovFrames).coerceAtLeast(playableFrames)
            }
        }
        totalFrames = totalFrames.coerceAtLeast(sr.toLong())

        val decodedSegments = ArrayList<FloatArray>(tracks.size)
        for (i in tracks.indices) {
            if (isCancelled()) return@withContext Result.failure(InterruptedException("Renderizado cancelado."))
            val t = tracks[i]
            onProgress(
                0.05f + 0.45f * (i.toFloat() / tracks.size),
                "Decodificando ${i + 1}/${tracks.size}: ${t.title}..."
            )
            val dec = DjPcmDecoder.decodeUriToStereoFloat(
                context = context,
                uri = Uri.parse(t.songUri),
                targetSampleRateHz = sr
            ).getOrElse { err ->
                return@withContext Result.failure(
                    IllegalStateException("No se pudo decodificar '${t.title}': ${err.message}", err)
                )
            }

            val src = dec.source as InMemoryStereoPcmSource
            val cueInFrame = ((t.cueInMs / 1000.0) * sr).roundToInt().coerceIn(0, (src.frameCount - 1).toInt().coerceAtLeast(0))
            val cueOutFrame = ((t.cueOutMs / 1000.0) * sr).roundToInt().coerceIn(cueInFrame + 1, src.frameCount.toInt())
            val sliceFrames = (cueOutFrame - cueInFrame).coerceAtLeast(1)

            // Si la pista anterior hace transición con emparejamiento de BPM (±8% máx.), ajustar suavemente
            val prev = if (i > 0) tracks[i - 1] else null
            val stretchTempoRatio = if (prev != null && prev.matchBpm && t.bpm > 20f && prev.bpm > 20f) {
                val ratio = (prev.bpm / t.bpm)
                if (ratio in 0.92f..1.08f) ratio else 1f
            } else 1f

            val rawAll = src.rawInterleaved()
            val segment = FloatArray(sliceFrames * 2)
            System.arraycopy(rawAll, cueInFrame * 2, segment, 0, sliceFrames * 2)

            if (kotlin.math.abs(stretchTempoRatio - 1f) > 0.008f && i > 0) {
                // Ajustar los primeros ~20s al tempo saliente usando WSOLA offline para beatmatching limpio
                val matchFrames = min(sliceFrames, (sr * 22))
                val introStretched = stretchIntroSegment(segment, matchFrames, stretchTempoRatio, sr)
                System.arraycopy(introStretched, 0, segment, 0, min(segment.size, introStretched.size))
            }
            decodedSegments += segment
        }

        if (isCancelled()) return@withContext Result.failure(InterruptedException("Renderizado cancelado."))
        onProgress(0.55f, "Mezclando línea temporal y transiciones DSP...")

        // Calcular longitud real exacta basada en segmentos decodificados y solapamientos
        var actualTotalFrames = 0L
        val segmentStartFrames = LongArray(decodedSegments.size)
        for (i in decodedSegments.indices) {
            val segFrames = decodedSegments[i].size / 2L
            if (i == 0) {
                segmentStartFrames[0] = 0L
                actualTotalFrames = segFrames
            } else {
                val ovFrames = ((overlapsMs[i - 1] / 1000.0) * sr).roundToInt().toLong()
                    .coerceIn(0L, min(decodedSegments[i - 1].size / 2L, segFrames) / 2L)
                val start = (actualTotalFrames - ovFrames).coerceAtLeast(segmentStartFrames[i - 1] + 1L)
                segmentStartFrames[i] = start
                actualTotalFrames = start + segFrames
            }
        }

        val mixStereo = FloatArray((actualTotalFrames * 2L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        // Copiar segmento 0 base y aplicar cada transición secuencialmente
        val seg0 = decodedSegments[0]
        System.arraycopy(seg0, 0, mixStereo, 0, seg0.size)

        for (i in 0 until decodedSegments.lastIndex) {
            if (isCancelled()) return@withContext Result.failure(InterruptedException("Renderizado cancelado."))
            val incoming = decodedSegments[i + 1]
            val incomingStart = segmentStartFrames[i + 1].toInt()
            val prevEnd = (segmentStartFrames[i] + decodedSegments[i].size / 2L).toInt()
            val overlapFrames = (prevEnd - incomingStart).coerceAtLeast(0)
            val tCfg = tracks[i]

            // Extraer cola saliente de mixStereo y mezclar con cabeza entrante
            if (overlapFrames > 0) {
                val tailOut = FloatArray(overlapFrames * 2)
                System.arraycopy(mixStereo, incomingStart * 2, tailOut, 0, overlapFrames * 2)
                val headIn = FloatArray(overlapFrames * 2)
                System.arraycopy(incoming, 0, headIn, 0, overlapFrames * 2)

                val blended = applyTransitionMixBlock(
                    outgoing = tailOut,
                    incoming = headIn,
                    frames = overlapFrames,
                    sampleRateHz = sr,
                    type = tCfg.transitionType,
                    curve = tCfg.transitionCurve,
                    effectParam = tCfg.transitionEffectParam,
                    effectType = MixTransitionEffect.fromKey(tCfg.transitionEffectKey)
                )
                System.arraycopy(blended, 0, mixStereo, incomingStart * 2, blended.size)
            }

            // Copiar resto de pista entrante después del solapamiento
            val remainFrames = (incoming.size / 2) - overlapFrames
            if (remainFrames > 0) {
                System.arraycopy(
                    incoming,
                    overlapFrames * 2,
                    mixStereo,
                    (incomingStart + overlapFrames) * 2,
                    remainFrames * 2
                )
            }
            onProgress(0.55f + 0.15f * ((i + 1).toFloat() / decodedSegments.size), "Transición ${i + 1} completada...")
        }

        // Limitador Master final anti-clipping (respetando techo del limitador de protección si está activo)
        val hpSettings = hearingProtectionManager?.uiState?.value?.settings
        val limiter = MasterLimiterUnit(sr)
        limiter.processBlock(mixStereo, actualTotalFrames.toInt(), masterGainDb = 0f)
        if (hpSettings != null && hpSettings.enabled && hpSettings.peakLimiterEnabled && hpSettings.peakLimiterThresholdDb < -0.35f) {
            val ceilingLin = 10.0.pow(hpSettings.peakLimiterThresholdDb / 20.0).toFloat().coerceIn(0.15f, 0.966f)
            val limitSamples = (actualTotalFrames * 2L).coerceAtMost(mixStereo.size.toLong()).toInt()
            for (k in 0 until limitSamples) {
                if (mixStereo[k] > ceilingLin) mixStereo[k] = ceilingLin
                else if (mixStereo[k] < -ceilingLin) mixStereo[k] = -ceilingLin
            }
        }

        if (isCancelled()) return@withContext Result.failure(InterruptedException("Renderizado cancelado."))
        onProgress(0.74f, "Codificando archivo (${project.exportFormat.label})...")

        val (localFile, safDoc) = DjAudioFileWriter.resolveMixOutputTarget(
            context = context,
            desiredNameWithoutExt = project.name,
            format = project.exportFormat,
            safTreeUriStr = safOutputFolderUri
        )

        writeRenderedAudio(
            mixStereo = mixStereo,
            totalFrames = actualTotalFrames.toInt(),
            sampleRateHz = sr,
            format = project.exportFormat,
            outFile = localFile,
            onEncodeProgress = { frac ->
                onProgress(0.75f + frac * 0.22f, "Escribiendo ${project.exportFormat.label}...")
            },
            isCancelled = isCancelled
        ).getOrElse { err ->
            runCatching { localFile.delete() }
            return@withContext Result.failure(err)
        }

        if (isCancelled()) {
            runCatching { localFile.delete() }
            return@withContext Result.failure(InterruptedException("Renderizado cancelado."))
        }

        var finalUriStr = Uri.fromFile(localFile).toString()
        var finalSize = localFile.length()
        var folderPath = localFile.parentFile?.name ?: "Demuvys Mixes"
        var locationLabel = "Música/Demuvys Mixes"

        if (safDoc != null) {
            val copied = DjAudioFileWriter.copyFileToSafDocument(context, localFile, safDoc)
            runCatching { localFile.delete() }
            if (!copied) {
                return@withContext Result.failure(IllegalStateException("Error copiando la mezcla a la carpeta SAF."))
            }
            finalUriStr = safDoc.uri.toString()
            finalSize = safDoc.length().coerceAtLeast(finalSize)
            folderPath = "Mixes SAF"
            locationLabel = "Carpeta SAF seleccionada"
        }

        val finalDurationMs = ((actualTotalFrames * 1000.0) / sr).toLong().coerceAtLeast(1000L)
        val bitDepth = when (project.exportFormat) {
            DjExportFormat.WAV_24 -> 24
            DjExportFormat.WAV_32_FLOAT -> 32
            DjExportFormat.AAC_M4A, DjExportFormat.FLAC -> 16
        }
        val displayName = safDoc?.name ?: localFile.name
        libraryRepository.registerMixSong(
            title = project.name,
            fileUri = finalUriStr,
            fileName = displayName,
            folderPath = folderPath,
            folderUri = safOutputFolderUri,
            durationMs = finalDurationMs,
            sizeBytes = finalSize,
            format = project.exportFormat.extension.uppercase(),
            bitDepth = bitDepth,
            sampleRateHz = sr,
            channels = 2
        )

        onProgress(1f, "Mezcla exportada en $locationLabel: $displayName")
        logManager?.i(LogCategory.AUDIO, "MixRender", "Render finalizado: $displayName ($finalDurationMs ms)")
        Result.success(
            MixRenderResult(
                outputUriOrPath = finalUriStr,
                displayName = displayName,
                durationMs = finalDurationMs,
                locationLabel = locationLabel
            )
        )
    }

    suspend fun previewTransition(
        outgoing: MixTimelineTrack,
        incoming: MixTimelineTrack,
        sampleRateHz: Int = 48_000,
        onFinished: () -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        stopPreview()
        previewCancelled.set(false)
        val sr = if (sampleRateHz == 44_100) 44_100 else 48_000

        val decOut = DjPcmDecoder.decodeUriToStereoFloat(context, Uri.parse(outgoing.songUri), sr)
            .getOrElse { return@withContext Result.failure(it) }
        val decIn = DjPcmDecoder.decodeUriToStereoFloat(context, Uri.parse(incoming.songUri), sr, maxAnalysisDurationMs = 45_000L)
            .getOrElse { return@withContext Result.failure(it) }

        val srcOut = (decOut.source as InMemoryStereoPcmSource).rawInterleaved()
        val srcIn = (decIn.source as InMemoryStereoPcmSource).rawInterleaved()

        val overlapMs = outgoing.resolvedTransitionMs(incoming.bpm).coerceIn(1_500L, 16_000L)
        val leadMs = 2_000L
        val leadFrames = ((leadMs / 1000.0) * sr).roundToInt()
        val overlapFrames = ((overlapMs / 1000.0) * sr).roundToInt()

        val cueOutFrame = ((outgoing.cueOutMs / 1000.0) * sr).roundToInt().coerceIn(overlapFrames, srcOut.size / 2)
        val outTailStart = (cueOutFrame - overlapFrames - leadFrames).coerceAtLeast(0)
        val outTailTotal = (cueOutFrame - outTailStart).coerceAtLeast(overlapFrames)

        val cueInFrame = ((incoming.cueInMs / 1000.0) * sr).roundToInt().coerceIn(0, (srcIn.size / 2 - overlapFrames).coerceAtLeast(0))

        val totalPreviewFrames = outTailTotal + leadFrames
        val previewBuf = FloatArray(totalPreviewFrames * 2)

        // Parte 1: 2s antes de iniciar la transición (solo saliente)
        val preFrames = outTailTotal - overlapFrames
        if (preFrames > 0) {
            System.arraycopy(srcOut, outTailStart * 2, previewBuf, 0, preFrames * 2)
        }

        // Parte 2: Zona de transición DSP
        val sliceOut = FloatArray(overlapFrames * 2)
        System.arraycopy(srcOut, (outTailStart + preFrames) * 2, sliceOut, 0, min(sliceOut.size, srcOut.size - (outTailStart + preFrames) * 2))
        val sliceIn = FloatArray(overlapFrames * 2)
        System.arraycopy(srcIn, cueInFrame * 2, sliceIn, 0, min(sliceIn.size, srcIn.size - cueInFrame * 2))

        val blended = applyTransitionMixBlock(
            outgoing = sliceOut,
            incoming = sliceIn,
            frames = overlapFrames,
            sampleRateHz = sr,
            type = outgoing.transitionType,
            curve = outgoing.transitionCurve,
            effectParam = outgoing.transitionEffectParam,
            effectType = MixTransitionEffect.fromKey(outgoing.transitionEffectKey)
        )
        System.arraycopy(blended, 0, previewBuf, preFrames * 2, blended.size)

        // Parte 3: 2s posteriores (solo entrante)
        val postAvail = ((srcIn.size / 2) - (cueInFrame + overlapFrames)).coerceIn(0, leadFrames)
        if (postAvail > 0) {
            System.arraycopy(srcIn, (cueInFrame + overlapFrames) * 2, previewBuf, (preFrames + overlapFrames) * 2, postAvail * 2)
        }

        MasterLimiterUnit(sr).processBlock(previewBuf, totalPreviewFrames, 0f)
        val hpGain = hearingProtectionManager?.digitalGainFactor?.value?.coerceIn(0.10f, 1.0f) ?: 1.0f
        if (hpGain < 0.999f) {
            for (k in previewBuf.indices) {
                previewBuf[k] *= hpGain
            }
        }

        val minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sr)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBuf, 8192))
            .build()

        previewTrack = track
        try {
            track.play()
            val chunkFrames = 1024
            var posFrame = 0
            while (posFrame < totalPreviewFrames && !previewCancelled.get()) {
                val n = min(chunkFrames, totalPreviewFrames - posFrame)
                track.write(previewBuf, posFrame * 2, n * 2, AudioTrack.WRITE_BLOCKING)
                posFrame += n
            }
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.release() }
            previewTrack = null
            onFinished()
        }
        Result.success(Unit)
    }

    fun stopPreview() {
        previewCancelled.set(true)
        runCatching { previewTrack?.pause() }
    }

    private fun stretchIntroSegment(
        segment: FloatArray,
        framesToStretch: Int,
        tempoRatio: Float,
        sampleRateHz: Int
    ): FloatArray {
        val src = InMemoryStereoPcmSource(sampleRateHz, segment)
        val reader = DjPitchAndTempoDeckReader(sampleRateHz)
        reader.resetAt(0.0)
        val out = FloatArray(framesToStretch * 2)
        reader.renderFrames(
            source = src,
            destInterleaved = out,
            outFrames = framesToStretch,
            tempoRatio = tempoRatio,
            keyLock = true,
            pitchSemitones = 0f,
            loopEnabled = false,
            loopStartFrame = 0L,
            loopEndFrame = 0L
        )
        return out
    }

    private fun writeRenderedAudio(
        mixStereo: FloatArray,
        totalFrames: Int,
        sampleRateHz: Int,
        format: DjExportFormat,
        outFile: File,
        onEncodeProgress: (Float) -> Unit,
        isCancelled: () -> Boolean
    ): Result<Unit> {
        return try {
            when (format) {
                DjExportFormat.WAV_24, DjExportFormat.WAV_32_FLOAT -> {
                    val isFloat = format == DjExportFormat.WAV_32_FLOAT
                    val bits = if (isFloat) 32.toShort() else 24.toShort()
                    val tag = if (isFloat) 3.toShort() else 1.toShort()
                    val blockFrames = 4096
                    val scratch = ByteArray(blockFrames * 2 * (bits / 8))
                    val blockSlice = FloatArray(blockFrames * 2)
                    var dataBytes = 0L
                    RandomAccessFile(outFile, "rw").use { raf ->
                        raf.setLength(0L)
                        raf.write(DjAudioFileWriter.buildWavHeader(tag, sampleRateHz, 2, bits, 0L))
                        var f = 0
                        while (f < totalFrames) {
                            if (isCancelled()) return Result.failure(InterruptedException("Cancelado"))
                            val take = min(blockFrames, totalFrames - f)
                            System.arraycopy(mixStereo, f * 2, blockSlice, 0, take * 2)
                            val written = if (isFloat) {
                                DjAudioFileWriter.encodeStereoFloatTo32FloatLe(blockSlice, take, scratch)
                            } else {
                                DjAudioFileWriter.encodeStereoFloatTo24BitLe(blockSlice, take, scratch)
                            }
                            raf.write(scratch, 0, written)
                            dataBytes += written
                            f += take
                            onEncodeProgress(f.toFloat() / totalFrames.toFloat())
                        }
                        raf.seek(0L)
                        raf.write(DjAudioFileWriter.buildWavHeader(tag, sampleRateHz, 2, bits, dataBytes))
                    }
                    Result.success(Unit)
                }

                DjExportFormat.AAC_M4A -> {
                    encodeCompressedOffline(
                        mixStereo = mixStereo,
                        totalFrames = totalFrames,
                        sampleRateHz = sampleRateHz,
                        mime = MediaFormat.MIMETYPE_AUDIO_AAC,
                        outFile = outFile,
                        useMuxer = true,
                        onEncodeProgress = onEncodeProgress,
                        isCancelled = isCancelled
                    )
                    Result.success(Unit)
                }

                DjExportFormat.FLAC -> {
                    encodeCompressedOffline(
                        mixStereo = mixStereo,
                        totalFrames = totalFrames,
                        sampleRateHz = sampleRateHz,
                        mime = "audio/flac",
                        outFile = outFile,
                        useMuxer = false,
                        onEncodeProgress = onEncodeProgress,
                        isCancelled = isCancelled
                    )
                    Result.success(Unit)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun encodeCompressedOffline(
        mixStereo: FloatArray,
        totalFrames: Int,
        sampleRateHz: Int,
        mime: String,
        outFile: File,
        useMuxer: Boolean,
        onEncodeProgress: (Float) -> Unit,
        isCancelled: () -> Boolean
    ) {
        val isAac = mime == MediaFormat.MIMETYPE_AUDIO_AAC
        val format = MediaFormat.createAudioFormat(mime, sampleRateHz, 2).apply {
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32_768)
            if (isAac) {
                setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            } else {
                setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
            }
        }
        val encoder = MediaCodec.createEncoderByType(mime)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val muxer = if (useMuxer) MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) else null
        val rawFos = if (!useMuxer) FileOutputStream(outFile) else null

        var trackIdx = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()
        val chunkFrames = 2048
        val chunkFloat = FloatArray(chunkFrames * 2)
        val scratch16 = ByteArray(chunkFrames * 4)
        var fedFrames = 0
        var sentEos = false
        var finished = false

        try {
            while (!finished && !isCancelled()) {
                if (!sentEos) {
                    val inIdx = encoder.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)
                        if (fedFrames < totalFrames) {
                            val take = min(chunkFrames, totalFrames - fedFrames)
                            System.arraycopy(mixStereo, fedFrames * 2, chunkFloat, 0, take * 2)
                            val len = DjAudioFileWriter.encodeStereoFloatTo16BitLe(chunkFloat, take, scratch16)
                            inBuf?.clear()
                            inBuf?.put(scratch16, 0, len)
                            val ptsUs = (fedFrames.toLong() * 1_000_000L) / sampleRateHz
                            encoder.queueInputBuffer(inIdx, 0, len, ptsUs, 0)
                            fedFrames += take
                            onEncodeProgress(fedFrames.toFloat() / totalFrames.toFloat())
                        } else {
                            val ptsUs = (fedFrames.toLong() * 1_000_000L) / sampleRateHz
                            encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEos = true
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && muxer != null -> {
                        trackIdx = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            if (muxer != null) {
                                if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                    outBuf.position(info.offset)
                                    outBuf.limit(info.offset + info.size)
                                    muxer.writeSampleData(trackIdx, outBuf, info)
                                }
                            } else if (rawFos != null) {
                                val b = ByteArray(info.size)
                                outBuf.position(info.offset)
                                outBuf.get(b)
                                rawFos.write(b)
                            }
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            finished = true
                        }
                    }
                }
            }
            rawFos?.flush()
        } finally {
            runCatching { rawFos?.close() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    companion object {
        /**
         * Convierte una playlist mixeada + su lista de pares (A -> B) en un [MixProject]
         * directamente renderizable por [MixOfflineRenderer] y [DjMixRenderService].
         */
        fun buildMixProjectFromPlaylist(
            playlist: PlaylistSummary,
            songs: List<Song>,
            transitions: List<PlaylistTransitionPair>,
            analyses: Map<String, DjTrackAnalysis> = emptyMap(),
            targetSampleRateHz: Int = 48_000,
            exportFormat: DjExportFormat = DjExportFormat.WAV_24
        ): MixProject {
            val pairsByIdx = transitions.associateBy { it.pairIndex }
            val timelineTracks = songs.mapIndexed { idx, song ->
                val analysis = analyses[song.uri]
                val dur = (analysis?.durationMs ?: song.durationMs).coerceAtLeast(4_000L)
                val pair = pairsByIdx[idx]
                val prevPair = if (idx > 0) pairsByIdx[idx - 1] else null
                val defaultCueIn = (analysis?.firstBeatMs ?: 0L).coerceIn(0L, (dur * 0.15f).toLong())
                val cueIn = (prevPair?.cueInMs?.takeIf { it > 0L } ?: defaultCueIn)
                    .coerceIn(0L, (dur - 1_000L).coerceAtLeast(0L))
                val cueOut = (pair?.cueOutMs?.takeIf { it > cueIn + 800L } ?: dur)
                    .coerceIn((cueIn + 800L).coerceAtMost(dur), dur)

                MixTimelineTrack(
                    id = "pl_${playlist.id}_${song.id}_$idx",
                    songUri = song.uri,
                    title = song.title,
                    artist = song.artist,
                    durationMs = dur,
                    bpm = analysis?.bpm ?: 120f,
                    musicalKey = analysis?.musicalKey ?: "—",
                    energyScore = analysis?.energyScore ?: 0.5f,
                    cueInMs = cueIn,
                    cueOutMs = cueOut,
                    transitionDurationMs = pair?.durationMs ?: 6000L,
                    transitionBeats = pair?.beats ?: 16f,
                    useBeatsForTransition = pair?.useBeats ?: true,
                    transitionType = pair?.transitionType ?: MixTransitionType.CROSSFADE,
                    transitionCurve = pair?.transitionCurve ?: MixTransitionCurve.EQUAL_POWER,
                    transitionEffectParam = pair?.effectParam ?: 0.55f,
                    transitionEffectKey = pair?.effectType?.key ?: MixTransitionEffect.NONE.key,
                    matchBpm = pair?.matchBpm ?: true
                )
            }
            return MixProject(
                id = 0L,
                name = "${playlist.name} (Mezcla)",
                description = "Mezcla exportada desde playlist '${playlist.name}'",
                tracks = timelineTracks,
                targetSampleRateHz = if (targetSampleRateHz == 44_100) 44_100 else 48_000,
                exportFormat = exportFormat
            )
        }

        /**
         * Mezcla pura sobre un bloque de transición estéreo entrelazado.
         * Implementa curvas LINEAL / EQUAL_POWER / S_CURVE, tipos SIMPLE_FADE / CROSSFADE / FILTER / ECHO / CUT
         * y efectos opcionales adicionales (FILTER, ECHO, REVERB vía DeckFxRackUnit).
         */
        fun applyTransitionMixBlock(
            outgoing: FloatArray,
            incoming: FloatArray,
            frames: Int,
            sampleRateHz: Int,
            type: MixTransitionType,
            curve: MixTransitionCurve,
            effectParam: Float,
            effectType: MixTransitionEffect = MixTransitionEffect.NONE
        ): FloatArray {
            val out = FloatArray(frames * 2)
            if (frames <= 0) return out
            val filterOut = DjStereoBiquad()
            val echoDelaySamples = ((0.28f + effectParam * 0.25f) * sampleRateHz).toInt().coerceIn(512, sampleRateHz)
            val echoBufL = FloatArray(echoDelaySamples)
            val echoBufR = FloatArray(echoDelaySamples)
            var echoIdx = 0

            val applyFilter = type == MixTransitionType.FILTER || effectType == MixTransitionEffect.FILTER
            val applyEcho = type == MixTransitionType.ECHO || effectType == MixTransitionEffect.ECHO
            val applyReverb = effectType == MixTransitionEffect.REVERB
            val reverbRack = if (applyReverb) DeckFxRackUnit(sampleRateHz) else null
            val reverbScratch = if (applyReverb) FloatArray(2) else null

            val filterStep = (frames / 32).coerceAtLeast(1)

            for (i in 0 until frames) {
                val p = (i.toFloat() / (frames - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                val (gOut, gIn) = computeCurveGains(p, curve, type)

                var lOut = outgoing[i * 2]
                var rOut = outgoing[i * 2 + 1]
                val lIn = incoming[i * 2]
                val rIn = incoming[i * 2 + 1]

                if (applyFilter) {
                    if (i % filterStep == 0) {
                        val freq = 85f * (7_500f / 85f).pow(p)
                        filterOut.setHighPass(sampleRateHz, freq, q = 1.35f)
                    }
                    val f = filterOut.processSample(lOut, rOut)
                    lOut = f.first
                    rOut = f.second
                }

                if (applyEcho) {
                    val wet = p * (0.35f + 0.5f * effectParam)
                    val fb = (0.35f + 0.35f * effectParam).coerceIn(0f, 0.78f)
                    val dL = echoBufL[echoIdx]
                    val dR = echoBufR[echoIdx]
                    echoBufL[echoIdx] = (lOut * gOut + dR * fb).coerceIn(-1.5f, 1.5f)
                    echoBufR[echoIdx] = (rOut * gOut + dL * fb).coerceIn(-1.5f, 1.5f)
                    echoIdx = (echoIdx + 1) % echoDelaySamples
                    lOut += dL * wet
                    rOut += dR * wet
                }

                if (applyReverb && reverbRack != null && reverbScratch != null) {
                    reverbScratch[0] = lOut
                    reverbScratch[1] = rOut
                    reverbRack.processBlock(
                        interleaved = reverbScratch,
                        frameCount = 1,
                        fx = DjEffectSettings(
                            reverbEnabled = true,
                            reverbWet = (p * (0.30f + 0.50f * effectParam)).coerceIn(0f, 0.85f),
                            reverbRoomSize = 0.68f,
                            reverbDamping = 0.45f
                        )
                    )
                    lOut = reverbScratch[0]
                    rOut = reverbScratch[1]
                }

                out[i * 2] = (lOut * gOut + lIn * gIn).coerceIn(-1f, 1f)
                out[i * 2 + 1] = (rOut * gOut + rIn * gIn).coerceIn(-1f, 1f)
            }
            return out
        }

        fun computeCurveGains(
            progress: Float,
            curve: MixTransitionCurve,
            type: MixTransitionType
        ): Pair<Float, Float> {
            val p = progress.coerceIn(0f, 1f)
            if (type == MixTransitionType.CUT) {
                return if (p < 0.48f) 1f to 0f
                else if (p > 0.52f) 0f to 1f
                else {
                    val t = (p - 0.48f) / 0.04f
                    (1f - t) to t
                }
            }
            if (type == MixTransitionType.SIMPLE_FADE) {
                return if (p < 0.5f) {
                    val t = (p * 2f).coerceIn(0f, 1f)
                    singleCurveOut(t, curve) to 0f
                } else {
                    val t = ((p - 0.5f) * 2f).coerceIn(0f, 1f)
                    0f to singleCurveIn(t, curve)
                }
            }
            return when (curve) {
                MixTransitionCurve.LINEAR -> (1f - p) to p
                MixTransitionCurve.EQUAL_POWER -> {
                    val angle = p * (PI / 2.0)
                    cos(angle).toFloat() to sin(angle).toFloat()
                }
                MixTransitionCurve.S_CURVE -> {
                    val s = p * p * (3f - 2f * p)
                    (1f - s) to s
                }
            }
        }

        private fun singleCurveOut(t: Float, curve: MixTransitionCurve): Float = when (curve) {
            MixTransitionCurve.LINEAR -> 1f - t
            MixTransitionCurve.EQUAL_POWER -> cos(t * (PI / 2.0)).toFloat()
            MixTransitionCurve.S_CURVE -> 1f - (t * t * (3f - 2f * t))
        }

        private fun singleCurveIn(t: Float, curve: MixTransitionCurve): Float = when (curve) {
            MixTransitionCurve.LINEAR -> t
            MixTransitionCurve.EQUAL_POWER -> sin(t * (PI / 2.0)).toFloat()
            MixTransitionCurve.S_CURVE -> t * t * (3f - 2f * t)
        }
    }
}
