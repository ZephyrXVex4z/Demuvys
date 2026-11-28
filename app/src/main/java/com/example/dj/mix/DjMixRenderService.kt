package com.example.dj.mix

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.dj.model.MixProject
import com.example.dj.model.MixRenderState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinador singleton compartido entre la UI, la Terminal y el ForegroundService (`dataSync`)
 * para lanzar, observar y cancelar renders offline de mezclas sin acoplarse al reproductor principal.
 */
class MixRenderCoordinator(
    private val offlineRenderer: MixOfflineRenderer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _renderState = MutableStateFlow(MixRenderState())
    val renderState: StateFlow<MixRenderState> = _renderState.asStateFlow()

    private val cancelRequested = AtomicBoolean(false)
    @Volatile private var pendingProject: MixProject? = null
    @Volatile private var pendingSafUri: String = ""
    @Volatile private var activeJob: Job? = null

    fun prepareRender(project: MixProject, safFolderUri: String) {
        pendingProject = project
        pendingSafUri = safFolderUri
        cancelRequested.set(false)
        _renderState.value = MixRenderState(
            isRendering = true,
            projectName = project.name,
            progress = 0f,
            statusText = "Preparando renderizado..."
        )
    }

    fun requestCancel() {
        cancelRequested.set(true)
        _renderState.update { it.copy(statusText = "Cancelando renderizado...") }
    }

    fun isCancelRequested(): Boolean = cancelRequested.get()

    internal fun takePendingJob(): Pair<MixProject, String>? {
        val proj = pendingProject ?: return null
        val saf = pendingSafUri
        pendingProject = null
        return proj to saf
    }

    internal suspend fun executeRenderInternal(
        project: MixProject,
        safUri: String,
        onNotificationProgress: (Int, String) -> Unit
    ) {
        cancelRequested.set(false)
        _renderState.value = MixRenderState(
            isRendering = true,
            projectName = project.name,
            progress = 0.02f,
            statusText = "Iniciando motor de renderizado 32-bit..."
        )
        val res = offlineRenderer.renderMixProject(
            project = project,
            safOutputFolderUri = safUri,
            onProgress = { pct, msg ->
                _renderState.update {
                    it.copy(
                        isRendering = true,
                        progress = pct.coerceIn(0f, 1f),
                        statusText = msg
                    )
                }
                onNotificationProgress((pct * 100f).toInt().coerceIn(0, 100), msg)
            },
            isCancelled = { cancelRequested.get() }
        )
        res.fold(
            onSuccess = { done ->
                _renderState.value = MixRenderState(
                    isRendering = false,
                    projectName = project.name,
                    progress = 1f,
                    statusText = "Completado (${done.locationLabel}): ${done.displayName}",
                    completedPathOrUri = done.outputUriOrPath
                )
            },
            onFailure = { err ->
                val isCancel = err is InterruptedException
                _renderState.value = MixRenderState(
                    isRendering = false,
                    projectName = project.name,
                    progress = 0f,
                    statusText = if (isCancel) "Renderizado cancelado." else "Error en renderizado.",
                    errorMessage = if (isCancel) "Renderizado cancelado por el usuario." else (err.message ?: "Error desconocido")
                )
            }
        )
    }

    fun previewTransition(project: MixProject, index: Int) {
        if (index !in 0 until project.tracks.lastIndex) return
        val outgoing = project.tracks[index]
        val incoming = project.tracks[index + 1]
        activeJob?.cancel()
        _renderState.update { it.copy(isPreviewingTransition = true, statusText = "Preescuchando transición: ${outgoing.title} → ${incoming.title}") }
        activeJob = scope.launch {
            offlineRenderer.previewTransition(
                outgoing = outgoing,
                incoming = incoming,
                sampleRateHz = project.targetSampleRateHz
            ) {
                _renderState.update { it.copy(isPreviewingTransition = false) }
            }
        }
    }

    fun stopPreview() {
        offlineRenderer.stopPreview()
        activeJob?.cancel()
        _renderState.update { it.copy(isPreviewingTransition = false) }
    }

    fun clearOutcome() {
        _renderState.update { it.copy(completedPathOrUri = null, errorMessage = null) }
    }
}

/**
 * Foreground Service `dataSync` dedicado al renderizado offline de mezclas pregrabadas / AutoDJ.
 * Muestra progreso en notificación con botón Cancelar.
 */
class DjMixRenderService : Service() {

    private val coordinator: MixRenderCoordinator by inject()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var runningJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_RENDER) {
            coordinator.requestCancel()
            return START_NOT_STICKY
        }

        createChannelIfNeeded()
        val initialNotification = buildNotification("Preparando mezcla...", 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        val jobData = coordinator.takePendingJob()
        if (jobData == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val (project, safUri) = jobData
        runningJob?.cancel()
        runningJob = serviceScope.launch {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            coordinator.executeRenderInternal(project, safUri) { pct, msg ->
                nm.notify(NOTIFICATION_ID, buildNotification(msg, pct))
            }
            ServiceCompat.stopForeground(this@DjMixRenderService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        coordinator.requestCancel()
        runningJob?.cancel()
        super.onDestroy()
    }

    private fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Renderizado de Mezclas DJ",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Progreso de exportación offline de sesiones DJ y AutoDJ."
                    }
                )
            }
        }
    }

    private fun buildNotification(text: String, progressPct: Int): Notification {
        val cancelIntent = Intent(this, DjMixRenderService::class.java).apply {
            action = ACTION_CANCEL_RENDER
        }
        val cancelPending = PendingIntent.getService(
            this,
            901,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Renderizando mezcla MuZicBit DJ")
            .setContentText(text)
            .setProgress(100, progressPct.coerceIn(0, 100), progressPct <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancelPending)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "muzicbit_dj_mix_render"
        const val NOTIFICATION_ID = 4409
        const val ACTION_START_RENDER = "com.example.dj.ACTION_START_RENDER"
        const val ACTION_CANCEL_RENDER = "com.example.dj.ACTION_CANCEL_RENDER"

        fun startRender(context: Context) {
            val intent = Intent(context, DjMixRenderService::class.java).apply {
                action = ACTION_START_RENDER
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }
    }
}
