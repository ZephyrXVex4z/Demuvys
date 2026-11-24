package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.experience.ExperienceMode
import com.example.experience.FeatureStability
import com.example.ui.components.StabilityBadge

/**
 * Selector inicial mostrado únicamente en el primer inicio de MuZicBit.
 * Ninguna tarjeta viene preseleccionada: el usuario elige activamente su experiencia y confirma.
 */
@Composable
fun ExperienceOnboardingScreen(
    onConfirmExperience: (ExperienceMode) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedMode by rememberSaveable { mutableStateOf<ExperienceMode?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center)
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "MuZicBit • Zephyr Hi-Res",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "100% Offline • 32-bit Float",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = "¿Cómo deseas usar MuZicBit?",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("onboarding_title")
                )

                Text(
                    text = "Todos los modos mantienen exactamente la misma calidad de audio Hi-Res sin pérdidas. Puedes cambiar de experiencia cuando quieras desde Ajustes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(2.dp))

                ExperienceOnboardingCard(
                    mode = ExperienceMode.SIMPLE,
                    selected = selectedMode == ExperienceMode.SIMPLE,
                    highlights = listOf("Reproducción Hi-Res", "Biblioteca limpia", "EQ básico"),
                    onSelect = { selectedMode = ExperienceMode.SIMPLE }
                )

                ExperienceOnboardingCard(
                    mode = ExperienceMode.ADVANCED,
                    selected = selectedMode == ExperienceMode.ADVANCED,
                    highlights = listOf("EQ 31 bandas + Limitador", "Personalización completa", "Backup JSON"),
                    onSelect = { selectedMode = ExperienceMode.ADVANCED }
                )

                ExperienceOnboardingCard(
                    mode = ExperienceMode.EXPERIMENTAL,
                    selected = selectedMode == ExperienceMode.EXPERIMENTAL,
                    highlights = listOf("Terminal y scripts .zx", "Zephyr Lab (LUFS / IR)", "Herramientas Dev"),
                    onSelect = { selectedMode = ExperienceMode.EXPERIMENTAL }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { selectedMode?.let(onConfirmExperience) },
                enabled = selectedMode != null,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("confirm_experience_button")
            ) {
                Text(
                    text = selectedMode?.let { "Confirmar: ${it.title}" }
                        ?: "Selecciona una opción para continuar",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExperienceOnboardingCard(
    mode: ExperienceMode,
    selected: Boolean,
    highlights: List<String>,
    onSelect: () -> Unit
) {
    val accentTint: Color
    val icon = when (mode) {
        ExperienceMode.SIMPLE -> {
            accentTint = MaterialTheme.colorScheme.primary
            Icons.Filled.MusicNote
        }
        ExperienceMode.ADVANCED -> {
            accentTint = MaterialTheme.colorScheme.secondary
            Icons.Filled.Tune
        }
        ExperienceMode.EXPERIMENTAL -> {
            accentTint = MaterialTheme.colorScheme.tertiary
            Icons.Filled.Science
        }
    }

    val containerColor by animateColorAsState(
        targetValue = when {
            selected && mode == ExperienceMode.EXPERIMENTAL -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
            selected && mode == ExperienceMode.ADVANCED -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            mode == ExperienceMode.EXPERIMENTAL -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f)
            mode == ExperienceMode.ADVANCED -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        label = "exp_card_bg"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (selected) 2.5.dp else 1.dp,
        animationSpec = spring(),
        label = "exp_card_border"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accentTint else MaterialTheme.colorScheme.outlineVariant,
        label = "exp_card_border_color"
    )

    val cardShape = when (mode) {
        ExperienceMode.SIMPLE -> RoundedCornerShape(22.dp)
        ExperienceMode.ADVANCED -> RoundedCornerShape(16.dp)
        ExperienceMode.EXPERIMENTAL -> RoundedCornerShape(10.dp)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(borderWidth, borderColor),
        shape = cardShape,
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 6.dp else 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .clickable(onClick = onSelect)
            .testTag("experience_card_${mode.key}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = accentTint.copy(alpha = 0.16f),
                    shape = if (mode == ExperienceMode.EXPERIMENTAL) RoundedCornerShape(8.dp) else CircleShape,
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = mode.title,
                            tint = accentTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = mode.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (mode == ExperienceMode.EXPERIMENTAL) {
                            StabilityBadge(FeatureStability.BETA)
                        }
                    }
                    Text(
                        text = mode.tagline,
                        style = MaterialTheme.typography.labelMedium,
                        color = accentTint,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Icon(
                    imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = if (selected) "${mode.title} seleccionado" else "Seleccionar ${mode.title}",
                    tint = if (selected) accentTint else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }

            Text(
                text = mode.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                highlights.forEach { tag ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
