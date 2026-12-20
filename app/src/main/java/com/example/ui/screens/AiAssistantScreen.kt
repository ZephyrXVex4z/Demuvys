// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.experience.FeatureStability
import com.example.model.AI_CONSENT_DISCLOSURE
import com.example.model.AI_GEMINI_FREE_TIER_NOTICE
import com.example.model.AI_PRIVACY_WHAT_IS_NEVER_SENT
import com.example.model.AI_PRIVACY_WHAT_IS_SENT
import com.example.model.AiAssistantSettings
import com.example.model.AiChatRole
import com.example.model.AiCredentialStatus
import com.example.model.AiProviderTestResult
import com.example.model.AiProviderType
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.AppThemeMode
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.StabilityBadge
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.scrollToTopAndClearMemory
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.OrbStatus
import com.example.ui.theme.AiChatColorUtils
import com.example.ui.theme.LocalAiChatColors
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.LocalInsetsDebugState
import com.example.navigation.BackPriority
import com.example.navigation.RegisterBackConsumer
import com.example.ui.components.SectionBackButton
import com.example.ui.viewmodel.AiAssistantViewModel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Pantalla principal del Asistente IA conversacional (BETA • Tu propia clave API).
 * Usa su propia paleta independiente [LocalAiChatColors], ThinkingOrb integrado en el flujo
 * de respuesta inferior ([AiTurnProgress]), pasos de proceso colapsables, Markdown ligero y
 * soporte de acciones musicales locales verificadas.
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
    val processSteps by viewModel.processSteps.collectAsStateWithLifecycle()
    val streamingPreviewText by viewModel.streamingPreviewText.collectAsStateWithLifecycle()
    val credStatus by viewModel.credentialStatus.collectAsStateWithLifecycle()
    val catalogStatus by viewModel.catalogStatus.collectAsStateWithLifecycle()
    val usageStats by viewModel.usageStats.collectAsStateWithLifecycle()
    val isTestingConnection by viewModel.isTestingConnection.collectAsStateWithLifecycle()
    val lastTestResult by viewModel.lastTestResult.collectAsStateWithLifecycle()
    val promptPreview by viewModel.promptPreview.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val isAmoled = settings.themeMode == AppThemeMode.AMOLED
    val colorScheme = MaterialTheme.colorScheme
    val chatColors = remember(ai.appearance, colorScheme, isDark, isAmoled) {
        AiChatColorUtils.resolveAiChatColors(
            appearance = ai.appearance,
            appColorScheme = colorScheme,
            isDark = isDark,
            isAmoled = isAmoled
        )
    }

    val bottomOverlayPadding = LocalBottomOverlayPadding.current
    val insetsDebugState = LocalInsetsDebugState.current
    val density = LocalDensity.current
    val hostView = LocalView.current
    val isImeVisible = WindowInsets.isImeVisible
    if (insetsDebugState != null) {
        val effectiveBottomMarginDp = if (isImeVisible) {
            val imePx = WindowInsets.ime.getBottom(density)
            val navPx = WindowInsets.navigationBars.getBottom(density)
            with(density) { maxOf(imePx, navPx).toDp().value }
        } else {
            bottomOverlayPadding.value
        }
        insetsDebugState.assistantInputBottomMarginDp = effectiveBottomMarginDp
    }
    DisposableEffect(insetsDebugState) {
        onDispose { insetsDebugState?.assistantInputBottomMarginDp = 0f }
    }
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var inputText by rememberSaveable { mutableStateOf("") }
    var showWizardOverride by rememberSaveable { mutableStateOf(false) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }

    RegisterBackConsumer(
        key = "assistant_clear_dialog",
        priority = BackPriority.SHEET_DIALOG_MENU,
        enabled = showClearConfirmDialog
    ) { showClearConfirmDialog = false }
    RegisterBackConsumer(
        key = "assistant_prompt_preview",
        priority = BackPriority.SHEET_DIALOG_MENU,
        enabled = promptPreview != null
    ) { viewModel.dismissPromptPreview() }

    LaunchedEffect(feedback) {
        val msg = feedback
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    // Controla qué mensajes ya existían al abrir para no re-animar el historial cargado
    var revealedMessageIds by remember {
        mutableStateOf(messages.map { it.id }.toSet())
    }
    var hadLiveStreamingInTurn by remember { mutableStateOf(false) }
    LaunchedEffect(streamingPreviewText) {
        if (!streamingPreviewText.isNullOrBlank()) {
            hadLiveStreamingInTurn = true
        }
    }
    LaunchedEffect(messages.size, isBusy) {
        if (!isBusy && hadLiveStreamingInTurn) {
            val latestAssistant = messages.lastOrNull { it.role == AiChatRole.ASSISTANT }
            if (latestAssistant != null) {
                revealedMessageIds = revealedMessageIds + latestAssistant.id
            }
            hadLiveStreamingInTurn = false
        }
    }

    val memoryStore = LocalUiMemoryStore.current
    val animLevel = LocalAnimationLevel.current
    val showTurnProgress = isBusy || catalogStatus.building ||
        (orbState != null && orbState != OrbState.BREATHING && orbState != OrbState.RESPONDING)
    val effectiveTurnOrbState: OrbState? = when {
        orbState != null -> orbState
        catalogStatus.building -> OrbState.SOLVING
        isBusy -> OrbState.COMPOSING
        else -> null
    }
    val effectiveCatalogProgress: Float? = if (effectiveTurnOrbState == OrbState.SOLVING && catalogStatus.building) {
        catalogStatus.buildProgress
    } else {
        null
    }

    val totalChatItems = messages.size + (if (showTurnProgress) 1 else 0)
    val listState = rememberRestorableLazyListState(
        screenKey = "assistant",
        itemCount = totalChatItems,
        findIndexByKey = { key ->
            if (key == "turn_progress") {
                if (showTurnProgress) messages.size else null
            } else {
                messages.indexOfFirst { it.id == key }.takeIf { it >= 0 }
            }
        }
    )
    val hadSavedAnchor = remember(memoryStore) {
        memoryStore?.getScrollAnchor("assistant") != null
    }
    val lastSeenOnEntry = remember(memoryStore) {
        memoryStore?.getAssistantMemory()?.lastSeenMessageCount ?: 0
    }
    var prevMessageCount by remember { mutableIntStateOf(messages.size) }
    var skipInitialAutoScroll by remember(hadSavedAnchor, lastSeenOnEntry) {
        mutableStateOf(hadSavedAnchor && messages.size <= lastSeenOnEntry)
    }

    val isNearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            total == 0 || lastVisible >= total - 2
        }
    }
    val showScrollToBottom by remember {
        derivedStateOf {
            messages.isNotEmpty() && listState.canScrollForward && !isNearBottom
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.size > prevMessageCount) {
            skipInitialAutoScroll = false
        }
        prevMessageCount = messages.size
        memoryStore?.updateAssistantMemory { it.copy(lastSeenMessageCount = messages.size) }
    }

    LaunchedEffect(messages.size, showTurnProgress, processSteps.size, streamingPreviewText) {
        if (skipInitialAutoScroll && !showTurnProgress && streamingPreviewText.isNullOrBlank()) {
            return@LaunchedEffect
        }
        if (isNearBottom) {
            val targetIdx = (messages.size + (if (showTurnProgress) 1 else 0) - 1).coerceAtLeast(0)
            if (messages.isNotEmpty() || showTurnProgress) {
                listState.animateScrollToItem(targetIdx)
            }
        }
    }

    LaunchedEffect(isImeVisible) {
        ViewCompat.requestApplyInsets(hostView)
        if (isImeVisible && (messages.isNotEmpty() || showTurnProgress)) {
            val targetIdx = (messages.size + (if (showTurnProgress) 1 else 0) - 1).coerceAtLeast(0)
            listState.animateScrollToItem(targetIdx)
        }
    }

    val needsSetupWizard = !credStatus.hasApiKey || !ai.enabled || !ai.networkEnabled || showWizardOverride
    val lastAssistantId = remember(messages) {
        messages.lastOrNull { it.role == AiChatRole.ASSISTANT }?.id
    }
    val lastUserId = remember(messages) {
        messages.lastOrNull { it.role == AiChatRole.USER }?.id
    }

    val singleBottomInsetModifier = if (isImeVisible) {
        Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
    } else {
        Modifier.padding(bottom = bottomOverlayPadding)
    }

    CompositionLocalProvider(LocalAiChatColors provides chatColors) {
        Box(
            modifier = modifier.fillMaxSize()
        ) {
            AiChatBackgroundLayer(
                chatColors = chatColors,
                currentSongUri = playbackMeta.currentSong?.uri,
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(singleBottomInsetModifier)
            ) {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = ai.assistantName,
                                style = if (isImeVisible) {
                                    MaterialTheme.typography.titleMedium
                                } else {
                                    MaterialTheme.typography.titleLarge
                                },
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!isImeVisible) {
                                StabilityBadge(stability = FeatureStability.BETA)
                            }
                        }
                    },
                    navigationIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionBackButton(
                                tint = chatColors.barsContent,
                                testTag = "assistant_back_button"
                            )
                            if (onOpenDrawer != null) {
                                IconButton(
                                    onClick = onOpenDrawer,
                                    modifier = Modifier.testTag("assistant_open_drawer_button")
                                ) {
                                    AppVectorIcon(AppIcon.MENU, contentDescription = "Abrir menú")
                                }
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
                            onClick = { showClearConfirmDialog = true },
                            enabled = messages.isNotEmpty(),
                            modifier = Modifier.testTag("assistant_clear_chat_button")
                        ) {
                            AppVectorIcon(AppIcon.DELETE, contentDescription = "Nuevo chat / borrar historial")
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
                        containerColor = chatColors.bars,
                        titleContentColor = chatColors.barsContent,
                        navigationIconContentColor = chatColors.barsContent,
                        actionIconContentColor = chatColors.barsContent
                    )
                )

                // Franja superior compacta (oculta cuando se abre el teclado; ultra-compacta con mensajes)
                AnimatedVisibility(
                    visible = !isImeVisible,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        color = chatColors.bars.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, chatColors.divider),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .testTag("assistant_top_status_strip")
                    ) {
                        val isUltraCompact = messages.isNotEmpty() && !needsSetupWizard
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(
                                horizontal = 12.dp,
                                vertical = if (isUltraCompact) 3.dp else 6.dp
                            )
                        ) {
                            if (isUltraCompact) {
                                Text(
                                    text = "${ai.providerType.displayName} • ${ai.activeModel().ifBlank { "sin modelo" }} • ${usageStats.dailyMessages}/${ai.dailyMessageLimit}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chatColors.aiSubtext,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${ai.providerType.displayName} • ${ai.activeModel().ifBlank { "sin modelo" }}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = chatColors.barsContent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val usd = String.format(Locale.US, "%.4f", usageStats.monthlyEstimatedUsd)
                                    Text(
                                        text = "Hoy ${usageStats.dailyMessages}/${ai.dailyMessageLimit} • Mes ~\$$usd USD • Clave ${credStatus.maskedLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chatColors.aiSubtext,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (needsSetupWizard && credStatus.hasApiKey) {
                                TextButton(
                                    onClick = { showWizardOverride = false },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                ) {
                                    Text("Ocultar", color = chatColors.accent)
                                }
                            } else if (!needsSetupWizard) {
                                TextButton(
                                    onClick = { showWizardOverride = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                ) {
                                    Text("Configurar", color = chatColors.accent)
                                }
                            }
                        }
                    }
                }

                if (!ai.consentAccepted) {
                    AiConsentCard(
                        onAccept = { viewModel.acceptConsent() },
                        onInspect = { viewModel.loadPromptPreview() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 14.dp, vertical = 6.dp)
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
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        if (messages.isEmpty() && !showTurnProgress) {
                            AiEmptyChatHero(
                                assistantName = ai.assistantName,
                                orbEnabled = ai.orbEnabled,
                                isPlaying = playbackMeta.isPlaying,
                                isBusy = isBusy,
                                showSuggestions = inputText.isBlank() && !isImeVisible,
                                onSuggestionClick = { suggestion ->
                                    viewModel.sendMessage(suggestion)
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(
                                    items = messages,
                                    key = { _, msg -> msg.id },
                                    contentType = { _, msg -> msg.role }
                                ) { index, msg ->
                                    val prev = if (index > 0) messages[index - 1] else null
                                    val showDay = prev == null || !sameCalendarDay(prev.timestampMs, msg.timestampMs)
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        if (showDay) {
                                            AiChatDaySeparator(label = formatDayHeader(msg.timestampMs))
                                        }
                                        val isNewAssistant = msg.role == AiChatRole.ASSISTANT &&
                                            msg.id !in revealedMessageIds
                                        AiChatMessageItem(
                                            msg = msg,
                                            assistantName = ai.assistantName,
                                            chatStyle = ai.chatStyle,
                                            appearance = ai.appearance,
                                            processDisplayMode = ai.processDisplayMode,
                                            typingSpeed = ai.typingSpeed,
                                            shouldAnimateTyping = isNewAssistant,
                                            orbEnabled = ai.orbEnabled,
                                            isLastAssistantMessage = msg.id == lastAssistantId,
                                            isLastUserMessage = msg.id == lastUserId,
                                            isBusy = isBusy,
                                            tokenDisplayMode = ai.tokenDisplayMode,
                                            onOpenSettings = onOpenSettings,
                                            onDismissError = { viewModel.dismissErrorMessage(msg.id) },
                                            onTypingFinished = {
                                                revealedMessageIds = revealedMessageIds + msg.id
                                            },
                                            onUndo = { viewModel.undoLastAction(msg.id) },
                                            onStopPlayback = { viewModel.stopPlaybackNow() },
                                            onSelectDisambiguation = { candidate ->
                                                viewModel.selectDisambiguation(msg.id, candidate)
                                            },
                                            onConfirmPlaylist = { viewModel.confirmPendingPlaylist(msg.id) },
                                            onDismissPlaylist = { viewModel.dismissPendingPlaylist(msg.id) },
                                            onPlayRecommendation = { rec -> viewModel.playRecommendation(rec) },
                                            onRetry = { viewModel.retryMessage(msg.id) },
                                            onRegenerate = { viewModel.regenerateLastResponse() },
                                            onEditUserMessage = { original ->
                                                inputText = original
                                            },
                                            onCopyFeedback = { copied ->
                                                coroutineScope.launch {
                                                    snackbarHostState.showSnackbar(copied)
                                                }
                                            }
                                        )
                                    }
                                }

                                if (showTurnProgress) {
                                    item(key = "turn_progress", contentType = "turn_progress") {
                                        AiTurnProgress(
                                            orbState = effectiveTurnOrbState,
                                            orbLabel = orbLabel,
                                            processSteps = processSteps,
                                            processDisplayMode = ai.processDisplayMode,
                                            streamingPreviewText = streamingPreviewText,
                                            catalogProgress = effectiveCatalogProgress,
                                            orbEnabled = ai.orbEnabled,
                                            isBusy = isBusy,
                                            onTimeout = { viewModel.onQueryOrbTimeout() }
                                        )
                                    }
                                }
                            }
                        }

                        AiScrollToBottomButton(
                            visible = showScrollToBottom,
                            onClick = {
                                coroutineScope.launch {
                                    val target = (messages.size + (if (showTurnProgress) 1 else 0) - 1)
                                        .coerceAtLeast(0)
                                    listState.animateScrollToItem(target)
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 10.dp)
                        )

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    AiChatInputPill(
                        value = inputText,
                        onValueChange = { inputText = it },
                        isBusy = isBusy,
                        onSend = {
                            if (!isBusy && inputText.isNotBlank()) {
                                val toSend = inputText
                                inputText = ""
                                viewModel.sendMessage(toSend)
                                coroutineScope.launch {
                                    val target = messages.size.coerceAtLeast(0)
                                    if (target > 0) listState.animateScrollToItem(target)
                                }
                            }
                        },
                        onCancel = { viewModel.cancelActiveRequest() }
                    )
                }
            }
        }
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Iniciar un nuevo chat") },
            text = { Text("Se borrarán los mensajes actuales de la conversación en este dispositivo.") },
            confirmButton = {
                Button(onClick = {
                    showClearConfirmDialog = false
                    viewModel.clearChatHistory()
                }) {
                    Text("Borrar chat")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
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
