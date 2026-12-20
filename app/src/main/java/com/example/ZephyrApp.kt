package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.os.Build
import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.coil.ArtworkCacheEngine
import com.example.data.coil.ArtworkCacheMetrics
import com.example.data.coil.AudioArtKeyer
import com.example.data.coil.AudioArtworkFetcher
import com.example.di.appModule
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.terminal.TerminalEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.getKoin
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

/**
 * Clase Application de Zephyr.
 * Inicializa Koin, sistema de registro offline, caché de portadas Coil optimizada en RAM,
 * canal de notificaciones y ejecuta el script de inicio (.zx) en modo seguro.
 */
class ZephyrApp : Application(), ImageLoaderFactory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        startKoin {
            androidContext(this@ZephyrApp)
            modules(appModule)
        }

        val logManager: ZephyrLogManager = getKoin().get()
        logManager.installUncaughtExceptionHandler()

        createNotificationChannel()

        // Ejecutar script de inicio configurado (ej. startup.zx) tras el primer frame de interfaz
        appScope.launch {
            delay(450L)
            runCatching {
                val capManager: CapabilityManager = getKoin().get()
                if (capManager.isEnabled(CapabilityIds.ZX_SCRIPTING)) {
                    val engine: TerminalEngine = getKoin().get()
                    engine.runStartupScriptIfConfigured()
                }
            }.onFailure { err ->
                logManager.e(LogCategory.SYSTEM, "ZephyrApp", "Error ejecutando script de inicio", err)
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching {
            val loader = Coil.imageLoader(this)
            loader.memoryCache?.trimMemory(level)
            if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                AudioArtworkFetcher.clearAccentCache()
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching {
            Coil.imageLoader(this).memoryCache?.clear()
            AudioArtworkFetcher.clearAccentCache()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                PLAYBACK_CHANNEL_ID,
                getString(R.string.notification_channel_playback),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_playback_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)

            val updatesChannel = NotificationChannel(
                UPDATES_CHANNEL_ID,
                getString(R.string.notification_channel_updates),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.notification_channel_updates_desc)
            }
            nm?.createNotificationChannel(updatesChannel)
        }
    }

    /**
     * Configura Coil con Keyer determinista, ahorro de RAM (RGB_565, 20% por defecto configurable 10/20/30%)
     * y caché en disco acotada (100 MB por defecto) para fluidez en bibliotecas grandes.
     */
    override fun newImageLoader(): ImageLoader {
        val memPercent = ArtworkCacheEngine.readSavedMemoryPercent(this)
        val diskMb = ArtworkCacheEngine.readSavedDiskMaxMb(this)
        return buildImageLoader(this, memPercent, diskMb)
    }

    companion object {
        const val PLAYBACK_CHANNEL_ID = "zephyr_playback"
        const val UPDATES_CHANNEL_ID = "muzicbit_updates"

        fun buildImageLoader(
            context: Context,
            memoryPercent: Int = ArtworkCacheEngine.DEFAULT_MEMORY_PERCENT,
            diskMaxMb: Int = ArtworkCacheEngine.DEFAULT_DISK_CACHE_MB
        ): ImageLoader {
            val appCtx = context.applicationContext
            val safeMemPercent = when (memoryPercent) {
                10, 20, 30 -> memoryPercent
                else -> ArtworkCacheEngine.DEFAULT_MEMORY_PERCENT
            }
            val safeDiskMb = diskMaxMb.coerceIn(20, 1024)
            val maxDiskBytes = safeDiskMb * 1024L * 1024L
            ArtworkCacheMetrics.setConfiguredLimits(safeMemPercent, maxDiskBytes)

            return ImageLoader.Builder(appCtx)
                .components {
                    add(AudioArtKeyer(appCtx))
                    add(AudioArtworkFetcher.Factory(appCtx))
                }
                .allowRgb565(true)
                .respectCacheHeaders(false)
                .memoryCache {
                    MemoryCache.Builder(appCtx)
                        .maxSizePercent(safeMemPercent / 100.0)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(appCtx.cacheDir.resolve(ArtworkCacheEngine.ROOT_CACHE_DIR))
                        .maxSizeBytes(maxDiskBytes)
                        .build()
                }
                .crossfade(false)
                .build()
        }

        fun rebuildImageLoader(
            context: Context,
            memoryPercent: Int,
            diskMaxMb: Int
        ) {
            val appCtx = context.applicationContext
            ArtworkCacheEngine.saveLimitsToPrefs(appCtx, memoryPercent, diskMaxMb)
            Coil.setImageLoader(buildImageLoader(appCtx, memoryPercent, diskMaxMb))
            ArtworkCacheEngine.bumpCacheGeneration()
            ArtworkCacheMetrics.snapshot(appCtx)
        }
    }
}
