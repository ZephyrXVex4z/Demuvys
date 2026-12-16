// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AiChatMarkdown
import com.example.model.AiChatAppearance
import com.example.model.AiChatAppearancePreset
import com.example.model.AiChatBackgroundType
import com.example.model.AiChatDensity
import com.example.model.AiChatStyle
import com.example.model.AiChatThemePalette
import com.example.model.AiOrbTintMode
import com.example.model.AppIcon
import com.example.model.AppThemeMode
import com.example.model.BuiltInAiChatPresets
import com.example.model.BuiltInFontCatalog
import com.example.model.FontZone
import com.example.model.UserSettings
import com.example.ui.components.rememberRestorableScrollState
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.theme.AiChatColorUtils
import com.example.ui.theme.LocalAiChatColors
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.LocalFontResolver
import com.example.ui.theme.LocalTypographyConfig
import com.example.ui.viewmodel.SettingsViewModel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pantalla dedicada de "Apariencia del chat" (independiente del tema general de MuZicBit).
 * Permite editar paletas Claro/Oscuro por separado, elegir presets, probar contraste WCAG,
 * ajustar forma/tipografía/densidad del chat y exportar/importar temas JSON.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiChatAppearanceScreen(
    settings: UserSettings,
    currentSongUri: String?,
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ai = settings.aiAssistant
    val appearance = ai.appearance
    val systemIsDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var editingDarkPalette by rememberSaveable { mutableStateOf(systemIsDark) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var showFontPickerDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }

    val aiFeedback by settingsViewModel.aiFeedback.collectAsStateWithLifecycle()
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    val exportThemeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri?.let { settingsViewModel.exportAiChatAppearanceToUri(it) }
    }
    val importThemeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { settingsViewModel.importAiChatAppearanceFromUri(it) }
    }

    val colorScheme = MaterialTheme.colorScheme
    val previewColors = remember(appearance, colorScheme, editingDarkPalette, settings.themeMode) {
        AiChatColorUtils.resolveAiChatColors(
            appearance = appearance,
            appColorScheme = colorScheme,
            isDark = editingDarkPalette,
            isAmoled = settings.themeMode == AppThemeMode.AMOLED && editingDarkPalette
        )
    }

    val editingPalette = appearance.paletteFor(editingDarkPalette)

    val updateActivePalette: ((AiChatThemePalette) -> AiChatThemePalette) -> Unit = { transform ->
        settingsViewModel.updateAiAssistantSettings { current ->
            current.copy(appearance = current.appearance.withPalette(editingDarkPalette, transform))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("ai_chat_appearance_screen")
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "Apariencia del chat",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("ai_chat_appearance_back_button")
                ) {
                    AppVectorIcon(AppIcon.ARROW_BACK, contentDescription = "Volver")
                }
            },
            actions = {
                TextButton(
                    onClick = {
                        settingsViewModel.updateAiAssistantSettings {
                            it.copy(
                                chatStyle = AiChatStyle.MODERN,
                                appearance = AiChatAppearance(customPresets = it.appearance.customPresets)
                            )
                        }
                    },
                    modifier = Modifier.testTag("ai_chat_appearance_reset_button")
                ) {
                    Text("Restablecer")
                }
            },
            windowInsets = WindowInsets(0)
        )

        val scrollState = rememberRestorableScrollState("settings/ai-chat-appearance")
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = bottomOverlayPadding + 20.dp)
        ) {
            aiFeedback?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { settingsViewModel.clearAiFeedback() }) {
                            Text("OK")
                        }
                    }
                }
            }

            // Vista previa en vivo del chat
            SettingsSectionCard(title = "Vista previa en vivo") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Editando paleta:",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = !editingDarkPalette,
                            onClick = { editingDarkPalette = false },
                            label = { Text("Claro") }
                        )
                        FilterChip(
                            selected = editingDarkPalette,
                            onClick = { editingDarkPalette = true },
                            label = { Text("Oscuro") }
                        )
                    }
                }

                CompositionLocalProvider(LocalAiChatColors provides previewColors) {
                    AiChatSamplePreviewCard(
                        assistantName = ai.assistantName,
                        chatStyle = ai.chatStyle,
                        appearance = appearance,
                        orbEnabled = ai.orbEnabled,
                        currentSongUri = currentSongUri
                    )
                }

                if (previewColors.hasLowContrastWarning) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_chat_contrast_warning")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            AppVectorIcon(
                                icon = AppIcon.WARNING,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Contraste bajo (WCAG AA requiere ≥ 4.5:1)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Usuario: %.1f:1 • IA: %.1f:1",
                                        previewColors.userTextContrastRatio,
                                        previewColors.aiTextContrastRatio
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            TextButton(
                                onClick = {
                                    updateActivePalette { pal ->
                                        val userBg = AiChatColorUtils.parseHexColor(pal.userBubbleHex, Color.Blue)
                                        val aiBg = when (pal.backgroundType) {
                                            AiChatBackgroundType.GRADIENT -> AiChatColorUtils.blend(
                                                AiChatColorUtils.parseHexColor(pal.bgGradientStartHex, Color.Black),
                                                AiChatColorUtils.parseHexColor(pal.bgGradientEndHex, Color.Black),
                                                0.5f
                                            )
                                            else -> AiChatColorUtils.parseHexColor(pal.bgHex, Color.Black)
                                        }
                                        pal.copy(
                                            userTextHex = AiChatColorUtils.colorToHex(AiChatColorUtils.idealOnColor(userBg)),
                                            aiTextHex = AiChatColorUtils.colorToHex(AiChatColorUtils.idealOnColor(aiBg))
                                        )
                                    }
                                }
                            ) {
                                Text("Corregir", color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }
            }

            // Modo general y estilo de conversación
            SettingsSectionCard(title = "Estilo del chat y tema") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Seguir tema de la app",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Usa colores propios del chat cuando está desactivado.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = appearance.followAppTheme,
                        onCheckedChange = { follow ->
                            settingsViewModel.updateAiAssistantSettings { cur ->
                                cur.copy(
                                    appearance = cur.appearance.copy(
                                        followAppTheme = follow,
                                        activePresetName = if (follow) "Seguir tema" else cur.appearance.activePresetName
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("ai_chat_follow_theme_switch")
                    )
                }

                HorizontalDivider()

                Text(
                    text = "Estilo de mensajes",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiChatStyle.entries.forEach { style ->
                        FilterChip(
                            selected = ai.chatStyle == style,
                            onClick = {
                                settingsViewModel.updateAiAssistantSettings { it.copy(chatStyle = style) }
                            },
                            label = { Text(style.label) },
                            modifier = Modifier.testTag("ai_chat_style_${style.key}")
                        )
                    }
                }

                Text(
                    text = "Fondo del chat",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiChatBackgroundType.entries.forEach { bgType ->
                        FilterChip(
                            selected = !appearance.followAppTheme && editingPalette.backgroundType == bgType,
                            onClick = {
                                updateActivePalette { it.copy(backgroundType = bgType) }
                            },
                            label = { Text(bgType.label) }
                        )
                    }
                }
            }

            // Presets integrados + personalizados + importar/exportar JSON
            SettingsSectionCard(title = "Presets del chat") {
                Text(
                    text = "Integrados",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BuiltInAiChatPresets.all.forEach { preset ->
                        FilterChip(
                            selected = appearance.activePresetName.equals(preset.name, ignoreCase = true),
                            onClick = {
                                settingsViewModel.updateAiAssistantSettings { cur ->
                                    cur.copy(appearance = BuiltInAiChatPresets.applyPreset(cur.appearance, preset))
                                }
                            },
                            label = { Text(preset.name) },
                            modifier = Modifier.testTag("ai_chat_preset_${preset.name}")
                        )
                    }
                }

                if (appearance.customPresets.isNotEmpty()) {
                    Text(
                        text = "Tus presets guardados",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        appearance.customPresets.forEach { custom ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FilterChip(
                                    selected = appearance.activePresetName.equals(custom.name, ignoreCase = true),
                                    onClick = {
                                        settingsViewModel.updateAiAssistantSettings { cur ->
                                            cur.copy(appearance = BuiltInAiChatPresets.applyPreset(cur.appearance, custom))
                                        }
                                    },
                                    label = { Text(custom.name) },
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        settingsViewModel.updateAiAssistantSettings { cur ->
                                            cur.copy(
                                                appearance = cur.appearance.copy(
                                                    customPresets = cur.appearance.customPresets.filterNot {
                                                        it.name.equals(custom.name, ignoreCase = true)
                                                    }
                                                )
                                            )
                                        }
                                    }
                                ) {
                                    AppVectorIcon(AppIcon.DELETE, contentDescription = "Eliminar preset ${custom.name}")
                                }
                            }
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            newPresetName = ""
                            showSavePresetDialog = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Guardar preset")
                    }
                    OutlinedButton(
                        onClick = { exportThemeLauncher.launch("muzicbit_chat_theme.json") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Exportar JSON")
                    }
                }
                OutlinedButton(
                    onClick = { importThemeLauncher.launch(arrayOf("application/json", "text/plain")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Importar tema JSON")
                }
            }

            // Colores individuales editables (HEX + muestras)
            SettingsSectionCard(
                title = if (editingDarkPalette) "Colores (paleta oscura)" else "Colores (paleta clara)"
            ) {
                if (editingPalette.backgroundType == AiChatBackgroundType.GRADIENT) {
                    ChatColorHexFieldRow(
                        label = "Degradado inicio",
                        hex = editingPalette.bgGradientStartHex,
                        onHexChange = { hex -> updateActivePalette { it.copy(bgGradientStartHex = hex) } }
                    )
                    ChatColorHexFieldRow(
                        label = "Degradado fin",
                        hex = editingPalette.bgGradientEndHex,
                        onHexChange = { hex -> updateActivePalette { it.copy(bgGradientEndHex = hex) } }
                    )
                } else {
                    ChatColorHexFieldRow(
                        label = "Fondo del chat",
                        hex = editingPalette.bgHex,
                        onHexChange = { hex -> updateActivePalette { it.copy(bgHex = hex, backgroundType = AiChatBackgroundType.SOLID) } }
                    )
                }
                ChatColorHexFieldRow(
                    label = "Burbuja del usuario",
                    hex = editingPalette.userBubbleHex,
                    onHexChange = { hex -> updateActivePalette { it.copy(userBubbleHex = hex) } }
                )
                ChatColorHexFieldRow(
                    label = "Texto del usuario",
                    hex = editingPalette.userTextHex,
                    onHexChange = { hex -> updateActivePalette { it.copy(userTextHex = hex) } }
                )
                ChatColorHexFieldRow(
                    label = "Texto de la IA",
                    hex = editingPalette.aiTextHex,
                    onHexChange = { hex -> updateActivePalette { it.copy(aiTextHex = hex) } }
                )
                ChatColorHexFieldRow(
                    label = "Acento (botones y enlaces)",
                    hex = editingPalette.accentHex,
                    onHexChange = { hex -> updateActivePalette { it.copy(accentHex = hex) } }
                )
                ChatColorHexFieldRow(
                    label = "Tarjetas de acción",
                    hex = editingPalette.actionCardHex,
                    onHexChange = { hex -> updateActivePalette { it.copy(actionCardHex = hex) } }
                )
                ChatColorHexFieldRow(
                    label = "Barra superior e inferior",
                    hex = editingPalette.barsHex,
                    onHexChange = { hex -> updateActivePalette { it.copy(barsHex = hex) } }
                )
                ChatColorHexFieldRow(
                    label = "Caja de texto",
                    hex = editingPalette.inputHex,
                    onHexChange = { hex -> updateActivePalette { it.copy(inputHex = hex) } }
                )

                HorizontalDivider()
                Text(
                    text = "Color del ThinkingOrb en el chat",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiOrbTintMode.entries.forEach { mode ->
                        FilterChip(
                            selected = appearance.orbTintMode == mode,
                            onClick = {
                                settingsViewModel.updateAiAssistantSettings { cur ->
                                    cur.copy(appearance = cur.appearance.copy(orbTintMode = mode))
                                }
                            },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }

            // Forma, tamaño de texto, densidad y fuente
            SettingsSectionCard(title = "Forma, tipografía y densidad") {
                val activeChatFont = settings.typography.styleForZone(FontZone.AI_CHAT)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Fuente del chat (Zona Chat IA)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = activeChatFont.fontName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { showFontPickerDialog = true }) {
                        Text("Elegir fuente")
                    }
                }

                Text(
                    text = "Radio de esquina: ${appearance.cornerRadiusDp} dp",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Slider(
                    value = appearance.cornerRadiusDp.toFloat(),
                    onValueChange = { v ->
                        settingsViewModel.updateAiAssistantSettings { cur ->
                            cur.copy(appearance = cur.appearance.copy(cornerRadiusDp = v.roundToInt().coerceIn(4, 28)))
                        }
                    },
                    valueRange = 4f..28f
                )

                Text(
                    text = "Tamaño de texto del chat: ${appearance.textScalePercent}%",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Slider(
                    value = appearance.textScalePercent.toFloat(),
                    onValueChange = { v ->
                        settingsViewModel.updateAiAssistantSettings { cur ->
                            cur.copy(appearance = cur.appearance.copy(textScalePercent = v.roundToInt().coerceIn(80, 150)))
                        }
                    },
                    valueRange = 80f..150f
                )

                Text(
                    text = String.format(Locale.US, "Interlineado: %.2fx", appearance.lineHeightMultiplier),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Slider(
                    value = appearance.lineHeightMultiplier,
                    onValueChange = { v ->
                        val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(1.1f, 1.8f)
                        settingsViewModel.updateAiAssistantSettings { cur ->
                            cur.copy(appearance = cur.appearance.copy(lineHeightMultiplier = snapped))
                        }
                    },
                    valueRange = 1.1f..1.8f
                )

                Text(
                    text = "Ancho máximo de burbuja: ${(appearance.bubbleMaxWidthFraction * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Slider(
                    value = appearance.bubbleMaxWidthFraction,
                    onValueChange = { v ->
                        val clamped = ((v * 20f).roundToInt() / 20f).coerceIn(0.65f, 0.96f)
                        settingsViewModel.updateAiAssistantSettings { cur ->
                            cur.copy(appearance = cur.appearance.copy(bubbleMaxWidthFraction = clamped))
                        }
                    },
                    valueRange = 0.65f..0.96f
                )

                Text(
                    text = "Densidad del chat",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiChatDensity.entries.forEach { d ->
                        FilterChip(
                            selected = appearance.density == d,
                            onClick = {
                                settingsViewModel.updateAiAssistantSettings { cur ->
                                    cur.copy(appearance = cur.appearance.copy(density = d))
                                }
                            },
                            label = { Text(d.label) }
                        )
                    }
                }
            }
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = { Text("Guardar preset de apariencia") },
            text = {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = { newPresetName = it },
                    label = { Text("Nombre del preset") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanName = newPresetName.trim().take(28)
                        if (cleanName.isNotEmpty()) {
                            settingsViewModel.updateAiAssistantSettings { cur ->
                                val app = cur.appearance
                                val nextPreset = AiChatAppearancePreset(
                                    name = cleanName,
                                    isBuiltIn = false,
                                    followAppTheme = app.followAppTheme,
                                    lightPalette = app.lightPalette,
                                    darkPalette = app.darkPalette,
                                    orbTintMode = app.orbTintMode,
                                    cornerRadiusDp = app.cornerRadiusDp
                                )
                                val merged = (app.customPresets.filterNot {
                                    it.name.equals(cleanName, ignoreCase = true)
                                } + nextPreset).take(24)
                                cur.copy(
                                    appearance = app.copy(
                                        activePresetName = cleanName,
                                        customPresets = merged
                                    )
                                )
                            }
                            showSavePresetDialog = false
                        }
                    },
                    enabled = newPresetName.isNotBlank()
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showFontPickerDialog) {
        AlertDialog(
            onDismissRequest = { showFontPickerDialog = false },
            title = { Text("Fuente para el chat de IA") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    BuiltInFontCatalog.entries.forEach { font ->
                        val selected = settings.typography.styleForZone(FontZone.AI_CHAT).fontId == font.id
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    settingsViewModel.setUseSameFontForAll(false)
                                    settingsViewModel.applyFontToZone(FontZone.AI_CHAT, font)
                                    showFontPickerDialog = false
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(font.displayName, style = MaterialTheme.typography.bodyMedium)
                                if (selected) {
                                    AppVectorIcon(
                                        icon = AppIcon.CHECK_CIRCLE,
                                        contentDescription = "Seleccionada",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFontPickerDialog = false }) {
                    Text("Cerrar")
                }
            }
        )
    }
}

@Composable
private fun AiChatSamplePreviewCard(
    assistantName: String,
    chatStyle: AiChatStyle,
    appearance: AiChatAppearance,
    orbEnabled: Boolean,
    currentSongUri: String?
) {
    val chatColors = LocalAiChatColors.current
    val fontResolver = LocalFontResolver.current
    val typographyConfig = LocalTypographyConfig.current
    val scale = (appearance.textScalePercent / 100f).coerceIn(0.8f, 1.5f)
    val previewTextStyle = fontResolver.resolveZoneTextStyle(
        baseStyle = MaterialTheme.typography.bodySmall,
        zone = FontZone.AI_CHAT,
        settings = typographyConfig
    ).let { st ->
        val sz = if (st.fontSize.isSp) (st.fontSize.value * scale).sp else st.fontSize
        val lh = if (sz.isSp) (sz.value * appearance.lineHeightMultiplier).sp else st.lineHeight
        st.copy(fontSize = sz, lineHeight = lh)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, chatColors.divider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            AiChatBackgroundLayer(
                chatColors = chatColors,
                currentSongUri = currentSongUri,
                modifier = Modifier.matchParentSize()
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        color = chatColors.userBubble,
                        shape = RoundedCornerShape(appearance.cornerRadiusDp.dp),
                        modifier = Modifier.fillMaxWidth(appearance.bubbleMaxWidthFraction)
                    ) {
                        Text(
                            text = "Pon algo de jazz tranquilo para estudiar",
                            style = previewTextStyle,
                            color = chatColors.userText,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                val aiSampleText = AiChatMarkdown.parse(
                    raw = "Listo, reproduciendo **Kind of Blue** (`Miles Davis`).",
                    codeBackground = chatColors.actionCard,
                    codeForeground = chatColors.aiText,
                    accentColor = chatColors.accent
                )
                val aiContainer: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "$assistantName • 21:05",
                            style = MaterialTheme.typography.labelSmall,
                            color = chatColors.aiSubtext
                        )
                        Text(
                            text = aiSampleText,
                            style = previewTextStyle,
                            color = if (chatStyle == AiChatStyle.BUBBLES) chatColors.actionCardText else chatColors.aiText
                        )
                        Surface(
                            color = chatColors.actionCard,
                            shape = RoundedCornerShape((appearance.cornerRadiusDp * 0.72f).dp),
                            border = BorderStroke(1.dp, chatColors.divider)
                        ) {
                            Text(
                                text = "Reproduciendo álbum Kind of Blue",
                                style = MaterialTheme.typography.labelSmall,
                                color = chatColors.accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                if (chatStyle == AiChatStyle.BUBBLES) {
                    Surface(
                        color = chatColors.actionCard,
                        shape = RoundedCornerShape(appearance.cornerRadiusDp.dp),
                        border = BorderStroke(1.dp, chatColors.divider),
                        modifier = Modifier.fillMaxWidth(appearance.bubbleMaxWidthFraction.coerceAtLeast(0.9f))
                    ) {
                        Box(modifier = Modifier.padding(10.dp)) {
                            aiContainer()
                        }
                    }
                } else {
                    aiContainer()
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (orbEnabled) {
                        ThinkingOrb(
                            state = OrbState.COMPOSING,
                            size = 24.dp,
                            active = false,
                            tint = chatColors.orbTint
                        )
                    }
                    Text(
                        text = "Pensando…",
                        style = MaterialTheme.typography.labelMedium,
                        color = chatColors.aiText
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatColorHexFieldRow(
    label: String,
    hex: String,
    onHexChange: (String) -> Unit
) {
    var draft by remember(hex) { mutableStateOf(hex) }
    val previewColor = AiChatColorUtils.parseHexColor(draft, Color.Gray)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(previewColor)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { raw ->
                    val filtered = raw.uppercase(Locale.US).take(7)
                    draft = filtered
                    val parsed = AiChatColorUtils.parseHexColorOrNull(filtered)
                    if (parsed != null) {
                        onHexChange(AiChatColorUtils.colorToHex(parsed))
                    }
                },
                singleLine = true,
                placeholder = { Text("#RRGGBB") },
                modifier = Modifier.width(126.dp)
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            QUICK_CHAT_SWATCHES.forEach { swatchHex ->
                val swatchColor = AiChatColorUtils.parseHexColor(swatchHex, Color.Gray)
                val selected = hex.equals(swatchHex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = CircleShape
                        )
                        .clickable {
                            draft = swatchHex
                            onHexChange(swatchHex)
                        }
                )
            }
        }
    }
}

private val QUICK_CHAT_SWATCHES = listOf(
    "#121318", "#0B1021", "#1F1B16", "#F7F8FC", "#FAF6EE", "#FFFFFF",
    "#24548C", "#283593", "#0B5D69", "#6B4F35", "#38BDF8", "#00E5FF",
    "#2DD4BF", "#A855F7", "#F59E0B", "#151821", "#ECEFF4"
)
