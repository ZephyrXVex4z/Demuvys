// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.experience.FeatureStability
import com.example.model.AI_CONSENT_DISCLOSURE
import com.example.model.AI_GEMINI_FREE_TIER_NOTICE
import com.example.model.AI_PRIVACY_WHAT_IS_NEVER_SENT
import com.example.model.AI_PRIVACY_WHAT_IS_SENT
import com.example.model.AiAssistantSettings
import com.example.model.AiCatalogStatus
import com.example.model.AiChatMessage
import com.example.model.AiChatRole
import com.example.model.AiCredentialStatus
import com.example.model.AiProviderTestResult
import com.example.model.AiProviderType
import com.example.model.AppIcon
import com.example.ui.components.StabilityBadge
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.OrbStatus
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.viewmodel.AiAssistantViewModel
import java.util.Locale

/**
 * Pantalla principal del Asistente IA conversacional (BETA • Tu propia clave API).
 * Integra consentimiento explícito, asistente 3 pasos BYOK, ThinkingOrb compartido,
 * acciones locales verificadas con deshacer/detener y chat persistido localmente.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiAssistantScreen(
    viewModel: AiAssistantViewModel,
    onOpenDrawer: (() -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ai = settings.aiAssistant
    val playbackMeta by viewModel.playbackUiState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val orbLabel by viewModel.orbLabel.collectAsStateWithLifecycle()
    val credStatus by viewModel.credentialStatus.collectAsStateWithLifecycle()
    val catalogStatus by viewModel.catalogStatus.collectAsStateWithLifecycle()
    val usageStats by viewModel.usageStats.collectAsStateWithLifecycle()
    val isTestingConnection by viewModel.isTestingConnection.collectAsStateWithLifecycle()
    val lastTestResult by viewModel.lastTestResult.collectAsStateWithLifecycle()
    val promptPreview by viewModel.promptPreview.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()

    val bottomOverlayPadding = LocalBottomOverlayPadding.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var showWizardOverride by rememberSaveable { mutableStateOf(false) }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val effectiveOrbState: OrbState? = when {
        !ai.orbEnabled -> null
        orbState != null -> orbState
        catalogStatus.building -> OrbState.SOLVING
        messages.isEmpty() && !playbackMeta.isPlaying && !isBusy -> OrbState.BREATHING
        else -> null
    }
    val effectiveOrbLabel: String? = when (effectiveOrbState) {
        OrbState.SOLVING -> orbLabel ?: "Preparando resumen del catálogo…"
        OrbState.BREATHING -> "Listo para conversar"
        OrbState.RESPONDING -> orbLabel ?: "Respondiendo…"
        null -> null
        else -> orbLabel ?: effectiveOrbState.labelEs
    }
    val effectiveOrbProgress: Float? = if (effectiveOrbState == OrbState.SOLVING && catalogStatus.building) {
        catalogStatus.buildProgress
    } else {
        null
    }
    val effectiveOrbTimeoutMs: Long = when (effectiveOrbState) {
        null, OrbState.BREATHING, OrbState.RESPONDING -> 0L
        else -> 30_000L
    }

    val needsSetupWizard = !credStatus.hasApiKey || !ai.enabled || !ai.networkEnabled || showWizardOverride

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = bottomOverlayPadding)
    ) {
        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Asistente",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StabilityBadge(stability = FeatureStability.BETA)
                }
            },
            navigationIcon = {
                if (onOpenDrawer != null) {
                    IconButton(
                        onClick = onOpenDrawer,
                        modifier = Modifier.testTag("assistant_open_drawer_button")
                    ) {
                        AppVectorIcon(AppIcon.MENU, contentDescription = "Abrir menú")
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = { viewModel.loadPromptPreview(inputText) },
                    modifier = Modifier.testTag("assistant_inspect_prompt_action")
                ) {
                    AppVectorIcon(AppIcon.INFO, contentDescription = "Ver exactamente lo que se enviará")
                }
                IconButton(
                    onClick = { viewModel.clearChatHistory() },
                    enabled = messages.isNotEmpty(),
                    modifier = Modifier.testTag("assistant_clear_chat_button")
                ) {
                    AppVectorIcon(AppIcon.DELETE, contentDescription = "Borrar historial del chat")
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("assistant_settings_button")
                ) {
                    AppVectorIcon(AppIcon.SETTINGS, contentDescription = "Ajustes del Asistente IA")
                }
            },
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        )

        feedback?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.clearFeedback() }) {
                        Text("OK")
                    }
                }
            }
        }

        // Franja de estado con OrbStatus + consumo/proveedor
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            shape = MaterialTheme.shapes.medium
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (effectiveOrbState != null) {
                        OrbStatus(
                            state = effectiveOrbState,
                            label = effectiveOrbLabel,
                            progress = effectiveOrbProgress,
                            orbSize = 28.dp,
                            active = true,
                            timeoutMs = effectiveOrbTimeoutMs,
                            onTimeout = { viewModel.onQueryOrbTimeout() },
                            modifier = Modifier.testTag("assistant_thinking_orb")
                        )
                    } else {
                        Text(
                            text = "${ai.providerType.displayName} • ${ai.activeModel().ifBlank { "sin modelo" }}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val usd = String.format(Locale.US, "%.4f", usageStats.monthlyEstimatedUsd)
                    Text(
                        text = "Hoy ${usageStats.dailyMessages}/${ai.dailyMessageLimit} • Mes ~\$$usd USD • Clave ${credStatus.maskedLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (needsSetupWizard && credStatus.hasApiKey) {
                    TextButton(onClick = { showWizardOverride = false }) {
                        Text("Ocultar")
                    }
                } else if (!needsSetupWizard) {
                    TextButton(onClick = { showWizardOverride = true }) {
                        Text("Configurar")
                    }
                }
            }
        }

        if (!ai.consentAccepted) {
            AiConsentCard(
                onAccept = { viewModel.acceptConsent() },
                onInspect = { viewModel.loadPromptPreview() },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )
        } else if (needsSetupWizard) {
            AiByokSetupWizardCard(
                ai = ai,
                credStatus = credStatus,
                isTesting = isTestingConnection,
                testResult = lastTestResult,
                onSaveProviderAndModel = { p, m, url -> viewModel.updateProviderEndpointAndModel(p, m, url) },
                onSaveApiKey = { raw -> viewModel.saveApiKey(raw) },
                onClearApiKey = { viewModel.clearApiKey() },
                onTestConnection = { viewModel.testConnection() },
                onTestTimeout = { viewModel.onTestConnectionOrbTimeout() },
                onEnableAndActivate = {
                    viewModel.enableAssistantAndNetwork()
                    showWizardOverride = false
                },
                onInspectPrompt = { viewModel.loadPromptPreview() },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        } else {
            // Conversación + sugerencias rápidas
            if (messages.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Pide música de tu biblioteca, crea colas o pide recomendaciones.",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "Pon rock tranquilo de mi biblioteca",
                                "Recomiéndame un álbum de jazz que ya tenga",
                                "Crea una cola relajante con 10 temas",
                                "Activa aleatorio"
                            ).forEach { suggestion ->
                                AssistChip(
                                    onClick = { viewModel.sendMessage(suggestion) },
                                    label = { Text(suggestion, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    items(items = messages, key = { it.id }) { msg ->
                        AiChatMessageBubble(
                            msg = msg,
                            onUndo = { viewModel.undoLastAction(msg.id) },
                            onStopPlayback = { viewModel.stopPlaybackNow() },
                            onSelectDisambiguation = { candidate ->
                                viewModel.selectDisambiguation(msg.id, candidate)
                            },
                            onConfirmPlaylist = { viewModel.confirmPendingPlaylist(msg.id) },
                            onDismissPlaylist = { viewModel.dismissPendingPlaylist(msg.id) },
                            onPlayRecommendation = { rec -> viewModel.playRecommendation(rec) },
                            isBusy = isBusy,
                            onRetry = { viewModel.retryMessage(msg.id) }
                        )
                    }
                }
            }

            // Barra de entrada
            Surface(
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            placeholder = { Text("Ej. Pon Random Access Memories…") },
                            singleLine = false,
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (!isBusy && inputText.isNotBlank()) {
                                        val toSend = inputText
                                        inputText = ""
                                        viewModel.sendMessage(toSend)
                                    }
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("assistant_input_field")
                        )

                        if (isBusy) {
                            FilledIconButton(
                                onClick = { viewModel.cancelActiveRequest() },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("assistant_cancel_button")
                            ) {
                                AppVectorIcon(AppIcon.STOP, contentDescription = "Cancelar consulta")
                            }
                        } else {
                            FilledIconButton(
                                onClick = {
                                    if (inputText.isNotBlank()) {
                                        val toSend = inputText
                                        inputText = ""
                                        viewModel.sendMessage(toSend)
                                    }
                                },
                                enabled = inputText.isNotBlank(),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("assistant_send_button")
                            ) {
                                AppVectorIcon(AppIcon.PLAY, contentDescription = "Enviar mensaje")
                            }
                        }
                    }
                }
            }
        }
    }

    promptPreview?.let { raw ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissPromptPreview() },
            title = { Text("Qué se envía exactamente") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = raw,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("assistant_prompt_preview_text")
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissPromptPreview() }) {
                    Text("Cerrar")
                }
            }
        )
    }
}

@Composable
private fun AiConsentCard(
    onAccept: () -> Unit,
    onInspect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text(
                text = "Privacidad y tu propia clave API",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = AI_CONSENT_DISCLOSURE,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = AI_PRIVACY_WHAT_IS_SENT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = AI_PRIVACY_WHAT_IS_NEVER_SENT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onInspect,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("assistant_consent_inspect_button")
                ) {
                    Text("Ver lo que se enviará")
                }
                Button(
                    onClick = onAccept,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("assistant_accept_consent_button")
                ) {
                    Text("Aceptar")
                }
            }
        }
    }
}

@Composable
private fun AiByokSetupWizardCard(
    ai: AiAssistantSettings,
    credStatus: AiCredentialStatus,
    isTesting: Boolean,
    testResult: AiProviderTestResult?,
    onSaveProviderAndModel: (AiProviderType, String, String) -> Unit,
    onSaveApiKey: (String) -> Boolean,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    onTestTimeout: () -> Unit,
    onEnableAndActivate: () -> Unit,
    onInspectPrompt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(if (credStatus.hasApiKey) 3 else 1) }
    var selectedProvider by rememberSaveable(ai.providerType) { mutableStateOf(ai.providerType) }
    var modelInput by rememberSaveable(ai.providerType) { mutableStateOf(ai.activeModel()) }
    var customUrlInput by rememberSaveable(ai.customBaseUrl) { mutableStateOf(ai.customBaseUrl) }
    var apiKeyInput by rememberSaveable { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text(
                text = "Asistente de configuración (Paso $step de 3)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(1 to "1. Proveedor", 2 to "2. Clave", 3 to "3. Probar").forEach { (num, label) ->
                    FilterChip(
                        selected = step == num,
                        onClick = { step = num },
                        label = { Text(label) }
                    )
                }
            }

            when (step) {
                1 -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        AiProviderType.entries.forEach { provider ->
                            FilterChip(
                                selected = selectedProvider == provider,
                                onClick = {
                                    selectedProvider = provider
                                    modelInput = when (provider) {
                                        AiProviderType.DEEPSEEK -> ai.deepSeekModel
                                        AiProviderType.GEMINI -> ai.geminiModel
                                        AiProviderType.CUSTOM -> ai.customModel
                                    }
                                },
                                label = { Text(provider.displayName) }
                            )
                        }
                    }

                    selectedProvider.setupSteps.forEach { sLine ->
                        Text(
                            text = sLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (selectedProvider == AiProviderType.GEMINI) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = AI_GEMINI_FREE_TIER_NOTICE,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (selectedProvider.keyHelpUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(selectedProvider.keyHelpUrl)))
                                }
                            }
                        ) {
                            Text("Conseguir mi clave (${selectedProvider.hostHint})")
                        }
                    }

                    if (selectedProvider == AiProviderType.CUSTOM) {
                        OutlinedTextField(
                            value = customUrlInput,
                            onValueChange = { customUrlInput = it },
                            label = { Text("Endpoint HTTPS OpenAI-compatible") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("Modelo") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            onSaveProviderAndModel(selectedProvider, modelInput, customUrlInput)
                            step = 2
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Continuar al paso 2")
                    }
                }

                2 -> {
                    Text(
                        text = "Estado actual: ${credStatus.maskedLabel} • Cifrado: ${credStatus.encryptionMethod}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("Pega aquí tu API Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_wizard_key_input")
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                if (onSaveApiKey(apiKeyInput)) {
                                    apiKeyInput = ""
                                    step = 3
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("assistant_wizard_save_key_button")
                        ) {
                            Text("Guardar y continuar")
                        }
                        if (credStatus.hasApiKey) {
                            OutlinedButton(onClick = onClearApiKey) {
                                Text("Borrar")
                            }
                        }
                    }
                }

                else -> {
                    Text(
                        text = "Proveedor: ${ai.providerType.displayName} (${ai.activeModel()}) • Clave ${credStatus.maskedLabel}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = onTestConnection,
                        enabled = !isTesting && credStatus.hasApiKey,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_wizard_test_button")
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
                            onTimeout = onTestTimeout,
                            modifier = Modifier.testTag("assistant_wizard_test_orb")
                        )
                    }

                    testResult?.let { res ->
                        Text(
                            text = res.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (res.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        if (!res.success && !isTesting && credStatus.hasApiKey) {
                            OutlinedButton(
                                onClick = onTestConnection,
                                modifier = Modifier.testTag("assistant_wizard_test_retry_button")
                            ) {
                                Text("Reintentar")
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onInspectPrompt,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Ver exactamente lo que se enviará")
                    }

                    Button(
                        onClick = onEnableAndActivate,
                        enabled = credStatus.hasApiKey,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_wizard_activate_button")
                    ) {
                        Text("Activar Asistente y red para comenzar")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiChatMessageBubble(
    msg: AiChatMessage,
    onUndo: () -> Unit,
    onStopPlayback: () -> Unit,
    onSelectDisambiguation: (com.example.model.AiDisambiguationCandidate) -> Unit,
    onConfirmPlaylist: () -> Unit,
    onDismissPlaylist: () -> Unit,
    onPlayRecommendation: (com.example.model.AiInLibraryRecommendation) -> Unit,
    isBusy: Boolean = false,
    onRetry: () -> Unit
) {
    val isUser = msg.role == AiChatRole.USER
    val containerColor = when {
        msg.isError -> MaterialTheme.colorScheme.errorContainer
        isUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        msg.isError -> MaterialTheme.colorScheme.onErrorContainer
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Row(
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            color = containerColor,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(0.92f)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = msg.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor
                )

                msg.executionReceipt?.let { receipt ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Text(
                                text = if (receipt.undone) "${receipt.summary} (Deshecho)" else receipt.summary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            if (receipt.canUndo || receipt.canStop) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (receipt.canUndo && !receipt.undone) {
                                        OutlinedButton(
                                            onClick = onUndo,
                                            modifier = Modifier.testTag("assistant_undo_button")
                                        ) {
                                            Text("Deshacer")
                                        }
                                    }
                                    if (receipt.canStop) {
                                        OutlinedButton(
                                            onClick = onStopPlayback,
                                            modifier = Modifier.testTag("assistant_stop_button")
                                        ) {
                                            Text("Detener")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                msg.disambiguation?.let { prompt ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = prompt.promptText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        prompt.candidates.forEach { candidate ->
                            OutlinedButton(
                                onClick = { onSelectDisambiguation(candidate) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(candidate.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        candidate.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                msg.pendingPlaylist?.let { pending ->
                    if (!pending.confirmed && !pending.dismissed) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = "Confirmar playlist: \"${pending.playlistName}\" (${pending.songIds.size} canciones)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                pending.previewLabels.take(5).forEach { label ->
                                    Text("• $label", style = MaterialTheme.typography.bodySmall)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onConfirmPlaylist,
                                        modifier = Modifier.testTag("assistant_confirm_playlist_button")
                                    ) {
                                        Text("Crear playlist")
                                    }
                                    TextButton(onClick = onDismissPlaylist) {
                                        Text("Cancelar")
                                    }
                                }
                            }
                        }
                    }
                }

                if (msg.enBiblioteca.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "En tu biblioteca (toca para reproducir):",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            msg.enBiblioteca.forEach { rec ->
                                val title = rec.titulo.ifBlank { rec.album.ifBlank { rec.artista } }
                                AssistChip(
                                    onClick = { onPlayRecommendation(rec) },
                                    label = {
                                        Text(
                                            text = if (rec.artista.isNotBlank() && title != rec.artista) "$title — ${rec.artista}" else title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                if (msg.externos.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Externos (no están en tu biblioteca):",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        msg.externos.forEach { ext ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.small
                            ) {
                                Text(
                                    text = "${ext.artista} — ${ext.motivo}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                msg.tokenSummary?.let { summary ->
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!msg.retryPromptText.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onRetry,
                        enabled = !isBusy,
                        modifier = Modifier.testTag("assistant_retry_button")
                    ) {
                        Text("Reintentar")
                    }
                }
            }
        }
    }
}
