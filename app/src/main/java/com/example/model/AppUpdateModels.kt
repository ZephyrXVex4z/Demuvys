// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.model

import androidx.compose.runtime.Immutable
import org.json.JSONObject
import java.net.URI
import java.util.Locale

const val DEFAULT_UPDATE_VERSION_URL = "https://musicfile.site/Demuvys/version.json"
const val LEGACY_UPDATE_VERSION_URL = "https://musicfile.site/MuZicBit/version.json"
const val DEFAULT_UPDATE_PAGE_URL = "https://musicfile.site/Demuvys/"
const val DEFAULT_UPDATE_APK_URL = "https://musicfile.site/Demuvys.apk"
const val OFFLINE_OPTIONAL_DISCLOSURE = "100% offline salvo funciones opcionales (letras, actualizaciones, Last.fm y asistente IA)"
const val UPDATE_CONSENT_PROMPT_TEXT = "¿Quieres que Demuvys te avise cuando haya una nueva versión?"

val ALLOWED_UPDATE_INTERVAL_HOURS = listOf(12, 24, 48, 72, 168)

/**
 * Metadatos validados del manifiesto remoto `version.json`.
 */
@Immutable
data class AppUpdateManifest(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val pageUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val minSupportedVersionCode: Long,
    val releasedAt: String,
    val releaseNotes: String
) {
    val hasValidInAppApkPackage: Boolean
        get() = apkUrl.isNotBlank() &&
            AppUpdateValidator.isValidSha256Hex(sha256) &&
            sizeBytes > 0L

    fun formattedSize(): String {
        if (sizeBytes <= 0L) return "Tamaño desconocido"
        val mb = sizeBytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB", mb)
        } else {
            val kb = (sizeBytes / 1024.0).coerceAtLeast(1.0)
            String.format(Locale.US, "%.0f KB", kb)
        }
    }
}

/**
 * Preferencias de comprobación de actualizaciones persistidas en DataStore.
 */
@Immutable
data class AppUpdateSettings(
    val consentAnswered: Boolean = false,
    val enabled: Boolean = false,
    val checkIntervalHours: Int = 24,
    val wifiOnly: Boolean = false,
    val weeklyNotificationsEnabled: Boolean = false,
    val customVersionUrl: String = DEFAULT_UPDATE_VERSION_URL,
    val lastCheckedAtMs: Long = 0L,
    val snoozedUntilMs: Long = 0L,
    val skippedVersionCode: Long = 0L,
    val lastResponseJson: String = ""
) {
    val effectiveVersionUrl: String
        get() = AppUpdateValidator.normalizeHttpsUrl(customVersionUrl) ?: DEFAULT_UPDATE_VERSION_URL
}

/**
 * Estado en vivo de descarga/verificación del APK (solo modo Avanzado).
 */
@Immutable
data class AppUpdateDownloadState(
    val isDownloading: Boolean = false,
    val isVerifying: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val targetVersionCode: Long = 0L,
    val readyApkPath: String? = null,
    val requiresInstallPermission: Boolean = false,
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else 0f
}

/**
 * Estado observable para UI (diálogos, badges en Ajustes y Acerca de).
 */
@Immutable
data class AppUpdateUiState(
    val installedVersionCode: Long = 1L,
    val installedVersionName: String = "1.0.1",
    val isChecking: Boolean = false,
    val availableManifest: AppUpdateManifest? = null,
    val cachedManifest: AppUpdateManifest? = null,
    val isMandatory: Boolean = false,
    val shouldShowPromptDialog: Boolean = false,
    val shouldShowConsentDialog: Boolean = false,
    val hasDiscreteBadge: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val downloadState: AppUpdateDownloadState = AppUpdateDownloadState()
)

object AppUpdateVersionComparator {
    fun isNewerVersion(installedVersionCode: Long, remoteVersionCode: Long): Boolean =
        remoteVersionCode > 0L && remoteVersionCode > installedVersionCode

    fun isMandatoryUpdate(installedVersionCode: Long, minSupportedVersionCode: Long): Boolean =
        minSupportedVersionCode > 0L && installedVersionCode < minSupportedVersionCode
}

/**
 * Validación estricta HTTPS + mismo host + JSON + SHA-256 sin aceptar redirecciones o hosts ajenos.
 */
object AppUpdateValidator {

    private val sha256HexRegex = Regex("^[0-9a-fA-F]{64}$")

    fun normalizeHttpsUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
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

    fun extractHttpsHost(rawUrl: String?): String? {
        val normalized = normalizeHttpsUrl(rawUrl) ?: return null
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        return uri.host?.trim()?.trimEnd('.')?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
    }

    fun hasMatchingHttpsHost(targetUrl: String?, referenceVersionJsonUrl: String?): Boolean {
        val targetHost = extractHttpsHost(targetUrl) ?: return false
        val referenceHost = extractHttpsHost(referenceVersionJsonUrl) ?: return false
        return targetHost == referenceHost
    }

    fun isValidSha256Hex(sha256: String?): Boolean =
        !sha256.isNullOrBlank() && sha256HexRegex.matches(sha256.trim())

    fun appendCacheBusterTimestamp(rawUrl: String, timestampMs: Long): String? {
        val normalized = normalizeHttpsUrl(rawUrl) ?: return null
        val separator = if ('?' in normalized) "&" else "?"
        val fragmentIdx = normalized.indexOf('#')
        return if (fragmentIdx >= 0) {
            normalized.substring(0, fragmentIdx) + "${separator}t=$timestampMs" + normalized.substring(fragmentIdx)
        } else {
            "$normalized${separator}t=$timestampMs"
        }
    }

    /**
     * Parsea y valida estrictamente el JSON remoto de versión.
     * Si el JSON está malformado, faltan datos esenciales, no usa HTTPS o el host de `apkUrl`/`pageUrl`
     * difiere del de `version.json`, retorna null para ignorar el aviso con seguridad.
     */
    fun parseAndValidateManifest(
        rawJson: String?,
        referenceVersionJsonUrl: String = DEFAULT_UPDATE_VERSION_URL
    ): AppUpdateManifest? {
        val cleanJson = rawJson?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        extractHttpsHost(referenceVersionJsonUrl) ?: return null

        val obj = runCatching { JSONObject(cleanJson) }.getOrNull() ?: return null

        val rawCode = obj.opt("versionCode")
        val versionCode = when (rawCode) {
            is Number -> rawCode.toLong()
            else -> -1L
        }
        if (versionCode <= 0L) return null

        val rawName = obj.opt("versionName")
        val versionName = (rawName as? String)?.trim().orEmpty()
        if (versionName.isEmpty()) return null

        val rawPageUrl = (obj.opt("pageUrl") as? String)?.trim().orEmpty()
        val rawApkUrl = (obj.opt("apkUrl") as? String)?.trim().orEmpty()

        // pageUrl es obligatoria y debe compartir exactamente el mismo host HTTPS que version.json
        val safePageUrl = normalizeHttpsUrl(rawPageUrl) ?: return null
        if (!hasMatchingHttpsHost(safePageUrl, referenceVersionJsonUrl)) return null

        // Si apkUrl viene informado, también debe ser HTTPS y compartir exactamente el mismo host
        val safeApkUrl = if (rawApkUrl.isNotEmpty()) {
            val normalizedApk = normalizeHttpsUrl(rawApkUrl) ?: return null
            if (!hasMatchingHttpsHost(normalizedApk, referenceVersionJsonUrl)) return null
            normalizedApk
        } else {
            ""
        }

        val sha256 = (obj.opt("sha256") as? String)?.trim()?.lowercase(Locale.US).orEmpty()
        val sizeBytes = when (val rawSize = obj.opt("sizeBytes")) {
            is Number -> rawSize.toLong().coerceAtLeast(0L)
            else -> 0L
        }
        val minSupported = when (val rawMin = obj.opt("minSupportedVersionCode")) {
            is Number -> rawMin.toLong().coerceAtLeast(0L)
            else -> 0L
        }
        val releasedAt = (obj.opt("releasedAt") as? String)?.trim().orEmpty()
        val releaseNotes = (obj.opt("releaseNotes") as? String)?.trim().orEmpty()

        return AppUpdateManifest(
            versionCode = versionCode,
            versionName = versionName,
            apkUrl = safeApkUrl,
            pageUrl = safePageUrl,
            sha256 = sha256,
            sizeBytes = sizeBytes,
            minSupportedVersionCode = minSupported,
            releasedAt = releasedAt,
            releaseNotes = releaseNotes
        )
    }

    fun manifestToJson(manifest: AppUpdateManifest): String = JSONObject().apply {
        put("versionCode", manifest.versionCode)
        put("versionName", manifest.versionName)
        put("apkUrl", manifest.apkUrl)
        put("pageUrl", manifest.pageUrl)
        put("sha256", manifest.sha256)
        put("sizeBytes", manifest.sizeBytes)
        put("minSupportedVersionCode", manifest.minSupportedVersionCode)
        put("releasedAt", manifest.releasedAt)
        put("releaseNotes", manifest.releaseNotes)
    }.toString()
}

object AppUpdateSettingsCodec {
    fun encode(s: AppUpdateSettings, includeCachedResponse: Boolean = true): JSONObject = JSONObject().apply {
        put("consentAnswered", s.consentAnswered)
        put("enabled", s.enabled)
        put("checkIntervalHours", s.checkIntervalHours.coerceIn(1, 720))
        put("wifiOnly", s.wifiOnly)
        put("weeklyNotificationsEnabled", s.weeklyNotificationsEnabled)
        put("customVersionUrl", s.effectiveVersionUrl)
        put("lastCheckedAtMs", s.lastCheckedAtMs)
        put("snoozedUntilMs", s.snoozedUntilMs)
        put("skippedVersionCode", s.skippedVersionCode)
        if (includeCachedResponse) {
            put("lastResponseJson", s.lastResponseJson)
        }
    }

    fun decode(raw: String?): AppUpdateSettings {
        if (raw.isNullOrBlank()) return AppUpdateSettings()
        return runCatching { decode(JSONObject(raw)) }.getOrElse { AppUpdateSettings() }
    }

    fun decode(obj: JSONObject): AppUpdateSettings {
        val rawUrl = obj.optString("customVersionUrl", DEFAULT_UPDATE_VERSION_URL)
        val normalizedUrl = AppUpdateValidator.normalizeHttpsUrl(rawUrl) ?: DEFAULT_UPDATE_VERSION_URL
        val safeUrl = if (normalizedUrl.equals(LEGACY_UPDATE_VERSION_URL, ignoreCase = true)) {
            DEFAULT_UPDATE_VERSION_URL
        } else {
            normalizedUrl
        }
        return AppUpdateSettings(
            consentAnswered = obj.optBoolean("consentAnswered", false),
            enabled = obj.optBoolean("enabled", false),
            checkIntervalHours = obj.optInt("checkIntervalHours", 24).coerceIn(1, 720),
            wifiOnly = obj.optBoolean("wifiOnly", false),
            weeklyNotificationsEnabled = obj.optBoolean("weeklyNotificationsEnabled", false),
            customVersionUrl = safeUrl,
            lastCheckedAtMs = obj.optLong("lastCheckedAtMs", 0L).coerceAtLeast(0L),
            snoozedUntilMs = obj.optLong("snoozedUntilMs", 0L).coerceAtLeast(0L),
            skippedVersionCode = obj.optLong("skippedVersionCode", 0L).coerceAtLeast(0L),
            lastResponseJson = obj.optString("lastResponseJson", "")
        )
    }
}
