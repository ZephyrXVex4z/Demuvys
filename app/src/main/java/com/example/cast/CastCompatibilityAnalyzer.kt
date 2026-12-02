package com.example.cast

import com.example.model.CastStreamingQuality
import com.example.model.Song

data class CastFormatAssessment(
    val isCompatible: Boolean,
    val isRemoteUrl: Boolean = false,
    val requiresTranscode: Boolean = false,
    val reason: String? = null,
    val mimeType: String
)

/**
 * Analiza si una pista es directamente compatible con Google Cast Default Media Receiver
 * o si requiere advertencia / transcodificación opcional (BETA).
 */
object CastCompatibilityAnalyzer {

    private val remoteSchemes = setOf("http", "https")

    fun isRemoteUri(uri: String): Boolean {
        val scheme = uri.substringBefore(":", "").lowercase()
        return scheme in remoteSchemes
    }

    fun assess(
        song: Song,
        quality: CastStreamingQuality = CastStreamingQuality.ORIGINAL
    ): CastFormatAssessment {
        val ext = song.fileName.substringAfterLast('.', "").trim().lowercase()
        val format = song.format.trim().uppercase()
        val codec = song.codecName.trim().uppercase()
        val container = song.containerFormat.trim().uppercase()

        if (isRemoteUri(song.uri)) {
            return CastFormatAssessment(
                isCompatible = true,
                isRemoteUrl = true,
                requiresTranscode = false,
                mimeType = resolveMimeType(format, ext, codec)
            )
        }

        // ALAC en M4A o contenedor explícito: Chromecast Default Receiver no decodifica ALAC de forma fiable
        if (format == "ALAC" || codec.contains("ALAC") || ext == "alac") {
            return CastFormatAssessment(
                isCompatible = false,
                requiresTranscode = true,
                reason = "El códec ALAC no es compatible directamente con Chromecast.",
                mimeType = "audio/mp4"
            )
        }

        // Formatos DSD / APE / WavPack / TTA / WMA / AIFF / MIDI no soportados por Default Media Receiver
        val unsupportedFormats = setOf("DSD", "DSF", "DFF", "APE", "WV", "TTA", "WMA", "AIFF", "AIF", "MID", "MIDI", "MPC")
        if (format in unsupportedFormats || ext.uppercase() in unsupportedFormats || codec in unsupportedFormats) {
            val label = format.ifBlank { ext.uppercase() }.ifBlank { codec }
            return CastFormatAssessment(
                isCompatible = false,
                requiresTranscode = true,
                reason = "El formato $label no es compatible con Google Cast sin transcodificación.",
                mimeType = "application/octet-stream"
            )
        }

        // Códecs multicanal / cine no soportados de forma estándar en Default Receiver de audio
        val unsupportedCodecs = setOf("AC3", "EAC3", "E-AC3", "DTS", "TRUEHD", "MLP")
        if (codec in unsupportedCodecs || format in unsupportedCodecs || ext.uppercase() in unsupportedCodecs) {
            val label = codec.ifBlank { format }
            return CastFormatAssessment(
                isCompatible = false,
                requiresTranscode = true,
                reason = "El códec $label no está soportado directamente en Chromecast.",
                mimeType = "audio/mp4"
            )
        }

        // FLAC / WAV soportados de forma nativa hasta 96 kHz / 24-bit
        if (format in setOf("FLAC", "WAV") || ext in setOf("flac", "wav")) {
            val maxSr = quality.maxSampleRateHz.coerceAtMost(96_000)
            if (song.sampleRate > maxSr || song.bitDepth > 24) {
                val srKhz = if (song.sampleRate > 0) "${song.sampleRate / 1000} kHz" else ""
                val bits = if (song.bitDepth > 0) "${song.bitDepth}-bit" else ""
                return CastFormatAssessment(
                    isCompatible = false,
                    requiresTranscode = true,
                    reason = "Alta resolución ($srKhz $bits) supera el límite Cast (${maxSr / 1000} kHz / 24-bit).",
                    mimeType = if (format == "WAV" || ext == "wav") "audio/wav" else "audio/flac"
                )
            }
        }

        val mime = resolveMimeType(format, ext, codec, container)
        val nativelySupportedMimes = setOf(
            "audio/mpeg",
            "audio/mp4",
            "audio/aac",
            "audio/flac",
            "audio/ogg",
            "audio/opus",
            "audio/wav",
            "audio/webm"
        )
        return if (mime in nativelySupportedMimes) {
            CastFormatAssessment(
                isCompatible = true,
                requiresTranscode = false,
                mimeType = mime
            )
        } else {
            CastFormatAssessment(
                isCompatible = false,
                requiresTranscode = true,
                reason = "Contenedor o códec (${format.ifBlank { ext.uppercase() }}) no compatible de forma nativa con Cast.",
                mimeType = mime
            )
        }
    }

    fun resolveMimeType(
        format: String,
        ext: String,
        codec: String = "",
        container: String = ""
    ): String {
        val f = format.trim().uppercase()
        val e = ext.trim().lowercase()
        val c = codec.trim().uppercase()
        val cont = container.trim().uppercase()
        return when {
            f == "MP3" || e == "mp3" || c.contains("MP3") || c.contains("MPEG") -> "audio/mpeg"
            f == "FLAC" || e == "flac" || c.contains("FLAC") -> "audio/flac"
            f == "OPUS" || e == "opus" || c.contains("OPUS") -> "audio/opus"
            f in setOf("OGG", "OGA", "VORBIS") || e in setOf("ogg", "oga") || c.contains("VORBIS") -> "audio/ogg"
            f == "WAV" || e == "wav" -> "audio/wav"
            f in setOf("WEBA", "WEBM") || e in setOf("weba", "webm") -> "audio/webm"
            f == "AAC" || e == "aac" -> "audio/aac"
            f in setOf("M4A", "MP4", "M4B") || e in setOf("m4a", "mp4", "m4b") || cont == "MP4" -> "audio/mp4"
            e == "mka" -> "audio/x-matroska"
            else -> "audio/mpeg"
        }
    }
}
