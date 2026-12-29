// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.BuildConfig
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.AppUpdateClient
import com.example.data.remote.AppUpdateFetchResult
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.AppUpdateDownloadState
import com.example.model.AppUpdateManifest
import com.example.model.AppUpdateSettings
import com.example.model.AppUpdateUiState
import com.example.model.AppUpdateValidator
import com.example.model.AppUpdateVersionComparator
import com.example.model.DEFAULT_UPDATE_VERSION_URL
import com.example.model.LEGACY_UPDATE_VERSION_URL
import com.example.worker.AppUpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

data class AppUpdateCheckOutcome(
    val manifest: AppUpdateManifest? = null,
    val isUpdateAvailable: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Repositorio centralizado de avisos de nueva versión, caché offline,
 * programación semanal en WorkManager e instalador APK verificado (solo modo Avanzado).
 */
class AppUpdateRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val capabilityManager: CapabilityManager,
    private val logManager: ZephyrLogManager? = null,
    private val client: AppUpdateClient = AppUpdateClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val installedVersionProvider: () -> Pair<Long, String> = { resolveInstalledVersion(context) },
    private val connectivityInspector: (wifiRequired: Boolean) -> Boolean = { wifiRequired ->
        hasRequiredConnectivity(context, wifiRequired)
    }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val initialVersion = installedVersionProvider()
    private val _uiState = MutableStateFlow(
        AppUpdateUiState(
            installedVersionCode = initialVersion.first,
            installedVersionName = initialVersion.second
        )
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            cleanupDownloadedApksIfInstalledOrStale()
            settingsRepository.settingsFlow
                .map { it.appUpdate }
                .distinctUntilChanged()
                .collect { updateSettings ->
                    recomputeFromSettings(updateSettings)
                    syncWeeklyWorkerSchedule(updateSettings)
                }
        }
    }

    fun getInstalledVersionCode(): Long = installedVersionProvider().first

    fun getInstalledVersionName(): String = installedVersionProvider().second

    fun isWifiConnected(): Boolean = connectivityInspector(true)

    fun isNetworkConnected(): Boolean = connectivityInspector(false)

    suspend fun evaluateOnAppLaunch() {
        cleanupDownloadedApksIfInstalledOrStale()
        val settings = settingsRepository.getCurrentSettings()
        val appUpdate = settings.appUpdate
        recomputeFromSettings(appUpdate)

        if (!appUpdate.consentAnswered || !appUpdate.enabled) {
            return
        }

        val intervalMs = appUpdate.checkIntervalHours.coerceIn(1, 720) * 3_600_000L
        val now = clockMs()
        if (appUpdate.lastCheckedAtMs > 0L && (now - appUpdate.lastCheckedAtMs) < intervalMs) {
            return
        }
        if (appUpdate.wifiOnly && !isWifiConnected()) {
            return
        }
        checkForUpdates(isManual = false, forceNetwork = false)
    }

    suspend fun answerUpdateConsent(allow: Boolean): AppUpdateCheckOutcome {
        settingsRepository.updateAppUpdateSettings { current ->
            current.copy(
                consentAnswered = true,
                enabled = allow
            )
        }
        return if (allow) {
            checkForUpdates(isManual = false, forceNetwork = false)
        } else {
            AppUpdateCheckOutcome()
        }
    }

    suspend fun setUpdateCheckEnabled(enabled: Boolean) {
        settingsRepository.updateAppUpdateSettings { current ->
            current.copy(
                consentAnswered = true,
                enabled = enabled
            )
        }
    }

    suspend fun setCheckIntervalHours(hours: Int) {
        settingsRepository.updateAppUpdateSettings { current ->
            current.copy(checkIntervalHours = hours.coerceIn(1, 720))
        }
    }

    suspend fun setWifiOnly(wifiOnly: Boolean) {
        settingsRepository.updateAppUpdateSettings { current ->
            current.copy(wifiOnly = wifiOnly)
        }
    }

    suspend fun setWeeklyNotificationsEnabled(enabled: Boolean) {
        settingsRepository.updateAppUpdateSettings { current ->
            current.copy(weeklyNotificationsEnabled = enabled)
        }
    }

    suspend fun setCustomVersionUrl(rawUrl: String): Result<String> {
        val currentMode = capabilityManager.getCurrentMode()
        if (!currentMode.includes(ExperienceMode.ADVANCED)) {
            return Result.failure(
                IllegalStateException("Cambiar la URL de versión solo está disponible en modo Avanzado o Experimental.")
            )
        }
        val clean = if (rawUrl.isBlank()) {
            DEFAULT_UPDATE_VERSION_URL
        } else {
            AppUpdateValidator.normalizeHttpsUrl(rawUrl)
                ?: return Result.failure(IllegalArgumentException("La URL debe usar protocolo HTTPS válido."))
        }
        settingsRepository.updateAppUpdateSettings { current ->
            current.copy(
                customVersionUrl = clean,
                lastResponseJson = "",
                lastCheckedAtMs = 0L
            )
        }
        return Result.success(clean)
    }

    suspend fun snoozeUntilTomorrow() {
        val until = clockMs() + 24L * 3_600_000L
        settingsRepository.updateAppUpdateSettings { current ->
            current.copy(snoozedUntilMs = until)
        }
        _uiState.update { it.copy(shouldShowPromptDialog = false) }
    }

    suspend fun skipVersion(versionCode: Long) {
        if (versionCode <= 0L) return
        settingsRepository.updateAppUpdateSettings { current ->
            current.copy(skippedVersionCode = versionCode)
        }
        _uiState.update { it.copy(shouldShowPromptDialog = false, hasDiscreteBadge = false) }
    }

    fun openPromptDialogFromUserAction() {
        val current = _uiState.value
        val manifest = current.availableManifest ?: current.cachedManifest ?: return
        val installedCode = installedVersionProvider().first
        if (AppUpdateVersionComparator.isNewerVersion(installedCode, manifest.versionCode)) {
            _uiState.update {
                it.copy(
                    availableManifest = manifest,
                    isMandatory = AppUpdateVersionComparator.isMandatoryUpdate(
                        installedCode,
                        manifest.minSupportedVersionCode
                    ),
                    shouldShowPromptDialog = true
                )
            }
        }
    }

    fun dismissPromptDialogTemporarily() {
        _uiState.update { it.copy(shouldShowPromptDialog = false) }
    }

    fun clearFeedbackMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    suspend fun checkForUpdates(
        isManual: Boolean = true,
        forceNetwork: Boolean = isManual
    ): AppUpdateCheckOutcome {
        val currentSettings = settingsRepository.getCurrentSettings().appUpdate
        val versionUrl = currentSettings.effectiveVersionUrl

        if (currentSettings.wifiOnly && !isWifiConnected()) {
            val msg = "Solo Wi-Fi está activado; conéctate a una red Wi-Fi para buscar actualizaciones."
            if (isManual) {
                _uiState.update { it.copy(isChecking = false, errorMessage = msg, statusMessage = null) }
            }
            return AppUpdateCheckOutcome(errorMessage = if (isManual) msg else null)
        }

        if (!isNetworkConnected()) {
            val msg = "Sin conexión a Internet para comprobar actualizaciones."
            if (isManual) {
                _uiState.update { it.copy(isChecking = false, errorMessage = msg, statusMessage = null) }
            }
            return AppUpdateCheckOutcome(errorMessage = if (isManual) msg else null)
        }

        if (isManual) {
            _uiState.update { it.copy(isChecking = true, errorMessage = null, statusMessage = null) }
        }

        val primaryResult = client.fetchVersionManifest(versionUrl)
        val fetchResult = if (
            primaryResult is AppUpdateFetchResult.NetworkError &&
            versionUrl.equals(DEFAULT_UPDATE_VERSION_URL, ignoreCase = true)
        ) {
            logManager?.w(
                LogCategory.SYSTEM,
                "AppUpdate",
                "URL principal de Demuvys falló (${primaryResult.reason}); probando URL heredada."
            )
            client.fetchVersionManifest(LEGACY_UPDATE_VERSION_URL)
        } else {
            primaryResult
        }
        val now = clockMs()

        return when (fetchResult) {
            is AppUpdateFetchResult.Success -> {
                val manifest = fetchResult.manifest
                val serialized = AppUpdateValidator.manifestToJson(manifest)
                settingsRepository.updateAppUpdateSettings { prev ->
                    prev.copy(
                        lastCheckedAtMs = now,
                        lastResponseJson = serialized,
                        snoozedUntilMs = if (isManual) 0L else prev.snoozedUntilMs
                    )
                }
                val installedCode = installedVersionProvider().first
                val isNewer = AppUpdateVersionComparator.isNewerVersion(installedCode, manifest.versionCode)
                val isMandatory = isNewer && AppUpdateVersionComparator.isMandatoryUpdate(
                    installedCode,
                    manifest.minSupportedVersionCode
                )
                val statusMsg = if (isManual) {
                    if (isNewer) {
                        "Nueva versión encontrada: v${manifest.versionName} (código ${manifest.versionCode})."
                    } else {
                        "Tienes la versión más reciente (v${installedVersionProvider().second})."
                    }
                } else null

                if (isManual && isNewer) {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            availableManifest = manifest,
                            cachedManifest = manifest,
                            isMandatory = isMandatory,
                            shouldShowPromptDialog = true,
                            hasDiscreteBadge = true,
                            statusMessage = statusMsg,
                            errorMessage = null
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            statusMessage = statusMsg ?: it.statusMessage,
                            errorMessage = null
                        )
                    }
                }
                logManager?.i(
                    LogCategory.SYSTEM,
                    "AppUpdate",
                    "Consulta completada: remota=${manifest.versionCode} (${manifest.versionName}), instalada=$installedCode"
                )
                AppUpdateCheckOutcome(
                    manifest = manifest,
                    isUpdateAvailable = isNewer,
                    errorMessage = null
                )
            }

            is AppUpdateFetchResult.InvalidManifest -> {
                logManager?.w(LogCategory.SYSTEM, "AppUpdate", "Manifiesto ignorado: ${fetchResult.reason}")
                if (isManual) {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            errorMessage = fetchResult.reason,
                            statusMessage = null
                        )
                    }
                    AppUpdateCheckOutcome(errorMessage = fetchResult.reason)
                } else {
                    AppUpdateCheckOutcome()
                }
            }

            is AppUpdateFetchResult.NetworkError -> {
                logManager?.w(LogCategory.SYSTEM, "AppUpdate", "Fallo de red en consulta: ${fetchResult.reason}")
                if (isManual) {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            errorMessage = "No se pudo consultar la actualización: ${fetchResult.reason}",
                            statusMessage = null
                        )
                    }
                    AppUpdateCheckOutcome(errorMessage = fetchResult.reason)
                } else {
                    AppUpdateCheckOutcome()
                }
            }
        }
    }

    /**
     * Descarga y verifica SHA-256 + sizeBytes del APK dentro de la app (restringido a modo Avanzado).
     */
    fun startInAppApkDownload(manifest: AppUpdateManifest) {
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            val mode = capabilityManager.getCurrentMode()
            if (!mode.includes(ExperienceMode.ADVANCED)) {
                _uiState.update {
                    it.copy(
                        downloadState = AppUpdateDownloadState(
                            errorMessage = "La descarga e instalación interna solo está disponible en modo Avanzado."
                        )
                    )
                }
                return@launch
            }
            val currentUrl = settingsRepository.getCurrentSettings().appUpdate.effectiveVersionUrl
            if (!manifest.hasValidInAppApkPackage ||
                !AppUpdateValidator.hasMatchingHttpsHost(manifest.apkUrl, currentUrl)
            ) {
                _uiState.update {
                    it.copy(
                        downloadState = AppUpdateDownloadState(
                            errorMessage = "Este aviso no incluye un paquete APK válido y verificado del mismo dominio."
                        )
                    )
                }
                return@launch
            }

            val updatesDir = File(context.filesDir, APK_UPDATES_DIR).apply { mkdirs() }
            val destFile = File(updatesDir, "Demuvys-v${manifest.versionCode}.apk")

            _uiState.update {
                it.copy(
                    downloadState = AppUpdateDownloadState(
                        isDownloading = true,
                        isVerifying = false,
                        downloadedBytes = 0L,
                        totalBytes = manifest.sizeBytes,
                        targetVersionCode = manifest.versionCode,
                        errorMessage = null
                    )
                )
            }

            val result = client.downloadAndVerifyApk(
                manifest = manifest,
                referenceVersionJsonUrl = currentUrl,
                destinationFile = destFile,
                onProgress = { done, total ->
                    _uiState.update { state ->
                        val verifying = total > 0L && done >= total
                        state.copy(
                            downloadState = state.downloadState.copy(
                                isDownloading = true,
                                isVerifying = verifying,
                                downloadedBytes = done,
                                totalBytes = total
                            )
                        )
                    }
                }
            )

            result.fold(
                onSuccess = { verifiedApk ->
                    val canInstall = canRequestPackageInstalls()
                    _uiState.update { state ->
                        state.copy(
                            downloadState = AppUpdateDownloadState(
                                isDownloading = false,
                                isVerifying = false,
                                downloadedBytes = verifiedApk.length(),
                                totalBytes = manifest.sizeBytes,
                                targetVersionCode = manifest.versionCode,
                                readyApkPath = verifiedApk.absolutePath,
                                requiresInstallPermission = !canInstall,
                                errorMessage = null
                            )
                        )
                    }
                    if (canInstall) {
                        launchSystemInstaller(verifiedApk)
                    }
                },
                onFailure = { err ->
                    AppUpdateClient.deleteQuietly(destFile)
                    _uiState.update { state ->
                        state.copy(
                            downloadState = AppUpdateDownloadState(
                                isDownloading = false,
                                isVerifying = false,
                                errorMessage = err.message ?: "No se pudo verificar o descargar el APK."
                            )
                        )
                    }
                }
            )
        }
    }

    fun cancelInAppApkDownload() {
        downloadJob?.cancel()
        downloadJob = null
        cleanupAllUpdateFiles()
        _uiState.update {
            it.copy(downloadState = AppUpdateDownloadState())
        }
    }

    fun refreshInstallPermissionAndProceed() {
        val readyPath = _uiState.value.downloadState.readyApkPath ?: return
        val apkFile = File(readyPath)
        if (!apkFile.exists()) {
            _uiState.update {
                it.copy(
                    downloadState = AppUpdateDownloadState(
                        errorMessage = "El APK descargado ya no existe. Descárgalo nuevamente."
                    )
                )
            }
            return
        }
        val canInstall = canRequestPackageInstalls()
        _uiState.update { state ->
            state.copy(
                downloadState = state.downloadState.copy(requiresInstallPermission = !canInstall)
            )
        }
        if (canInstall) {
            launchSystemInstaller(apkFile)
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun buildInstallerIntent(apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun launchSystemInstaller(apkFile: File): Result<Unit> {
        return runCatching {
            val intent = buildInstallerIntent(apkFile)
            context.startActivity(intent)
        }.onFailure { err ->
            _uiState.update { state ->
                state.copy(
                    downloadState = state.downloadState.copy(
                        errorMessage = "No se pudo abrir el instalador del sistema: ${err.message ?: "error desconocido"}"
                    )
                )
            }
        }
    }

    fun cleanupDownloadedApksIfInstalledOrStale() {
        val updatesDir = File(context.filesDir, APK_UPDATES_DIR)
        if (!updatesDir.exists()) return
        val installedCode = installedVersionProvider().first
        val now = clockMs()
        updatesDir.listFiles()?.forEach { file ->
            val isTemp = file.name.endsWith(".part")
            val versionMatch = Regex("(?:Demuvys|MuZicBit)-v(\\d+)\\.apk").matchEntire(file.name)
            val fileVersion = versionMatch?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            val isAlreadyInstalled = fileVersion > 0L && installedCode >= fileVersion
            val isStale = (now - file.lastModified()) > APK_RETENTION_MS
            if (isTemp || isAlreadyInstalled || isStale) {
                AppUpdateClient.deleteQuietly(file)
            }
        }
    }

    fun cleanupAllUpdateFiles() {
        val updatesDir = File(context.filesDir, APK_UPDATES_DIR)
        if (!updatesDir.exists()) return
        updatesDir.listFiles()?.forEach { AppUpdateClient.deleteQuietly(it) }
    }

    private fun recomputeFromSettings(updateSettings: AppUpdateSettings) {
        val (installedCode, installedName) = installedVersionProvider()
        val cachedManifest = AppUpdateValidator.parseAndValidateManifest(
            rawJson = updateSettings.lastResponseJson,
            referenceVersionJsonUrl = updateSettings.effectiveVersionUrl
        )
        val isNewer = cachedManifest != null &&
            AppUpdateVersionComparator.isNewerVersion(installedCode, cachedManifest.versionCode)
        val isMandatory = isNewer &&
            AppUpdateVersionComparator.isMandatoryUpdate(installedCode, cachedManifest.minSupportedVersionCode)
        val isSkipped = cachedManifest != null &&
            !isMandatory &&
            updateSettings.skippedVersionCode == cachedManifest.versionCode
        val now = clockMs()
        val isSnoozed = !isMandatory && now < updateSettings.snoozedUntilMs

        _uiState.update { prev ->
            prev.copy(
                installedVersionCode = installedCode,
                installedVersionName = installedName,
                cachedManifest = cachedManifest,
                availableManifest = if (isNewer) cachedManifest else null,
                isMandatory = isMandatory,
                shouldShowConsentDialog = !updateSettings.consentAnswered,
                hasDiscreteBadge = isNewer && !isSkipped,
                shouldShowPromptDialog = prev.shouldShowPromptDialog || (isNewer && !isSkipped && !isSnoozed)
            )
        }
    }

    private fun syncWeeklyWorkerSchedule(updateSettings: AppUpdateSettings) {
        runCatching {
            val wm = WorkManager.getInstance(context)
            if (updateSettings.enabled && updateSettings.weeklyNotificationsEnabled) {
                val networkType = if (updateSettings.wifiOnly) {
                    NetworkType.UNMETERED
                } else {
                    NetworkType.CONNECTED
                }
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build()
                val request = PeriodicWorkRequestBuilder<AppUpdateWorker>(7L, TimeUnit.DAYS)
                    .setConstraints(constraints)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    AppUpdateWorker.UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )
            } else {
                wm.cancelUniqueWork(AppUpdateWorker.UNIQUE_WORK_NAME)
            }
        }
    }

    companion object {
        const val APK_UPDATES_DIR = "apk_updates"
        private const val APK_RETENTION_MS = 7L * 24L * 3_600_000L

        fun resolveInstalledVersion(context: Context): Pair<Long, String> {
            return runCatching {
                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(0L)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(context.packageName, 0)
                }
                val code = PackageInfoCompat.getLongVersionCode(pkgInfo)
                    .takeIf { it > 0L } ?: BuildConfig.VERSION_CODE.toLong()
                val name = pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME
                code to name
            }.getOrElse {
                BuildConfig.VERSION_CODE.toLong() to BuildConfig.VERSION_NAME
            }
        }

        fun hasRequiredConnectivity(context: Context, wifiRequired: Boolean): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val activeNetwork = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
                val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                if (!hasInternet) return false
                if (!wifiRequired) return true
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            }.getOrDefault(false)
        }
    }
}
