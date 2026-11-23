package com.example.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.preferences.SettingsRepository
import com.example.model.PlaybackUiState
import com.example.model.RepeatMode
import com.example.model.Song
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Controlador central de reproducción conectado vía MediaController a PlaybackService.
 * Gestiona cola editable, crossfade configurable, shuffle, repeat, temporizador de apagado
 * y sincronización del estado para UI y Terminal.
 */
class PlaybackController(
    private val context: Context,
    private val equalizerProcessor: ZephyrEqualizerAudioProcessor,
    private val settingsRepository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    val visualizerBars: StateFlow<FloatArray> = equalizerProcessor.visualizerBars

    private var currentQueue: MutableList<Song> = mutableListOf()
    private var crossfadeSeconds: Int = 0
    private var sleepTimerJob: Job? = null
    private var positionTickerJob: Job? = null
    private var onTrackChangedCallback: (suspend (Song) -> Unit)? = null

    init {
        connectToService()
        observeSettings()
        observeSampleRate()
    }

    fun setOnTrackChangedListener(listener: suspend (Song) -> Unit) {
        onTrackChangedCallback = listener
    }

    private fun observeSettings() {
        scope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                crossfadeSeconds = settings.crossfadeSeconds
            }
        }
    }

    private fun observeSampleRate() {
        scope.launch {
            equalizerProcessor.activeSampleRateHz.collect { sr ->
                if (sr > 0) {
                    _uiState.update { it.copy(outputSampleRateHz = sr) }
                }
            }
        }
    }

    private fun connectToService() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val controller = future.get()
                mediaController = controller
                attachPlayerListener(controller)
                syncFromPlayer(controller)
                startPositionTicker()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun attachPlayerListener(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = player.currentMediaItemIndex
                val song = currentQueue.getOrNull(idx)
                syncFromPlayer(player)

                // Si estaba activo "Detener tras canción actual"
                if (_uiState.value.sleepAfterCurrentTrack &&
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                ) {
                    player.pause()
                    _uiState.update { it.copy(sleepAfterCurrentTrack = false) }
                }

                // Aplicar crossfade de entrada suave si está configurado
                if (crossfadeSeconds > 0 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    triggerFadeIn(crossfadeSeconds)
                } else {
                    equalizerProcessor.setFadeGain(1.0f)
                }

                if (song != null) {
                    scope.launch { onTrackChangedCallback?.invoke(song) }
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _uiState.update { it.copy(repeatMode = mapRepeatMode(repeatMode)) }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _uiState.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncFromPlayer(player)
            }
        })
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (true) {
                val player = mediaController
                if (player != null) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.takeIf { it > 0 } ?: _uiState.value.currentSong?.durationMs ?: 0L
                    _uiState.update { it.copy(positionMs = pos, durationMs = dur) }

                    // Aplicar fade-out progresivo al acercarse al final si crossfadeSeconds > 0
                    if (crossfadeSeconds > 0 && player.isPlaying && dur > crossfadeSeconds * 1000L * 2) {
                        val remainingMs = dur - pos
                        val fadeWindowMs = crossfadeSeconds * 1000L
                        if (remainingMs in 1..fadeWindowMs) {
                            val gain = (remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0.05f, 1f)
                            equalizerProcessor.setFadeGain(gain)
                        }
                    }
                }
                delay(200L)
            }
        }
    }

    private fun triggerFadeIn(seconds: Int) {
        scope.launch {
            val steps = (seconds * 10).coerceAtLeast(5)
            val stepDelay = (seconds * 1000L) / steps
            for (i in 1..steps) {
                equalizerProcessor.setFadeGain(i.toFloat() / steps.toFloat())
                delay(stepDelay)
            }
            equalizerProcessor.setFadeGain(1.0f)
        }
    }

    private fun syncFromPlayer(player: Player) {
        val idx = player.currentMediaItemIndex
        val currentSong = currentQueue.getOrNull(idx)
        _uiState.update {
            it.copy(
                currentSong = currentSong,
                queue = currentQueue.toList(),
                currentIndex = idx,
                isPlaying = player.isPlaying,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.takeIf { d -> d > 0 } ?: currentSong?.durationMs ?: 0L,
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = mapRepeatMode(player.repeatMode),
                audioSessionActive = currentSong != null
            )
        }
    }

    fun playQueue(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, songs.lastIndex)
        currentQueue = songs.toMutableList()
        val mediaItems = songs.map { it.toMediaItem() }
        val controller = mediaController ?: return
        equalizerProcessor.setFadeGain(1.0f)
        controller.setMediaItems(mediaItems, safeIndex, 0L)
        controller.prepare()
        controller.play()
        syncFromPlayer(controller)
        scope.launch { onTrackChangedCallback?.invoke(songs[safeIndex]) }
    }

    fun playNextInQueue(song: Song) {
        val controller = mediaController ?: return
        if (currentQueue.isEmpty()) {
            playQueue(listOf(song), 0)
            return
        }
        val insertIndex = (controller.currentMediaItemIndex + 1).coerceIn(0, currentQueue.size)
        currentQueue.add(insertIndex, song)
        controller.addMediaItem(insertIndex, song.toMediaItem())
        syncFromPlayer(controller)
    }

    fun addToQueue(song: Song) {
        val controller = mediaController ?: return
        if (currentQueue.isEmpty()) {
            playQueue(listOf(song), 0)
            return
        }
        currentQueue.add(song)
        controller.addMediaItem(song.toMediaItem())
        syncFromPlayer(controller)
    }

    fun removeFromQueue(index: Int) {
        val controller = mediaController ?: return
        if (index !in currentQueue.indices) return
        currentQueue.removeAt(index)
        controller.removeMediaItem(index)
        syncFromPlayer(controller)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val controller = mediaController ?: return
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices) return
        if (fromIndex == toIndex) return
        val item = currentQueue.removeAt(fromIndex)
        currentQueue.add(toIndex, item)
        controller.moveMediaItem(fromIndex, toIndex)
        syncFromPlayer(controller)
    }

    fun jumpToQueueIndex(index: Int) {
        val controller = mediaController ?: return
        if (index !in currentQueue.indices) return
        controller.seekToDefaultPosition(index)
        controller.play()
    }

    fun clearQueue() {
        val controller = mediaController ?: return
        currentQueue.clear()
        controller.clearMediaItems()
        syncFromPlayer(controller)
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) controller.pause() else controller.play()
    }

    fun play() {
        mediaController?.play()
    }

    fun pause() {
        mediaController?.pause()
    }

    fun seekTo(positionMs: Long) {
        mediaController?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun next() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) controller.seekToNextMediaItem()
    }

    fun previous() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3000L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        } else {
            controller.seekTo(0L)
        }
    }

    fun setShuffle(enabled: Boolean) {
        mediaController?.shuffleModeEnabled = enabled
    }

    fun toggleShuffle() {
        val controller = mediaController ?: return
        controller.shuffleModeEnabled = !controller.shuffleModeEnabled
    }

    fun setRepeatMode(mode: RepeatMode) {
        val controller = mediaController ?: return
        controller.repeatMode = when (mode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    fun cycleRepeatMode() {
        val next = when (_uiState.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        setRepeatMode(next)
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingMs = null, sleepAfterCurrentTrack = false) }
            return
        }
        val totalMs = minutes * 60_000L
        _uiState.update { it.copy(sleepTimerRemainingMs = totalMs, sleepAfterCurrentTrack = false) }
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L) {
                delay(1000L)
                remaining -= 1000L
                _uiState.update { it.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L)) }
            }
            mediaController?.pause()
            _uiState.update { it.copy(sleepTimerRemainingMs = null) }
        }
    }

    fun setSleepAfterCurrentTrack(enabled: Boolean) {
        sleepTimerJob?.cancel()
        _uiState.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepAfterCurrentTrack = enabled
            )
        }
    }

    fun updateSongInQueue(updated: Song) {
        var changed = false
        for (i in currentQueue.indices) {
            if (currentQueue[i].id == updated.id) {
                currentQueue[i] = updated
                changed = true
            }
        }
        if (changed) {
            _uiState.update { state ->
                state.copy(
                    queue = currentQueue.toList(),
                    currentSong = if (state.currentSong?.id == updated.id) updated else state.currentSong
                )
            }
        }
    }

    private fun mapRepeatMode(mode: Int): RepeatMode = when (mode) {
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    private fun Song.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setAlbumArtist(albumArtist)
            .setTrackNumber(trackNumber)
            .setDiscNumber(discNumber)
            .setGenre(genre)
            .build()
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metadata)
            .build()
    }
}
