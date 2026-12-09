package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.dj.mix.MixOfflineRenderer
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import com.example.model.AppIcon
import com.example.model.MixTransitionEffect
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import com.example.model.Song
import com.example.model.TransitionPresetKind
import com.example.ui.components.DjBadgePill
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalRootHazeState
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.ZephyrModalBottomSheet
import com.example.ui.theme.currentZephyrGlassPolicy
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Editor visual de pares de transición (A -> B) para Playlists Mixeadas.
 * Reutiliza MixTransitionType, MixTransitionCurve, MixOfflineRenderer.computeCurveGains
 * y los análisis en caché de DjTrackAnalysis sin duplicar lógica de DSP.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaylistMixEditorSheet(
    playlist: PlaylistSummary,
    songs: List<Song>,
    transitions: List<PlaylistTransitionPair>,
    analyses: Map<String, DjTrackAnalysis>,
    isPreviewing: Boolean,
    onSavePair: (PlaylistTransitionPair) -> Unit,
    onApplyPresetToAll: (TransitionPresetKind) -> Unit,
    onApplyPairToAll: (PlaylistTransitionPair) -> Unit,
    onPreviewPair: (PlaylistTransitionPair) -> Unit,
    onStopPreview: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pairCount = (songs.size - 1).coerceAtLeast(0)
    var selectedPairIdx by remember(pairCount) { mutableIntStateOf(0) }
    val safeIdx = selectedPairIdx.coerceIn(0, (pairCount - 1).coerceAtLeast(0))

    val basePair = remember(safeIdx, songs, transitions, playlist.id) {
        if (pairCount <= 0) null
        else {
            val existing = transitions.firstOrNull { it.pairIndex == safeIdx }
            val a = songs[safeIdx]
            val b = songs[safeIdx + 1]
            existing ?: PlaylistTransitionPair(
                playlistId = playlist.id,
                pairIndex = safeIdx,
                fromSongId = a.id,
                toSongId = b.id
            )
        }
    }

    var editedPair by remember(basePair) { mutableStateOf(basePair) }
    val useSheetGlass = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.SHEET).isGlassVisualEnabled &&
        LocalRootHazeState.current != null

    ZephyrModalBottomSheet(
        onDismissRequest = {
            onStopPreview()
            onDismiss()
        },
        sheetState = sheetState,
        dragHandle = null
    ) {
        Scaffold(
            containerColor = if (useSheetGlass) Color.Transparent else MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Editor de mezcla",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = playlist.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                onStopPreview()
                                onDismiss()
                            },
                            modifier = Modifier.testTag("playlist_mix_editor_close")
                        ) {
                            AppVectorIcon(AppIcon.CLOSE, contentDescription = "Cerrar editor")
                        }
                    },
                    actions = {
                        val currentPair = editedPair
                        if (currentPair != null) {
                            TextButton(
                                onClick = {
                                    onApplyPairToAll(currentPair)
                                },
                                modifier = Modifier.testTag("playlist_mix_apply_all_button")
                            ) {
                                Text("Aplicar a todas")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (useSheetGlass) Color.Transparent else MaterialTheme.colorScheme.surface
                    )
                )
            }
        ) { innerPadding ->
            if (pairCount == 0 || editedPair == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp)
                ) {
                    Text(
                        text = "Añade al menos 2 canciones a la playlist para editar sus transiciones.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                return@Scaffold
            }

            val pair = editedPair!!
            val fromSong = songs[safeIdx]
            val toSong = songs[safeIdx + 1]
            val fromAnalysis = analyses[fromSong.uri]
            val toAnalysis = analyses[toSong.uri]
            val fromBpm = fromAnalysis?.bpm ?: 120f
            val toBpm = toAnalysis?.bpm ?: 120f
            val fromDurMs = (fromAnalysis?.durationMs ?: fromSong.durationMs).coerceAtLeast(4_000L)
            val toDurMs = (toAnalysis?.durationMs ?: toSong.durationMs).coerceAtLeast(4_000L)
            val resolvedMs = pair.resolvedDurationMs(fromBpm, toBpm, fromDurMs)
            val bpmRatio = if (fromBpm > 20f && toBpm > 20f) (fromBpm / toBpm).coerceIn(0.92f, 1.08f) else 1f

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Transiciones (${pairCount})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    for (idx in 0 until pairCount) {
                        val existing = transitions.firstOrNull { it.pairIndex == idx }
                        val labelType = (existing?.transitionType ?: MixTransitionType.CROSSFADE).label
                        FilterChip(
                            selected = idx == safeIdx,
                            onClick = {
                                onStopPreview()
                                selectedPairIdx = idx
                            },
                            label = { Text("${idx + 1} → ${idx + 2} ($labelType)") },
                            modifier = Modifier.testTag("playlist_mix_pair_chip_$idx")
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large,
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${fromSong.title}  →  ${toSong.title}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Saliente: %.1f BPM (%s)  •  Entrante: %.1f BPM (%s)",
                                        fromBpm,
                                        fromAnalysis?.musicalKey ?: "—",
                                        toBpm,
                                        toAnalysis?.musicalKey ?: "—"
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (pair.matchBpm && abs(bpmRatio - 1f) > 0.004f) {
                                DjBadgePill(text = String.format(Locale.US, "%.2f× BPM", bpmRatio))
                            }
                        }

                        DualWaveformOverlapCanvas(
                            fromPeaks = fromAnalysis?.waveformPeaks ?: FloatArray(64) { 0.45f },
                            toPeaks = toAnalysis?.waveformPeaks ?: FloatArray(64) { 0.45f },
                            pair = pair,
                            resolvedDurationMs = resolvedMs,
                            onAdjustDurationDelta = { deltaSec ->
                                if (pair.useBeats) {
                                    val nextBeats = (pair.beats + deltaSec * 2f).coerceIn(2f, 32f)
                                    editedPair = pair.copy(beats = nextBeats)
                                } else {
                                    val nextMs = (pair.durationMs + (deltaSec * 1000f).roundToInt())
                                        .coerceIn(500L, 24_000L)
                                    editedPair = pair.copy(durationMs = nextMs)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                                .testTag("playlist_mix_dual_waveform")
                        )

                        Text(
                            text = String.format(
                                Locale.US,
                                "Solapamiento: %.1f s (%d beats) • Arrastra horizontalmente la onda para ajustar",
                                resolvedMs / 1000.0,
                                pair.beats.roundToInt()
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Text("Presets rápidos", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TransitionPresetKind.entries.forEach { preset ->
                        OutlinedButton(
                            onClick = {
                                editedPair = pair.copy(
                                    transitionType = preset.type,
                                    transitionCurve = preset.curve,
                                    effectType = preset.effect,
                                    effectParam = preset.effectParam,
                                    durationMs = preset.durationMs,
                                    beats = preset.beats,
                                    useBeats = false,
                                    matchBpm = preset.matchBpm
                                )
                            },
                            modifier = Modifier.testTag("playlist_mix_preset_${preset.key}")
                        ) {
                            Text(preset.label)
                        }
                    }
                    FilledTonalButton(
                        onClick = { onApplyPresetToAll(TransitionPresetKind.SMOOTH) },
                        modifier = Modifier.testTag("playlist_mix_preset_all_smooth")
                    ) {
                        Text("Suave en todas")
                    }
                }

                HorizontalDivider()

                Text("Tipo de transición", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MixTransitionType.entries.forEach { tType ->
                        FilterChip(
                            selected = pair.transitionType == tType,
                            onClick = { editedPair = pair.copy(transitionType = tType) },
                            label = { Text(tType.label) }
                        )
                    }
                }

                Text("Efecto adicional", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MixTransitionEffect.entries.forEach { fx ->
                        FilterChip(
                            selected = pair.effectType == fx,
                            onClick = { editedPair = pair.copy(effectType = fx) },
                            label = { Text(fx.label) }
                        )
                    }
                }
                if (pair.effectType != MixTransitionEffect.NONE ||
                    pair.transitionType == MixTransitionType.FILTER ||
                    pair.transitionType == MixTransitionType.ECHO
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Intensidad de efecto", style = MaterialTheme.typography.bodySmall)
                        Text("${(pair.effectParam * 100f).roundToInt()}%", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = pair.effectParam.coerceIn(0f, 1f),
                        onValueChange = { editedPair = pair.copy(effectParam = it) },
                        valueRange = 0f..1f
                    )
                }

                Text("Curva de volumen", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MixTransitionCurve.entries.forEach { curve ->
                        FilterChip(
                            selected = pair.transitionCurve == curve,
                            onClick = { editedPair = pair.copy(transitionCurve = curve) },
                            label = { Text(curve.label) }
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Medir duración en beats", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = pair.useBeats,
                        onCheckedChange = { editedPair = pair.copy(useBeats = it) }
                    )
                }

                if (pair.useBeats) {
                    Text(
                        text = "Duración: ${pair.beats.roundToInt()} beats (~${String.format(Locale.US, "%.1f", resolvedMs / 1000.0)} s)",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = pair.beats.coerceIn(2f, 32f),
                        onValueChange = { editedPair = pair.copy(beats = it.roundToInt().toFloat()) },
                        valueRange = 2f..32f,
                        steps = 14
                    )
                } else {
                    Text(
                        text = "Duración: ${String.format(Locale.US, "%.1f", pair.durationMs / 1000.0)} s",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = (pair.durationMs / 1000f).coerceIn(0.5f, 24f),
                        onValueChange = { editedPair = pair.copy(durationMs = (it * 1000f).roundToInt().toLong()) },
                        valueRange = 0.5f..24f
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Igualar BPM (±8% máx.)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Ajusta suavemente el tempo de la pista entrante para evitar saltos bruscos",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = pair.matchBpm,
                        onCheckedChange = { editedPair = pair.copy(matchBpm = it) }
                    )
                }

                Text(
                    text = "Cue Out saliente: ${(pair.cueOutMs / 1000f).roundToInt()} s (0 = final de pista)",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = (pair.cueOutMs.coerceIn(0L, fromDurMs)).toFloat(),
                    onValueChange = { editedPair = pair.copy(cueOutMs = it.toLong()) },
                    valueRange = 0f..fromDurMs.toFloat()
                )

                Text(
                    text = "Cue In entrante: ${(pair.cueInMs / 1000f).roundToInt()} s",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = (pair.cueInMs.coerceIn(0L, (toDurMs * 0.45f).toLong().coerceAtLeast(1000L))).toFloat(),
                    onValueChange = { editedPair = pair.copy(cueInMs = it.toLong()) },
                    valueRange = 0f..(toDurMs * 0.45f).coerceAtLeast(1000f)
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            if (isPreviewing) onStopPreview() else onPreviewPair(pair)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("playlist_mix_preview_button")
                    ) {
                        AppVectorIcon(
                            icon = if (isPreviewing) AppIcon.STOP else AppIcon.PLAY,
                            contentDescription = null,
                            size = 18.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isPreviewing) "Parar" else "Probar")
                    }
                    Button(
                        onClick = { onSavePair(pair) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("playlist_mix_save_pair_button")
                    ) {
                        AppVectorIcon(AppIcon.SAVE, contentDescription = null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Guardar transición")
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun DualWaveformOverlapCanvas(
    fromPeaks: FloatArray,
    toPeaks: FloatArray,
    pair: PlaylistTransitionPair,
    resolvedDurationMs: Long,
    onAdjustDurationDelta: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val dividerColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        color = surfaceColor,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(pair.pairIndex, pair.useBeats) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        onAdjustDurationDelta(-dragAmount * 0.03f)
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val overlapFrac = (resolvedDurationMs.toFloat() / 24_000f).coerceIn(0.18f, 0.72f)
            val overlapStartX = w * (0.5f - overlapFrac * 0.5f)
            val overlapEndX = w * (0.5f + overlapFrac * 0.5f)
            val overlapWidth = (overlapEndX - overlapStartX).coerceAtLeast(16f)

            drawRect(
                color = primary.copy(alpha = 0.09f),
                topLeft = Offset(overlapStartX, 0f),
                size = Size(overlapWidth, h)
            )
            drawLine(
                color = dividerColor,
                start = Offset(0f, h * 0.5f),
                end = Offset(w, h * 0.5f),
                strokeWidth = 1.5f
            )

            val bars = 56
            val barW = (w / bars) * 0.55f
            val tailWindow = fromPeaks.takeLast(minOf(36, fromPeaks.size)).ifEmpty { listOf(0.4f) }
            val headWindow = toPeaks.take(minOf(36, toPeaks.size)).ifEmpty { listOf(0.4f) }

            for (i in 0 until bars) {
                val x = (i + 0.5f) * (w / bars)
                if (x <= overlapEndX) {
                    val outIdx = ((x / overlapEndX.coerceAtLeast(1f)) * (tailWindow.size - 1))
                        .roundToInt().coerceIn(0, tailWindow.lastIndex)
                    val pOut = if (x >= overlapStartX) ((x - overlapStartX) / overlapWidth).coerceIn(0f, 1f) else 0f
                    val gOut = MixOfflineRenderer.computeCurveGains(pOut, pair.transitionCurve, pair.transitionType).first
                    val ampOut = (tailWindow[outIdx] * (0.35f + 0.65f * gOut)).coerceIn(0.05f, 1f)
                    val barH = ampOut * h * 0.38f
                    drawLine(
                        color = primary.copy(alpha = 0.30f + 0.65f * gOut),
                        start = Offset(x, h * 0.30f - barH * 0.5f),
                        end = Offset(x, h * 0.30f + barH * 0.5f),
                        strokeWidth = barW,
                        cap = StrokeCap.Round
                    )
                }

                if (x >= overlapStartX) {
                    val inIdx = (((x - overlapStartX) / (w - overlapStartX).coerceAtLeast(1f)) * (headWindow.size - 1))
                        .roundToInt().coerceIn(0, headWindow.lastIndex)
                    val pIn = if (x <= overlapEndX) ((x - overlapStartX) / overlapWidth).coerceIn(0f, 1f) else 1f
                    val gIn = MixOfflineRenderer.computeCurveGains(pIn, pair.transitionCurve, pair.transitionType).second
                    val ampIn = (headWindow[inIdx] * (0.35f + 0.65f * gIn)).coerceIn(0.05f, 1f)
                    val barH = ampIn * h * 0.38f
                    drawLine(
                        color = tertiary.copy(alpha = 0.30f + 0.65f * gIn),
                        start = Offset(x, h * 0.72f - barH * 0.5f),
                        end = Offset(x, h * 0.72f + barH * 0.5f),
                        strokeWidth = barW,
                        cap = StrokeCap.Round
                    )
                }
            }

            val outPath = Path()
            val inPath = Path()
            val curveSteps = 32
            for (s in 0..curveSteps) {
                val p = s / curveSteps.toFloat()
                val x = overlapStartX + overlapWidth * p
                val (gOut, gIn) = MixOfflineRenderer.computeCurveGains(p, pair.transitionCurve, pair.transitionType)
                val yOut = h * 0.45f - (gOut * h * 0.35f)
                val yIn = h * 0.90f - (gIn * h * 0.35f)
                if (s == 0) {
                    outPath.moveTo(x, yOut)
                    inPath.moveTo(x, yIn)
                } else {
                    outPath.lineTo(x, yOut)
                    inPath.lineTo(x, yIn)
                }
            }
            drawPath(outPath, color = primary, style = Stroke(width = 3f, cap = StrokeCap.Round))
            drawPath(inPath, color = tertiary, style = Stroke(width = 3f, cap = StrokeCap.Round))
        }
    }
}
