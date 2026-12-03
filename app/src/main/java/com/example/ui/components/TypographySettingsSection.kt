package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.FontsourceApiClient
import com.example.data.remote.FontsourceCatalogSnapshot
import com.example.model.AppIcon
import com.example.model.FontCatalogSort
import com.example.model.FontDownloadState
import com.example.model.FontFamilyRecord
import com.example.model.FontIds
import com.example.model.FontOrigin
import com.example.model.FontZone
import com.example.model.FontsourceCatalogEntry
import com.example.model.FontsourceDetail
import com.example.model.TypographyPreset
import com.example.model.TypographySystemSettings
import com.example.model.ZoneTypographyStyle
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.ZephyrFontResolver
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private enum class TypographySectionTab(val label: String, val tag: String) {
    INSTALLED("Instaladas", "installed"),
    FONTSOURCE("Fontsource", "fontsource"),
    ZONES("Zonas y escala", "zones"),
    PRESETS("Presets y JSON", "presets")
}

private enum class InstalledFontFilter(val label: String) {
    ALL("Todas"),
    FAVORITES("Favoritas"),
    SYSTEM("Sistema"),
    BUILT_IN("Incluidas"),
    IMPORTED("Importadas"),
    DOWNLOADED("Descargadas")
}

/**
 * Sección principal de gestión de tipografías para Ajustes -> Temas y apariencia.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TypographySettingsSection(
    typography: TypographySystemSettings,
    installedFonts: List<FontFamilyRecord>,
    fontsourceCatalog: FontsourceCatalogSnapshot?,
    isCatalogLoading: Boolean,
    catalogError: String?,
    downloadState: FontDownloadState,
    fontFeedback: String?,
    canAdvancedFonts: Boolean,
    onDismissFeedback: () -> Unit,
    onImportLocalFonts: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRenameFont: (String, String) -> Unit,
    onDeleteFont: (String) -> Unit,
    onApplyFontToZone: (FontZone, FontFamilyRecord) -> Unit,
    onSetInternetSearchEnabled: (Boolean) -> Unit,
    onRefreshCatalog: () -> Unit,
    onLoadPreviewFile: suspend (fontId: String, subset: String, weight: Int, isVariable: Boolean) -> File?,
    onFetchFontDetail: suspend (String) -> FontsourceDetail?,
    onDownloadFont: (fontId: String, familyName: String, weights: List<Int>, includeItalic: Boolean, subset: String) -> Unit,
    onSetUseSameForAll: (Boolean) -> Unit,
    onUpdateZoneStyle: (FontZone, (ZoneTypographyStyle) -> ZoneTypographyStyle) -> Unit,
    onSetGlobalScalePercent: (Int) -> Unit,
    onSetFollowSystemFontScale: (Boolean) -> Unit,
    onApplyPreset: (TypographyPreset) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onExportTypographyJson: () -> Unit,
    onImportTypographyJson: () -> Unit,
    onResetTypography: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember(canAdvancedFonts) { mutableStateOf(TypographySectionTab.INSTALLED) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("typography_settings_section")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppVectorIcon(
                    icon = AppIcon.TYPOGRAPHY,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tipografía y Fuentes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${installedFonts.size} fuentes instaladas • Activa: ${typography.allStyle.fontName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!fontFeedback.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = fontFeedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissFeedback, modifier = Modifier.size(32.dp)) {
                            AppVectorIcon(AppIcon.CLOSE, contentDescription = "Cerrar aviso", size = 16.dp)
                        }
                    }
                }
            }

            if (downloadState.isDownloading) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = downloadState.statusMessage.ifBlank { "Descargando fuente..." },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LinearProgressIndicator(
                        progress = { downloadState.progress.coerceIn(0.05f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            val visibleTabs = remember(canAdvancedFonts) {
                if (canAdvancedFonts) TypographySectionTab.entries
                else listOf(TypographySectionTab.INSTALLED, TypographySectionTab.ZONES)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleTabs.forEach { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label) },
                        modifier = Modifier.testTag("font_tab_${tab.tag}")
                    )
                }
            }

            when (selectedTab) {
                TypographySectionTab.INSTALLED -> InstalledFontsTabContent(
                    typography = typography,
                    installedFonts = installedFonts,
                    canAdvancedFonts = canAdvancedFonts,
                    onImportLocalFonts = onImportLocalFonts,
                    onToggleFavorite = onToggleFavorite,
                    onRenameFont = onRenameFont,
                    onDeleteFont = onDeleteFont,
                    onApplyFontToZone = onApplyFontToZone,
                    onResetTypography = onResetTypography
                )

                TypographySectionTab.FONTSOURCE -> FontsourceCatalogTabContent(
                    internetEnabled = typography.internetSearchEnabled,
                    catalogSnapshot = fontsourceCatalog,
                    isLoading = isCatalogLoading,
                    error = catalogError,
                    onSetInternetEnabled = onSetInternetSearchEnabled,
                    onRefreshCatalog = onRefreshCatalog,
                    onLoadPreviewFile = onLoadPreviewFile,
                    onFetchFontDetail = onFetchFontDetail,
                    onDownloadFont = onDownloadFont
                )

                TypographySectionTab.ZONES -> TypographyZonesTabContent(
                    typography = typography,
                    installedFonts = installedFonts,
                    canAdvancedFonts = canAdvancedFonts,
                    onSetUseSameForAll = onSetUseSameForAll,
                    onApplyFontToZone = onApplyFontToZone,
                    onUpdateZoneStyle = onUpdateZoneStyle,
                    onSetGlobalScalePercent = onSetGlobalScalePercent,
                    onSetFollowSystemFontScale = onSetFollowSystemFontScale
                )

                TypographySectionTab.PRESETS -> TypographyPresetsTabContent(
                    typography = typography,
                    onApplyPreset = onApplyPreset,
                    onSaveCustomPreset = onSaveCustomPreset,
                    onDeleteCustomPreset = onDeleteCustomPreset,
                    onExportTypographyJson = onExportTypographyJson,
                    onImportTypographyJson = onImportTypographyJson,
                    onResetTypography = onResetTypography
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledFontsTabContent(
    typography: TypographySystemSettings,
    installedFonts: List<FontFamilyRecord>,
    canAdvancedFonts: Boolean,
    onImportLocalFonts: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRenameFont: (String, String) -> Unit,
    onDeleteFont: (String) -> Unit,
    onApplyFontToZone: (FontZone, FontFamilyRecord) -> Unit,
    onResetTypography: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(InstalledFontFilter.ALL) }
    var detailsTarget by remember { mutableStateOf<FontFamilyRecord?>(null) }
    var renameTarget by remember { mutableStateOf<FontFamilyRecord?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<FontFamilyRecord?>(null) }

    val filtered = remember(installedFonts, searchQuery, filter) {
        val q = searchQuery.trim().lowercase()
        installedFonts.filter { rec ->
            val matchesFilter = when (filter) {
                InstalledFontFilter.ALL -> true
                InstalledFontFilter.FAVORITES -> rec.isFavorite
                InstalledFontFilter.SYSTEM -> rec.origin == FontOrigin.SYSTEM
                InstalledFontFilter.BUILT_IN -> rec.origin == FontOrigin.BUILT_IN
                InstalledFontFilter.IMPORTED -> rec.origin == FontOrigin.IMPORTED
                InstalledFontFilter.DOWNLOADED -> rec.origin == FontOrigin.DOWNLOADED
            }
            val matchesQuery = q.isEmpty() ||
                rec.displayName.lowercase().contains(q) ||
                rec.familyName.lowercase().contains(q) ||
                rec.category.lowercase().contains(q)
            matchesFilter && matchesQuery
        }.sortedWith(
            compareByDescending<FontFamilyRecord> { it.id == FontIds.SYSTEM_DEFAULT }
                .thenByDescending { it.isFavorite }
                .thenBy { it.origin.ordinal }
                .thenBy { it.displayName.lowercase() }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = onImportLocalFonts,
                modifier = Modifier
                    .weight(1f)
                    .testTag("font_import_local_button")
            ) {
                AppVectorIcon(AppIcon.UPLOAD_FILE, contentDescription = null, size = 18.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Importar fuente")
            }
            OutlinedButton(onClick = onResetTypography) {
                Text("Sistema")
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Filtrar fuentes instaladas...") },
            leadingIcon = { AppVectorIcon(AppIcon.SEARCH, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        AppVectorIcon(AppIcon.CLOSE, contentDescription = "Limpiar")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("font_installed_search_input")
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            InstalledFontFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) }
                )
            }
        }

        if (filtered.isEmpty()) {
            Text(
                text = "Sin fuentes que coincidan con el filtro actual.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filtered.forEach { rec ->
                    InstalledFontCard(
                        record = rec,
                        isActiveGlobal = typography.allStyle.fontId == rec.id,
                        canAdvancedFonts = canAdvancedFonts,
                        onToggleFavorite = { onToggleFavorite(rec.id) },
                        onApplyToZone = { zone -> onApplyFontToZone(zone, rec) },
                        onShowDetails = { detailsTarget = rec },
                        onRename = {
                            renameTarget = rec
                            renameText = rec.displayName
                        },
                        onDelete = { deleteTarget = rec }
                    )
                }
            }
        }
    }

    detailsTarget?.let { rec ->
        AlertDialog(
            onDismissRequest = { detailsTarget = null },
            title = { Text(rec.displayName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Familia real: ${rec.familyName}", style = MaterialTheme.typography.bodySmall)
                    Text("Origen: ${rec.origin.label}", style = MaterialTheme.typography.bodySmall)
                    Text("Categoría: ${rec.category}", style = MaterialTheme.typography.bodySmall)
                    Text("Pesos: ${rec.supportsWeightRange()}", style = MaterialTheme.typography.bodySmall)
                    Text("Subsets: ${rec.subsets.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                    Text("Licencia: ${rec.licenseName}", style = MaterialTheme.typography.bodySmall)
                    if (rec.sizeBytes > 0L) {
                        Text("Tamaño en disco: ${formatFontBytes(rec.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (rec.createdAt > 0L) {
                        val dateStr = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(Date(rec.createdAt))
                        Text("Registrada: $dateStr", style = MaterialTheme.typography.bodySmall)
                    }
                    if (rec.sourceUrl.isNotBlank()) {
                        Text("Archivo/Origen: ${rec.sourceUrl}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsTarget = null }) { Text("Cerrar") }
            }
        )
    }

    renameTarget?.let { rec ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renombrar fuente") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Nombre visible") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameText.isNotBlank()) {
                            onRenameFont(rec.id, renameText.trim())
                            renameTarget = null
                        }
                    }
                ) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancelar") }
            }
        )
    }

    deleteTarget?.let { rec ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Eliminar fuente") },
            text = {
                Text(
                    "¿Eliminar '${rec.displayName}' y sus archivos locales? Las zonas que la usen volverán a la fuente predeterminada."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteFont(rec.id)
                        deleteTarget = null
                    }
                ) { Text("Eliminar") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun InstalledFontCard(
    record: FontFamilyRecord,
    isActiveGlobal: Boolean,
    canAdvancedFonts: Boolean,
    onToggleFavorite: () -> Unit,
    onApplyToZone: (FontZone) -> Unit,
    onShowDetails: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var showZoneMenu by remember { mutableStateOf(false) }
    val previewFamily = remember(record.id, record.variants) {
        ZephyrFontResolver.resolveFontFamily(record.id, 400)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isActiveGlobal) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (isActiveGlobal) 3.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("font_card_${record.id}")
            .clickable { onApplyToZone(FontZone.ALL) }
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = record.displayName,
                            fontFamily = previewFamily,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isActiveGlobal) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "ACTIVA",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = "${record.origin.label} • ${record.supportsWeightRange()} • ${record.licenseName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                    AppVectorIcon(
                        icon = AppIcon.STAR,
                        contentDescription = "Favorita",
                        tint = if (record.isFavorite) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        size = 18.dp
                    )
                }

                IconButton(onClick = onShowDetails, modifier = Modifier.size(36.dp)) {
                    AppVectorIcon(AppIcon.INFO, contentDescription = "Detalles", size = 18.dp)
                }
            }

            Text(
                text = "MuZicBit Hi-Res • 0123456789 Áéíóú",
                fontFamily = previewFamily,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(onClick = { onApplyToZone(FontZone.ALL) }) {
                    Text("Usar global")
                }
                if (canAdvancedFonts) {
                    TextButton(onClick = { showZoneMenu = true }) {
                        Text("Aplicar a zona")
                    }
                    DropdownMenu(expanded = showZoneMenu, onDismissRequest = { showZoneMenu = false }) {
                        FontZone.entries.forEach { zone ->
                            DropdownMenuItem(
                                text = { Text(zone.label) },
                                onClick = {
                                    showZoneMenu = false
                                    onApplyToZone(zone)
                                }
                            )
                        }
                    }
                }
                if (record.origin.isMutableByUser) {
                    IconButton(onClick = onRename, modifier = Modifier.size(34.dp)) {
                        AppVectorIcon(AppIcon.RENAME, contentDescription = "Renombrar", size = 17.dp)
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        AppVectorIcon(
                            AppIcon.DELETE,
                            contentDescription = "Eliminar",
                            tint = MaterialTheme.colorScheme.error,
                            size = 17.dp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FontsourceCatalogTabContent(
    internetEnabled: Boolean,
    catalogSnapshot: FontsourceCatalogSnapshot?,
    isLoading: Boolean,
    error: String?,
    onSetInternetEnabled: (Boolean) -> Unit,
    onRefreshCatalog: () -> Unit,
    onLoadPreviewFile: suspend (fontId: String, subset: String, weight: Int, isVariable: Boolean) -> File?,
    onFetchFontDetail: suspend (String) -> FontsourceDetail?,
    onDownloadFont: (fontId: String, familyName: String, weights: List<Int>, includeItalic: Boolean, subset: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("todas") }
    var selectedSubset by remember { mutableStateOf("todos") }
    var variableOnly by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(FontCatalogSort.ALPHABETICAL) }

    var downloadEntry by remember { mutableStateOf<FontsourceCatalogEntry?>(null) }
    var downloadDetail by remember { mutableStateOf<FontsourceDetail?>(null) }
    val selectedWeights = remember { mutableStateListOf<Int>() }
    var includeItalic by remember { mutableStateOf(false) }
    var downloadSubset by remember { mutableStateOf("latin") }

    val previewFamilies = remember { mutableStateOf<Map<String, FontFamily>>(emptyMap()) }
    var loadingPreviewId by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Buscar en internet (Fontsource)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (internetEnabled) {
                        "Catálogo público de Fontsource (TTF vía CDN jsDelivr, sin API key)"
                    } else {
                        "Desactivado (100% offline, 0 peticiones de red)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = internetEnabled,
                onCheckedChange = onSetInternetEnabled,
                modifier = Modifier.testTag("font_internet_search_switch")
            )
        }

        if (!internetEnabled && catalogSnapshot == null) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Activa el interruptor superior si deseas explorar y descargar fuentes abiertas de Fontsource para usarlas offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                val count = catalogSnapshot?.entries?.size ?: 0
                Text(
                    text = "$count fuentes en catálogo" + if (catalogSnapshot?.fromCache == true) " (caché)" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onRefreshCatalog,
                    enabled = internetEnabled && !isLoading
                ) {
                    Text(if (isLoading) "Cargando..." else "Actualizar")
                }
            }

            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Buscar fuente (ej: Roboto, Montserrat, JetBrains)...") },
                leadingIcon = { AppVectorIcon(AppIcon.SEARCH, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("font_online_search_input")
            )

            Text("Categoría y filtros", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("todas", "sans-serif", "serif", "display", "monospace", "handwriting").forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) }
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("todos", "latin", "latin-ext", "cyrillic", "greek").forEach { sub ->
                    FilterChip(
                        selected = selectedSubset == sub,
                        onClick = { selectedSubset = sub },
                        label = { Text("Subset: $sub") }
                    )
                }
                FilterChip(
                    selected = variableOnly,
                    onClick = { variableOnly = !variableOnly },
                    label = { Text("Solo variables") }
                )
                FontCatalogSort.entries.forEach { s ->
                    FilterChip(
                        selected = sort == s,
                        onClick = { sort = s },
                        label = { Text(s.label) }
                    )
                }
            }

            val entries = catalogSnapshot?.entries.orEmpty()
            val results = remember(entries, query, selectedCategory, selectedSubset, variableOnly, sort) {
                FontsourceApiClient.filterCatalog(
                    entries = entries,
                    query = query,
                    category = selectedCategory,
                    subset = selectedSubset,
                    variableOnly = variableOnly,
                    sort = sort
                ).take(40)
            }

            results.forEach { entry ->
                val liveFamily = previewFamilies.value[entry.id]
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.family,
                                    fontFamily = liveFamily ?: FontFamily.Default,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${entry.category} • ${entry.weights.size} pesos" +
                                        (if (entry.isVariable) " • Variable" else "") +
                                        " • ${entry.license}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (liveFamily != null) {
                            Text(
                                text = "The quick brown fox • MuZicBit 24-bit 0123456789",
                                fontFamily = liveFamily,
                                fontSize = 15.sp
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = internetEnabled && loadingPreviewId != entry.id,
                                onClick = {
                                    loadingPreviewId = entry.id
                                    scope.launch {
                                        val w = entry.weights.minByOrNull { kotlin.math.abs(it - 400) } ?: 400
                                        val sub = if (entry.subsets.contains("latin")) "latin" else entry.subsets.firstOrNull() ?: "latin"
                                        val file = onLoadPreviewFile(entry.id, sub, w, entry.isVariable)
                                        if (file != null) {
                                            val ff = ZephyrFontResolver.resolvePreviewFile(file)
                                            previewFamilies.value = previewFamilies.value + (entry.id to ff)
                                        }
                                        loadingPreviewId = null
                                    }
                                }
                            ) {
                                Text(
                                    when {
                                        loadingPreviewId == entry.id -> "Cargando..."
                                        liveFamily != null -> "Vista previa lista"
                                        else -> "Vista previa"
                                    }
                                )
                            }

                            Button(
                                enabled = internetEnabled,
                                onClick = {
                                    downloadEntry = entry
                                    downloadDetail = null
                                    selectedWeights.clear()
                                    val defaultW = listOf(400, 700).filter { it in entry.weights }
                                        .ifEmpty { listOf(entry.weights.firstOrNull() ?: 400) }
                                    selectedWeights.addAll(defaultW)
                                    includeItalic = false
                                    downloadSubset = if (entry.subsets.contains("latin")) "latin"
                                    else entry.subsets.firstOrNull() ?: "latin"
                                }
                            ) {
                                Text("Descargar")
                            }
                        }
                    }
                }
            }
        }
    }

    downloadEntry?.let { entry ->
        LaunchedEffect(entry.id) {
            downloadDetail = onFetchFontDetail(entry.id)
        }
        val availableWeights = downloadDetail?.weights ?: entry.weights
        val availableStyles = downloadDetail?.styles ?: entry.styles
        val licenseName = downloadDetail?.licenseName ?: entry.license

        AlertDialog(
            onDismissRequest = { downloadEntry = null },
            title = { Text("Descargar ${entry.family}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Licencia: $licenseName • Formato TTF offline",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text("Pesos a descargar:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        availableWeights.forEach { w ->
                            val checked = w in selectedWeights
                            FilterChip(
                                selected = checked,
                                onClick = {
                                    if (checked && selectedWeights.size > 1) {
                                        selectedWeights.remove(w)
                                    } else if (!checked) {
                                        selectedWeights.add(w)
                                    }
                                },
                                label = { Text("$w") }
                            )
                        }
                    }
                    if (availableStyles.contains("italic")) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = includeItalic, onCheckedChange = { includeItalic = it })
                            Text("Incluir variante cursiva (italic)", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDownloadFont(
                            entry.id,
                            entry.family,
                            selectedWeights.toList(),
                            includeItalic,
                            downloadSubset
                        )
                        downloadEntry = null
                    }
                ) { Text("Instalar offline") }
            },
            dismissButton = {
                TextButton(onClick = { downloadEntry = null }) { Text("Cancelar") }
            }
        )
    }
}

private fun formatFontBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> String.format(Locale.US, "%.2f MB", bytes / 1_048_576.0)
    bytes >= 1_024L -> String.format(Locale.US, "%.1f KB", bytes / 1_024.0)
    else -> "$bytes B"
}
