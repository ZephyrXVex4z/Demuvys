package com.example.audio

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.example.model.Song
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Adaptador Media3 [SimpleBasePlayer] para el modo Reproductor de Mezcla.
 * Expone la pista actual de la playlist mixeada hacia [PlaybackService] y MediaSession
 * para conservar notificación multimedia, pantalla de bloqueo, auriculares y controles externos.
 */
@OptIn(UnstableApi::class)
class MixedPlaylistSessionPlayer(
    private val stateProvider: () -> Snapshot,
    private val onPlayPauseRequested: (Boolean) -> Unit,
    private val onSeekRequested: (mediaItemIndex: Int, positionMs: Long) -> Unit,
    private val onNextRequested: () -> Unit,
    private val onPreviousRequested: () -> Unit,
    private val onStopRequested: () -> Unit
) : SimpleBasePlayer(Looper.getMainLooper()) {

    data class Snapshot(
        val isActive: Boolean,
        val isPlaying: Boolean,
        val songs: List<Song>,
        val currentIndex: Int,
        val positionMs: Long,
        val durationMs: Long,
        val transitionBadge: String
    )

    private val mainHandler = Handler(Looper.getMainLooper())

    fun notifyStateUpdated() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            invalidateState()
        } else {
            mainHandler.post { invalidateState() }
        }
    }

    override fun getState(): State {
        val snap = stateProvider()
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE
            )
            .build()

        val items = snap.songs.mapIndexed { idx, song ->
            val extras = Bundle().apply {
                putString(
                    ZephyrMediaNotificationProvider.EXTRA_AUDIO_FORMAT_BADGE,
                    snap.transitionBadge.ifBlank { "MEZCLA • ${song.formatInfo().toDisplayBadge()}" }
                )
            }
            val meta = MediaMetadata.Builder()
                .setTitle(song.title)
                .setArtist(song.displayArtist())
                .setAlbumTitle(song.album)
                .setGenre(song.genre)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setExtras(extras)
                .build()
            val mediaItem = MediaItem.Builder()
                .setMediaId("mix_${song.id}_$idx")
                .setMediaMetadata(meta)
                .build()
            MediaItemData.Builder("mix_${song.id}_$idx")
                .setMediaItem(mediaItem)
                .setMediaMetadata(meta)
                .setDurationUs((song.durationMs.coerceAtLeast(1000L)) * 1000L)
                .build()
        }

        val builder = State.Builder()
            .setAvailableCommands(commands)
            .setAudioAttributes(AudioAttributes.DEFAULT)
            .setPlaybackState(if (snap.isActive && items.isNotEmpty()) Player.STATE_READY else Player.STATE_IDLE)
            .setPlayWhenReady(snap.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs { stateProvider().positionMs.coerceAtLeast(0L) }

        if (items.isNotEmpty()) {
            builder.setPlaylist(items)
            builder.setCurrentMediaItemIndex(snap.currentIndex.coerceIn(0, items.lastIndex))
        } else {
            builder.setCurrentMediaItemIndex(C.INDEX_UNSET)
        }
        return builder.build()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        onPlayPauseRequested(playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int
    ): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> onNextRequested()

            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> onPreviousRequested()

            else -> {
                val safeIndex = if (mediaItemIndex == C.INDEX_UNSET) {
                    stateProvider().currentIndex
                } else {
                    mediaItemIndex
                }
                onSeekRequested(safeIndex, positionMs.coerceAtLeast(0L))
            }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        onStopRequested()
        return Futures.immediateVoidFuture()
    }
}
