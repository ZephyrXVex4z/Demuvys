package com.example.model

import org.json.JSONObject

/**
 * Preferencia de formato de salida solicitado al AudioSink de Media3.
 */
enum class OutputEncodingPreference(val key: String, val label: String) {
    FLOAT_32("float32", "PCM Float 32-bit"),
    PCM_24("pcm24", "PCM 24-bit"),
    PCM_16("pcm16", "PCM 16-bit"),
    AUTO("auto", "Automático (Float 32-bit)");

    companion object {
        fun fromKey(key: String): OutputEncodingPreference =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: FLOAT_32
    }
}

/**
 * Prioridad de selección entre decodificadores nativos (MediaCodec) y decodificador ALAC integrado.
 */
enum class DecoderPreference(val key: String, val label: String) {
    AUTO("auto", "Automático (Nativo + ALAC integrado)"),
    NATIVE_ONLY("native", "Solo nativo (MediaCodec)"),
    PREFER_FFMPEG("ffmpeg", "Preferir FFmpeg (No incluido)");

    companion object {
        fun fromKey(key: String): DecoderPreference = when (key.trim().lowercase()) {
            "native", "nativo", "native_only", "off" -> NATIVE_ONLY
            "ffmpeg", "prefer_ffmpeg", "prefer" -> PREFER_FFMPEG
            else -> AUTO
        }
    }
}

/**
 * Modo de aplicación de ReplayGain.
 */
enum class ReplayGainMode(val key: String, val label: String) {
    TRACK("track", "Por pista (Track)"),
    ALBUM("album", "Por álbum (Album)");

    companion object {
        fun fromKey(key: String): ReplayGainMode =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: TRACK
    }
}

/**
 * Curvas de Crossfeed estéreo para escucha con auriculares.
 */
enum class CrossfeedPreset(
    val key: String,
    val label: String,
    val cutoffHz: Float,
    val feedLevel: Float,
    val delayUs: Float
) {
    SUBTLE("suave", "Suave", 750f, 0.22f, 260f),
    BAUER("bauer", "Bauer (CMoy)", 700f, 0.35f, 300f),
    MEIER("meier", "Jan Meier", 650f, 0.45f, 340f),
    INTENSE("intenso", "Intenso", 820f, 0.58f, 360f);

    companion object {
        fun fromKey(key: String): CrossfeedPreset = when (key.trim().lowercase()) {
            "suave", "subtle" -> SUBTLE
            "bauer", "cmoy" -> BAUER
            "meier", "jan" -> MEIER
            "intenso", "intense" -> INTENSE
            else -> BAUER
        }
    }
}

/**
 * Etiquetas ReplayGain extraídas de un archivo local (Vorbis Comment, ID3v2 TXXX o MP4).
 */
data class ReplayGainMetadata(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null
) {
    val hasAnyTag: Boolean
        get() = trackGainDb != null || albumGainDb != null
}

/**
 * Estado completo de la cadena de AudioProcessors en coma flotante de 32 bits.
 */
data class AudioDspSettings(
    val outputEncodingPreference: OutputEncodingPreference = OutputEncodingPreference.FLOAT_32,
    val decoderPreference: DecoderPreference = DecoderPreference.AUTO,

    // 1. ReplayGain
    val replayGainEnabled: Boolean = false,
    val replayGainMode: ReplayGainMode = ReplayGainMode.TRACK,
    val replayGainPreampDb: Float = 0f,
    val replayGainFallbackDb: Float = 0f,
    val replayGainPreventClipping: Boolean = true,

    // 2. Normalización dinámica RMS/LUFS
    val normalizationEnabled: Boolean = false,
    val normalizationTargetDb: Float = -14f,

    // 3. Mono / Estéreo e inversión de canales / polaridad
    val monoEnabled: Boolean = false,
    val swapChannels: Boolean = false,
    val invertPhaseLeft: Boolean = false,
    val invertPhaseRight: Boolean = false,

    // 4. Crossfeed para auriculares
    val crossfeedEnabled: Boolean = false,
    val crossfeedPreset: CrossfeedPreset = CrossfeedPreset.BAUER,
    val crossfeedLevelPercent: Int = 35,

    // 5. Compresor de rango dinámico
    val compressorEnabled: Boolean = false,
    val compressorThresholdDb: Float = -18f,
    val compressorRatio: Float = 3.0f,
    val compressorAttackMs: Float = 12f,
    val compressorReleaseMs: Float = 180f,
    val compressorMakeupGainDb: Float = 3.0f,

    // 6. Dither TPDF + Noise Shaping
    val ditherEnabled: Boolean = false,
    val ditherTargetBits: Int = 16,
    val ditherNoiseShaping: Boolean = true,

    // 7. Modo seguro de audio (desactiva todos los AudioProcessors personalizados para reproducción directa pura)
    val audioSafeModeEnabled: Boolean = false
)

/**
 * Tipos de dispositivos de salida de audio soportados para perfiles automáticos.
 */
enum class AudioOutputDeviceType(val key: String, val label: String) {
    SPEAKER("speaker", "Altavoz"),
    WIRED_HEADSET("wired", "Auriculares cable"),
    BLUETOOTH("bluetooth", "Bluetooth"),
    USB_DAC("usb_dac", "USB DAC");

    companion object {
        fun fromKey(key: String): AudioOutputDeviceType? = when (key.trim().lowercase()) {
            "speaker", "altavoz" -> SPEAKER
            "wired", "headphones", "headset", "auriculares", "cable" -> WIRED_HEADSET
            "bluetooth", "bt" -> BLUETOOTH
            "usb", "dac", "usb_dac", "usbdac" -> USB_DAC
            else -> null
        }
    }
}

/**
 * Información de hardware de un endpoint de salida reportado por Android AudioManager.
 */
data class DetectedAudioDeviceInfo(
    val id: Int,
    val productName: String,
    val deviceType: AudioOutputDeviceType,
    val androidTypeCode: Int,
    val androidTypeLabel: String,
    val sampleRatesHz: List<Int>,
    val encodingsLabels: List<String>,
    val channelCounts: List<Int>,
    val isActive: Boolean = false
) {
    val isUsbDac: Boolean
        get() = deviceType == AudioOutputDeviceType.USB_DAC

    fun summaryLine(): String {
        val rates = if (sampleRatesHz.isEmpty()) "Dinámico"
        else sampleRatesHz.sorted().joinToString("/") { if (it >= 1000) "${it / 1000}k" else "$it" }
        val encs = if (encodingsLabels.isEmpty()) "PCM estándar" else encodingsLabels.joinToString(", ")
        return "$productName (${deviceType.label}) • [$rates] • [$encs]"
    }
}

/**
 * Perfil de EQ y DSP guardado por tipo de dispositivo de salida.
 */
data class DeviceAudioProfile(
    val deviceType: AudioOutputDeviceType,
    val eqEnabled: Boolean? = null,
    val eqPresetName: String? = null,
    val replayGainEnabled: Boolean? = null,
    val normalizationEnabled: Boolean? = null,
    val monoEnabled: Boolean? = null,
    val swapChannels: Boolean? = null,
    val invertPhase: Boolean? = null,
    val crossfeedEnabled: Boolean? = null,
    val crossfeedLevelPercent: Int? = null,
    val compressorEnabled: Boolean? = null,
    val ditherEnabled: Boolean? = null,
    val ditherTargetBits: Int? = null,
    val updatedAt: Long = 0L
)

object DeviceAudioProfileCodec {
    fun defaultProfiles(): Map<AudioOutputDeviceType, DeviceAudioProfile> = mapOf(
        AudioOutputDeviceType.SPEAKER to DeviceAudioProfile(
            deviceType = AudioOutputDeviceType.SPEAKER,
            eqPresetName = "Plano",
            crossfeedEnabled = false,
            compressorEnabled = false
        ),
        AudioOutputDeviceType.WIRED_HEADSET to DeviceAudioProfile(
            deviceType = AudioOutputDeviceType.WIRED_HEADSET,
            eqPresetName = "Vocal",
            crossfeedEnabled = false
        ),
        AudioOutputDeviceType.BLUETOOTH to DeviceAudioProfile(
            deviceType = AudioOutputDeviceType.BLUETOOTH,
            eqPresetName = "Bass Boost",
            crossfeedEnabled = false,
            ditherEnabled = true,
            ditherTargetBits = 16
        ),
        AudioOutputDeviceType.USB_DAC to DeviceAudioProfile(
            deviceType = AudioOutputDeviceType.USB_DAC,
            eqPresetName = "Plano",
            crossfeedEnabled = false,
            normalizationEnabled = false,
            compressorEnabled = false,
            ditherEnabled = false
        )
    )

    fun encodeMap(profiles: Map<AudioOutputDeviceType, DeviceAudioProfile>): String {
        val root = JSONObject()
        profiles.forEach { (type, p) ->
            val obj = JSONObject().apply {
                p.eqEnabled?.let { put("eqEnabled", it) }
                p.eqPresetName?.let { put("eqPresetName", it) }
                p.replayGainEnabled?.let { put("replayGainEnabled", it) }
                p.normalizationEnabled?.let { put("normalizationEnabled", it) }
                p.monoEnabled?.let { put("monoEnabled", it) }
                p.swapChannels?.let { put("swapChannels", it) }
                p.invertPhase?.let { put("invertPhase", it) }
                p.crossfeedEnabled?.let { put("crossfeedEnabled", it) }
                p.crossfeedLevelPercent?.let { put("crossfeedLevelPercent", it) }
                p.compressorEnabled?.let { put("compressorEnabled", it) }
                p.ditherEnabled?.let { put("ditherEnabled", it) }
                p.ditherTargetBits?.let { put("ditherTargetBits", it) }
                put("updatedAt", p.updatedAt)
            }
            root.put(type.key, obj)
        }
        return root.toString()
    }

    fun decodeMap(rawJson: String?): Map<AudioOutputDeviceType, DeviceAudioProfile> {
        val base = defaultProfiles().toMutableMap()
        if (rawJson.isNullOrBlank()) return base
        runCatching {
            val root = JSONObject(rawJson)
            AudioOutputDeviceType.entries.forEach { type ->
                val obj = root.optJSONObject(type.key) ?: return@forEach
                base[type] = DeviceAudioProfile(
                    deviceType = type,
                    eqEnabled = if (obj.has("eqEnabled")) obj.optBoolean("eqEnabled") else null,
                    eqPresetName = obj.optString("eqPresetName", "").ifBlank { null },
                    replayGainEnabled = if (obj.has("replayGainEnabled")) obj.optBoolean("replayGainEnabled") else null,
                    normalizationEnabled = if (obj.has("normalizationEnabled")) obj.optBoolean("normalizationEnabled") else null,
                    monoEnabled = if (obj.has("monoEnabled")) obj.optBoolean("monoEnabled") else null,
                    swapChannels = if (obj.has("swapChannels")) obj.optBoolean("swapChannels") else null,
                    invertPhase = if (obj.has("invertPhase")) obj.optBoolean("invertPhase") else null,
                    crossfeedEnabled = if (obj.has("crossfeedEnabled")) obj.optBoolean("crossfeedEnabled") else null,
                    crossfeedLevelPercent = if (obj.has("crossfeedLevelPercent")) obj.optInt("crossfeedLevelPercent") else null,
                    compressorEnabled = if (obj.has("compressorEnabled")) obj.optBoolean("compressorEnabled") else null,
                    ditherEnabled = if (obj.has("ditherEnabled")) obj.optBoolean("ditherEnabled") else null,
                    ditherTargetBits = if (obj.has("ditherTargetBits")) obj.optInt("ditherTargetBits") else null,
                    updatedAt = obj.optLong("updatedAt", 0L)
                )
            }
        }
        return base
    }
}

/**
 * Opciones de personalización de la notificación multimedia Media3.
 */
data class NotificationCustomizationSettings(
    val showSeekButtons: Boolean = true,
    val showFavoriteButton: Boolean = true,
    val showShuffleButton: Boolean = true,
    val showFormatInSubtitle: Boolean = true,
    val colorized: Boolean = true
)

/**
 * Informe completo de diagnóstico de la ruta de audio en tiempo real.
 */
data class AudioDiagnosticsReport(
    val songTitle: String = "Sin pista activa",
    val sourceFormat: String = "-",
    val containerFormat: String = "-",
    val codecName: String = "-",
    val activeDecoderName: String = "Sin reproductor activo",
    val decoderPreferenceLabel: String = DecoderPreference.AUTO.label,
    val isUsingFfmpegDecoder: Boolean = false,
    val sourceSampleRateHz: Int = 0,
    val sourceBitDepth: Int = 0,
    val sourceBitrateKbps: Int = 0,
    val sourceChannels: Int = 2,
    val requestedOutputFormat: String = "PCM Float 32-bit",
    val pipelineSampleRateHz: Int = 0,
    val pipelineEncodingLabel: String = "32-bit Float PCM",
    val activeDspModules: List<String> = emptyList(),
    val appliedReplayGainDb: Float = 0f,
    val normalizationGainDb: Float = 0f,
    val compressorGainReductionDb: Float = 0f,
    val replayGainTagSummary: String = "Sin etiquetas ReplayGain",
    val activeDevice: DetectedAudioDeviceInfo? = null,
    val allDevices: List<DetectedAudioDeviceInfo> = emptyList(),
    val isResamplingLikely: Boolean = false,
    val resamplingReason: String = "Sin reproducción activa",
    val audioPathSteps: List<String> = emptyList(),
    // Indicador en vivo del procesador EQ
    val eqProcessorActive: Boolean = false,
    val eqEnabled: Boolean = true,
    val eqSampleRateHz: Int = 0,
    val eqInputEncodingLabel: String = "Sin configurar",
    val eqActiveFilterCount: Int = 0,
    val adaptiveEqActive: Boolean = false,
    val adaptiveEqProfileLabel: String = "Neutral",
    val adaptiveEqCompensationDb: Float = 0f
)
