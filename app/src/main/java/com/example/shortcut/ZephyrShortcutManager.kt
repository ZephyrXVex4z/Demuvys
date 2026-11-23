package com.example.shortcut

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.model.PlaylistSummary

/**
 * Gestor de atajos de app (App Shortcuts) estáticos y dinámicos para acceso rápido
 * a reproducción aleatoria, ecualizador, terminal shell, búsqueda y playlists frecuentes.
 */
object ZephyrShortcutManager {
    const val ACTION_SHORTCUT_SHUFFLE_ALL = "com.example.action.SHORTCUT_SHUFFLE_ALL"
    const val ACTION_SHORTCUT_EQUALIZER = "com.example.action.SHORTCUT_EQUALIZER"
    const val ACTION_SHORTCUT_TERMINAL = "com.example.action.SHORTCUT_TERMINAL"
    const val ACTION_SHORTCUT_SEARCH = "com.example.action.SHORTCUT_SEARCH"
    const val ACTION_SHORTCUT_PLAY_PLAYLIST = "com.example.action.SHORTCUT_PLAY_PLAYLIST"
    const val ACTION_OPEN_NOW_PLAYING = "com.example.action.OPEN_NOW_PLAYING"
    const val EXTRA_PLAYLIST_ID = "extra_playlist_id"

    fun updateDynamicShortcuts(context: Context, playlists: List<PlaylistSummary>) {
        runCatching {
            val dynamic = playlists
                .filter { it.songCount > 0 }
                .take(3)
                .mapIndexed { idx, playlist ->
                    val intent = Intent(context, MainActivity::class.java).apply {
                        action = ACTION_SHORTCUT_PLAY_PLAYLIST
                        putExtra(EXTRA_PLAYLIST_ID, playlist.id)
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    ShortcutInfoCompat.Builder(context, "zephyr_pl_${playlist.id}")
                        .setShortLabel(playlist.name.take(18))
                        .setLongLabel("Reproducir ${playlist.name} (${playlist.songCount})")
                        .setIcon(IconCompat.createWithResource(context, R.drawable.ic_zephyr_music))
                        .setIntent(intent)
                        .setRank(idx + 1)
                        .build()
                }
            ShortcutManagerCompat.setDynamicShortcuts(context, dynamic)
        }
    }
}
