// Copyright © 2026 Zephyr. Todos los derechos reservados.
@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.ui.screens.nowplaying

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AppIcon
import com.example.model.AudioOutputDeviceType
import com.example.model.CastUiState
import com.example.model.PlaybackUiState
import com.example.model.Song
import com.example.model.UserSettings
import com.example.ui.components.AudioDiagnosticsSheet
import com.example.ui.components.BatchLyricsImportReportDialog
import com.example.ui.components.CastCompatibilityDialog
import com.example.ui.components.CastDevicePickerSheet
import com.example.ui.components.LyricsCustomizationSheet
import com.example.ui.components.LyricsImportErrorDialog
import com.example.ui.components.LyricsImportPreviewDialog
import com.example.ui.components.LyricsProvidersSheet
import com.example.ui.components.ManualOnlineMatchDialog
import com.example.ui.components.OnlineLyricsSearchSheet
import com.example.ui.components.SavedLyricsManagerSheet
import com.example.ui.components.SingleMetadataEditorSheet
import com.example.ui.components.SongArtwork
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.SongRatingPickerForSongDialog
import com.example.ui.components.SongTechnicalInfoDialog
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.ZephyrModalBottomSheet
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel

@Composable
internal fun NowPlayingSheetsAndDialogs(
    song: Song?,
    playbackState: PlaybackUiState,
    settings: UserSettings,
    activeOutputDeviceType: AudioOutputDeviceType,
    albumAccentColor: Color?,
    castState: CastUiState,
    currentSongRating: Float,
    canRatings: Boolean,
    canAutoLyrics: Boolean,
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel,
    showMetadataEditor: Boolean,
    onDismissMetadataEditor: () -> Unit,
    showRatingDialog: Boolean,
    onDismissRatingDialog: () -> Unit,
    showLyricsOptionsSheet: Boolean,
    onDismissLyricsOptionsSheet: () -> Unit,
    showOnlineLyricsSearchSheet: Boolean,
    onOpenOnlineLyricsSearchSheet: () -> Unit,
    onDismissOnlineLyricsSearchSheet: () -> Unit,
    showSavedLyricsManagerSheet: Boolean,
    onOpenSavedLyricsManagerSheet: () -> Unit,
    onDismissSavedLyricsManagerSheet: () -> Unit,
    showLyricsProvidersSheet: Boolean,
    onOpenLyricsProvidersSheet: () -> Unit,
    onDismissLyricsProvidersSheet: () -> Unit,
    showDiagnosticsSheet: Boolean,
    onDismissDiagnosticsSheet: () -> Unit,
    showTechInfoDialog: Boolean,
    onDismissTechInfoDialog: () -> Unit,
    showManualOnlineMatchDialog: Boolean,
    onOpenManualOnlineMatchDialog: () -> Unit,
    onDismissManualOnlineMatchDialog: () -> Unit,
    showCastSheet: Boolean,
    onDismissCastSheet: () -> Unit,
    showQueueSheet: Boolean,
    onDismissQueueSheet: () -> Unit,
    showSleepDialog: Boolean,
    onDismissSleepDialog: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onLaunchBatchLyricsImport: () -> Unit,
    canAutoMix: Boolean = false,
    onAutoMixQueue: () -> Unit = {}
) {
    if (showMetadataEditor && song != null) {
        SingleMetadataEditorSheet(
            song = song,
            onDismiss = onDismissMetadataEditor,
            onSave = { edit ->
                playerViewModel.editCurrentSongMetadata(edit)
                onDismissMetadataEditor()
            }
        )
    }

    if (showRatingDialog && song != null) {
        val ratingSettings by playerViewModel.ratingSettings.collectAsStateWithLifecycle()
        SongRatingPickerForSongDialog(
            song = song,
            currentRating = currentSongRating,
            allowHalfStars = ratingSettings.allowHalfStars,
            onSelectRating = { playerViewModel.rateCurrentSong(it) },
            onDismiss = onDismissRatingDialog
        )
    }

    if (showLyricsOptionsSheet) {
        val savedLyricsCount by settingsViewModel.savedLyricsCount.collectAsStateWithLifecycle()
        val bulkLyricsProgress by settingsViewModel.bulkLyricsProgress.collectAsStateWithLifecycle()
        val pendingLyricsJobsCount by settingsViewModel.pendingLyricsJobsCount.collectAsStateWithLifecycle()
        LyricsCustomizationSheet(
            settings = settings,
            settingsViewModel = settingsViewModel,
            currentSong = song,
            albumAccentColor = albumAccentColor,
            onDismiss = onDismissLyricsOptionsSheet,
            savedLyricsCount = savedLyricsCount,
            bulkProgress = bulkLyricsProgress,
            pendingJobsCount = pendingLyricsJobsCount,
            activeOutputDeviceType = activeOutputDeviceType,
            onOpenSavedLyricsManager = {
                onDismissLyricsOptionsSheet()
                onOpenSavedLyricsManagerSheet()
            },
            onOpenOnlineSearch = onOpenOnlineLyricsSearchSheet,
            onOpenLyricsProviders = {
                onDismissLyricsOptionsSheet()
                onOpenLyricsProvidersSheet()
            },
            onImportBatchLyrics = onLaunchBatchLyricsImport
        )
    }

    if (showOnlineLyricsSearchSheet && song != null) {
        val onlineSearchResults by playerViewModel.onlineSearchResults.collectAsStateWithLifecycle()
        val isSearchingOnlineLyrics by playerViewModel.isSearchingOnlineLyrics.collectAsStateWithLifecycle()
        val onlineLyricsError by playerViewModel.onlineLyricsError.collectAsStateWithLifecycle()
        OnlineLyricsSearchSheet(
            song = song,
            onlineSearchEnabled = settings.onlineLyricsSearchEnabled,
            results = onlineSearchResults,
            isSearching = isSearchingOnlineLyrics,
            errorMessage = onlineLyricsError,
            onSearch = { title, artist, album ->
                playerViewModel.searchOnlineLyrics(title, artist, album)
            },
            onEnableAndSearch = { title, artist, album ->
                playerViewModel.enableOnlineLyricsAndSearch(title, artist, album)
            },
            onApplyCandidate = { candidate, saveBesideSong ->
                playerViewModel.applyOnlineLyrics(song, candidate, alsoSaveBesideSong = saveBesideSong)
            },
            onDismiss = {
                playerViewModel.clearOnlineLyricsSearch()
                onDismissOnlineLyricsSearchSheet()
            }
        )
    }

    if (showSavedLyricsManagerSheet) {
        val savedLyrics by settingsViewModel.savedLyrics.collectAsStateWithLifecycle()
        val bulkLyricsProgress by settingsViewModel.bulkLyricsProgress.collectAsStateWithLifecycle()
        val pendingLyricsJobsCount by settingsViewModel.pendingLyricsJobsCount.collectAsStateWithLifecycle()
        val isBatchImportingLyrics by settingsViewModel.isBatchImportingLyrics.collectAsStateWithLifecycle()
        SavedLyricsManagerSheet(
            savedLyrics = savedLyrics,
            bulkProgress = bulkLyricsProgress,
            onlineSearchEnabled = settings.onlineLyricsSearchEnabled,
            onToggleOnlineSearch = { settingsViewModel.setOnlineLyricsSearchEnabled(it) },
            onStartBulkDownload = { settingsViewModel.startBulkLyricsDownload() },
            onCancelBulkDownload = { settingsViewModel.cancelBulkLyricsDownload() },
            onUpdateLyrics = { entry, raw ->
                settingsViewModel.saveEditedSavedLyrics(entry, raw)
                playerViewModel.reloadCurrentLyrics()
            },
            onExportBesideSong = { entry -> settingsViewModel.exportSavedLyricsBesideSong(entry) },
            onDeleteLyrics = { uri ->
                settingsViewModel.deleteSavedLyrics(uri)
                playerViewModel.reloadCurrentLyrics()
            },
            onDismiss = onDismissSavedLyricsManagerSheet,
            onlineLyricsMode = settings.onlineLyricsMode,
            wifiOnly = settings.onlineLyricsWifiOnly,
            autoLyricsAllowed = canAutoLyrics,
            pendingJobsCount = pendingLyricsJobsCount,
            onChangeOnlineMode = { settingsViewModel.setOnlineLyricsMode(it) },
            onToggleWifiOnly = { settingsViewModel.setOnlineLyricsWifiOnly(it) },
            onStartBulkUpgrade = { settingsViewModel.startBulkLyricsUpgrade() },
            onRevertToOriginal = { entry ->
                settingsViewModel.revertSavedLyricsToOriginal(entry)
                playerViewModel.reloadCurrentLyrics()
            },
            isBatchImportingLyrics = isBatchImportingLyrics,
            onImportBatchLyrics = onLaunchBatchLyricsImport,
            onOpenProviders = {
                onDismissSavedLyricsManagerSheet()
                onOpenLyricsProvidersSheet()
            }
        )
    }

    if (showLyricsProvidersSheet) {
        val lyricsProvidersUiState by settingsViewModel.lyricsProvidersUiState.collectAsStateWithLifecycle()
        LyricsProvidersSheet(
            providers = lyricsProvidersUiState,
            onlineSearchEnabled = settings.onlineLyricsSearchEnabled,
            onToggleOnlineSearch = { settingsViewModel.setOnlineLyricsSearchEnabled(it) },
            onToggleProviderEnabled = { id, enabled -> settingsViewModel.setLyricsProviderEnabled(id, enabled) },
            onMovePriority = { id, delta -> settingsViewModel.moveLyricsProviderPriority(id, delta) },
            onDismiss = onDismissLyricsProvidersSheet
        )
    }

    val lyricsImportPreview by playerViewModel.lyricsImportPreview.collectAsStateWithLifecycle()
    lyricsImportPreview?.let { preview ->
        if (song != null) {
            LyricsImportPreviewDialog(
                preview = preview,
                songTitle = song.title,
                onConfirm = { alsoSave ->
                    playerViewModel.confirmLyricsImport(preview, alsoSaveLrcBesideSong = alsoSave)
                },
                onDismiss = { playerViewModel.dismissLyricsImportPreview() }
            )
        }
    }

    val lyricsImportError by playerViewModel.lyricsImportError.collectAsStateWithLifecycle()
    lyricsImportError?.let { errorMsg ->
        LyricsImportErrorDialog(
            message = errorMsg,
            onDismiss = { playerViewModel.clearLyricsImportError() }
        )
    }

    val batchLyricsImportReport by settingsViewModel.batchLyricsImportReport.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(batchLyricsImportReport) {
        if (batchLyricsImportReport != null) {
            playerViewModel.reloadCurrentLyrics()
        }
    }
    batchLyricsImportReport?.let { report ->
        BatchLyricsImportReportDialog(
            report = report,
            onDismiss = { settingsViewModel.dismissBatchLyricsReport() }
        )
    }

    if (showDiagnosticsSheet) {
        val dspTelemetry by playerViewModel.dspTelemetry.collectAsStateWithLifecycle()
        val activeDevice by playerViewModel.activeDevice.collectAsStateWithLifecycle()
        val report = remember(
            song?.id,
            playbackState.outputSampleRateHz,
            dspTelemetry,
            activeDevice
        ) {
            playerViewModel.buildDiagnosticsReport()
        }
        AudioDiagnosticsSheet(
            report = report,
            telemetry = dspTelemetry,
            onRefresh = { playerViewModel.refreshAudioDevices() },
            onOpenDspSettings = onOpenEqualizer,
            onDismiss = onDismissDiagnosticsSheet
        )
    }

    if (showTechInfoDialog && song != null) {
        val dspTelemetry by playerViewModel.dspTelemetry.collectAsStateWithLifecycle()
        val ratingSettings by playerViewModel.ratingSettings.collectAsStateWithLifecycle()
        val currentSongOnlineRating by playerViewModel.currentSongOnlineRating.collectAsStateWithLifecycle()
        val onlineRatingSettings by playerViewModel.onlineRatingSettings.collectAsStateWithLifecycle()
        val isOnlineRatingLoading by playerViewModel.isOnlineRatingLoading.collectAsStateWithLifecycle()
        SongTechnicalInfoDialog(
            song = song,
            activeDecoderName = dspTelemetry.activeDecoderName.ifBlank { null },
            userRating = currentSongRating,
            allowHalfStars = ratingSettings.allowHalfStars,
            onlineRating = currentSongOnlineRating,
            onlineSettings = onlineRatingSettings,
            isOnlineLoading = isOnlineRatingLoading,
            onRateSong = if (canRatings) { { playerViewModel.rateCurrentSong(it) } } else null,
            onRefreshOnlineRating = { playerViewModel.loadOrRefreshOnlineRating(song, forceRefresh = true) },
            onOpenManualMatch = onOpenManualOnlineMatchDialog,
            onDismiss = onDismissTechInfoDialog
        )
    }

    if (showManualOnlineMatchDialog && song != null) {
        val currentSongOnlineRating by playerViewModel.currentSongOnlineRating.collectAsStateWithLifecycle()
        ManualOnlineMatchDialog(
            initialQuery = song.title,
            initialArtist = song.artist,
            cachedCandidates = currentSongOnlineRating?.candidates.orEmpty(),
            onSearch = { q -> playerViewModel.searchManualOnlineCandidates(song, customQuery = q) },
            onSelectCandidate = { candidate -> playerViewModel.applyManualOnlineMatch(song, candidate) },
            onDismiss = onDismissManualOnlineMatchDialog
        )
    }

    if (showCastSheet) {
        CastDevicePickerSheet(
            castState = castState,
            onRefreshDevices = { playerViewModel.refreshCastDevices() },
            onSelectDevice = { playerViewModel.connectToCastDevice(it) },
            onDisconnect = { playerViewModel.disconnectCast() },
            onVolumeChange = { playerViewModel.setCastVolume(it) },
            onToggleMute = { playerViewModel.toggleCastMute() },
            onRetryConnection = { playerViewModel.retryCastConnection() },
            onDismiss = onDismissCastSheet
        )
    }

    castState.compatibilityPrompt?.let { prompt ->
        CastCompatibilityDialog(
            prompt = prompt,
            onTranscodeBeta = {
                playerViewModel.resolveCastCompatibility(transcodeWithBeta = true, skipIncompatible = false)
            },
            onSkipIncompatible = {
                playerViewModel.resolveCastCompatibility(transcodeWithBeta = false, skipIncompatible = true)
            },
            onCancel = { playerViewModel.dismissCastCompatibility() }
        )
    }

    if (showQueueSheet) {
        QueueBottomSheet(
            playbackState = playbackState,
            canAutoMix = canAutoMix,
            onAutoMixQueue = {
                onDismissQueueSheet()
                onAutoMixQueue()
            },
            onClearQueue = { playerViewModel.clearQueue() },
            onJumpToIndex = { playerViewModel.jumpToQueueIndex(it) },
            onMoveItem = { from, to -> playerViewModel.moveQueueItem(from, to) },
            onRemoveItem = { playerViewModel.removeFromQueue(it) },
            onDismiss = onDismissQueueSheet
        )
    }

    if (showSleepDialog) {
        SleepTimerDialog(
            onStartMinutes = { min ->
                playerViewModel.startSleepTimer(min)
                onDismissSleepDialog()
            },
            onSleepEndOfTrack = {
                playerViewModel.setSleepAfterCurrentTrack(true)
                onDismissSleepDialog()
            },
            onDismiss = onDismissSleepDialog
        )
    }
}

@Composable
private fun QueueBottomSheet(
    playbackState: PlaybackUiState,
    canAutoMix: Boolean,
    onAutoMixQueue: () -> Unit,
    onClearQueue: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onRemoveItem: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    ZephyrModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Cola de reproducción (${playbackState.queue.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (canAutoMix && playbackState.queue.size >= 2) {
                    FilledTonalButton(
                        onClick = onAutoMixQueue,
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        AppVectorIcon(AppIcon.AUTO_AWESOME, contentDescription = null, size = 16.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("AutoMix")
                    }
                }
                TextButton(onClick = onClearQueue) {
                    Text("Limpiar")
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            val queueListState = rememberRestorableLazyListState(
                screenKey = "queue",
                itemCount = playbackState.queue.size,
                findIndexByKey = { key ->
                    val idx = key.substringAfterLast('_').toIntOrNull()
                    if (idx != null && idx in playbackState.queue.indices && "${playbackState.queue[idx].id}_$idx" == key) {
                        idx
                    } else {
                        val songId = key.substringBeforeLast('_').toLongOrNull()
                        if (songId != null) playbackState.queue.indexOfFirst { it.id == songId }.takeIf { it >= 0 } else null
                    }
                }
            )
            LazyColumn(
                state = queueListState,
                modifier = Modifier.height(340.dp)
            ) {
                itemsIndexed(
                    items = playbackState.queue,
                    key = { idx, qSong -> "${qSong.id}_$idx" },
                    contentType = { _, _ -> "queue_song_row" }
                ) { idx, qSong ->
                    val isCurrent = idx == playbackState.currentIndex
                    val isDimmed = !qSong.isPlayable
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJumpToIndex(idx) }
                            .alpha(if (isDimmed) 0.56f else 1f)
                            .padding(vertical = 6.dp)
                    ) {
                        SongArtwork(
                            audioUri = qSong.uri,
                            contentDescription = null,
                            size = 40.dp,
                            seed = qSong.album.ifBlank { qSong.title },
                            fallbackIcon = AppIcon.MUSIC_NOTE
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = qSong.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (!qSong.isPlayable) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "No soportado",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = qSong.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!qSong.lastPlaybackError.isNullOrBlank()) {
                                Text(
                                    text = "Error previo: ${qSong.lastPlaybackError}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (idx > 0) {
                            IconButton(onClick = { onMoveItem(idx, idx - 1) }) {
                                AppVectorIcon(AppIcon.ARROW_UP, contentDescription = "Subir", size = 18.dp)
                            }
                        }
                        if (idx < playbackState.queue.lastIndex) {
                            IconButton(onClick = { onMoveItem(idx, idx + 1) }) {
                                AppVectorIcon(AppIcon.ARROW_DOWN, contentDescription = "Bajar", size = 18.dp)
                            }
                        }
                        IconButton(onClick = { onRemoveItem(idx) }) {
                            AppVectorIcon(AppIcon.DELETE, contentDescription = "Quitar", size = 18.dp)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SleepTimerDialog(
    onStartMinutes: (Int) -> Unit,
    onSleepEndOfTrack: () -> Unit,
    onDismiss: () -> Unit
) {
    var customMin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Temporizador de apagado") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 45, 60).forEach { min ->
                        FilledTonalButton(
                            onClick = { onStartMinutes(min) },
                            modifier = Modifier.weight(1f)
                        ) { Text("${min}m") }
                    }
                }
                OutlinedButton(
                    onClick = onSleepEndOfTrack,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Detener al terminar esta canción")
                }
                OutlinedTextField(
                    value = customMin,
                    onValueChange = { customMin = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Minutos personalizados") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val m = customMin.toIntOrNull()
                if (m != null && m > 0) onStartMinutes(m) else onDismiss()
            }) { Text("Activar") }
        },
        dismissButton = {
            TextButton(onClick = { onStartMinutes(0) }) { Text("Desactivar") }
        }
    )
}
