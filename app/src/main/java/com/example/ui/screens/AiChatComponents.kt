// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.ai.AiChatMarkdown
import com.example.data.coil.ArtworkCacheEngine
import com.example.data.coil.AudioArtRequest
import com.example.model.AnimationLevel
import com.example.model.EffectsLevel
import com.example.ui.components.prepareAudioArtRequest
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.model.AiChatAppearance
import com.example.model.AiChatBackgroundType
import com.example.model.AiChatDensity
import com.example.model.AiChatMessage
import com.example.model.AiChatRole
import com.example.model.AiChatStyle
import com.example.model.AiDisambiguationCandidate
import com.example.model.AiErrorKind
import com.example.model.AiInLibraryRecommendation
import com.example.model.AiProcessDisplayMode
import com.example.model.AiProcessStep
import com.example.model.AiTokenDisplayMode
import com.example.model.AiTypingSpeed
import com.example.model.AppIcon
import com.example.model.FontZone
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.LocalOrbMotion
import com.example.ui.orbs.OrbMotion
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.theme.AiChatColors
import com.example.ui.theme.LocalAiChatColors
import com.example.ui.theme.LocalFontResolver
import com.example.ui.theme.LocalTypographyConfig
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
internal fun AiChatBackgroundLayer(
    chatColors: AiChatColors,
    currentSongUri: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Box(modifier = modifier) {
        when (chatColors.backgroundType) {
            AiChatBackgroundType.GRADIENT -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(chatColors.gradientStart, chatColors.gradientEnd)
                            )
                        )
                )
            }
            AiChatBackgroundType.ALBUM_ART -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(chatColors.backgroundColor)
                )
                if (!currentSongUri.isNullOrBlank()) {
                    val cacheGen by ArtworkCacheEngine.cacheGeneration.collectAsStateWithLifecycle()
                    val animLevel = LocalAnimationLevel.current
                    val fxLevel = LocalEffectsLevel.current
                    val allowCrossfade = animLevel != AnimationLevel.OFF && fxLevel != EffectsLevel.OFF
                    val loader = remember(context, cacheGen) { Coil.imageLoader(context) }
                    val prepared = remember(context, currentSongUri, allowCrossfade, cacheGen, loader) {
                        prepareAudioArtRequest(
                            context = context,
                            audioUri = currentSongUri,
                            requestedPx = 512,
                            allowCrossfadeOnMiss = allowCrossfade,
                            imageLoader = loader
                        )
                    }
                    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.blur(26.dp)
                    } else {
                        Modifier
                    }
                    AsyncImage(
                        model = prepared.request,
                        imageLoader = loader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(blurMod)
                    )
                    val scrimColor = if (chatColors.isDark) {
                        Color(0xFF0A0C12).copy(alpha = 0.78f)
                    } else {
                        Color(0xFFF6F7FB).copy(alpha = 0.84f)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(scrimColor)
                    )
                }
            }
            AiChatBackgroundType.THEME, AiChatBackgroundType.SOLID -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(chatColors.backgroundColor)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiEmptyChatHero(
    assistantName: String,
    orbEnabled: Boolean,
    isPlaying: Boolean,
    isBusy: Boolean,
    onSuggestionClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    showSuggestions: Boolean = true
) {
    val chatColors = LocalAiChatColors.current
    val fontResolver = LocalFontResolver.current
    val typographyConfig = LocalTypographyConfig.current

    val titleStyle = fontResolver.resolveZoneTextStyle(
        baseStyle = MaterialTheme.typography.titleMedium,
        zone = FontZone.AI_CHAT,
        settings = typographyConfig
    )
    val subtitleStyle = fontResolver.resolveZoneTextStyle(
        baseStyle = MaterialTheme.typography.bodyMedium,
        zone = FontZone.AI_CHAT,
        settings = typographyConfig
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.padding(horizontal = 20.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.widthIn(max = 520.dp)
        ) {
            if (orbEnabled && !isPlaying && !isBusy) {
                ThinkingOrb(
                    state = OrbState.BREATHING,
                    size = 84.dp,
                    label = "Listo para conversar",
                    active = true,
                    tint = chatColors.orbTint,
                    modifier = Modifier.testTag("assistant_thinking_orb")
                )
            }
            Text(
                text = "Listo para conversar",
                style = MaterialTheme.typography.labelLarge,
                color = chatColors.accent,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Hola, soy $assistantName. Pide música de tu biblioteca, crea colas o descubre nuevas ideas.",
                style = titleStyle,
                color = chatColors.aiText,
                fontWeight = FontWeight.SemiBold
            )
            AnimatedVisibility(
                visible = showSuggestions,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Prueba una de estas ideas rápidas:",
                        style = subtitleStyle,
                        color = chatColors.aiSubtext
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "Pon rock tranquilo de mi biblioteca",
                            "Recomiéndame un álbum de jazz que ya tenga",
                            "Crea una cola relajante con 10 temas",
                            "Activa aleatorio"
                        ).forEach { suggestion ->
                            AssistChip(
                                onClick = { onSuggestionClick(suggestion) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = chatColors.actionCard,
                                    labelColor = chatColors.actionCardText
                                ),
                                border = BorderStroke(1.dp, chatColors.divider),
                                label = {
                                    Text(
                                        text = suggestion,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bloque de progreso en curso en la posición exacta donde responderá la IA (último elemento
 * sobre la caja de texto), con el ThinkingOrb a la izquierda y los procesos al lado.
 */
@Composable
internal fun AiTurnProgress(
    orbState: OrbState?,
    orbLabel: String?,
    processSteps: List<AiProcessStep>,
    processDisplayMode: AiProcessDisplayMode,
    streamingPreviewText: String?,
    catalogProgress: Float?,
    orbEnabled: Boolean,
    isBusy: Boolean,
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chatColors = LocalAiChatColors.current
    val resolvedOrbState = orbState ?: if (isBusy) OrbState.COMPOSING else return
    val currentStep = processSteps.lastOrNull()
    val completedSteps = if (processSteps.size > 1) processSteps.dropLast(1) else emptyList()
    val currentLabel = currentStep?.label ?: orbLabel ?: resolvedOrbState.labelEs

    LaunchedEffect(isBusy, resolvedOrbState) {
        if (isBusy && resolvedOrbState != OrbState.BREATHING && resolvedOrbState != OrbState.RESPONDING) {
            delay(30_000L)
            onTimeout()
        }
    }

    val livePreview = streamingPreviewText?.trim()?.takeIf { it.isNotEmpty() }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = currentLabel
            }
            .testTag("assistant_turn_progress")
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (orbEnabled) {
                ThinkingOrb(
                    state = resolvedOrbState,
                    size = 32.dp,
                    progress = catalogProgress,
                    label = currentLabel,
                    active = true,
                    tint = chatColors.orbTint,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .testTag("assistant_thinking_orb")
                )
            } else {
                Box(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(chatColors.accent)
                        .testTag("assistant_thinking_orb_fallback")
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (processDisplayMode != AiProcessDisplayMode.NONE) {
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = chatColors.aiText,
                        modifier = Modifier.testTag("assistant_current_process_label")
                    )

                    if (processDisplayMode == AiProcessDisplayMode.FULL_LIST && completedSteps.isNotEmpty()) {
                        completedSteps.forEach { step ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AppVectorIcon(
                                    icon = AppIcon.CHECK_CIRCLE,
                                    contentDescription = null,
                                    tint = chatColors.accent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "${step.compactLabel()} · ${formatProcessDuration(step.durationMs())}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chatColors.aiSubtext
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Procesando…",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = chatColors.aiSubtext
                    )
                }

                if (livePreview != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = AiChatMarkdown.parse(
                            raw = livePreview,
                            codeBackground = chatColors.actionCard,
                            codeForeground = chatColors.aiText,
                            accentColor = chatColors.accent
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = chatColors.aiText,
                        modifier = Modifier.testTag("assistant_streaming_preview_text")
                    )
                }
            }
        }
    }
}

@Composable
internal fun AiCollapsibleProcessSummary(
    steps: List<AiProcessStep>,
    totalDurationMs: Long,
    modifier: Modifier = Modifier
) {
    if (steps.isEmpty()) return
    val chatColors = LocalAiChatColors.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val summaryMs = if (totalDurationMs > 0L) totalDurationMs else steps.sumOf { it.durationMs() }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .defaultMinSize(minHeight = 28.dp)
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .testTag("assistant_process_summary_toggle")
        ) {
            Text(
                text = "Pensó ${formatProcessDuration(summaryMs)}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                fontWeight = FontWeight.Medium,
                color = chatColors.aiSubtext.copy(alpha = 0.72f)
            )
            AppVectorIcon(
                icon = if (expanded) AppIcon.EXPAND_LESS else AppIcon.CHEVRON_RIGHT,
                contentDescription = if (expanded) "Ocultar pasos" else "Ver pasos",
                tint = chatColors.aiSubtext.copy(alpha = 0.72f),
                modifier = Modifier.size(13.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Surface(
                color = chatColors.actionCard.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, chatColors.divider),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("assistant_process_summary_steps")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    steps.forEach { step ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppVectorIcon(
                                icon = AppIcon.CHECK_CIRCLE,
                                contentDescription = null,
                                tint = chatColors.accent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "${step.compactLabel()} · ${formatProcessDuration(step.durationMs())}",
                                style = MaterialTheme.typography.labelSmall,
                                color = chatColors.aiSubtext
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AiChatDaySeparator(
    label: String,
    modifier: Modifier = Modifier
) {
    val chatColors = LocalAiChatColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        HorizontalDivider(
            color = chatColors.divider,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = chatColors.aiSubtext,
            fontWeight = FontWeight.Medium
        )
        HorizontalDivider(
            color = chatColors.divider,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun AiChatMessageItem(
    msg: AiChatMessage,
    assistantName: String,
    chatStyle: AiChatStyle,
    appearance: AiChatAppearance,
    processDisplayMode: AiProcessDisplayMode,
    typingSpeed: AiTypingSpeed,
    shouldAnimateTyping: Boolean,
    orbEnabled: Boolean,
    isLastAssistantMessage: Boolean,
    isLastUserMessage: Boolean,
    isBusy: Boolean,
    onTypingFinished: () -> Unit,
    onUndo: () -> Unit,
    onStopPlayback: () -> Unit,
    onSelectDisambiguation: (AiDisambiguationCandidate) -> Unit,
    onConfirmPlaylist: () -> Unit,
    onDismissPlaylist: () -> Unit,
    onPlayRecommendation: (AiInLibraryRecommendation) -> Unit,
    onRetry: () -> Unit,
    onRegenerate: () -> Unit,
    onEditUserMessage: (String) -> Unit,
    onCopyFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    tokenDisplayMode: AiTokenDisplayMode = AiTokenDisplayMode.ON_TAP,
    onOpenSettings: () -> Unit = {},
    onDismissError: () -> Unit = {}
) {
    val context = LocalContext.current
    val chatColors = LocalAiChatColors.current
    val orbMotion = LocalOrbMotion.current
    val fontResolver = LocalFontResolver.current
    val typographyConfig = LocalTypographyConfig.current

    val isUser = msg.role == AiChatRole.USER
    val animatorsOff = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    val canAnimateTyping = !isUser &&
        shouldAnimateTyping &&
        typingSpeed != AiTypingSpeed.INSTANT &&
        orbMotion == OrbMotion.NORMAL &&
        !animatorsOff &&
        !msg.isError &&
        !msg.wasCancelled

    val tokens = remember(msg.text) { splitWordsPreservingSpacing(msg.text) }
    var revealedWordCount by remember(msg.id) {
        mutableIntStateOf(if (canAnimateTyping) 0 else tokens.size)
    }
    var skipTypingRequested by remember(msg.id) { mutableStateOf(false) }

    LaunchedEffect(msg.id, canAnimateTyping, skipTypingRequested) {
        if (!canAnimateTyping || skipTypingRequested) {
            revealedWordCount = tokens.size
            if (shouldAnimateTyping) onTypingFinished()
            return@LaunchedEffect
        }
        val stepMs = typingSpeed.msPerWord.coerceAtLeast(10L)
        val stepWords = when (typingSpeed) {
            AiTypingSpeed.FAST -> 2
            AiTypingSpeed.NORMAL -> 1
            AiTypingSpeed.SLOW -> 1
            AiTypingSpeed.INSTANT -> tokens.size
        }
        while (revealedWordCount < tokens.size && !skipTypingRequested) {
            revealedWordCount = (revealedWordCount + stepWords).coerceAtMost(tokens.size)
            delay(stepMs)
        }
        onTypingFinished()
    }

    val displayedText = remember(msg.text, revealedWordCount, tokens.size) {
        if (revealedWordCount >= tokens.size) {
            msg.text
        } else {
            tokens.take(revealedWordCount).joinToString("")
        }
    }

    val baseBodyStyle = MaterialTheme.typography.bodyMedium
    val scaleFactor = (appearance.textScalePercent / 100f).coerceIn(0.8f, 1.5f)
    val resolvedBodyStyle: TextStyle = fontResolver.resolveZoneTextStyle(
        baseStyle = baseBodyStyle,
        zone = FontZone.AI_CHAT,
        settings = typographyConfig
    ).let { zoneStyle ->
        val nextSize = if (zoneStyle.fontSize.isSp) (zoneStyle.fontSize.value * scaleFactor).sp else zoneStyle.fontSize
        val baseLh = if (nextSize.isSp) nextSize.value * appearance.lineHeightMultiplier else 20f
        zoneStyle.copy(
            fontSize = nextSize,
            lineHeight = baseLh.sp
        )
    }

    val verticalPadding = when (appearance.density) {
        AiChatDensity.COMPACT -> 4.dp
        AiChatDensity.NORMAL -> 8.dp
        AiChatDensity.SPACIOUS -> 12.dp
    }
    val bubbleCorner = appearance.cornerRadiusDp.dp
    val maxWidthFraction = appearance.bubbleMaxWidthFraction

    var showContextMenu by remember { mutableStateOf(false) }
    var showSelectionDialog by remember { mutableStateOf(false) }

    val authorLabel = if (isUser) "Tú" else assistantName
    val semanticSummary = "$authorLabel: ${msg.text}"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = verticalPadding)
            .semantics { contentDescription = semanticSummary }
    ) {
        if (isUser) {
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box {
                    Surface(
                        color = chatColors.userBubble,
                        shape = RoundedCornerShape(
                            topStart = bubbleCorner,
                            topEnd = bubbleCorner,
                            bottomStart = bubbleCorner,
                            bottomEnd = (appearance.cornerRadiusDp / 3).coerceAtLeast(4).dp
                        ),
                        modifier = Modifier
                            .fillMaxWidth(maxWidthFraction)
                            .combinedClickable(
                                onClick = {},
                                onLongClick = { showContextMenu = true }
                            )
                            .testTag("assistant_user_message")
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(
                                horizontal = if (chatStyle == AiChatStyle.COMPACT) 11.dp else 14.dp,
                                vertical = if (chatStyle == AiChatStyle.COMPACT) 8.dp else 10.dp
                            )
                        ) {
                            Text(
                                text = msg.text,
                                style = resolvedBodyStyle,
                                color = chatColors.userText
                            )
                            Text(
                                text = formatMessageTime(msg.timestampMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = chatColors.userText.copy(alpha = 0.72f),
                                modifier = Modifier.align(Alignment.End)
                            )
                        }
                    }

                    AiMessageDropdownMenu(
                        expanded = showContextMenu,
                        onDismiss = { showContextMenu = false },
                        isUser = true,
                        isLastAssistantMessage = false,
                        isLastUserMessage = isLastUserMessage,
                        isBusy = isBusy,
                        onCopy = {
                            copyTextToClipboard(context, msg.text)
                            onCopyFeedback("Mensaje copiado.")
                        },
                        onSelectText = { showSelectionDialog = true },
                        onShare = { sharePlainText(context, msg.text) },
                        onRegenerate = {},
                        onEdit = { onEditUserMessage(msg.text) }
                    )
                }
            }
        } else if (msg.isError) {
            val dismissState = rememberSwipeToDismissBoxState(
                confirmValueChange = { value ->
                    if (value != SwipeToDismissBoxValue.Settled) {
                        onDismissError()
                        true
                    } else {
                        false
                    }
                }
            )
            SwipeToDismissBox(
                state = dismissState,
                backgroundContent = {},
                modifier = Modifier.fillMaxWidth()
            ) {
                AiErrorCard(
                    msg = msg,
                    isBusy = isBusy,
                    onRetry = onRetry,
                    onOpenSettings = onOpenSettings,
                    onDismiss = onDismissError,
                    onCopyDetail = { detail ->
                        copyTextToClipboard(context, detail)
                        onCopyFeedback("Detalle técnico copiado.")
                    }
                )
            }
        } else {
            val useBubbleContainer = chatStyle == AiChatStyle.BUBBLES
            val messageTextColor = if (useBubbleContainer) chatColors.actionCardText else chatColors.aiText
            val secondaryTextColor = if (useBubbleContainer) {
                chatColors.actionCardText.copy(alpha = 0.75f)
            } else {
                chatColors.aiSubtext
            }

            var receiptCompact by remember(msg.id) { mutableStateOf(false) }
            LaunchedEffect(msg.id, msg.executionReceipt) {
                if (msg.executionReceipt != null && !receiptCompact) {
                    delay(3000L)
                    receiptCompact = true
                }
            }

            var showTokensOnTap by rememberSaveable(msg.id) { mutableStateOf(false) }
            var showOlderActions by remember(msg.id) { mutableStateOf(false) }
            var showExternals by rememberSaveable(msg.id) { mutableStateOf(false) }

            val markdownBody = remember(
                displayedText,
                chatColors.actionCard,
                messageTextColor,
                chatColors.accent
            ) {
                AiChatMarkdown.parse(
                    raw = displayedText,
                    codeBackground = chatColors.actionCard,
                    codeForeground = messageTextColor,
                    accentColor = chatColors.accent
                )
            }

            val bodyBlock: @Composable () -> Unit = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (msg.processSteps.isNotEmpty() && processDisplayMode != AiProcessDisplayMode.NONE) {
                        AiCollapsibleProcessSummary(
                            steps = msg.processSteps,
                            totalDurationMs = msg.processTotalDurationMs
                        )
                    }

                    if (chatStyle != AiChatStyle.COMPACT && !useBubbleContainer) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.clickable(
                                enabled = !msg.tokenSummary.isNullOrBlank() && tokenDisplayMode == AiTokenDisplayMode.ON_TAP
                            ) {
                                showTokensOnTap = !showTokensOnTap
                            }
                        ) {
                            if (orbEnabled) {
                                ThinkingOrb(
                                    state = OrbState.BREATHING,
                                    size = 20.dp,
                                    active = false,
                                    motion = OrbMotion.OFF,
                                    tint = chatColors.orbTint
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(chatColors.accent)
                                )
                            }
                            Text(
                                text = assistantName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = chatColors.aiText
                            )
                            Text(
                                text = formatMessageTime(msg.timestampMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = chatColors.aiSubtext
                            )
                            if (msg.wasCancelled) {
                                Surface(
                                    color = chatColors.actionCard,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "Detenida",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chatColors.aiSubtext,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = markdownBody,
                        style = resolvedBodyStyle.let {
                            if (msg.wasCancelled) it.copy(fontStyle = FontStyle.Italic) else it
                        },
                        color = if (msg.wasCancelled) secondaryTextColor else messageTextColor
                    )

                    msg.executionReceipt?.let { receipt ->
                        val receiptText = if (receipt.undone) "${receipt.summary} (Deshecho)" else receipt.summary
                        Surface(
                            color = chatColors.actionCard,
                            shape = RoundedCornerShape((appearance.cornerRadiusDp * 0.72f).dp),
                            border = BorderStroke(1.dp, chatColors.divider),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { receiptCompact = !receiptCompact }
                        ) {
                            if (receiptCompact) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "▶ $receiptText",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = chatColors.actionCardText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (receipt.canUndo && !receipt.undone) {
                                        TextButton(
                                            onClick = onUndo,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 40.dp)
                                                .testTag("assistant_undo_button")
                                        ) {
                                            Text("Deshacer", color = chatColors.accent)
                                        }
                                    }
                                    if (receipt.canStop) {
                                        TextButton(
                                            onClick = onStopPlayback,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 40.dp)
                                                .testTag("assistant_stop_button")
                                        ) {
                                            Text("Detener", color = chatColors.actionCardText)
                                        }
                                    }
                                }
                            } else {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(10.dp)
                                ) {
                                    Text(
                                        text = receiptText,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = chatColors.actionCardText
                                    )
                                    if (receipt.canUndo || receipt.canStop) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (receipt.canUndo && !receipt.undone) {
                                                OutlinedButton(
                                                    onClick = onUndo,
                                                    border = BorderStroke(1.dp, chatColors.accent),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        contentColor = chatColors.accent
                                                    ),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("assistant_undo_button")
                                                ) {
                                                    Text("Deshacer")
                                                }
                                            }
                                            if (receipt.canStop) {
                                                OutlinedButton(
                                                    onClick = onStopPlayback,
                                                    border = BorderStroke(1.dp, chatColors.divider),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        contentColor = chatColors.actionCardText
                                                    ),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("assistant_stop_button")
                                                ) {
                                                    Text("Detener")
                                                }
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
                                fontWeight = FontWeight.Bold,
                                color = messageTextColor
                            )
                            prompt.candidates.forEach { candidate ->
                                OutlinedButton(
                                    onClick = { onSelectDisambiguation(candidate) },
                                    border = BorderStroke(1.dp, chatColors.divider),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = chatColors.actionCard,
                                        contentColor = chatColors.actionCardText
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = candidate.title,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = candidate.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = chatColors.aiSubtext,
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
                                color = chatColors.actionCard,
                                shape = RoundedCornerShape((appearance.cornerRadiusDp * 0.72f).dp),
                                border = BorderStroke(1.dp, chatColors.accent.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(10.dp)
                                ) {
                                    Text(
                                        text = "Confirmar playlist: \"${pending.playlistName}\" (${pending.songIds.size} canciones)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = chatColors.actionCardText
                                    )
                                    pending.previewLabels.take(5).forEach { label ->
                                        Text(
                                            text = "• $label",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = chatColors.actionCardText
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = onConfirmPlaylist,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = chatColors.accent,
                                                contentColor = chatColors.onAccent
                                            ),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("assistant_confirm_playlist_button")
                                        ) {
                                            Text("Crear playlist")
                                        }
                                        TextButton(
                                            onClick = onDismissPlaylist,
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("Cancelar", color = chatColors.aiSubtext)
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
                                color = chatColors.accent
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("assistant_in_library_recs_row")
                            ) {
                                items(msg.enBiblioteca.take(6)) { rec ->
                                    val title = rec.titulo.ifBlank { rec.album.ifBlank { rec.artista } }
                                    AssistChip(
                                        onClick = { onPlayRecommendation(rec) },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = chatColors.actionCard,
                                            labelColor = chatColors.actionCardText
                                        ),
                                        border = BorderStroke(1.dp, chatColors.divider),
                                        label = {
                                            Text(
                                                text = if (rec.artista.isNotBlank() && title != rec.artista) {
                                                    "$title — ${rec.artista}"
                                                } else title,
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showExternals = !showExternals }
                                    .defaultMinSize(minHeight = 32.dp)
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                    .testTag("assistant_externals_toggle")
                            ) {
                                Text(
                                    text = if (showExternals) {
                                        "Ocultar sugerencias externas"
                                    } else {
                                        "Ver sugerencias externas (${msg.externos.size})"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = secondaryTextColor
                                )
                                AppVectorIcon(
                                    icon = if (showExternals) AppIcon.EXPAND_LESS else AppIcon.CHEVRON_RIGHT,
                                    contentDescription = null,
                                    tint = secondaryTextColor,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            AnimatedVisibility(visible = showExternals) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    msg.externos.forEach { ext ->
                                        Surface(
                                            color = chatColors.actionCard,
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, chatColors.divider)
                                        ) {
                                            Text(
                                                text = "${ext.artista} — ${ext.motivo}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = chatColors.actionCardText,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val shouldShowTokenSummary = !msg.tokenSummary.isNullOrBlank() && when (tokenDisplayMode) {
                        AiTokenDisplayMode.NEVER -> false
                        AiTokenDisplayMode.ON_TAP -> showTokensOnTap
                        AiTokenDisplayMode.ALWAYS -> true
                    }
                    if (shouldShowTokenSummary) {
                        Text(
                            text = msg.tokenSummary.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = secondaryTextColor,
                            modifier = Modifier.testTag("assistant_token_summary_text")
                        )
                    }

                    if (!msg.retryPromptText.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onRetry,
                            enabled = !isBusy,
                            border = BorderStroke(1.dp, chatColors.accent),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = chatColors.accent
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("assistant_retry_button")
                        ) {
                            Text("Reintentar")
                        }
                    }

                    if (chatStyle == AiChatStyle.COMPACT || useBubbleContainer) {
                        Text(
                            text = formatMessageTime(msg.timestampMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = secondaryTextColor,
                            modifier = Modifier.clickable(
                                enabled = !msg.tokenSummary.isNullOrBlank() && tokenDisplayMode == AiTokenDisplayMode.ON_TAP
                            ) {
                                showTokensOnTap = !showTokensOnTap
                            }
                        )
                    }

                    if (isLastAssistantMessage || showOlderActions) {
                        // Acciones discretas del mensaje (por defecto solo en el último mensaje de la IA)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.testTag("assistant_message_actions_row")
                        ) {
                            AiDiscreteActionIcon(
                                icon = AppIcon.COPY,
                                description = "Copiar mensaje",
                                tint = secondaryTextColor,
                                onClick = {
                                    copyTextToClipboard(context, msg.text)
                                    onCopyFeedback("Mensaje copiado.")
                                }
                            )
                            AiDiscreteActionIcon(
                                icon = AppIcon.OPEN_IN_BROWSER,
                                description = "Compartir respuesta",
                                tint = secondaryTextColor,
                                onClick = { sharePlainText(context, msg.text) }
                            )
                            if (isLastAssistantMessage && !isBusy) {
                                AiDiscreteActionIcon(
                                    icon = AppIcon.REFRESH,
                                    description = "Regenerar respuesta",
                                    tint = chatColors.accent,
                                    onClick = onRegenerate,
                                    modifier = Modifier.testTag("assistant_regenerate_button")
                                )
                            }
                            AiDiscreteActionIcon(
                                icon = AppIcon.MORE_HORIZ,
                                description = "Más acciones del mensaje",
                                tint = secondaryTextColor,
                                onClick = { showContextMenu = true }
                            )
                        }
                    }
                }
            }

            Box {
                val clickModifier = Modifier.combinedClickable(
                    onClick = {
                        if (revealedWordCount < tokens.size) {
                            skipTypingRequested = true
                        } else if (!msg.tokenSummary.isNullOrBlank() && tokenDisplayMode == AiTokenDisplayMode.ON_TAP) {
                            showTokensOnTap = !showTokensOnTap
                        }
                    },
                    onLongClick = {
                        if (!isLastAssistantMessage) showOlderActions = true
                        showContextMenu = true
                    }
                )

                if (useBubbleContainer) {
                    Surface(
                        color = chatColors.actionCard,
                        shape = RoundedCornerShape(
                            topStart = bubbleCorner,
                            topEnd = bubbleCorner,
                            bottomStart = (appearance.cornerRadiusDp / 3).coerceAtLeast(4).dp,
                            bottomEnd = bubbleCorner
                        ),
                        border = BorderStroke(1.dp, chatColors.divider),
                        modifier = Modifier
                            .fillMaxWidth(maxWidthFraction.coerceAtLeast(0.9f))
                            .then(clickModifier)
                    ) {
                        Box(modifier = Modifier.padding(12.dp)) {
                            bodyBlock()
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(clickModifier)
                            .padding(vertical = if (chatStyle == AiChatStyle.COMPACT) 2.dp else 4.dp)
                    ) {
                        bodyBlock()
                    }
                }

                AiMessageDropdownMenu(
                    expanded = showContextMenu,
                    onDismiss = { showContextMenu = false },
                    isUser = false,
                    isLastAssistantMessage = isLastAssistantMessage,
                    isLastUserMessage = false,
                    isBusy = isBusy,
                    canToggleTokens = !msg.tokenSummary.isNullOrBlank() && tokenDisplayMode == AiTokenDisplayMode.ON_TAP,
                    tokensVisible = showTokensOnTap,
                    onToggleTokens = { showTokensOnTap = !showTokensOnTap },
                    onCopy = {
                        copyTextToClipboard(context, msg.text)
                        onCopyFeedback("Mensaje copiado.")
                    },
                    onSelectText = { showSelectionDialog = true },
                    onShare = { sharePlainText(context, msg.text) },
                    onRegenerate = onRegenerate,
                    onEdit = {}
                )
            }
        }
    }

    if (showSelectionDialog) {
        AlertDialog(
            onDismissRequest = { showSelectionDialog = false },
            title = { Text("Seleccionar texto") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    SelectionContainer {
                        Text(
                            text = msg.text,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    copyTextToClipboard(context, msg.text)
                    onCopyFeedback("Texto copiado.")
                    showSelectionDialog = false
                }) {
                    Text("Copiar todo")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSelectionDialog = false }) {
                    Text("Cerrar")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiErrorCard(
    msg: AiChatMessage,
    isBusy: Boolean,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    onCopyDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val chatColors = LocalAiChatColors.current
    var showDetails by rememberSaveable(msg.id) { mutableStateOf(false) }

    Surface(
        color = chatColors.errorCardBackground,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, chatColors.errorAccent.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("assistant_error_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AppVectorIcon(
                    icon = AppIcon.WARNING,
                    contentDescription = null,
                    tint = chatColors.errorAccent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = msg.errorTitle ?: "No se pudo completar",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = chatColors.onErrorCard,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("assistant_error_dismiss_button")
                ) {
                    AppVectorIcon(
                        icon = AppIcon.CLOSE,
                        contentDescription = "Cerrar aviso de error",
                        tint = chatColors.onErrorCard.copy(alpha = 0.78f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Text(
                text = msg.text,
                style = MaterialTheme.typography.bodyMedium,
                color = chatColors.onErrorCard,
                modifier = Modifier.testTag("assistant_error_message")
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!msg.retryPromptText.isNullOrBlank()) {
                    FilledTonalButton(
                        onClick = onRetry,
                        enabled = !isBusy,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = chatColors.errorAccent.copy(alpha = 0.18f),
                            contentColor = chatColors.onErrorCard
                        ),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("assistant_retry_button")
                    ) {
                        Text("Reintentar")
                    }
                }
                if (msg.errorKind == AiErrorKind.INVALID_KEY) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        border = BorderStroke(1.dp, chatColors.errorAccent.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = chatColors.onErrorCard
                        ),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("assistant_error_open_settings_button")
                    ) {
                        Text("Abrir ajustes del Asistente")
                    }
                }
                if (!msg.technicalDetail.isNullOrBlank()) {
                    TextButton(
                        onClick = { showDetails = !showDetails },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("assistant_error_details_toggle")
                    ) {
                        Text(
                            text = if (showDetails) "Ocultar detalles" else "Detalles",
                            color = chatColors.onErrorCard.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showDetails && !msg.technicalDetail.isNullOrBlank()) {
                Surface(
                    color = chatColors.actionCard.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, chatColors.divider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                text = msg.technicalDetail.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = chatColors.onErrorCard.copy(alpha = 0.86f),
                                modifier = Modifier.testTag("assistant_error_details_text")
                            )
                        }
                        TextButton(
                            onClick = { onCopyDetail(msg.technicalDetail.orEmpty()) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("assistant_error_copy_details_button")
                        ) {
                            Text("Copiar detalle", color = chatColors.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiDiscreteActionIcon(
    icon: AppIcon,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        AppVectorIcon(
            icon = icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun AiMessageDropdownMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    isUser: Boolean,
    isLastAssistantMessage: Boolean,
    isLastUserMessage: Boolean,
    isBusy: Boolean,
    onCopy: () -> Unit,
    onSelectText: () -> Unit,
    onShare: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit,
    canToggleTokens: Boolean = false,
    tokensVisible: Boolean = false,
    onToggleTokens: () -> Unit = {}
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Copiar") },
            leadingIcon = { AppVectorIcon(AppIcon.COPY, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onCopy()
            }
        )
        DropdownMenuItem(
            text = { Text("Seleccionar texto") },
            leadingIcon = { AppVectorIcon(AppIcon.SELECT_ALL, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onSelectText()
            }
        )
        DropdownMenuItem(
            text = { Text("Compartir") },
            leadingIcon = { AppVectorIcon(AppIcon.OPEN_IN_BROWSER, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onShare()
            }
        )
        if (canToggleTokens) {
            DropdownMenuItem(
                text = { Text(if (tokensVisible) "Ocultar consumo" else "Ver consumo") },
                leadingIcon = { AppVectorIcon(AppIcon.INFO, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onToggleTokens()
                }
            )
        }
        if (!isUser && isLastAssistantMessage && !isBusy) {
            DropdownMenuItem(
                text = { Text("Regenerar") },
                leadingIcon = { AppVectorIcon(AppIcon.REFRESH, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onRegenerate()
                }
            )
        }
        if (isUser && isLastUserMessage && !isBusy) {
            DropdownMenuItem(
                text = { Text("Editar") },
                leadingIcon = { AppVectorIcon(AppIcon.EDIT, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onEdit()
                }
            )
        }
    }
}

@Composable
internal fun AiChatInputPill(
    value: String,
    onValueChange: (String) -> Unit,
    isBusy: Boolean,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chatColors = LocalAiChatColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(chatColors.bars.copy(alpha = 0.92f))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Surface(
            color = chatColors.inputField,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, chatColors.divider),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 40.dp)
                        .padding(vertical = 8.dp)
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = "Escribe un mensaje…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = chatColors.inputPlaceholder,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = chatColors.inputText),
                        cursorBrush = SolidColor(chatColors.accent),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (!isBusy && value.isNotBlank()) onSend()
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_input_field")
                    )
                }

                if (isBusy) {
                    FilledIconButton(
                        onClick = onCancel,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = chatColors.accent,
                            contentColor = chatColors.onAccent
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("assistant_cancel_button")
                    ) {
                        AppVectorIcon(AppIcon.STOP, contentDescription = "Detener respuesta")
                    }
                } else {
                    FilledIconButton(
                        onClick = onSend,
                        enabled = value.isNotBlank(),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = chatColors.accent,
                            contentColor = chatColors.onAccent,
                            disabledContainerColor = Color.Transparent,
                            disabledContentColor = chatColors.inputPlaceholder
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("assistant_send_button")
                    ) {
                        AppVectorIcon(AppIcon.SEND, contentDescription = "Enviar mensaje")
                    }
                }
            }
        }
    }
}

@Composable
internal fun AiScrollToBottomButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chatColors = LocalAiChatColors.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Surface(
            color = chatColors.bars,
            contentColor = chatColors.barsContent,
            shape = RoundedCornerShape(999.dp),
            shadowElevation = 4.dp,
            border = BorderStroke(1.dp, chatColors.divider),
            modifier = Modifier
                .clickable(onClick = onClick)
                .defaultMinSize(minHeight = 40.dp)
                .testTag("assistant_scroll_to_bottom_button")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                AppVectorIcon(
                    icon = AppIcon.ARROW_DOWN,
                    contentDescription = "Ir al final",
                    tint = chatColors.accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Ir al final",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = chatColors.barsContent
                )
            }
        }
    }
}

internal fun formatProcessDuration(durationMs: Long): String {
    val safeMs = durationMs.coerceAtLeast(0L)
    return when {
        safeMs < 1000L -> String.format(Locale("es", "ES"), "%.1f s", safeMs / 1000.0)
        safeMs < 60_000L -> {
            val sec = safeMs / 1000.0
            if (sec >= 10.0) "${sec.toInt()} s" else String.format(Locale("es", "ES"), "%.1f s", sec)
        }
        else -> {
            val mins = safeMs / 60_000L
            val secs = (safeMs % 60_000L) / 1000L
            "${mins}m ${secs}s"
        }
    }
}

internal fun formatDayHeader(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs <= 0L) return "Hoy"
    val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
    val calMsg = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val sameYear = calNow.get(Calendar.YEAR) == calMsg.get(Calendar.YEAR)
    val dayNow = calNow.get(Calendar.DAY_OF_YEAR)
    val dayMsg = calMsg.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayNow == dayMsg -> "Hoy"
        sameYear && dayNow - dayMsg == 1 -> "Ayer"
        else -> SimpleDateFormat("d MMM", Locale("es", "ES")).format(Date(timestampMs))
    }
}

internal fun sameCalendarDay(firstMs: Long, secondMs: Long): Boolean {
    if (firstMs <= 0L || secondMs <= 0L) return true
    val c1 = Calendar.getInstance().apply { timeInMillis = firstMs }
    val c2 = Calendar.getInstance().apply { timeInMillis = secondMs }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

private fun formatMessageTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
}

private fun splitWordsPreservingSpacing(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    return Regex("\\S+\\s*|\\s+").findAll(text).map { it.value }.toList()
}

private fun copyTextToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Asistente IA MuZicBit", text))
}

private fun sharePlainText(context: Context, text: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(sendIntent, "Compartir respuesta"))
    }
}
