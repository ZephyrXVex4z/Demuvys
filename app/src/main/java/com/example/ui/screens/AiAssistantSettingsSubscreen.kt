// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AI_CONSENT_DISCLOSURE
import com.example.model.AI_GEMINI_FREE_TIER_NOTICE
import com.example.model.AI_PRIVACY_WHAT_IS_NEVER_SENT
import com.example.model.AI_PRIVACY_WHAT_IS_SENT
import com.example.model.AiCatalogDetailMode
import com.example.model.AiChatStyle
import com.example.model.AiPricingConfig
import com.example.model.AiProcessDisplayMode
import com.example.model.AiProviderType
import com.example.model.AiTokenDisplayMode
import com.example.model.AiTypingSpeed
import com.example.model.AppIcon
import com.example.model.UserSettings
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.OrbStatus
import com.example.ui.icons.AppVectorIcon
import com.example.ui.viewmodel.SettingsViewModel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Subsección de Ajustes → Servicios para el Asistente IA conversacional (BETA • BYOK).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiAssistantSettingsSubscreen(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel,
    onOpenChatAppearance: () -> Unit = {}
) {
    val context = LocalContext.current
    val ai = settings.aiAssistant

    val credStatus by settingsViewModel.aiCredentialStatus.collectAsStateWithLifecycle()
    val catalogStatus by settingsViewModel.aiCatalogStatus.collectAsStateWithLifecycle()
    val usageStats by settingsViewModel.aiUsageStats.collectAsStateWithLifecycle()
    val isTesting by settingsViewModel.aiIsTestingConnection.collectAsStateWithLifecycle()
    val testResult by settingsViewModel.aiLastTestResult.collectAsStateWithLifecycle()
    val aiFeedback by settingsViewModel.aiFeedback.collectAsStateWithLifecycle()
    val promptPreview by settingsViewModel.aiPromptPreview.collectAsStateWithLifecycle()

    var apiKeyInput by rememberSaveable { mutableStateOf("") }
    var assistantNameInput by rememberSaveable(ai.assistantName) { mutableStateOf(ai.assistantName) }
    var modelInput by rememberSaveable(ai.providerType) { mutableStateOf(ai.activeModel()) }
    var customUrlInput by rememberSaveable(ai.customBaseUrl) { mutableStateOf(ai.customBaseUrl) }
    var extraJsonInput by rememberSaveable(ai.extraRequestJson) { mutableStateOf(ai.extraRequestJson) }

    val activePricing = ai.activePricing()
    var cachedPriceInput by rememberSaveable(ai.providerType, activePricing.inputCachedUsdPer1M) {
        mutableStateOf(activePricing.inputCachedUsdPer1M.toString())
    }
    var uncachedPriceInput by rememberSaveable(ai.providerType, activePricing.inputUncachedUsdPer1M) {
        mutableStateOf(activePricing.inputUncachedUsdPer1M.toString())
    }
    var outputPriceInput by rememberSaveable(ai.providerType, activePricing.outputUsdPer1M) {
        mutableStateOf(activePricing.outputUsdPer1M.toString())
    }

    val exportCatalogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri?.let { settingsViewModel.exportAiCatalogToUri(it) }
    }

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            AppVectorIcon(AppIcon.ASSISTANT, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Asistente IA (BETA • Tu propia clave API)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = AI_CONSENT_DISCLOSURE,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("ai_settings_consent_notice")
                )
            }
        }
    }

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

    SettingsSectionCard(title = "Activación y privacidad") {
        SettingSwitchRow(
            title = "Activar Asistente IA",
            subtitle = "Muestra e inicializa el asistente conversacional en la app.",
            checked = ai.enabled,
            modifier = Modifier.testTag("ai_enabled_switch"),
            onCheckedChange = { enabled ->
                settingsViewModel.updateAiAssistantSettings {
                    it.copy(
                        enabled = enabled,
                        networkEnabled = if (enabled) it.networkEnabled else false
                    )
                }
            }
        )
        SettingSwitchRow(
            title = "Permitir consultas de red",
            subtitle = "Compuerta explícita de red. Solo conecta con el endpoint HTTPS de tu proveedor.",
            checked = ai.networkEnabled,
            modifier = Modifier.testTag("ai_network_switch"),
            onCheckedChange = { net ->
                settingsViewModel.updateAiAssistantSettings { it.copy(networkEnabled = net) }
            }
        )
        SettingSwitchRow(
            title = "Consentimiento aceptado",
            subtitle = "Confirma el envío de tu biblioteca sin rutas hacia tu proveedor.",
            checked = ai.consentAccepted,
            modifier = Modifier.testTag("ai_consent_switch"),
            onCheckedChange = { accepted ->
                settingsViewModel.updateAiAssistantSettings { it.copy(consentAccepted = accepted) }
            }
        )
        SettingSwitchRow(
            title = "Compartir estadísticas de escucha",
            subtitle = "Incluye tus top artistas, álbumes y recientes al consultar (opcional).",
            checked = ai.shareListeningStats,
            modifier = Modifier.testTag("ai_stats_switch"),
            onCheckedChange = { share ->
                settingsViewModel.updateAiAssistantSettings { it.copy(shareListeningStats = share) }
            }
        )
        SettingSwitchRow(
            title = "Mostrar orbe animado (ThinkingOrb)",
            subtitle = "Indicador visual durante conexión, búsqueda y reposo.",
            checked = ai.orbEnabled,
            modifier = Modifier.testTag("ai_orb_switch"),
            onCheckedChange = { orb ->
                settingsViewModel.updateAiAssistantSettings { it.copy(orbEnabled = orb) }
            }
        )
        Text(
            text = "$AI_PRIVACY_WHAT_IS_SENT\n\n$AI_PRIVACY_WHAT_IS_NEVER_SENT",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = { settingsViewModel.loadAiPromptPreview() },
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_inspect_prompt_button")
            ) {
                Text("Ver exactamente lo que se enviará")
            }
            OutlinedButton(
                onClick = { settingsViewModel.clearAiChatHistory() },
                modifier = Modifier.testTag("ai_clear_history_button")
            ) {
                Text("Borrar historial")
            }
        }
    }

    SettingsSectionCard(title = "Conversación, estilo y apariencia del chat") {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenChatAppearance)
                .testTag("ai_open_chat_appearance_card")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
            ) {
                AppVectorIcon(
                    icon = AppIcon.PALETTE,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Apariencia del chat",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Preset: ${ai.appearance.activePresetName} • Estilo: ${ai.chatStyle.label} • Colores independientes",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AppVectorIcon(
                    icon = AppIcon.CHEVRON_RIGHT,
                    contentDescription = "Abrir Apariencia del chat"
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = assistantNameInput,
                onValueChange = { assistantNameInput = it.take(32) },
                label = { Text("Nombre del asistente") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_assistant_name_input")
            )
            OutlinedButton(
                onClick = {
                    val clean = assistantNameInput.trim().ifBlank { "Asistente" }
                    assistantNameInput = clean
                    settingsViewModel.updateAiAssistantSettings { it.copy(assistantName = clean) }
                },
                modifier = Modifier.testTag("ai_save_name_button")
            ) {
                Text("Aplicar")
            }
        }

        Text(
            text = "Estilo del chat",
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
                    modifier = Modifier.testTag("ai_settings_style_${style.key}")
                )
            }
        }

        Text(
            text = "Mostrar procesos debajo del mensaje",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AiProcessDisplayMode.entries.forEach { mode ->
                FilterChip(
                    selected = ai.processDisplayMode == mode,
                    onClick = {
                        settingsViewModel.updateAiAssistantSettings { it.copy(processDisplayMode = mode) }
                    },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("ai_settings_steps_${mode.key}")
                )
            }
        }

        Text(
            text = "Mostrar consumo en cada mensaje",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AiTokenDisplayMode.entries.forEach { mode ->
                FilterChip(
                    selected = ai.tokenDisplayMode == mode,
                    onClick = {
                        settingsViewModel.updateAiAssistantSettings { it.copy(tokenDisplayMode = mode) }
                    },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("ai_settings_tokens_${mode.key}")
                )
            }
        }

        Text(
            text = "Velocidad de escritura",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AiTypingSpeed.entries.forEach { speed ->
                FilterChip(
                    selected = ai.typingSpeed == speed,
                    onClick = {
                        settingsViewModel.updateAiAssistantSettings { it.copy(typingSpeed = speed) }
                    },
                    label = { Text(speed.label) },
                    modifier = Modifier.testTag("ai_settings_typing_${speed.key}")
                )
            }
        }

        SettingSwitchRow(
            title = "Respuesta en vivo (streaming BETA)",
            subtitle = "Muestra palabras conforme llegan; si el proveedor falla vuelve al modo normal sin mostrar JSON.",
            checked = ai.streamingEnabled,
            modifier = Modifier.testTag("ai_streaming_switch"),
            onCheckedChange = { enabled ->
                settingsViewModel.updateAiAssistantSettings { it.copy(streamingEnabled = enabled) }
            }
        )
    }

    SettingsSectionCard(title = "Proveedor, modelo y clave API (BYOK)") {
        Text(
            text = "Proveedor de IA",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            AiProviderType.entries.forEach { provider ->
                FilterChip(
                    selected = ai.providerType == provider,
                    onClick = {
                        settingsViewModel.updateAiAssistantSettings { it.copy(providerType = provider) }
                        modelInput = when (provider) {
                            AiProviderType.DEEPSEEK -> ai.deepSeekModel
                            AiProviderType.GEMINI -> ai.geminiModel
                            AiProviderType.CUSTOM -> ai.customModel
                        }
                    },
                    label = { Text(provider.displayName) },
                    modifier = Modifier.testTag("ai_provider_${provider.key}")
                )
            }
        }

        if (ai.providerType == AiProviderType.GEMINI) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = AI_GEMINI_FREE_TIER_NOTICE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier
                        .padding(10.dp)
                        .testTag("ai_gemini_free_notice")
                )
            }
        }

        if (ai.providerType.keyHelpUrl.isNotBlank()) {
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ai.providerType.keyHelpUrl)))
                    }
                },
                modifier = Modifier.testTag("ai_get_key_button")
            ) {
                Text("Conseguir mi clave (${ai.providerType.hostHint})")
            }
        }

        if (ai.providerType == AiProviderType.CUSTOM) {
            OutlinedTextField(
                value = customUrlInput,
                onValueChange = { customUrlInput = it },
                label = { Text("Endpoint HTTPS compatible OpenAI") },
                placeholder = { Text("https://api.ejemplo.com/v1/chat/completions") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_custom_url_input")
            )
        }

        OutlinedTextField(
            value = modelInput,
            onValueChange = { modelInput = it },
            label = { Text("Modelo (${ai.providerType.defaultModel.ifBlank { "id" }})") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_model_input")
        )

        OutlinedTextField(
            value = extraJsonInput,
            onValueChange = { extraJsonInput = it },
            label = { Text("Parámetros JSON extra opcionales (ej. {\"temperature\":0.3})") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_extra_json_input")
        )

        Button(
            onClick = {
                settingsViewModel.updateAiAssistantSettings { current ->
                    val updated = when (current.providerType) {
                        AiProviderType.DEEPSEEK -> current.copy(deepSeekModel = modelInput)
                        AiProviderType.GEMINI -> current.copy(geminiModel = modelInput)
                        AiProviderType.CUSTOM -> current.copy(
                            customBaseUrl = customUrlInput,
                            customModel = modelInput
                        )
                    }
                    updated.copy(extraRequestJson = extraJsonInput)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_save_provider_config_button")
        ) {
            Text("Guardar configuración de proveedor")
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        Text(
            text = "Estado de clave: ${credStatus.maskedLabel} • Cifrado: ${credStatus.encryptionMethod}",
            style = MaterialTheme.typography.bodySmall,
            color = if (credStatus.hasApiKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("ai_key_status_text")
        )

        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            label = { Text("Tu API Key (no se muestra ni se respalda)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_key_input")
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = {
                    if (settingsViewModel.saveAiApiKey(apiKeyInput)) {
                        apiKeyInput = ""
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_save_key_button")
            ) {
                Text("Guardar clave")
            }
            OutlinedButton(
                onClick = { settingsViewModel.clearAiApiKey() },
                enabled = credStatus.hasApiKey,
                modifier = Modifier.testTag("ai_clear_key_button")
            ) {
                Text("Borrar clave")
            }
        }

        Button(
            onClick = { settingsViewModel.testAiConnection() },
            enabled = !isTesting && credStatus.hasApiKey,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_test_connection_button")
        ) {
            Text("Probar conexión")
        }
        if (isTesting) {
            OrbStatus(
                state = OrbState.CONNECTING,
                label = "Conectando…",
                orbSize = 26.dp,
                active = true,
                timeoutMs = 30_000L,
                onTimeout = { settingsViewModel.onAiTestConnectionTimeout() },
                modifier = Modifier.testTag("ai_test_connection_orb")
            )
        }

        testResult?.let { res ->
            Text(
                text = res.message + if (res.httpCode > 0) " (HTTP ${res.httpCode})" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (res.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("ai_test_result_text")
            )
            if (!res.success && !isTesting && credStatus.hasApiKey) {
                OutlinedButton(
                    onClick = { settingsViewModel.testAiConnection() },
                    modifier = Modifier.testTag("ai_test_connection_retry_button")
                ) {
                    Text("Reintentar")
                }
            }
        }
    }

    SettingsSectionCard(title = "Catálogo local y detalle de contexto") {
        Text(
            text = if (catalogStatus.ready) {
                "Índice listo: ${catalogStatus.counts.songs} canciones • ${catalogStatus.counts.albums} álbumes • ${catalogStatus.counts.artists} artistas (${catalogStatus.fileSizeBytes} bytes)"
            } else if (catalogStatus.building) {
                "Construyendo catálogo local (${catalogStatus.processedSongs}/${catalogStatus.totalSongs})..."
            } else {
                "Catálogo aún no construido. Se genera sin rutas ni nombres de archivo."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = { settingsViewModel.rebuildAiCatalogNow() },
                enabled = !catalogStatus.building,
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_rebuild_catalog_button")
            ) {
                Text("Reconstruir")
            }
            OutlinedButton(
                onClick = { exportCatalogLauncher.launch("muzicbit_ai_catalog.json") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_export_catalog_button")
            ) {
                Text("Exportar JSON")
            }
        }

        Text(
            text = "Nivel de detalle enviado al proveedor",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AiCatalogDetailMode.entries.forEach { mode ->
                FilterChip(
                    selected = ai.catalogDetailMode == mode,
                    onClick = { settingsViewModel.updateAiAssistantSettings { it.copy(catalogDetailMode = mode) } },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("ai_detail_mode_${mode.key}")
                )
            }
        }
        Text(
            text = ai.catalogDetailMode.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            text = "Tope de tokens por contexto: ${ai.maxContextTokensEstimate}",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
        Slider(
            value = ai.maxContextTokensEstimate.toFloat(),
            onValueChange = { value ->
                settingsViewModel.updateAiAssistantSettings {
                    it.copy(maxContextTokensEstimate = ((value / 1000f).roundToInt() * 1000).coerceIn(2000, 64_000))
                }
            },
            valueRange = 2000f..64_000f
        )

        Text(
            text = "Tope de tokens de salida (max_tokens): ${ai.maxResponseTokens}",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
        Slider(
            value = ai.maxResponseTokens.toFloat(),
            onValueChange = { value ->
                settingsViewModel.updateAiAssistantSettings {
                    it.copy(maxResponseTokens = ((value / 100f).roundToInt() * 100).coerceIn(200, 4000))
                }
            },
            valueRange = 200f..4000f
        )
    }

    SettingsSectionCard(title = "Control de consumo, límites y tarifas") {
        val monthUsd = String.format(Locale.US, "%.4f", usageStats.monthlyEstimatedUsd)
        val budgetUsd = String.format(Locale.US, "%.2f", ai.monthlyBudgetUsd)
        Text(
            text = "Hoy: ${usageStats.dailyMessages} / ${ai.dailyMessageLimit} mensajes • Mes: ${usageStats.monthlyMessages} mensajes • Gasto estimado: ~\$$monthUsd / \$$budgetUsd USD",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.testTag("ai_usage_summary_text")
        )
        Text(
            text = "Límite diario de mensajes: ${ai.dailyMessageLimit}",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = ai.dailyMessageLimit.toFloat(),
            onValueChange = { v ->
                settingsViewModel.updateAiAssistantSettings {
                    it.copy(dailyMessageLimit = v.roundToInt().coerceIn(5, 250))
                }
            },
            valueRange = 5f..250f
        )

        Text(
            text = "Tope mensual estimado (USD): \$${String.format(Locale.US, "%.2f", ai.monthlyBudgetUsd)}",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = ai.monthlyBudgetUsd.toFloat(),
            onValueChange = { v ->
                settingsViewModel.updateAiAssistantSettings {
                    it.copy(monthlyBudgetUsd = (v * 2.0).roundToInt() / 2.0)
                }
            },
            valueRange = 0f..50f
        )

        Text(
            text = "Tarifa editable por 1M tokens (${ai.providerType.displayName}, USD)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = uncachedPriceInput,
                onValueChange = { uncachedPriceInput = it },
                label = { Text("In base") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = cachedPriceInput,
                onValueChange = { cachedPriceInput = it },
                label = { Text("In caché") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = outputPriceInput,
                onValueChange = { outputPriceInput = it },
                label = { Text("Salida") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedButton(
            onClick = {
                val cfg = AiPricingConfig(
                    inputCachedUsdPer1M = cachedPriceInput.toDoubleOrNull() ?: activePricing.inputCachedUsdPer1M,
                    inputUncachedUsdPer1M = uncachedPriceInput.toDoubleOrNull() ?: activePricing.inputUncachedUsdPer1M,
                    outputUsdPer1M = outputPriceInput.toDoubleOrNull() ?: activePricing.outputUsdPer1M
                ).sanitized()
                settingsViewModel.updateAiPricing(cfg)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Guardar tarifas estimadas")
        }
    }

    promptPreview?.let { rawPayload ->
        AlertDialog(
            onDismissRequest = { settingsViewModel.dismissAiPromptPreview() },
            title = { Text("Carga exacta que se enviaría") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = rawPayload,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("ai_prompt_preview_dialog_text")
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { settingsViewModel.dismissAiPromptPreview() }) {
                    Text("Cerrar")
                }
            }
        )
    }
}
