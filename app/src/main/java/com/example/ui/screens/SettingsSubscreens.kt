package com.example.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.icons.AppLauncherIconVariant
import com.example.R
import com.example.data.icons.IconPackData
import com.example.data.repository.BulkLyricsProgress
import com.example.experience.CapabilitySnapshot
import com.example.experience.ExperienceSwitchResult
import com.example.ui.components.rememberRestorableScrollState
import com.example.model.AccentMode
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.AppThemeMode
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.EffectsLevel
import com.example.model.FontStyle
import com.example.model.GlassStyle
import com.example.model.LibraryTab
import com.example.model.LibraryToolbarAction
import com.example.model.PlayerBackgroundMode
import com.example.model.PlayerStyle
import com.example.model.Song
import com.example.model.SongSwipeAction
import com.example.model.ThinkingOrbsMode
import com.example.model.UiDensity
import com.example.model.UiMemoryMode
import com.example.model.UiMemoryTtl
import com.example.model.AppStartDestination
import com.example.model.BackToExitMode
import com.example.model.SectionTransitionMode
import com.example.model.UserSettings
import com.example.model.ViewMode
import com.example.model.WaveformStyle
import com.example.ui.components.CavaCustomizationSection
import com.example.ui.components.ExperienceSwitcherSection
import com.example.ui.components.IconCustomizationSection
import com.example.ui.components.LyricsCustomizationContent
import com.example.ui.components.LyricsProvidersContent
import com.example.ui.orbs.OrbMotion
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.LocalOrbMotion
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.components.TypographySettingsSection
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalGlassStyle
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.parseHexColorOrDefault
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class SettingsCategory(
    val id: String,
    val title: String,
    val keywords: String,
    val icon: AppIcon
) {
    EXPERIENCE(
        id = "experience",
        title = "Experiencia y modo",
        keywords = "experiencia modo simple avanzado experimental beta demuvys",
        icon = AppIcon.AUTO_AWESOME
    ),
    APPEARANCE(
        id = "appearance",
        title = "Temas y apariencia",
        keywords = "tema oscuro claro amoled acento portada color hex fuente tipografia rejilla densidad esquinas iconos svg pack vidrio glass haze desenfoque barra navegacion inferior menu lateral orbes animados thinking orbs memoria posicion desplazamiento recordar caducar inicio",
        icon = AppIcon.PALETTE
    ),
    PLAYER_ANIM(
        id = "player_anim",
        title = "Reproductor y animaciones",
        keywords = "reproductor estilo moderno vinilo esqueuomorfico animacion reducida desactivada onda cava gestos deslizar pestañas",
        icon = AppIcon.PLAY_CIRCLE
    ),
    LYRICS(
        id = "lyrics",
        title = "Letras y fuentes",
        keywords = "letras lrc karaoke cine tamaño fuente alineacion color desenfoque blur offset",
        icon = AppIcon.LYRICS
    ),
    AUDIO_EQ(
        id = "audio_eq",
        title = "Audio y ecualizador",
        keywords = "audio crossfade gapless diagnostico dac dsp 32bit replaygain crossfeed compresor dispositivos notificacion widgets android auto proteccion auditiva volumen seguro limite pin",
        icon = AppIcon.EQUALIZER
    ),
    CAST(
        id = "cast",
        title = "Cast y Chromecast",
        keywords = "cast chromecast transmitir google cast transcodificar puerto servidor http calidad dispositivo wifi",
        icon = AppIcon.CAST
    ),
    LIBRARY(
        id = "library",
        title = "Biblioteca y carpetas",
        keywords = "biblioteca carpetas saf reescaneo automatico cache portadas duplicados metadatos ocultas hidden eliminar restaurar",
        icon = AppIcon.FOLDER_OPEN
    ),
    TERMINAL(
        id = "terminal",
        title = "Terminal y scripts",
        keywords = "terminal script startup.zx alias macros comandos personalizados zx",
        icon = AppIcon.TERMINAL
    ),
    BETA_LAB(
        id = "beta_lab",
        title = "BETA / Experimental",
        keywords = "lab lufs bs1770 convolver ir wav visualizador plugins beta logs errores snapshots thinking orbs galeria",
        icon = AppIcon.SCIENCE
    ),
    SERVICES(
        id = "services",
        title = "Servicios (IA y Last.fm)",
        keywords = "servicios asistente ia deepseek gemini openai byok api key lastfm last.fm librefm scrobble actividad bio descubrir",
        icon = AppIcon.CLOUD_SYNC
    ),
    BACKUP_DATA(
        id = "backup_data",
        title = "Respaldo y datos",
        keywords = "respaldo backup restaurar json scrobble .scrobbler.log cache ram",
        icon = AppIcon.BACKUP
    ),
    ABOUT(
        id = "about",
        title = "Acerca de y créditos",
        keywords = "acerca creditos zephyr gnu gpl libre licencia terceros derechos version",
        icon = AppIcon.INFO
    )
}

@Composable
internal fun SettingsSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth()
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
internal fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun ExperienceSettingsSubscreen(
    capabilities: CapabilitySnapshot,
    switchResult: ExperienceSwitchResult?,
    settingsViewModel: SettingsViewModel,
    onRestartApp: () -> Unit
) {
    ExperienceSwitcherSection(
        currentMode = capabilities.mode,
        switchResult = switchResult,
        onSelectMode = { settingsViewModel.switchExperienceMode(it) },
        onRestartApp = onRestartApp,
        onDismissNotice = { settingsViewModel.dismissExperienceSwitchNotice() }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceSettingsSubscreen(
    settings: UserSettings,
    canFullCustom: Boolean,
    canCustomIconsAdvanced: Boolean,
    canAdvancedFonts: Boolean,
    activeIconPack: IconPackData?,
    installedIconPacks: List<String>,
    currentSong: Song?,
    settingsViewModel: SettingsViewModel,
    onImportSvgFolder: () -> Unit,
    onImportIconJsonPack: () -> Unit,
    onExportIconJsonPack: () -> Unit,
    onImportLocalFonts: () -> Unit,
    onExportTypographyJson: () -> Unit,
    onImportTypographyJson: () -> Unit
) {
    var hexInput by remember(settings.customAccentHex) { mutableStateOf(settings.customAccentHex) }
    val installedFonts by settingsViewModel.installedFonts.collectAsStateWithLifecycle()
    val fontsourceCatalog by settingsViewModel.fontsourceCatalog.collectAsStateWithLifecycle()
    val isFontCatalogLoading by settingsViewModel.isFontCatalogLoading.collectAsStateWithLifecycle()
    val fontCatalogError by settingsViewModel.fontCatalogError.collectAsStateWithLifecycle()
    val fontDownloadState by settingsViewModel.fontDownloadState.collectAsStateWithLifecycle()
    val fontFeedback by settingsViewModel.fontFeedback.collectAsStateWithLifecycle()

    // Vista previa en vivo de Tema, Vidrio, Tipografía, Esquinas y Acento
    val previewHazeState = rememberHazeState()
    val effectsLevel = LocalEffectsLevel.current
    val effectiveGlassStyle = if (canFullCustom) settings.glassStyle else GlassStyle.SUBTLE
    SettingsSectionCard(title = "Vista previa en vivo") {
        val cornerRadius = settings.cornerStyle.cardRadiusDp.dp
        val previewBrush = Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.secondaryContainer
            )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(cornerRadius))
                .testTag("glass_live_preview_card")
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .hazeSource(state = previewHazeState, zIndex = 0f)
                    .background(previewBrush)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .offset(x = 12.dp, y = (-12).dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                )
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .align(Alignment.BottomEnd)
                        .offset(x = (-18).dp, y = 10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.60f))
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
                    .zephyrGlassSurface(
                        hazeState = previewHazeState,
                        shape = RoundedCornerShape(cornerRadius),
                        surfaceType = ZephyrGlassSurfaceType.CARD,
                        glassStyleOverride = effectiveGlassStyle
                    )
                    .padding(12.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape((settings.cornerStyle.cardRadiusDp * 0.65f).dp))
                        .background(MaterialTheme.colorScheme.primary)
                ) {
                    AppVectorIcon(
                        icon = AppIcon.MUSIC_NOTE,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentSong?.title ?: "Demuvys Hi-Res Preview",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${settings.themeMode.label} • ${settings.typography.allStyle.fontName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = "${stringResource(R.string.appearance_glass_preview_chip)}: ${effectiveGlassStyle.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }

    AppLauncherIconSelectorCard(
        selectedVariant = AppLauncherIconVariant.fromKey(settings.launcherIconVariant),
        onSelectVariant = { settingsViewModel.setLauncherIconVariant(it) }
    )

    SettingsSectionCard(title = stringResource(R.string.appearance_glass_style_title)) {
        Text(
            text = stringResource(R.string.appearance_glass_style_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassStyle.entries.forEach { style ->
                FilterChip(
                    selected = settings.glassStyle == style,
                    onClick = { settingsViewModel.setGlassStyle(style) },
                    label = { Text(style.label) },
                    modifier = Modifier.testTag("glass_style_${style.key}")
                )
            }
        }
        Text(
            text = settings.glassStyle.description,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        if (effectsLevel == EffectsLevel.OFF || effectsLevel == EffectsLevel.MIN) {
            Text(
                text = if (effectsLevel == EffectsLevel.OFF) {
                    "Efectos en OFF: el desenfoque y vidrio están desactivados para máximo rendimiento."
                } else {
                    "Efectos en Mínimo: se usa translucidez ligera sin desenfoque de GPU."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    SettingsSectionCard(title = stringResource(R.string.appearance_bottom_nav_title)) {
        Text(
            text = stringResource(R.string.appearance_bottom_nav_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !settings.showBottomNavBar,
                onClick = { settingsViewModel.setShowBottomNavBar(false) },
                label = { Text(stringResource(R.string.appearance_bottom_nav_hidden)) },
                modifier = Modifier.testTag("bottom_bar_hidden_chip")
            )
            FilterChip(
                selected = settings.showBottomNavBar,
                onClick = { settingsViewModel.setShowBottomNavBar(true) },
                label = { Text(stringResource(R.string.appearance_bottom_nav_visible)) },
                modifier = Modifier.testTag("bottom_bar_visible_chip")
            )
        }
    }

    SettingsSectionCard(title = "Botones fijos de la barra de la biblioteca") {
        Text(
            text = "Elige hasta 2 acciones rápidas fuera del menú «⋯» (por defecto ninguna). En terminal: ui toolbar pin <acciones>.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = settings.pinnedLibraryToolbarActions.isEmpty(),
                onClick = { settingsViewModel.resetPinnedLibraryToolbarActions() },
                label = { Text("Ninguno (solo «⋯»)") },
                modifier = Modifier.testTag("library_toolbar_pin_none")
            )
            LibraryToolbarAction.entries.forEach { action ->
                val isPinned = action in settings.pinnedLibraryToolbarActions
                FilterChip(
                    selected = isPinned,
                    onClick = { settingsViewModel.togglePinnedLibraryToolbarAction(action) },
                    label = { Text(action.shortLabel) },
                    modifier = Modifier.testTag("library_toolbar_pin_${action.key}")
                )
            }
        }
    }

    SettingsSectionCard(title = stringResource(R.string.appearance_thinking_orbs_title)) {
        val activeMotion = LocalOrbMotion.current
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ThinkingOrb(
                state = OrbState.COMPOSING,
                size = 30.dp,
                active = true,
                modifier = Modifier.testTag("appearance_thinking_orbs_preview")
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.appearance_thinking_orbs_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (activeMotion.name != settings.thinkingOrbsMode.name) {
                    Text(
                        text = "Efectivo ahora según Nivel de efectos: ${when (activeMotion) {
                            OrbMotion.NORMAL -> "Normal"
                            OrbMotion.REDUCED -> "Reducido"
                            OrbMotion.OFF -> "Desactivado"
                        }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThinkingOrbsMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.thinkingOrbsMode == mode,
                    onClick = { settingsViewModel.setThinkingOrbsMode(mode) },
                    label = {
                        Text(
                            when (mode) {
                                ThinkingOrbsMode.NORMAL -> stringResource(R.string.thinking_orbs_mode_normal)
                                ThinkingOrbsMode.REDUCED -> stringResource(R.string.thinking_orbs_mode_reduced)
                                ThinkingOrbsMode.OFF -> stringResource(R.string.thinking_orbs_mode_off)
                            }
                        )
                    },
                    modifier = Modifier.testTag("thinking_orbs_mode_${mode.key}")
                )
            }
        }
    }

    SettingsSectionCard(title = "Memoria de interfaz") {
        var memoryClearedFeedback by remember { mutableStateOf(false) }
        Text(
            text = "Recuerda dónde estabas (scroll, pestaña, filtros, carpeta o detalle abierto) al volver entre pantallas o reabrir la app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("Recordar mi posición", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            UiMemoryMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.uiMemoryMode == mode,
                    onClick = {
                        memoryClearedFeedback = false
                        settingsViewModel.setUiMemoryMode(mode)
                    },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("settings_ui_memory_mode_${mode.key}")
                )
            }
        }

        if (settings.uiMemoryMode != UiMemoryMode.OFF) {
            Spacer(modifier = Modifier.height(4.dp))
            Text("Caducar después de", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                UiMemoryTtl.entries.forEach { ttl ->
                    FilterChip(
                        selected = settings.uiMemoryTtlHours == ttl.hours,
                        onClick = {
                            memoryClearedFeedback = false
                            settingsViewModel.setUiMemoryTtlHours(ttl.hours)
                        },
                        label = { Text(ttl.label) },
                        modifier = Modifier.testTag("settings_ui_memory_ttl_${ttl.hours}")
                    )
                }
            }

            if (settings.uiMemoryMode == UiMemoryMode.ALWAYS) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Al abrir la app", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppStartDestination.entries.forEach { dest ->
                        FilterChip(
                            selected = settings.appStartDestination == dest,
                            onClick = { settingsViewModel.setAppStartDestination(dest) },
                            label = { Text(dest.label) },
                            modifier = Modifier.testTag("settings_ui_memory_start_${dest.key}")
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        OutlinedButton(
            onClick = {
                settingsViewModel.clearUiMemory()
                memoryClearedFeedback = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_ui_memory_clear_button")
        ) {
            AppVectorIcon(icon = AppIcon.DELETE, contentDescription = null, size = 16.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Borrar memoria de posición")
        }
        if (memoryClearedFeedback) {
            Text(
                text = "Memoria de posición borrada.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    SettingsSectionCard(title = "Navegación y botón Atrás") {
        Text("Transición entre secciones", style = MaterialTheme.typography.labelLarge)
        Text(
            text = "Respeta «Nivel de efectos», reducción de movimiento y «Orbes animados» en Desactivado. En terminal: ui transition fade|slide|none.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SectionTransitionMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.sectionTransitionMode == mode,
                    onClick = { settingsViewModel.setSectionTransitionMode(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("settings_section_transition_${mode.key}")
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text("Salir con atrás", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BackToExitMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.backToExitMode == mode,
                    onClick = { settingsViewModel.setBackToExitMode(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("settings_back_to_exit_${mode.key}")
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        SettingSwitchRow(
            title = "Atrás en pestañas de la Biblioteca",
            subtitle = "Al estar en otra pestaña distinta de la inicial, Atrás vuelve primero a la pestaña inicial antes de salir",
            checked = settings.backToInitialLibraryTab,
            onCheckedChange = { settingsViewModel.setBackToInitialLibraryTab(it) },
            modifier = Modifier.testTag("settings_back_library_tab_switch")
        )
    }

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
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
        }
    }

    TypographySettingsSection(
        typography = settings.typography,
        installedFonts = installedFonts,
        fontsourceCatalog = fontsourceCatalog,
        isCatalogLoading = isFontCatalogLoading,
        catalogError = fontCatalogError,
        downloadState = fontDownloadState,
        fontFeedback = fontFeedback,
        canAdvancedFonts = canAdvancedFonts,
        onDismissFeedback = { settingsViewModel.clearFontFeedback() },
        onImportLocalFonts = onImportLocalFonts,
        onToggleFavorite = { settingsViewModel.toggleFontFavorite(it) },
        onRenameFont = { id, newName -> settingsViewModel.renameFont(id, newName) },
        onDeleteFont = { settingsViewModel.deleteFont(it) },
        onApplyFontToZone = { zone, font -> settingsViewModel.applyFontToZone(zone, font) },
        onSetInternetSearchEnabled = { settingsViewModel.setFontInternetSearchEnabled(it) },
        onRefreshCatalog = { settingsViewModel.refreshFontCatalog(forceRefresh = true) },
        onLoadPreviewFile = { id, sub, w, isVar ->
            settingsViewModel.loadPreviewFontFile(id, sub, w, isVar)
        },
        onFetchFontDetail = { settingsViewModel.fetchInternetFontDetail(it) },
        onDownloadFont = { fontId, familyName, weights, includeItalic, subset ->
            settingsViewModel.downloadInternetFont(fontId, familyName, weights, includeItalic, subset)
        },
        onSetUseSameForAll = { settingsViewModel.setUseSameFontForAll(it) },
        onUpdateZoneStyle = { zone, transform -> settingsViewModel.updateZoneTypographyStyle(zone, transform) },
        onSetGlobalScalePercent = { settingsViewModel.setGlobalFontScalePercent(it) },
        onSetFollowSystemFontScale = { settingsViewModel.setFollowSystemFontScale(it) },
        onApplyPreset = { settingsViewModel.applyTypographyPreset(it) },
        onSaveCustomPreset = { settingsViewModel.saveCustomTypographyPreset(it) },
        onDeleteCustomPreset = { settingsViewModel.deleteCustomTypographyPreset(it) },
        onExportTypographyJson = onExportTypographyJson,
        onImportTypographyJson = onImportTypographyJson,
        onResetTypography = { settingsViewModel.resetTypography() }
    )

    IconCustomizationSection(
        iconSettings = settings.icons,
        activePack = activeIconPack,
        installedPacks = installedIconPacks,
        canAdvancedCustomization = canCustomIconsAdvanced,
        onSelectStyle = { settingsViewModel.setIconStyle(it) },
        onUpdateSettings = { settingsViewModel.updateIconSettings(it) },
        onActivatePack = { settingsViewModel.activateIconPack(it) },
        onDeletePack = { settingsViewModel.deleteIconPack(it) },
        onImportSvgFolder = onImportSvgFolder,
        onImportJsonPack = onImportIconJsonPack,
        onExportJsonPack = onExportIconJsonPack,
        onReset = { settingsViewModel.resetIconSettings() }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerAndAnimationsSettingsSubscreen(
    settings: UserSettings,
    canFullCustom: Boolean,
    isPlaying: Boolean,
    albumAccentColor: Color?,
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel,
    onPickCustomBackgroundPhoto: () -> Unit
) {
    val canLivePreviewBars = settings.visualizerMasterEnabled && isPlaying
    androidx.compose.runtime.DisposableEffect(canLivePreviewBars) {
        if (canLivePreviewBars) {
            playerViewModel.acquireVisualizer()
        }
        onDispose {
            if (canLivePreviewBars) {
                playerViewModel.releaseVisualizer()
            }
        }
    }
    val visualizerBars = if (canLivePreviewBars) {
        val collected by playerViewModel.visualizerBars.collectAsStateWithLifecycle()
        collected
    } else {
        EMPTY_SETTINGS_VISUALIZER_BARS
    }
    val animLevel = LocalAnimationLevel.current
    var bgHexInput by remember(settings.personalization.playerBackgroundHex) {
        mutableStateOf(settings.personalization.playerBackgroundHex)
    }

    // Vista previa en vivo del estilo de reproductor, onda y nivel de animaciones
    SettingsSectionCard(title = "Vista previa en vivo") {
        val phase = if (settings.visualizerMasterEnabled && animLevel != AnimationLevel.OFF) {
            val infinite = rememberInfiniteTransition(label = "player_anim_preview")
            val durationMs = if (animLevel == AnimationLevel.REDUCED) 2800 else 1500
            val animPhase by infinite.animateFloat(
                initialValue = 0f,
                targetValue = (Math.PI * 2.0).toFloat(),
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = durationMs, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "wave_phase"
            )
            animPhase
        } else 0.7f

        val primaryColor = MaterialTheme.colorScheme.primary
        val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
        val p = settings.personalization

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppVectorIcon(AppIcon.GRAPHIC_EQ, contentDescription = null, tint = primaryColor)
                        Text(
                            text = "${settings.playerStyle.label} • ${settings.effectsLevel.label}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = p.waveform.style.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = primaryColor
                    )
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                ) {
                    val count = p.waveform.barCount.coerceIn(18, 42)
                    val gap = 3.dp.toPx()
                    val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                    val corner = (barW * (p.waveform.roundnessPercent / 100f)) / 2f
                    val progressIdx = (count * 0.56f).toInt()
                    for (i in 0 until count) {
                        val baseAmp = 0.28f + 0.65f * abs(sin(i * 0.45f + phase))
                        val barH = (size.height * baseAmp).coerceAtLeast(4.dp.toPx())
                        val top = (size.height - barH) / 2f
                        drawRoundRect(
                            color = if (i <= progressIdx) primaryColor else mutedColor,
                            topLeft = Offset(i * (barW + gap), top),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(corner, corner)
                        )
                    }
                }
            }
        }
    }

    // Nivel de efectos y animaciones (accesible siempre)
    val effectiveFxLevel = LocalEffectsLevel.current
    SettingsSectionCard(title = "Nivel de efectos y animaciones") {
        Text(
            text = settings.effectsLevel.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EffectsLevel.entries.forEach { fx ->
                FilterChip(
                    selected = settings.effectsLevel == fx,
                    onClick = { settingsViewModel.setEffectsLevel(fx) },
                    label = { Text(fx.label) },
                    modifier = Modifier.testTag("fx_level_${fx.key}")
                )
            }
        }
        if (effectiveFxLevel != settings.effectsLevel) {
            Text(
                text = "Autoajuste por memoria RAM baja activo (${effectiveFxLevel.label}).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        SettingSwitchRow(
            title = "Vibración háptica",
            subtitle = "Respuesta táctil sutil en botones, navegación y sincronización de letras",
            checked = settings.hapticsEnabled,
            onCheckedChange = { settingsViewModel.setHapticsEnabled(it) }
        )
        val powerCtx = androidx.compose.ui.platform.LocalContext.current
        val powerSaveActive = remember(powerCtx) {
            runCatching {
                (powerCtx.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager)?.isPowerSaveMode == true
            }.getOrDefault(false)
        }
        SettingSwitchRow(
            title = "Visualizador de audio",
            subtitle = "Interruptor general para barras, ondas y cálculo FFT en tiempo real",
            checked = settings.visualizerMasterEnabled,
            onCheckedChange = { settingsViewModel.setVisualizerMasterEnabled(it) },
            modifier = Modifier.testTag("settings_visualizer_master_switch")
        )
        if (settings.visualizerMasterEnabled) {
            Text(
                text = "Calidad del visualizador",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.example.model.VisualizerQuality.entries.forEach { q ->
                    FilterChip(
                        selected = settings.visualizerQuality == q,
                        onClick = { settingsViewModel.setVisualizerQuality(q) },
                        label = { Text(q.label) },
                        modifier = Modifier.testTag("visualizer_quality_${q.key}")
                    )
                }
            }
            if (powerSaveActive || effectiveFxLevel == EffectsLevel.OFF || effectiveFxLevel == EffectsLevel.MIN) {
                val reason = if (powerSaveActive) {
                    "ahorro de batería activo"
                } else {
                    "efectos en ${effectiveFxLevel.label}"
                }
                Text(
                    text = "En pausa automática ($reason) para ahorrar energía.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }

    if (canFullCustom) {
        SettingsSectionCard(title = "Estilo del Reproductor y Fondo") {
            val p = settings.personalization
            Text("Estilo del reproductor", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerStyle.entries.forEach { style ->
                    FilterChip(
                        selected = settings.playerStyle == style,
                        onClick = { settingsViewModel.setPlayerStyle(style) },
                        label = { Text(style.label) }
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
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
                        onClick = onPickCustomBackgroundPhoto,
                        modifier = Modifier.weight(1f)
                    ) {
                        AppVectorIcon(AppIcon.IMAGE, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (p.playerBackgroundImagePath.isBlank()) "Elegir foto" else "Cambiar foto")
                    }
                    if (p.playerBackgroundImagePath.isNotBlank()) {
                        OutlinedButton(onClick = { settingsViewModel.clearCustomBackgroundImage() }) {
                            AppVectorIcon(AppIcon.DELETE, contentDescription = "Quitar foto", size = 18.dp)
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
        }

        SettingsSectionCard(title = "Forma de Onda, CAVA y Gestos") {
            val p = settings.personalization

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
                isPlaying = canLivePreviewBars,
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
                            AppVectorIcon(AppIcon.ARROW_UP, contentDescription = "Subir pestaña", size = 18.dp)
                        }
                    }
                    if (visible && idx < currentTabs.lastIndex) {
                        IconButton(onClick = {
                            val mutable = currentTabs.toMutableList()
                            mutable.removeAt(idx)
                            mutable.add(idx + 1, tab)
                            settingsViewModel.setVisibleTabs(mutable)
                        }) {
                            AppVectorIcon(AppIcon.ARROW_DOWN, contentDescription = "Bajar pestaña", size = 18.dp)
                        }
                    }
                    IconButton(onClick = {
                        if (visible && currentTabs.size > 1) {
                            settingsViewModel.setVisibleTabs(currentTabs.filter { it != tab })
                        } else if (!visible) {
                            settingsViewModel.setVisibleTabs(currentTabs + tab)
                        }
                    }) {
                        AppVectorIcon(
                            icon = if (visible) AppIcon.VISIBILITY else AppIcon.VISIBILITY_OFF,
                            contentDescription = "Mostrar/Ocultar"
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LyricsSettingsSubscreen(
    settings: UserSettings,
    currentSong: Song?,
    albumAccentColor: Color?,
    settingsViewModel: SettingsViewModel,
    savedLyricsCount: Int = 0,
    pendingJobsCount: Int = 0,
    bulkProgress: BulkLyricsProgress = BulkLyricsProgress(),
    activeOutputDeviceType: com.example.model.AudioOutputDeviceType = com.example.model.AudioOutputDeviceType.SPEAKER,
    onOpenSavedLyricsManager: () -> Unit = {},
    onOpenLyricsProviders: (() -> Unit)? = null,
    onImportBatchLyrics: (() -> Unit)? = null
) {
    SettingsSectionCard(title = "Letras Sincronizadas (.lrc, .ttml, RichSync)") {
        LyricsCustomizationContent(
            settings = settings,
            settingsViewModel = settingsViewModel,
            currentSong = currentSong,
            albumAccentColor = albumAccentColor,
            showPreview = true,
            savedLyricsCount = savedLyricsCount,
            pendingJobsCount = pendingJobsCount,
            bulkProgress = bulkProgress,
            activeOutputDeviceType = activeOutputDeviceType,
            onOpenSavedLyricsManager = onOpenSavedLyricsManager,
            onOpenLyricsProviders = onOpenLyricsProviders,
            onImportBatchLyrics = onImportBatchLyrics
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsProvidersSubscreen(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val providers by settingsViewModel.lyricsProvidersUiState.collectAsStateWithLifecycle()
    val scrollState = rememberRestorableScrollState("settings/lyrics-providers")
    val hazeState = rememberHazeState()
    val glassPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val isScrolled = scrollState.value > 8
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState, zIndex = 0f)
                .verticalScroll(scrollState)
                .padding(top = topBarHeightDp + 8.dp, start = 16.dp, end = 16.dp, bottom = 120.dp)
        ) {
            LyricsProvidersContent(
                providers = providers,
                onlineSearchEnabled = settings.onlineLyricsSearchEnabled,
                onToggleOnlineSearch = { settingsViewModel.setOnlineLyricsSearchEnabled(it) },
                onToggleProviderEnabled = { id, enabled -> settingsViewModel.setLyricsProviderEnabled(id, enabled) },
                onMovePriority = { id, delta -> settingsViewModel.moveLyricsProviderPriority(id, delta) }
            )
        }

        val topBarGlassActive = isScrolled && glassPolicy.isGlassVisualEnabled
        TopAppBar(
            title = {
                Text(
                    text = "Proveedores de letras",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("lyrics_providers_back_button")
                ) {
                    AppVectorIcon(
                        icon = AppIcon.ARROW_BACK,
                        contentDescription = "Volver a Letras y fuentes"
                    )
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
                    hazeState = hazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = isScrolled,
                    tintColor = MaterialTheme.colorScheme.surfaceContainer,
                    fallbackColor = MaterialTheme.colorScheme.surface,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.72f
                    )
                )
        )
    }
}

private val EMPTY_SETTINGS_VISUALIZER_BARS = FloatArray(0)

