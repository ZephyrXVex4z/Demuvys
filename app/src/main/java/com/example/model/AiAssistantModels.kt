// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.model

import androidx.compose.runtime.Immutable
import com.example.ui.orbs.OrbState
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val AI_CONSENT_DISCLOSURE =
    "Tu clave se guarda solo en este teléfono. El uso de la IA lo cobra tu proveedor a tu cuenta. MuZicBit no recibe tus datos."

const val AI_GEMINI_FREE_TIER_NOTICE =
    "En el nivel gratuito de Google, tus consultas pueden usarse para mejorar sus productos."

const val AI_PRIVACY_WHAT_IS_SENT =
    "Se envía al proveedor elegido: nombres de artistas, álbumes y géneros de tu catálogo (sin rutas ni nombres de archivo) y tus mensajes en este chat. Las estadísticas de escucha solo se incluyen si activas el interruptor correspondiente."

const val AI_PRIVACY_WHAT_IS_NEVER_SENT =
    "Nunca se envía: rutas de archivos, URIs de almacenamiento, nombres de archivo, carpetas, comentarios de etiquetas ni tu clave API a otros servidores."

const val AI_BETA_WARNING_MESSAGE =
    "El Asistente IA está en fase BETA. Solo responde con JSON validado y requiere tu propia clave API y activación explícita de red."

enum class AiProviderType(
    val key: String,
    val displayName: String,
    val defaultEndpointUrl: String,
    val defaultModel: String,
    val keyHelpUrl: String,
    val hostHint: String,
    val setupSteps: List<String>
) {
    DEEPSEEK(
        key = "deepseek",
        displayName = "DeepSeek",
        defaultEndpointUrl = "https://api.deepseek.com/chat/completions",
        defaultModel = "deepseek-flash",
        keyHelpUrl = "https://platform.deepseek.com/",
        hostHint = "api.deepseek.com",
        setupSteps = listOf(
            "1. Abre platform.deepseek.com e inicia sesión.",
            "2. Ve a 'API Keys' y crea una nueva clave.",
            "3. Cópiala y pégala abajo (solo se guardará cifrada en este teléfono)."
        )
    ),
    GEMINI(
        key = "gemini",
        displayName = "Google Gemini",
        defaultEndpointUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-3.5-flash-lite",
        keyHelpUrl = "https://aistudio.google.com/apikey",
        hostHint = "generativelanguage.googleapis.com",
        setupSteps = listOf(
            "1. Abre aistudio.google.com/apikey con tu cuenta de Google.",
            "2. Pulsa 'Create API key' y copia la clave generada.",
            "3. Pégala abajo y pulsa 'Probar conexión'."
        )
    ),
    CUSTOM(
        key = "custom",
        displayName = "Personalizado (OpenAI)",
        defaultEndpointUrl = "",
        defaultModel = "",
        keyHelpUrl = "",
        hostHint = "Servidor HTTPS compatible con /v1/chat/completions",
        setupSteps = listOf(
            "1. Introduce la URL HTTPS de tu endpoint compatible con OpenAI (ej. https://ejemplo.com/v1/chat/completions).",
            "2. Escribe el identificador exacto del modelo.",
            "3. Pega tu clave API y verifica la conexión."
        )
    );

    companion object {
        fun fromKey(raw: String?): AiProviderType {
            val clean = raw?.trim()?.lowercase(Locale.ROOT) ?: return DEEPSEEK
            return entries.find { it.key == clean } ?: DEEPSEEK
        }
    }
}

enum class AiCatalogDetailMode(
    val key: String,
    val label: String,
    val description: String
) {
    COMPACT(
        key = "compact",
        label = "Compacto",
        description = "Envía solo géneros, artistas y álbumes (recomendado, mínimo consumo de tokens)."
    ),
    WITH_SONGS(
        key = "with_songs",
        label = "Con canciones",
        description = "Incluye títulos de canciones dentro del límite de tokens; vuelve a Compacto si lo supera."
    );

    companion object {
        fun fromKey(raw: String?): AiCatalogDetailMode {
            val clean = raw?.trim()?.lowercase(Locale.ROOT) ?: return COMPACT
            return entries.find { it.key == clean } ?: COMPACT
        }
    }
}

enum class AiTokenDisplayMode(
    val key: String,
    val label: String
) {
    NEVER("never", "Nunca"),
    ON_TAP("on_tap", "Al tocar"),
    ALWAYS("always", "Siempre");

    companion object {
        fun fromKey(raw: String?): AiTokenDisplayMode {
            val clean = raw?.trim()?.lowercase(Locale.ROOT) ?: return ON_TAP
            return entries.find { it.key == clean } ?: ON_TAP
        }
    }
}

@Immutable
data class AiPricingConfig(
    val inputCachedUsdPer1M: Double,
    val inputUncachedUsdPer1M: Double,
    val outputUsdPer1M: Double
) {
    fun estimateCostUsd(
        uncachedInputTokens: Long,
        cachedInputTokens: Long,
        outputTokens: Long
    ): Double {
        val safeUncached = uncachedInputTokens.coerceAtLeast(0L)
        val safeCached = cachedInputTokens.coerceAtLeast(0L)
        val safeOutput = outputTokens.coerceAtLeast(0L)
        return (safeUncached / 1_000_000.0) * inputUncachedUsdPer1M.coerceAtLeast(0.0) +
            (safeCached / 1_000_000.0) * inputCachedUsdPer1M.coerceAtLeast(0.0) +
            (safeOutput / 1_000_000.0) * outputUsdPer1M.coerceAtLeast(0.0)
    }

    fun sanitized(): AiPricingConfig = AiPricingConfig(
        inputCachedUsdPer1M = inputCachedUsdPer1M.coerceIn(0.0, 500.0),
        inputUncachedUsdPer1M = inputUncachedUsdPer1M.coerceIn(0.0, 500.0),
        outputUsdPer1M = outputUsdPer1M.coerceIn(0.0, 1000.0)
    )

    companion object {
        fun defaultFor(provider: AiProviderType): AiPricingConfig = when (provider) {
            AiProviderType.DEEPSEEK -> AiPricingConfig(
                inputCachedUsdPer1M = 0.028,
                inputUncachedUsdPer1M = 0.28,
                outputUsdPer1M = 0.42
            )
            AiProviderType.GEMINI -> AiPricingConfig(
                inputCachedUsdPer1M = 0.02,
                inputUncachedUsdPer1M = 0.10,
                outputUsdPer1M = 0.40
            )
            AiProviderType.CUSTOM -> AiPricingConfig(
                inputCachedUsdPer1M = 0.10,
                inputUncachedUsdPer1M = 0.50,
                outputUsdPer1M = 1.50
            )
        }
    }
}

@Immutable
data class AiAssistantSettings(
    val enabled: Boolean = false,
    val networkEnabled: Boolean = false,
    val consentAccepted: Boolean = false,
    val wizardCompleted: Boolean = false,
    val shareListeningStats: Boolean = false,
    val providerType: AiProviderType = AiProviderType.DEEPSEEK,
    val deepSeekModel: String = AiProviderType.DEEPSEEK.defaultModel,
    val geminiModel: String = AiProviderType.GEMINI.defaultModel,
    val customBaseUrl: String = "",
    val customModel: String = "",
    val catalogDetailMode: AiCatalogDetailMode = AiCatalogDetailMode.COMPACT,
    val maxContextArtists: Int = 300,
    val maxContextAlbums: Int = 400,
    val maxContextTokensEstimate: Int = 18_000,
    val maxResponseTokens: Int = 1000,
    val dailyMessageLimit: Int = 50,
    val monthlyBudgetUsd: Double = 5.0,
    val extraRequestJson: String = "",
    val orbEnabled: Boolean = true,
    val assistantName: String = "Asistente",
    val processDisplayMode: AiProcessDisplayMode = AiProcessDisplayMode.FULL_LIST,
    val tokenDisplayMode: AiTokenDisplayMode = AiTokenDisplayMode.ON_TAP,
    val chatStyle: AiChatStyle = AiChatStyle.MODERN,
    val typingSpeed: AiTypingSpeed = AiTypingSpeed.NORMAL,
    val streamingEnabled: Boolean = false,
    val appearance: AiChatAppearance = AiChatAppearance(),
    val deepSeekPricing: AiPricingConfig = AiPricingConfig.defaultFor(AiProviderType.DEEPSEEK),
    val geminiPricing: AiPricingConfig = AiPricingConfig.defaultFor(AiProviderType.GEMINI),
    val customPricing: AiPricingConfig = AiPricingConfig.defaultFor(AiProviderType.CUSTOM)
) {
    fun activeModel(): String = when (providerType) {
        AiProviderType.DEEPSEEK -> deepSeekModel.trim().ifBlank { AiProviderType.DEEPSEEK.defaultModel }
        AiProviderType.GEMINI -> geminiModel.trim().ifBlank { AiProviderType.GEMINI.defaultModel }
        AiProviderType.CUSTOM -> customModel.trim()
    }

    fun activePricing(): AiPricingConfig = when (providerType) {
        AiProviderType.DEEPSEEK -> deepSeekPricing
        AiProviderType.GEMINI -> geminiPricing
        AiProviderType.CUSTOM -> customPricing
    }

    fun resolvedHttpsEndpoint(): String? = when (providerType) {
        AiProviderType.DEEPSEEK -> AiEndpointValidator.normalizeHttpsEndpoint(
            AiProviderType.DEEPSEEK.defaultEndpointUrl
        )
        AiProviderType.GEMINI -> {
            val cleanModel = activeModel().replace(Regex("[^a-zA-Z0-9._-]"), "")
            if (cleanModel.isBlank()) null
            else AiEndpointValidator.normalizeHttpsEndpoint(
                "${AiProviderType.GEMINI.defaultEndpointUrl}/models/$cleanModel:generateContent"
            )
        }
        AiProviderType.CUSTOM -> AiEndpointValidator.normalizeOpenAiChatUrl(customBaseUrl)
    }

    fun resolvedHost(): String? = resolvedHttpsEndpoint()?.let { endpoint ->
        runCatching { URI(endpoint).host?.trim()?.lowercase(Locale.US) }.getOrNull()
    }

    val isNetworkOperational: Boolean
        get() = enabled && networkEnabled && consentAccepted

    fun normalized(): AiAssistantSettings = copy(
        deepSeekModel = deepSeekModel.trim().ifBlank { AiProviderType.DEEPSEEK.defaultModel },
        geminiModel = geminiModel.trim().ifBlank { AiProviderType.GEMINI.defaultModel },
        customBaseUrl = customBaseUrl.trim(),
        customModel = customModel.trim(),
        maxContextArtists = maxContextArtists.coerceIn(20, 1000),
        maxContextAlbums = maxContextAlbums.coerceIn(20, 1500),
        maxContextTokensEstimate = maxContextTokensEstimate.coerceIn(1500, 64_000),
        maxResponseTokens = maxResponseTokens.coerceIn(150, 4096),
        dailyMessageLimit = dailyMessageLimit.coerceIn(1, 500),
        monthlyBudgetUsd = monthlyBudgetUsd.coerceIn(0.0, 500.0),
        extraRequestJson = extraRequestJson.trim(),
        assistantName = assistantName.trim().ifBlank { "Asistente" }.take(32),
        appearance = appearance.normalized(),
        deepSeekPricing = deepSeekPricing.sanitized(),
        geminiPricing = geminiPricing.sanitized(),
        customPricing = customPricing.sanitized()
    )
}

object AiEndpointValidator {
    fun normalizeHttpsEndpoint(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) return null
        if (trimmed.contains('\\')) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        val host = uri.host?.trim()?.trimEnd('.')?.lowercase(Locale.US) ?: return null
        if (host.isEmpty() || host.contains("..")) return null
        if (uri.rawAuthority.isNullOrBlank()) return null
        return trimmed
    }

    fun normalizeOpenAiChatUrl(raw: String?): String? {
        val normalized = normalizeHttpsEndpoint(raw) ?: return null
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return when {
            path.endsWith("/chat/completions") -> normalized
            path.endsWith("/v1") -> normalized.trimEnd('/') + "/chat/completions"
            path.isEmpty() -> normalized.trimEnd('/') + "/v1/chat/completions"
            else -> normalized
        }
    }
}

object AiAssistantSettingsCodec {
    private fun encodePricing(p: AiPricingConfig): JSONObject = JSONObject().apply {
        put("inputCachedUsdPer1M", p.inputCachedUsdPer1M)
        put("inputUncachedUsdPer1M", p.inputUncachedUsdPer1M)
        put("outputUsdPer1M", p.outputUsdPer1M)
    }

    private fun decodePricing(obj: JSONObject?, fallback: AiPricingConfig): AiPricingConfig {
        if (obj == null) return fallback
        return AiPricingConfig(
            inputCachedUsdPer1M = obj.optDouble("inputCachedUsdPer1M", fallback.inputCachedUsdPer1M),
            inputUncachedUsdPer1M = obj.optDouble("inputUncachedUsdPer1M", fallback.inputUncachedUsdPer1M),
            outputUsdPer1M = obj.optDouble("outputUsdPer1M", fallback.outputUsdPer1M)
        ).sanitized()
    }

    fun encode(s: AiAssistantSettings): JSONObject = JSONObject().apply {
        val clean = s.normalized()
        put("enabled", clean.enabled)
        put("networkEnabled", clean.networkEnabled)
        put("consentAccepted", clean.consentAccepted)
        put("wizardCompleted", clean.wizardCompleted)
        put("shareListeningStats", clean.shareListeningStats)
        put("providerType", clean.providerType.key)
        put("deepSeekModel", clean.deepSeekModel)
        put("geminiModel", clean.geminiModel)
        put("customBaseUrl", clean.customBaseUrl)
        put("customModel", clean.customModel)
        put("catalogDetailMode", clean.catalogDetailMode.key)
        put("maxContextArtists", clean.maxContextArtists)
        put("maxContextAlbums", clean.maxContextAlbums)
        put("maxContextTokensEstimate", clean.maxContextTokensEstimate)
        put("maxResponseTokens", clean.maxResponseTokens)
        put("dailyMessageLimit", clean.dailyMessageLimit)
        put("monthlyBudgetUsd", clean.monthlyBudgetUsd)
        put("extraRequestJson", clean.extraRequestJson)
        put("orbEnabled", clean.orbEnabled)
        put("assistantName", clean.assistantName)
        put("processDisplayMode", clean.processDisplayMode.key)
        put("tokenDisplayMode", clean.tokenDisplayMode.key)
        put("chatStyle", clean.chatStyle.key)
        put("typingSpeed", clean.typingSpeed.key)
        put("streamingEnabled", clean.streamingEnabled)
        put("appearance", AiChatAppearanceCodec.encode(clean.appearance))
        put("deepSeekPricing", encodePricing(clean.deepSeekPricing))
        put("geminiPricing", encodePricing(clean.geminiPricing))
        put("customPricing", encodePricing(clean.customPricing))
    }

    fun decode(raw: String?): AiAssistantSettings {
        if (raw.isNullOrBlank()) return AiAssistantSettings()
        return runCatching { decode(JSONObject(raw)) }.getOrElse { AiAssistantSettings() }
    }

    fun decode(obj: JSONObject): AiAssistantSettings {
        return AiAssistantSettings(
            enabled = obj.optBoolean("enabled", false),
            networkEnabled = obj.optBoolean("networkEnabled", false),
            consentAccepted = obj.optBoolean("consentAccepted", false),
            wizardCompleted = obj.optBoolean("wizardCompleted", false),
            shareListeningStats = obj.optBoolean("shareListeningStats", false),
            providerType = AiProviderType.fromKey(obj.optString("providerType")),
            deepSeekModel = obj.optString("deepSeekModel", AiProviderType.DEEPSEEK.defaultModel),
            geminiModel = obj.optString("geminiModel", AiProviderType.GEMINI.defaultModel),
            customBaseUrl = obj.optString("customBaseUrl", ""),
            customModel = obj.optString("customModel", ""),
            catalogDetailMode = AiCatalogDetailMode.fromKey(obj.optString("catalogDetailMode")),
            maxContextArtists = obj.optInt("maxContextArtists", 300),
            maxContextAlbums = obj.optInt("maxContextAlbums", 400),
            maxContextTokensEstimate = obj.optInt("maxContextTokensEstimate", 18_000),
            maxResponseTokens = obj.optInt("maxResponseTokens", 1000),
            dailyMessageLimit = obj.optInt("dailyMessageLimit", 50),
            monthlyBudgetUsd = obj.optDouble("monthlyBudgetUsd", 5.0),
            extraRequestJson = obj.optString("extraRequestJson", ""),
            orbEnabled = obj.optBoolean("orbEnabled", true),
            assistantName = obj.optString("assistantName", "Asistente"),
            processDisplayMode = AiProcessDisplayMode.fromKey(obj.optString("processDisplayMode")),
            tokenDisplayMode = AiTokenDisplayMode.fromKey(obj.optString("tokenDisplayMode")),
            chatStyle = AiChatStyle.fromKey(obj.optString("chatStyle")),
            typingSpeed = AiTypingSpeed.fromKey(obj.optString("typingSpeed")),
            streamingEnabled = obj.optBoolean("streamingEnabled", false),
            appearance = AiChatAppearanceCodec.decode(obj.optJSONObject("appearance")),
            deepSeekPricing = decodePricing(
                obj.optJSONObject("deepSeekPricing"),
                AiPricingConfig.defaultFor(AiProviderType.DEEPSEEK)
            ),
            geminiPricing = decodePricing(
                obj.optJSONObject("geminiPricing"),
                AiPricingConfig.defaultFor(AiProviderType.GEMINI)
            ),
            customPricing = decodePricing(
                obj.optJSONObject("customPricing"),
                AiPricingConfig.defaultFor(AiProviderType.CUSTOM)
            )
        ).normalized()
    }
}

@Immutable
data class AiCredentialStatus(
    val hasApiKey: Boolean = false,
    val keyLast4: String = "",
    val encryptionMethod: String = "AndroidKeyStore AES-256-GCM"
) {
    val maskedLabel: String
        get() = if (hasApiKey && keyLast4.isNotBlank()) "••••$keyLast4" else "Sin clave guardada"
}

@Immutable
data class AiUsageStats(
    val dayKey: String = "",
    val monthKey: String = "",
    val dailyMessages: Int = 0,
    val monthlyMessages: Int = 0,
    val monthlyUncachedInputTokens: Long = 0L,
    val monthlyCachedInputTokens: Long = 0L,
    val monthlyOutputTokens: Long = 0L,
    val monthlyEstimatedUsd: Double = 0.0,
    val lastCallUncachedInputTokens: Int = 0,
    val lastCallCachedInputTokens: Int = 0,
    val lastCallOutputTokens: Int = 0,
    val lastCallEstimatedUsd: Double = 0.0,
    val totalMessagesAllTime: Int = 0
) {
    fun normalizedForNow(nowMs: Long = System.currentTimeMillis()): AiUsageStats {
        val today = currentDayKey(nowMs)
        val month = currentMonthKey(nowMs)
        val resetDaily = dayKey != today
        val resetMonthly = monthKey != month
        return copy(
            dayKey = today,
            monthKey = month,
            dailyMessages = if (resetDaily) 0 else dailyMessages.coerceAtLeast(0),
            monthlyMessages = if (resetMonthly) 0 else monthlyMessages.coerceAtLeast(0),
            monthlyUncachedInputTokens = if (resetMonthly) 0L else monthlyUncachedInputTokens.coerceAtLeast(0L),
            monthlyCachedInputTokens = if (resetMonthly) 0L else monthlyCachedInputTokens.coerceAtLeast(0L),
            monthlyOutputTokens = if (resetMonthly) 0L else monthlyOutputTokens.coerceAtLeast(0L),
            monthlyEstimatedUsd = if (resetMonthly) 0.0 else monthlyEstimatedUsd.coerceAtLeast(0.0),
            totalMessagesAllTime = totalMessagesAllTime.coerceAtLeast(0)
        )
    }

    fun recordCall(
        nowMs: Long,
        uncachedInputTokens: Int,
        cachedInputTokens: Int,
        outputTokens: Int,
        pricing: AiPricingConfig
    ): AiUsageStats {
        val base = normalizedForNow(nowMs)
        val uIn = uncachedInputTokens.coerceAtLeast(0)
        val cIn = cachedInputTokens.coerceAtLeast(0)
        val out = outputTokens.coerceAtLeast(0)
        val callCost = pricing.estimateCostUsd(uIn.toLong(), cIn.toLong(), out.toLong())
        return base.copy(
            dailyMessages = base.dailyMessages + 1,
            monthlyMessages = base.monthlyMessages + 1,
            monthlyUncachedInputTokens = base.monthlyUncachedInputTokens + uIn,
            monthlyCachedInputTokens = base.monthlyCachedInputTokens + cIn,
            monthlyOutputTokens = base.monthlyOutputTokens + out,
            monthlyEstimatedUsd = base.monthlyEstimatedUsd + callCost,
            lastCallUncachedInputTokens = uIn,
            lastCallCachedInputTokens = cIn,
            lastCallOutputTokens = out,
            lastCallEstimatedUsd = callCost,
            totalMessagesAllTime = base.totalMessagesAllTime + 1
        )
    }

    companion object {
        fun currentDayKey(nowMs: Long = System.currentTimeMillis()): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getDefault()
            }
            return fmt.format(Date(nowMs))
        }

        fun currentMonthKey(nowMs: Long = System.currentTimeMillis()): String {
            val fmt = SimpleDateFormat("yyyy-MM", Locale.US).apply {
                timeZone = TimeZone.getDefault()
            }
            return fmt.format(Date(nowMs))
        }
    }
}

object AiUsageStatsCodec {
    fun encode(stats: AiUsageStats): String = JSONObject().apply {
        put("dayKey", stats.dayKey)
        put("monthKey", stats.monthKey)
        put("dailyMessages", stats.dailyMessages)
        put("monthlyMessages", stats.monthlyMessages)
        put("monthlyUncachedInputTokens", stats.monthlyUncachedInputTokens)
        put("monthlyCachedInputTokens", stats.monthlyCachedInputTokens)
        put("monthlyOutputTokens", stats.monthlyOutputTokens)
        put("monthlyEstimatedUsd", stats.monthlyEstimatedUsd)
        put("lastCallUncachedInputTokens", stats.lastCallUncachedInputTokens)
        put("lastCallCachedInputTokens", stats.lastCallCachedInputTokens)
        put("lastCallOutputTokens", stats.lastCallOutputTokens)
        put("lastCallEstimatedUsd", stats.lastCallEstimatedUsd)
        put("totalMessagesAllTime", stats.totalMessagesAllTime)
    }.toString()

    fun decode(raw: String?, nowMs: Long = System.currentTimeMillis()): AiUsageStats {
        if (raw.isNullOrBlank()) return AiUsageStats().normalizedForNow(nowMs)
        return runCatching {
            val obj = JSONObject(raw)
            AiUsageStats(
                dayKey = obj.optString("dayKey", ""),
                monthKey = obj.optString("monthKey", ""),
                dailyMessages = obj.optInt("dailyMessages", 0),
                monthlyMessages = obj.optInt("monthlyMessages", 0),
                monthlyUncachedInputTokens = obj.optLong("monthlyUncachedInputTokens", 0L),
                monthlyCachedInputTokens = obj.optLong("monthlyCachedInputTokens", 0L),
                monthlyOutputTokens = obj.optLong("monthlyOutputTokens", 0L),
                monthlyEstimatedUsd = obj.optDouble("monthlyEstimatedUsd", 0.0),
                lastCallUncachedInputTokens = obj.optInt("lastCallUncachedInputTokens", 0),
                lastCallCachedInputTokens = obj.optInt("lastCallCachedInputTokens", 0),
                lastCallOutputTokens = obj.optInt("lastCallOutputTokens", 0),
                lastCallEstimatedUsd = obj.optDouble("lastCallEstimatedUsd", 0.0),
                totalMessagesAllTime = obj.optInt("totalMessagesAllTime", 0)
            ).normalizedForNow(nowMs)
        }.getOrElse { AiUsageStats().normalizedForNow(nowMs) }
    }
}

@Immutable
data class AiProviderTestResult(
    val success: Boolean,
    val httpCode: Int = 0,
    val message: String,
    val testedAtMs: Long = System.currentTimeMillis()
)

// ==========================================
// Catálogo local de biblioteca para IA (sin URIs ni rutas)
// ==========================================

@Immutable
data class AiCatalogCounts(
    val songs: Int = 0,
    val albums: Int = 0,
    val artists: Int = 0
)

@Immutable
data class AiCatalogGenre(
    val name: String,
    val songs: Int
)

@Immutable
data class AiCatalogArtist(
    val id: String,
    val name: String,
    val nameNorm: String,
    val songs: Int,
    val albumIds: List<String>,
    val genres: List<String>
)

@Immutable
data class AiCatalogAlbum(
    val id: String,
    val name: String,
    val nameNorm: String,
    val artistId: String,
    val albumArtist: String,
    val year: Int,
    val tracks: Int,
    val songIds: List<Long>,
    val releaseType: String = "ALBUM"
)

@Immutable
data class AiCatalogSong(
    val id: Long,
    val title: String,
    val titleNorm: String,
    val artistId: String,
    val albumId: String,
    val track: Int,
    val disc: Int,
    val durationMs: Long,
    val genre: String,
    val rating: Double,
    val playCount: Int,
    val isSingle: Boolean,
    val isFavorite: Boolean
)

@Immutable
data class AiCatalogStatus(
    val ready: Boolean = false,
    val building: Boolean = false,
    val counts: AiCatalogCounts = AiCatalogCounts(),
    val fileSizeBytes: Long = 0L,
    val generatedAtMs: Long = 0L,
    val libraryHash: String = "",
    val processedSongs: Int = 0,
    val totalSongs: Int = 0,
    val errorMessage: String? = null
) {
    val buildProgress: Float?
        get() = if (building && totalSongs > 0) {
            (processedSongs.toFloat() / totalSongs.toFloat()).coerceIn(0f, 1f)
        } else null
}

data class AiCatalogIndex(
    val schema: Int = 1,
    val generatedAtMs: Long = 0L,
    val libraryHash: String = "",
    val counts: AiCatalogCounts = AiCatalogCounts(),
    val genres: List<AiCatalogGenre> = emptyList(),
    val artists: List<AiCatalogArtist> = emptyList(),
    val albums: List<AiCatalogAlbum> = emptyList(),
    val songs: List<AiCatalogSong> = emptyList()
) {
    val artistsById: Map<String, AiCatalogArtist> = artists.associateBy { it.id }
    val albumsById: Map<String, AiCatalogAlbum> = albums.associateBy { it.id }
    val songsById: Map<Long, AiCatalogSong> = songs.associateBy { it.id }
}

// ==========================================
// Acciones con lista blanca estricta + recomendaciones + chat
// ==========================================

@Immutable
data class AiPlaylistItemSpec(
    val songId: Long? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = ""
) {
    fun label(): String = buildString {
        if (title.isNotBlank()) append(title)
        else if (album.isNotBlank()) append(album)
        else if (songId != null) append("ID #$songId")
        if (artist.isNotBlank()) {
            if (isNotEmpty()) append(" — ")
            append(artist)
        }
    }.ifBlank { "Elemento sin título" }
}

sealed interface AiAction {
    val typeKey: String

    data class PlayAlbum(
        val albumId: String? = null,
        val album: String = "",
        val artist: String = ""
    ) : AiAction {
        override val typeKey = TYPE_PLAY_ALBUM
    }

    data class PlayArtist(
        val artistId: String? = null,
        val artist: String = "",
        val shuffleMode: Boolean = false
    ) : AiAction {
        override val typeKey = TYPE_PLAY_ARTIST
    }

    data class PlaySong(
        val songId: Long? = null,
        val title: String = "",
        val artist: String = ""
    ) : AiAction {
        override val typeKey = TYPE_PLAY_SONG
    }

    data class CreateQueue(
        val name: String = "",
        val items: List<AiPlaylistItemSpec> = emptyList(),
        val replace: Boolean = true
    ) : AiAction {
        override val typeKey = TYPE_CREATE_QUEUE
    }

    data class AddToQueue(
        val items: List<AiPlaylistItemSpec> = emptyList()
    ) : AiAction {
        override val typeKey = TYPE_ADD_TO_QUEUE
    }

    data class PlayNext(
        val items: List<AiPlaylistItemSpec> = emptyList()
    ) : AiAction {
        override val typeKey = TYPE_PLAY_NEXT
    }

    data class ToggleShuffle(
        val value: Boolean? = null
    ) : AiAction {
        override val typeKey = TYPE_TOGGLE_SHUFFLE
    }

    data object Pause : AiAction {
        override val typeKey = TYPE_PAUSE
    }

    data object Resume : AiAction {
        override val typeKey = TYPE_RESUME
    }

    data object Next : AiAction {
        override val typeKey = TYPE_NEXT
    }

    data object Previous : AiAction {
        override val typeKey = TYPE_PREVIOUS
    }

    data class CreatePlaylist(
        val name: String = "",
        val items: List<AiPlaylistItemSpec> = emptyList()
    ) : AiAction {
        override val typeKey = TYPE_CREATE_PLAYLIST
    }

    companion object {
        const val MAX_ACTION_ITEMS = 100
        const val TYPE_PLAY_ALBUM = "play_album"
        const val TYPE_PLAY_ARTIST = "play_artist"
        const val TYPE_PLAY_SONG = "play_song"
        const val TYPE_CREATE_QUEUE = "create_queue"
        const val TYPE_ADD_TO_QUEUE = "add_to_queue"
        const val TYPE_PLAY_NEXT = "play_next"
        const val TYPE_TOGGLE_SHUFFLE = "toggle_shuffle"
        const val TYPE_PAUSE = "pause"
        const val TYPE_RESUME = "resume"
        const val TYPE_NEXT = "next"
        const val TYPE_PREVIOUS = "previous"
        const val TYPE_CREATE_PLAYLIST = "create_playlist"

        val WHITELISTED_TYPES = setOf(
            TYPE_PLAY_ALBUM,
            TYPE_PLAY_ARTIST,
            TYPE_PLAY_SONG,
            TYPE_CREATE_QUEUE,
            TYPE_ADD_TO_QUEUE,
            TYPE_PLAY_NEXT,
            TYPE_TOGGLE_SHUFFLE,
            TYPE_PAUSE,
            TYPE_RESUME,
            TYPE_NEXT,
            TYPE_PREVIOUS,
            TYPE_CREATE_PLAYLIST
        )
    }
}

@Immutable
data class AiInLibraryRecommendation(
    val titulo: String,
    val artista: String,
    val album: String = "",
    val id: String = ""
)

@Immutable
data class AiExternalRecommendation(
    val artista: String,
    val motivo: String
)

@Immutable
data class AiAssistantParsedResponse(
    val mensaje: String,
    val accion: AiAction? = null,
    val enBiblioteca: List<AiInLibraryRecommendation> = emptyList(),
    val externos: List<AiExternalRecommendation> = emptyList(),
    val wasValidJson: Boolean = true,
    val rejectedActionReason: String? = null,
    val recoveredFromTruncation: Boolean = false,
    val parseError: Boolean = false
)

@Immutable
data class AiDisambiguationCandidate(
    val id: String,
    val title: String,
    val subtitle: String,
    val targetAction: AiAction
)

@Immutable
data class AiDisambiguationPrompt(
    val promptText: String,
    val candidates: List<AiDisambiguationCandidate>
)

@Immutable
data class AiPendingPlaylistConfirmation(
    val playlistName: String,
    val songIds: List<Long>,
    val previewLabels: List<String>,
    val missingLabels: List<String> = emptyList(),
    val confirmed: Boolean = false,
    val dismissed: Boolean = false
)

@Immutable
data class AiQueueSnapshot(
    val songs: List<Song>,
    val currentIndex: Int,
    val shuffleEnabled: Boolean,
    val wasPlaying: Boolean
)

@Immutable
data class AiExecutionReceipt(
    val summary: String,
    val actionType: String = "",
    val canUndo: Boolean = false,
    val canStop: Boolean = false,
    val undone: Boolean = false
)

@Immutable
data class AiProcessStep(
    val id: String,
    val label: String,
    val orbState: OrbState,
    val startedAtMs: Long,
    val endedAtMs: Long? = null
) {
    val isCompleted: Boolean
        get() = endedAtMs != null

    fun durationMs(nowMs: Long = System.currentTimeMillis()): Long =
        ((endedAtMs ?: nowMs) - startedAtMs).coerceAtLeast(0L)

    fun compactLabel(): String = label.trim().trimEnd('…', '.')
}

enum class AiChatRole {
    USER,
    ASSISTANT,
    SYSTEM
}

enum class AiErrorKind {
    NONE,
    INVALID_KEY,
    NO_BALANCE,
    RATE_LIMIT,
    OFFLINE,
    TIMEOUT,
    EMPTY_OR_TRUNCATED,
    INVALID_JSON,
    ACTION_FAILED,
    GENERIC;

    companion object {
        fun fromName(raw: String?): AiErrorKind =
            entries.find { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NONE
    }
}

@Immutable
data class AiChatMessage(
    val id: String,
    val role: AiChatRole,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val enBiblioteca: List<AiInLibraryRecommendation> = emptyList(),
    val externos: List<AiExternalRecommendation> = emptyList(),
    val executionReceipt: AiExecutionReceipt? = null,
    val disambiguation: AiDisambiguationPrompt? = null,
    val pendingPlaylist: AiPendingPlaylistConfirmation? = null,
    val proposedActionSummary: String? = null,
    val tokenSummary: String? = null,
    val isError: Boolean = false,
    val errorKind: AiErrorKind = AiErrorKind.NONE,
    val errorTitle: String? = null,
    val technicalDetail: String? = null,
    val retryPromptText: String? = null,
    val processSteps: List<AiProcessStep> = emptyList(),
    val processTotalDurationMs: Long = 0L,
    val wasCancelled: Boolean = false
)

object AiChatHistoryCodec {
    fun encode(messages: List<AiChatMessage>): String {
        val arr = JSONArray()
        messages.takeLast(80).forEach { msg ->
            arr.put(JSONObject().apply {
                put("id", msg.id)
                put("role", msg.role.name)
                put("text", msg.text)
                put("timestampMs", msg.timestampMs)
                put("tokenSummary", msg.tokenSummary ?: "")
                put("isError", msg.isError)
                put("errorKind", msg.errorKind.name)
                put("errorTitle", msg.errorTitle ?: "")
                put("technicalDetail", msg.technicalDetail ?: "")
                put("retryPromptText", msg.retryPromptText ?: "")
                put("wasCancelled", msg.wasCancelled)
                put("processTotalDurationMs", msg.processTotalDurationMs)
                if (msg.processSteps.isNotEmpty()) {
                    put("processSteps", JSONArray().apply {
                        msg.processSteps.forEach { step ->
                            put(JSONObject().apply {
                                put("id", step.id)
                                put("label", step.label)
                                put("orbState", step.orbState.name)
                                put("startedAtMs", step.startedAtMs)
                                step.endedAtMs?.let { put("endedAtMs", it) }
                            })
                        }
                    })
                }
                if (msg.enBiblioteca.isNotEmpty()) {
                    put("enBiblioteca", JSONArray().apply {
                        msg.enBiblioteca.forEach { rec ->
                            put(JSONObject().apply {
                                put("titulo", rec.titulo)
                                put("artista", rec.artista)
                                put("album", rec.album)
                                put("id", rec.id)
                            })
                        }
                    })
                }
                if (msg.externos.isNotEmpty()) {
                    put("externos", JSONArray().apply {
                        msg.externos.forEach { rec ->
                            put(JSONObject().apply {
                                put("artista", rec.artista)
                                put("motivo", rec.motivo)
                            })
                        }
                    })
                }
                msg.executionReceipt?.let { r ->
                    put("receipt", JSONObject().apply {
                        put("summary", r.summary)
                        put("actionType", r.actionType)
                        put("undone", r.undone)
                    })
                }
                msg.pendingPlaylist?.let { p ->
                    put("pendingPlaylist", JSONObject().apply {
                        put("playlistName", p.playlistName)
                        put("songIds", JSONArray().apply { p.songIds.forEach { put(it) } })
                        put("previewLabels", JSONArray().apply { p.previewLabels.forEach { put(it) } })
                        put("missingLabels", JSONArray().apply { p.missingLabels.forEach { put(it) } })
                        put("confirmed", p.confirmed)
                        put("dismissed", p.dismissed)
                    })
                }
                if (!msg.proposedActionSummary.isNullOrBlank()) {
                    put("proposedActionSummary", msg.proposedActionSummary)
                }
            })
        }
        return arr.toString()
    }

    fun decode(raw: String?): List<AiChatMessage> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val role = runCatching { AiChatRole.valueOf(obj.optString("role")) }.getOrNull() ?: continue
                    val inLibArr = obj.optJSONArray("enBiblioteca")
                    val inLib = buildList {
                        if (inLibArr != null) {
                            for (j in 0 until inLibArr.length()) {
                                val r = inLibArr.optJSONObject(j) ?: continue
                                add(
                                    AiInLibraryRecommendation(
                                        titulo = r.optString("titulo"),
                                        artista = r.optString("artista"),
                                        album = r.optString("album"),
                                        id = r.optString("id")
                                    )
                                )
                            }
                        }
                    }
                    val extArr = obj.optJSONArray("externos")
                    val ext = buildList {
                        if (extArr != null) {
                            for (j in 0 until extArr.length()) {
                                val r = extArr.optJSONObject(j) ?: continue
                                add(
                                    AiExternalRecommendation(
                                        artista = r.optString("artista"),
                                        motivo = r.optString("motivo")
                                    )
                                )
                            }
                        }
                    }
                    val receiptObj = obj.optJSONObject("receipt")
                    val receipt = receiptObj?.let {
                        AiExecutionReceipt(
                            summary = it.optString("summary"),
                            actionType = it.optString("actionType"),
                            canUndo = false,
                            canStop = false,
                            undone = it.optBoolean("undone", false)
                        )
                    }
                    val pendingPlaylistObj = obj.optJSONObject("pendingPlaylist")
                    val pendingPlaylist = pendingPlaylistObj?.let { p ->
                        val idsArr = p.optJSONArray("songIds")
                        val ids = buildList {
                            if (idsArr != null) {
                                for (k in 0 until idsArr.length()) {
                                    val v = idsArr.optLong(k, -1L)
                                    if (v > 0L) add(v)
                                }
                            }
                        }
                        val labelsArr = p.optJSONArray("previewLabels")
                        val labels = buildList {
                            if (labelsArr != null) {
                                for (k in 0 until labelsArr.length()) {
                                    val s = labelsArr.optString(k)
                                    if (s.isNotBlank()) add(s)
                                }
                            }
                        }
                        val missingArr = p.optJSONArray("missingLabels")
                        val missing = buildList {
                            if (missingArr != null) {
                                for (k in 0 until missingArr.length()) {
                                    val s = missingArr.optString(k)
                                    if (s.isNotBlank()) add(s)
                                }
                            }
                        }
                        AiPendingPlaylistConfirmation(
                            playlistName = p.optString("playlistName", "Playlist Asistente"),
                            songIds = ids,
                            previewLabels = labels,
                            missingLabels = missing,
                            confirmed = p.optBoolean("confirmed", false),
                            dismissed = p.optBoolean("dismissed", false)
                        )
                    }
                    val stepsArr = obj.optJSONArray("processSteps")
                    val steps = buildList {
                        if (stepsArr != null) {
                            for (sIdx in 0 until stepsArr.length()) {
                                val st = stepsArr.optJSONObject(sIdx) ?: continue
                                val orbName = st.optString("orbState")
                                val orb = runCatching { OrbState.valueOf(orbName) }.getOrNull() ?: OrbState.SOLVING
                                add(
                                    AiProcessStep(
                                        id = st.optString("id").ifBlank { "step_${i}_$sIdx" },
                                        label = st.optString("label"),
                                        orbState = orb,
                                        startedAtMs = st.optLong("startedAtMs", 0L),
                                        endedAtMs = if (st.has("endedAtMs") && !st.isNull("endedAtMs")) st.optLong("endedAtMs") else null
                                    )
                                )
                            }
                        }
                    }
                    add(
                        AiChatMessage(
                            id = obj.optString("id").ifBlank { "msg_${i}_${obj.optLong("timestampMs")}" },
                            role = role,
                            text = obj.optString("text"),
                            timestampMs = obj.optLong("timestampMs", 0L),
                            enBiblioteca = inLib,
                            externos = ext,
                            executionReceipt = receipt,
                            pendingPlaylist = pendingPlaylist,
                            proposedActionSummary = obj.optString("proposedActionSummary").takeIf { it.isNotBlank() },
                            tokenSummary = obj.optString("tokenSummary").takeIf { it.isNotBlank() },
                            isError = obj.optBoolean("isError", false),
                            errorKind = AiErrorKind.fromName(obj.optString("errorKind")),
                            errorTitle = obj.optString("errorTitle").takeIf { it.isNotBlank() },
                            technicalDetail = obj.optString("technicalDetail").takeIf { it.isNotBlank() },
                            retryPromptText = obj.optString("retryPromptText").takeIf { it.isNotBlank() },
                            processSteps = steps,
                            processTotalDurationMs = obj.optLong("processTotalDurationMs", 0L),
                            wasCancelled = obj.optBoolean("wasCancelled", false)
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }
}
