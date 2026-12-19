package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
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
     * Configura Coil con ahorro de RAM (RGB_565 en carátulas opacas, 15% RAM máx)
     * y caché en disco acotada a 100 MB para fluidez en +10,000 carátulas.
     */
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(AudioArtworkFetcher.Factory(this@ZephyrApp))
            }
            .allowRgb565(true)
            .respectCacheHeaders(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("zephyr_art_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .build()
    }

    companion object {
        const val PLAYBACK_CHANNEL_ID = "zephyr_playback"
        const val UPDATES_CHANNEL_ID = "muzicbit_updates"
    }
}
