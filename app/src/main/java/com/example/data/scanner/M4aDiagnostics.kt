package com.example.data.scanner

import android.content.Context
import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import com.example.audio.DeviceAudioCodecInspector
import com.example.audio.alac.AlacConfig
import com.example.model.DecoderPreference
import com.example.model.ReplayGainMetadata
import com.example.model.Song
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

enum class M4aFailureCategory {
    NONE,
    ALAC_NO_DECODER,
    AAC_UNSUPPORTED_PROFILE,
    UNSUPPORTED_AUDIO_CODEC,
    DRM_PROTECTED,
    CORRUPT_MOOV
}

data class M4aInspectionResult(
    val containerFormat: String = "M4A",
    val formatLabel: String = "M4A",
    val codecName: String = "AAC",
    val mimeType: String = MimeTypes.AUDIO_AAC,
    val profileLabel: String = "AAC-LC",
    val audioObjectType: Int = 0,
    val sampleRate: Int = 0,
    val bitDepth: Int = 0,
    val channels: Int = 2,
    val durationMs: Long = 0L,
    val bitrateKbps: Int = 0,
    val hasMoov: Boolean = false,
    val hasMdat: Boolean = false,
    val moovAtEnd: Boolean = false,
    val hasStsd: Boolean = false,
    val hasSampleTables: Boolean = false,
    val totalSampleCount: Long = 0L,
    val totalSampleBytes: Long = 0L,
    val isDrmProtected: Boolean = false,
    val drmScheme: String? = null,
    val isCorruptMoov: Boolean = false,
    val failureCategory: M4aFailureCategory = M4aFailureCategory.NONE,
    val isPlayable: Boolean = true,
    val failureReason: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val year: Int = 0,
    val genre: String? = null,
    val composer: String? = null,
    val trackNumber: Int = 0,
    val discNumber: Int = 0,
    val replayGain: ReplayGainMetadata = ReplayGainMetadata(),
    val rawArtists: List<String> = emptyList(),
    val rawAlbumArtists: List<String> = emptyList(),
    val releaseTypes: List<String> = emptyList()
)

data class PlaybackFailureNotice(
    val songTitle: String,
    val summaryMessage: String,
    val codec: String,
    val mimeType: String,
    val profile: String,
    val media3ErrorCode: Int,
    val media3ErrorName: String,
    val decoderPreference: String,
    val diagnosticText: String
)

/**
 * Inspector profundo de contenedores MP4/M4A/ALAC basado en recorrido seekable de átomos
 * (`ftyp`, `mdat`, `moov` incluso al final del archivo, `stsd`, `alac`, `esds`, `sinf`/`drms`).
 * Identifica motivos exactos de fallo sin depender de límites pequeños de cabecera.
 */
object M4aDiagnostics {

    private const val MAX_MOOV_BYTES = 32L * 1024L * 1024L

    private interface RandomReader {
        val totalSize: Long
        fun readAt(offset: Long, count: Int): ByteArray?
    }

    private class ByteArrayReader(private val data: ByteArray) : RandomReader {
        override val totalSize: Long = data.size.toLong()
        override fun readAt(offset: Long, count: Int): ByteArray? {
            if (offset < 0L || count <= 0 || offset + count > totalSize) return null
            return data.copyOfRange(offset.toInt(), (offset + count).toInt())
        }
    }

    private class FileChannelReader(
        private val channel: FileChannel,
        override val totalSize: Long
    ) : RandomReader {
        override fun readAt(offset: Long, count: Int): ByteArray? {
            if (offset < 0L || count <= 0 || offset + count > totalSize) return null
            val out = ByteArray(count)
            val buf = ByteBuffer.wrap(out)
            var pos = offset
            while (buf.hasRemaining()) {
                val r = channel.read(buf, pos)
                if (r <= 0) return null
                pos += r
            }
            return out
        }
    }

    fun isMp4Container(header: ByteArray, ext: String = ""): Boolean {
        if (header.size >= 8 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            return true
        }
        return ext.lowercase() in setOf("m4a", "mp4", "m4b", "m4r", "m4p", "alac")
    }

    fun inspectUri(
        context: Context,
        uri: Uri,
        fileName: String,
        sizeBytes: Long = 0L,
        decoderPreference: DecoderPreference = DecoderPreference.AUTO
    ): M4aInspectionResult? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val file = File(path)
                if (file.exists() && file.canRead()) {
                    return inspectFile(file, ext, decoderPreference)
                }
            }
        }

        val pfdResult = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                    val len = channel.size().takeIf { it > 0L } ?: sizeBytes
                    if (len > 0L) {
                        inspectReader(FileChannelReader(channel, len), ext, decoderPreference)
                    } else null
                }
            }
        }.getOrNull()
        if (pfdResult != null) return pfdResult

        val streamBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        return inspectBytes(streamBytes, ext, sizeBytes, decoderPreference)
    }

    fun inspectFile(
        file: File,
        ext: String = file.extension.lowercase(),
        decoderPreference: DecoderPreference = DecoderPreference.AUTO
    ): M4aInspectionResult? {
        if (!file.exists() || !file.canRead()) return null
        return runCatching {
            FileInputStream(file).channel.use { ch ->
                inspectReader(FileChannelReader(ch, ch.size()), ext, decoderPreference)
            }
        }.getOrNull()
    }

    fun inspectBytes(
        bytes: ByteArray,
        ext: String = "m4a",
        totalSizeOverride: Long = bytes.size.toLong(),
        decoderPreference: DecoderPreference = DecoderPreference.AUTO
    ): M4aInspectionResult {
        val effectiveSize = maxOf(bytes.size.toLong(), totalSizeOverride)
        return inspectReader(ByteArrayReader(bytes), ext, decoderPreference, declaredTotalSize = effectiveSize)
    }

    private fun inspectReader(
        reader: RandomReader,
        ext: String,
        decoderPreference: DecoderPreference,
        declaredTotalSize: Long = reader.totalSize
    ): M4aInspectionResult {
        val totalLen = reader.totalSize
        val effectiveTotalSize = maxOf(totalLen, declaredTotalSize)
        val containerLabel = if (ext.equals("mp4", true)) "MP4" else "M4A"

        var hasFtyp = false
        var hasMoov = false
        var hasMdat = false
        var moovStart = -1L
        var mdatStart = -1L
        var moovBytes: ByteArray? = null
        var corruptReason: String? = null

        var pos = 0L
        while (pos + 8L <= totalLen) {
            val hdr = reader.readAt(pos, 8) ?: break
            val bb = ByteBuffer.wrap(hdr).order(ByteOrder.BIG_ENDIAN)
            val size32 = bb.getInt(0).toLong() and 0xFFFFFFFFL
            val type = String(hdr, 4, 4, Charsets.ISO_8859_1)

            var headerLen = 8L
            val actualSize = when (size32) {
                0L -> totalLen - pos
                1L -> {
                    val extHdr = reader.readAt(pos + 8L, 8)
                    if (extHdr == null) {
                        corruptReason = "Cabecera extendida de 64 bits truncada en '$type'"
                        break
                    }
                    headerLen = 16L
                    ByteBuffer.wrap(extHdr).order(ByteOrder.BIG_ENDIAN).getLong()
                }
                else -> size32
            }

            if (actualSize < headerLen) {
                corruptReason = "Tamaño de átomo '$type' inválido ($actualSize bytes)"
                break
            }
            if (pos + actualSize > totalLen) {
                if (type == "moov" || !hasMoov) {
                    corruptReason = "Átomo '$type' truncado (${pos + actualSize} > $totalLen bytes)"
                }
                break
            }

            when (type) {
                "ftyp" -> hasFtyp = true
                "mdat" -> {
                    hasMdat = true
                    if (mdatStart < 0L) mdatStart = pos
                }
                "moov" -> {
                    hasMoov = true
                    moovStart = pos
                    if (actualSize <= MAX_MOOV_BYTES) {
                        moovBytes = reader.readAt(pos, actualSize.toInt())
                        if (moovBytes == null) {
                            corruptReason = "No se pudo leer el átomo 'moov' completo"
                        }
                    }
                }
            }
            pos += actualSize
        }

        val moovAtEnd = hasMoov && hasMdat && moovStart > mdatStart
        val isM4p = ext.equals("m4p", ignoreCase = true)

        if (isM4p && !hasMoov) {
            return M4aInspectionResult(
                containerFormat = containerLabel,
                formatLabel = "M4P",
                codecName = "FairPlay DRM",
                mimeType = MimeTypes.AUDIO_AAC,
                profileLabel = "DRM (.m4p)",
                isDrmProtected = true,
                drmScheme = "FairPlay (.m4p)",
                failureCategory = M4aFailureCategory.DRM_PROTECTED,
                isPlayable = false,
                failureReason = "Archivo protegido con DRM (.m4p). MuZicBit no reproduce archivos cifrados."
            )
        }

        if (!hasMoov || moovBytes == null) {
            val detail = corruptReason ?: if (!hasFtyp && totalLen < 12L) {
                "archivo demasiado corto ($totalLen bytes)"
            } else {
                "átomo 'moov' ausente o incompleto"
            }
            return M4aInspectionResult(
                containerFormat = containerLabel,
                formatLabel = containerLabel,
                codecName = containerLabel,
                mimeType = MimeTypes.AUDIO_AAC,
                profileLabel = "Desconocido",
                hasMoov = hasMoov,
                hasMdat = hasMdat,
                moovAtEnd = moovAtEnd,
                isCorruptMoov = true,
                failureCategory = M4aFailureCategory.CORRUPT_MOOV,
                isPlayable = false,
                failureReason = "Archivo $containerLabel dañado: $detail."
            )
        }

        return analyzeMoovBox(
            moovBytes = moovBytes,
            containerLabel = containerLabel,
            ext = ext,
            totalSizeBytes = effectiveTotalSize,
            hasMdat = hasMdat,
            moovAtEnd = moovAtEnd,
            isHeaderSnippetOnly = declaredTotalSize > totalLen && !hasMdat,
            topLevelCorruptReason = corruptReason,
            decoderPreference = decoderPreference
        )
    }

    private fun analyzeMoovBox(
        moovBytes: ByteArray,
        containerLabel: String,
        ext: String,
        totalSizeBytes: Long,
        hasMdat: Boolean,
        moovAtEnd: Boolean,
        isHeaderSnippetOnly: Boolean,
        topLevelCorruptReason: String?,
        decoderPreference: DecoderPreference
    ): M4aInspectionResult {
        val bb = ByteBuffer.wrap(moovBytes).order(ByteOrder.BIG_ENDIAN)
        var detectedFormat = if (ext == "alac") "ALAC" else containerLabel
        var detectedCodec = if (ext == "alac") "ALAC" else "AAC"
        var detectedMime = if (ext == "alac") MimeTypes.AUDIO_ALAC else MimeTypes.AUDIO_AAC
        var profileLabel = if (ext == "alac") "ALAC" else "AAC"
        var audioObjectType = 0
        var sampleRate = 0
        var channels = 2
        var bitDepth = if (ext == "alac") 16 else 0
        var durationMs = 0L
        var alacConfigError: String? = null

        var hasStsd = false
        var hasStcoOrCo64 = false
        var hasStsz = false
        var stszSampleCount = 0L
        var stszTotalBytes = 0L
        var atomTreeCorrupt: String? = topLevelCorruptReason

        var isDrm = ext.equals("m4p", ignoreCase = true)
        var drmScheme: String? = if (isDrm) "FairPlay (.m4p)" else null

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        val rawArtists = mutableListOf<String>()
        val rawAlbumArtists = mutableListOf<String>()
        val releaseTypes = mutableListOf<String>()
        var genre: String? = null
        var composer: String? = null
        var year = 0
        var trackNumber = 0
        var discNumber = 0

        var rgTrackGain: Float? = null
        var rgTrackPeak: Float? = null
        var rgAlbumGain: Float? = null
        var rgAlbumPeak: Float? = null

        var foundAudioEntry = false

        fun parseEsds(esdsStart: Int, esdsEnd: Int) {
            if (esdsStart + 4 >= esdsEnd) return
            var p = esdsStart + 4 // skip version/flags

            fun readDescrLength(): Int {
                var len = 0
                var count = 0
                while (p < esdsEnd && count < 4) {
                    val b = moovBytes[p++].toInt() and 0xFF
                    len = (len shl 7) or (b and 0x7F)
                    count++
                    if ((b and 0x80) == 0) break
                }
                return len
            }

            while (p + 2 <= esdsEnd) {
                val tag = moovBytes[p++].toInt() and 0xFF
                val len = readDescrLength()
                if (len <= 0 || p + len > esdsEnd) break
                when (tag) {
                    0x03 -> {
                        // ES_Descriptor: skip ES_ID (2B) + flags (1B) + optional fields
                        if (p + 3 > esdsEnd) break
                        val flags = moovBytes[p + 2].toInt() and 0xFF
                        p += 3
                        if ((flags and 0x80) != 0) p += 2
                        if ((flags and 0x40) != 0 && p < esdsEnd) {
                            val urlLen = moovBytes[p].toInt() and 0xFF
                            p += 1 + urlLen
                        }
                        if ((flags and 0x20) != 0) p += 2
                        continue
                    }
                    0x04 -> {
                        // DecoderConfigDescriptor: 13 bytes fixed header before DecoderSpecificInfo
                        if (p + 13 > esdsEnd) break
                        val oti = moovBytes[p].toInt() and 0xFF
                        p += 13
                        when (oti) {
                            0x69, 0x6B -> {
                                detectedFormat = "MP3"
                                detectedCodec = "MP3"
                                detectedMime = MimeTypes.AUDIO_MPEG
                                profileLabel = "MPEG Audio Layer III"
                            }
                            0xA5 -> {
                                detectedFormat = "AC3"
                                detectedCodec = "AC-3"
                                detectedMime = MimeTypes.AUDIO_AC3
                                profileLabel = "Dolby Digital (AC-3)"
                            }
                            0xA6 -> {
                                detectedFormat = "EAC3"
                                detectedCodec = "E-AC-3"
                                detectedMime = MimeTypes.AUDIO_E_AC3
                                profileLabel = "Dolby Digital Plus (E-AC-3)"
                            }
                        }
                        continue
                    }
                    0x05 -> {
                        // DecoderSpecificInfo -> AudioSpecificConfig
                        val ascLen = minOf(len, esdsEnd - p)
                        if (ascLen >= 2) {
                            val asc = parseAudioSpecificConfig(moovBytes, p, ascLen)
                            if (asc != null) {
                                audioObjectType = asc.audioObjectType
                                profileLabel = asc.profileLabel
                                if (asc.sampleRate > 0) sampleRate = asc.sampleRate
                                if (asc.channelCount > 0) channels = asc.channelCount
                            }
                        }
                        p += len
                    }
                    else -> p += len
                }
            }
        }

        fun parseStsd(payloadStart: Int, atomEnd: Int) {
            if (payloadStart + 16 > atomEnd) {
                atomTreeCorrupt = "Átomo 'stsd' incompleto"
                return
            }
            hasStsd = true
            val entryCount = bb.getInt(payloadStart + 4)
            if (entryCount <= 0) {
                atomTreeCorrupt = "Átomo 'stsd' sin entradas de códec"
                return
            }
            var entryPos = payloadStart + 8
            for (idx in 0 until entryCount) {
                if (entryPos + 8 > atomEnd) {
                    atomTreeCorrupt = "Entrada 'stsd' truncada"
                    break
                }
                val entrySize = bb.getInt(entryPos).toLong() and 0xFFFFFFFFL
                val entryType = String(moovBytes, entryPos + 4, 4, Charsets.ISO_8859_1)
                if (entrySize < 8L || entryPos + entrySize > atomEnd) {
                    atomTreeCorrupt = "Tamaño de entrada 'stsd' inválido ($entryType)"
                    break
                }
                val entryEnd = (entryPos + entrySize).toInt()
                val isAudioCandidate = entryType in setOf(
                    "alac", "mp4a", "ac-3", "ec-3", "mlpa", "ac-4", "fLaC", "Opus",
                    "enca", "drms", "drmi", "samr", "sawb", "twos", "sowt", "lpcm", ".mp3"
                )
                if (isAudioCandidate && !foundAudioEntry) {
                    foundAudioEntry = true
                    val qtVersion = if (entryPos + 18 <= entryEnd) {
                        bb.getShort(entryPos + 16).toInt() and 0xFFFF
                    } else 0
                    if (entryPos + 36 <= entryEnd) {
                        val ch = bb.getShort(entryPos + 24).toInt() and 0xFFFF
                        val srFixed = ((bb.getInt(entryPos + 32).toLong() and 0xFFFFFFFFL) ushr 16).toInt()
                        if (ch in 1..16) channels = ch
                        if (srFixed > 0 && sampleRate <= 0) sampleRate = srFixed
                    }
                    val childOffset = when (qtVersion) {
                        1 -> 36 + 16
                        2 -> 72
                        else -> 36
                    }
                    val subStart = (entryPos + childOffset).coerceAtMost(entryEnd)

                    when (entryType) {
                        "enca", "drms", "drmi" -> {
                            isDrm = true
                            drmScheme = "CENC/FairPlay ($entryType)"
                            profileLabel = "DRM ($entryType)"
                            detectedCodec = "DRM ($entryType)"
                        }
                        "alac" -> {
                            detectedFormat = "ALAC"
                            detectedCodec = "ALAC"
                            detectedMime = MimeTypes.AUDIO_ALAC
                            var sp = subStart
                            var parsedCookie = false
                            while (sp + 8 <= entryEnd) {
                                val sSize = bb.getInt(sp).toLong() and 0xFFFFFFFFL
                                val sType = String(moovBytes, sp + 4, 4, Charsets.ISO_8859_1)
                                if (sSize < 8L || sp + sSize > entryEnd) break
                                if (sType == "alac" && sSize >= 36L) {
                                    val cookie = moovBytes.copyOfRange(sp, (sp + sSize).toInt())
                                    try {
                                        val cfg = AlacConfig.parseMagicCookie(cookie)
                                        bitDepth = cfg.bitDepth
                                        channels = cfg.numChannels
                                        sampleRate = cfg.sampleRate
                                        profileLabel = "ALAC ${cfg.bitDepth}-bit"
                                        parsedCookie = true
                                    } catch (e: Exception) {
                                        alacConfigError = e.message
                                    }
                                } else if (sType == "sinf") {
                                    isDrm = true
                                    drmScheme = "FairPlay/CENC (sinf)"
                                }
                                sp += sSize.toInt()
                            }
                            if (!parsedCookie && bitDepth <= 0) {
                                bitDepth = 16
                                profileLabel = "ALAC"
                            }
                        }
                        "mp4a" -> {
                            detectedFormat = "M4A"
                            detectedCodec = "AAC"
                            detectedMime = MimeTypes.AUDIO_AAC
                            profileLabel = "AAC-LC"
                            var sp = subStart
                            while (sp + 8 <= entryEnd) {
                                val sSize = bb.getInt(sp).toLong() and 0xFFFFFFFFL
                                val sType = String(moovBytes, sp + 4, 4, Charsets.ISO_8859_1)
                                if (sSize < 8L || sp + sSize > entryEnd) break
                                when (sType) {
                                    "esds" -> parseEsds(sp + 8, (sp + sSize).toInt())
                                    "sinf" -> {
                                        isDrm = true
                                        drmScheme = "CENC/DRM (sinf)"
                                    }
                                }
                                sp += sSize.toInt()
                            }
                        }
                        "ec-3" -> {
                            detectedFormat = "EAC3"
                            detectedCodec = "E-AC-3"
                            detectedMime = MimeTypes.AUDIO_E_AC3
                            profileLabel = "Dolby Digital Plus (E-AC-3)"
                        }
                        "ac-3" -> {
                            detectedFormat = "AC3"
                            detectedCodec = "AC-3"
                            detectedMime = MimeTypes.AUDIO_AC3
                            profileLabel = "Dolby Digital (AC-3)"
                        }
                        "mlpa" -> {
                            detectedFormat = "TRUEHD"
                            detectedCodec = "Dolby TrueHD"
                            detectedMime = MimeTypes.AUDIO_TRUEHD
                            profileLabel = "Dolby TrueHD"
                        }
                        "ac-4" -> {
                            detectedFormat = "AC4"
                            detectedCodec = "AC-4"
                            detectedMime = MimeTypes.AUDIO_AC4
                            profileLabel = "Dolby AC-4"
                        }
                        "fLaC" -> {
                            detectedFormat = "FLAC"
                            detectedCodec = "FLAC"
                            detectedMime = MimeTypes.AUDIO_FLAC
                            profileLabel = "FLAC en MP4"
                            if (bitDepth <= 0) bitDepth = 24
                        }
                        "Opus" -> {
                            detectedFormat = "OPUS"
                            detectedCodec = "Opus"
                            detectedMime = MimeTypes.AUDIO_OPUS
                            profileLabel = "Opus en MP4"
                            sampleRate = 48000
                        }
                        ".mp3" -> {
                            detectedFormat = "MP3"
                            detectedCodec = "MP3"
                            detectedMime = MimeTypes.AUDIO_MPEG
                            profileLabel = "MP3 en MP4"
                        }
                    }
                }
                entryPos = entryEnd
            }
        }

        fun walkAtoms(start: Int, end: Int) {
            var p = start
            while (p + 8 <= end) {
                val size32 = bb.getInt(p).toLong() and 0xFFFFFFFFL
                val type = String(moovBytes, p + 4, 4, Charsets.ISO_8859_1)
                val headerLen = if (size32 == 1L && p + 16 <= end) 16 else 8
                val size = when {
                    size32 == 0L -> (end - p).toLong()
                    size32 == 1L && p + 16 <= end -> bb.getLong(p + 8)
                    else -> size32
                }
                if (size < headerLen) {
                    atomTreeCorrupt = "Átomo '$type' malformado en moov"
                    break
                }
                if (p + size > end) {
                    atomTreeCorrupt = "Átomo '$type' truncado dentro de moov"
                    break
                }
                val payloadStart = p + headerLen
                val atomEnd = (p + size).toInt()

                when (type) {
                    "moov", "trak", "mdia", "minf", "stbl", "udta", "ilst" -> walkAtoms(payloadStart, atomEnd)
                    "meta" -> if (payloadStart + 4 <= atomEnd) walkAtoms(payloadStart + 4, atomEnd)
                    "sinf", "schi" -> {
                        isDrm = true
                        if (drmScheme == null) drmScheme = "DRM ($type)"
                        walkAtoms(payloadStart, atomEnd)
                    }
                    "mdhd" -> if (payloadStart + 20 <= atomEnd) {
                        val ver = moovBytes[payloadStart].toInt() and 0xFF
                        if (ver == 0 && payloadStart + 20 <= atomEnd) {
                            val ts = bb.getInt(payloadStart + 12).toLong() and 0xFFFFFFFFL
                            val dur = bb.getInt(payloadStart + 16).toLong() and 0xFFFFFFFFL
                            if (ts > 0L && dur > 0L) durationMs = (dur * 1000L) / ts
                        } else if (ver == 1 && payloadStart + 32 <= atomEnd) {
                            val ts = bb.getInt(payloadStart + 20).toLong() and 0xFFFFFFFFL
                            val dur = bb.getLong(payloadStart + 24)
                            if (ts > 0L && dur > 0L) durationMs = (dur * 1000L) / ts
                        }
                    }
                    "mvhd" -> if (durationMs <= 0L && payloadStart + 20 <= atomEnd) {
                        val ver = moovBytes[payloadStart].toInt() and 0xFF
                        if (ver == 0 && payloadStart + 20 <= atomEnd) {
                            val ts = bb.getInt(payloadStart + 12).toLong() and 0xFFFFFFFFL
                            val dur = bb.getInt(payloadStart + 16).toLong() and 0xFFFFFFFFL
                            if (ts > 0L && dur > 0L) durationMs = (dur * 1000L) / ts
                        } else if (ver == 1 && payloadStart + 32 <= atomEnd) {
                            val ts = bb.getInt(payloadStart + 20).toLong() and 0xFFFFFFFFL
                            val dur = bb.getLong(payloadStart + 24)
                            if (ts > 0L && dur > 0L) durationMs = (dur * 1000L) / ts
                        }
                    }
                    "stsd" -> parseStsd(payloadStart, atomEnd)
                    "stco" -> {
                        if (payloadStart + 8 <= atomEnd) {
                            hasStcoOrCo64 = true
                        } else {
                            atomTreeCorrupt = "Tabla 'stco' truncada"
                        }
                    }
                    "co64" -> {
                        if (payloadStart + 8 <= atomEnd) {
                            hasStcoOrCo64 = true
                        } else {
                            atomTreeCorrupt = "Tabla 'co64' truncada"
                        }
                    }
                    "stsz" -> {
                        if (payloadStart + 12 <= atomEnd) {
                            hasStsz = true
                            val uniformSize = bb.getInt(payloadStart + 4).toLong() and 0xFFFFFFFFL
                            val count = bb.getInt(payloadStart + 8).toLong() and 0xFFFFFFFFL
                            stszSampleCount = count
                            if (uniformSize > 0L) {
                                stszTotalBytes = uniformSize * count
                            } else {
                                val availableEntries = ((atomEnd - (payloadStart + 12)) / 4).toLong()
                                if (availableEntries < count) {
                                    atomTreeCorrupt = "Tabla 'stsz' truncada ($availableEntries/$count entradas)"
                                } else {
                                    var sum = 0L
                                    var ep = payloadStart + 12
                                    for (i in 0 until count.toInt()) {
                                        sum += bb.getInt(ep).toLong() and 0xFFFFFFFFL
                                        ep += 4
                                    }
                                    stszTotalBytes = sum
                                }
                            }
                        } else {
                            atomTreeCorrupt = "Tabla 'stsz' truncada"
                        }
                    }
                    "\u00A9nam", "\u00A9ART", "\u00A9alb", "aART", "\u00A9gen", "\u00A9wrt", "\u00A9day", "trkn", "disk" -> {
                        var ip = payloadStart
                        while (ip + 16 <= atomEnd) {
                            val sz = bb.getInt(ip)
                            val t = String(moovBytes, ip + 4, 4, Charsets.ISO_8859_1)
                            if (sz < 16 || ip + sz > atomEnd) break
                            if (t == "data") {
                                val ps = ip + 16
                                val pl = sz - 16
                                when (type) {
                                    "trkn" -> if (pl >= 4 && trackNumber <= 0) {
                                        trackNumber = (bb.getShort(ps + 2).toInt() and 0xFFFF)
                                    }
                                    "disk" -> if (pl >= 4 && discNumber <= 0) {
                                        discNumber = (bb.getShort(ps + 2).toInt() and 0xFFFF)
                                    }
                                    else -> if (pl > 0) {
                                        val dataType = bb.getInt(ip + 8)
                                        val valueBytes = moovBytes.copyOfRange(ps, ps + pl)
                                        val txt = when (dataType) {
                                            2 -> com.example.text.TextEncodingFixer.decodeTagBytes(valueBytes, declaredEncoding = 2)
                                            1 -> com.example.text.TextEncodingFixer.decodeTagBytes(valueBytes, declaredEncoding = 3)
                                            else -> com.example.text.TextEncodingFixer.decodeGenericTagBytes(valueBytes)
                                        }.trim()
                                        if (txt.isNotEmpty()) {
                                            when (type) {
                                                "\u00A9nam" -> if (title == null) title = txt
                                                "\u00A9ART" -> {
                                                    if (artist == null) artist = txt
                                                    rawArtists.add(txt)
                                                }
                                                "\u00A9alb" -> if (album == null) album = txt
                                                "aART" -> {
                                                    if (albumArtist == null) albumArtist = txt
                                                    rawAlbumArtists.add(txt)
                                                }
                                                "\u00A9gen" -> if (genre == null) genre = txt
                                                "\u00A9wrt" -> if (composer == null) composer = txt
                                                "\u00A9day" -> if (year <= 0) year = txt.take(4).toIntOrNull() ?: 0
                                            }
                                        }
                                    }
                                }
                                if (type != "\u00A9ART" && type != "aART") break
                            }
                            ip += sz
                        }
                    }
                    "----" -> {
                        val freeform = parseITunesFreeformAtom(moovBytes, payloadStart, atomEnd)
                        if (freeform != null) {
                            val (nameKey, valueText) = freeform
                            when (nameKey.uppercase()) {
                                "REPLAYGAIN_TRACK_GAIN" -> rgTrackGain = parseReplayGainDb(valueText) ?: rgTrackGain
                                "REPLAYGAIN_TRACK_PEAK" -> rgTrackPeak = valueText.toFloatOrNull()?.takeIf { it > 0f } ?: rgTrackPeak
                                "REPLAYGAIN_ALBUM_GAIN" -> rgAlbumGain = parseReplayGainDb(valueText) ?: rgAlbumGain
                                "REPLAYGAIN_ALBUM_PEAK" -> rgAlbumPeak = valueText.toFloatOrNull()?.takeIf { it > 0f } ?: rgAlbumPeak
                                "MUSICBRAINZ ALBUM TYPE", "RELEASETYPE", "RELEASE TYPE" -> releaseTypes.add(valueText)
                                "ARTISTS" -> rawArtists.add(valueText)
                                "ALBUMARTISTS" -> rawAlbumArtists.add(valueText)
                            }
                        }
                    }
                }
                p = atomEnd
            }
        }

        walkAtoms(0, moovBytes.size)

        val effectiveSampleRate = if (sampleRate > 0) sampleRate else 44100
        val bitrateKbps = if (durationMs > 0L && totalSizeBytes > 0L) {
            ((totalSizeBytes * 8L) / durationMs).toInt()
        } else 0

        val hasSampleTables = hasStcoOrCo64 && hasStsz
        val isCorrupt = atomTreeCorrupt != null || !hasStsd || (!isHeaderSnippetOnly && !hasSampleTables)

        val failureCategory: M4aFailureCategory
        val isPlayable: Boolean
        val failureReason: String?

        when {
            isDrm -> {
                failureCategory = M4aFailureCategory.DRM_PROTECTED
                isPlayable = false
                failureReason = "Archivo protegido con DRM (${drmScheme ?: "cifrado"}). MuZicBit no reproduce archivos con DRM."
            }
            isCorrupt -> {
                failureCategory = M4aFailureCategory.CORRUPT_MOOV
                isPlayable = false
                val detail = atomTreeCorrupt ?: when {
                    !hasStsd -> "falta descriptor 'stsd'"
                    !hasStcoOrCo64 -> "falta tabla 'stco'/'co64'"
                    else -> "falta tabla 'stsz'"
                }
                failureReason = "Archivo $containerLabel dañado o 'moov' incompleto ($detail)."
            }
            detectedCodec == "ALAC" -> {
                val nativeAlac = DeviceAudioCodecInspector.hasNativeAlacDecoder()
                when {
                    alacConfigError != null -> {
                        failureCategory = M4aFailureCategory.ALAC_NO_DECODER
                        isPlayable = false
                        failureReason = "ALAC incompatible: $alacConfigError."
                    }
                    decoderPreference == DecoderPreference.NATIVE_ONLY && !nativeAlac -> {
                        failureCategory = M4aFailureCategory.ALAC_NO_DECODER
                        isPlayable = false
                        failureReason = "ALAC sin decodificador nativo en este dispositivo (cambia Decodificador a Automático para activar el decodificador ALAC integrado)."
                    }
                    else -> {
                        failureCategory = M4aFailureCategory.NONE
                        isPlayable = true
                        failureReason = null
                    }
                }
            }
            detectedMime in setOf(MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_AC4) -> {
                val supported = DeviceAudioCodecInspector.hasDecoderForMime(detectedMime)
                if (!supported) {
                    failureCategory = M4aFailureCategory.UNSUPPORTED_AUDIO_CODEC
                    isPlayable = false
                    failureReason = "$profileLabel ($detectedMime) en M4A no soportado por el decodificador del dispositivo."
                } else {
                    failureCategory = M4aFailureCategory.NONE
                    isPlayable = true
                    failureReason = null
                }
            }
            detectedMime == MimeTypes.AUDIO_AAC && audioObjectType > 0 -> {
                val aacSupported = DeviceAudioCodecInspector.isAacObjectTypeSupported(audioObjectType, effectiveSampleRate)
                if (!aacSupported) {
                    failureCategory = M4aFailureCategory.AAC_UNSUPPORTED_PROFILE
                    isPlayable = false
                    failureReason = "Perfil AAC no soportado ($profileLabel, $effectiveSampleRate Hz) en este dispositivo."
                } else {
                    failureCategory = M4aFailureCategory.NONE
                    isPlayable = true
                    failureReason = null
                }
            }
            else -> {
                failureCategory = M4aFailureCategory.NONE
                isPlayable = true
                failureReason = null
            }
        }

        return M4aInspectionResult(
            containerFormat = containerLabel,
            formatLabel = detectedFormat,
            codecName = detectedCodec,
            mimeType = detectedMime,
            profileLabel = profileLabel,
            audioObjectType = audioObjectType,
            sampleRate = effectiveSampleRate,
            bitDepth = bitDepth,
            channels = channels.coerceIn(1, 8),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            hasMoov = true,
            hasMdat = hasMdat,
            moovAtEnd = moovAtEnd,
            hasStsd = hasStsd,
            hasSampleTables = hasSampleTables,
            totalSampleCount = stszSampleCount,
            totalSampleBytes = stszTotalBytes,
            isDrmProtected = isDrm,
            drmScheme = drmScheme,
            isCorruptMoov = isCorrupt,
            failureCategory = failureCategory,
            isPlayable = isPlayable,
            failureReason = failureReason,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            year = year,
            genre = genre,
            composer = composer,
            trackNumber = trackNumber,
            discNumber = discNumber,
            replayGain = ReplayGainMetadata(
                trackGainDb = rgTrackGain,
                trackPeak = rgTrackPeak,
                albumGainDb = rgAlbumGain,
                albumPeak = rgAlbumPeak
            ),
            rawArtists = rawArtists.toList(),
            rawAlbumArtists = rawAlbumArtists.toList(),
            releaseTypes = releaseTypes.toList()
        )
    }

    /**
     * Genera un diagnóstico completo al fallar Media3, indicando códec, MIME, perfil y código Media3.
     */
    fun diagnosePlaybackFailure(
        context: Context,
        song: Song,
        error: PlaybackException,
        decoderPreference: DecoderPreference
    ): PlaybackFailureNotice {
        val ext = song.fileName.substringAfterLast('.', "").lowercase()
        val isM4aFamily = ext in setOf("m4a", "mp4", "m4b", "m4r", "m4p", "alac") ||
            song.containerFormat.uppercase() in setOf("M4A", "MP4", "ALAC")

        val inspected = if (isM4aFamily) {
            runCatching {
                inspectUri(context, Uri.parse(song.uri), song.fileName, song.sizeBytes, decoderPreference)
            }.getOrNull()
        } else null

        val codec = inspected?.codecName ?: song.codecName.ifBlank { song.format.ifBlank { "Desconocido" } }
        val mime = inspected?.mimeType ?: guessMimeFromSong(song, ext)
        val profile = inspected?.profileLabel ?: when {
            codec.equals("ALAC", true) -> "ALAC ${song.bitDepth.takeIf { it > 0 } ?: 16}-bit"
            codec.equals("EAC3", true) || codec.equals("E-AC-3", true) -> "Dolby Digital Plus (E-AC-3)"
            else -> codec
        }

        val rootCause = generateSequence(error as Throwable?) { it.cause }
            .lastOrNull()
            ?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
            ?.takeIf { it.isNotBlank() }

        val isAudioSinkError = error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED

        val summary = when {
            isAudioSinkError -> {
                val failingStage = com.example.audio.ZephyrDspCoordinator.identifyFailingProcessor(error)
                "Error de salida AudioTrack/DSP ($failingStage): ${rootCause ?: error.errorCodeName}"
            }
            inspected?.failureReason != null -> inspected.failureReason
            song.unsupportedReason != null -> song.unsupportedReason
            codec.equals("ALAC", true) && decoderPreference == DecoderPreference.NATIVE_ONLY ->
                "ALAC sin decodificador nativo (cambia Decodificador a Automático para usar ALAC integrado)."
            codec.equals("ALAC", true) ->
                "Fallo de decodificación ALAC ($profile, ${song.sampleRate} Hz, ${song.channels} ch)."
            mime == MimeTypes.AUDIO_E_AC3 || mime == MimeTypes.AUDIO_AC3 ->
                "$profile ($mime) no soportado por el decodificador del dispositivo."
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "Decodificador no disponible para $codec ($profile)."
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                "Contenedor $codec dañado o tabla 'moov' incompleta."
            else -> "Error al reproducir $codec ($profile): ${error.errorCodeName}"
        }

        val diagnosticText = buildString {
            appendLine("=== Diagnóstico de fallo MuZicBit ===")
            appendLine("Pista: ${song.title}")
            appendLine("Archivo: ${song.fileName}")
            appendLine("Motivo: $summary")
            appendLine("Códec: $codec")
            appendLine("MIME: $mime")
            appendLine("Perfil: $profile")
            appendLine("Muestra: ${song.bitDepth.takeIf { it > 0 } ?: 16}-bit • ${song.sampleRate} Hz • ${song.channels} ch")
            appendLine("Preferencia decodificador: ${decoderPreference.label}")
            appendLine("Código Media3: ${error.errorCodeName} (${error.errorCode})")
            if (inspected != null) {
                appendLine("Estructura MP4: moov=${inspected.hasMoov}, moovAlFinal=${inspected.moovAtEnd}, stsd=${inspected.hasStsd}, tablas=${inspected.hasSampleTables}, drm=${inspected.isDrmProtected}")
            }
            if (rootCause != null) {
                appendLine("Causa técnica: $rootCause")
            }
        }.trimEnd()

        return PlaybackFailureNotice(
            songTitle = song.title,
            summaryMessage = summary,
            codec = codec,
            mimeType = mime,
            profile = profile,
            media3ErrorCode = error.errorCode,
            media3ErrorName = error.errorCodeName,
            decoderPreference = decoderPreference.label,
            diagnosticText = diagnosticText
        )
    }

    private fun guessMimeFromSong(song: Song, ext: String): String {
        val f = song.codecName.uppercase().ifBlank { song.format.uppercase() }
        return when {
            "ALAC" in f || ext == "alac" -> MimeTypes.AUDIO_ALAC
            "EAC3" in f || "E-AC-3" in f || ext == "eac3" -> MimeTypes.AUDIO_E_AC3
            "AC3" in f || "AC-3" in f || ext == "ac3" -> MimeTypes.AUDIO_AC3
            "TRUEHD" in f -> MimeTypes.AUDIO_TRUEHD
            "FLAC" in f || ext == "flac" -> MimeTypes.AUDIO_FLAC
            "OPUS" in f || ext == "opus" -> MimeTypes.AUDIO_OPUS
            "MP3" in f || ext == "mp3" -> MimeTypes.AUDIO_MPEG
            else -> MimeTypes.AUDIO_AAC
        }
    }

    private data class ParsedAsc(
        val audioObjectType: Int,
        val profileLabel: String,
        val sampleRate: Int,
        val channelCount: Int
    )

    private fun parseAudioSpecificConfig(data: ByteArray, offset: Int, length: Int): ParsedAsc? {
        if (offset + 2 > data.size || length < 2) return null
        val totalBits = length * 8
        var bitPos = 0

        fun readBits(n: Int): Int {
            if (bitPos + n > totalBits) return -1
            var v = 0
            for (i in 0 until n) {
                val p = offset * 8 + bitPos
                val b = (data[p ushr 3].toInt() ushr (7 - (p and 7))) and 1
                v = (v shl 1) or b
                bitPos++
            }
            return v
        }

        var aot = readBits(5)
        if (aot < 0) return null
        if (aot == 31) {
            val ext = readBits(6)
            if (ext < 0) return null
            aot = 32 + ext
        }

        val freqIdx = readBits(4)
        if (freqIdx < 0) return null
        val sampleRate = if (freqIdx == 15) {
            readBits(24).takeIf { it > 0 } ?: 0
        } else {
            AAC_SAMPLE_RATES.getOrElse(freqIdx) { 0 }
        }

        val chCfg = readBits(4).coerceAtLeast(0)
        var effectiveSr = sampleRate
        var effectiveCh = chCfg
        var effectiveAot = aot

        // Detectar SBR / PS implícitos cuando AOT es 5 (HE-AAC) o 29 (HE-AAC v2)
        if ((aot == 5 || aot == 29) && totalBits - bitPos >= 4) {
            val extFreqIdx = readBits(4)
            if (extFreqIdx == 15 && totalBits - bitPos >= 24) {
                effectiveSr = readBits(24).takeIf { it > 0 } ?: effectiveSr
            } else if (extFreqIdx in AAC_SAMPLE_RATES.indices) {
                effectiveSr = AAC_SAMPLE_RATES[extFreqIdx]
            }
        } else if (aot == 2 && totalBits - bitPos >= 11) {
            // Buscar syncExtensionType 0x2B7 (SBR) / 0x548 (PS) al final de AudioSpecificConfig
            val rem = totalBits - bitPos
            if (rem >= 16) {
                val rest = readBits(minOf(rem, 24))
                if ((rest ushr (minOf(rem, 24) - 11)) == 0x2B7) {
                    effectiveAot = 5
                }
            }
        }

        val label = when (effectiveAot) {
            1 -> "AAC Main"
            2 -> "AAC-LC"
            3 -> "AAC SSR"
            4 -> "AAC LTP"
            5 -> "HE-AAC v1 (SBR)"
            29 -> "HE-AAC v2 (PS)"
            42 -> "xHE-AAC (USAC)"
            else -> "AAC (AOT $effectiveAot)"
        }
        return ParsedAsc(
            audioObjectType = effectiveAot,
            profileLabel = label,
            sampleRate = effectiveSr,
            channelCount = effectiveCh
        )
    }

    private fun parseITunesFreeformAtom(bytes: ByteArray, start: Int, end: Int): Pair<String, String>? {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        var pos = start
        var name: String? = null
        var value: String? = null
        while (pos + 8 <= end) {
            val sz = bb.getInt(pos)
            val t = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            if (sz < 8 || pos + sz > end) break
            when (t) {
                "name" -> if (sz > 12) {
                    name = com.example.text.TextEncodingFixer.decodeGenericTagBytes(
                        bytes.copyOfRange(pos + 12, pos + sz)
                    ).trim()
                }
                "data" -> if (sz > 16) {
                    val dataType = bb.getInt(pos + 8)
                    val valueBytes = bytes.copyOfRange(pos + 16, pos + sz)
                    value = when (dataType) {
                        2 -> com.example.text.TextEncodingFixer.decodeTagBytes(valueBytes, declaredEncoding = 2)
                        1 -> com.example.text.TextEncodingFixer.decodeTagBytes(valueBytes, declaredEncoding = 3)
                        else -> com.example.text.TextEncodingFixer.decodeGenericTagBytes(valueBytes)
                    }.trim()
                }
            }
            pos += sz
        }
        return if (!name.isNullOrBlank() && !value.isNullOrBlank()) name to value else null
    }

    /**
     * Extrae diagnósticos reales (dataType, codificación detectada y bytes hex) de los átomos MP4/M4A.
     */
    fun inspectAtomDiagnostics(context: Context, uri: Uri): List<com.example.model.TagFieldDiagnostic> {
        val out = mutableListOf<com.example.model.TagFieldDiagnostic>()
        val moovBytes = runCatching {
            val fileReader: RandomReader? = if (uri.scheme.equals("file", ignoreCase = true)) {
                uri.path?.let { File(it) }?.takeIf { it.exists() && it.canRead() }?.let { f ->
                    FileInputStream(f).channel.use { ch ->
                        extractMoovBytes(FileChannelReader(ch, ch.size()))
                    }?.let { ByteArrayReader(it) }
                }
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).channel.use { ch ->
                        extractMoovBytes(FileChannelReader(ch, ch.size()))
                    }?.let { ByteArrayReader(it) }
                }
            }
            if (fileReader != null) {
                fileReader.readAt(0L, fileReader.totalSize.toInt())
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    extractMoovBytes(ByteArrayReader(stream.readBytes()))
                }
            }
        }.getOrNull() ?: return out

        val bb = ByteBuffer.wrap(moovBytes).order(ByteOrder.BIG_ENDIAN)
        val labels = mapOf(
            "\u00A9nam" to "Título (©nam)",
            "\u00A9ART" to "Artista (©ART)",
            "\u00A9alb" to "Álbum (©alb)",
            "aART" to "Artista álbum (aART)",
            "\u00A9gen" to "Género (©gen)",
            "\u00A9wrt" to "Compositor (©wrt)",
            "\u00A9cmt" to "Comentario (©cmt)"
        )

        fun walk(start: Int, end: Int) {
            var p = start
            while (p + 8 <= end) {
                val sz32 = bb.getInt(p).toLong() and 0xFFFFFFFFL
                val type = String(moovBytes, p + 4, 4, Charsets.ISO_8859_1)
                val headerLen = if (sz32 == 1L && p + 16 <= end) 16 else 8
                val size = when {
                    sz32 == 0L -> (end - p).toLong()
                    sz32 == 1L && p + 16 <= end -> bb.getLong(p + 8)
                    else -> sz32
                }
                if (size < headerLen || p + size > end) break
                val payloadStart = p + headerLen
                val atomEnd = (p + size).toInt()
                when (type) {
                    "moov", "udta", "ilst" -> walk(payloadStart, atomEnd)
                    "meta" -> if (payloadStart + 4 <= atomEnd) walk(payloadStart + 4, atomEnd)
                    in labels.keys -> {
                        var ip = payloadStart
                        while (ip + 16 <= atomEnd) {
                            val dsz = bb.getInt(ip)
                            val dt = String(moovBytes, ip + 4, 4, Charsets.ISO_8859_1)
                            if (dsz < 16 || ip + dsz > atomEnd) break
                            if (dt == "data") {
                                val dataType = bb.getInt(ip + 8)
                                val pl = dsz - 16
                                if (pl > 0) {
                                    val valueBytes = moovBytes.copyOfRange(ip + 16, ip + 16 + pl)
                                    val res = when (dataType) {
                                        2 -> com.example.text.TextEncodingFixer.decodeTagBytesDetailed(valueBytes, declaredEncoding = 2)
                                        1 -> com.example.text.TextEncodingFixer.decodeTagBytesDetailed(valueBytes, declaredEncoding = 3)
                                        else -> com.example.text.TextEncodingFixer.decodeGenericTagBytesDetailed(valueBytes)
                                    }
                                    val declared = when (dataType) {
                                        1 -> "MP4 type 1 (UTF-8)"
                                        2 -> "MP4 type 2 (UTF-16BE)"
                                        else -> "MP4 type $dataType"
                                    }
                                    out += com.example.model.TagFieldDiagnostic(
                                        fieldLabel = labels[type] ?: type,
                                        sourceTag = "MP4",
                                        declaredEncoding = declared,
                                        detectedEncoding = res.detectedEncoding,
                                        rawHex = res.rawHex,
                                        decodedValue = res.text,
                                        hasWarning = res.wasMojibakeRepaired || res.hasUnrecoverableReplacement
                                    )
                                }
                                break
                            }
                            ip += dsz
                        }
                    }
                }
                p = atomEnd
            }
        }
        walk(0, moovBytes.size)
        return out
    }

    private fun extractMoovBytes(reader: RandomReader): ByteArray? {
        val totalLen = reader.totalSize
        var pos = 0L
        while (pos + 8L <= totalLen) {
            val hdr = reader.readAt(pos, 8) ?: break
            val bb = ByteBuffer.wrap(hdr).order(ByteOrder.BIG_ENDIAN)
            val size32 = bb.getInt(0).toLong() and 0xFFFFFFFFL
            val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
            var headerLen = 8L
            val actualSize = when (size32) {
                0L -> totalLen - pos
                1L -> {
                    val extHdr = reader.readAt(pos + 8L, 8) ?: break
                    headerLen = 16L
                    ByteBuffer.wrap(extHdr).order(ByteOrder.BIG_ENDIAN).getLong()
                }
                else -> size32
            }
            if (actualSize < headerLen || pos + actualSize > totalLen) break
            if (type == "moov" && actualSize <= MAX_MOOV_BYTES) {
                return reader.readAt(pos, actualSize.toInt())
            }
            pos += actualSize
        }
        return null
    }

    private fun parseReplayGainDb(raw: String): Float? {
        val cleaned = raw.lowercase().replace("db", "").trim()
        return cleaned.toFloatOrNull()?.takeIf { it.isFinite() && it in -30f..30f }
    }

    private val AAC_SAMPLE_RATES = intArrayOf(
        96000, 88200, 64000, 48000, 44100, 32000,
        24000, 22050, 16000, 12000, 11025, 8000, 7350
    )
}
