package com.example.audio

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import androidx.annotation.VisibleForTesting

/**
 * Inspector de códecs nativos de audio disponibles en el dispositivo mediante `MediaCodecList`.
 * Permite decidir si ALAC requiere el decodificador integrado en Kotlin y verificar soporte
 * de perfiles AAC (HE-AAC v2 / xHE-AAC) o Dolby (E-AC-3, AC-3, AC-4).
 */
object DeviceAudioCodecInspector {

    @Volatile
    @VisibleForTesting
    internal var testCodecProvider: (() -> List<CodecSnapshot>)? = null

    data class CodecSnapshot(
        val name: String,
        val isEncoder: Boolean,
        val supportedTypes: List<String>,
        val aacProfiles: Set<Int> = emptySet(),
        val supportedSampleRates: IntRange? = null
    )

    private fun readDeviceCodecs(): List<CodecSnapshot> {
        testCodecProvider?.let { return it() }
        return runCatching {
            val list = MediaCodecList(MediaCodecList.ALL_CODECS)
            list.codecInfos.map { info ->
                val aacProfiles = mutableSetOf<Int>()
                var sampleRange: IntRange? = null
                info.supportedTypes.forEach { mime ->
                    if (mime.equals("audio/mp4a-latm", ignoreCase = true) && !info.isEncoder) {
                        runCatching {
                            val caps = info.getCapabilitiesForType(mime)
                            caps.profileLevels?.forEach { pl -> aacProfiles += pl.profile }
                            caps.audioCapabilities?.supportedSampleRateRanges?.firstOrNull()?.let { r ->
                                sampleRange = r.lower..r.upper
                            }
                        }
                    }
                }
                CodecSnapshot(
                    name = info.name,
                    isEncoder = info.isEncoder,
                    supportedTypes = info.supportedTypes.toList(),
                    aacProfiles = aacProfiles,
                    supportedSampleRates = sampleRange
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Comprueba con MediaCodecList si existe algún decodificador nativo de Android para `audio/alac`.
     */
    fun hasNativeAlacDecoder(): Boolean = hasDecoderForMime("audio/alac")

    fun nativeAlacDecoderNames(): List<String> =
        readDeviceCodecs()
            .filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals("audio/alac", ignoreCase = true) } }
            .map { it.name }

    fun hasDecoderForMime(mimeType: String): Boolean {
        val target = mimeType.trim().lowercase()
        if (target.isEmpty()) return false
        return readDeviceCodecs().any { codec ->
            !codec.isEncoder && codec.supportedTypes.any { it.equals(target, ignoreCase = true) }
        }
    }

    /**
     * Evalúa si el dispositivo declara soporte en MediaCodecList para un AudioObjectType AAC concreto:
     * - AOT 2 (AAC-LC)
     * - AOT 5 (HE-AAC / SBR)
     * - AOT 29 (HE-AAC v2 / PS)
     * - AOT 42 (xHE-AAC / USAC)
     */
    fun isAacObjectTypeSupported(audioObjectType: Int, sampleRateHz: Int): Boolean {
        if (audioObjectType <= 0) return true
        val aacCodecs = readDeviceCodecs().filter { codec ->
            !codec.isEncoder && codec.supportedTypes.any { it.equals("audio/mp4a-latm", ignoreCase = true) }
        }
        // En entornos sin MediaCodecList (p. ej. JVM unit tests sin shadows), no bloqueamos AAC estándar.
        if (aacCodecs.isEmpty()) {
            return audioObjectType in setOf(2, 5, 29)
        }
        val profileOk = aacCodecs.any { codec ->
            val profiles = codec.aacProfiles
            if (profiles.isEmpty()) {
                audioObjectType in setOf(2, 5, 29)
            } else {
                when (audioObjectType) {
                    42 -> MediaCodecInfo.CodecProfileLevel.AACObjectXHE in profiles
                    29 -> MediaCodecInfo.CodecProfileLevel.AACObjectHE_PS in profiles
                    5 -> MediaCodecInfo.CodecProfileLevel.AACObjectHE in profiles ||
                        MediaCodecInfo.CodecProfileLevel.AACObjectHE_PS in profiles
                    2 -> MediaCodecInfo.CodecProfileLevel.AACObjectLC in profiles
                    else -> audioObjectType in profiles
                }
            }
        }
        if (!profileOk) return false
        if (sampleRateHz > 0) {
            val anyRateMatch = aacCodecs.any { codec ->
                val range = codec.supportedSampleRates ?: return@any true
                sampleRateHz in range
            }
            if (!anyRateMatch) return false
        }
        return true
    }
}
