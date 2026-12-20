package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.model.AppIcon
import com.example.navigation.LocalSectionNavigation
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalHapticsEnabled

/**
 * Botón visible de flecha "Volver" para las barras superiores de todas las secciones raíz
 * distintas de la Biblioteca.
 * - Toque corto: vuelve a la sección anterior del historial (o Biblioteca si no hay historial).
 * - Mantener presionado: lleva directo a la Biblioteca con tooltip "Ir a la Biblioteca".
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SectionBackButton(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    testTag: String = "section_back_button"
) {
    val sectionNav = LocalSectionNavigation.current
    if (!sectionNav.showBackButton) return

    val hapticsEnabled = LocalHapticsEnabled.current
    val haptic = LocalHapticFeedback.current
    val tooltipState = rememberTooltipState()

    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text("Mantén presionado: Ir a la Biblioteca")
            }
        },
        state = tooltipState,
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(48.dp)
                .clip(CircleShape)
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = "Volver a ${sectionNav.previousSectionLabel}",
                    onLongClickLabel = "Ir a la Biblioteca",
                    onClick = {
                        sectionNav.onBack()
                    },
                    onLongClick = {
                        if (hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        sectionNav.onGoHome()
                    }
                )
                .testTag(testTag)
        ) {
            AppVectorIcon(
                icon = AppIcon.ARROW_BACK,
                contentDescription = "Volver a ${sectionNav.previousSectionLabel}",
                tint = tint
            )
        }
    }
}
