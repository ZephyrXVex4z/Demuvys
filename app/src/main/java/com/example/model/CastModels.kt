package com.example.model

import org.json.JSONObject

/**
 * Formato destino cuando se activa la transcodificación opcional (BETA) para pistas no compatibles con Chromecast.
 */
enum class CastTranscodeFormat(val key: String, val label: String, val mimeType: String, val extension: String) {
    AAC("aac", "AAC (M4A • Universal)", "audio/mp4", "m4a"),
    FLAC("flac", "FLAC (Lossless • Hasta 96kHz/24-bit)", "audio/flac", "flac");

    companion object {
        fun fromKey(key: String?): CastTranscodeFormat =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: AAC
    }
}

/**
 * Calidad / perfil de transmisión para Cast (aplica límite de bitrate en transcodificación o aviso de alta resolución).
 */
enum class CastStreamingQuality(
    val key: String,
    val label: String,
    val targetBitrateBps: Int,
    val maxSampleRateHz: Int
) {
    ORIGINAL("original", "Original (Sin recorte)", 320_000, 96_000),
    HIGH("high", "Alta (320 kbps AAC / 48 kHz)", 320_000, 48_000),
    MEDIUM("medium", "Media (192 kbps AAC / 44.1 kHz)", 192_000, 44_100),
    LOW("low", "Ahorro Wi-Fi (128 kbps AAC)", 128_000, 44_100);

    companion object {
        fun fromKey(key: String?): CastStreamingQuality =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: ORIGINAL
    }
}

/**
 * Ajustes persistidos de Google Cast / Chromecast.
 */
data class CastSettings(
    val enabled: Boolean = true,
    val transcodeIncompatibleBeta: Boolean = false,
    val transcodeFormat: CastTranscodeFormat = CastTranscodeFormat.AAC,
    val quality: CastStreamingQuality = CastStreamingQuality.ORIGINAL,
    val serverPort: Int = 0,
    val rememberLastDevice: Boolean = true,
    val lastDeviceId: String = "",
    val lastDeviceName: String = ""
)

object CastSettingsCodec {
    fun encode(settings: CastSettings): JSONObject = JSONObject().apply {
        put("enabled", settings.enabled)
        put("transcodeIncompatibleBeta", settings.transcodeIncompatibleBeta)
        put("transcodeFormat", settings.transcodeFormat.key)
        put("quality", settings.quality.key)
        put("serverPort", normalizePort(settings.serverPort))
        put("rememberLastDevice", settings.rememberLastDevice)
        put("lastDeviceId", settings.lastDeviceId)
        put("lastDeviceName", settings.lastDeviceName)
    }

    fun decode(raw: String?): CastSettings {
        if (raw.isNullOrBlank()) return CastSettings()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return CastSettings()
        return decode(obj)
    }

    fun decode(obj: JSONObject?): CastSettings {
        if (obj == null) return CastSettings()
        return CastSettings(
            enabled = obj.optBoolean("enabled", true),
            transcodeIncompatibleBeta = obj.optBoolean("transcodeIncompatibleBeta", false),
            transcodeFormat = CastTranscodeFormat.fromKey(obj.optString("transcodeFormat", CastTranscodeFormat.AAC.key)),
            quality = CastStreamingQuality.fromKey(obj.optString("quality", CastStreamingQuality.ORIGINAL.key)),
            serverPort = normalizePort(obj.optInt("serverPort", 0)),
            rememberLastDevice = obj.optBoolean("rememberLastDevice", true),
            lastDeviceId = obj.optString("lastDeviceId", ""),
            lastDeviceName = obj.optString("lastDeviceName", "")
        )
    }

    fun normalizePort(port: Int): Int = when {
        port <= 0 -> 0
        port in 1024..65535 -> port
        else -> 0
    }
}

enum class CastConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

enum class CastErrorKind {
    NONE,
    PLAY_SERVICES_MISSING,
    DISABLED,
    WRONG_WIFI,
    NO_DEVICES,
    CONNECTION_LOST,
    SERVER_BLOCKED,
    UNSUPPORTED_FORMAT
}

data class CastDiscoveredDevice(
    val id: String,
    val name: String,
    val description: String = "",
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val volume: Float = 0.5f,
    val isCastGroup: Boolean = false
)

data class CastIncompatibleSongEntry(
    val song: Song,
    val reason: String
)

data class CastQueueCompatibilityPrompt(
    val device: CastDiscoveredDevice?,
    val queue: List<Song>,
    val startIndex: Int,
    val positionMs: Long,
    val incompatibleEntries: List<CastIncompatibleSongEntry>
)

data class CastUiState(
    val isPlayServicesAvailable: Boolean = true,
    val castEnabled: Boolean = true,
    val isWifiConnected: Boolean = false,
    val connectionStatus: CastConnectionStatus = CastConnectionStatus.DISCONNECTED,
    val connectedDeviceId: String? = null,
    val connectedDeviceName: String? = null,
    val connectedDeviceIp: String? = null,
    val castVolume: Float = 0.5f,
    val isMuted: Boolean = false,
    val discoveredDevices: List<CastDiscoveredDevice> = emptyList(),
    val isScanningDevices: Boolean = false,
    val activeServerPort: Int = 0,
    val activeServerHost: String? = null,
    val dspDisclaimerText: String = "Ecualizador, DSP, ReplayGain y crossfade no se aplican en Cast",
    val errorKind: CastErrorKind = CastErrorKind.NONE,
    val errorMessage: String? = null,
    val canRetryConnection: Boolean = false,
    val lastDeviceName: String = "",
    val compatibilityPrompt: CastQueueCompatibilityPrompt? = null,
    val isTranscoding: Boolean = false,
    val transcodeProgressLabel: String? = null
) {
    val isCastVisible: Boolean
        get() = isPlayServicesAvailable && castEnabled

    val isCasting: Boolean
        get() = connectionStatus == CastConnectionStatus.CONNECTED && !connectedDeviceName.isNullOrBlank()
}
