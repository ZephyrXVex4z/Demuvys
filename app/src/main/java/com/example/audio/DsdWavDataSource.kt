package com.example.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlin.math.pow

/**
 * DataSource personalizado de Media3 que delega archivos estándar (FLAC, WAV, ALAC, M4A, MP4, MP3,
 * AAC, OGG, OPUS, MKA, etc.) directamente a DefaultDataSource sin lecturas adicionales de cabecera,
 * y convierte al vuelo únicamente formatos Hi-Res sin demuxer nativo en Media3
 * (DSD .dsf/.dff sin DST y AIFF/AIFC sin compresión) a flujo WAV PCM/Float.
 */
@OptIn(UnstableApi::class)
class DsdAwareDataSource(
    private val context: Context,
    private val delegate: DataSource
) : BaseDataSource(/* isNetwork = */ false) {

    private var activeUri: Uri? = null
    private var bridgeWavBytes: ByteArray? = null
    private var bridgeReadPos: Int = 0
    private var bridgeRemainingLimit: Long = Long.MAX_VALUE
    private var usingBridgeMode = false
    private var delegateOpened = false
    private var transferOpened = false

    override fun open(dataSpec: DataSpec): Long {
        transferOpened = false
        delegateOpened = false
        usingBridgeMode = false
        bridgeWavBytes = null
        bridgeReadPos = 0
        bridgeRemainingLimit = Long.MAX_VALUE
        activeUri = dataSpec.uri

        transferInitializing(dataSpec)

        val bridged = tryBridgeToWav(context, dataSpec.uri)
        if (bridged != null) {
            usingBridgeMode = true
            bridgeWavBytes = bridged
            val startPos = dataSpec.position.coerceIn(0L, bridged.size.toLong()).toInt()
            bridgeReadPos = startPos
            val available = (bridged.size - startPos).toLong()
            val length = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                min(available, dataSpec.length)
            } else {
                available
            }
            bridgeRemainingLimit = if (dataSpec.length != C.LENGTH_UNSET.toLong()) length else Long.MAX_VALUE
            transferStarted(dataSpec)
            transferOpened = true
            return length
        }

        return try {
            val length = delegate.open(dataSpec)
            delegateOpened = true
            transferStarted(dataSpec)
            transferOpened = true
            length
        } catch (t: Throwable) {
            if (delegateOpened) {
                runCatching { delegate.close() }
                delegateOpened = false
            }
            throw t
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!usingBridgeMode) {
            val read = delegate.read(buffer, offset, length)
            if (read > 0) bytesTransferred(read)
            return read
        }

        val data = bridgeWavBytes ?: return C.RESULT_END_OF_INPUT
        if (bridgeReadPos >= data.size || bridgeRemainingLimit <= 0L) return C.RESULT_END_OF_INPUT
        val capped = min(length.toLong(), min((data.size - bridgeReadPos).toLong(), bridgeRemainingLimit)).toInt()
        if (capped <= 0) return C.RESULT_END_OF_INPUT
        System.arraycopy(data, bridgeReadPos, buffer, offset, capped)
        bridgeReadPos += capped
        if (bridgeRemainingLimit != Long.MAX_VALUE) {
            bridgeRemainingLimit -= capped.toLong()
        }
        bytesTransferred(capped)
        return capped
    }

    override fun getUri(): Uri? = activeUri

    override fun close() {
        activeUri = null
        bridgeWavBytes = null
        bridgeReadPos = 0
        bridgeRemainingLimit = Long.MAX_VALUE
        try {
            if (delegateOpened) {
                delegate.close()
            }
        } finally {
            delegateOpened = false
            usingBridgeMode = false
            if (transferOpened) {
                transferOpened = false
                transferEnded()
            }
        }
    }

    class Factory(private val context: Context) : DataSource.Factory {
        private val defaultFactory = DefaultDataSource.Factory(context)
        override fun createDataSource(): DataSource =
            DsdAwareDataSource(context, defaultFactory.createDataSource())
    }

    companion object {
        internal enum class BridgeKind {
            NONE,
            DSF,
            DFF,
            AIFF
        }

        private val BRIDGE_CANDIDATE_EXTENSIONS = setOf("dsf", "dff", "aif", "aiff", "aifc")
        private val STANDARD_PASSTHROUGH_EXTENSIONS = setOf(
            "m4a", "mp4", "m4b", "m4r", "m4p", "aac", "alac",
            "mp3", "flac", "wav", "wave", "ogg", "oga", "opus",
            "mka", "mkv", "weba", "webm", "ac3", "eac3", "dts",
            "wma", "ape", "wv", "tta", "mid", "midi"
        )
        private val BRIDGE_CANDIDATE_MIMES = setOf(
            "audio/x-dsf", "audio/dsf", "audio/x-dff", "audio/dff",
            "audio/aiff", "audio/x-aiff"
        )
        private val STANDARD_PASSTHROUGH_MIMES = setOf(
            "audio/mp4", "video/mp4", "audio/m4a", "audio/x-m4a",
            "audio/aac", "audio/aacp", "audio/alac", "audio/mp4a-latm",
            "audio/mpeg", "audio/mp3", "audio/flac", "audio/x-flac",
            "audio/ogg", "application/ogg", "audio/opus",
            "audio/wav", "audio/x-wav", "audio/webm", "video/webm",
            "audio/x-matroska", "video/x-matroska", "audio/ac3", "audio/eac3"
        )

        private val probeCacheLock = Any()
        private val uriKindCache = LruCache<String, BridgeKind>(256)

        @VisibleForTesting
        internal val headerProbeCount = AtomicInteger(0)

        @VisibleForTesting
        internal fun clearProbeCacheForTesting() {
            synchronized(probeCacheLock) {
                uriKindCache.evictAll()
            }
            headerProbeCount.set(0)
        }

        private fun openUriStream(context: Context, uri: Uri): InputStream? {
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val path = uri.path
                if (!path.isNullOrBlank()) {
                    val file = File(path)
                    if (file.exists() && file.canRead()) {
                        return file.inputStream()
                    }
                }
            }
            return runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
        }

        private fun detectBridgeKind(header: ByteArray): BridgeKind {
            if (header.size < 12) return BridgeKind.NONE
            val h0 = ascii(header, 0, 4)
            return when {
                h0 == "DSD " -> BridgeKind.DSF
                h0 == "FRM8" && ascii(header, 8, 4) == "DSD " -> BridgeKind.DFF
                h0 == "FORM" && ascii(header, 8, 4).let { it == "AIFF" || it == "AIFC" } -> BridgeKind.AIFF
                else -> BridgeKind.NONE
            }
        }

        internal fun isBridgeableHeader(header: ByteArray): Boolean =
            detectBridgeKind(header) != BridgeKind.NONE

        private fun resolveExtensionHint(context: Context, uri: Uri): String {
            val fromPath = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringAfterLast('.', "")
                ?.lowercase()
                .orEmpty()
            if (fromPath.isNotBlank() && fromPath.length <= 6) return fromPath

            if (!uri.scheme.equals("file", ignoreCase = true)) {
                val displayName = runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull()
                val ext = displayName?.substringAfterLast('.', "")?.lowercase().orEmpty()
                if (ext.isNotBlank() && ext.length <= 6) return ext
            }
            return ""
        }

        private fun resolveMimeHint(context: Context, uri: Uri): String {
            if (uri.scheme.equals("file", ignoreCase = true)) return ""
            return runCatching { context.contentResolver.getType(uri)?.trim()?.lowercase().orEmpty() }.getOrDefault("")
        }

        private fun resolveBridgeKind(context: Context, uri: Uri): BridgeKind {
            val cacheKey = uri.toString()
            synchronized(probeCacheLock) {
                uriKindCache.get(cacheKey)?.let { return it }
            }

            val ext = resolveExtensionHint(context, uri)
            val mime = resolveMimeHint(context, uri)

            // Contenedores estándar (M4A, MP4, FLAC, MP3, WAV, OGG, etc.): nunca abrir cabecera aquí.
            if (ext in STANDARD_PASSTHROUGH_EXTENSIONS ||
                (mime in STANDARD_PASSTHROUGH_MIMES && ext !in BRIDGE_CANDIDATE_EXTENSIONS)
            ) {
                synchronized(probeCacheLock) {
                    uriKindCache.put(cacheKey, BridgeKind.NONE)
                }
                return BridgeKind.NONE
            }

            // Solo sondear cabecera cuando la extensión/MIME apunta a DSD/AIFF o es desconocida.
            val shouldProbe = ext in BRIDGE_CANDIDATE_EXTENSIONS ||
                mime in BRIDGE_CANDIDATE_MIMES ||
                (ext.isEmpty() && (mime.isEmpty() || mime == "application/octet-stream"))

            if (!shouldProbe) {
                synchronized(probeCacheLock) {
                    uriKindCache.put(cacheKey, BridgeKind.NONE)
                }
                return BridgeKind.NONE
            }

            headerProbeCount.incrementAndGet()
            val probedKind = runCatching {
                val probe = ByteArray(16)
                openUriStream(context, uri)?.use { input ->
                    val read = input.read(probe)
                    if (read < 12) BridgeKind.NONE else detectBridgeKind(probe.copyOf(read))
                } ?: BridgeKind.NONE
            }.getOrDefault(BridgeKind.NONE)

            synchronized(probeCacheLock) {
                uriKindCache.put(cacheKey, probedKind)
            }
            return probedKind
        }

        private fun tryBridgeToWav(context: Context, uri: Uri): ByteArray? {
            return runCatching {
                val kind = resolveBridgeKind(context, uri)
                if (kind == BridgeKind.NONE) return null
                val all = openUriStream(context, uri)?.use { it.readBytes() } ?: return null
                when (kind) {
                    BridgeKind.DSF -> decodeDsfBytes(all)
                    BridgeKind.DFF -> decodeDffBytes(all)
                    BridgeKind.AIFF -> decodeAiffBytes(all)
                    BridgeKind.NONE -> null
                }
            }.getOrNull()
        }

        /**
         * Decimador 32:1 DSD (.dsf LSB-first) -> WAV PCM Float 32-bit (88.2 kHz para DSD64).
         */
        internal fun decodeDsfBytes(all: ByteArray): ByteArray? {
            if (all.size < 92) return null
            if (ascii(all, 0, 4) != "DSD ") return null

            val bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN)
            val fmtOffset = 28
            if (ascii(all, fmtOffset, 4) != "fmt ") return null
            val channels = bb.getInt(fmtOffset + 24).coerceIn(1, 2)
            val dsdSampleRate = bb.getInt(fmtOffset + 28)
            val sampleCountPerChannel = bb.getLong(fmtOffset + 36)
            val blockSizePerChannel = bb.getInt(fmtOffset + 40).coerceAtLeast(4096)

            val fmtChunkSize = bb.getLong(fmtOffset + 4).toInt()
            val dataOffset = fmtOffset + fmtChunkSize
            if (dataOffset + 12 > all.size || ascii(all, dataOffset, 4) != "data") return null
            val pcmSampleRate = (dsdSampleRate / 32).coerceIn(44100, 352800)

            val payloadStart = dataOffset + 12
            val pcmOut = ByteArrayOutputStream()
            pcmOut.write(ByteArray(44))

            var pos = payloadStart
            var remainingSamples = sampleCountPerChannel
            val floatBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)

            while (pos + blockSizePerChannel * channels <= all.size && remainingSamples > 0) {
                val blockBytes = min(blockSizePerChannel, ((remainingSamples + 7) / 8).toInt())
                var bIdx = 0
                while (bIdx + 3 < blockBytes) {
                    for (ch in 0 until channels) {
                        val chOffset = pos + ch * blockSizePerChannel + bIdx
                        var ones = 0
                        for (byteStep in 0 until 4) {
                            ones += Integer.bitCount(all[chOffset + byteStep].toInt() and 0xFF)
                        }
                        val sample = ((ones - 16) / 16.0f).coerceIn(-1f, 1f)
                        floatBuf.clear()
                        floatBuf.putFloat(sample)
                        pcmOut.write(floatBuf.array())
                    }
                    bIdx += 4
                }
                pos += blockSizePerChannel * channels
                remainingSamples -= blockSizePerChannel * 8L
            }

            val wavBytes = pcmOut.toByteArray()
            val dataSize = wavBytes.size - 44
            if (dataSize <= 0) return null
            writeWavHeader(
                target = wavBytes,
                formatTag = 3, // IEEE Float 32-bit
                channels = channels,
                sampleRate = pcmSampleRate,
                bitsPerSample = 32,
                dataSize = dataSize
            )
            return wavBytes
        }

        /**
         * Decimador 32:1 DSD (.dff / DSDIFF sin compresión DST) -> WAV PCM Float 32-bit.
         */
        internal fun decodeDffBytes(all: ByteArray): ByteArray? {
            if (all.size < 40) return null
            if (ascii(all, 0, 4) != "FRM8" || ascii(all, 12, 4) != "DSD ") return null

            val bb = ByteBuffer.wrap(all).order(ByteOrder.BIG_ENDIAN)
            var dsdSampleRate = 2_822_400
            var channels = 2
            var compressionId = "DSD "
            var dsdDataOffset = -1
            var dsdDataSize = 0

            var offset = 16
            while (offset + 12 <= all.size) {
                val chunkId = ascii(all, offset, 4)
                val chunkSize = bb.getLong(offset + 4)
                if (chunkSize < 0L) break
                val dataStart = offset + 12
                val safeEnd = min(all.size.toLong(), dataStart.toLong() + chunkSize).toInt()

                when (chunkId) {
                    "PROP" -> {
                        if (dataStart + 4 <= safeEnd && ascii(all, dataStart, 4) == "SND ") {
                            var sub = dataStart + 4
                            while (sub + 12 <= safeEnd) {
                                val subId = ascii(all, sub, 4)
                                val subSize = bb.getLong(sub + 4)
                                if (subSize < 0L) break
                                val subStart = sub + 12
                                val subEnd = min(safeEnd.toLong(), subStart.toLong() + subSize).toInt()
                                when (subId) {
                                    "FS  " -> if (subStart + 4 <= subEnd) {
                                        dsdSampleRate = bb.getInt(subStart)
                                    }
                                    "CHNL" -> if (subStart + 2 <= subEnd) {
                                        channels = bb.getShort(subStart).toInt().coerceIn(1, 2)
                                    }
                                    "CMPR" -> if (subStart + 4 <= subEnd) {
                                        compressionId = ascii(all, subStart, 4)
                                    }
                                }
                                val pad = if ((subSize and 1L) != 0L) 1 else 0
                                val nextSub = subStart.toLong() + subSize + pad
                                if (nextSub <= sub) break
                                sub = nextSub.coerceAtMost(safeEnd.toLong()).toInt()
                            }
                        }
                    }
                    "DSD " -> {
                        dsdDataOffset = dataStart
                        dsdDataSize = (safeEnd - dataStart).coerceAtLeast(0)
                    }
                    "DST " -> {
                        // DSDIFF comprimido con DST no soportado sin decodificador DST dedicado
                        return null
                    }
                }

                val pad = if ((chunkSize and 1L) != 0L) 1 else 0
                val next = dataStart.toLong() + chunkSize + pad
                if (next <= offset) break
                offset = next.coerceAtMost(all.size.toLong()).toInt()
            }

            if (compressionId != "DSD " || dsdDataOffset < 0 || dsdDataSize < channels * 4) return null

            val pcmSampleRate = (dsdSampleRate / 32).coerceIn(44100, 352800)
            val pcmOut = ByteArrayOutputStream()
            pcmOut.write(ByteArray(44))

            val frameStep = channels
            val fourFramesBytes = frameStep * 4
            var pos = dsdDataOffset
            val endPos = dsdDataOffset + dsdDataSize
            val floatBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)

            while (pos + fourFramesBytes <= endPos) {
                for (ch in 0 until channels) {
                    var ones = 0
                    for (frame in 0 until 4) {
                        val b = all[pos + frame * frameStep + ch].toInt() and 0xFF
                        ones += Integer.bitCount(b)
                    }
                    val sample = ((ones - 16) / 16.0f).coerceIn(-1f, 1f)
                    floatBuf.clear()
                    floatBuf.putFloat(sample)
                    pcmOut.write(floatBuf.array())
                }
                pos += fourFramesBytes
            }

            val wavBytes = pcmOut.toByteArray()
            val dataSize = wavBytes.size - 44
            if (dataSize <= 0) return null
            writeWavHeader(
                target = wavBytes,
                formatTag = 3,
                channels = channels,
                sampleRate = pcmSampleRate,
                bitsPerSample = 32,
                dataSize = dataSize
            )
            return wavBytes
        }

        /**
         * Convierte AIFF / AIFC sin compresión (NONE, sowt, fl32/FL32, in24, in32) a flujo WAV PCM/Float LE.
         */
        internal fun decodeAiffBytes(all: ByteArray): ByteArray? {
            if (all.size < 20) return null
            if (ascii(all, 0, 4) != "FORM") return null
            val formType = ascii(all, 8, 4)
            if (formType != "AIFF" && formType != "AIFC") return null
            val isAifc = formType == "AIFC"

            val bb = ByteBuffer.wrap(all).order(ByteOrder.BIG_ENDIAN)
            var channels = 0
            var sampleSizeBits = 0
            var sampleRateHz = 0
            var compressionType = "NONE"
            var ssndAudioOffset = -1
            var ssndAudioEnd = -1

            var offset = 12
            while (offset + 8 <= all.size) {
                val chunkId = ascii(all, offset, 4)
                val chunkSize = bb.getInt(offset + 4).toLong() and 0xFFFFFFFFL
                val dataStart = offset + 8
                val safeEnd = min(all.size.toLong(), dataStart.toLong() + chunkSize).toInt()

                when (chunkId) {
                    "COMM" -> {
                        if (dataStart + 18 <= safeEnd) {
                            channels = bb.getShort(dataStart).toInt().coerceIn(1, 8)
                            sampleSizeBits = bb.getShort(dataStart + 6).toInt()
                            sampleRateHz = parseIeee80BitExtended(all, dataStart + 8).toInt().coerceIn(8000, 384000)
                            if (isAifc && dataStart + 22 <= safeEnd) {
                                compressionType = ascii(all, dataStart + 18, 4)
                            }
                        }
                    }
                    "SSND" -> {
                        if (dataStart + 8 <= safeEnd) {
                            val soundOffset = (bb.getInt(dataStart).toLong() and 0xFFFFFFFFL).toInt()
                            val candidateStart = dataStart + 8 + soundOffset
                            if (candidateStart <= safeEnd) {
                                ssndAudioOffset = candidateStart
                                ssndAudioEnd = safeEnd
                            }
                        }
                    }
                }

                val pad = if ((chunkSize and 1L) != 0L) 1L else 0L
                val next = dataStart.toLong() + chunkSize + pad
                if (next <= offset) break
                offset = next.coerceAtMost(all.size.toLong()).toInt()
            }

            if (channels <= 0 || sampleRateHz <= 0 || ssndAudioOffset < 0 || ssndAudioEnd <= ssndAudioOffset) {
                return null
            }

            val compLower = compressionType.lowercase()
            val isSupportedComp = compLower == "none" || compLower == "sowt" ||
                compLower == "fl32" || compLower == "in24" || compLower == "in32"
            if (!isSupportedComp) return null

            val effectiveBits = when (compLower) {
                "fl32" -> 32
                "in24" -> 24
                "in32" -> 32
                else -> sampleSizeBits
            }
            if (effectiveBits !in setOf(8, 16, 24, 32)) return null

            val bytesPerSample = effectiveBits / 8
            val rawAudioLen = ssndAudioEnd - ssndAudioOffset
            val alignedLen = (rawAudioLen / (bytesPerSample * channels)) * (bytesPerSample * channels)
            if (alignedLen <= 0) return null

            val wavBytes = ByteArray(44 + alignedLen)
            val formatTag = if (compLower == "fl32") 3 else 1
            writeWavHeader(
                target = wavBytes,
                formatTag = formatTag,
                channels = channels,
                sampleRate = sampleRateHz,
                bitsPerSample = effectiveBits,
                dataSize = alignedLen
            )

            val srcEnd = ssndAudioOffset + alignedLen
            when {
                compLower == "sowt" -> {
                    // Little-endian ya compatible con WAV
                    System.arraycopy(all, ssndAudioOffset, wavBytes, 44, alignedLen)
                }
                effectiveBits == 8 -> {
                    // AIFF PCM 8-bit es signed [-128..127]; WAV PCM 8-bit es unsigned [0..255]
                    var src = ssndAudioOffset
                    var dst = 44
                    while (src < srcEnd) {
                        wavBytes[dst++] = ((all[src++].toInt() + 128) and 0xFF).toByte()
                    }
                }
                effectiveBits == 16 -> {
                    var src = ssndAudioOffset
                    var dst = 44
                    while (src + 1 < srcEnd) {
                        wavBytes[dst] = all[src + 1]
                        wavBytes[dst + 1] = all[src]
                        src += 2
                        dst += 2
                    }
                }
                effectiveBits == 24 -> {
                    var src = ssndAudioOffset
                    var dst = 44
                    while (src + 2 < srcEnd) {
                        wavBytes[dst] = all[src + 2]
                        wavBytes[dst + 1] = all[src + 1]
                        wavBytes[dst + 2] = all[src]
                        src += 3
                        dst += 3
                    }
                }
                effectiveBits == 32 -> {
                    var src = ssndAudioOffset
                    var dst = 44
                    while (src + 3 < srcEnd) {
                        wavBytes[dst] = all[src + 3]
                        wavBytes[dst + 1] = all[src + 2]
                        wavBytes[dst + 2] = all[src + 1]
                        wavBytes[dst + 3] = all[src]
                        src += 4
                        dst += 4
                    }
                }
            }
            return wavBytes
        }

        private fun parseIeee80BitExtended(bytes: ByteArray, offset: Int): Double {
            if (offset + 10 > bytes.size) return 0.0
            val expRaw = ((bytes[offset].toInt() and 0x7F) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
            var hiMant = 0L
            for (i in 2..5) {
                hiMant = (hiMant shl 8) or (bytes[offset + i].toInt() and 0xFF).toLong()
            }
            if (expRaw == 0 && hiMant == 0L) return 0.0
            val exponent = expRaw - 16383 - 31
            return hiMant.toDouble() * 2.0.pow(exponent.toDouble())
        }

        private fun writeWavHeader(
            target: ByteArray,
            formatTag: Int,
            channels: Int,
            sampleRate: Int,
            bitsPerSample: Int,
            dataSize: Int
        ) {
            val blockAlign = channels * (bitsPerSample / 8)
            val byteRate = sampleRate * blockAlign
            val hdr = ByteBuffer.wrap(target, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
            hdr.putInt(36 + dataSize)
            hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
            hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
            hdr.putInt(16)
            hdr.putShort(formatTag.toShort())
            hdr.putShort(channels.toShort())
            hdr.putInt(sampleRate)
            hdr.putInt(byteRate)
            hdr.putShort(blockAlign.toShort())
            hdr.putShort(bitsPerSample.toShort())
            hdr.put("data".toByteArray(Charsets.US_ASCII))
            hdr.putInt(dataSize)
        }

        private fun ascii(bytes: ByteArray, offset: Int, len: Int): String {
            if (offset < 0 || offset + len > bytes.size) return ""
            return String(bytes, offset, len, Charsets.US_ASCII)
        }
    }
}
