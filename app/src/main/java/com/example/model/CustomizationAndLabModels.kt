package com.example.model

import org.json.JSONArray
import org.json.JSONObject

// ==========================================
// 1. Personalización avanzada (Waveform, Gestos, Swipe, Fondos, Tema Portada)
// ==========================================

enum class WaveformStyle(val key: String, val label: String) {
    BARS("bars", "Barras"),
    MIRRORED("mirrored", "Espejo simétrico"),
    LINE("line", "Línea continua"),
    DOTS("dots", "Puntos");

    companion object {
        fun fromKey(key: String): WaveformStyle =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: BARS
    }
}

data class WaveformConfig(
    val style: WaveformStyle = WaveformStyle.BARS,
    val barCount: Int = 52,
    val roundnessPercent: Int = 100,
    val glowEnabled: Boolean = true
)

data class PlayerGesturesConfig(
    val horizontalSwipeChangeTrack: Boolean = true,
    val doubleTapSeekEnabled: Boolean = true,
    val doubleTapSeekSeconds: Int = 10,
    val verticalSwipeCloseOrLyrics: Boolean = true
)

enum class SongSwipeAction(val key: String, val label: String) {
    NONE("none", "Desactivado"),
    FAVORITE("favorite", "Favorito"),
    PLAY_NEXT("play_next", "Reproducir siguiente"),
    ADD_TO_QUEUE("add_to_queue", "Añadir a cola"),
    ADD_TO_PLAYLIST("add_to_playlist", "Añadir a playlist"),
    TOGGLE_SINGLE("toggle_single", "Marcar/desmarcar Sencillo");

    companion object {
        fun fromKey(key: String): SongSwipeAction =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: NONE
    }
}

enum class PlayerBackgroundMode(val key: String, val label: String) {
    THEME_DEFAULT("theme", "Tema de la app"),
    COVER_GRADIENT("cover_gradient", "Degradado de portada"),
    COVER_BLUR("cover_blur", "Portada difuminada"),
    CUSTOM_SOLID("solid", "Color sólido"),
    CUSTOM_IMAGE("image", "Imagen personalizada"),
    AURORA_MESH("aurora", "Aurora dinámica");

    companion object {
        fun fromKey(key: String): PlayerBackgroundMode =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: COVER_GRADIENT
    }
}

enum class CavaColorMode(val key: String, val label: String) {
    SOLID("solid", "Color sólido"),
    GRADIENT("gradient", "Degradado"),
    ALBUM("album", "Portada del álbum"),
    CUSTOM("custom", "Acento personalizado");

    companion object {
        fun fromKey(key: String): CavaColorMode =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: GRADIENT
    }
}

data class CavaVisualizerConfig(
    val enabledInPlayer: Boolean = false,
    val useAsPlayerBackground: Boolean = false,
    val barCount: Int = 32,
    val barThicknessDp: Float = 6f,
    val barSpacingDp: Float = 3f,
    val cornerRadiusDp: Float = 4f,
    val mirrorMode: Boolean = false,
    val colorMode: CavaColorMode = CavaColorMode.GRADIENT,
    val solidColorHex: String = "#00E5FF",
    val gradientStartHex: String = "#00E5FF",
    val gradientEndHex: String = "#7C4DFF",
    val sensitivity: Float = 1.25f,
    val smoothing: Float = 0.72f
)

data class PersonalizationSettings(
    val waveform: WaveformConfig = WaveformConfig(),
    val gestures: PlayerGesturesConfig = PlayerGesturesConfig(),
    val songSwipeLeftAction: SongSwipeAction = SongSwipeAction.ADD_TO_QUEUE,
    val songSwipeRightAction: SongSwipeAction = SongSwipeAction.FAVORITE,
    val playerBackgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.COVER_GRADIENT,
    val playerBackgroundHex: String = "#0E1322",
    val playerBackgroundImagePath: String = "",
    val playerBackgroundOpacity: Float = 0.65f,
    val coverBasedThemeEnabled: Boolean = false,
    val cava: CavaVisualizerConfig = CavaVisualizerConfig()
)

// ==========================================
// 2. Demuvys Lab (Experimental: LUFS, Convolver IR, Nuevos Visualizadores)
// ==========================================

enum class ExperimentalVisualizerStyle(val key: String, val label: String) {
    SPECTRUM("spectrum", "Espectro clásico"),
    CAVA("cava", "CAVA Barras"),
    OSCILLOSCOPE("oscilloscope", "Osciloscopio PCM"),
    RADIAL("radial", "Halo Radial"),
    DUAL_MIRROR("dual_mirror", "Espejo Dual"),
    VU_LUFS("vu_lufs", "Medidor VU + LUFS");

    companion object {
        fun fromKey(key: String): ExperimentalVisualizerStyle =
            entries.find { it.key.equals(key.trim(), ignoreCase = true) } ?: SPECTRUM
    }
}

enum class PerformanceMode(val key: String, val label: String, val description: String) {
    AUTO("auto", "Automático", "Ajusta efectos si JankStats detecta tirones sostenidos"),
    MAX("max", "Máximo", "Todos los efectos visuales y 60 fps sin degradación"),
    BALANCED("balanced", "Equilibrado", "Blur ligero y animaciones fluidas de bajo coste"),
    LOW("low", "Fluidez extrema", "Minimiza blur, brillo y partículas para máxima estabilidad");

    companion object {
        fun fromKey(key: String?): PerformanceMode = when (key?.trim()?.lowercase()) {
            "max", "alto", "high" -> MAX
            "balanced", "equilibrado", "normal" -> BALANCED
            "low", "bajo", "fluidez", "min" -> LOW
            else -> AUTO
        }
    }
}

data class ZephyrLabSettings(
    val lufsAnalysisEnabled: Boolean = false,
    val convolverEnabled: Boolean = false,
    val convolverIrUri: String = "",
    val convolverIrName: String = "Sin archivo IR",
    val convolverMixPercent: Int = 35,
    val convolverPreampDb: Float = 0f,
    val experimentalVisualizerStyle: ExperimentalVisualizerStyle = ExperimentalVisualizerStyle.SPECTRUM,
    val lyricsFpsMeterEnabled: Boolean = false,
    val lyricsDebugOverlayEnabled: Boolean = false,
    val perfMonitorEnabled: Boolean = false,
    val performanceMode: PerformanceMode = PerformanceMode.AUTO,
    val debugInsetsOverlayEnabled: Boolean = false
)

data class LufsTelemetry(
    val momentaryLufs: Float = -70f,
    val shortTermLufs: Float = -70f,
    val integratedLufs: Float = -70f,
    val truePeakDbTp: Float = -70f,
    val leftPeak: Float = 0f,
    val rightPeak: Float = 0f,
    val leftRms: Float = 0f,
    val rightRms: Float = 0f,
    val convolverActive: Boolean = false,
    val irSampleCount: Int = 0,
    val irSampleRateHz: Int = 0
)

// ==========================================
// 3. Explorador de Archivos: Recientes
// ==========================================

data class ExplorerRecentEntry(
    val uri: String,
    val displayName: String,
    val extension: String,
    val sizeBytes: Long,
    val folderLabel: String,
    val openedAt: Long = System.currentTimeMillis(),
    val isFromLibrary: Boolean = false
)

// ==========================================
// Codecs JSON Offline para DataStore y Backup
// ==========================================

object CustomizationAndLabCodec {

    fun encodePersonalization(p: PersonalizationSettings): JSONObject = JSONObject().apply {
        put("waveformStyle", p.waveform.style.key)
        put("waveformBarCount", p.waveform.barCount)
        put("waveformRoundness", p.waveform.roundnessPercent)
        put("waveformGlow", p.waveform.glowEnabled)
        put("gestureSwipeTrack", p.gestures.horizontalSwipeChangeTrack)
        put("gestureDoubleTapEnabled", p.gestures.doubleTapSeekEnabled)
        put("gestureDoubleTapSec", p.gestures.doubleTapSeekSeconds)
        put("gestureVertical", p.gestures.verticalSwipeCloseOrLyrics)
        put("songSwipeLeft", p.songSwipeLeftAction.key)
        put("songSwipeRight", p.songSwipeRightAction.key)
        put("bgMode", p.playerBackgroundMode.key)
        put("bgHex", p.playerBackgroundHex)
        put("bgImagePath", p.playerBackgroundImagePath)
        put("bgOpacity", p.playerBackgroundOpacity.toDouble())
        put("coverBasedThemeEnabled", p.coverBasedThemeEnabled)
        put("cavaEnabledInPlayer", p.cava.enabledInPlayer)
        put("cavaAsBackground", p.cava.useAsPlayerBackground)
        put("cavaBarCount", p.cava.barCount)
        put("cavaBarThicknessDp", p.cava.barThicknessDp.toDouble())
        put("cavaBarSpacingDp", p.cava.barSpacingDp.toDouble())
        put("cavaCornerRadiusDp", p.cava.cornerRadiusDp.toDouble())
        put("cavaMirrorMode", p.cava.mirrorMode)
        put("cavaColorMode", p.cava.colorMode.key)
        put("cavaSolidColorHex", p.cava.solidColorHex)
        put("cavaGradientStartHex", p.cava.gradientStartHex)
        put("cavaGradientEndHex", p.cava.gradientEndHex)
        put("cavaSensitivity", p.cava.sensitivity.toDouble())
        put("cavaSmoothing", p.cava.smoothing.toDouble())
    }

    fun decodePersonalization(obj: JSONObject?): PersonalizationSettings {
        if (obj == null) return PersonalizationSettings()
        return PersonalizationSettings(
            waveform = WaveformConfig(
                style = WaveformStyle.fromKey(obj.optString("waveformStyle", "bars")),
                barCount = obj.optInt("waveformBarCount", 52).coerceIn(24, 88),
                roundnessPercent = obj.optInt("waveformRoundness", 100).coerceIn(0, 100),
                glowEnabled = obj.optBoolean("waveformGlow", true)
            ),
            gestures = PlayerGesturesConfig(
                horizontalSwipeChangeTrack = obj.optBoolean("gestureSwipeTrack", true),
                doubleTapSeekEnabled = obj.optBoolean("gestureDoubleTapEnabled", true),
                doubleTapSeekSeconds = obj.optInt("gestureDoubleTapSec", 10).coerceIn(5, 30),
                verticalSwipeCloseOrLyrics = obj.optBoolean("gestureVertical", true)
            ),
            songSwipeLeftAction = SongSwipeAction.fromKey(obj.optString("songSwipeLeft", "add_to_queue")),
            songSwipeRightAction = SongSwipeAction.fromKey(obj.optString("songSwipeRight", "favorite")),
            playerBackgroundMode = PlayerBackgroundMode.fromKey(obj.optString("bgMode", "cover_gradient")),
            playerBackgroundHex = obj.optString("bgHex", "#0E1322"),
            playerBackgroundImagePath = obj.optString("bgImagePath", ""),
            playerBackgroundOpacity = obj.optDouble("bgOpacity", 0.65).toFloat().coerceIn(0.15f, 1.0f),
            coverBasedThemeEnabled = obj.optBoolean("coverBasedThemeEnabled", false),
            cava = CavaVisualizerConfig(
                enabledInPlayer = obj.optBoolean("cavaEnabledInPlayer", false),
                useAsPlayerBackground = obj.optBoolean("cavaAsBackground", false),
                barCount = obj.optInt("cavaBarCount", 32).coerceIn(8, 64),
                barThicknessDp = obj.optDouble("cavaBarThicknessDp", 6.0).toFloat().coerceIn(2f, 18f),
                barSpacingDp = obj.optDouble("cavaBarSpacingDp", 3.0).toFloat().coerceIn(0f, 12f),
                cornerRadiusDp = obj.optDouble("cavaCornerRadiusDp", 4.0).toFloat().coerceIn(0f, 16f),
                mirrorMode = obj.optBoolean("cavaMirrorMode", false),
                colorMode = CavaColorMode.fromKey(obj.optString("cavaColorMode", "gradient")),
                solidColorHex = obj.optString("cavaSolidColorHex", "#00E5FF"),
                gradientStartHex = obj.optString("cavaGradientStartHex", "#00E5FF"),
                gradientEndHex = obj.optString("cavaGradientEndHex", "#7C4DFF"),
                sensitivity = obj.optDouble("cavaSensitivity", 1.25).toFloat().coerceIn(0.3f, 3.0f),
                smoothing = obj.optDouble("cavaSmoothing", 0.72).toFloat().coerceIn(0.0f, 0.95f)
            )
        )
    }

    fun encodeLab(l: ZephyrLabSettings): JSONObject = JSONObject().apply {
        put("lufsAnalysisEnabled", l.lufsAnalysisEnabled)
        put("convolverEnabled", l.convolverEnabled)
        put("convolverIrUri", l.convolverIrUri)
        put("convolverIrName", l.convolverIrName)
        put("convolverMixPercent", l.convolverMixPercent)
        put("convolverPreampDb", l.convolverPreampDb.toDouble())
        put("experimentalVisualizerStyle", l.experimentalVisualizerStyle.key)
        put("lyricsFpsMeterEnabled", l.lyricsFpsMeterEnabled)
        put("lyricsDebugOverlayEnabled", l.lyricsDebugOverlayEnabled)
        put("perfMonitorEnabled", l.perfMonitorEnabled)
        put("performanceMode", l.performanceMode.key)
        put("debugInsetsOverlayEnabled", l.debugInsetsOverlayEnabled)
    }

    fun decodeLab(obj: JSONObject?): ZephyrLabSettings {
        if (obj == null) return ZephyrLabSettings()
        return ZephyrLabSettings(
            lufsAnalysisEnabled = obj.optBoolean("lufsAnalysisEnabled", false),
            convolverEnabled = obj.optBoolean("convolverEnabled", false),
            convolverIrUri = obj.optString("convolverIrUri", ""),
            convolverIrName = obj.optString("convolverIrName", "Sin archivo IR"),
            convolverMixPercent = obj.optInt("convolverMixPercent", 35).coerceIn(0, 100),
            convolverPreampDb = obj.optDouble("convolverPreampDb", 0.0).toFloat().coerceIn(-12f, 12f),
            experimentalVisualizerStyle = ExperimentalVisualizerStyle.fromKey(
                obj.optString("experimentalVisualizerStyle", "spectrum")
            ),
            lyricsFpsMeterEnabled = obj.optBoolean("lyricsFpsMeterEnabled", false),
            lyricsDebugOverlayEnabled = obj.optBoolean("lyricsDebugOverlayEnabled", false),
            perfMonitorEnabled = obj.optBoolean("perfMonitorEnabled", false),
            performanceMode = PerformanceMode.fromKey(obj.optString("performanceMode", "auto")),
            debugInsetsOverlayEnabled = obj.optBoolean("debugInsetsOverlayEnabled", false)
        )
    }

    fun encodeRecents(entries: List<ExplorerRecentEntry>): String {
        val arr = JSONArray()
        entries.take(40).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("uri", e.uri)
                    put("displayName", e.displayName)
                    put("extension", e.extension)
                    put("sizeBytes", e.sizeBytes)
                    put("folderLabel", e.folderLabel)
                    put("openedAt", e.openedAt)
                    put("isFromLibrary", e.isFromLibrary)
                }
            )
        }
        return arr.toString()
    }

    fun decodeRecents(rawJson: String?): List<ExplorerRecentEntry> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val list = mutableListOf<ExplorerRecentEntry>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val uri = obj.optString("uri")
                val name = obj.optString("displayName")
                if (uri.isBlank() || name.isBlank()) continue
                list += ExplorerRecentEntry(
                    uri = uri,
                    displayName = name,
                    extension = obj.optString("extension", ""),
                    sizeBytes = obj.optLong("sizeBytes", 0L),
                    folderLabel = obj.optString("folderLabel", "Externo"),
                    openedAt = obj.optLong("openedAt", 0L),
                    isFromLibrary = obj.optBoolean("isFromLibrary", false)
                )
            }
        }
        return list
    }

    fun encodeAliases(aliases: Map<String, String>): String {
        val obj = JSONObject()
        aliases.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) obj.put(k.trim(), v.trim())
        }
        return obj.toString()
    }

    fun decodeAliases(rawJson: String?): Map<String, String> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        runCatching {
            val obj = JSONObject(rawJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) map[k] = v
            }
        }
        return map
    }
}
