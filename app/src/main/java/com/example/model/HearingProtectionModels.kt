// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.model

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.roundToInt

const val HEARING_PROTECTION_DISCLAIMER =
    "Es una estimación basada en el volumen del dispositivo; el nivel real depende de tus auriculares. No es un dispositivo médico."

enum class SafeVolumePreset(
    val key: String,
    val label: String,
    val description: String
) {
    SAFE(
        key = "seguro",
        label = "Seguro",
        description = "Topes conservadores (75–80%), techo digital -1.5 dBFS, limitador -1.0 dBFS, normalización -14 LUFS y arranque suave."
    ),
    BALANCED(
        key = "equilibrado",
        label = "Equilibrado",
        description = "Topes moderados (80–90%), techo digital -1.0 dBFS, limitador -1.0 dBFS y arranque suave de 1 s."
    ),
    UNLIMITED(
        key = "sin_limite",
        label = "Sin límite",
        description = "Desactiva los topes de volumen y la atenuación protectora (requiere confirmación)."
    ),
    CUSTOM(
        key = "personalizado",
        label = "Personalizado",
        description = "Configuración manual por salida y módulos de protección."
    );

    companion object {
        fun fromKey(raw: String?): SafeVolumePreset? {
            val norm = raw?.trim()?.lowercase() ?: return null
            return when (norm) {
                "seguro", "safe" -> SAFE
                "equilibrado", "balanced" -> BALANCED
                "sin_limite", "sinlimite", "sin-limite", "unlimited", "off" -> UNLIMITED
                "personalizado", "custom" -> CUSTOM
                else -> null
            }
        }
    }
}

enum class VolumeBand(
    val key: String,
    val label: String
) {
    LOW("low", "< 50%"),
    MODERATE("moderate", "50–70%"),
    HIGH("high", "> 70%");

    companion object {
        fun fromPercent(percent: Int): VolumeBand = when {
            percent < 50 -> LOW
            percent <= 70 -> MODERATE
            else -> HIGH
        }

        fun fromKey(raw: String?): VolumeBand? =
            entries.find { it.key.equals(raw?.trim(), ignoreCase = true) }
    }
}

@Immutable
data class NightModeCompressorSnapshot(
    val hadPreviousSnapshot: Boolean = false,
    val previousEnabled: Boolean = false,
    val previousThresholdDb: Float = -18f,
    val previousRatio: Float = 3.0f,
    val previousAttackMs: Float = 12f,
    val previousReleaseMs: Float = 180f,
    val previousMakeupDb: Float = 3.0f
)

@Immutable
data class HearingProtectionSettings(
    val enabled: Boolean = true,
    val activePreset: SafeVolumePreset = SafeVolumePreset.BALANCED,
    val speakerCapPercent: Int = 85,
    val wiredCapPercent: Int = 80,
    val bluetoothCapPercent: Int = 80,
    val usbCapPercent: Int = 75,
    val digitalCeilingDb: Float = -1.0f,
    val peakLimiterEnabled: Boolean = true,
    val peakLimiterThresholdDb: Float = -1.0f,
    val loudnessNormalizationEnabled: Boolean = false,
    val loudnessTargetLufs: Float = -14.0f,
    val nightModeEnabled: Boolean = false,
    val nightModePriorCompressor: NightModeCompressorSnapshot = NightModeCompressorSnapshot(),
    val softStartSeconds: Int = 1,
    val safeOnConnectEnabled: Boolean = true,
    val safeOnConnectPercent: Int = 60,
    val exposureAlertEnabled: Boolean = true,
    val exposureAlertMinutes: Int = 60,
    val exposureVolumeThresholdPercent: Int = 70,
    val mutedAlertsDateKey: String = "",
    val pinEnabled: Boolean = false,
    val pinSalt: String = "",
    val pinHash: String = ""
) {
    fun capFor(deviceType: AudioOutputDeviceType): Int = when (deviceType) {
        AudioOutputDeviceType.SPEAKER -> speakerCapPercent.coerceIn(30, 100)
        AudioOutputDeviceType.WIRED_HEADSET -> wiredCapPercent.coerceIn(30, 100)
        AudioOutputDeviceType.BLUETOOTH -> bluetoothCapPercent.coerceIn(30, 100)
        AudioOutputDeviceType.USB_DAC -> usbCapPercent.coerceIn(30, 100)
    }

    fun withCapFor(deviceType: AudioOutputDeviceType, percent: Int): HearingProtectionSettings {
        val clamped = percent.coerceIn(30, 100)
        return when (deviceType) {
            AudioOutputDeviceType.SPEAKER -> copy(speakerCapPercent = clamped, activePreset = SafeVolumePreset.CUSTOM)
            AudioOutputDeviceType.WIRED_HEADSET -> copy(wiredCapPercent = clamped, activePreset = SafeVolumePreset.CUSTOM)
            AudioOutputDeviceType.BLUETOOTH -> copy(bluetoothCapPercent = clamped, activePreset = SafeVolumePreset.CUSTOM)
            AudioOutputDeviceType.USB_DAC -> copy(usbCapPercent = clamped, activePreset = SafeVolumePreset.CUSTOM)
        }
    }

    val isPinConfigured: Boolean
        get() = pinEnabled && pinSalt.isNotBlank() && pinHash.isNotBlank()
}

@Immutable
data class DailyExposureRecord(
    val dateKey: String,
    val totalMillis: Long = 0L,
    val highVolumeMillis: Long = 0L,
    val byDeviceMillis: Map<AudioOutputDeviceType, Long> = emptyMap(),
    val byBandMillis: Map<VolumeBand, Long> = emptyMap()
) {
    val totalMinutes: Int get() = (totalMillis / 60_000L).toInt()
    val highVolumeMinutes: Int get() = (highVolumeMillis / 60_000L).toInt()
}

@Immutable
data class ExposureAggregate(
    val totalMillis: Long = 0L,
    val highVolumeMillis: Long = 0L,
    val byDeviceMillis: Map<AudioOutputDeviceType, Long> = emptyMap(),
    val byBandMillis: Map<VolumeBand, Long> = emptyMap()
)

@Immutable
data class ExposureStatsState(
    val days: List<DailyExposureRecord> = emptyList()
) {
    fun recordForDate(dateKey: String): DailyExposureRecord =
        days.find { it.dateKey == dateKey } ?: DailyExposureRecord(dateKey = dateKey)

    fun weeklyAggregate(): ExposureAggregate {
        val byDev = LinkedHashMap<AudioOutputDeviceType, Long>()
        val byBand = LinkedHashMap<VolumeBand, Long>()
        var total = 0L
        var high = 0L
        days.forEach { day ->
            total += day.totalMillis
            high += day.highVolumeMillis
            day.byDeviceMillis.forEach { (d, ms) ->
                byDev[d] = (byDev[d] ?: 0L) + ms
            }
            day.byBandMillis.forEach { (b, ms) ->
                byBand[b] = (byBand[b] ?: 0L) + ms
            }
        }
        return ExposureAggregate(
            totalMillis = total,
            highVolumeMillis = high,
            byDeviceMillis = byDev,
            byBandMillis = byBand
        )
    }
}

@Immutable
data class CapLimitPrompt(
    val deviceType: AudioOutputDeviceType,
    val capPercent: Int,
    val attemptedPercent: Int,
    val timestampMs: Long = System.currentTimeMillis()
)

@Immutable
data class ExposureAlertPrompt(
    val dateKey: String,
    val highVolumeMinutesToday: Int,
    val thresholdMinutes: Int,
    val volumeThresholdPercent: Int
)

@Immutable
data class HearingProtectionUiState(
    val settings: HearingProtectionSettings = HearingProtectionSettings(),
    val exposureStats: ExposureStatsState = ExposureStatsState(),
    val activeDeviceType: AudioOutputDeviceType = AudioOutputDeviceType.SPEAKER,
    val activeDeviceName: String = "Altavoz integrado",
    val currentSystemVolumeIndex: Int = 0,
    val maxSystemVolumeIndex: Int = 15,
    val currentVolumePercent: Int = 0,
    val activeCapPercent: Int = 85,
    val isPlayingLocally: Boolean = false,
    val isCasting: Boolean = false,
    val overrideRemainingMs: Long = 0L,
    val digitalCeilingLinearGain: Float = 1.0f,
    val digitalAttenuationDb: Float = 0.0f,
    val pendingCapPrompt: CapLimitPrompt? = null,
    val pendingExposureAlert: ExposureAlertPrompt? = null,
    val isPinUnlockedInSession: Boolean = false
) {
    val isOverrideActive: Boolean
        get() = overrideRemainingMs > 0L

    val isLimitArmed: Boolean
        get() = settings.enabled &&
            settings.activePreset != SafeVolumePreset.UNLIMITED &&
            !isOverrideActive &&
            activeCapPercent < 100

    val isEnforcementActiveNow: Boolean
        get() = isLimitArmed && isPlayingLocally && !isCasting

    val isPinProtected: Boolean
        get() = settings.isPinConfigured

    val requiresPinEntryForEdits: Boolean
        get() = settings.isPinConfigured && !isPinUnlockedInSession
}

data class HearingActionResult(
    val success: Boolean,
    val requiresPin: Boolean = false,
    val message: String
)

object PinHashHelper {
    private val random = SecureRandom()

    fun isValidPinFormat(pin: String): Boolean =
        pin.length in 4..8 && pin.all { it.isDigit() }

    fun generateSaltHex(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hashPin(pin: String, saltHex: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val payload = "$saltHex:$pin:muzicbit_hearing_protection".toByteArray(Charsets.UTF_8)
        val hashed = digest.digest(payload)
        return hashed.joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(pin: String, saltHex: String, expectedHash: String): Boolean {
        if (pin.isBlank() || saltHex.isBlank() || expectedHash.isBlank()) return false
        val actual = hashPin(pin, saltHex).toByteArray(Charsets.UTF_8)
        val expected = expectedHash.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(actual, expected)
    }
}

object HearingProtectionCodec {
    fun encodeSettings(s: HearingProtectionSettings, stripPinForBackup: Boolean = false): JSONObject =
        JSONObject().apply {
            put("enabled", s.enabled)
            put("activePreset", s.activePreset.key)
            put("speakerCapPercent", s.speakerCapPercent.coerceIn(30, 100))
            put("wiredCapPercent", s.wiredCapPercent.coerceIn(30, 100))
            put("bluetoothCapPercent", s.bluetoothCapPercent.coerceIn(30, 100))
            put("usbCapPercent", s.usbCapPercent.coerceIn(30, 100))
            put("digitalCeilingDb", s.digitalCeilingDb.coerceIn(-6f, 0f).toDouble())
            put("peakLimiterEnabled", s.peakLimiterEnabled)
            put("peakLimiterThresholdDb", s.peakLimiterThresholdDb.coerceIn(-6f, 0f).toDouble())
            put("loudnessNormalizationEnabled", s.loudnessNormalizationEnabled)
            put("loudnessTargetLufs", s.loudnessTargetLufs.coerceIn(-24f, -6f).toDouble())
            put("nightModeEnabled", s.nightModeEnabled)
            put(
                "nightModePriorCompressor",
                JSONObject().apply {
                    val p = s.nightModePriorCompressor
                    put("hadPreviousSnapshot", p.hadPreviousSnapshot)
                    put("previousEnabled", p.previousEnabled)
                    put("previousThresholdDb", p.previousThresholdDb.toDouble())
                    put("previousRatio", p.previousRatio.toDouble())
                    put("previousAttackMs", p.previousAttackMs.toDouble())
                    put("previousReleaseMs", p.previousReleaseMs.toDouble())
                    put("previousMakeupDb", p.previousMakeupDb.toDouble())
                }
            )
            put("softStartSeconds", s.softStartSeconds.coerceIn(0, 3))
            put("safeOnConnectEnabled", s.safeOnConnectEnabled)
            put("safeOnConnectPercent", s.safeOnConnectPercent.coerceIn(30, 85))
            put("exposureAlertEnabled", s.exposureAlertEnabled)
            put("exposureAlertMinutes", s.exposureAlertMinutes.coerceIn(15, 180))
            put("exposureVolumeThresholdPercent", s.exposureVolumeThresholdPercent.coerceIn(50, 95))
            put("mutedAlertsDateKey", s.mutedAlertsDateKey)
            if (stripPinForBackup) {
                put("pinEnabled", false)
                put("pinSalt", "")
                put("pinHash", "")
            } else {
                put("pinEnabled", s.pinEnabled)
                put("pinSalt", s.pinSalt)
                put("pinHash", s.pinHash)
            }
        }

    fun decodeSettings(raw: String?): HearingProtectionSettings {
        if (raw.isNullOrBlank()) return HearingProtectionSettings()
        return runCatching {
            val obj = JSONObject(raw)
            val priorObj = obj.optJSONObject("nightModePriorCompressor")
            val prior = if (priorObj != null) {
                NightModeCompressorSnapshot(
                    hadPreviousSnapshot = priorObj.optBoolean("hadPreviousSnapshot", false),
                    previousEnabled = priorObj.optBoolean("previousEnabled", false),
                    previousThresholdDb = priorObj.optDouble("previousThresholdDb", -18.0).toFloat().coerceIn(-36f, 0f),
                    previousRatio = priorObj.optDouble("previousRatio", 3.0).toFloat().coerceIn(1.2f, 12f),
                    previousAttackMs = priorObj.optDouble("previousAttackMs", 12.0).toFloat().coerceIn(1f, 100f),
                    previousReleaseMs = priorObj.optDouble("previousReleaseMs", 180.0).toFloat().coerceIn(30f, 1000f),
                    previousMakeupDb = priorObj.optDouble("previousMakeupDb", 3.0).toFloat().coerceIn(0f, 18f)
                )
            } else {
                NightModeCompressorSnapshot()
            }
            HearingProtectionSettings(
                enabled = obj.optBoolean("enabled", true),
                activePreset = SafeVolumePreset.fromKey(obj.optString("activePreset")) ?: SafeVolumePreset.BALANCED,
                speakerCapPercent = obj.optInt("speakerCapPercent", 85).coerceIn(30, 100),
                wiredCapPercent = obj.optInt("wiredCapPercent", 80).coerceIn(30, 100),
                bluetoothCapPercent = obj.optInt("bluetoothCapPercent", 80).coerceIn(30, 100),
                usbCapPercent = obj.optInt("usbCapPercent", 75).coerceIn(30, 100),
                digitalCeilingDb = obj.optDouble("digitalCeilingDb", -1.0).toFloat().coerceIn(-6f, 0f),
                peakLimiterEnabled = obj.optBoolean("peakLimiterEnabled", true),
                peakLimiterThresholdDb = obj.optDouble("peakLimiterThresholdDb", -1.0).toFloat().coerceIn(-6f, 0f),
                loudnessNormalizationEnabled = obj.optBoolean("loudnessNormalizationEnabled", false),
                loudnessTargetLufs = obj.optDouble("loudnessTargetLufs", -14.0).toFloat().coerceIn(-24f, -6f),
                nightModeEnabled = obj.optBoolean("nightModeEnabled", false),
                nightModePriorCompressor = prior,
                softStartSeconds = obj.optInt("softStartSeconds", 1).coerceIn(0, 3),
                safeOnConnectEnabled = obj.optBoolean("safeOnConnectEnabled", true),
                safeOnConnectPercent = obj.optInt("safeOnConnectPercent", 60).coerceIn(30, 85),
                exposureAlertEnabled = obj.optBoolean("exposureAlertEnabled", true),
                exposureAlertMinutes = obj.optInt("exposureAlertMinutes", 60).coerceIn(15, 180),
                exposureVolumeThresholdPercent = obj.optInt("exposureVolumeThresholdPercent", 70).coerceIn(50, 95),
                mutedAlertsDateKey = obj.optString("mutedAlertsDateKey", ""),
                pinEnabled = obj.optBoolean("pinEnabled", false),
                pinSalt = obj.optString("pinSalt", ""),
                pinHash = obj.optString("pinHash", "")
            )
        }.getOrDefault(HearingProtectionSettings())
    }

    fun encodeExposureStats(stats: ExposureStatsState): String {
        val arr = JSONArray()
        stats.days.takeLast(7).forEach { day ->
            val devObj = JSONObject()
            day.byDeviceMillis.forEach { (dev, ms) -> devObj.put(dev.key, ms.coerceAtLeast(0L)) }
            val bandObj = JSONObject()
            day.byBandMillis.forEach { (band, ms) -> bandObj.put(band.key, ms.coerceAtLeast(0L)) }
            arr.put(
                JSONObject().apply {
                    put("dateKey", day.dateKey)
                    put("totalMillis", day.totalMillis.coerceAtLeast(0L))
                    put("highVolumeMillis", day.highVolumeMillis.coerceAtLeast(0L))
                    put("byDeviceMillis", devObj)
                    put("byBandMillis", bandObj)
                }
            )
        }
        return JSONObject().put("days", arr).toString()
    }

    fun decodeExposureStats(raw: String?): ExposureStatsState {
        if (raw.isNullOrBlank()) return ExposureStatsState()
        return runCatching {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("days") ?: return ExposureStatsState()
            val list = ArrayList<DailyExposureRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val dateKey = obj.optString("dateKey").trim()
                if (dateKey.isBlank()) continue
                val byDev = LinkedHashMap<AudioOutputDeviceType, Long>()
                val devObj = obj.optJSONObject("byDeviceMillis")
                if (devObj != null) {
                    val keys = devObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val dev = AudioOutputDeviceType.fromKey(k) ?: continue
                        byDev[dev] = devObj.optLong(k, 0L).coerceAtLeast(0L)
                    }
                }
                val byBand = LinkedHashMap<VolumeBand, Long>()
                val bandObj = obj.optJSONObject("byBandMillis")
                if (bandObj != null) {
                    val keys = bandObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val band = VolumeBand.fromKey(k) ?: continue
                        byBand[band] = bandObj.optLong(k, 0L).coerceAtLeast(0L)
                    }
                }
                list += DailyExposureRecord(
                    dateKey = dateKey,
                    totalMillis = obj.optLong("totalMillis", 0L).coerceAtLeast(0L),
                    highVolumeMillis = obj.optLong("highVolumeMillis", 0L).coerceAtLeast(0L),
                    byDeviceMillis = byDev,
                    byBandMillis = byBand
                )
            }
            ExposureStatsState(days = list.sortedBy { it.dateKey }.takeLast(7))
        }.getOrDefault(ExposureStatsState())
    }

    fun formatDurationHm(millis: Long): String {
        val totalMin = (millis / 60_000L).toInt().coerceAtLeast(0)
        val hours = totalMin / 60
        val mins = totalMin % 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}m"
            hours > 0 -> "${hours}h"
            totalMin > 0 -> "${totalMin}m"
            millis > 0L -> "<1m"
            else -> "0m"
        }
    }

    fun percentToVolumeIndex(percent: Int, maxIndex: Int): Int {
        val safeMax = maxIndex.coerceAtLeast(1)
        val clamped = percent.coerceIn(0, 100)
        return ((clamped / 100f) * safeMax).roundToInt().coerceIn(0, safeMax)
    }

    fun maxAllowedVolumeIndex(capPercent: Int, maxIndex: Int): Int {
        val safeMax = maxIndex.coerceAtLeast(1)
        val clamped = capPercent.coerceIn(0, 100)
        return ((clamped * safeMax) / 100).coerceIn(0, safeMax)
    }

    fun volumeIndexToPercent(index: Int, maxIndex: Int): Int {
        val safeMax = maxIndex.coerceAtLeast(1)
        return ((index.coerceIn(0, safeMax) * 100f) / safeMax).roundToInt().coerceIn(0, 100)
    }
}
