// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.ZephyrApp
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.AppUpdateRepository
import com.example.experience.CapabilityManager
import com.example.model.AppUpdateManifest
import com.example.model.AppUpdateVersionComparator
import org.koin.core.context.GlobalContext

/**
 * Worker semanal opcional (desactivado por defecto) para comprobar actualizaciones
 * en segundo plano sin analíticas ni cookies, notificando solo si el usuario activó el aviso.
 */
class AppUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull()
        val settingsRepository = koin?.getOrNull<SettingsRepository>() ?: SettingsRepository(applicationContext)
        val updateRepository = koin?.getOrNull<AppUpdateRepository>() ?: AppUpdateRepository(
            context = applicationContext,
            settingsRepository = settingsRepository,
            capabilityManager = koin?.getOrNull<CapabilityManager>()
                ?: CapabilityManager(applicationContext)
        )

        val updateSettings = settingsRepository.getCurrentSettings().appUpdate
        if (!updateSettings.enabled || !updateSettings.weeklyNotificationsEnabled) {
            return Result.success()
        }
        if (updateSettings.wifiOnly && !updateRepository.isWifiConnected()) {
            return Result.retry()
        }

        val outcome = updateRepository.checkForUpdates(isManual = false, forceNetwork = true)
        val manifest = outcome.manifest ?: return Result.success()
        val installedCode = updateRepository.getInstalledVersionCode()

        if (!AppUpdateVersionComparator.isNewerVersion(installedCode, manifest.versionCode)) {
            return Result.success()
        }

        val isMandatory = AppUpdateVersionComparator.isMandatoryUpdate(
            installedVersionCode = installedCode,
            minSupportedVersionCode = manifest.minSupportedVersionCode
        )
        if (!isMandatory && updateSettings.skippedVersionCode == manifest.versionCode) {
            return Result.success()
        }

        postUpdateNotificationIfPermitted(applicationContext, manifest, isMandatory)
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "muzicbit_weekly_update_check"
        const val NOTIFICATION_ID = 41029
        const val ACTION_SHOW_UPDATE_PROMPT = "com.example.action.SHOW_UPDATE_PROMPT"

        fun postUpdateNotificationIfPermitted(
            context: Context,
            manifest: AppUpdateManifest,
            isMandatory: Boolean
        ): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return false
            }

            ensureUpdatesNotificationChannel(context)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_SHOW_UPDATE_PROMPT
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title = if (isMandatory) {
                "Actualización requerida: Demuvys v${manifest.versionName}"
            } else {
                "Nueva versión disponible: Demuvys v${manifest.versionName}"
            }
            val body = buildString {
                if (manifest.sizeBytes > 0L) append(manifest.formattedSize())
                if (manifest.releasedAt.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(manifest.releasedAt)
                }
                if (manifest.releaseNotes.isNotBlank()) {
                    if (isNotEmpty()) append(" — ")
                    append(manifest.releaseNotes.lineSequence().firstOrNull().orEmpty())
                }
                if (isEmpty()) {
                    append("Toca para ver detalles y descargar desde el sitio oficial.")
                }
            }

            val notification = NotificationCompat.Builder(context, ZephyrApp.UPDATES_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_zephyr_music)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            return runCatching {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
                true
            }.getOrDefault(false)
        }

        fun ensureUpdatesNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val channel = NotificationChannel(
                    ZephyrApp.UPDATES_CHANNEL_ID,
                    context.getString(R.string.notification_channel_updates),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(R.string.notification_channel_updates_desc)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }
}
