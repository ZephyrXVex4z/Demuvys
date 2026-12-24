package com.example.data.scanner

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.example.model.DecoderPreference
import com.example.model.ReplayGainMetadata
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/**
 * Metadatos completos y resultado de compatibilidad extraídos de un archivo de audio local.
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
    val channels: Int,
    val containerFormat: String = format,
    val codecName: String = format,
    val isPlayable: Boolean = true,
    val unsupportedReason: String? = null,
    val rawArtists: List<String> = emptyList(),
    val rawAlbumArtists: List<String> = emptyList(),
    val releaseTypes: List<String> = emptyList()
)

/**
 * Lector híbrido de metadatos y detector por contenido (magic bytes):
 * 1) Identifica contenedor y códec reales por firma binaria (tolerante a extensiones incorrectas).
 * 2) Parsea cabeceras Hi-Res (FLAC, WAV, AIFF/AIFC, ALAC, OGG/OPUS, MKA/WEBM, AC3/EAC3, DSF/DFF)
 *    y marca de forma limpia formatos/códecs no viables sin bloquear el escaneo.
 * 3) Combina etiquetas Vorbis/ID3v2/MP4/EBML integradas con MediaMetadataRetriever y MediaExtractor.
 */
object AudioHeaderParser {

    val supportedExtensions = setOf(
        "mp3", "flac", "wav", "aiff", "aif", "aifc",
        "m4a", "mp4", "m4b", "m4r", "aac", "alac",
        "ogg", "oga", "opus",
        "mka", "mkv", "weba", "webm",
        "ac3", "eac3", "dts",
        "dsf", "dff",
        "wma", "ape", "wv", "tta", "mid", "midi"
    )

    private val extraAudioMimeTypes = setOf(
        "application/ogg",
        "application/x-ogg",
        "audio/x-matroska",
        "video/x-matroska",
        "audio/webm",
        "video/webm",
        "audio/ac3",
        "audio/eac3",
        "audio/vnd.dts",
        "audio/midi",
        "audio/x-midi"
    )

    fun isSupportedAudioFile(fileName: String, mimeType: String?): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in supportedExtensions) return true
        val normalizedMime = mimeType?.trim()?.lowercase() ?: return false
        return normalizedMime.startsWith("audio/") || normalizedMime in extraAudioMimeTypes
    }

    fun isDefinitiveUnsupportedReason(reason: String?): Boolean {
        val raw = reason?.trim()?.lowercase() ?: return false
        if (raw.isEmpty()) return false
        val isPlaybackError = listOf(
            "audio_track",
            "audiotrack",
            "unhandled",
            "sink",
            "dsp",
            "audioprocessor",
            "error_code_",
            "error de salida",
            "error al reproducir",
            "decodificador no disponible",
            "fallo de decodificaci",
            "media3",
            "mediacodec",
            "códec o contenedor no soportado",
            "codec o contenedor no soportado"
        ).any { it in raw }
        if (isPlaybackError) return false

        return listOf(
            "drm",
            ".m4p",
            "dañad",
            "truncad",
            "incompleto",
            "malformado",
            "sin pista de audio",
            "midi (",
            "dsdiff comprimido",
            "wma / asf",
            "monkey's audio",
            "wavpack",
            "true audio",
            "dts suelto",
            "aiff-c",
            "perfil aac no soportado",
            "en m4a no soportado",
            "alac incompatible",
            "archivo demasiado pequeño",
            "archivo demasiado corto"
        ).any { it in raw }
    }

    fun parse(
        context: Context,
        uri: Uri,
        fileName: String,
        sizeBytes: Long,
        decoderPreference: DecoderPreference = DecoderPreference.AUTO
    ): ParsedAudioMetadata {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val headBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readHeadBytes(stream, MAX_HEADER_PROBE_BYTES)
            }
        }.getOrNull() ?: ByteArray(0)

        if (M4aDiagnostics.isMp4Container(headBytes, ext)) {
            val deep = M4aDiagnostics.inspectUri(context, uri, fileName, sizeBytes, decoderPreference)
            if (deep != null) {
                return mergeMp4InspectionWithMetadata(
                    deep = deep,
                    fileName = fileName,
                    sizeBytes = sizeBytes,
                    context = context,
                    uri = uri
                )
            }
        }

        return parseFromBytes(
            bytes = headBytes,
            fileName = fileName,
            sizeBytes = sizeBytes,
            context = context,
            uri = uri,
            ext = ext
        )
    }

    private fun mergeMp4InspectionWithMetadata(
        deep: M4aInspectionResult,
        fileName: String,
        sizeBytes: Long,
        context: Context,
        uri: Uri
    ): ParsedAudioMetadata {
        val baseName = fileName.substringBeforeLast('.').ifBlank { fileName }
        var title = deep.title?.takeIf { it.isNotBlank() } ?: baseName
        var artist = deep.artist?.takeIf { it.isNotBlank() } ?: "Artista desconocido"
        var album = deep.album?.takeIf { it.isNotBlank() } ?: "Álbum desconocido"
        var albumArtist = deep.albumArtist.orEmpty()
        var year = deep.year
        var genre = deep.genre.orEmpty()
        var composer = deep.composer.orEmpty()
        var trackNumber = deep.trackNumber
        var discNumber = deep.discNumber.takeIf { it > 0 } ?: 1
        var durationMs = deep.durationMs
        var bitrateKbps = deep.bitrateKbps
        var sampleRate = deep.sampleRate
        var bitDepth = deep.bitDepth
        var channels = deep.channels

        if (deep.isPlayable) {
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(context, uri)
                if (deep.title.isNullOrBlank()) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { title = com.example.text.TextEncodingFixer.repairMojibake(it) }
                }
                if (deep.artist.isNullOrBlank()) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { artist = com.example.text.TextEncodingFixer.repairMojibake(it) }
                }
                if (deep.album.isNullOrBlank()) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { album = com.example.text.TextEncodingFixer.repairMojibake(it) }
                }
                if (deep.albumArtist.isNullOrBlank()) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { albumArtist = com.example.text.TextEncodingFixer.repairMojibake(it) }
                }
                if (year <= 0) {
                    year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                        ?.take(4)?.toIntOrNull() ?: 0
                }
                if (genre.isBlank()) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { genre = com.example.text.TextEncodingFixer.repairMojibake(it) }
                }
                if (composer.isBlank()) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { composer = com.example.text.TextEncodingFixer.repairMojibake(it) }
                }
                if (durationMs <= 0L) {
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                }
                if (bitrateKbps <= 0) {
                    val rawBr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toIntOrNull() ?: 0
                    bitrateKbps = if (rawBr > 1000) rawBr / 1000 else rawBr
                }
            }
            runCatching { retriever.release() }
        }

        if (bitrateKbps <= 0 && durationMs > 0L && sizeBytes > 0L) {
            bitrateKbps = ((sizeBytes * 8L) / durationMs).toInt()
        }
        val effectiveArtistRaw = if (deep.rawArtists.isNotEmpty()) deep.rawArtists else listOfNotNull(artist.takeIf { it.isNotBlank() && it != "Artista desconocido" })
        val artistCredits = com.example.model.ArtistParser.parse(effectiveArtistRaw)
        val finalArtist = artistCredits.display.ifBlank { artist.replace("\u0000", "").trim() }
        val finalAlbumArtistRaw = if (deep.rawAlbumArtists.isNotEmpty()) deep.rawAlbumArtists else listOfNotNull(albumArtist.takeIf { it.isNotBlank() })
        val albumArtistCredits = com.example.model.ArtistParser.parse(finalAlbumArtistRaw)
        val finalAlbumArtist = albumArtistCredits.display.ifBlank { finalArtist }
        return ParsedAudioMetadata(
            title = title.replace("\u0000", "").trim(),
            artist = finalArtist,
            album = album.replace("\u0000", "").trim(),
            albumArtist = finalAlbumArtist,
            year = year,
            genre = genre,
            composer = composer,
            trackNumber = trackNumber,
            discNumber = discNumber,
            durationMs = durationMs,
            format = deep.formatLabel,
            bitDepth = bitDepth,
            sampleRate = if (sampleRate > 0) sampleRate else 44100,
            bitrateKbps = bitrateKbps,
            channels = channels.coerceAtLeast(1),
            containerFormat = deep.containerFormat,
            codecName = deep.codecName,
            isPlayable = deep.isPlayable,
            unsupportedReason = deep.failureReason,
            rawArtists = artistCredits.artists,
            rawAlbumArtists = albumArtistCredits.artists,
            releaseTypes = deep.releaseTypes
        )
    }

    internal fun parseFromBytes(
        bytes: ByteArray,
        fileName: String,
        sizeBytes: Long,
        context: Context? = null,
        uri: Uri? = null,
        ext: String = fileName.substringAfterLast('.', "").lowercase()
    ): ParsedAudioMetadata {
        val baseName = fileName.substringBeforeLast('.').ifBlank { fileName }
        val effectiveSize = if (sizeBytes > 0L) sizeBytes else bytes.size.toLong()
        val headerInfo = inspectBinaryBytes(bytes, ext, effectiveSize)

        var title = headerInfo?.title?.takeIf { it.isNotBlank() } ?: baseName
        var artist = headerInfo?.artist?.takeIf { it.isNotBlank() } ?: "Artista desconocido"
        var album = headerInfo?.album?.takeIf { it.isNotBlank() } ?: "Álbum desconocido"
        var albumArtist = headerInfo?.albumArtist.orEmpty()
        var year = headerInfo?.year ?: 0
        var genre = headerInfo?.genre.orEmpty()
        var composer = headerInfo?.composer.orEmpty()
        var trackNumber = headerInfo?.trackNumber ?: 0
        var discNumber = headerInfo?.discNumber?.takeIf { it > 0 } ?: 1
        var durationMs = headerInfo?.durationMs ?: 0L
        var bitrateKbps = headerInfo?.bitrateKbps ?: 0
        var sampleRate = headerInfo?.sampleRate ?: 0
        var bitDepth = headerInfo?.bitDepth ?: 0
        var channels = headerInfo?.channels ?: 2
        var formatLabel = headerInfo?.format ?: ext.uppercase().ifBlank { "AUDIO" }
        var containerFormat = headerInfo?.containerFormat ?: formatLabel
        var codecName = headerInfo?.codecName ?: formatLabel
        var isPlayable = headerInfo?.isPlayable ?: true
        var unsupportedReason = headerInfo?.unsupportedReason

        val skipSystemProbes = !isPlayable ||
            containerFormat in setOf("DSF", "DFF", "AIFF", "AIFC") ||
            context == null ||
            uri == null

        if (!skipSystemProbes && context != null && uri != null) {
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { title = com.example.text.TextEncodingFixer.repairMojibake(it) }
                if (artist == "Artista desconocido") {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { artist = com.example.text.TextEncodingFixer.repairMojibake(it) }
                }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { album = com.example.text.TextEncodingFixer.repairMojibake(it) }
                if (albumArtist.isBlank()) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { albumArtist = com.example.text.TextEncodingFixer.repairMojibake(it) }
                }
                if (year <= 0) {
                    year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                        ?.take(4)?.toIntOrNull() ?: 0
                }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { genre = com.example.text.TextEncodingFixer.repairMojibake(it) }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { composer = com.example.text.TextEncodingFixer.repairMojibake(it) }
                if (trackNumber <= 0) {
                    trackNumber = parseLeadingInt(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    )
                }
                if (discNumber <= 1) {
                    parseLeadingInt(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
                    ).takeIf { it > 0 }?.let { discNumber = it }
                }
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

            // Rellena campos vacíos usando ID3v1 (últimos 128 bytes) si está presente
            if (title == baseName || artist == "Artista desconocido" || album == "Álbum desconocido" || genre.isBlank() || year <= 0) {
                val tail = readTailBytes(context, uri, 128)
                if (tail != null && tail.size == 128) {
                    val v1 = SimpleTagMap()
                    parseId3v1Tail(tail, v1)
                    if (title == baseName && !v1.title.isNullOrBlank()) title = v1.title!!
                    if (artist == "Artista desconocido" && !v1.artist.isNullOrBlank()) artist = v1.artist!!
                    if (album == "Álbum desconocido" && !v1.album.isNullOrBlank()) album = v1.album!!
                    if (genre.isBlank() && !v1.genre.isNullOrBlank()) genre = v1.genre!!
                    if (year <= 0 && v1.year > 0) year = v1.year
                    if (trackNumber <= 0 && v1.trackNumber > 0) trackNumber = v1.trackNumber
                }
            }

            if (sampleRate <= 0 || formatLabel == "M4A" || formatLabel == "MP4" || formatLabel == "MKA" || formatLabel == "WEBM") {
                val extractor = MediaExtractor()
                runCatching {
                    extractor.setDataSource(context, uri, null)
                    var audioIdx = -1
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("audio/")) {
                            audioIdx = i
                            break
                        }
                    }
                    if (audioIdx >= 0) {
                        val format = extractor.getTrackFormat(audioIdx)
                        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                        if (sampleRate <= 0 && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (channels <= 0 && format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (durationMs <= 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                            durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                        }
                        when {
                            "alac" in mime -> {
                                formatLabel = "ALAC"
                                codecName = "ALAC"
                            }
                            "opus" in mime -> {
                                formatLabel = "OPUS"
                                codecName = "Opus"
                            }
                            "vorbis" in mime -> {
                                formatLabel = "OGG"
                                codecName = "Vorbis"
                            }
                            "flac" in mime -> {
                                formatLabel = "FLAC"
                                codecName = "FLAC"
                            }
                            "eac3" in mime -> {
                                formatLabel = "EAC3"
                                codecName = "E-AC-3"
                            }
                            "ac3" in mime -> {
                                formatLabel = "AC3"
                                codecName = "AC-3"
                            }
                            "dts" in mime -> {
                                formatLabel = "DTS"
                                codecName = "DTS"
                            }
                            "truehd" in mime -> {
                                formatLabel = "TRUEHD"
                                codecName = "Dolby TrueHD"
                            }
                            "mp4a" in mime -> {
                                if (formatLabel == "M4A" || formatLabel == "MP4") formatLabel = "AAC"
                                if (codecName == "M4A" || codecName == "MP4") codecName = "AAC"
                            }
                        }
                    }
                }
                runCatching { extractor.release() }
            }
        } else if (containerFormat in setOf("DSF", "DFF") && artist == "Artista desconocido" && baseName.contains(" - ")) {
            artist = baseName.substringBefore(" - ").trim()
            title = baseName.substringAfter(" - ").trim()
        }

        if (bitrateKbps <= 0 && durationMs > 0L && effectiveSize > 0L) {
            bitrateKbps = ((effectiveSize * 8L) / durationMs).toInt()
        }
        if (sampleRate <= 0 && isPlayable) sampleRate = 44100
        if (bitDepth <= 0 && formatLabel in setOf("FLAC", "WAV", "AIFF", "ALAC")) bitDepth = 16

        val rawArtistInputs = when {
            headerInfo != null && headerInfo.rawArtists.isNotEmpty() -> headerInfo.rawArtists
            artist.isNotBlank() && artist != "Artista desconocido" -> listOf(artist)
            else -> emptyList()
        }
        val artistCredits = com.example.model.ArtistParser.parse(rawArtistInputs)
        val finalArtist = artistCredits.display.ifBlank { artist.replace("\u0000", "").trim() }

        val rawAlbumArtistInputs = when {
            headerInfo != null && headerInfo.rawAlbumArtists.isNotEmpty() -> headerInfo.rawAlbumArtists
            albumArtist.isNotBlank() -> listOf(albumArtist)
            else -> emptyList()
        }
        val albumArtistCredits = com.example.model.ArtistParser.parse(rawAlbumArtistInputs)
        val finalAlbumArtist = albumArtistCredits.display.ifBlank { finalArtist }

        return ParsedAudioMetadata(
            title = title.replace("\u0000", "").trim(),
            artist = finalArtist,
            album = album.replace("\u0000", "").trim(),
            albumArtist = finalAlbumArtist,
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
            channels = channels.coerceAtLeast(1),
            containerFormat = containerFormat,
            codecName = codecName,
            isPlayable = isPlayable,
            unsupportedReason = unsupportedReason,
            rawArtists = artistCredits.artists,
            rawAlbumArtists = albumArtistCredits.artists,
            releaseTypes = headerInfo?.releaseTypes.orEmpty()
        )
    }

    /**
     * Verifica si un archivo es accesible y decodificable.
     * Devuelve null si está íntegro (o si ya está marcado como códec no soportado conocido),
     * o un par (esInaccesible, motivo) si está dañado o desapareció del disco.
     */
    fun validateAudioFile(
        context: Context,
        uri: Uri,
        fileName: String,
        sizeBytes: Long
    ): Pair<Boolean, String>? {
        val headBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readHeadBytes(stream, MAX_HEADER_PROBE_BYTES)
            }
        }.getOrNull()

        if (headBytes == null || headBytes.isEmpty()) {
            return true to "Archivo eliminado, movido o sin permiso de acceso"
        }
        if (sizeBytes in 0L..32L) {
            return false to "Archivo demasiado pequeño ($sizeBytes bytes)"
        }

        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (M4aDiagnostics.isMp4Container(headBytes, ext)) {
            val deep = M4aDiagnostics.inspectUri(context, uri, fileName, sizeBytes)
            if (deep != null) {
                if (!deep.isPlayable) {
                    return false to (deep.failureReason ?: "M4A no reproducible (${deep.codecName})")
                }
                if (deep.codecName.equals("ALAC", true) && deep.hasMoov && deep.hasStsd && deep.hasSampleTables) {
                    return null
                }
            }
        }

        val info = inspectBinaryBytes(headBytes, ext, sizeBytes)
        if (info != null && !info.isPlayable) {
            return false to (info.unsupportedReason ?: "Códec o contenedor no soportado (${info.codecName})")
        }

        if (info != null && info.containerFormat in setOf("DSF", "DFF", "AIFF", "AIFC", "MKA", "WEBM", "AC3", "EAC3")) {
            return if (info.sampleRate > 0) null else false to "Cabecera ${info.containerFormat} dañada"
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
                if (info != null && info.isPlayable && info.sampleRate > 0) {
                    null
                } else {
                    false to "Sin pista de audio decodificable"
                }
            } else null
        } catch (_: Exception) {
            // Contenedores validados por decodificador integrado pueden no abrir en MediaExtractor nativo
            if (info != null && info.isPlayable && info.sampleRate > 0) null
            else false to "Flujo de audio dañado o formato no legible"
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Extrae etiquetas ReplayGain (REPLAYGAIN_* y RFC 7845 R128_*) desde cualquier contenedor soportado.
     */
    fun extractReplayGainMetadata(context: Context, uri: Uri, fileName: String): ReplayGainMetadata {
        return runCatching {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext in setOf("m4a", "mp4", "m4b", "m4r", "alac")) {
                val mp4 = M4aDiagnostics.inspectUri(context, uri, fileName)
                if (mp4 != null && mp4.replayGain.hasAnyTag) {
                    return mp4.replayGain
                }
            }
            val headBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                readHeadBytes(stream, MAX_HEADER_PROBE_BYTES)
            } ?: return ReplayGainMetadata()
            parseReplayGainFromBytes(headBytes, ext)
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

        val headerText = com.example.text.TextEncodingFixer.decodeGenericTagBytes(bytes)
        val kvPattern = Regex(
            "(REPLAYGAIN_TRACK_GAIN|REPLAYGAIN_TRACK_PEAK|REPLAYGAIN_ALBUM_GAIN|REPLAYGAIN_ALBUM_PEAK|R128_TRACK_GAIN|R128_ALBUM_GAIN)[\\u0000=:\\s\\u0000-\\u0020]{1,12}([+\\-]?[0-9]+(?:\\.[0-9]+)?(?:\\s*dB)?)",
            RegexOption.IGNORE_CASE
        )
        kvPattern.findAll(headerText).forEach { m ->
            ingestTag(m.groupValues[1], m.groupValues[2])
        }

        if (trackGain == null && albumGain == null) {
            val id3OrAtomPattern = Regex(
                "(REPLAYGAIN_TRACK_GAIN|REPLAYGAIN_TRACK_PEAK|REPLAYGAIN_ALBUM_GAIN|REPLAYGAIN_ALBUM_PEAK|R128_TRACK_GAIN|R128_ALBUM_GAIN)[\\u0000-\\u001F\\s\\uFFFE\\uFEFFdata]{1,16}([+\\-]?[0-9]+(?:\\.[0-9]+)?(?:\\s*dB)?)",
                RegexOption.IGNORE_CASE
            )
            id3OrAtomPattern.findAll(headerText).forEach { m ->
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

    private fun parseLeadingInt(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        return raw.trim().substringBefore('/').toIntOrNull() ?: 0
    }

    internal data class BinaryHeaderInfo(
        val format: String,
        val containerFormat: String,
        val codecName: String,
        val sampleRate: Int,
        val bitDepth: Int,
        val channels: Int,
        val durationMs: Long = 0L,
        val bitrateKbps: Int = 0,
        val isPlayable: Boolean = true,
        val unsupportedReason: String? = null,
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val year: Int = 0,
        val genre: String? = null,
        val composer: String? = null,
        val trackNumber: Int = 0,
        val discNumber: Int = 1,
        val rawArtists: List<String> = emptyList(),
        val rawAlbumArtists: List<String> = emptyList(),
        val releaseTypes: List<String> = emptyList()
    )

    internal data class SimpleTagMap(
        var title: String? = null,
        var artist: String? = null,
        var album: String? = null,
        var albumArtist: String? = null,
        var year: Int = 0,
        var genre: String? = null,
        var composer: String? = null,
        var trackNumber: Int = 0,
        var discNumber: Int = 1,
        val artists: MutableList<String> = mutableListOf(),
        val albumArtists: MutableList<String> = mutableListOf(),
        val releaseTypes: MutableList<String> = mutableListOf()
    ) {
        fun putTag(rawKey: String, rawValue: String) {
            val v = rawValue.replace("\u0000", "").trim()
            if (v.isEmpty()) return
            when (rawKey.trim().uppercase()) {
                "TITLE", "TIT2", "©NAM", "INAM", "NAME" -> if (title == null) title = v
                "ARTIST", "ARTISTS", "TPE1", "©ART", "IART", "AUTH" -> {
                    artists.add(v)
                    artist = artists.joinToString("\u0000")
                }
                "ALBUM", "TALB", "©ALB", "IPRD" -> if (album == null) album = v
                "ALBUMARTIST", "ALBUMARTISTS", "ALBUM ARTIST", "TPE2", "AART" -> {
                    albumArtists.add(v)
                    albumArtist = albumArtists.joinToString("\u0000")
                }
                "RELEASETYPE", "RELEASE TYPE", "MUSICBRAINZ ALBUM TYPE" -> {
                    releaseTypes.add(v)
                }
                "GENRE", "TCON", "©GEN", "GNRE" -> if (genre == null) genre = v
                "COMPOSER", "TCOM", "©WRT" -> if (composer == null) composer = v
                "DATE", "YEAR", "TYER", "TDRC", "©DAY", "ICRD" -> if (year <= 0) {
                    year = v.take(4).toIntOrNull() ?: 0
                }
                "TRACKNUMBER", "TRACK", "TRCK", "TRKN", "ITRK" -> if (trackNumber <= 0) {
                    trackNumber = parseLeadingInt(v)
                }
                "DISCNUMBER", "DISC", "TPOS", "DISK" -> if (discNumber <= 1) {
                    discNumber = parseLeadingInt(v).takeIf { it > 0 } ?: discNumber
                }
            }
        }

        fun mergeMissingFrom(other: SimpleTagMap) {
            if (title == null) title = other.title
            if (artists.isEmpty() && other.artists.isNotEmpty()) {
                artists.addAll(other.artists)
                artist = artists.joinToString("\u0000")
            } else if (artist == null) {
                artist = other.artist
            }
            if (album == null) album = other.album
            if (albumArtists.isEmpty() && other.albumArtists.isNotEmpty()) {
                albumArtists.addAll(other.albumArtists)
                albumArtist = albumArtists.joinToString("\u0000")
            } else if (albumArtist == null) {
                albumArtist = other.albumArtist
            }
            if (releaseTypes.isEmpty() && other.releaseTypes.isNotEmpty()) {
                releaseTypes.addAll(other.releaseTypes)
            }
            if (year <= 0) year = other.year
            if (genre == null) genre = other.genre
            if (composer == null) composer = other.composer
            if (trackNumber <= 0) trackNumber = other.trackNumber
            if (discNumber <= 1 && other.discNumber > 1) discNumber = other.discNumber
        }
    }

    internal fun inspectBinaryBytes(
        bytes: ByteArray,
        ext: String,
        totalSizeBytes: Long
    ): BinaryHeaderInfo? {
        if (bytes.size < 4) return null

        val leadingTags = SimpleTagMap()
        var audioStart = 0
        if (matchesAscii(bytes, 0, "ID3") && bytes.size >= 10) {
            val id3Flags = bytes[5].toInt() and 0xFF
            val id3PayloadSize = decodeSyncsafeInt(bytes, 6)
            val footerSize = if ((id3Flags and 0x10) != 0) 10 else 0
            parseId3v2Tags(bytes, 0, leadingTags)
            audioStart = (10 + id3PayloadSize + footerSize).coerceIn(10, bytes.size)
        }

        val scanOffsets = if (audioStart in 1 until bytes.size - 4) listOf(audioStart, 0) else listOf(0)

        for (off in scanOffsets) {
            if (off + 4 > bytes.size) continue

            // 1. MIDI (no viable sin sintetizador SF2)
            if (matchesAscii(bytes, off, "MThd")) {
                return BinaryHeaderInfo(
                    format = "MIDI",
                    containerFormat = "MIDI",
                    codecName = "Standard MIDI",
                    sampleRate = 0,
                    bitDepth = 0,
                    channels = 2,
                    isPlayable = false,
                    unsupportedReason = "MIDI (.mid/.midi) no soportado: requiere banco de sonido SF2 y sintetizador externo",
                    title = leadingTags.title,
                    artist = leadingTags.artist
                )
            }

            // 2. ASF / WMA (30 26 B2 75 8E 66 CF 11)
            if (off + 8 <= bytes.size &&
                (bytes[off].toInt() and 0xFF) == 0x30 &&
                (bytes[off + 1].toInt() and 0xFF) == 0x26 &&
                (bytes[off + 2].toInt() and 0xFF) == 0xB2 &&
                (bytes[off + 3].toInt() and 0xFF) == 0x75 &&
                (bytes[off + 4].toInt() and 0xFF) == 0x8E &&
                (bytes[off + 5].toInt() and 0xFF) == 0x66 &&
                (bytes[off + 6].toInt() and 0xFF) == 0xCF &&
                (bytes[off + 7].toInt() and 0xFF) == 0x11
            ) {
                return BinaryHeaderInfo(
                    format = "WMA",
                    containerFormat = "ASF",
                    codecName = "Windows Media Audio",
                    sampleRate = 0,
                    bitDepth = 0,
                    channels = 2,
                    isPlayable = false,
                    unsupportedReason = "WMA / ASF no soportado: Media3 no incluye demuxer ASF",
                    title = leadingTags.title,
                    artist = leadingTags.artist,
                    album = leadingTags.album
                )
            }

            // 3. Monkey's Audio (MAC )
            if (matchesAscii(bytes, off, "MAC ")) {
                return BinaryHeaderInfo(
                    format = "APE",
                    containerFormat = "APE",
                    codecName = "Monkey's Audio",
                    sampleRate = 0,
                    bitDepth = 0,
                    channels = 2,
                    isPlayable = false,
                    unsupportedReason = "Monkey's Audio (.ape) sin demuxer compatible en Media3"
                )
            }

            // 4. WavPack (wvpk)
            if (matchesAscii(bytes, off, "wvpk")) {
                return BinaryHeaderInfo(
                    format = "WV",
                    containerFormat = "WavPack",
                    codecName = "WavPack",
                    sampleRate = 0,
                    bitDepth = 0,
                    channels = 2,
                    isPlayable = false,
                    unsupportedReason = "WavPack (.wv) sin demuxer compatible en Media3"
                )
            }

            // 5. True Audio (TTA1)
            if (matchesAscii(bytes, off, "TTA1")) {
                return BinaryHeaderInfo(
                    format = "TTA",
                    containerFormat = "TTA",
                    codecName = "True Audio (TTA)",
                    sampleRate = 0,
                    bitDepth = 0,
                    channels = 2,
                    isPlayable = false,
                    unsupportedReason = "True Audio (.tta) sin demuxer compatible en Media3"
                )
            }

            // 6. FLAC (fLaC)
            if (matchesAscii(bytes, off, "fLaC")) {
                return parseFlac(bytes, off, totalSizeBytes, leadingTags)
            }

            // 7. RIFF / WAVE
            if (off + 12 <= bytes.size && matchesAscii(bytes, off, "RIFF") && matchesAscii(bytes, off + 8, "WAVE")) {
                return parseWav(bytes, off, totalSizeBytes, leadingTags)
            }

            // 8. AIFF / AIFC (FORM....AIFF / AIFC)
            if (off + 12 <= bytes.size && matchesAscii(bytes, off, "FORM") &&
                (matchesAscii(bytes, off + 8, "AIFF") || matchesAscii(bytes, off + 8, "AIFC"))
            ) {
                return parseAiff(bytes, off, totalSizeBytes, leadingTags)
            }

            // 9. DSF (DSD Stream File)
            if (matchesAscii(bytes, off, "DSD ") && off + 80 <= bytes.size) {
                return parseDsf(bytes, off, leadingTags)
            }

            // 10. DFF (DSDIFF: FRM8....DSD )
            if (off + 16 <= bytes.size && matchesAscii(bytes, off, "FRM8") && matchesAscii(bytes, off + 12, "DSD ")) {
                return parseDff(bytes, off, totalSizeBytes, leadingTags)
            }

            // 11. ISO BMFF / MP4 / M4A (ftyp at off + 4)
            if (off + 12 <= bytes.size && matchesAscii(bytes, off + 4, "ftyp")) {
                return parseMp4(bytes, off, ext, totalSizeBytes, leadingTags)
            }

            // 12. OGG / OPUS / OGA (OggS)
            if (matchesAscii(bytes, off, "OggS") && off + 28 <= bytes.size) {
                parseOgg(bytes, off, ext, totalSizeBytes, leadingTags)?.let { return it }
            }

            // 13. Matroska / WebM EBML (1A 45 DF A3)
            if (off + 4 <= bytes.size &&
                (bytes[off].toInt() and 0xFF) == 0x1A &&
                (bytes[off + 1].toInt() and 0xFF) == 0x45 &&
                (bytes[off + 2].toInt() and 0xFF) == 0xDF &&
                (bytes[off + 3].toInt() and 0xFF) == 0xA3
            ) {
                return parseMatroska(bytes, off, ext, totalSizeBytes, leadingTags)
            }

            // 14. Raw DTS bitstream (7F FE 80 01)
            if (off + 4 <= bytes.size &&
                (bytes[off].toInt() and 0xFF) == 0x7F &&
                (bytes[off + 1].toInt() and 0xFF) == 0xFE &&
                (bytes[off + 2].toInt() and 0xFF) == 0x80 &&
                (bytes[off + 3].toInt() and 0xFF) == 0x01
            ) {
                return BinaryHeaderInfo(
                    format = "DTS",
                    containerFormat = "DTS",
                    codecName = "DTS",
                    sampleRate = 48000,
                    bitDepth = 0,
                    channels = 6,
                    isPlayable = false,
                    unsupportedReason = "DTS suelto (.dts) sin contenedor MKA/MKV/WAV compatible en Media3",
                    title = leadingTags.title,
                    artist = leadingTags.artist,
                    album = leadingTags.album,
                    year = leadingTags.year
                )
            }

            // 15. Raw AC-3 / E-AC-3 sync word (0B 77)
            if (off + 6 <= bytes.size &&
                (bytes[off].toInt() and 0xFF) == 0x0B &&
                (bytes[off + 1].toInt() and 0xFF) == 0x77
            ) {
                parseAc3OrEac3(bytes, off, totalSizeBytes, leadingTags)?.let { return it }
            }

            // 16. ADTS AAC or MPEG Audio sync frame
            detectAdtsOrMpegFrame(bytes, off, totalSizeBytes, leadingTags)?.let { return it }
        }

        // Fallback por extensión cuando no se reconoció cabecera
        return when (ext) {
            "wma" -> BinaryHeaderInfo("WMA", "ASF", "Windows Media Audio", 0, 0, 2, isPlayable = false, unsupportedReason = "WMA / ASF no soportado por Media3")
            "ape" -> BinaryHeaderInfo("APE", "APE", "Monkey's Audio", 0, 0, 2, isPlayable = false, unsupportedReason = "Monkey's Audio (.ape) no soportado por Media3")
            "wv" -> BinaryHeaderInfo("WV", "WavPack", "WavPack", 0, 0, 2, isPlayable = false, unsupportedReason = "WavPack (.wv) no soportado por Media3")
            "tta" -> BinaryHeaderInfo("TTA", "TTA", "True Audio", 0, 0, 2, isPlayable = false, unsupportedReason = "True Audio (.tta) no soportado por Media3")
            "dts" -> BinaryHeaderInfo("DTS", "DTS", "DTS", 48000, 0, 6, isPlayable = false, unsupportedReason = "DTS suelto (.dts) sin contenedor MKA/MKV/WAV compatible")
            "mid", "midi" -> BinaryHeaderInfo("MIDI", "MIDI", "Standard MIDI", 0, 0, 2, isPlayable = false, unsupportedReason = "MIDI (.mid/.midi) requiere banco SF2")
            "opus" -> BinaryHeaderInfo("OPUS", "OGG", "Opus", 48000, 0, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "ogg", "oga" -> BinaryHeaderInfo("OGG", "OGG", "Vorbis", 44100, 0, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "mp3" -> BinaryHeaderInfo("MP3", "MP3", "MP3", 44100, 0, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "alac" -> BinaryHeaderInfo("ALAC", "M4A", "ALAC", 44100, 16, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "m4a", "mp4", "m4b", "m4r" -> BinaryHeaderInfo("M4A", "M4A", "AAC", 44100, 0, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "aac" -> BinaryHeaderInfo("AAC", "ADTS", "AAC", 44100, 0, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "aiff", "aif", "aifc" -> BinaryHeaderInfo("AIFF", ext.uppercase(), "PCM", 44100, 16, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "mka", "mkv" -> BinaryHeaderInfo("MKA", ext.uppercase(), "Matroska Audio", 48000, 0, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "weba", "webm" -> BinaryHeaderInfo("OPUS", "WEBM", "Opus", 48000, 0, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "ac3" -> BinaryHeaderInfo("AC3", "AC3", "AC-3", 48000, 0, 6, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "eac3" -> BinaryHeaderInfo("EAC3", "EAC3", "E-AC-3", 48000, 0, 6, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "flac" -> BinaryHeaderInfo("FLAC", "FLAC", "FLAC", 44100, 16, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            "wav" -> BinaryHeaderInfo("WAV", "WAV", "PCM", 44100, 16, 2, title = leadingTags.title, artist = leadingTags.artist, album = leadingTags.album)
            else -> null
        }
    }

    private fun parseFlac(
        bytes: ByteArray,
        off: Int,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo? {
        if (off + 42 > bytes.size) return null
        val si = off + 8
        val b10 = bytes[si + 10].toInt() and 0xFF
        val b11 = bytes[si + 11].toInt() and 0xFF
        val b12 = bytes[si + 12].toInt() and 0xFF
        val b13 = bytes[si + 13].toInt() and 0xFF
        val sampleRate = (b10 shl 12) or (b11 shl 4) or (b12 ushr 4)
        val channels = ((b12 ushr 1) and 0x07) + 1
        val bitDepth = (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1
        val totalSamplesHi = (b13 and 0x0F).toLong()
        val totalSamplesLo = ((bytes[si + 14].toLong() and 0xFF) shl 24) or
            ((bytes[si + 15].toLong() and 0xFF) shl 16) or
            ((bytes[si + 16].toLong() and 0xFF) shl 8) or
            (bytes[si + 17].toLong() and 0xFF)
        val totalSamples = (totalSamplesHi shl 32) or totalSamplesLo
        val durationMs = if (sampleRate > 0 && totalSamples > 0L) (totalSamples * 1000L) / sampleRate else 0L

        var pos = off + 4
        while (pos + 4 <= bytes.size) {
            val blockHeader = bytes[pos].toInt() and 0xFF
            val isLast = (blockHeader and 0x80) != 0
            val blockType = blockHeader and 0x7F
            val blockSize = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            val dataStart = pos + 4
            if (blockSize < 0 || dataStart + blockSize > bytes.size) break
            if (blockType == 4) {
                parseVorbisComments(bytes, dataStart, blockSize, tags)
            }
            if (isLast) break
            pos = dataStart + blockSize
        }

        val bitrateKbps = if (durationMs > 0L && totalSizeBytes > 0L) ((totalSizeBytes * 8L) / durationMs).toInt() else 0
        return BinaryHeaderInfo(
            format = "FLAC",
            containerFormat = "FLAC",
            codecName = "FLAC",
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels,
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            genre = tags.genre,
            composer = tags.composer,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber,
            rawArtists = tags.artists.toList(),
            rawAlbumArtists = tags.albumArtists.toList(),
            releaseTypes = tags.releaseTypes.toList()
        )
    }

    private fun parseWav(
        bytes: ByteArray,
        off: Int,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo? {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = off + 12
        var channels = 2
        var sampleRate = 0
        var bitDepth = 0
        var byteRate = 0
        var dataSize = 0L
        var audioFormatTag = 1
        var subFormatTag = 0

        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.ISO_8859_1)
            val chunkSizeU = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
            val payloadPos = pos + 8
            val available = (bytes.size - payloadPos).coerceAtLeast(0)
            val cappedChunk = minOf(chunkSizeU, available.toLong()).toInt()

            when (chunkId) {
                "fmt " -> if (payloadPos + 16 <= bytes.size) {
                    audioFormatTag = bb.getShort(payloadPos).toInt() and 0xFFFF
                    channels = bb.getShort(payloadPos + 2).toInt() and 0xFFFF
                    sampleRate = bb.getInt(payloadPos + 4)
                    byteRate = bb.getInt(payloadPos + 8)
                    bitDepth = bb.getShort(payloadPos + 14).toInt() and 0xFFFF
                    if (audioFormatTag == 0xFFFE && payloadPos + 26 <= bytes.size) {
                        val validBits = bb.getShort(payloadPos + 18).toInt() and 0xFFFF
                        if (validBits > 0) bitDepth = validBits
                        subFormatTag = bb.getShort(payloadPos + 24).toInt() and 0xFFFF
                    }
                }
                "data" -> dataSize = chunkSizeU
                "ID3 ", "id3 " -> if (cappedChunk >= 10) parseId3v2Tags(bytes, payloadPos, tags)
                "LIST" -> if (cappedChunk >= 12 && matchesAscii(bytes, payloadPos, "INFO")) {
                    var infoPos = payloadPos + 4
                    val infoEnd = payloadPos + cappedChunk
                    while (infoPos + 8 <= infoEnd) {
                        val subId = String(bytes, infoPos, 4, Charsets.ISO_8859_1)
                        val subSz = bb.getInt(infoPos + 4)
                        if (subSz <= 0 || infoPos + 8 + subSz > infoEnd) break
                        val subBytes = bytes.copyOfRange(infoPos + 8, infoPos + 8 + subSz)
                        val txt = com.example.text.TextEncodingFixer.decodeGenericTagBytes(subBytes)
                        tags.putTag(subId, txt)
                        infoPos += 8 + subSz + (subSz and 1)
                    }
                }
            }
            if (chunkSizeU < 0 || payloadPos + chunkSizeU > bytes.size) break
            pos = payloadPos + chunkSizeU.toInt() + (chunkSizeU.toInt() and 1)
        }

        if (sampleRate <= 0) return null
        val effectiveTag = if (audioFormatTag == 0xFFFE && subFormatTag != 0) subFormatTag else audioFormatTag
        val wavTriple: Triple<String, Boolean, String?> = when (effectiveTag) {
            1 -> Triple("PCM", true, null)
            3 -> Triple("IEEE Float 32-bit", true, null)
            0x0055 -> Triple("MP3", true, null)
            0x2000 -> Triple("AC-3", true, null)
            0x2001 -> Triple("DTS", true, null)
            else -> Triple("WAV Format 0x${effectiveTag.toString(16)}", true, null)
        }
        val (codecName, isPlayable, reason) = wavTriple
        val durationMs = when {
            byteRate > 0 && dataSize > 0 -> (dataSize * 1000L) / byteRate
            byteRate > 0 && totalSizeBytes > 44L -> ((totalSizeBytes - 44L) * 1000L) / byteRate
            else -> 0L
        }
        val bitrateKbps = if (byteRate > 0) (byteRate * 8) / 1000 else 0
        return BinaryHeaderInfo(
            format = "WAV",
            containerFormat = "WAV",
            codecName = codecName,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels.coerceAtLeast(1),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            isPlayable = isPlayable,
            unsupportedReason = reason,
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            genre = tags.genre,
            composer = tags.composer,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber
        )
    }

    private fun parseAiff(
        bytes: ByteArray,
        off: Int,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo? {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val formType = String(bytes, off + 8, 4, Charsets.ISO_8859_1)
        var pos = off + 12
        var channels = 2
        var sampleFrames = 0L
        var bitDepth = 16
        var sampleRate = 0
        var compId = "NONE"

        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.ISO_8859_1)
            val chunkSize = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
            val payloadPos = pos + 8
            val available = (bytes.size - payloadPos).coerceAtLeast(0)
            val cappedChunk = minOf(chunkSize, available.toLong()).toInt()

            when (chunkId) {
                "COMM" -> if (payloadPos + 18 <= bytes.size) {
                    channels = bb.getShort(payloadPos).toInt() and 0xFFFF
                    sampleFrames = bb.getInt(payloadPos + 2).toLong() and 0xFFFFFFFFL
                    bitDepth = bb.getShort(payloadPos + 6).toInt() and 0xFFFF
                    sampleRate = parseIeee80Extended(bytes, payloadPos + 8)
                    if (formType == "AIFC" && payloadPos + 22 <= bytes.size && chunkSize >= 22) {
                        compId = String(bytes, payloadPos + 18, 4, Charsets.ISO_8859_1)
                    }
                }
                "NAME" -> if (cappedChunk > 0) tags.putTag("NAME", com.example.text.TextEncodingFixer.decodeGenericTagBytes(bytes.copyOfRange(payloadPos, payloadPos + cappedChunk)))
                "AUTH" -> if (cappedChunk > 0) tags.putTag("AUTH", com.example.text.TextEncodingFixer.decodeGenericTagBytes(bytes.copyOfRange(payloadPos, payloadPos + cappedChunk)))
                "ID3 ", "id3 " -> if (cappedChunk >= 10) parseId3v2Tags(bytes, payloadPos, tags)
            }
            if (payloadPos + chunkSize > bytes.size) break
            pos = payloadPos + chunkSize.toInt() + (chunkSize.toInt() and 1)
        }

        if (sampleRate <= 0) return null
        val durationMs = if (sampleFrames > 0L) (sampleFrames * 1000L) / sampleRate else 0L
        val bitrateKbps = if (durationMs > 0L && totalSizeBytes > 0L) {
            ((totalSizeBytes * 8L) / durationMs).toInt()
        } else {
            (sampleRate * channels * bitDepth) / 1000
        }

        val supportedCompressions = setOf("NONE", "sowt", "fl32", "FL32", "in24", "in32")
        val isPlayable = compId in supportedCompressions
        val codecName = when (compId) {
            "NONE" -> "PCM Big-Endian"
            "sowt" -> "PCM Little-Endian"
            "fl32", "FL32" -> "IEEE Float 32-bit"
            "in24" -> "PCM 24-bit"
            "in32" -> "PCM 32-bit"
            else -> "AIFF-C ($compId)"
        }
        val reason = if (!isPlayable) {
            "Compresión AIFF-C '$compId' no soportada; usa AIFF/AIFC PCM o Float"
        } else null

        return BinaryHeaderInfo(
            format = "AIFF",
            containerFormat = formType,
            codecName = codecName,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels.coerceAtLeast(1),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            isPlayable = isPlayable,
            unsupportedReason = reason,
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            genre = tags.genre,
            composer = tags.composer,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber
        )
    }

    private fun parseDsf(bytes: ByteArray, off: Int, tags: SimpleTagMap): BinaryHeaderInfo? {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val metadataOffset = bb.getLong(off + 20)
        if (metadataOffset > off + 80 && metadataOffset < bytes.size - 10) {
            parseId3v2Tags(bytes, metadataOffset.toInt(), tags)
        }
        val fmtOff = off + 28
        if (fmtOff + 48 > bytes.size || !matchesAscii(bytes, fmtOff, "fmt ")) return null
        val channels = bb.getInt(fmtOff + 24).coerceIn(1, 6)
        val sampleRate = bb.getInt(fmtOff + 28)
        val sampleCount = bb.getLong(fmtOff + 36)
        val durationMs = if (sampleRate > 0) (sampleCount * 1000L) / sampleRate else 0L
        val bitrateKbps = (sampleRate * channels) / 1000
        return BinaryHeaderInfo(
            format = "DSD",
            containerFormat = "DSF",
            codecName = "DSD 1-bit",
            sampleRate = sampleRate,
            bitDepth = 1,
            channels = channels,
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            genre = tags.genre,
            composer = tags.composer,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber
        )
    }

    private fun parseDff(
        bytes: ByteArray,
        off: Int,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        var pos = off + 16
        var sampleRate = 2822400
        var channels = 2
        var compression = "DSD "
        var dataChunkBytes = 0L

        while (pos + 12 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.ISO_8859_1)
            val size = bb.getLong(pos + 4)
            val payload = pos + 12
            if (size < 0 || payload > bytes.size) break
            val capped = minOf(size, (bytes.size - payload).toLong()).toInt()
            when (id) {
                "PROP" -> if (capped >= 4 && matchesAscii(bytes, payload, "SND ")) {
                    var pPos = payload + 4
                    val pEnd = payload + capped
                    while (pPos + 12 <= pEnd) {
                        val subId = String(bytes, pPos, 4, Charsets.ISO_8859_1)
                        val subSz = bb.getLong(pPos + 4)
                        val subPay = pPos + 12
                        if (subSz < 0 || subPay + subSz > pEnd) break
                        when (subId) {
                            "FS  " -> if (subSz >= 4) sampleRate = bb.getInt(subPay)
                            "CHNL" -> if (subSz >= 2) channels = bb.getShort(subPay).toInt() and 0xFFFF
                            "CMPR" -> if (subSz >= 4) compression = String(bytes, subPay, 4, Charsets.ISO_8859_1)
                            "ID3 " -> if (subSz >= 10) parseId3v2Tags(bytes, subPay, tags)
                        }
                        pPos = subPay + subSz.toInt() + (subSz.toInt() and 1)
                    }
                }
                "DSD " -> dataChunkBytes = size
                "DST " -> {
                    compression = "DST "
                    dataChunkBytes = size
                }
                "ID3 " -> if (capped >= 10) parseId3v2Tags(bytes, payload, tags)
            }
            if (payload + size > bytes.size) break
            pos = payload + size.toInt() + (size.toInt() and 1)
        }

        val isUncompressedDsd = compression == "DSD "
        val effectiveDataBytes = if (dataChunkBytes > 0L) dataChunkBytes else (totalSizeBytes - 128L).coerceAtLeast(0L)
        val durationMs = if (sampleRate > 0 && channels > 0 && effectiveDataBytes > 0L && isUncompressedDsd) {
            (effectiveDataBytes * 8L * 1000L) / (sampleRate.toLong() * channels.toLong())
        } else 0L
        val bitrateKbps = (sampleRate * channels) / 1000
        return BinaryHeaderInfo(
            format = "DSD",
            containerFormat = "DFF",
            codecName = if (isUncompressedDsd) "DSD 1-bit (DSDIFF)" else "DST comprimido ($compression)",
            sampleRate = sampleRate,
            bitDepth = 1,
            channels = channels.coerceAtLeast(1),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            isPlayable = isUncompressedDsd,
            unsupportedReason = if (isUncompressedDsd) null else "DSDIFF comprimido ($compression) no soportado; usa DSF o DFF sin compresión",
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            genre = tags.genre,
            composer = tags.composer,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber
        )
    }

    private fun parseMp4(
        bytes: ByteArray,
        off: Int,
        ext: String,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo {
        val slice = if (off == 0) bytes else bytes.copyOfRange(off, bytes.size)
        val deep = M4aDiagnostics.inspectBytes(
            bytes = slice,
            ext = ext,
            totalSizeOverride = totalSizeBytes
        )
        return BinaryHeaderInfo(
            format = deep.formatLabel,
            containerFormat = deep.containerFormat,
            codecName = deep.codecName,
            sampleRate = if (deep.sampleRate > 0) deep.sampleRate else 44100,
            bitDepth = deep.bitDepth,
            channels = deep.channels.coerceAtLeast(1),
            durationMs = deep.durationMs,
            bitrateKbps = deep.bitrateKbps,
            isPlayable = deep.isPlayable,
            unsupportedReason = deep.failureReason,
            title = deep.title ?: tags.title,
            artist = deep.artist ?: tags.artist,
            album = deep.album ?: tags.album,
            albumArtist = deep.albumArtist ?: tags.albumArtist,
            year = deep.year.takeIf { it > 0 } ?: tags.year,
            genre = deep.genre ?: tags.genre,
            composer = deep.composer ?: tags.composer,
            trackNumber = deep.trackNumber.takeIf { it > 0 } ?: tags.trackNumber,
            discNumber = deep.discNumber.takeIf { it > 0 } ?: tags.discNumber
        )
    }

    private fun parseIlstDataAtom(
        bytes: ByteArray,
        start: Int,
        end: Int,
        atomKey: String,
        tags: SimpleTagMap
    ) {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        var pos = start
        while (pos + 16 <= end) {
            val sz = bb.getInt(pos)
            val t = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            if (sz < 16 || pos + sz > end) break
            if (t == "data") {
                val payStart = pos + 16
                val payLen = sz - 16
                if (atomKey == "trkn" && payLen >= 4) {
                    val trk = bb.getShort(payStart + 2).toInt() and 0xFFFF
                    if (trk > 0 && tags.trackNumber <= 0) tags.trackNumber = trk
                } else if (atomKey == "disk" && payLen >= 4) {
                    val dsc = bb.getShort(payStart + 2).toInt() and 0xFFFF
                    if (dsc > 0 && tags.discNumber <= 1) tags.discNumber = dsc
                } else if (payLen > 0) {
                    val dataType = bb.getInt(pos + 8)
                    val valueBytes = bytes.copyOfRange(payStart, payStart + payLen)
                    val text = when (dataType) {
                        2 -> com.example.text.TextEncodingFixer.decodeTagBytes(valueBytes, declaredEncoding = 2)
                        1 -> com.example.text.TextEncodingFixer.decodeTagBytes(valueBytes, declaredEncoding = 3)
                        else -> com.example.text.TextEncodingFixer.decodeGenericTagBytes(valueBytes)
                    }
                    tags.putTag(atomKey, text)
                }
                break
            }
            pos += sz
        }
    }

    private fun parseOgg(
        bytes: ByteArray,
        off: Int,
        ext: String,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo? {
        if (off + 27 >= bytes.size) return null
        val segCount = bytes[off + 26].toInt() and 0xFF
        val segTableEnd = off + 27 + segCount
        if (segTableEnd >= bytes.size) return null
        var firstPacketLen = 0
        for (i in 0 until segCount) {
            firstPacketLen += bytes[off + 27 + i].toInt() and 0xFF
        }
        val payload = segTableEnd

        var format = if (ext == "opus") "OPUS" else "OGG"
        var codecName = if (ext == "opus") "Opus" else "Vorbis"
        var channels = 2
        var sampleRate = 48000
        var bitDepth = 0
        var bitrateKbps = 0

        if (payload + 16 <= bytes.size && matchesAscii(bytes, payload, "OpusHead")) {
            format = "OPUS"
            codecName = "Opus"
            channels = (bytes[payload + 9].toInt() and 0xFF).coerceIn(1, 8)
            sampleRate = 48000
        } else if (payload + 28 <= bytes.size && bytes[payload] == 0x01.toByte() && matchesAscii(bytes, payload + 1, "vorbis")) {
            format = "OGG"
            codecName = "Vorbis"
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            channels = (bytes[payload + 11].toInt() and 0xFF).coerceIn(1, 8)
            sampleRate = bb.getInt(payload + 12)
            val nominal = bb.getInt(payload + 20)
            if (nominal > 0) bitrateKbps = nominal / 1000
        } else if (payload + 27 <= bytes.size && bytes[payload] == 0x7F.toByte() && matchesAscii(bytes, payload + 1, "FLAC")) {
            format = "FLAC"
            codecName = "FLAC (Ogg)"
            val flacOff = payload + 9
            if (matchesAscii(bytes, flacOff, "fLaC") && flacOff + 26 <= bytes.size) {
                val b18 = bytes[flacOff + 18].toInt() and 0xFF
                val b19 = bytes[flacOff + 19].toInt() and 0xFF
                val b20 = bytes[flacOff + 20].toInt() and 0xFF
                val b21 = bytes[flacOff + 21].toInt() and 0xFF
                sampleRate = (b18 shl 12) or (b19 shl 4) or (b20 ushr 4)
                channels = ((b20 ushr 1) and 0x07) + 1
                bitDepth = (((b20 and 0x01) shl 4) or (b21 ushr 4)) + 1
            }
        } else {
            return null
        }

        // Buscar página 2 para OpusTags o \u0003vorbis
        val nextPageStart = payload + firstPacketLen
        if (nextPageStart + 28 < bytes.size && matchesAscii(bytes, nextPageStart, "OggS")) {
            val s2 = bytes[nextPageStart + 26].toInt() and 0xFF
            val p2 = nextPageStart + 27 + s2
            if (p2 + 8 < bytes.size) {
                when {
                    matchesAscii(bytes, p2, "OpusTags") -> {
                        parseVorbisComments(bytes, p2 + 8, bytes.size - (p2 + 8), tags)
                    }
                    bytes[p2] == 0x03.toByte() && matchesAscii(bytes, p2 + 1, "vorbis") -> {
                        parseVorbisComments(bytes, p2 + 7, bytes.size - (p2 + 7), tags)
                    }
                }
            }
        }

        return BinaryHeaderInfo(
            format = format,
            containerFormat = "OGG",
            codecName = codecName,
            sampleRate = if (sampleRate > 0) sampleRate else 48000,
            bitDepth = bitDepth,
            channels = channels,
            durationMs = if (bitrateKbps > 0 && totalSizeBytes > 0L) (totalSizeBytes * 8L) / bitrateKbps else 0L,
            bitrateKbps = bitrateKbps,
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            genre = tags.genre,
            composer = tags.composer,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber
        )
    }

    private fun parseMatroska(
        bytes: ByteArray,
        off: Int,
        ext: String,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo {
        var docType = if (ext == "webm" || ext == "weba") "webm" else "matroska"
        var codecId = ""
        var sampleRate = 0
        var channels = 2
        var bitDepth = 0
        var timecodeScaleNs = 1_000_000L
        var durationUnits = 0.0
        var sawTracksElement = false
        var hasAudioTrack = false

        var lastSimpleTagName = ""

        fun parseEbmlElements(start: Int, end: Int, depth: Int) {
            if (depth > 8) return
            var pos = start
            while (pos < end) {
                val (id, idLen) = readEbmlId(bytes, pos, end) ?: break
                pos += idLen
                val (size, szLen) = readEbmlSize(bytes, pos, end) ?: break
                pos += szLen
                val payloadEnd = if (size < 0L) end else minOf(end.toLong(), pos.toLong() + size).toInt()
                val payloadLen = (payloadEnd - pos).coerceAtLeast(0)

                when (id) {
                    0x1A45DFA3, // EBML Header
                    0x18538067, // Segment
                    0x1549A966, // Info
                    0x1654AE6B, // Tracks
                    0xAE,       // TrackEntry
                    0xE1,       // Audio
                    0x1254C367, // Tags
                    0x7373,     // Tag
                    0x67C8      // SimpleTag
                    -> {
                        if (id == 0x1654AE6B) sawTracksElement = true
                        if (id == 0x67C8) lastSimpleTagName = ""
                        parseEbmlElements(pos, payloadEnd, depth + 1)
                    }
                    0x4282 -> if (payloadLen in 1..16) { // DocType
                        docType = String(bytes, pos, payloadLen, Charsets.UTF_8).trimEnd('\u0000').lowercase()
                    }
                    0x2AD7B1 -> if (payloadLen in 1..8) { // TimecodeScale
                        timecodeScaleNs = readUnsignedBeLong(bytes, pos, payloadLen)
                    }
                    0x4489 -> { // Duration float
                        if (payloadLen == 4) {
                            durationUnits = ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.BIG_ENDIAN).float.toDouble()
                        } else if (payloadLen == 8) {
                            durationUnits = ByteBuffer.wrap(bytes, pos, 8).order(ByteOrder.BIG_ENDIAN).double
                        }
                    }
                    0x83 -> if (payloadLen in 1..4) { // TrackType (2 == audio)
                        val trackType = readUnsignedBeLong(bytes, pos, payloadLen).toInt()
                        if (trackType == 2) hasAudioTrack = true
                    }
                    0x86 -> if (payloadLen in 1..64) { // CodecID
                        val cid = String(bytes, pos, payloadLen, Charsets.UTF_8).trimEnd('\u0000')
                        if (cid.startsWith("A_")) {
                            hasAudioTrack = true
                            codecId = cid
                        } else if (codecId.isEmpty()) {
                            codecId = cid
                        }
                    }
                    0xB5 -> { // SamplingFrequency
                        val freq = if (payloadLen == 4) {
                            ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.BIG_ENDIAN).float.toDouble()
                        } else if (payloadLen == 8) {
                            ByteBuffer.wrap(bytes, pos, 8).order(ByteOrder.BIG_ENDIAN).double
                        } else 0.0
                        if (freq > 0.0) sampleRate = freq.toInt()
                    }
                    0x9F -> if (payloadLen in 1..4) { // Channels
                        channels = readUnsignedBeLong(bytes, pos, payloadLen).toInt().coerceIn(1, 16)
                    }
                    0x6264 -> if (payloadLen in 1..4) { // BitDepth
                        bitDepth = readUnsignedBeLong(bytes, pos, payloadLen).toInt()
                    }
                    0x45A3 -> if (payloadLen in 1..64) { // TagName
                        lastSimpleTagName = String(bytes, pos, payloadLen, Charsets.UTF_8).trimEnd('\u0000')
                    }
                    0x4487 -> if (payloadLen in 1..512 && lastSimpleTagName.isNotEmpty()) { // TagString
                        val tagVal = com.example.text.TextEncodingFixer.decodeGenericTagBytes(
                            bytes.copyOfRange(pos, pos + payloadLen)
                        )
                        tags.putTag(lastSimpleTagName, tagVal)
                    }
                }
                if (size < 0L) break
                pos = payloadEnd
            }
        }

        parseEbmlElements(off, bytes.size, 0)

        val container = if (docType == "webm") "WEBM" else "MKA"
        val cidUpper = codecId.uppercase()
        val (fmt, codec) = when {
            cidUpper == "A_OPUS" -> "OPUS" to "Opus"
            cidUpper == "A_VORBIS" -> "OGG" to "Vorbis"
            cidUpper == "A_FLAC" -> "FLAC" to "FLAC"
            cidUpper == "A_ALAC" -> "ALAC" to "ALAC"
            cidUpper.startsWith("A_AAC") -> "AAC" to "AAC"
            cidUpper == "A_MPEG/L3" -> "MP3" to "MP3"
            cidUpper == "A_MPEG/L2" -> "MP2" to "MP2"
            cidUpper == "A_AC3" -> "AC3" to "AC-3"
            cidUpper == "A_EAC3" -> "EAC3" to "E-AC-3"
            cidUpper.startsWith("A_DTS") -> "DTS" to "DTS"
            cidUpper == "A_TRUEHD" -> "TRUEHD" to "Dolby TrueHD"
            cidUpper.startsWith("A_PCM/FLOAT") -> "PCM" to "PCM Float 32-bit"
            cidUpper.startsWith("A_PCM") -> "PCM" to "PCM"
            else -> container to codecId.ifBlank { "Matroska Audio" }
        }

        val noAudio = sawTracksElement && !hasAudioTrack
        val durationMs = if (durationUnits > 0.0) ((durationUnits * timecodeScaleNs) / 1_000_000.0).toLong() else 0L
        val bitrateKbps = if (durationMs > 0L && totalSizeBytes > 0L) ((totalSizeBytes * 8L) / durationMs).toInt() else 0

        return BinaryHeaderInfo(
            format = fmt,
            containerFormat = container,
            codecName = codec,
            sampleRate = if (sampleRate > 0) sampleRate else 48000,
            bitDepth = bitDepth,
            channels = channels,
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            isPlayable = !noAudio,
            unsupportedReason = if (noAudio) "Archivo $container sin pista de audio compatible" else null,
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            genre = tags.genre,
            composer = tags.composer,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber
        )
    }

    private fun parseAc3OrEac3(
        bytes: ByteArray,
        off: Int,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo? {
        if (off + 6 > bytes.size) return null
        val b4 = bytes[off + 4].toInt() and 0xFF
        val b5 = bytes[off + 5].toInt() and 0xFF
        val fscod = (b4 ushr 6) and 0x03
        val sampleRate = when (fscod) {
            0 -> 48000
            1 -> 44100
            2 -> 32000
            else -> 48000
        }
        val bsid = (b5 ushr 3) and 0x1F
        val isEac3 = bsid in 11..16
        return BinaryHeaderInfo(
            format = if (isEac3) "EAC3" else "AC3",
            containerFormat = if (isEac3) "EAC3" else "AC3",
            codecName = if (isEac3) "E-AC-3" else "AC-3",
            sampleRate = sampleRate,
            bitDepth = 0,
            channels = 6,
            durationMs = 0L,
            bitrateKbps = if (isEac3) 640 else 448,
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            genre = tags.genre,
            composer = tags.composer,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber
        )
    }

    private fun detectAdtsOrMpegFrame(
        bytes: ByteArray,
        off: Int,
        totalSizeBytes: Long,
        tags: SimpleTagMap
    ): BinaryHeaderInfo? {
        val searchLimit = minOf(bytes.size - 4, off + 4096)
        var pos = off
        while (pos < searchLimit) {
            val b0 = bytes[pos].toInt() and 0xFF
            val b1 = bytes[pos + 1].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                val b2 = bytes[pos + 2].toInt() and 0xFF
                val b3 = bytes[pos + 3].toInt() and 0xFF
                val layer = (b1 ushr 1) and 0x03

                // ADTS AAC tiene layer == 0 y sync de 12 bits FFF
                if ((b1 and 0xF0) == 0xF0 && layer == 0) {
                    val srIndex = (b2 ushr 2) and 0x0F
                    val adtsRates = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
                    val sr = adtsRates.getOrNull(srIndex) ?: 44100
                    val ch = (((b2 and 0x01) shl 2) or ((b3 ushr 6) and 0x03)).coerceIn(1, 8)
                    return BinaryHeaderInfo(
                        format = "AAC",
                        containerFormat = "ADTS",
                        codecName = "AAC",
                        sampleRate = sr,
                        bitDepth = 0,
                        channels = ch,
                        title = tags.title,
                        artist = tags.artist,
                        album = tags.album,
                        albumArtist = tags.albumArtist,
                        year = tags.year,
                        genre = tags.genre,
                        composer = tags.composer,
                        trackNumber = tags.trackNumber,
                        discNumber = tags.discNumber
                    )
                }

                // MPEG Audio (MP3/MP2/MP1)
                val versionBits = (b1 ushr 3) and 0x03
                val brIdx = (b2 ushr 4) and 0x0F
                val srIdx = (b2 ushr 2) and 0x03
                if (versionBits != 1 && layer != 0 && brIdx in 1..14 && srIdx != 3) {
                    val sr = when (versionBits) {
                        3 -> intArrayOf(44100, 48000, 32000)[srIdx] // MPEG1
                        2 -> intArrayOf(22050, 24000, 16000)[srIdx] // MPEG2
                        else -> intArrayOf(11025, 12000, 8000)[srIdx] // MPEG2.5
                    }
                    val bitrateKbps = if (versionBits == 3 && layer == 1) {
                        intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)[brIdx]
                    } else 128
                    val channelMode = (b3 ushr 6) and 0x03
                    val channels = if (channelMode == 3) 1 else 2
                    val durationMs = if (bitrateKbps > 0 && totalSizeBytes > pos) {
                        ((totalSizeBytes - pos) * 8L) / bitrateKbps
                    } else 0L
                    val fmt = when (layer) {
                        1 -> "MP3"
                        2 -> "MP2"
                        else -> "MP1"
                    }
                    return BinaryHeaderInfo(
                        format = fmt,
                        containerFormat = fmt,
                        codecName = fmt,
                        sampleRate = sr,
                        bitDepth = 0,
                        channels = channels,
                        durationMs = durationMs,
                        bitrateKbps = bitrateKbps,
                        title = tags.title,
                        artist = tags.artist,
                        album = tags.album,
                        albumArtist = tags.albumArtist,
                        year = tags.year,
                        genre = tags.genre,
                        composer = tags.composer,
                        trackNumber = tags.trackNumber,
                        discNumber = tags.discNumber
                    )
                }
            }
            pos++
        }
        return null
    }

    private fun parseVorbisComments(bytes: ByteArray, start: Int, maxLen: Int, tags: SimpleTagMap) {
        val end = minOf(bytes.size, start + maxLen)
        if (start + 8 > end) return
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = bb.getInt(start)
        if (vendorLen < 0 || start + 8L + vendorLen > end) return
        var pos = start + 4 + vendorLen
        val count = bb.getInt(pos).coerceIn(0, 512)
        pos += 4
        repeat(count) {
            if (pos + 4 > end) return
            val len = bb.getInt(pos)
            pos += 4
            if (len < 0 || pos + len > end) return
            val commentBytes = bytes.copyOfRange(pos, pos + len)
            val eqByteIdx = commentBytes.indexOf('='.code.toByte())
            if (eqByteIdx > 0) {
                val key = String(commentBytes, 0, eqByteIdx, Charsets.ISO_8859_1)
                val value = com.example.text.TextEncodingFixer.decodeGenericTagBytes(
                    commentBytes.copyOfRange(eqByteIdx + 1, commentBytes.size)
                )
                tags.putTag(key, value)
            }
            pos += len
        }
    }

    internal fun parseId3v2Tags(bytes: ByteArray, start: Int, tags: SimpleTagMap) {
        if (start + 10 > bytes.size || !matchesAscii(bytes, start, "ID3")) return
        val versionMajor = bytes[start + 3].toInt() and 0xFF
        val flags = bytes[start + 5].toInt() and 0xFF
        val tagSize = decodeSyncsafeInt(bytes, start + 6)
        var pos = start + 10
        if ((flags and 0x40) != 0 && pos + 4 <= bytes.size) {
            val extSize = if (versionMajor >= 4) decodeSyncsafeInt(bytes, pos) else ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.BIG_ENDIAN).int
            pos += extSize.coerceAtLeast(0)
        }
        val tagEnd = minOf(bytes.size, start + 10 + tagSize)
        if (versionMajor < 3) return

        while (pos + 10 <= tagEnd) {
            if (bytes[pos] == 0.toByte()) break
            val frameId = String(bytes, pos, 4, Charsets.ISO_8859_1)
            val frameSize = if (versionMajor >= 4) {
                decodeSyncsafeInt(bytes, pos + 4)
            } else {
                ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.BIG_ENDIAN).int
            }
            val payloadPos = pos + 10
            if (frameSize <= 0 || payloadPos + frameSize > tagEnd) break
            if (frameId.startsWith("T") && frameId != "TXXX" && frameSize >= 2) {
                val values = decodeId3TextFrameValues(bytes, payloadPos, frameSize)
                values.forEach { tags.putTag(frameId, it) }
            } else if (frameId == "TXXX" && frameSize >= 3) {
                val txxx = decodeId3TxxxFrame(bytes, payloadPos, frameSize)
                if (txxx != null) {
                    tags.putTag(txxx.first, txxx.second)
                }
            } else if (frameId == "COMM" && frameSize >= 5) {
                val decoded = decodeId3CommFrame(bytes, payloadPos, frameSize)
                if (decoded.isNotBlank()) tags.putTag("COMM", decoded)
            }
            pos = payloadPos + frameSize
        }
    }

    private fun decodeId3TextFrameValues(bytes: ByteArray, start: Int, len: Int): List<String> {
        val encoding = bytes[start].toInt() and 0xFF
        val txtStart = start + 1
        val txtLen = (len - 1).coerceAtLeast(0)
        if (txtLen == 0) return emptyList()
        val raw = bytes.copyOfRange(txtStart, txtStart + txtLen)
        val chunks = splitId3NullChunks(raw, encoding)
        return chunks.mapNotNull { chunk ->
            if (chunk.isEmpty()) return@mapNotNull null
            com.example.text.TextEncodingFixer.decodeTagBytes(chunk, declaredEncoding = encoding)
                .replace("\u0000", "")
                .trim()
                .takeIf { it.isNotEmpty() }
        }
    }

    private fun splitId3NullChunks(raw: ByteArray, encoding: Int): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        if (encoding == 1 || encoding == 2) {
            var start = 0
            var i = 0
            while (i + 1 < raw.size) {
                if (raw[i] == 0.toByte() && raw[i + 1] == 0.toByte()) {
                    if (i > start) out.add(raw.copyOfRange(start, i))
                    start = i + 2
                    i += 2
                } else {
                    i += 2
                }
            }
            if (start < raw.size) out.add(raw.copyOfRange(start, raw.size))
        } else {
            var start = 0
            var i = 0
            while (i < raw.size) {
                if (raw[i] == 0.toByte()) {
                    if (i > start) out.add(raw.copyOfRange(start, i))
                    start = i + 1
                }
                i++
            }
            if (start < raw.size) out.add(raw.copyOfRange(start, raw.size))
        }
        return out
    }

    private fun decodeId3TxxxFrame(bytes: ByteArray, start: Int, len: Int): Pair<String, String>? {
        val encoding = bytes[start].toInt() and 0xFF
        val raw = bytes.copyOfRange(start + 1, start + len)
        val chunks = splitId3NullChunks(raw, encoding)
        if (chunks.size < 2) return null
        val key = com.example.text.TextEncodingFixer.decodeTagBytes(chunks[0], declaredEncoding = encoding)
            .replace("\u0000", "").trim()
        val value = chunks.drop(1)
            .map {
                com.example.text.TextEncodingFixer.decodeTagBytes(it, declaredEncoding = encoding)
                    .replace("\u0000", "").trim()
            }
            .filter { it.isNotEmpty() }
            .joinToString("\u0000")
        return if (key.isNotEmpty() && value.isNotEmpty()) key to value else null
    }

    private fun decodeId3CommFrame(bytes: ByteArray, start: Int, len: Int): String {
        if (len < 5) return ""
        val encoding = bytes[start].toInt() and 0xFF
        var pos = start + 4 // encoding (1) + language (3)
        val end = start + len
        if (encoding == 1 || encoding == 2) {
            while (pos + 1 < end && !(bytes[pos] == 0.toByte() && bytes[pos + 1] == 0.toByte())) pos += 2
            pos += 2
        } else {
            while (pos < end && bytes[pos] != 0.toByte()) pos++
            pos++
        }
        if (pos >= end) return ""
        return com.example.text.TextEncodingFixer.decodeTagBytes(bytes.copyOfRange(pos, end), declaredEncoding = encoding)
    }

    internal fun parseId3v1Tail(tail: ByteArray, tags: SimpleTagMap) {
        if (tail.size != 128) return
        if (tail[0] != 'T'.code.toByte() || tail[1] != 'A'.code.toByte() || tail[2] != 'G'.code.toByte()) return
        val title = com.example.text.TextEncodingFixer.decodeGenericTagBytes(tail.copyOfRange(3, 33))
        val artist = com.example.text.TextEncodingFixer.decodeGenericTagBytes(tail.copyOfRange(33, 63))
        val album = com.example.text.TextEncodingFixer.decodeGenericTagBytes(tail.copyOfRange(63, 93))
        val yearStr = com.example.text.TextEncodingFixer.decodeGenericTagBytes(tail.copyOfRange(93, 97))
        if (title.isNotBlank()) tags.putTag("TITLE", title)
        if (artist.isNotBlank()) tags.putTag("ARTIST", artist)
        if (album.isNotBlank()) tags.putTag("ALBUM", album)
        if (yearStr.isNotBlank()) tags.putTag("YEAR", yearStr)
        // ID3v1.1: byte 125 == 0 y byte 126 != 0 -> número de pista
        if (tail[125] == 0.toByte() && tail[126] != 0.toByte()) {
            val trk = tail[126].toInt() and 0xFF
            if (trk > 0) tags.putTag("TRACKNUMBER", trk.toString())
        }
        val genreIdx = tail[127].toInt() and 0xFF
        id3v1GenreName(genreIdx)?.let { tags.putTag("GENRE", it) }
    }

    private fun readTailBytes(context: Context, uri: Uri, count: Int): ByteArray? = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            val len = afd.length
            if (len < count) return null
            afd.createInputStream().use { stream ->
                val toSkip = len - count
                var skipped = 0L
                while (skipped < toSkip) {
                    val s = stream.skip(toSkip - skipped)
                    if (s <= 0) break
                    skipped += s
                }
                val buf = ByteArray(count)
                var readTotal = 0
                while (readTotal < count) {
                    val r = stream.read(buf, readTotal, count - readTotal)
                    if (r <= 0) break
                    readTotal += r
                }
                if (readTotal == count) buf else null
            }
        }
    }.getOrNull()

    private fun id3v1GenreName(index: Int): String? = when (index) {
        0 -> "Blues"; 1 -> "Classic Rock"; 2 -> "Country"; 3 -> "Dance"; 4 -> "Disco"
        5 -> "Funk"; 6 -> "Grunge"; 7 -> "Hip-Hop"; 8 -> "Jazz"; 9 -> "Metal"
        10 -> "New Age"; 11 -> "Oldies"; 12 -> "Other"; 13 -> "Pop"; 14 -> "R&B"
        15 -> "Rap"; 16 -> "Reggae"; 17 -> "Rock"; 18 -> "Techno"; 19 -> "Industrial"
        20 -> "Alternative"; 21 -> "Ska"; 22 -> "Death Metal"; 23 -> "Pranks"; 24 -> "Soundtrack"
        31 -> "Trance"; 32 -> "Classical"; 33 -> "Instrumental"; 34 -> "Acid"; 35 -> "House"
        37 -> "Sound Clip"; 40 -> "AlternRock"; 41 -> "Bass"; 42 -> "Soul"; 43 -> "Punk"
        47 -> "Instrumental Rock"; 52 -> "Electronic"; 57 -> "Comedy"; 62 -> "Pop/Folk"
        79 -> "Hard Rock"; 80 -> "Folk"; 86 -> "Latin"; 101 -> "Speech"; 129 -> "Hardcore"
        else -> null
    }

    /**
     * Genera el diagnóstico de codificación por campo directamente desde los bytes del archivo
     * (ID3v2.3/2.4, ID3v1, Vorbis, MP4, WAV INFO, AIFF NAME/AUTH) para el diálogo "Diagnóstico de texto".
     */
    fun inspectTagDiagnostics(context: Context, uri: Uri, fileName: String): List<com.example.model.TagFieldDiagnostic> {
        val out = mutableListOf<com.example.model.TagFieldDiagnostic>()
        val head = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readHeadBytes(stream, MAX_HEADER_PROBE_BYTES)
            }
        }.getOrNull() ?: ByteArray(0)
        val ext = fileName.substringAfterLast('.', "").lowercase()

        fun addId3v2Diagnostics(bytes: ByteArray, start: Int) {
            if (start + 10 > bytes.size || !matchesAscii(bytes, start, "ID3")) return
            val major = bytes[start + 3].toInt() and 0xFF
            val src = "ID3v2.$major"
            val flags = bytes[start + 5].toInt() and 0xFF
            val tagSize = decodeSyncsafeInt(bytes, start + 6)
            var pos = start + 10
            if ((flags and 0x40) != 0 && pos + 4 <= bytes.size) {
                val extSize = if (major >= 4) decodeSyncsafeInt(bytes, pos) else ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.BIG_ENDIAN).int
                pos += extSize.coerceAtLeast(0)
            }
            val end = minOf(bytes.size, start + 10 + tagSize)
            if (major < 3) return
            val interesting = mapOf(
                "TIT2" to "Título",
                "TPE1" to "Artista",
                "TALB" to "Álbum",
                "TPE2" to "Artista del álbum",
                "TCON" to "Género",
                "TCOM" to "Compositor",
                "COMM" to "Comentario"
            )
            while (pos + 10 <= end) {
                if (bytes[pos] == 0.toByte()) break
                val id = String(bytes, pos, 4, Charsets.ISO_8859_1)
                val sz = if (major >= 4) decodeSyncsafeInt(bytes, pos + 4) else ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.BIG_ENDIAN).int
                val pay = pos + 10
                if (sz <= 0 || pay + sz > end) break
                val label = interesting[id]
                if (label != null && sz >= 2) {
                    val enc = bytes[pay].toInt() and 0xFF
                    val txtBytes = if (id == "COMM" && sz >= 5) {
                        var p = pay + 4
                        if (enc == 1 || enc == 2) {
                            while (p + 1 < pay + sz && !(bytes[p] == 0.toByte() && bytes[p + 1] == 0.toByte())) p += 2
                            p += 2
                        } else {
                            while (p < pay + sz && bytes[p] != 0.toByte()) p++
                            p++
                        }
                        if (p < pay + sz) bytes.copyOfRange(p, pay + sz) else ByteArray(0)
                    } else {
                        bytes.copyOfRange(pay + 1, pay + sz)
                    }
                    val res = com.example.text.TextEncodingFixer.decodeTagBytesDetailed(txtBytes, enc)
                    out += com.example.model.TagFieldDiagnostic(
                        fieldLabel = "$label ($id)",
                        sourceTag = src,
                        declaredEncoding = res.declaredEncoding,
                        detectedEncoding = res.detectedEncoding,
                        rawHex = res.rawHex,
                        decodedValue = res.text,
                        hasWarning = res.wasMojibakeRepaired || res.hasUnrecoverableReplacement
                    )
                }
                pos = pay + sz
            }
        }

        if (head.size >= 10 && matchesAscii(head, 0, "ID3")) {
            addId3v2Diagnostics(head, 0)
        } else if (head.size >= 12 && matchesAscii(head, 0, "RIFF") && matchesAscii(head, 8, "WAVE")) {
            val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            var pos = 12
            while (pos + 8 <= head.size) {
                val cid = String(head, pos, 4, Charsets.ISO_8859_1)
                val csz = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                val pay = pos + 8
                if (cid == "LIST" && pay + 4 <= head.size && matchesAscii(head, pay, "INFO")) {
                    var ip = pay + 4
                    val iend = minOf(head.size, pay + csz.toInt())
                    while (ip + 8 <= iend) {
                        val sid = String(head, ip, 4, Charsets.ISO_8859_1)
                        val ssz = bb.getInt(ip + 4)
                        if (ssz <= 0 || ip + 8 + ssz > iend) break
                        val res = com.example.text.TextEncodingFixer.decodeGenericTagBytesDetailed(head.copyOfRange(ip + 8, ip + 8 + ssz))
                        out += com.example.model.TagFieldDiagnostic(sid, "INFO", res.declaredEncoding, res.detectedEncoding, res.rawHex, res.text, res.wasMojibakeRepaired || res.hasUnrecoverableReplacement)
                        ip += 8 + ssz + (ssz and 1)
                    }
                } else if (cid == "ID3 " || cid == "id3 ") {
                    addId3v2Diagnostics(head, pay)
                }
                if (csz < 0 || pay + csz > head.size) break
                pos = pay + csz.toInt() + (csz.toInt() and 1)
            }
        } else if (head.size >= 12 && matchesAscii(head, 0, "FORM") && (matchesAscii(head, 8, "AIFF") || matchesAscii(head, 8, "AIFC"))) {
            val bb = ByteBuffer.wrap(head).order(ByteOrder.BIG_ENDIAN)
            var pos = 12
            while (pos + 8 <= head.size) {
                val cid = String(head, pos, 4, Charsets.ISO_8859_1)
                val csz = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                val pay = pos + 8
                val capped = minOf(csz, (head.size - pay).coerceAtLeast(0).toLong()).toInt()
                when (cid) {
                    "NAME", "AUTH" -> if (capped > 0) {
                        val res = com.example.text.TextEncodingFixer.decodeGenericTagBytesDetailed(head.copyOfRange(pay, pay + capped))
                        out += com.example.model.TagFieldDiagnostic(cid, "AIFF", res.declaredEncoding, res.detectedEncoding, res.rawHex, res.text, res.wasMojibakeRepaired || res.hasUnrecoverableReplacement)
                    }
                    "ID3 ", "id3 " -> if (capped >= 10) addId3v2Diagnostics(head, pay)
                }
                if (pay + csz > head.size) break
                pos = pay + csz.toInt() + (csz.toInt() and 1)
            }
        } else if (head.size >= 4 && matchesAscii(head, 0, "fLaC")) {
            var pos = 4
            while (pos + 4 <= head.size) {
                val hdr = head[pos].toInt() and 0xFF
                val isLast = (hdr and 0x80) != 0
                val type = hdr and 0x7F
                val sz = ((head[pos + 1].toInt() and 0xFF) shl 16) or ((head[pos + 2].toInt() and 0xFF) shl 8) or (head[pos + 3].toInt() and 0xFF)
                val pay = pos + 4
                if (pay + sz > head.size) break
                if (type == 4 && sz >= 8) {
                    val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
                    val vlen = bb.getInt(pay)
                    var p = pay + 4 + vlen
                    if (vlen >= 0 && p + 4 <= pay + sz) {
                        val cnt = bb.getInt(p).coerceIn(0, 128)
                        p += 4
                        repeat(cnt) {
                            if (p + 4 > pay + sz) return@repeat
                            val clen = bb.getInt(p)
                            p += 4
                            if (clen < 0 || p + clen > pay + sz) return@repeat
                            val cb = head.copyOfRange(p, p + clen)
                            val eq = cb.indexOf('='.code.toByte())
                            if (eq > 0) {
                                val k = String(cb, 0, eq, Charsets.ISO_8859_1)
                                val res = com.example.text.TextEncodingFixer.decodeGenericTagBytesDetailed(cb.copyOfRange(eq + 1, cb.size))
                                if (k.uppercase() in setOf("TITLE", "ARTIST", "ALBUM", "ALBUMARTIST", "GENRE", "COMPOSER", "COMMENT")) {
                                    out += com.example.model.TagFieldDiagnostic(k, "Vorbis", "UTF-8", res.detectedEncoding, res.rawHex, res.text, res.wasMojibakeRepaired || res.hasUnrecoverableReplacement)
                                }
                            }
                            p += clen
                        }
                    }
                }
                if (isLast) break
                pos = pay + sz
            }
        } else if (ext in setOf("m4a", "mp4", "m4b", "alac")) {
            out += M4aDiagnostics.inspectAtomDiagnostics(context, uri)
        }

        // Revisar siempre ID3v1 en los últimos 128 bytes
        val tail = readTailBytes(context, uri, 128)
        if (tail != null && tail.size == 128 && tail[0] == 'T'.code.toByte() && tail[1] == 'A'.code.toByte() && tail[2] == 'G'.code.toByte()) {
            listOf(
                Triple("Título", 3, 33),
                Triple("Artista", 33, 63),
                Triple("Álbum", 63, 93),
                Triple("Año", 93, 97)
            ).forEach { (label, s, e) ->
                val slice = tail.copyOfRange(s, e)
                val res = com.example.text.TextEncodingFixer.decodeGenericTagBytesDetailed(slice)
                if (res.text.isNotBlank()) {
                    out += com.example.model.TagFieldDiagnostic(label, "ID3v1", "Sin declarar", res.detectedEncoding, res.rawHex, res.text, res.wasMojibakeRepaired || res.hasUnrecoverableReplacement)
                }
            }
        }
        return out
    }

    private fun readEbmlId(bytes: ByteArray, pos: Int, end: Int): Pair<Int, Int>? {
        if (pos >= end) return null
        val first = bytes[pos].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var len = 1
        while (len <= 4 && (first and mask) == 0) {
            mask = mask ushr 1
            len++
        }
        if (len > 4 || pos + len > end) return null
        var value = 0
        for (i in 0 until len) {
            value = (value shl 8) or (bytes[pos + i].toInt() and 0xFF)
        }
        return value to len
    }

    private fun readEbmlSize(bytes: ByteArray, pos: Int, end: Int): Pair<Long, Int>? {
        if (pos >= end) return null
        val first = bytes[pos].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var len = 1
        while (len <= 8 && (first and mask) == 0) {
            mask = mask ushr 1
            len++
        }
        if (len > 8 || pos + len > end) return null
        var value = (first and mask.inv()).toLong()
        var allOnes = (first and mask.inv()) == (mask - 1)
        for (i in 1 until len) {
            val b = bytes[pos + i].toInt() and 0xFF
            if (b != 0xFF) allOnes = false
            value = (value shl 8) or b.toLong()
        }
        return (if (allOnes) -1L else value) to len
    }

    private fun readUnsignedBeLong(bytes: ByteArray, pos: Int, len: Int): Long {
        var v = 0L
        for (i in 0 until len) {
            v = (v shl 8) or (bytes[pos + i].toLong() and 0xFFL)
        }
        return v
    }

    private fun parseIeee80Extended(bytes: ByteArray, pos: Int): Int {
        if (pos + 10 > bytes.size) return 44100
        val expon = ((bytes[pos].toInt() and 0x7F) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
        var hiMant = 0L
        for (i in 2..5) {
            hiMant = (hiMant shl 8) or (bytes[pos + i].toLong() and 0xFFL)
        }
        if (expon == 0 && hiMant == 0L) return 0
        val shift = expon - 16383 - 31
        val freq = hiMant.toDouble() * 2.0.pow(shift)
        return freq.toInt().coerceIn(8000, 768000)
    }

    private fun decodeSyncsafeInt(bytes: ByteArray, pos: Int): Int {
        return ((bytes[pos].toInt() and 0x7F) shl 21) or
            ((bytes[pos + 1].toInt() and 0x7F) shl 14) or
            ((bytes[pos + 2].toInt() and 0x7F) shl 7) or
            (bytes[pos + 3].toInt() and 0x7F)
    }

    private fun matchesAscii(bytes: ByteArray, pos: Int, text: String): Boolean {
        if (pos < 0 || pos + text.length > bytes.size) return false
        for (i in text.indices) {
            if (bytes[pos + i] != text[i].code.toByte()) return false
        }
        return true
    }

    private fun readHeadBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val buf = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val r = stream.read(buf, total, maxBytes - total)
            if (r <= 0) break
            total += r
        }
        return if (total == buf.size) buf else buf.copyOf(total)
    }

    private const val MAX_HEADER_PROBE_BYTES = 512 * 1024
}
