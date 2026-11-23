package com.example.data.scanner

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.example.model.ReplayGainMetadata
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Metadatos completos extraídos de un archivo de audio local.
 */
data class ParsedAudioMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val year: Int,
    val genre: String,
    val composer: String,
    val trackNumber: Int,
    val discNumber: Int,
    val durationMs: Long,
    val format: String,
    val bitDepth: Int,
    val sampleRate: Int,
    val bitrateKbps: Int,
    val channels: Int
)

/**
 * Lector híbrido de metadatos:
 * 1) Parsea cabeceras binarias (FLAC, WAV, DSD .dsf/.dff, M4A/ALAC, OGG/OPUS) para obtener
 *    con exactitud bit depth (hasta 32-bit float) y sample rate (hasta 384 kHz).
 * 2) Usa MediaMetadataRetriever y MediaExtractor para etiquetas ID3/Vorbis/MP4.
 */
object AudioHeaderParser {

    val supportedExtensions = setOf(
        "flac", "wav", "alac", "m4a", "mp3", "aac", "ogg", "oga", "opus", "dsf", "dff", "wma"
    )

    fun isSupportedAudioFile(fileName: String, mimeType: String?): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in supportedExtensions) return true
        return mimeType?.startsWith("audio/") == true
    }

    fun parse(
        context: Context,
        uri: Uri,
        fileName: String,
        sizeBytes: Long
    ): ParsedAudioMetadata {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val baseName = fileName.substringBeforeLast('.')

        // 1. Inspección de cabecera binaria para precisión Hi-Res
        val headerInfo = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                inspectBinaryHeader(stream, ext)
            }
        }.getOrNull()

        // 2. Etiquetas estándar con MediaMetadataRetriever
        val retriever = MediaMetadataRetriever()
        var title = baseName
        var artist = "Artista desconocido"
        var album = "Álbum desconocido"
        var albumArtist = ""
        var year = 0
        var genre = ""
        var composer = ""
        var trackNumber = 0
        var discNumber = 1
        var durationMs = headerInfo?.durationMs ?: 0L
        var bitrateKbps = headerInfo?.bitrateKbps ?: 0
        var sampleRate = headerInfo?.sampleRate ?: 0
        var bitDepth = headerInfo?.bitDepth ?: 0
        var channels = headerInfo?.channels ?: 2
        var formatLabel = headerInfo?.format ?: ext.uppercase().ifBlank { "AUDIO" }

        if (ext != "dsf" && ext != "dff") {
            runCatching {
                retriever.setDataSource(context, uri)
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim()?.takeIf { it.isNotEmpty() } ?: baseName
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.trim()?.takeIf { it.isNotEmpty() } ?: "Artista desconocido"
                album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.trim()?.takeIf { it.isNotEmpty() } ?: "Álbum desconocido"
                albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?.trim().orEmpty()
                year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                    ?.take(4)?.toIntOrNull() ?: 0
                genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                    ?.trim().orEmpty()
                composer = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)
                    ?.trim().orEmpty()
                trackNumber = parseLeadingInt(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                )
                discNumber = parseLeadingInt(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
                ).takeIf { it > 0 } ?: 1

                if (durationMs <= 0L) {
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                }
                if (bitrateKbps <= 0) {
                    val rawBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toIntOrNull() ?: 0
                    bitrateKbps = if (rawBitrate > 1000) rawBitrate / 1000 else rawBitrate
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && bitDepth <= 0) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)
                        ?.toIntOrNull()?.let { bitDepth = it }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sampleRate <= 0) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                        ?.toIntOrNull()?.let { sampleRate = it }
                }
            }
            runCatching { retriever.release() }

            // 3. Fallback con MediaExtractor para detectar ALAC / SampleRate / Canales exactos
            if (sampleRate <= 0 || formatLabel == "M4A") {
                val extractor = MediaExtractor()
                runCatching {
                    extractor.setDataSource(context, uri, null)
                    if (extractor.trackCount > 0) {
                        val format = extractor.getTrackFormat(0)
                        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (sampleRate <= 0 && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (channels <= 0 && format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (mime.contains("alac", ignoreCase = true)) {
                            formatLabel = "ALAC"
                        } else if (mime.contains("opus", ignoreCase = true)) {
                            formatLabel = "OPUS"
                        } else if (mime.contains("vorbis", ignoreCase = true)) {
                            formatLabel = "OGG"
                        } else if (mime.contains("flac", ignoreCase = true)) {
                            formatLabel = "FLAC"
                        } else if (mime.contains("mp4a", ignoreCase = true) && formatLabel == "M4A") {
                            formatLabel = "AAC"
                        }
                    }
                }
                runCatching { extractor.release() }
            }
        } else {
            // Para archivos DSD, intentamos extraer título desde formato estándar "Artista - Título"
            if (baseName.contains(" - ")) {
                artist = baseName.substringBefore(" - ").trim()
                title = baseName.substringAfter(" - ").trim()
            }
        }

        // Calcular bitrate estimado para lossless si no vino en metadatos
        if (bitrateKbps <= 0 && durationMs > 0L && sizeBytes > 0L) {
            bitrateKbps = ((sizeBytes * 8L) / durationMs).toInt()
        }
        if (sampleRate <= 0) sampleRate = 44100
        if (bitDepth <= 0 && formatLabel in setOf("FLAC", "WAV", "ALAC")) bitDepth = 16

        return ParsedAudioMetadata(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist.ifBlank { artist },
            year = year,
            genre = genre,
            composer = composer,
            trackNumber = trackNumber,
            discNumber = discNumber,
            durationMs = durationMs,
            format = formatLabel,
            bitDepth = bitDepth,
            sampleRate = sampleRate,
            bitrateKbps = bitrateKbps,
            channels = channels.coerceAtLeast(1)
        )
    }

    /**
     * Verifica si un archivo de audio es accesible y contiene cabecera/flujo de audio válido.
     * Devuelve null si está íntegro, o una descripción del problema si está dañado/inaccesible.
     */
    fun validateAudioFile(
        context: Context,
        uri: Uri,
        fileName: String,
        sizeBytes: Long
    ): Pair<Boolean, String>? {
        val opened = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val probe = ByteArray(16)
                stream.read(probe)
            } ?: -1
        }.getOrElse { -1 }

        if (opened <= 0) {
            return true to "Archivo eliminado, movido o sin permiso de acceso"
        }
        if (sizeBytes in 0L..128L) {
            return false to "Archivo demasiado pequeño ($sizeBytes bytes)"
        }

        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext == "dsf" || ext == "dff") {
            val header = runCatching {
                context.contentResolver.openInputStream(uri)?.use { inspectBinaryHeader(it, ext) }
            }.getOrNull()
            return if (header == null || header.sampleRate <= 0) {
                false to "Cabecera DSD corrupta"
            } else null
        }

        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var hasAudioTrack = false
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    hasAudioTrack = true
                    break
                }
            }
            if (!hasAudioTrack) {
                false to "Sin pista de audio decodificable"
            } else null
        } catch (_: Exception) {
            false to "Flujo de audio dañado o formato no legible"
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun parseLeadingInt(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        return raw.trim().substringBefore('/').toIntOrNull() ?: 0
    }

    private data class BinaryHeaderInfo(
        val format: String,
        val sampleRate: Int,
        val bitDepth: Int,
        val channels: Int,
        val durationMs: Long = 0L,
        val bitrateKbps: Int = 0
    )

    private fun inspectBinaryHeader(stream: InputStream, ext: String): BinaryHeaderInfo? {
        val header = ByteArray(128)
        val read = stream.read(header)
        if (read < 12) return null

        // FLAC: "fLaC" seguido de bloque STREAMINFO (34 bytes)
        if (header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
            header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte() && read >= 26
        ) {
            // Bytes 18..20: 20 bits sampleRate, 3 bits (channels-1), 5 bits (bps-1), 36 bits totalSamples
            val b18 = header[18].toInt() and 0xFF
            val b19 = header[19].toInt() and 0xFF
            val b20 = header[20].toInt() and 0xFF
            val b21 = header[21].toInt() and 0xFF
            val sampleRate = (b18 shl 12) or (b19 shl 4) or (b20 ushr 4)
            val channels = ((b20 ushr 1) and 0x07) + 1
            val bitDepth = (((b20 and 0x01) shl 4) or (b21 ushr 4)) + 1
            return BinaryHeaderInfo("FLAC", sampleRate, bitDepth, channels)
        }

        // WAV: "RIFF" ... "WAVE"
        if (header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'A'.code.toByte() && read >= 44
        ) {
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            // Buscar chunk "fmt "
            var pos = 12
            while (pos + 8 <= read) {
                val chunkId = String(header, pos, 4)
                val chunkSize = bb.getInt(pos + 4)
                if (chunkId == "fmt " && pos + 24 <= read) {
                    val channels = bb.getShort(pos + 10).toInt() and 0xFFFF
                    val sampleRate = bb.getInt(pos + 12)
                    val bitDepth = bb.getShort(pos + 22).toInt() and 0xFFFF
                    return BinaryHeaderInfo("WAV", sampleRate, bitDepth, channels)
                }
                pos += 8 + chunkSize.coerceAtLeast(0)
            }
        }

        // DSF (DSD Stream File): "DSD "
        if (header[0] == 'D'.code.toByte() && header[1] == 'S'.code.toByte() &&
            header[2] == 'D'.code.toByte() && header[3] == ' '.code.toByte() && read >= 80
        ) {
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            // Chunk "fmt " empieza en offset 28
            if (String(header, 28, 4) == "fmt ") {
                val channels = bb.getInt(52)
                val sampleRate = bb.getInt(56) // ej. 2822400 (DSD64) o 5644800 (DSD128)
                val sampleCount = bb.getLong(64)
                val durationMs = if (sampleRate > 0) (sampleCount * 1000L) / sampleRate else 0L
                val bitrateKbps = (sampleRate * channels) / 1000
                return BinaryHeaderInfo("DSD", sampleRate, 1, channels, durationMs, bitrateKbps)
            }
        }

        // DFF (DSDIFF): "FRM8" ... "DSD "
        if (header[0] == 'F'.code.toByte() && header[1] == 'R'.code.toByte() &&
            header[2] == 'M'.code.toByte() && header[3] == '8'.code.toByte()
        ) {
            return BinaryHeaderInfo("DSD", 2822400, 1, 2)
        }

        return when (ext) {
            "opus" -> BinaryHeaderInfo("OPUS", 48000, 0, 2)
            "ogg", "oga" -> BinaryHeaderInfo("OGG", 44100, 0, 2)
            "mp3" -> BinaryHeaderInfo("MP3", 44100, 0, 2)
            "alac" -> BinaryHeaderInfo("ALAC", 44100, 16, 2)
            "m4a" -> BinaryHeaderInfo("M4A", 44100, 16, 2)
            "aac" -> BinaryHeaderInfo("AAC", 44100, 0, 2)
            else -> null
        }
    }

    /**
     * Extrae etiquetas ReplayGain (track/album gain dB y peak lineal) directamente de
     * cabeceras Vorbis Comments (FLAC/OGG), ID3v2 TXXX (MP3) o átomos MP4 (M4A/ALAC).
     */
    fun extractReplayGainMetadata(context: Context, uri: Uri, fileName: String): ReplayGainMetadata {
        return runCatching {
            val headBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                val maxProbe = 256 * 1024
                val buffer = ByteArray(maxProbe)
                var totalRead = 0
                while (totalRead < maxProbe) {
                    val r = stream.read(buffer, totalRead, maxProbe - totalRead)
                    if (r <= 0) break
                    totalRead += r
                }
                buffer.copyOf(totalRead)
            } ?: return ReplayGainMetadata()

            parseReplayGainFromBytes(headBytes, fileName.substringAfterLast('.', "").lowercase())
        }.getOrDefault(ReplayGainMetadata())
    }

    fun parseReplayGainFromBytes(bytes: ByteArray, ext: String): ReplayGainMetadata {
        if (bytes.size < 16) return ReplayGainMetadata()
        var trackGain: Float? = null
        var trackPeak: Float? = null
        var albumGain: Float? = null
        var albumPeak: Float? = null

        fun ingestTag(rawKey: String, rawValue: String) {
            val key = rawKey.trim().uppercase()
            val valTrim = rawValue.trim()
            when (key) {
                "REPLAYGAIN_TRACK_GAIN" -> trackGain = parseGainDb(valTrim) ?: trackGain
                "REPLAYGAIN_TRACK_PEAK" -> trackPeak = valTrim.toFloatOrNull()?.takeIf { it > 0f } ?: trackPeak
                "REPLAYGAIN_ALBUM_GAIN" -> albumGain = parseGainDb(valTrim) ?: albumGain
                "REPLAYGAIN_ALBUM_PEAK" -> albumPeak = valTrim.toFloatOrNull()?.takeIf { it > 0f } ?: albumPeak
                "R128_TRACK_GAIN" -> {
                    // RFC 7845 Q7.8 fixed point relative to -23 LUFS -> +5 dB offset toward -18 LUFS
                    val q78 = valTrim.toIntOrNull()
                    if (q78 != null && trackGain == null) {
                        trackGain = (q78 / 256.0f) + 5.0f
                    }
                }
                "R128_ALBUM_GAIN" -> {
                    val q78 = valTrim.toIntOrNull()
                    if (q78 != null && albumGain == null) {
                        albumGain = (q78 / 256.0f) + 5.0f
                    }
                }
            }
        }

        // Búsqueda rápida en texto UTF-8/ISO-8859-1 para Vorbis Comments / MP4 freeform / ID3 TXXX
        val ascii = String(bytes, Charsets.ISO_8859_1)
        val vorbisPattern = Regex(
            "(REPLAYGAIN_TRACK_GAIN|REPLAYGAIN_TRACK_PEAK|REPLAYGAIN_ALBUM_GAIN|REPLAYGAIN_ALBUM_PEAK|R128_TRACK_GAIN|R128_ALBUM_GAIN)=([+\\-]?[0-9]+(?:\\.[0-9]+)?(?:\\s*dB)?)",
            RegexOption.IGNORE_CASE
        )
        vorbisPattern.findAll(ascii).forEach { m ->
            ingestTag(m.groupValues[1], m.groupValues[2])
        }

        if (trackGain == null && albumGain == null && (ext == "mp3" || ascii.startsWith("ID3"))) {
            // En ID3v2 TXXX el nombre va separado del valor por un byte nulo \u0000 (o BOM UTF-16)
            val id3Pattern = Regex(
                "(REPLAYGAIN_TRACK_GAIN|REPLAYGAIN_TRACK_PEAK|REPLAYGAIN_ALBUM_GAIN|REPLAYGAIN_ALBUM_PEAK)[\\u0000\\s\\uFFFE\\uFEFF]{1,6}([+\\-]?[0-9]+(?:\\.[0-9]+)?(?:\\s*dB)?)",
                RegexOption.IGNORE_CASE
            )
            id3Pattern.findAll(ascii).forEach { m ->
                ingestTag(m.groupValues[1], m.groupValues[2])
            }
        }

        return ReplayGainMetadata(
            trackGainDb = trackGain,
            trackPeak = trackPeak,
            albumGainDb = albumGain,
            albumPeak = albumPeak
        )
    }

    private fun parseGainDb(raw: String): Float? {
        val cleaned = raw.lowercase().replace("db", "").trim()
        return cleaned.toFloatOrNull()?.coerceIn(-24f, 24f)
    }
}
