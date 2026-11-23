package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.model.AccentMode
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.FontStyle
import com.example.model.LibraryTab
import com.example.model.PlayerStyle
import com.example.model.UiDensity
import com.example.model.ViewMode
import com.example.ui.components.AudioDiagnosticsSheet
import com.example.ui.components.DeviceProfilesPanel
import com.example.ui.components.DspEffectsPanel
import com.example.ui.components.LyricsCustomizationContent
import com.example.ui.theme.parseHexColorOrDefault
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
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
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
    val backupStatus by settingsViewModel.backupStatus.collectAsStateWithLifecycle()
    val localBackups by settingsViewModel.localBackups.collectAsStateWithLifecycle()
    val artworkCacheBytes by settingsViewModel.artworkCacheSizeBytes.collectAsStateWithLifecycle()
    val dspTelemetry by settingsViewModel.dspTelemetry.collectAsStateWithLifecycle()
    val activeDevice by settingsViewModel.activeDevice.collectAsStateWithLifecycle()
    val connectedDevices by settingsViewModel.connectedDevices.collectAsStateWithLifecycle()

    var showLicenseDialog by remember { mutableStateOf(false) }
    var showDiagnosticsSheet by remember { mutableStateOf(false) }
    var showDspSheet by remember { mutableStateOf(false) }
    var showDevicesSheet by remember { mutableStateOf(false) }
    var hexInput by remember(settings.customAccentHex) { mutableStateOf(settings.customAccentHex) }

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

    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .padding(bottom = 120.dp)
    ) {
        Text(
            text = "Ajustes y Personalización",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        // 1. Tema y Color
        SettingsSectionCard(title = "Tema y Color") {
            Text("Modo de tema", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { settingsViewModel.setThemeMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("theme_${mode.key}")
                    )
                }
            }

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
        }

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
                subtitle = "Barras de audio en Reproduciendo ahora",
                checked = settings.showVisualizer,
                onCheckedChange = { settingsViewModel.setShowVisualizer(it) }
            )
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

        // 5. Motor de Audio y Escaneo
        SettingsSectionCard(title = "Motor de Audio Hi-Res y Biblioteca") {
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
                subtitle = "Detecta nuevos archivos en tus carpetas SAF al abrir Zephyr",
                checked = settings.autoScanOnLaunch,
                onCheckedChange = { settingsViewModel.setAutoScanOnLaunch(it) }
            )

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Salida activa: ${activeDevice?.productName ?: "Altavoz"} (${activeDevice?.deviceType?.label ?: "Altavoz"})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showDiagnosticsSheet = true },
                    modifier = Modifier.weight(1f).testTag("settings_open_diagnostics")
                ) {
                    Icon(Icons.Filled.GraphicEq, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Diagnóstico")
                }
                OutlinedButton(
                    onClick = { showDspSheet = true },
                    modifier = Modifier.weight(1f).testTag("settings_open_dsp")
                ) {
                    Icon(Icons.Filled.Tune, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("DSP 32-bit")
                }
            }
            OutlinedButton(
                onClick = { showDevicesSheet = true },
                modifier = Modifier.fillMaxWidth().testTag("settings_open_devices")
            ) {
                Icon(Icons.Filled.Headphones, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Dispositivos y Perfiles EQ/DSP (${connectedDevices.size})")
            }
        }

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
