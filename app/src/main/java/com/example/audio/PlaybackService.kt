package com.example.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.LibraryRepository
import com.example.model.DecoderPreference
import com.example.model.NotificationCustomizationSettings
import com.example.model.OutputEncodingPreference
import com.example.model.Song
import com.example.shortcut.ZephyrShortcutManager
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Servicio en segundo plano basado en Media3 MediaLibraryService:
 * - Configura ExoPlayer con cadena completa de AudioProcessors en 32-bit float.
 * - Prioriza decodificador nativo (MediaCodec) y utiliza Jellyfin FFmpeg como respaldo según preferencia.
 * - Provee árbol navegable y búsqueda offline para Android Auto.
 * - Soporta notificación multimedia personalizable con botones de Favorito, Aleatorio y formato Hi-Res.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private val equalizerProcessor: ZephyrEqualizerAudioProcessor by inject()
    private val dspCoordinator: ZephyrDspCoordinator by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val libraryRepository: LibraryRepository by inject()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaLibrarySession: MediaLibrarySession? = null

    @Volatile
    private var currentNotifSettings: NotificationCustomizationSettings = NotificationCustomizationSettings()

    @Volatile
    private var currentTrackIsFavorite: Boolean = false

    @Volatile
    private var activeDecoderPref: DecoderPreference = DecoderPreference.AUTO

    override fun onCreate() {
        super.onCreate()

        activeDecoderPref = dspCoordinator.dspSettings.value.decoderPreference
        val player = buildConfiguredExoPlayer(activeDecoderPref)

        val notificationProvider = ZephyrMediaNotificationProvider(this) {
            currentNotifSettings
        }
        setMediaNotificationProvider(notificationProvider)

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                action = ZephyrShortcutManager.ACTION_OPEN_NOW_PLAYING
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callback = ZephyrLibrarySessionCallback()
        mediaLibrarySession = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(sessionActivityIntent)
            .build()

        serviceScope.launch {
            settingsRepository.settingsFlow.collect { userSettings ->
                currentNotifSettings = userSettings.notificationSettings
                val newPref = userSettings.audioDsp.decoderPreference
                if (newPref != activeDecoderPref) {
                    activeDecoderPref = newPref
                    rebuildPlayerWithDecoderPreference(newPref)
                } else {
                    mediaLibrarySession?.player?.let { updateSessionCustomLayout(it) }
                }
            }
        }
    }

    private fun buildConfiguredExoPlayer(decoderPref: DecoderPreference): ExoPlayer {
        val outputPref = dspCoordinator.dspSettings.value.outputEncodingPreference
        val preferFloatSink = outputPref == OutputEncodingPreference.FLOAT_32 ||
            outputPref == OutputEncodingPreference.AUTO

        val extensionMode = when (decoderPref) {
            DecoderPreference.AUTO -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            DecoderPreference.NATIVE_ONLY -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            DecoderPreference.PREFER_FFMPEG -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        }

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(preferFloatSink)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(dspCoordinator.buildOrderedProcessors(equalizerProcessor))
                    .build()
            }
        }.setExtensionRendererMode(extensionMode)

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DsdAwareDataSource.Factory(this), extractorsFactory)
            )
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        attachPlayerTelemetryListeners(exoPlayer)
        return exoPlayer
    }

    private fun attachPlayerTelemetryListeners(player: ExoPlayer) {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                refreshFavoriteAndLayout(player)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                updateSessionCustomLayout(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateSessionCustomLayout(player)
            }
        })

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                val lower = decoderName.lowercase()
                val isFfmpeg = lower.contains("ffmpeg") || lower.contains("libav")
                val friendlyLabel = when {
                    isFfmpeg -> "FFmpeg Audio ($decoderName)"
                    lower.contains("raw") || lower.contains("pcm") -> "MediaCodec PCM / Bridge ($decoderName)"
                    else -> "MediaCodec Nativo ($decoderName)"
                }
                dspCoordinator.updateActiveDecoder(friendlyLabel, isFfmpeg)
            }
        })
    }

    private fun rebuildPlayerWithDecoderPreference(newPref: DecoderPreference) {
        val session = mediaLibrarySession ?: return
        val oldPlayer = session.player
        val count = oldPlayer.mediaItemCount
        val savedItems = if (count > 0) (0 until count).map { oldPlayer.getMediaItemAt(it) } else emptyList()
        val savedIndex = if (savedItems.isNotEmpty()) oldPlayer.currentMediaItemIndex.coerceIn(0, savedItems.lastIndex) else 0
        val savedPos = oldPlayer.currentPosition.coerceAtLeast(0L)
        val savedShuffle = oldPlayer.shuffleModeEnabled
        val savedRepeat = oldPlayer.repeatMode
        val wasPlaying = oldPlayer.playWhenReady

        val newPlayer = buildConfiguredExoPlayer(newPref)
        newPlayer.shuffleModeEnabled = savedShuffle
        newPlayer.repeatMode = savedRepeat
        if (savedItems.isNotEmpty()) {
            newPlayer.setMediaItems(savedItems, savedIndex, savedPos)
            newPlayer.prepare()
            newPlayer.playWhenReady = wasPlaying
        }

        session.player = newPlayer
        oldPlayer.release()
        updateSessionCustomLayout(newPlayer)
    }

    private fun refreshFavoriteAndLayout(player: Player) {
        val songId = extractSongId(player.currentMediaItem?.mediaId)
        if (songId == null) {
            currentTrackIsFavorite = false
            updateSessionCustomLayout(player)
            return
        }
        serviceScope.launch {
            val song = libraryRepository.getSongById(songId)
            currentTrackIsFavorite = song?.isFavorite ?: false
            updateSessionCustomLayout(player)
        }
    }

    private fun updateSessionCustomLayout(player: Player) {
        val session = mediaLibrarySession ?: return
        val layout = ZephyrMediaNotificationProvider.buildCustomLayout(
            settings = currentNotifSettings,
            isFavorite = currentTrackIsFavorite,
            shuffleEnabled = player.shuffleModeEnabled
        )
        session.setCustomLayout(layout)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private inner class ZephyrLibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val base = super.onConnect(session, controller)
            val cmds = base.availableSessionCommands.buildUpon()
                .add(SessionCommand(ZephyrMediaNotificationProvider.CUSTOM_ACTION_FAVORITE, Bundle.EMPTY))
                .add(SessionCommand(ZephyrMediaNotificationProvider.CUSTOM_ACTION_SHUFFLE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(cmds)
                .setAvailablePlayerCommands(base.availablePlayerCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ZephyrMediaNotificationProvider.CUSTOM_ACTION_SHUFFLE -> {
                    session.player.shuffleModeEnabled = !session.player.shuffleModeEnabled
                    updateSessionCustomLayout(session.player)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ZephyrMediaNotificationProvider.CUSTOM_ACTION_FAVORITE -> {
                    val songId = extractSongId(session.player.currentMediaItem?.mediaId)
                    if (songId != null) {
                        val future = SettableFuture.create<SessionResult>()
                        serviceScope.launch {
                            runCatching {
                                val song = libraryRepository.getSongById(songId)
                                if (song != null) {
                                    val updated = libraryRepository.setFavoriteStatus(song.id, !song.isFavorite)
                                    currentTrackIsFavorite = updated?.isFavorite ?: !song.isFavorite
                                    updateSessionCustomLayout(session.player)
                                }
                            }
                            future.set(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        return future
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            val future = SettableFuture.create<List<MediaItem>>()
            serviceScope.launch {
                val resolved = mediaItems.map { item ->
                    if (item.localConfiguration != null) {
                        item
                    } else {
                        val songId = extractSongId(item.mediaId)
                        val song = songId?.let { libraryRepository.getSongById(it) }
                        song?.toAutoPlayableMediaItem() ?: item
                    }
                }
                future.set(resolved)
            }
            return future
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = browsableFolderItem(NODE_ROOT, "MuZicBit", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val songId = extractSongId(mediaId)
            if (songId != null) {
                return suspendToLibraryFuture {
                    val song = libraryRepository.getSongById(songId)
                    if (song != null) {
                        LibraryResult.ofItem(song.toAutoPlayableMediaItem(), null)
                    } else {
                        LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                    }
                }
            }
            val title = when (mediaId) {
                NODE_ROOT -> "MuZicBit"
                NODE_RECENT -> "Recientes"
                NODE_SONGS -> "Canciones"
                NODE_ALBUMS -> "Álbumes"
                NODE_ARTISTS -> "Artistas"
                NODE_PLAYLISTS -> "Playlists"
                NODE_SMART_PLAYLISTS -> "Playlists inteligentes"
                NODE_FAVORITES -> "Favoritos"
                else -> mediaId.substringAfter(':', mediaId)
            }
            return Futures.immediateFuture(
                LibraryResult.ofItem(
                    browsableFolderItem(mediaId, title, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                    null
                )
            )
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            return suspendToLibraryFuture {
                val items: List<MediaItem> = when {
                    parentId == NODE_ROOT -> listOf(
                        browsableFolderItem(NODE_RECENT, "Reproducidas recientemente", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, artworkResId = R.drawable.ic_zephyr_history),
                        browsableFolderItem(NODE_FAVORITES, "Favoritos", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, artworkResId = R.drawable.ic_zephyr_fav_filled),
                        browsableFolderItem(NODE_PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, artworkResId = R.drawable.ic_zephyr_playlist),
                        browsableFolderItem(NODE_SMART_PLAYLISTS, "Playlists inteligentes", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, artworkResId = R.drawable.ic_zephyr_smart),
                        browsableFolderItem(NODE_ALBUMS, "Álbumes", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, artworkResId = R.drawable.ic_zephyr_album),
                        browsableFolderItem(NODE_ARTISTS, "Artistas", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, artworkResId = R.drawable.ic_zephyr_artist),
                        browsableFolderItem(NODE_SONGS, "Todas las canciones", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, artworkResId = R.drawable.ic_zephyr_music)
                    )
                    parentId == NODE_RECENT -> libraryRepository.observeRecentlyPlayed(40).first()
                        .map { it.toAutoPlayableMediaItem() }
                    parentId == NODE_FAVORITES -> libraryRepository.observeFavorites("").first()
                        .map { it.toAutoPlayableMediaItem() }
                    parentId == NODE_SONGS -> libraryRepository.getAllSongsSnapshot()
                        .map { it.toAutoPlayableMediaItem() }
                    parentId == NODE_ALBUMS -> libraryRepository.observeAlbums("").first().map { alb ->
                        browsableFolderItem(
                            "$PREFIX_ALBUM${alb.albumName}",
                            alb.albumName,
                            MediaMetadata.MEDIA_TYPE_ALBUM,
                            subtitle = "${alb.albumArtist} • ${alb.trackCount} pistas",
                            artworkResId = R.drawable.ic_zephyr_album
                        )
                    }
                    parentId == NODE_ARTISTS -> libraryRepository.observeArtists("").first().map { art ->
                        browsableFolderItem(
                            "$PREFIX_ARTIST${art.artistName}",
                            art.artistName,
                            MediaMetadata.MEDIA_TYPE_ARTIST,
                            subtitle = "${art.albumCount} álbumes • ${art.trackCount} pistas",
                            artworkResId = R.drawable.ic_zephyr_artist
                        )
                    }
                    parentId == NODE_PLAYLISTS -> libraryRepository.observePlaylists().first().map { pl ->
                        browsableFolderItem(
                            "$PREFIX_PLAYLIST${pl.id}",
                            pl.name,
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            subtitle = "${pl.songCount} canciones",
                            artworkResId = R.drawable.ic_zephyr_playlist
                        )
                    }
                    parentId == NODE_SMART_PLAYLISTS -> libraryRepository.observeSmartPlaylists().first().map { sp ->
                        browsableFolderItem(
                            "$PREFIX_SMART${sp.id}",
                            sp.name,
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            subtitle = sp.rulesSummary(),
                            artworkResId = R.drawable.ic_zephyr_smart
                        )
                    }
                    parentId.startsWith(PREFIX_ALBUM) -> {
                        val albumName = parentId.removePrefix(PREFIX_ALBUM)
                        libraryRepository.observeAlbumSongs(albumName).first()
                            .map { it.toAutoPlayableMediaItem() }
                    }
                    parentId.startsWith(PREFIX_ARTIST) -> {
                        val artistName = parentId.removePrefix(PREFIX_ARTIST)
                        libraryRepository.observeArtistSongs(artistName).first()
                            .map { it.toAutoPlayableMediaItem() }
                    }
                    parentId.startsWith(PREFIX_PLAYLIST) -> {
                        val plId = parentId.removePrefix(PREFIX_PLAYLIST).toLongOrNull() ?: -1L
                        libraryRepository.getPlaylistSongsSnapshot(plId)
                            .map { it.toAutoPlayableMediaItem() }
                    }
                    parentId.startsWith(PREFIX_SMART) -> {
                        val spId = parentId.removePrefix(PREFIX_SMART).toLongOrNull() ?: -1L
                        val sp = libraryRepository.observeSmartPlaylists().first().find { it.id == spId }
                        if (sp != null) {
                            libraryRepository.evaluateSmartPlaylistNow(sp).map { it.toAutoPlayableMediaItem() }
                        } else emptyList()
                    }
                    else -> emptyList()
                }

                val safePage = page.coerceAtLeast(0)
                val safeSize = pageSize.coerceAtLeast(1)
                val from = safePage * safeSize
                val paged = if (from >= items.size) emptyList() else items.subList(from, minOf(items.size, from + safeSize))
                LibraryResult.ofItemList(paged, params)
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch {
                val count = runCatching { libraryRepository.searchSongs(query, 80).size }.getOrDefault(0)
                session.notifySearchResultChanged(browser, query, count, params)
                future.set(LibraryResult.ofVoid(params))
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            return suspendToLibraryFuture {
                val results = libraryRepository.searchSongs(query, 80)
                    .map { it.toAutoPlayableMediaItem() }
                val safePage = page.coerceAtLeast(0)
                val safeSize = pageSize.coerceAtLeast(1)
                val from = safePage * safeSize
                val paged = if (from >= results.size) emptyList() else results.subList(from, minOf(results.size, from + safeSize))
                LibraryResult.ofItemList(paged, params)
            }
        }
    }

    private fun <T : Any> suspendToLibraryFuture(
        block: suspend () -> LibraryResult<T>
    ): ListenableFuture<LibraryResult<T>> {
        val future = SettableFuture.create<LibraryResult<T>>()
        serviceScope.launch {
            val res: LibraryResult<T> = try {
                block()
            } catch (_: Throwable) {
                LibraryResult.ofError<T>(LibraryResult.RESULT_ERROR_UNKNOWN)
            }
            future.set(res)
        }
        return future
    }

    private fun browsableFolderItem(
        mediaId: String,
        title: String,
        mediaType: Int,
        subtitle: String? = null,
        artworkResId: Int = R.drawable.ic_zephyr_folder
    ): MediaItem {
        val artworkUri = Uri.parse("android.resource://$packageName/$artworkResId")
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun Song.toAutoPlayableMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putString(
                ZephyrMediaNotificationProvider.EXTRA_AUDIO_FORMAT_BADGE,
                formatInfo().toDisplayBadge()
            )
        }
        val fallbackCoverUri = Uri.parse("android.resource://$packageName/${R.drawable.ic_zephyr_cover_vector}")
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setAlbumArtist(albumArtist)
            .setComposer(composer)
            .setTrackNumber(trackNumber)
            .setDiscNumber(discNumber)
            .setGenre(genre)
            .setArtworkUri(fallbackCoverUri)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun extractSongId(mediaId: String?): Long? {
        if (mediaId.isNullOrBlank()) return null
        return mediaId.removePrefix(PREFIX_SONG).toLongOrNull()
    }

    companion object {
        private const val NODE_ROOT = "zephyr_root"
        private const val NODE_RECENT = "zephyr_recent"
        private const val NODE_SONGS = "zephyr_songs"
        private const val NODE_ALBUMS = "zephyr_albums"
        private const val NODE_ARTISTS = "zephyr_artists"
        private const val NODE_PLAYLISTS = "zephyr_playlists"
        private const val NODE_SMART_PLAYLISTS = "zephyr_smart_playlists"
        private const val NODE_FAVORITES = "zephyr_favorites"

        private const val PREFIX_ALBUM = "album:"
        private const val PREFIX_ARTIST = "artist:"
        private const val PREFIX_PLAYLIST = "playlist:"
        private const val PREFIX_SMART = "smart:"
        private const val PREFIX_SONG = "song:"
    }
}
