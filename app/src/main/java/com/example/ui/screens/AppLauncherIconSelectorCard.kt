package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppIcon
import com.example.ui.icons.AppLauncherIconVariant
import com.example.ui.icons.AppVectorIcon

/**
 * Selector visual para alternar el icono de inicio de MuZicBit entre Oscuro (predeterminado) y Blanco.
 */
@Composable
internal fun AppLauncherIconSelectorCard(
    selectedVariant: AppLauncherIconVariant,
    onSelectVariant: (AppLauncherIconVariant) -> Unit
) {
    SettingsSectionCard(title = stringResource(R.string.appearance_app_icon_title)) {
        Text(
            text = stringResource(R.string.appearance_app_icon_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AppLauncherIconOptionTile(
                variant = AppLauncherIconVariant.DARK,
                label = stringResource(R.string.appearance_app_icon_dark),
                subtitle = stringResource(R.string.appearance_app_icon_default),
                isSelected = selectedVariant == AppLauncherIconVariant.DARK,
                onClick = { onSelectVariant(AppLauncherIconVariant.DARK) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("launcher_icon_dark_card")
            )
            AppLauncherIconOptionTile(
                variant = AppLauncherIconVariant.LIGHT,
                label = stringResource(R.string.appearance_app_icon_light),
                subtitle = null,
                isSelected = selectedVariant == AppLauncherIconVariant.LIGHT,
                onClick = { onSelectVariant(AppLauncherIconVariant.LIGHT) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("launcher_icon_light_card")
            )
        }

        Text(
            text = stringResource(R.string.appearance_app_icon_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AppLauncherIconOptionTile(
    variant: AppLauncherIconVariant,
    label: String,
    subtitle: String?,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(durationMillis = 180),
        label = "launcher_icon_border"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = tween(durationMillis = 180),
        label = "launcher_icon_container"
    )
    val tileShape = RoundedCornerShape(18.dp)
    val iconShape = RoundedCornerShape(16.dp)

    Surface(
        onClick = onClick,
        shape = tileShape,
        color = containerColor,
        modifier = modifier
            .heightIn(min = 136.dp)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = borderColor,
                shape = tileShape
            )
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Image(
                    painter = painterResource(id = variant.previewResId),
                    contentDescription = if (isSelected) {
                        stringResource(R.string.appearance_app_icon_selected_cd, label)
                    } else {
                        label
                    },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(iconShape)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                            shape = iconShape
                        )
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AppVectorIcon(
                    icon = if (isSelected) AppIcon.CHECK_CIRCLE else AppIcon.RADIO_UNCHECKED,
                    contentDescription = null,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = subtitle ?: " ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
