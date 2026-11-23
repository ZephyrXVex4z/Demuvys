package com.example.audio

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.example.R
import com.example.ZephyrApp
import com.example.model.NotificationCustomizationSettings
import com.google.common.collect.ImmutableList

/**
 * Proveedor de notificación multimedia Media3 personalizable para Zephyr:
 * - Permite activar/ocultar botones de salto Anterior/Siguiente, Favorito y Aleatorio.
 * - Muestra opcionalmente el formato de audio Hi-Res en el subtítulo de la notificación.
 * - Permite activar o desactivar la colorización automática desde la carátula.
 */
@OptIn(UnstableApi::class)
class ZephyrMediaNotificationProvider(
    context: Context,
    private val settingsProvider: () -> NotificationCustomizationSettings
) : DefaultMediaNotificationProvider(
    context,
    NotificationIdProvider { DEFAULT_NOTIFICATION_ID },
    ZephyrApp.PLAYBACK_CHANNEL_ID,
    R.string.notification_channel_playback
) {

    init {
        setSmallIcon(R.drawable.ic_zephyr_music)
    }

    override fun getMediaButtons(
        session: MediaSession,
        playerCommands: Player.Commands,
        customLayout: ImmutableList<CommandButton>,
        showPauseButton: Boolean
    ): ImmutableList<CommandButton> {
        val cfg = settingsProvider()
        val baseButtons = super.getMediaButtons(session, playerCommands, customLayout, showPauseButton)
        val filtered = baseButtons.filter { btn ->
            val cmd = btn.playerCommand
            val isSeekBtn = cmd == Player.COMMAND_SEEK_TO_PREVIOUS ||
                cmd == Player.COMMAND_SEEK_TO_NEXT ||
                cmd == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ||
                cmd == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            if (isSeekBtn && !cfg.showSeekButtons) return@filter false

            val customAction = btn.sessionCommand?.customAction
            if (customAction == CUSTOM_ACTION_FAVORITE && !cfg.showFavoriteButton) return@filter false
            if (customAction == CUSTOM_ACTION_SHUFFLE && !cfg.showShuffleButton) return@filter false
            true
        }
        return ImmutableList.copyOf(filtered)
    }

    override fun addNotificationActions(
        mediaSession: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        builder: NotificationCompat.Builder,
        actionFactory: MediaNotification.ActionFactory
    ): IntArray {
        val cfg = settingsProvider()
        builder.setColorized(cfg.colorized)
        return super.addNotificationActions(mediaSession, mediaButtons, builder, actionFactory)
    }

    override fun getNotificationContentText(metadata: MediaMetadata): CharSequence? {
        val baseText = super.getNotificationContentText(metadata)?.toString()
        val cfg = settingsProvider()
        if (!cfg.showFormatInSubtitle) return baseText
        val badge = metadata.extras?.getString(EXTRA_AUDIO_FORMAT_BADGE)?.takeIf { it.isNotBlank() }
            ?: return baseText
        return when {
            baseText.isNullOrBlank() -> badge
            baseText.contains(badge) -> baseText
            else -> "$baseText • $badge"
        }
    }

    companion object {
        const val CUSTOM_ACTION_FAVORITE = "com.example.session.ACTION_TOGGLE_FAVORITE"
        const val CUSTOM_ACTION_SHUFFLE = "com.example.session.ACTION_TOGGLE_SHUFFLE"
        const val EXTRA_AUDIO_FORMAT_BADGE = "zephyr_audio_format_badge"

        fun buildCustomLayout(
            settings: NotificationCustomizationSettings,
            isFavorite: Boolean,
            shuffleEnabled: Boolean
        ): ImmutableList<CommandButton> {
            val builder = ImmutableList.Builder<CommandButton>()
            if (settings.showFavoriteButton) {
                val favIcon = if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
                builder.add(
                    CommandButton.Builder(favIcon)
                        .setDisplayName(if (isFavorite) "Quitar favorito" else "Favorito")
                        .setSessionCommand(androidx.media3.session.SessionCommand(CUSTOM_ACTION_FAVORITE, Bundle.EMPTY))
                        .setEnabled(true)
                        .build()
                )
            }
            if (settings.showShuffleButton) {
                val shufIcon = if (shuffleEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF
                builder.add(
                    CommandButton.Builder(shufIcon)
                        .setDisplayName(if (shuffleEnabled) "Aleatorio activo" else "Aleatorio")
                        .setSessionCommand(androidx.media3.session.SessionCommand(CUSTOM_ACTION_SHUFFLE, Bundle.EMPTY))
                        .setEnabled(true)
                        .build()
                )
            }
            return builder.build()
        }
    }
}
