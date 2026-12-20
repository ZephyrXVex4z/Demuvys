package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.example.navigation.BackPriority
import com.example.navigation.RegisterBackConsumer
import com.example.ui.components.SectionBackButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dj.model.CrossfaderCurve
import com.example.dj.model.DeckId
import com.example.dj.model.DeckUiState
import com.example.dj.model.DjBufferPreset
import com.example.dj.model.DjEffectSettings
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjMixerState
import com.example.dj.model.DjRecordingState
import com.example.dj.model.DjTempoRange
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.HotCuePoint
import com.example.experience.CapabilityDescriptor
import com.example.experience.CapabilityIds
import com.example.experience.FeatureStability
import com.example.model.AppIcon
import com.example.model.Song
import com.example.ui.components.BetaFeatureWarningDialog
import com.example.ui.components.DjBadgePill
import com.example.ui.components.DjBeatGridWaveform
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.components.DjCrossfaderBar
import com.example.ui.components.DjRotaryKnob
import com.example.ui.components.DjTurntablePlatter
import com.example.ui.components.DjVerticalFader
import com.example.ui.components.DjVuMeterBar
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.StabilityBadge
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.DjViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Consola DJ BETA de MuZicBit con motor de audio propio aislado (32-bit float AudioTrack),
 * doble deck, EQ/Kill, filtros, efectos, hot cues, bucles, grabación en vivo y acceso al
 * constructor de mezclas pregrabadas / AutoDJ.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DjConsoleScreen(
    djViewModel: DjViewModel,
    settingsViewModel: SettingsViewModel,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val caps = LocalCapabilities.current
    val isDjEnabled = caps.isEnabled(CapabilityIds.LAB_DJ_MODE)

    var pendingBetaAction by remember { mutableStateOf<Pair<CapabilityDescriptor, () -> Unit>?>(null) }

    RegisterBackConsumer(
        key = "dj_beta_dialog",
        priority = BackPriority.SHEET_DIALOG_MENU,
        enabled = pendingBetaAction != null
    ) { pendingBetaAction = null }

    val runWithBetaWarning: (String, () -> Unit) -> Unit = { capId, action ->
        if (caps.requiresWarning(capId)) {
            val desc = caps.descriptor(capId)
            if (desc != null) {
                pendingBetaAction = desc to {
                    settingsViewModel.acknowledgeBetaWarning(capId)
                    action()
                }
            } else {
                action()
            }
        } else {
            action()
        }
    }

    if (!isDjEnabled) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp)
                .testTag("dj_beta_gate_container")
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionBackButton(testTag = "dj_gate_back_button")
                        AppVectorIcon(AppIcon.DJ, null, size = 28.dp, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Modo DJ & Mezclas",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        StabilityBadge(FeatureStability.BETA)
                    }
                    Text(
                        text = "Esta función ejecuta un motor de audio independiente de baja latencia (32-bit float PCM + AudioTrack) separado del reproductor normal y del ecualizador. Puede aumentar el consumo de CPU y batería.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onOpenDrawer, modifier = Modifier.weight(1f)) {
                            Text("Menú")
                        }
                        Button(
                            onClick = {
                                runWithBetaWarning(CapabilityIds.LAB_DJ_MODE) {
                                    settingsViewModel.togglePluginCapability(CapabilityIds.LAB_DJ_MODE, true)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dj_enable_beta_button")
                        ) {
                            Text("Activar Modo DJ")
                        }
                    }
                }
            }
        }

        pendingBetaAction?.let { (desc, action) ->
            BetaFeatureWarningDialog(
                descriptor = desc,
                onConfirm = {
                    pendingBetaAction = null
                    action()
                },
                onDismiss = { pendingBetaAction = null }
            )
        }
        return
    }

    val deckA by djViewModel.deckA.collectAsStateWithLifecycle()
    val deckB by djViewModel.deckB.collectAsStateWithLifecycle()
    val mixer by djViewModel.mixer.collectAsStateWithLifecycle()
    val recState by djViewModel.recordingState.collectAsStateWithLifecycle()
    val songs by djViewModel.songs.collectAsStateWithLifecycle()
    val analyses by djViewModel.trackAnalyses.collectAsStateWithLifecycle()

    var trackPickerForDeck by remember { mutableStateOf<DeckId?>(null) }
    var showEngineSettingsDialog by remember { mutableStateOf(false) }
    var showMixBuilderSheet by remember { mutableStateOf(false) }
    var selectedFormat by remember { mutableStateOf(DjExportFormat.WAV_24) }
    var compactTabIndex by remember { mutableIntStateOf(0) } // 0=Deck A, 1=Mixer/FX, 2=Deck B

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) djViewModel.setOutputFolderUri(uri)
    }

    if (showMixBuilderSheet) {
        DjMixBuilderSheet(
            djViewModel = djViewModel,
            onDismiss = { showMixBuilderSheet = false },
            modifier = modifier
        )
        return
    }

    val djHazeState = rememberHazeState()
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val wideScrollA = rememberScrollState()
    val wideScrollMid = rememberScrollState()
    val wideScrollB = rememberScrollState()
    val compactScroll = rememberScrollState()
    val isDjScrolled = wideScrollA.value > 8 ||
        wideScrollMid.value > 8 ||
        wideScrollB.value > 8 ||
        compactScroll.value > 8
    val topBarGlassActive = isDjScrolled && barPolicy.isGlassVisualEnabled
    val bottomOverlayPadding = LocalBottomOverlayPadding.current
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("dj_console_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = djHazeState, zIndex = 0f)
                .padding(top = topBarHeightDp)
        ) {
            // Barra superior de Grabación en Vivo (REC) + Zoom
            LiveRecordingAndZoomBar(
                recState = recState,
                selectedFormat = selectedFormat,
                flacSupported = mixer.flacEncodingSupported,
                waveformZoom = mixer.waveformZoom,
                onSelectFormat = { selectedFormat = it },
                onToggleRec = { djViewModel.toggleLiveRecording(selectedFormat) },
                onChangeZoom = { djViewModel.setWaveformZoom(it) }
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val isWide = maxWidth >= 680.dp

                if (isWide) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(wideScrollA)
                                .padding(bottom = maxOf(24.dp, bottomOverlayPadding + 16.dp))
                        ) {
                            DeckConsolePanel(
                                deck = deckA,
                                mixer = mixer,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onPickTrack = { trackPickerForDeck = DeckId.A },
                                djViewModel = djViewModel
                            )
                        }
                        Column(
                            modifier = Modifier
                                .width(260.dp)
                                .verticalScroll(wideScrollMid)
                                .padding(bottom = maxOf(24.dp, bottomOverlayPadding + 16.dp))
                        ) {
                            CenterMixerPanel(
                                deckA = deckA,
                                deckB = deckB,
                                mixer = mixer,
                                djViewModel = djViewModel
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(wideScrollB)
                                .padding(bottom = maxOf(24.dp, bottomOverlayPadding + 16.dp))
                        ) {
                            DeckConsolePanel(
                                deck = deckB,
                                mixer = mixer,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onPickTrack = { trackPickerForDeck = DeckId.B },
                                djViewModel = djViewModel
                            )
                        }
                    }
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        // Vista dual siempre visible en formato compacto: ondas A/B + crossfader
                        DualMiniWaveformHeader(
                            deckA = deckA,
                            deckB = deckB,
                            mixer = mixer,
                            onSeekA = { djViewModel.seekToMs(DeckId.A, it) },
                            onSeekB = { djViewModel.seekToMs(DeckId.B, it) },
                            onCrossfaderChange = { djViewModel.setCrossfader(it) }
                        )

                        TabRow(selectedTabIndex = compactTabIndex) {
                            Tab(
                                selected = compactTabIndex == 0,
                                onClick = { compactTabIndex = 0 },
                                text = { Text("Deck A", maxLines = 1) },
                                modifier = Modifier.testTag("dj_tab_deck_a")
                            )
                            Tab(
                                selected = compactTabIndex == 1,
                                onClick = { compactTabIndex = 1 },
                                text = { Text("Mixer & FX", maxLines = 1) },
                                modifier = Modifier.testTag("dj_tab_mixer")
                            )
                            Tab(
                                selected = compactTabIndex == 2,
                                onClick = { compactTabIndex = 2 },
                                text = { Text("Deck B", maxLines = 1) },
                                modifier = Modifier.testTag("dj_tab_deck_b")
                            )
                        }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(compactScroll)
                                .padding(bottom = maxOf(24.dp, bottomOverlayPadding + 16.dp))
                        ) {
                        when (compactTabIndex) {
                            0 -> DeckConsolePanel(
                                deck = deckA,
                                mixer = mixer,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onPickTrack = { trackPickerForDeck = DeckId.A },
                                djViewModel = djViewModel
                            )
                            1 -> {
                                CenterMixerPanel(
                                    deckA = deckA,
                                    deckB = deckB,
                                    mixer = mixer,
                                    djViewModel = djViewModel
                                )
                                FxRackCard(
                                    title = "Rack de Efectos — Deck A",
                                    fx = deckA.effects,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    hapticsEnabled = mixer.hapticsEnabled,
                                    onUpdateFx = { t -> djViewModel.updateEffects(DeckId.A, t) }
                                )
                                FxRackCard(
                                    title = "Rack de Efectos — Deck B",
                                    fx = deckB.effects,
                                    accentColor = MaterialTheme.colorScheme.tertiary,
                                    hapticsEnabled = mixer.hapticsEnabled,
                                    onUpdateFx = { t -> djViewModel.updateEffects(DeckId.B, t) }
                                )
                            }
                            else -> DeckConsolePanel(
                                deck = deckB,
                                mixer = mixer,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onPickTrack = { trackPickerForDeck = DeckId.B },
                                djViewModel = djViewModel
                            )
                        }
                    }
                }
            }
        }
        }

        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Consola DJ",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StabilityBadge(FeatureStability.BETA)
                }
            },
            navigationIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionBackButton(testTag = "dj_back_button")
                    IconButton(
                        onClick = onOpenDrawer,
                        modifier = Modifier.testTag("dj_open_drawer_button")
                    ) {
                        AppVectorIcon(AppIcon.MENU, contentDescription = "Abrir menú")
                    }
                }
            },
            actions = {
                if (mixer.underrunCount > 0) {
                    DjBadgePill(
                        text = "XRun:${mixer.underrunCount}",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (caps.isEnabled(CapabilityIds.LAB_DJ_MIX_BUILDER)) {
                            showMixBuilderSheet = true
                        } else {
                            runWithBetaWarning(CapabilityIds.LAB_DJ_MIX_BUILDER) {
                                settingsViewModel.togglePluginCapability(CapabilityIds.LAB_DJ_MIX_BUILDER, true)
                                showMixBuilderSheet = true
                            }
                        }
                    },
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .testTag("dj_open_mix_builder_button")
                ) {
                    AppVectorIcon(AppIcon.PLAYLIST_PLAY, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Mezclas")
                }
                IconButton(
                    onClick = { showEngineSettingsDialog = true },
                    modifier = Modifier.testTag("dj_engine_settings_button")
                ) {
                    AppVectorIcon(AppIcon.TUNE, contentDescription = "Ajustes de motor DJ")
                }
            },
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (topBarGlassActive) Color.Transparent else MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { topBarHeightPx = it.height }
                .zephyrGlassSurface(
                    hazeState = djHazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = isDjScrolled,
                    tintColor = MaterialTheme.colorScheme.surfaceContainer,
                    fallbackColor = MaterialTheme.colorScheme.surface,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.72f
                    )
                )
        )
    }

    trackPickerForDeck?.let { targetDeck ->
        DeckTrackPickerDialog(
            deckId = targetDeck,
            songs = songs,
            analyses = analyses,
            onPick = { song ->
                djViewModel.loadSongToDeck(targetDeck, song)
                trackPickerForDeck = null
            },
            onDismiss = { trackPickerForDeck = null }
        )
    }

    if (showEngineSettingsDialog) {
        DjEngineSettingsDialog(
            mixer = mixer,
            onSetBuffer = { preset, sr -> djViewModel.setBufferProfile(preset, sr) },
            onToggleTurntables = { djViewModel.setShowTurntables(it) },
            onToggleHaptics = { djViewModel.setHapticsEnabled(it) },
            onToggleLowLoad = { djViewModel.setLowLoadMode(it) },
            onPickSafFolder = { safFolderLauncher.launch(null) },
            onClearSafFolder = { djViewModel.clearOutputFolderUri() },
            onDismiss = { showEngineSettingsDialog = false }
        )
    }

    pendingBetaAction?.let { (desc, action) ->
        BetaFeatureWarningDialog(
            descriptor = desc,
            onConfirm = {
                pendingBetaAction = null
                action()
            },
            onDismiss = { pendingBetaAction = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveRecordingAndZoomBar(
    recState: DjRecordingState,
    selectedFormat: DjExportFormat,
    flacSupported: Boolean,
    waveformZoom: Float,
    onSelectFormat: (DjExportFormat) -> Unit,
    onToggleRec: () -> Unit,
    onChangeZoom: (Float) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onToggleRec,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (recState.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("dj_rec_toggle_button")
                ) {
                    AppVectorIcon(
                        icon = if (recState.isRecording) AppIcon.STOP else AppIcon.RECORD,
                        contentDescription = null,
                        size = 16.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (recState.isRecording) {
                            "REC ${formatTimeMs(recState.elapsedMs)}"
                        } else {
                            "Grabar"
                        },
                        maxLines = 1
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        DjExportFormat.entries.forEach { fmt ->
                            val enabled = !recState.isRecording && (fmt != DjExportFormat.FLAC || flacSupported)
                            FilterChip(
                                selected = selectedFormat == fmt,
                                enabled = enabled,
                                onClick = { onSelectFormat(fmt) },
                                label = {
                                    Text(
                                        text = when (fmt) {
                                            DjExportFormat.WAV_24 -> "24b"
                                            DjExportFormat.WAV_32_FLOAT -> "32f"
                                            DjExportFormat.AAC_M4A -> "AAC"
                                            DjExportFormat.FLAC -> if (flacSupported) "FLAC" else "FLAC N/D"
                                        },
                                        maxLines = 1
                                    )
                                }
                            )
                        }
                    }
                    if (recState.isRecording) {
                        LinearProgressIndicator(
                            progress = { recState.peakLevel.coerceIn(0f, 1f) },
                            color = if (recState.peakLevel > 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Zoom ${waveformZoom.roundToInt()}×",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = { onChangeZoom(if (waveformZoom >= 6f) 1f else waveformZoom + 1f) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        AppVectorIcon(AppIcon.SEARCH, contentDescription = "Cambiar zoom", size = 16.dp)
                    }
                }
            }

            if (!recState.lastCompletedMessage.isNullOrBlank() && !recState.isRecording) {
                Text(
                    text = recState.lastCompletedMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DualMiniWaveformHeader(
    deckA: DeckUiState,
    deckB: DeckUiState,
    mixer: DjMixerState,
    onSeekA: (Long) -> Unit,
    onSeekB: (Long) -> Unit,
    onCrossfaderChange: (Float) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "A: ${deckA.song?.title ?: "Vacío"} (${String.format(Locale.US, "%.1f", deckA.effectiveBpm)} BPM)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "B: ${deckB.song?.title ?: "Vacío"} (${String.format(Locale.US, "%.1f", deckB.effectiveBpm)} BPM)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            DjBeatGridWaveform(
                deck = deckA,
                zoom = mixer.waveformZoom,
                lowLoadMode = mixer.lowLoadMode,
                accentColor = MaterialTheme.colorScheme.primary,
                onSeekMs = onSeekA
            )
            DjBeatGridWaveform(
                deck = deckB,
                zoom = mixer.waveformZoom,
                lowLoadMode = mixer.lowLoadMode,
                accentColor = MaterialTheme.colorScheme.tertiary,
                onSeekMs = onSeekB
            )
            DjCrossfaderBar(
                value = mixer.crossfader,
                onValueChange = onCrossfaderChange,
                hapticsEnabled = mixer.hapticsEnabled,
                modifier = Modifier.testTag("dj_compact_crossfader")
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun DeckConsolePanel(
    deck: DeckUiState,
    mixer: DjMixerState,
    accentColor: Color,
    onPickTrack: () -> Unit,
    djViewModel: DjViewModel
) {
    val deckId = deck.deckId
    val haptics = mixer.hapticsEnabled

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dj_deck_${deckId.key}_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            // Cabecera de pista + botón Cargar + BPM / Tonalidad / Compás
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (mixer.showTurntables) {
                    DjTurntablePlatter(
                        deck = deck,
                        accentColor = accentColor,
                        onNudgeMs = { djViewModel.nudgePitchBend(deckId, it) },
                        size = 56.dp
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = deck.song?.title ?: "Sin canción en ${deckId.label}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = deck.song?.artist ?: "Toca 'Cargar' para elegir de tu biblioteca",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        DjBadgePill(
                            text = String.format(Locale.US, "%.1f BPM", deck.effectiveBpm),
                            containerColor = accentColor.copy(alpha = 0.16f),
                            contentColor = accentColor
                        )
                        DjBadgePill(text = deck.musicalKey)
                        DjBadgePill(text = "Compás ${deck.currentBar}.${deck.currentBeatInBar}")
                    }
                }
                Button(
                    onClick = onPickTrack,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dj_load_${deckId.key}_button")
                ) {
                    Text("Cargar")
                }
            }

            if (deck.isLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThinkingOrb(
                        state = OrbState.SOLVING,
                        size = 22.dp,
                        active = true
                    )
                    LinearProgressIndicator(modifier = Modifier.weight(1f))
                }
                deck.loadMessage?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = accentColor)
                }
            }
            deck.errorMessage?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            // Tiempo + Onda interactiva
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${formatTimeMs(deck.positionMs)} / ${formatTimeMs(deck.durationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (deck.resampleNote.isNotBlank()) {
                    Text(
                        text = deck.resampleNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            DjBeatGridWaveform(
                deck = deck,
                zoom = mixer.waveformZoom,
                lowLoadMode = mixer.lowLoadMode,
                accentColor = accentColor,
                onSeekMs = { djViewModel.seekToMs(deckId, it) }
            )

            // Transporte principal: PLAY/PAUSE, CUE, SET CUE, SYNC
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { djViewModel.togglePlayPause(deckId) },
                    enabled = deck.song != null && !deck.isLoading,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (deck.isPlaying) accentColor else MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .weight(1.2f)
                        .heightIn(min = 48.dp)
                        .testTag("dj_play_${deckId.key}_button")
                ) {
                    AppVectorIcon(
                        icon = if (deck.isPlaying) AppIcon.PAUSE else AppIcon.PLAY,
                        contentDescription = null,
                        size = 18.dp
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (deck.isPlaying) "Pausa" else "Play")
                }
                OutlinedButton(
                    onClick = { djViewModel.cueDeck(deckId, setIfPaused = false) },
                    enabled = deck.song != null,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("dj_cue_${deckId.key}_button")
                ) {
                    Text("CUE")
                }
                OutlinedButton(
                    onClick = { djViewModel.setCuePointAtCurrent(deckId) },
                    enabled = deck.song != null,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Fijar")
                }
                val isSyncMaster = mixer.syncMaster == deckId
                Button(
                    onClick = { djViewModel.syncDeck(deckId) },
                    enabled = deck.song != null,
                    colors = if (isSyncMaster) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("dj_sync_${deckId.key}_button")
                ) {
                    AppVectorIcon(AppIcon.SYNC, null, size = 16.dp)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("SYNC")
                }
            }

            // Tempo, Key-Lock y Cambio de Tono (semitonos)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                DjVerticalFader(
                    label = String.format(Locale.US, "%+.1f%%", deck.tempoPercent * 100f),
                    value = deck.tempoPercent,
                    valueRange = -deck.tempoRange.maxFraction..deck.tempoRange.maxFraction,
                    defaultValue = 0f,
                    onValueChange = { djViewModel.setTempoPercent(deckId, it) },
                    height = 112.dp,
                    accentColor = accentColor,
                    showCenterDetent = true,
                    hapticsEnabled = haptics
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DjTempoRange.entries.forEach { range ->
                            FilterChip(
                                selected = deck.tempoRange == range,
                                onClick = { djViewModel.setTempoRange(deckId, range) },
                                label = { Text(range.label) }
                            )
                        }
                        FilterChip(
                            selected = deck.keyLockEnabled,
                            onClick = { djViewModel.setKeyLock(deckId, !deck.keyLockEnabled) },
                            label = { Text("KeyLock") }
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "Tono (Pitch): %+.1f st", deck.pitchSemitones),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Slider(
                        value = deck.pitchSemitones,
                        onValueChange = { st -> djViewModel.setPitchSemitones(deckId, (st * 2f).roundToInt() / 2f) },
                        valueRange = -6f..6f
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { djViewModel.nudgePitchBend(deckId, -35L) },
                            modifier = Modifier.weight(1f)
                        ) { Text("−Nudge") }
                        OutlinedButton(
                            onClick = { djViewModel.nudgePitchBend(deckId, +35L) },
                            modifier = Modifier.weight(1f)
                        ) { Text("+Nudge") }
                    }
                }
            }

            // Canal EQ de 3 bandas + Kill + Filtro bipolar + Ganancia
            HorizontalDivider()
            Text("Canal EQ, Filtro y Nivel", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                DjRotaryKnob(
                    label = "Gain",
                    value = deck.gainDb,
                    valueRange = -12f..12f,
                    defaultValue = 0f,
                    onValueChange = { djViewModel.setGainDb(deckId, it) },
                    accentColor = accentColor,
                    valueLabel = String.format(Locale.US, "%+.0fdB", deck.gainDb),
                    hapticsEnabled = haptics
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DjRotaryKnob(
                        label = "High",
                        value = deck.eqHigh,
                        onValueChange = { djViewModel.setEq(deckId, high = it) },
                        accentColor = accentColor,
                        hapticsEnabled = haptics
                    )
                    FilterChip(
                        selected = deck.killHigh,
                        onClick = { djViewModel.toggleKill(deckId, "high") },
                        label = { Text("Kill H") }
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DjRotaryKnob(
                        label = "Mid",
                        value = deck.eqMid,
                        onValueChange = { djViewModel.setEq(deckId, mid = it) },
                        accentColor = accentColor,
                        hapticsEnabled = haptics
                    )
                    FilterChip(
                        selected = deck.killMid,
                        onClick = { djViewModel.toggleKill(deckId, "mid") },
                        label = { Text("Kill M") }
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DjRotaryKnob(
                        label = "Low",
                        value = deck.eqLow,
                        onValueChange = { djViewModel.setEq(deckId, low = it) },
                        accentColor = accentColor,
                        hapticsEnabled = haptics
                    )
                    FilterChip(
                        selected = deck.killLow,
                        onClick = { djViewModel.toggleKill(deckId, "low") },
                        label = { Text("Kill L") }
                    )
                }
                DjRotaryKnob(
                    label = "Filter",
                    value = deck.filterSweep,
                    onValueChange = { djViewModel.setFilterSweep(deckId, it) },
                    accentColor = MaterialTheme.colorScheme.secondary,
                    valueLabel = when {
                        deck.filterSweep < -0.05f -> "LPF"
                        deck.filterSweep > 0.05f -> "HPF"
                        else -> "OFF"
                    },
                    hapticsEnabled = haptics
                )
            }

            // Bucles (Auto-Loop + Manual In/Out)
            HorizontalDivider()
            Text("Bucles (Loops)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(1f, 2f, 4f, 8f, 16f).forEach { beats ->
                    val active = deck.loop.enabled && deck.loop.beats == beats
                    FilterChip(
                        selected = active,
                        onClick = { djViewModel.toggleAutoLoop(deckId, beats) },
                        label = { Text("${beats.toInt()}B") },
                        modifier = Modifier.testTag("dj_loop_${deckId.key}_${beats.toInt()}")
                    )
                }
                FilterChip(
                    selected = deck.pendingManualLoopInMs != null,
                    onClick = { djViewModel.setManualLoopIn(deckId) },
                    label = { Text("IN") }
                )
                FilterChip(
                    selected = deck.loop.enabled && deck.loop.beats == null,
                    onClick = { djViewModel.setManualLoopOut(deckId) },
                    label = { Text("OUT") }
                )
                if (deck.loop.enabled || deck.pendingManualLoopInMs != null) {
                    FilterChip(
                        selected = false,
                        onClick = { djViewModel.clearLoop(deckId) },
                        label = { Text("Salir") }
                    )
                }
            }

            // 8 Hot Cue Pads (tap = fijar/saltar, mantener pulsado = borrar)
            HorizontalDivider()
            Text(
                text = "Hot Cues (toca para fijar/ir • mantén para borrar)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0..3, 4..7).forEach { range ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        for (idx in range) {
                            val cue = deck.hotCues.find { it.index == idx }
                            val padColor = runCatching {
                                Color(android.graphics.Color.parseColor(cue?.colorHex ?: HotCuePoint.DEFAULT_PAD_COLORS[idx]))
                            }.getOrDefault(accentColor)
                            Surface(
                                color = if (cue != null) padColor.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (cue != null) padColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .combinedClickable(
                                        onClick = { djViewModel.triggerOrSetHotCue(deckId, idx) },
                                        onLongClick = { djViewModel.clearHotCue(deckId, idx) }
                                    )
                                    .testTag("dj_hotcue_${deckId.key}_$idx")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Text(
                                        text = "P${idx + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (cue != null) padColor else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (cue != null) {
                                        Text(
                                            text = formatTimeMs(cue.positionMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CenterMixerPanel(
    deckA: DeckUiState,
    deckB: DeckUiState,
    mixer: DjMixerState,
    djViewModel: DjViewModel
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dj_center_mixer_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Text(
                text = "Mezclador Central",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            // Vúmetro maestro + limitador
            Text("Master VU L/R", style = MaterialTheme.typography.labelSmall)
            DjVuMeterBar(
                levelL = mixer.masterMeterL,
                levelR = mixer.masterMeterR,
                limiterActive = mixer.limiterActive
            )

            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                DjVerticalFader(
                    label = "Vol A",
                    value = deckA.volumeFader,
                    valueRange = 0f..1f,
                    defaultValue = 0.85f,
                    onValueChange = { djViewModel.setVolumeFader(DeckId.A, it) },
                    height = 136.dp,
                    accentColor = MaterialTheme.colorScheme.primary,
                    hapticsEnabled = mixer.hapticsEnabled
                )
                DjRotaryKnob(
                    label = "Master",
                    value = mixer.masterGainDb,
                    valueRange = -18f..6f,
                    defaultValue = 0f,
                    onValueChange = { djViewModel.setMasterGainDb(it) },
                    size = 60.dp,
                    valueLabel = String.format(Locale.US, "%+.0fdB", mixer.masterGainDb),
                    hapticsEnabled = mixer.hapticsEnabled
                )
                DjVerticalFader(
                    label = "Vol B",
                    value = deckB.volumeFader,
                    valueRange = 0f..1f,
                    defaultValue = 0.85f,
                    onValueChange = { djViewModel.setVolumeFader(DeckId.B, it) },
                    height = 136.dp,
                    accentColor = MaterialTheme.colorScheme.tertiary,
                    hapticsEnabled = mixer.hapticsEnabled
                )
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Deck A", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text("Crossfader", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                Text("Deck B", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            DjCrossfaderBar(
                value = mixer.crossfader,
                onValueChange = { djViewModel.setCrossfader(it) },
                hapticsEnabled = mixer.hapticsEnabled
            )

            Text("Curva del Crossfader", style = MaterialTheme.typography.labelSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CrossfaderCurve.entries.forEach { curve ->
                    FilterChip(
                        selected = mixer.crossfaderCurve == curve,
                        onClick = { djViewModel.setCrossfaderCurve(curve) },
                        label = { Text(curve.label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FxRackCard(
    title: String,
    fx: DjEffectSettings,
    accentColor: Color,
    hapticsEnabled: Boolean,
    onUpdateFx: ((DjEffectSettings) -> DjEffectSettings) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accentColor)

            // Eco / Delay
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = fx.echoEnabled,
                    onClick = { onUpdateFx { it.copy(echoEnabled = !it.echoEnabled) } },
                    label = { Text("Eco") }
                )
                DjRotaryKnob(
                    label = "Mix",
                    value = fx.echoWet,
                    valueRange = 0f..1f,
                    defaultValue = 0.35f,
                    bipolar = false,
                    onValueChange = { v -> onUpdateFx { it.copy(echoWet = v) } },
                    size = 46.dp,
                    accentColor = accentColor,
                    hapticsEnabled = hapticsEnabled
                )
                DjRotaryKnob(
                    label = "Time",
                    value = fx.echoTimeMs,
                    valueRange = 80f..750f,
                    defaultValue = 375f,
                    bipolar = false,
                    onValueChange = { v -> onUpdateFx { it.copy(echoTimeMs = v) } },
                    size = 46.dp,
                    accentColor = accentColor,
                    hapticsEnabled = hapticsEnabled
                )
                DjRotaryKnob(
                    label = "Fdbk",
                    value = fx.echoFeedback,
                    valueRange = 0.05f..0.85f,
                    defaultValue = 0.42f,
                    bipolar = false,
                    onValueChange = { v -> onUpdateFx { it.copy(echoFeedback = v) } },
                    size = 46.dp,
                    accentColor = accentColor,
                    hapticsEnabled = hapticsEnabled
                )
            }

            // Reverb
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = fx.reverbEnabled,
                    onClick = { onUpdateFx { it.copy(reverbEnabled = !it.reverbEnabled) } },
                    label = { Text("Reverb") }
                )
                DjRotaryKnob(
                    label = "Mix",
                    value = fx.reverbWet,
                    valueRange = 0f..1f,
                    defaultValue = 0.28f,
                    bipolar = false,
                    onValueChange = { v -> onUpdateFx { it.copy(reverbWet = v) } },
                    size = 46.dp,
                    accentColor = accentColor,
                    hapticsEnabled = hapticsEnabled
                )
                DjRotaryKnob(
                    label = "Room",
                    value = fx.reverbRoomSize,
                    valueRange = 0.1f..0.95f,
                    defaultValue = 0.62f,
                    bipolar = false,
                    onValueChange = { v -> onUpdateFx { it.copy(reverbRoomSize = v) } },
                    size = 46.dp,
                    accentColor = accentColor,
                    hapticsEnabled = hapticsEnabled
                )
            }

            // Flanger & Filtro FX
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = fx.flangerEnabled,
                    onClick = { onUpdateFx { it.copy(flangerEnabled = !it.flangerEnabled) } },
                    label = { Text("Flanger") }
                )
                DjRotaryKnob(
                    label = "Mix",
                    value = fx.flangerWet,
                    valueRange = 0f..1f,
                    defaultValue = 0.32f,
                    bipolar = false,
                    onValueChange = { v -> onUpdateFx { it.copy(flangerWet = v) } },
                    size = 46.dp,
                    accentColor = accentColor,
                    hapticsEnabled = hapticsEnabled
                )
                FilterChip(
                    selected = fx.fxFilterEnabled,
                    onClick = { onUpdateFx { it.copy(fxFilterEnabled = !it.fxFilterEnabled) } },
                    label = { Text("FX Filt") }
                )
                DjRotaryKnob(
                    label = "Sweep",
                    value = fx.fxFilterPosition,
                    onValueChange = { v -> onUpdateFx { it.copy(fxFilterPosition = v) } },
                    size = 46.dp,
                    accentColor = accentColor,
                    hapticsEnabled = hapticsEnabled
                )
            }
        }
    }
}

@Composable
private fun DeckTrackPickerDialog(
    deckId: DeckId,
    songs: List<Song>,
    analyses: Map<String, DjTrackAnalysis>,
    onPick: (Song) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(songs, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) songs else songs.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cargar en ${deckId.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Buscar canción o artista...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                ) {
                    items(filtered, key = { it.id }, contentType = { "dj_picker_song" }) { song ->
                        val analysis = analyses[song.uri]
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.small,
                            onClick = { onPick(song) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dj_picker_song_${song.id}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = song.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                if (analysis != null) {
                                    DjBadgePill(text = String.format(Locale.US, "%.0f BPM", analysis.bpm))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DjEngineSettingsDialog(
    mixer: DjMixerState,
    onSetBuffer: (DjBufferPreset, Int) -> Unit,
    onToggleTurntables: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onToggleLowLoad: (Boolean) -> Unit,
    onPickSafFolder: () -> Unit,
    onClearSafFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Motor DJ & Exportación") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text("Búfer AudioTrack (Underruns: ${mixer.underrunCount})", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DjBufferPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = mixer.bufferProfile.preset == preset,
                            onClick = { onSetBuffer(preset, mixer.bufferProfile.sampleRateHz) },
                            label = { Text(preset.label) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(44_100, 48_000).forEach { sr ->
                        FilterChip(
                            selected = mixer.bufferProfile.sampleRateHz == sr,
                            onClick = { onSetBuffer(mixer.bufferProfile.preset, sr) },
                            label = { Text("${sr / 1000.0} kHz") }
                        )
                    }
                }

                HorizontalDivider()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Platos giradiscos virtuales", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = mixer.showTurntables, onCheckedChange = onToggleTurntables)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Vibración háptica en controles", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = mixer.hapticsEnabled, onCheckedChange = onToggleHaptics)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Modo bajo consumo de GPU/CPU", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = mixer.lowLoadMode, onCheckedChange = onToggleLowLoad)
                }

                HorizontalDivider()
                Text(
                    text = if (mixer.outputFolderUri.isBlank()) {
                        "Carpeta de salida: Music/Mixes (por defecto)"
                    } else {
                        "Carpeta SAF personalizada activa"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickSafFolder, modifier = Modifier.weight(1f)) {
                        Text("Elegir carpeta")
                    }
                    if (mixer.outputFolderUri.isNotBlank()) {
                        TextButton(onClick = onClearSafFolder) { Text("Restablecer") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Listo") }
        }
    )
}

private fun formatTimeMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val m = sec / 60L
    val s = sec % 60L
    return String.format(Locale.US, "%d:%02d", m, s)
}
