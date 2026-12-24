package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.audio.PlaybackController
import com.example.data.coil.AudioArtworkFetcher
import com.example.data.repository.LibraryRepository
import com.example.model.Song
import com.example.shortcut.ZephyrShortcutManager
import com.example.ui.components.ProceduralCoverBitmapRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext

data class WidgetPlaybackSnapshot(
    val title: String = "MuZicBit Offline",
    val subtitle: String = "Audio Hi-Res 32-bit Float",
    val qualityBadge: String = "32-bit Float • DSP",
    val artworkUri: String = "",
    val isPlaying: Boolean = false,
    val isFavorite: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

/**
 * Widget Compacto 4×1 para la pantalla de inicio.
 */
class ZephyrCompactWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ZephyrWidgetUpdater.refreshFromCache(context, appWidgetManager, appWidgetIds, isExpanded = false)
    }
}

/**
 * Widget Audiófilo Expandido 4×2 con insignia Hi-Res, progreso, shuffle y favorito.
 */
class ZephyrExpandedWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ZephyrWidgetUpdater.refreshFromCache(context, appWidgetManager, appWidgetIds, isExpanded = true)
    }
}

/**
 * Receptor de acciones de los botones de los widgets (Play/Pause, Next, Prev, Shuffle, Favorite).
 */
class ZephyrWidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                val koin = GlobalContext.getOrNull()
                val controller = koin?.getOrNull<PlaybackController>()
                val libraryRepo = koin?.getOrNull<LibraryRepository>()
                if (controller != null) {
                    when (action) {
                        ZephyrWidgetUpdater.ACTION_WIDGET_PLAY_PAUSE -> controller.togglePlayPause()
                        ZephyrWidgetUpdater.ACTION_WIDGET_NEXT -> controller.next()
                        ZephyrWidgetUpdater.ACTION_WIDGET_PREV -> controller.previous()
                        ZephyrWidgetUpdater.ACTION_WIDGET_SHUFFLE -> controller.toggleShuffle()
                        ZephyrWidgetUpdater.ACTION_WIDGET_FAV -> {
                            val current = controller.uiState.value.currentSong
                            if (current != null && libraryRepo != null) {
                                val updated = libraryRepo.setFavoriteStatus(current.id, !current.isFavorite)
                                if (updated != null) {
                                    controller.updateSongInQueue(updated)
                                }
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

object ZephyrWidgetUpdater {
    const val ACTION_WIDGET_PLAY_PAUSE = "com.example.widget.ACTION_PLAY_PAUSE"
    const val ACTION_WIDGET_NEXT = "com.example.widget.ACTION_NEXT"
    const val ACTION_WIDGET_PREV = "com.example.widget.ACTION_PREV"
    const val ACTION_WIDGET_SHUFFLE = "com.example.widget.ACTION_SHUFFLE"
    const val ACTION_WIDGET_FAV = "com.example.widget.ACTION_FAV"

    private const val PREFS_NAME = "zephyr_widget_prefs"
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastArtworkUri: String = ""

    @Volatile
    private var lastArtworkBitmap: Bitmap? = null

    fun fromState(
        song: Song?,
        isPlaying: Boolean,
        shuffleEnabled: Boolean,
        positionMs: Long,
        durationMs: Long,
        activeDeviceLabel: String?
    ): WidgetPlaybackSnapshot {
        if (song == null) {
            return WidgetPlaybackSnapshot(
                title = "MuZicBit Offline",
                subtitle = activeDeviceLabel?.let { "Salida: $it" } ?: "Toca para abrir biblioteca",
                qualityBadge = "32-bit Float • Listo",
                artworkUri = "",
                isPlaying = false,
                isFavorite = false,
                shuffleEnabled = shuffleEnabled,
                positionMs = 0L,
                durationMs = 0L
            )
        }
        val baseSub = "${song.displayArtist()} — ${song.album}"
        val deviceSuffix = if (!activeDeviceLabel.isNullOrBlank()) " • $activeDeviceLabel" else ""
        return WidgetPlaybackSnapshot(
            title = song.title,
            subtitle = "$baseSub$deviceSuffix",
            qualityBadge = song.formatInfo().toDisplayBadge(),
            artworkUri = song.uri,
            isPlaying = isPlaying,
            isFavorite = song.isFavorite,
            shuffleEnabled = shuffleEnabled,
            positionMs = positionMs,
            durationMs = durationMs
        )
    }

    fun updateAllWidgets(context: Context, snapshot: WidgetPlaybackSnapshot) {
        saveSnapshot(context, snapshot)
        workerScope.launch {
            val mgr = AppWidgetManager.getInstance(context)
            val compactIds = mgr.getAppWidgetIds(ComponentName(context, ZephyrCompactWidgetProvider::class.java))
            val expandedIds = mgr.getAppWidgetIds(ComponentName(context, ZephyrExpandedWidgetProvider::class.java))
            if (compactIds.isEmpty() && expandedIds.isEmpty()) return@launch

            val bitmap = loadScaledArtwork(context, snapshot.artworkUri, snapshot.title)
            withContext(Dispatchers.Main) {
                if (compactIds.isNotEmpty()) {
                    val views = buildCompactViews(context, snapshot, bitmap)
                    mgr.updateAppWidget(compactIds, views)
                }
                if (expandedIds.isNotEmpty()) {
                    val views = buildExpandedViews(context, snapshot, bitmap)
                    mgr.updateAppWidget(expandedIds, views)
                }
            }
        }
    }

    fun refreshFromCache(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        isExpanded: Boolean
    ) {
        val snapshot = loadSnapshot(context)
        workerScope.launch {
            val bitmap = loadScaledArtwork(context, snapshot.artworkUri, snapshot.title)
            withContext(Dispatchers.Main) {
                val views = if (isExpanded) {
                    buildExpandedViews(context, snapshot, bitmap)
                } else {
                    buildCompactViews(context, snapshot, bitmap)
                }
                appWidgetManager.updateAppWidget(appWidgetIds, views)
            }
        }
    }

    fun requestPinWidget(context: Context, isExpanded: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val mgr = AppWidgetManager.getInstance(context)
        if (!mgr.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(
            context,
            if (isExpanded) ZephyrExpandedWidgetProvider::class.java else ZephyrCompactWidgetProvider::class.java
        )
        return mgr.requestPinAppWidget(provider, null, null)
    }

    private fun buildCompactViews(
        context: Context,
        snapshot: WidgetPlaybackSnapshot,
        artwork: Bitmap?
    ): RemoteViews {
        return RemoteViews(context.packageName, R.layout.widget_zephyr_compact).apply {
            setTextViewText(R.id.widget_title, snapshot.title)
            setTextViewText(R.id.widget_subtitle, snapshot.subtitle)
            if (artwork != null) {
                setImageViewBitmap(R.id.widget_cover, artwork)
            } else {
                setImageViewResource(R.id.widget_cover, R.drawable.ic_zephyr_cover_vector)
            }
            setImageViewResource(
                R.id.widget_btn_play_pause,
                if (snapshot.isPlaying) R.drawable.ic_zephyr_pause else R.drawable.ic_zephyr_play
            )
            val openAppIntent = openAppPendingIntent(context)
            setOnClickPendingIntent(R.id.widget_cover, openAppIntent)
            setOnClickPendingIntent(R.id.widget_text_container, openAppIntent)
            setOnClickPendingIntent(R.id.widget_btn_prev, actionPendingIntent(context, ACTION_WIDGET_PREV, 101))
            setOnClickPendingIntent(R.id.widget_btn_play_pause, actionPendingIntent(context, ACTION_WIDGET_PLAY_PAUSE, 102))
            setOnClickPendingIntent(R.id.widget_btn_next, actionPendingIntent(context, ACTION_WIDGET_NEXT, 103))
        }
    }

    private fun buildExpandedViews(
        context: Context,
        snapshot: WidgetPlaybackSnapshot,
        artwork: Bitmap?
    ): RemoteViews {
        return RemoteViews(context.packageName, R.layout.widget_zephyr_expanded).apply {
            setTextViewText(R.id.widget_title, snapshot.title)
            setTextViewText(R.id.widget_subtitle, snapshot.subtitle)
            setTextViewText(R.id.widget_quality_badge, snapshot.qualityBadge)
            if (artwork != null) {
                setImageViewBitmap(R.id.widget_cover, artwork)
            } else {
                setImageViewResource(R.id.widget_cover, R.drawable.ic_zephyr_cover_vector)
            }
            setImageViewResource(
                R.id.widget_btn_play_pause,
                if (snapshot.isPlaying) R.drawable.ic_zephyr_pause else R.drawable.ic_zephyr_play
            )
            setImageViewResource(
                R.id.widget_btn_fav,
                if (snapshot.isFavorite) R.drawable.ic_zephyr_fav_filled else R.drawable.ic_zephyr_fav_border
            )
            setInt(
                R.id.widget_btn_shuffle,
                "setImageAlpha",
                if (snapshot.shuffleEnabled) 255 else 120
            )
            val progressPermille = if (snapshot.durationMs > 0L) {
                ((snapshot.positionMs * 1000L) / snapshot.durationMs).toInt().coerceIn(0, 1000)
            } else 0
            setProgressBar(R.id.widget_progress, 1000, progressPermille, false)
            setViewVisibility(R.id.widget_progress, View.VISIBLE)

            val openAppIntent = openAppPendingIntent(context)
            setOnClickPendingIntent(R.id.widget_cover, openAppIntent)
            setOnClickPendingIntent(R.id.widget_text_container, openAppIntent)
            setOnClickPendingIntent(R.id.widget_btn_shuffle, actionPendingIntent(context, ACTION_WIDGET_SHUFFLE, 201))
            setOnClickPendingIntent(R.id.widget_btn_prev, actionPendingIntent(context, ACTION_WIDGET_PREV, 202))
            setOnClickPendingIntent(R.id.widget_btn_play_pause, actionPendingIntent(context, ACTION_WIDGET_PLAY_PAUSE, 203))
            setOnClickPendingIntent(R.id.widget_btn_next, actionPendingIntent(context, ACTION_WIDGET_NEXT, 204))
            setOnClickPendingIntent(R.id.widget_btn_fav, actionPendingIntent(context, ACTION_WIDGET_FAV, 205))
        }
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ZephyrShortcutManager.ACTION_OPEN_NOW_PLAYING
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            300,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, ZephyrWidgetActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun loadScaledArtwork(context: Context, audioUri: String, seedTitle: String): Bitmap? {
        val seedKey = "$audioUri|$seedTitle"
        if (seedKey == lastArtworkUri && lastArtworkBitmap != null) {
            return lastArtworkBitmap
        }
        val bytes = if (audioUri.isNotBlank()) {
            AudioArtworkFetcher.extractEmbeddedPicture(context, audioUri)
        } else {
            null
        }
        if (bytes != null) {
            val decoded = runCatching {
                val opts = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                var sample = 1
                val maxSide = maxOf(opts.outWidth, opts.outHeight)
                while (maxSide / (sample * 2) >= 180) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            }.getOrNull()
            if (decoded != null) {
                lastArtworkUri = seedKey
                lastArtworkBitmap = decoded
                return decoded
            }
        }
        return runCatching {
            ProceduralCoverBitmapRenderer.render(
                seed = seedTitle.ifBlank { audioUri }.ifBlank { "MuZicBit" },
                sizePx = 180
            ).also { bmp ->
                lastArtworkUri = seedKey
                lastArtworkBitmap = bmp
            }
        }.getOrNull()
    }

    private fun saveSnapshot(context: Context, snapshot: WidgetPlaybackSnapshot) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString("title", snapshot.title)
            .putString("subtitle", snapshot.subtitle)
            .putString("badge", snapshot.qualityBadge)
            .putString("uri", snapshot.artworkUri)
            .putBoolean("playing", snapshot.isPlaying)
            .putBoolean("fav", snapshot.isFavorite)
            .putBoolean("shuffle", snapshot.shuffleEnabled)
            .putLong("pos", snapshot.positionMs)
            .putLong("dur", snapshot.durationMs)
            .apply()
    }

    private fun loadSnapshot(context: Context): WidgetPlaybackSnapshot {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return WidgetPlaybackSnapshot(
            title = sp.getString("title", "MuZicBit Offline") ?: "MuZicBit Offline",
            subtitle = sp.getString("subtitle", "Audio Hi-Res 32-bit Float") ?: "Audio Hi-Res 32-bit Float",
            qualityBadge = sp.getString("badge", "32-bit Float • DSP") ?: "32-bit Float • DSP",
            artworkUri = sp.getString("uri", "") ?: "",
            isPlaying = sp.getBoolean("playing", false),
            isFavorite = sp.getBoolean("fav", false),
            shuffleEnabled = sp.getBoolean("shuffle", false),
            positionMs = sp.getLong("pos", 0L),
            durationMs = sp.getLong("dur", 0L)
        )
    }
}
