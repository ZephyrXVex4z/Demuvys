// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.model.AppIcon
import com.example.model.LicenseCatalog
import com.example.model.ThirdPartyNotice
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.rememberRestorableScrollState
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState

internal enum class AboutSubPage {
    NONE,
    PROPRIETARY_LICENSE,
    THIRD_PARTY_LICENSES
}

private enum class ThirdPartyFilter(val label: String) {
    ALL("Todas"),
    LIBRARIES("Librerías"),
    FONTS("Fuentes")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MuZicBitLicenseSubscreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val licenseText = remember(context) {
        LicenseCatalog.loadProprietaryLicenseText(context)
    }

    val scrollState = rememberRestorableScrollState("settings/proprietary-license")
    val hazeState = rememberHazeState()
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val isScrolled = scrollState.value > 8
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState, zIndex = 0f)
                .verticalScroll(scrollState)
                .padding(
                    top = topBarHeightDp + 10.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = maxOf(120.dp, bottomOverlayPadding + 24.dp)
                )
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "MuZicBit v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("license_header_version")
                    )
                    Text(
                        text = stringResource(R.string.credits_maker),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.credits_copyright),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = licenseText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(16.dp)
                        .testTag("proprietary_license_body")
                )
            }
        }

        val topBarGlassActive = isScrolled && barPolicy.isGlassVisualEnabled
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.about_proprietary_license),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("proprietary_license_back_button")
                ) {
                    AppVectorIcon(AppIcon.ARROW_BACK, contentDescription = "Volver a Acerca de")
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
                    isActive = topBarGlassActive,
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ThirdPartyLicensesSubscreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ThirdPartyFilter.ALL) }
    var expandedIds by rememberSaveable { mutableStateOf(setOf<String>()) }

    val visibleNotices = remember(searchQuery, filter) {
        val base = when (filter) {
            ThirdPartyFilter.ALL -> LicenseCatalog.allThirdPartyNotices
            ThirdPartyFilter.LIBRARIES -> LicenseCatalog.libraryNotices
            ThirdPartyFilter.FONTS -> LicenseCatalog.fontNotices
        }
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) base
        else base.filter { notice ->
            notice.name.lowercase().contains(q) ||
                notice.licenseName.lowercase().contains(q) ||
                notice.category.lowercase().contains(q) ||
                notice.version.lowercase().contains(q)
        }
    }

    val listState = rememberRestorableLazyListState(
        screenKey = "settings/third-party-licenses",
        itemCount = 1 + visibleNotices.size,
        findIndexByKey = { key ->
            if (key == "header_controls") 0
            else visibleNotices.indexOfFirst { it.id == key }.takeIf { it >= 0 }?.let { it + 1 }
        }
    )
    val hazeState = rememberHazeState()
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8
        }
    }
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topBarHeightDp + 8.dp,
                bottom = maxOf(120.dp, bottomOverlayPadding + 24.dp)
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState, zIndex = 0f)
                .testTag("third_party_licenses_list")
        ) {
            item(key = "header_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Componentes, bibliotecas y tipografías incluidas en MuZicBit v${BuildConfig.VERSION_NAME} (consulta 100% offline).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        label = { Text("Buscar librería o licencia") },
                        leadingIcon = {
                            AppVectorIcon(AppIcon.SEARCH, contentDescription = null, size = 18.dp)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    AppVectorIcon(AppIcon.CLOSE, contentDescription = "Limpiar búsqueda", size = 18.dp)
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("third_party_search_input")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ThirdPartyFilter.entries.forEach { option ->
                            FilterChip(
                                selected = filter == option,
                                onClick = { filter = option },
                                label = { Text(option.label) },
                                modifier = Modifier.testTag("third_party_filter_${option.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            items(visibleNotices, key = { it.id }, contentType = { "third_party_notice_card" }) { notice ->
                val isExpanded = notice.id in expandedIds
                ThirdPartyLicenseCard(
                    notice = notice,
                    expanded = isExpanded,
                    onToggle = {
                        expandedIds = if (isExpanded) expandedIds - notice.id else expandedIds + notice.id
                    }
                )
            }
        }

        val topBarGlassActive = isScrolled && barPolicy.isGlassVisualEnabled
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.about_third_party_licenses),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("third_party_licenses_back_button")
                ) {
                    AppVectorIcon(AppIcon.ARROW_BACK, contentDescription = "Volver a Acerca de")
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
                    isActive = topBarGlassActive,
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

@Composable
private fun ThirdPartyLicenseCard(
    notice: ThirdPartyNotice,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Card(
        onClick = onToggle,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("third_party_card_${notice.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = notice.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${notice.category} • v${notice.version}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = notice.licenseName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                AppVectorIcon(
                    icon = if (expanded) AppIcon.EXPAND_LESS else AppIcon.EXPAND_MORE,
                    contentDescription = if (expanded) "Contraer licencia" else "Ver texto de licencia",
                    size = 20.dp
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider()
                    Text(
                        text = "Titular: ${notice.copyrightOwner}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = notice.licenseText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun FirstLaunchLicenseDialog(
    onAccept: () -> Unit
) {
    val context = LocalContext.current
    val licenseText = remember(context) {
        LicenseCatalog.loadProprietaryLicenseText(context)
    }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        icon = {
            AppVectorIcon(
                icon = AppIcon.GAVEL,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.about_proprietary_license),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${stringResource(R.string.credits_maker)} • ${stringResource(R.string.credits_copyright)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = licenseText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("first_launch_license_text")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onAccept,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("first_launch_license_accept_button")
            ) {
                AppVectorIcon(AppIcon.CHECK_CIRCLE, contentDescription = null, size = 18.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.license_accept_button))
            }
        }
    )
}
