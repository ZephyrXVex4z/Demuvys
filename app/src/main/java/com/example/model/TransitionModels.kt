package com.example.model

import androidx.compose.runtime.Immutable
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import org.json.JSONObject

/**
 * Modo de transición cuando el usuario cambia de canción manualmente
 * (Siguiente, Anterior, seleccionar pista o saltar en cola).
 */
enum class ManualTransitionMode(
    val key: String,
    val label: String,
    val description: String,
    val defaultFadeOutMs: Int,
    val defaultFadeInMs: Int
) {
    NONE(
        key = "none",
        label = "Ninguna",
        description = "Cambio inmediato sin atenuación entre pistas.",
        defaultFadeOutMs = 0,
        defaultFadeInMs = 0
    ),
    FADE(
        key = "fade",
        label = "Fundido (sale y entra)",
        description = "Desvanece suavemente la pista actual y entra la siguiente.",
        defaultFadeOutMs = 300,
        defaultFadeInMs = 300
    ),
    FAST_FADE(
        key = "fast",
        label = "Fundido rápido",
        description = "Transición breve (~150 ms) con respuesta inmediata.",
        defaultFadeOutMs = 150,
        defaultFadeInMs = 150
    ),
    CUSTOM(
        key = "custom",
        label = "Personalizada",
        description = "Configura por separado los milisegundos de salida y entrada.",
        defaultFadeOutMs = 450,
        defaultFadeInMs = 450
    );

    companion object {
        fun fromKey(raw: String?): ManualTransitionMode = when (raw?.trim()?.lowercase()) {
            "none", "ninguna", "off" -> NONE
            "fade", "fundido", "soft" -> FADE
            "fast", "fast_fade", "rapido", "rápido" -> FAST_FADE
            "custom", "personalizada" -> CUSTOM
            else -> FADE
        }
    }
}

/**
 * Comportamiento al terminar una canción de forma natural en la cola estándar.
 */
enum class NaturalTransitionMode(val key: String, val label: String) {
    OFF("off", "Desactivado"),
    SIMPLE_FADE("fade", "Fundido simple"),
    REAL_CROSSFADE("real", "Crossfade real (BETA)");

    companion object {
        fun fromKey(raw: String?): NaturalTransitionMode = when (raw?.trim()?.lowercase()) {
            "off", "none", "ninguna" -> OFF
            "fade", "simple", "simple_fade" -> SIMPLE_FADE
            "real", "crossfade", "real_crossfade" -> REAL_CROSSFADE
            else -> OFF
        }
    }
}

/**
 * Efecto DSP adicional aplicable durante la transición de un par en Playlists mixeadas.
 */
enum class MixTransitionEffect(val key: String, val label: String) {
    NONE("none", "Sin efecto"),
    FILTER("filter", "Filtro Sweep"),
    ECHO("echo", "Eco Out"),
    REVERB("reverb", "Reverb");

    companion object {
        fun fromKey(raw: String?): MixTransitionEffect = when (raw?.trim()?.lowercase()) {
            "filter", "filtro" -> FILTER
            "echo", "eco" -> ECHO
            "reverb", "reverberacion", "reverberación" -> REVERB
            else -> NONE
        }
    }
}

/**
 * Intensidad para la función BETA de Mezcla automática en playlists/colas.
 */
enum class AutoMixIntensity(
    val key: String,
    val label: String,
    val defaultMaxSeconds: Int,
    val description: String
) {
    SUBTLE("subtle", "Sutil", 5, "Fundidos suaves y transiciones breves sin efectos marcados."),
    NORMAL("normal", "Normal", 8, "Equilibrio entre crossfades armónicos, filtros suaves y cortes rítmicos."),
    PRONOUNCED("pronounced", "Marcada", 14, "Transiciones largas estilo club con filtro, eco y emparejamiento de tempo.");

    companion object {
        fun fromKey(raw: String?): AutoMixIntensity = when (raw?.trim()?.lowercase()) {
            "subtle", "sutil" -> SUBTLE
            "pronounced", "marcada", "club" -> PRONOUNCED
            else -> NORMAL
        }
    }
}

/**
 * Presets rápidos de transición entre un par de canciones (A -> B) en una playlist mixeada.
 */
enum class TransitionPresetKind(
    val key: String,
    val label: String,
    val type: MixTransitionType,
    val curve: MixTransitionCurve,
    val effect: MixTransitionEffect,
    val durationMs: Long,
    val beats: Float,
    val effectParam: Float,
    val matchBpm: Boolean
) {
    SMOOTH(
        key = "smooth",
        label = "Suave",
        type = MixTransitionType.CROSSFADE,
        curve = MixTransitionCurve.EQUAL_POWER,
        effect = MixTransitionEffect.NONE,
        durationMs = 8000L,
        beats = 16f,
        effectParam = 0.35f,
        matchBpm = true
    ),
    ENERGY(
        key = "energy",
        label = "Energía",
        type = MixTransitionType.FILTER,
        curve = MixTransitionCurve.S_CURVE,
        effect = MixTransitionEffect.FILTER,
        durationMs = 6000L,
        beats = 12f,
        effectParam = 0.65f,
        matchBpm = true
    ),
    CLUB(
        key = "club",
        label = "Club",
        type = MixTransitionType.CROSSFADE,
        curve = MixTransitionCurve.EQUAL_POWER,
        effect = MixTransitionEffect.ECHO,
        durationMs = 10_000L,
        beats = 24f,
        effectParam = 0.62f,
        matchBpm = true
    ),
    CHILL(
        key = "chill",
        label = "Chill",
        type = MixTransitionType.SIMPLE_FADE,
        curve = MixTransitionCurve.S_CURVE,
        effect = MixTransitionEffect.REVERB,
        durationMs = 5000L,
        beats = 8f,
        effectParam = 0.48f,
        matchBpm = false
    ),
    CLEAN_CUT(
        key = "clean_cut",
        label = "Corte limpio",
        type = MixTransitionType.CUT,
        curve = MixTransitionCurve.LINEAR,
        effect = MixTransitionEffect.NONE,
        durationMs = 1500L,
        beats = 4f,
        effectParam = 0.30f,
        matchBpm = true
    );

    companion object {
        fun fromKey(raw: String?): TransitionPresetKind =
            entries.find { it.key.equals(raw?.trim(), ignoreCase = true) } ?: SMOOTH
    }
}

/**
 * Preferencias de transición unificadas del reproductor (manual, natural y crossfade real BETA).
 */
@Immutable
data class TransitionSettings(
    val manualMode: ManualTransitionMode = ManualTransitionMode.FADE,
    val manualFadeOutMs: Int = 300,
    val manualFadeInMs: Int = 300,
    val manualCurve: MixTransitionCurve = MixTransitionCurve.EQUAL_POWER,
    val visualCoverTransitionEnabled: Boolean = true,
    val naturalMode: NaturalTransitionMode = NaturalTransitionMode.OFF,
    val realCrossfadeEnabled: Boolean = false,
    val realCrossfadeSeconds: Int = 6,
    val realCrossfadeOnManualSkip: Boolean = false,
    val realCrossfadeSkipIntroSilence: Boolean = true,
    val autoMixDefaultIntensity: AutoMixIntensity = AutoMixIntensity.NORMAL,
    val autoMixMaxSeconds: Int = 10
) {
    fun effectiveManualFadeOutMs(): Int = when (manualMode) {
        ManualTransitionMode.NONE -> 0
        ManualTransitionMode.FADE -> 300
        ManualTransitionMode.FAST_FADE -> 150
        ManualTransitionMode.CUSTOM -> manualFadeOutMs.coerceIn(50, 1500)
    }

    fun effectiveManualFadeInMs(): Int = when (manualMode) {
        ManualTransitionMode.NONE -> 0
        ManualTransitionMode.FADE -> 300
        ManualTransitionMode.FAST_FADE -> 150
        ManualTransitionMode.CUSTOM -> manualFadeInMs.coerceIn(50, 1500)
    }

    fun normalized(): TransitionSettings = copy(
        manualFadeOutMs = manualFadeOutMs.coerceIn(50, 1500),
        manualFadeInMs = manualFadeInMs.coerceIn(50, 1500),
        realCrossfadeSeconds = realCrossfadeSeconds.coerceIn(1, 12),
        autoMixMaxSeconds = autoMixMaxSeconds.coerceIn(2, 16)
    )
}

/**
 * Configuración persistente de transición entre un par consecutivo (A -> B) de una playlist mixeada.
 */
@Immutable
data class PlaylistTransitionPair(
    val id: Long = 0L,
    val playlistId: Long,
    val pairIndex: Int,
    val fromSongId: Long,
    val toSongId: Long,
    val transitionType: MixTransitionType = MixTransitionType.CROSSFADE,
    val transitionCurve: MixTransitionCurve = MixTransitionCurve.EQUAL_POWER,
    val effectType: MixTransitionEffect = MixTransitionEffect.NONE,
    val effectParam: Float = 0.55f,
    val useBeats: Boolean = true,
    val durationMs: Long = 6000L,
    val beats: Float = 16f,
    val cueOutMs: Long = 0L,
    val cueInMs: Long = 0L,
    val matchBpm: Boolean = true
) {
    fun resolvedDurationMs(fromBpm: Float, toBpm: Float, fromPlayableMs: Long): Long {
        val raw = if (useBeats && fromBpm > 20f) {
            val nextSafe = if (toBpm > 20f) toBpm else fromBpm
            val avg = ((fromBpm + nextSafe) / 2f).coerceIn(50f, 200f)
            ((60_000f / avg) * beats).toLong()
        } else {
            durationMs
        }
        val cap = (fromPlayableMs * 0.45f).toLong().coerceAtLeast(300L)
        return raw.coerceIn(300L, cap.coerceAtMost(24_000L))
    }
}

/**
 * Marca temporal de una transición sobre la línea de progreso completa de una playlist mixeada.
 */
@Immutable
data class MixedTimelineMarker(
    val pairIndex: Int,
    val startMsInMix: Long,
    val durationMs: Long,
    val fromTitle: String,
    val toTitle: String,
    val transitionType: MixTransitionType
)

/**
 * Estado observable en tiempo real del modo Reproductor de mezcla.
 */
@Immutable
data class MixedPlaybackUiState(
    val isActive: Boolean = false,
    val playlistId: Long = 0L,
    val playlistName: String = "",
    val songs: List<Song> = emptyList(),
    val transitions: List<PlaylistTransitionPair> = emptyList(),
    val currentSongIndex: Int = 0,
    val currentSong: Song? = null,
    val nextSong: Song? = null,
    val isPlaying: Boolean = false,
    val trackPositionMs: Long = 0L,
    val trackDurationMs: Long = 0L,
    val mixPositionMs: Long = 0L,
    val mixTotalDurationMs: Long = 0L,
    val isTransitioning: Boolean = false,
    val transitionProgress: Float = 0f,
    val activeTransitionType: MixTransitionType? = null,
    val activeTransitionLabel: String = "",
    val markers: List<MixedTimelineMarker> = emptyList(),
    val tempoMatchRatio: Float = 1.0f,
    val errorMessage: String? = null
)

object TransitionSettingsCodec {
    fun encode(s: TransitionSettings): String {
        val norm = s.normalized()
        return JSONObject().apply {
            put("manualMode", norm.manualMode.key)
            put("manualFadeOutMs", norm.manualFadeOutMs)
            put("manualFadeInMs", norm.manualFadeInMs)
            put("manualCurve", norm.manualCurve.key)
            put("visualCoverTransitionEnabled", norm.visualCoverTransitionEnabled)
            put("naturalMode", norm.naturalMode.key)
            put("realCrossfadeEnabled", norm.realCrossfadeEnabled)
            put("realCrossfadeSeconds", norm.realCrossfadeSeconds)
            put("realCrossfadeOnManualSkip", norm.realCrossfadeOnManualSkip)
            put("realCrossfadeSkipIntroSilence", norm.realCrossfadeSkipIntroSilence)
            put("autoMixDefaultIntensity", norm.autoMixDefaultIntensity.key)
            put("autoMixMaxSeconds", norm.autoMixMaxSeconds)
        }.toString()
    }

    fun decode(rawJson: String?): TransitionSettings {
        if (rawJson.isNullOrBlank()) return TransitionSettings()
        return runCatching {
            val obj = JSONObject(rawJson)
            val realOn = obj.optBoolean("realCrossfadeEnabled", false)
            val natural = NaturalTransitionMode.fromKey(obj.optString("naturalMode", ""))
                .let { parsed ->
                    if (realOn && parsed == NaturalTransitionMode.OFF) NaturalTransitionMode.REAL_CROSSFADE
                    else parsed
                }
            TransitionSettings(
                manualMode = ManualTransitionMode.fromKey(obj.optString("manualMode", ManualTransitionMode.FADE.key)),
                manualFadeOutMs = obj.optInt("manualFadeOutMs", 300).coerceIn(50, 1500),
                manualFadeInMs = obj.optInt("manualFadeInMs", 300).coerceIn(50, 1500),
                manualCurve = MixTransitionCurve.fromKey(obj.optString("manualCurve", MixTransitionCurve.EQUAL_POWER.key)),
                visualCoverTransitionEnabled = obj.optBoolean("visualCoverTransitionEnabled", true),
                naturalMode = natural,
                realCrossfadeEnabled = realOn || natural == NaturalTransitionMode.REAL_CROSSFADE,
                realCrossfadeSeconds = obj.optInt("realCrossfadeSeconds", 6).coerceIn(1, 12),
                realCrossfadeOnManualSkip = obj.optBoolean("realCrossfadeOnManualSkip", false),
                realCrossfadeSkipIntroSilence = obj.optBoolean("realCrossfadeSkipIntroSilence", true),
                autoMixDefaultIntensity = AutoMixIntensity.fromKey(
                    obj.optString("autoMixDefaultIntensity", AutoMixIntensity.NORMAL.key)
                ),
                autoMixMaxSeconds = obj.optInt("autoMixMaxSeconds", 10).coerceIn(2, 16)
            ).normalized()
        }.getOrDefault(TransitionSettings())
    }
}
