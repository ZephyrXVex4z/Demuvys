package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.experience.CapabilityDescriptor
import com.example.experience.CapabilityIds
import com.example.experience.FeatureStability
import com.example.model.AccentMode
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.FontStyle
import com.example.model.LibraryTab
import com.example.model.PlayerBackgroundMode
import com.example.model.PlayerStyle
import com.example.model.SongSwipeAction
import com.example.model.UiDensity
import com.example.model.ViewMode
import com.example.model.WaveformStyle
import com.example.ui.components.AudioDiagnosticsSheet
import com.example.ui.components.BetaFeatureWarningDialog
import com.example.ui.components.CapabilityDeveloperInspectorCard
import com.example.ui.components.CavaCustomizationSection
import com.example.ui.components.DeviceProfilesPanel
import com.example.ui.components.DspEffectsPanel
import com.example.ui.components.ExperienceSwitcherSection
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.LyricsCustomizationContent
import com.example.ui.components.RealTimeLogViewerPanel
import com.example.ui.components.StabilityBadge
import com.example.ui.theme.parseHexColorOrDefault
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pantalla de Ajustes, Personalización completa (incluyendo Letras .lrc) y Créditos / Licencia GPL-3.0.
 * Cada ajuste modifica el mismo DataStore que utiliza la Terminal integrada y la hoja de Letras.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    playerViewModel: PlayerViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val caps = LocalCapabilities.current
    val canFullCustom = caps.isEnabled(CapabilityIds.CUSTOMIZATION_FULL)
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val canDspPro = caps.isEnabled(CapabilityIds.AUDIO_DSP_PRO)
    val canBackup = caps.isEnabled(CapabilityIds.BACKUP_RESTORE)
    val canLabLufs = caps.isEnabled(CapabilityIds.LAB_LUFS)
    val canLabConvolver = caps.isEnabled(CapabilityIds.LAB_CONVOLVER_IR)
    val canLabVis = caps.isEnabled(CapabilityIds.LAB_VISUALIZERS)
    val canLab = canLabLufs || canLabConvolver || canLabVis
    val canLogs = caps.isEnabled(CapabilityIds.LOGS_VIEWER)
    val canDevTools = caps.isEnabled(CapabilityIds.DEVELOPER_TOOLS)

    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val switchResult by settingsViewModel.experienceSwitchResult.collectAsStateWithLifecycle()
    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
    val visualizerBars by playerViewModel.visualizerBars.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
    val backupStatus by settingsViewModel.backupStatus.collectAsStateWithLifecycle()
    val localBackups by settingsViewModel.localBackups.collectAsStateWithLifecycle()
    val configSnapshots by settingsViewModel.configSnapshots.collectAsStateWithLifecycle()
    val liveLogs by settingsViewModel.liveLogs.collectAsStateWithLifecycle()
    val persistedErrors by settingsViewModel.persistedErrorLogs.collectAsStateWithLifecycle()
    val scrobbleCount by settingsViewModel.scrobbleCount.collectAsStateWithLifecycle()
    val artworkCacheBytes by settingsViewModel.artworkCacheSizeBytes.collectAsStateWithLifecycle()
    val dspTelemetry by settingsViewModel.dspTelemetry.collectAsStateWithLifecycle()
    val lufsTelemetry by settingsViewModel.lufsTelemetry.collectAsStateWithLifecycle()
    val offlineLufsReport by settingsViewModel.offlineLufsReport.collectAsStateWithLifecycle()
    val isAnalyzingLufs by settingsViewModel.isAnalyzingLufs.collectAsStateWithLifecycle()
    val activeDevice by settingsViewModel.activeDevice.collectAsStateWithLifecycle()
    val connectedDevices by settingsViewModel.connectedDevices.collectAsStateWithLifecycle()

    var showLicenseDialog by remember { mutableStateOf(false) }
    var showDiagnosticsSheet by remember { mutableStateOf(false) }
    var showDspSheet by remember { mutableStateOf(false) }
    var showDevicesSheet by remember { mutableStateOf(false) }
    var showLogsSheet by remember { mutableStateOf(false) }
    var pendingBetaAction by remember { mutableStateOf<Pair<CapabilityDescriptor, () -> Unit>?>(null) }
    var hexInput by remember(settings.customAccentHex) { mutableStateOf(settings.customAccentHex) }
    var bgHexInput by remember(settings.personalization.playerBackgroundHex) {
        mutableStateOf(settings.personalization.playerBackgroundHex)
    }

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

    val restartApp: () -> Unit = {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            context.startActivity(launchIntent)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) settingsViewModel.exportBackupToUri(uri)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) settingsViewModel.importBackupFromUri(uri)
    }

    val pickCustomBgPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) settingsViewModel.setCustomBackgroundImage(uri)
    }

    val pickConvolverIrLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) settingsViewModel.loadConvolverIrFromUri(uri)
    }

    val exportScrobbleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) settingsViewModel.exportScrobblerLogToUri(uri)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .padding(bottom = 120.dp)
    ) {
        Text(
            text = if (canFullCustom) "Ajustes y Personalización" else "Ajustes",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        // 0. Selector de Experiencia MuZicBit en cualquier momento
        ExperienceSwitcherSection(
            currentMode = caps.mode,
            switchResult = switchResult,
            onSelectMode = { settingsViewModel.switchExperienceMode(it) },
            onRestartApp = restartApp,
            onDismissNotice = { settingsViewModel.dismissExperienceSwitchNotice() }
        )

        // 1. Tema y Color
        SettingsSectionCard(title = "Tema y Color") {
            Text("Modo de tema", style = MaterialTheme.typography.labelLarge)
            val themeModes = if (canFullCustom) {
                AppThemeMode.entries
            } else {
                listOf(AppThemeMode.AUTO, AppThemeMode.LIGHT, AppThemeMode.DARK)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                themeModes.forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { settingsViewModel.setThemeMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("theme_${mode.key}")
                    )
                }
            }

            if (canFullCustom) {
                Spacer(modifier = Modifier.height(6.dp))
                Text("Origen del color de acento", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccentMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.accentMode == mode,
                            onClick = { settingsViewModel.setAccentMode(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text("Selector rápido de acento", style = MaterialTheme.typography.labelLarge)
                val swatches = listOf("#00E5FF", "#7C4DFF", "#FF4081", "#00E676", "#FFAB40", "#38BDF8")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    swatches.forEach { hex ->
                        val color = parseHexColorOrDefault(hex)
                        val selected = settings.accentMode == AccentMode.CUSTOM &&
                            settings.customAccentHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { settingsViewModel.setCustomAccentHex(hex) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { hexInput = it },
                        label = { Text("HEX (#RRGGBB)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        if (Regex("^#?[0-9a-fA-F]{6}$").matches(hexInput.trim())) {
                            settingsViewModel.setCustomAccentHex(hexInput.trim())
                        }
                    }) { Text("Aplicar") }
                }

                SettingSwitchRow(
                    title = "Tema dinámico completo desde portada",
                    subtitle = "Adapta fondo, contenedores y acento Material 3 a la carátula actual",
                    checked = settings.personalization.coverBasedThemeEnabled,
                    onCheckedChange = { enabled ->
                        settingsViewModel.updatePersonalization { it.copy(coverBasedThemeEnabled = enabled) }
                    }
                )
            }
        }

        if (canFullCustom) {
        // 2. Interfaz y Tipografía
        SettingsSectionCard(title = "Interfaz, Rejilla y Tipografía") {
            Text("Vista de biblioteca", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ViewMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.viewMode == mode,
                        onClick = { settingsViewModel.setViewMode(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }

            Text("Columnas en cuadrícula: ${settings.gridColumns}", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 3, 4).forEach { cols ->
                    FilterChip(
                        selected = settings.gridColumns == cols,
                        onClick = { settingsViewModel.setGridColumns(cols) },
                        label = { Text("$cols col") }
                    )
                }
            }

            Text("Tamaño de portadas", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CoverSize.entries.forEach { sz ->
                    FilterChip(
                        selected = settings.coverSize == sz,
                        onClick = { settingsViewModel.setCoverSize(sz) },
                        label = { Text(sz.label) }
                    )
                }
            }

            Text("Densidad", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UiDensity.entries.forEach { d ->
                    FilterChip(
                        selected = settings.uiDensity == d,
                        onClick = { settingsViewModel.setUiDensity(d) },
                        label = { Text(d.label) }
                    )
                }
            }

            Text("Tipografía", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FontStyle.entries.forEach { f ->
                    FilterChip(
                        selected = settings.fontStyle == f,
                        onClick = { settingsViewModel.setFontStyle(f) },
                        label = { Text(f.label) }
                    )
                }
            }

            Text("Forma de esquinas", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CornerStyle.entries.forEach { c ->
                    FilterChip(
                        selected = settings.cornerStyle == c,
                        onClick = { settingsViewModel.setCornerStyle(c) },
                        label = { Text(c.label) }
                    )
                }
            }

            Text("Estilo del reproductor", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerStyle.entries.forEach { p ->
                    FilterChip(
                        selected = settings.playerStyle == p,
                        onClick = { settingsViewModel.setPlayerStyle(p) },
                        label = { Text(p.label) }
                    )
                }
            }

            SettingSwitchRow(
                title = "Animaciones",
                subtitle = "Transiciones y giro de vinilo",
                checked = settings.animationsEnabled,
                onCheckedChange = { settingsViewModel.setAnimationsEnabled(it) }
            )
            SettingSwitchRow(
                title = "Visualizador de espectro",
                subtitle = "Barras y ondas en tiempo real en Reproduciendo ahora",
                checked = settings.showVisualizer,
                onCheckedChange = { settingsViewModel.setShowVisualizer(it) }
            )
        }

        // 2B. Personalización Avanzada del Reproductor y Gestos
        SettingsSectionCard(title = "Reproductor: Forma de onda, Gestos y Fondos") {
            val p = settings.personalization

            Text("Fondo del reproductor", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerBackgroundMode.entries.forEach { mode ->
                    FilterChip(
                        selected = p.playerBackgroundMode == mode,
                        onClick = {
                            settingsViewModel.updatePersonalization { it.copy(playerBackgroundMode = mode) }
                        },
                        label = { Text(mode.label) }
                    )
                }
            }

            if (p.playerBackgroundMode == PlayerBackgroundMode.CUSTOM_SOLID) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = bgHexInput,
                        onValueChange = { bgHexInput = it },
                        label = { Text("Color sólido (#RRGGBB)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        if (Regex("^#?[0-9a-fA-F]{6}$").matches(bgHexInput.trim())) {
                            val normalized = if (bgHexInput.trim().startsWith("#")) bgHexInput.trim() else "#${bgHexInput.trim()}"
                            settingsViewModel.updatePersonalization { it.copy(playerBackgroundHex = normalized) }
                        }
                    }) { Text("Aplicar") }
                }
            }

            if (p.playerBackgroundMode == PlayerBackgroundMode.CUSTOM_IMAGE) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            pickCustomBgPhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Image, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (p.playerBackgroundImagePath.isBlank()) "Elegir foto" else "Cambiar foto")
                    }
                    if (p.playerBackgroundImagePath.isNotBlank()) {
                        OutlinedButton(onClick = { settingsViewModel.clearCustomBackgroundImage() }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Quitar foto", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Opacidad / intensidad del fondo", style = MaterialTheme.typography.bodyMedium)
                Text("${(p.playerBackgroundOpacity * 100).roundToInt()}%", color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = p.playerBackgroundOpacity,
                onValueChange = { op -> settingsViewModel.updatePersonalization { it.copy(playerBackgroundOpacity = op) } },
                valueRange = 0.15f..1.0f
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text("Barra de progreso con forma de onda", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WaveformStyle.entries.forEach { wfStyle ->
                    FilterChip(
                        selected = p.waveform.style == wfStyle,
                        onClick = {
                            settingsViewModel.updatePersonalization {
                                it.copy(waveform = it.waveform.copy(style = wfStyle))
                            }
                        },
                        label = { Text(wfStyle.label) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Densidad de barras", style = MaterialTheme.typography.bodyMedium)
                Text("${p.waveform.barCount}", color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = p.waveform.barCount.toFloat(),
                onValueChange = { c ->
                    settingsViewModel.updatePersonalization {
                        it.copy(waveform = it.waveform.copy(barCount = c.roundToInt().coerceIn(24, 88)))
                    }
                },
                valueRange = 24f..88f
            )
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Redondeo de barras", style = MaterialTheme.typography.bodyMedium)
                Text("${p.waveform.roundnessPercent}%", color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = p.waveform.roundnessPercent.toFloat(),
                onValueChange = { r ->
                    settingsViewModel.updatePersonalization {
                        it.copy(waveform = it.waveform.copy(roundnessPercent = r.roundToInt().coerceIn(0, 100)))
                    }
                },
                valueRange = 0f..100f
            )
            SettingSwitchRow(
                title = "Brillo de progreso activo",
                subtitle = "Destaca el tramo reproducido de la onda",
                checked = p.waveform.glowEnabled,
                onCheckedChange = { glow ->
                    settingsViewModel.updatePersonalization {
                        it.copy(waveform = it.waveform.copy(glowEnabled = glow))
                    }
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            CavaCustomizationSection(
                config = p.cava,
                liveBars = visualizerBars,
                isPlaying = playbackState.isPlaying,
                albumAccentColor = albumAccentColor,
                onUpdate = { updatedCava ->
                    settingsViewModel.updatePersonalization { it.copy(cava = updatedCava) }
                },
                onReset = { settingsViewModel.resetCavaConfig() }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text("Gestos en la carátula del reproductor", style = MaterialTheme.typography.labelLarge)
            SettingSwitchRow(
                title = "Deslizar horizontal para cambiar pista",
                subtitle = "Izquierda = siguiente, Derecha = anterior",
                checked = p.gestures.horizontalSwipeChangeTrack,
                onCheckedChange = { on ->
                    settingsViewModel.updatePersonalization {
                        it.copy(gestures = it.gestures.copy(horizontalSwipeChangeTrack = on))
                    }
                }
            )
            SettingSwitchRow(
                title = "Doble toque para adelantar / retroceder",
                subtitle = "Toca izquierda/derecha de la carátula para saltar ±${p.gestures.doubleTapSeekSeconds}s",
                checked = p.gestures.doubleTapSeekEnabled,
                onCheckedChange = { on ->
                    settingsViewModel.updatePersonalization {
                        it.copy(gestures = it.gestures.copy(doubleTapSeekEnabled = on))
                    }
                }
            )
            if (p.gestures.doubleTapSeekEnabled) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Salto por doble toque", style = MaterialTheme.typography.bodySmall)
                    Text("${p.gestures.doubleTapSeekSeconds} s", color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = p.gestures.doubleTapSeekSeconds.toFloat(),
                    onValueChange = { s ->
                        settingsViewModel.updatePersonalization {
                            it.copy(gestures = it.gestures.copy(doubleTapSeekSeconds = s.roundToInt().coerceIn(5, 30)))
                        }
                    },
                    valueRange = 5f..30f,
                    steps = 4
                )
            }
            SettingSwitchRow(
                title = "Deslizar vertical (abajo: minimizar / arriba: letras)",
                subtitle = "Navegación rápida por gestos en Reproduciendo ahora",
                checked = p.gestures.verticalSwipeCloseOrLyrics,
                onCheckedChange = { on ->
                    settingsViewModel.updatePersonalization {
                        it.copy(gestures = it.gestures.copy(verticalSwipeCloseOrLyrics = on))
                    }
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text("Acción al deslizar canciones hacia la IZQUIERDA", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SongSwipeAction.entries.forEach { action ->
                    FilterChip(
                        selected = p.songSwipeLeftAction == action,
                        onClick = {
                            settingsViewModel.updatePersonalization { it.copy(songSwipeLeftAction = action) }
                        },
                        label = { Text(action.label) }
                    )
                }
            }
            Text("Acción al deslizar canciones hacia la DERECHA", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SongSwipeAction.entries.forEach { action ->
                    FilterChip(
                        selected = p.songSwipeRightAction == action,
                        onClick = {
                            settingsViewModel.updatePersonalization { it.copy(songSwipeRightAction = action) }
                        },
                        label = { Text(action.label) }
                    )
                }
            }
        }

        // 3. Letras Sincronizadas (.lrc)
        SettingsSectionCard(title = "Letras Sincronizadas (.lrc)") {
            LyricsCustomizationContent(
                settings = settings,
                settingsViewModel = settingsViewModel,
                currentSong = playbackState.currentSong,
                albumAccentColor = albumAccentColor,
                showPreview = true
            )
        }

        // 4. Pestañas visibles y orden
        SettingsSectionCard(title = "Pestañas y Orden") {
            Text(
                text = "Reordena u oculta pestañas de la Biblioteca. Activa 'Reproduciendo' para fijar el reproductor como pestaña.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val currentTabs = settings.visibleTabs
            LibraryTab.entries.forEach { tab ->
                val idx = currentTabs.indexOf(tab)
                val visible = idx >= 0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (visible && idx > 0) {
                        IconButton(onClick = {
                            val mutable = currentTabs.toMutableList()
                            mutable.removeAt(idx)
                            mutable.add(idx - 1, tab)
                            settingsViewModel.setVisibleTabs(mutable)
                        }) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Subir pestaña", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (visible && idx < currentTabs.lastIndex) {
                        IconButton(onClick = {
                            val mutable = currentTabs.toMutableList()
                            mutable.removeAt(idx)
                            mutable.add(idx + 1, tab)
                            settingsViewModel.setVisibleTabs(mutable)
                        }) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Bajar pestaña", modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(onClick = {
                        if (visible && currentTabs.size > 1) {
                            settingsViewModel.setVisibleTabs(currentTabs.filter { it != tab })
                        } else if (!visible) {
                            settingsViewModel.setVisibleTabs(currentTabs + tab)
                        }
                    }) {
                        Icon(
                            if (visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                            contentDescription = "Mostrar/Ocultar"
                        )
                    }
                }
            }
        }
        } // fin if (canFullCustom) de personalización UI / letras / pestañas

        // 5. Motor de Audio y Escaneo
        SettingsSectionCard(title = if (canTechInfo) "Motor de Audio Hi-Res y Biblioteca" else "Reproducción y Biblioteca") {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Crossfade entre canciones", style = MaterialTheme.typography.bodyMedium)
                Text("${settings.crossfadeSeconds} s", color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = settings.crossfadeSeconds.toFloat(),
                onValueChange = { settingsViewModel.setCrossfadeSeconds(it.roundToInt()) },
                valueRange = 0f..12f,
                steps = 11
            )
            SettingSwitchRow(
                title = "Gapless playback",
                subtitle = "Reproducción continua sin silencios entre pistas",
                checked = settings.gaplessEnabled,
                onCheckedChange = { settingsViewModel.setGaplessEnabled(it) }
            )
            SettingSwitchRow(
                title = "Reescaneo automático al iniciar",
                subtitle = "Detecta nuevos archivos en tus carpetas SAF al abrir MuZicBit",
                checked = settings.autoScanOnLaunch,
                onCheckedChange = { settingsViewModel.setAutoScanOnLaunch(it) }
            )

            if (canTechInfo || canDspPro) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Salida activa: ${activeDevice?.productName ?: "Altavoz"} (${activeDevice?.deviceType?.label ?: "Altavoz"})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (canTechInfo) {
                        OutlinedButton(
                            onClick = { showDiagnosticsSheet = true },
                            modifier = Modifier.weight(1f).testTag("settings_open_diagnostics")
                        ) {
                            Icon(Icons.Filled.GraphicEq, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Diagnóstico")
                        }
                    }
                    if (canDspPro) {
                        OutlinedButton(
                            onClick = { showDspSheet = true },
                            modifier = Modifier.weight(1f).testTag("settings_open_dsp")
                        ) {
                            Icon(Icons.Filled.Tune, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("DSP 32-bit")
                        }
                    }
                }
                if (canDspPro) {
                    OutlinedButton(
                        onClick = { showDevicesSheet = true },
                        modifier = Modifier.fillMaxWidth().testTag("settings_open_devices")
                    ) {
                        Icon(Icons.Filled.Headphones, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Dispositivos y Perfiles EQ/DSP (${connectedDevices.size})")
                    }
                }
            }
        }

        if (canFullCustom) {
        // 5A. Notificación Multimedia Personalizable
        SettingsSectionCard(title = "Notificación Multimedia") {
            val notif = settings.notificationSettings
            SettingSwitchRow(
                title = "Botones Anterior / Siguiente",
                subtitle = "Muestra los controles de cambio de pista en la notificación",
                checked = notif.showSeekButtons,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(showSeekButtons = on) } }
            )
            SettingSwitchRow(
                title = "Botón de Favorito",
                subtitle = "Marca o desmarca favoritos directamente desde la notificación",
                checked = notif.showFavoriteButton,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(showFavoriteButton = on) } }
            )
            SettingSwitchRow(
                title = "Botón de Aleatorio",
                subtitle = "Alterna el modo aleatorio desde la barra de estado",
                checked = notif.showShuffleButton,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(showShuffleButton = on) } }
            )
            SettingSwitchRow(
                title = "Mostrar formato Hi-Res en subtítulo",
                subtitle = "Incluye códec, bits y frecuencia junto al artista",
                checked = notif.showFormatInSubtitle,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(showFormatInSubtitle = on) } }
            )
            SettingSwitchRow(
                title = "Colorización desde portada",
                subtitle = "Aplica el tono dominante de la carátula en la notificación",
                checked = notif.colorized,
                onCheckedChange = { on -> settingsViewModel.updateNotificationSettings { it.copy(colorized = on) } }
            )
        }

        // 5A2. Widgets de Inicio, Atajos y Android Auto
        SettingsSectionCard(title = "Widgets, Atajos y Android Auto") {
            Text(
                text = "Añade widgets de control offline al escritorio, usa atajos manteniendo pulsado el icono de Zephyr o navega tu biblioteca desde Android Auto.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { settingsViewModel.requestPinWidget(isExpanded = false) },
                    modifier = Modifier.weight(1f).testTag("pin_compact_widget_button")
                ) {
                    Icon(Icons.Filled.Widgets, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Widget 4×1")
                }
                OutlinedButton(
                    onClick = { settingsViewModel.requestPinWidget(isExpanded = true) },
                    modifier = Modifier.weight(1f).testTag("pin_expanded_widget_button")
                ) {
                    Icon(Icons.Filled.Widgets, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Widget 4×2")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.DirectionsCar, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Android Auto activo vía MediaLibraryService (Recientes, Favoritos, Álbumes, Artistas, Playlists y Búsqueda offline).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        } // fin canFullCustom notificación/widgets

        // 5A3. Zephyr Lab (Experimental: LUFS BS.1770, Convolver IR y Visualizadores)
        if (canLab) {
        val lab = settings.zephyrLab
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_zephyr_lab_section")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Science, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Zephyr Lab",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            StabilityBadge(FeatureStability.EXPERIMENTAL)
                        }
                        Text(
                            text = "Procesamiento experimental en coma flotante 32-bit offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // A. Análisis LUFS (ITU-R BS.1770-4)
                if (canLabLufs) {
                SettingSwitchRow(
                    title = "Análisis LUFS en tiempo real (BS.1770)",
                    subtitle = "Calcula Momentáneo, Corto Plazo, Integrado y True Peak dBTP",
                    checked = lab.lufsAnalysisEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            runWithBetaWarning(CapabilityIds.LAB_LUFS) {
                                settingsViewModel.updateZephyrLab { it.copy(lufsAnalysisEnabled = true) }
                            }
                        } else {
                            settingsViewModel.updateZephyrLab { it.copy(lufsAnalysisEnabled = false) }
                        }
                    }
                )

                if (lab.lufsAnalysisEnabled) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "M: %.1f LUFS  •  S: %.1f LUFS  •  I: %.1f LUFS  •  TP: %.1f dBTP",
                                    lufsTelemetry.momentaryLufs,
                                    lufsTelemetry.shortTermLufs,
                                    lufsTelemetry.integratedLufs,
                                    lufsTelemetry.truePeakDbTp
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "También visible en vivo en Reproduciendo ahora y con el comando 'lab lufs'.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        runWithBetaWarning(CapabilityIds.LAB_LUFS) {
                            settingsViewModel.analyzeCurrentTrackLufs()
                        }
                    },
                    enabled = !isAnalyzingLufs && playbackState.currentSong != null,
                    modifier = Modifier.fillMaxWidth().testTag("lab_analyze_track_lufs_button")
                ) {
                    Text(
                        if (isAnalyzingLufs) "Analizando pista completa..."
                        else "Analizar pista actual (LUFS completo offline)"
                    )
                }
                if (isAnalyzingLufs) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                offlineLufsReport?.let { rep ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "Reporte completo • Integrado: %.1f LUFS | Corto máx: %.1f LUFS | True Peak: %.2f dBTP | Rango dinámico: %.1f LU (%d Hz, %d ch)",
                                rep.integratedLufs,
                                rep.shortTermMaxLufs,
                                rep.truePeakDbTp,
                                rep.dynamicRangeLu,
                                rep.sampleRateHz,
                                rep.channelCount
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (canLabConvolver || canLabVis) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                }
                } // fin canLabLufs

                // B. Convolver IR
                if (canLabConvolver) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Convolver IR", style = MaterialTheme.typography.labelLarge)
                    StabilityBadge(FeatureStability.EXPERIMENTAL)
                }
                SettingSwitchRow(
                    title = "Convolver acústico con respuestas IR",
                    subtitle = "Carga archivos .wav reales o presets acústicos por FFT particionada",
                    checked = lab.convolverEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                settingsViewModel.updateZephyrLab { it.copy(convolverEnabled = true) }
                            }
                        } else {
                            settingsViewModel.updateZephyrLab { it.copy(convolverEnabled = false) }
                        }
                    }
                )
                Text(
                    text = "Impulso activo: ${lab.convolverIrName}" +
                        if (lufsTelemetry.irSampleCount > 0) " (${lufsTelemetry.irSampleCount} muestras @ ${lufsTelemetry.irSampleRateHz} Hz)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                pickConvolverIrLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*", "*/*"))
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("lab_load_ir_wav_button")
                    ) {
                        Icon(Icons.Filled.UploadFile, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cargar .wav IR")
                    }
                    if (lab.convolverIrUri.isNotBlank()) {
                        OutlinedButton(onClick = { settingsViewModel.clearConvolverIr() }) {
                            Text("Quitar IR")
                        }
                    }
                }
                Text("Presets IR integrados:", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = lab.convolverIrUri == "builtin://room",
                        onClick = {
                            runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                settingsViewModel.loadSyntheticConvolverIr("room")
                            }
                        },
                        label = { Text("Estudio cercano") }
                    )
                    FilterChip(
                        selected = lab.convolverIrUri == "builtin://hall",
                        onClick = {
                            runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                settingsViewModel.loadSyntheticConvolverIr("hall")
                            }
                        },
                        label = { Text("Sala sinfónica") }
                    )
                    FilterChip(
                        selected = lab.convolverIrUri == "builtin://warm",
                        onClick = {
                            runWithBetaWarning(CapabilityIds.LAB_CONVOLVER_IR) {
                                settingsViewModel.loadSyntheticConvolverIr("warm")
                            }
                        },
                        label = { Text("Calidez analógica") }
                    )
                }

                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Mezcla Dry / Wet", style = MaterialTheme.typography.bodyMedium)
                    Text("${lab.convolverMixPercent}%", color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = lab.convolverMixPercent.toFloat(),
                    onValueChange = { m ->
                        settingsViewModel.updateZephyrLab { it.copy(convolverMixPercent = m.roundToInt().coerceIn(0, 100)) }
                    },
                    valueRange = 0f..100f
                )
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Preamp del Convolver", style = MaterialTheme.typography.bodyMedium)
                    Text(String.format(Locale.US, "%+.1f dB", lab.convolverPreampDb), color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = lab.convolverPreampDb,
                    onValueChange = { pDb ->
                        settingsViewModel.updateZephyrLab { it.copy(convolverPreampDb = pDb.coerceIn(-12f, 12f)) }
                    },
                    valueRange = -12f..12f
                )

                if (canLabVis) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                }
                } // fin canLabConvolver

                // C. Visualizadores experimentales
                if (canLabVis) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Visualizador en Reproduciendo ahora", style = MaterialTheme.typography.labelLarge)
                    StabilityBadge(FeatureStability.BETA)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExperimentalVisualizerStyle.entries.forEach { vis ->
                        FilterChip(
                            selected = lab.experimentalVisualizerStyle == vis,
                            onClick = {
                                if (vis == ExperimentalVisualizerStyle.SPECTRUM) {
                                    settingsViewModel.updateZephyrLab { it.copy(experimentalVisualizerStyle = vis) }
                                } else {
                                    runWithBetaWarning(CapabilityIds.LAB_VISUALIZERS) {
                                        settingsViewModel.updateZephyrLab { it.copy(experimentalVisualizerStyle = vis) }
                                    }
                                }
                            },
                            label = { Text(vis.label) }
                        )
                    }
                }
                } // fin canLabVis
            }
        }
        } // fin canLab

        // 5A4. Herramientas de desarrollo, Plugins Beta por separado y Snapshots
        if (canDevTools) {
            CapabilityDeveloperInspectorCard(
                capabilities = caps,
                snapshots = configSnapshots,
                persistedErrorCount = persistedErrors.size,
                onToggleCapability = { desc, enabled ->
                    if (enabled && caps.requiresWarning(desc.id)) {
                        runWithBetaWarning(desc.id) {
                            settingsViewModel.togglePluginCapability(desc.id, true)
                        }
                    } else {
                        settingsViewModel.togglePluginCapability(desc.id, enabled)
                    }
                },
                onSaveSnapshot = { settingsViewModel.saveManualConfigSnapshot() },
                onRestoreSnapshot = { id -> settingsViewModel.restoreConfigSnapshot(id) },
                onOpenLogsViewer = if (canLogs) {
                    { showLogsSheet = true }
                } else null
            )
        }

        if (canBackup) {
        // 5B. Respaldo y Restauración JSON
        SettingsSectionCard(title = "Respaldo y Restauración JSON") {
            Text(
                text = "Exporta e importa tus ajustes, presets de letras, ecualizador, playlists manuales, playlists inteligentes, favoritos y sencillos en JSON offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!backupStatus.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = backupStatus.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { exportBackupLauncher.launch("zephyr_backup.json") },
                    modifier = Modifier.weight(1f).testTag("export_backup_button")
                ) {
                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Exportar JSON")
                }
                OutlinedButton(
                    onClick = { importBackupLauncher.launch(arrayOf("application/json", "text/plain")) },
                    modifier = Modifier.weight(1f).testTag("import_backup_button")
                ) {
                    Icon(Icons.Filled.UploadFile, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Importar JSON")
                }
            }

            OutlinedButton(
                onClick = { settingsViewModel.createLocalBackup() },
                modifier = Modifier.fillMaxWidth().testTag("quick_local_backup_button")
            ) {
                Icon(Icons.Filled.Backup, null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Crear copia rápida interna")
            }

            if (localBackups.isNotEmpty()) {
                Text("Copias internas recientes:", style = MaterialTheme.typography.labelMedium)
                localBackups.take(3).forEach { fileName ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = fileName,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { settingsViewModel.restoreLocalBackup(fileName) }) {
                            Icon(Icons.Filled.Restore, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Restaurar")
                        }
                    }
                }
            }
        }

        // 5C. Optimización de Memoria RAM y Caché de Portadas
        SettingsSectionCard(title = "Memoria y Caché de Portadas") {
            val cacheMb = String.format("%.1f MB", artworkCacheBytes / (1024.0 * 1024.0))
            Text(
                text = "Portadas reducidas automáticamente (RGB_565 ≤900px) con caché LRU en RAM y disco.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Caché en disco: $cacheMb", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                OutlinedButton(
                    onClick = { settingsViewModel.clearArtworkCache() },
                    modifier = Modifier.testTag("clear_artwork_cache_button")
                ) {
                    Icon(Icons.Filled.CleaningServices, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Limpiar caché")
                }
            }
        }
        } // fin canBackup

        // 5D. Registro local de Scrobbles offline (.scrobbler.log)
        SettingsSectionCard(title = "Scrobbles Offline (.scrobbler.log)") {
            Text(
                text = "Guarda cada reproducción válida localmente sin conexión y expórtala en formato estándar .scrobbler.log (Last.fm / Libre.fm).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Scrobbles registrados: $scrobbleCount",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { exportScrobbleLauncher.launch(".scrobbler.log") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_export_scrobble_button")
                ) {
                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Exportar .scrobbler.log")
                }
                OutlinedButton(
                    onClick = { settingsViewModel.exportScrobblerLogInternal() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_export_scrobble_internal_button")
                ) {
                    Icon(Icons.Filled.Backup, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copia interna")
                }
            }
        }

        // 6. Acerca de / Créditos (Texto exacto requerido)
        SettingsSectionCard(title = "Acerca de / Créditos") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Maked by: Zephyr • Open Source",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("credits_text")
                    )
                    Text(
                        text = "Versión ${BuildConfig.VERSION_NAME} • Motor Media3 32-bit Float • 100% Offline",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = { showLicenseDialog = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Gavel, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Licencia Open Source (GNU GPL-3.0)")
            }
        }
    }

    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            title = { Text("Licencia GNU GPL-3.0") },
            text = {
                Text(
                    """
                    Zephyr Music Player — Maked by: Zephyr • Open Source
                    Licencia: GNU General Public License v3.0 (GPL-3.0)
                    https://www.gnu.org/licenses/gpl-3.0.html

                    Este programa es software libre: puedes redistribuirlo y/o modificarlo bajo los términos de la Licencia Pública General de GNU publicada por la Free Software Foundation, ya sea la versión 3 de la Licencia, o cualquier versión posterior.

                    Este programa se distribuye sin garantía alguna, 100% offline y sin telemetría ni permisos de red.
                    """.trimIndent(),
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicenseDialog = false }) { Text("Cerrar") }
            }
        )
    }

    if (showDiagnosticsSheet) {
        val report = remember(
            playbackState.currentSong?.id,
            playbackState.outputSampleRateHz,
            dspTelemetry,
            activeDevice
        ) {
            settingsViewModel.buildDiagnosticsReport()
        }
        AudioDiagnosticsSheet(
            report = report,
            telemetry = dspTelemetry,
            onRefresh = { settingsViewModel.refreshDevices() },
            onOpenDspSettings = { showDspSheet = true },
            onDismiss = { showDiagnosticsSheet = false }
        )
    }

    if (showDspSheet) {
        ModalBottomSheet(onDismissRequest = { showDspSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp)
            ) {
                DspEffectsPanel(
                    dsp = settings.audioDsp,
                    telemetry = dspTelemetry,
                    onUpdateDsp = { settingsViewModel.updateAudioDsp(it) }
                )
            }
        }
    }

    if (showDevicesSheet) {
        ModalBottomSheet(onDismissRequest = { showDevicesSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp)
            ) {
                DeviceProfilesPanel(
                    activeDevice = activeDevice,
                    connectedDevices = connectedDevices,
                    autoSwitchEnabled = settings.deviceProfilesAutoSwitch,
                    profiles = settings.deviceProfiles,
                    onToggleAutoSwitch = { settingsViewModel.setDeviceProfilesAutoSwitch(it) },
                    onRefreshDevices = { settingsViewModel.refreshDevices() },
                    onSaveProfile = { settingsViewModel.saveProfileForDevice(it) },
                    onApplyProfile = { settingsViewModel.applyProfileForDevice(it) },
                    onResetProfile = { settingsViewModel.resetProfileForDevice(it) }
                )
            }
        }
    }

    if (showLogsSheet) {
        ModalBottomSheet(onDismissRequest = { showLogsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "Logs en tiempo real y Errores guardados",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                RealTimeLogViewerPanel(
                    liveLogs = liveLogs,
                    persistedErrors = persistedErrors,
                    onClearLive = { settingsViewModel.clearLiveLogs() },
                    onClearPersistedErrors = { settingsViewModel.clearPersistedErrors() },
                    onExportOffline = { settingsViewModel.exportLogsOffline() }
                )
            }
        }
    }

    pendingBetaAction?.let { (descriptor, onConfirmAction) ->
        BetaFeatureWarningDialog(
            descriptor = descriptor,
            onConfirm = {
                pendingBetaAction = null
                onConfirmAction()
            },
            onDismiss = { pendingBetaAction = null }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
