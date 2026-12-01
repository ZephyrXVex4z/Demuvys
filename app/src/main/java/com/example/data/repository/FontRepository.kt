package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.db.FontDao
import com.example.data.db.FontFamilyEntity
import com.example.data.db.FontVariantEntity
import com.example.data.db.ZephyrDatabase
import com.example.data.fonts.FontFileParser
import com.example.data.fonts.FontParseResult
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.FontsourceApiClient
import com.example.data.remote.FontsourceCatalogSnapshot
import com.example.model.BuiltInFontCatalog
import com.example.model.DefaultTypographyPresets
import com.example.model.FontDownloadState
import com.example.model.FontFamilyRecord
import com.example.model.FontIds
import com.example.model.FontOrigin
import com.example.model.FontVariantInfo
import com.example.model.FontZone
import com.example.model.FontsourceDetail
import com.example.model.TypographyPreset
import com.example.model.TypographySettingsCodec
import com.example.model.TypographySystemSettings
import com.example.model.ZoneColorMode
import com.example.model.ZoneTypographyStyle
import com.example.ui.theme.ZephyrFontResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class FontImportBatchReport(
    val importedFamilies: List<FontFamilyRecord>,
    val failures: List<String>
) {
    val summaryMessage: String
        get() = when {
            importedFamilies.isNotEmpty() && failures.isEmpty() -> {
                if (importedFamilies.size == 1) {
                    "Fuente '${importedFamilies.first().displayName}' importada correctamente."
                } else {
                    "${importedFamilies.size} familias tipográficas importadas."
                }
            }
            importedFamilies.isNotEmpty() && failures.isNotEmpty() -> {
                "Importadas ${importedFamilies.size}, con ${failures.size} error(es): ${failures.first()}"
            }
            failures.isNotEmpty() -> failures.first()
            else -> "No se seleccionaron archivos de fuente."
        }
}

/**
 * Gestor centralizado del sistema de fuentes tipográficas en MuZicBit:
 * - Room (Sistema, Incluidas, Importadas, Descargadas)
 * - Importación local por SAF con validación OpenType/TrueType
 * - Buscador opcional de Fontsource + descargas TTF offline
 * - Aplicación por zonas, presets y paquetes JSON
 */
class FontRepository(
    private val context: Context,
    private val fontDao: FontDao,
    private val settingsRepository: SettingsRepository,
    private val fontsourceApiClient: FontsourceApiClient
) {
    private val importedDir = File(context.filesDir, "fonts/imported")
    private val downloadedDir = File(context.filesDir, "fonts/downloaded")
    private val previewDir = File(context.cacheDir, "font_previews")

    private val _catalogSnapshot = MutableStateFlow(fontsourceApiClient.readCachedCatalog())
    val catalogSnapshot: StateFlow<FontsourceCatalogSnapshot?> = _catalogSnapshot.asStateFlow()

    private val _isCatalogLoading = MutableStateFlow(false)
    val isCatalogLoading: StateFlow<Boolean> = _isCatalogLoading.asStateFlow()

    private val _catalogError = MutableStateFlow<String?>(null)
    val catalogError: StateFlow<String?> = _catalogError.asStateFlow()

    private val _downloadState = MutableStateFlow(FontDownloadState())
    val downloadState: StateFlow<FontDownloadState> = _downloadState.asStateFlow()

    private val _safImportRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val safImportRequests: SharedFlow<Unit> = _safImportRequests.asSharedFlow()

    fun observeAllFonts(): Flow<List<FontFamilyRecord>> =
        fontDao.observeAllWithVariants()
            .map { rows -> rows.map { it.family.toDomain(it.variants) } }
            .onEach { ZephyrFontResolver.updateCatalog(it) }

    suspend fun ensureSeeded(): List<FontFamilyRecord> = withContext(Dispatchers.IO) {
        ZephyrDatabase.ensureBuiltInFontsSeeded(fontDao)
        val all = getAllFontsSnapshot()
        ZephyrFontResolver.updateCatalog(all)
        all
    }

    suspend fun getAllFontsSnapshot(): List<FontFamilyRecord> = withContext(Dispatchers.IO) {
        ZephyrDatabase.ensureBuiltInFontsSeeded(fontDao)
        fontDao.getAllWithVariantsSnapshot().map { it.family.toDomain(it.variants) }
    }

    suspend fun findFontByNameOrId(query: String): FontFamilyRecord? {
        val clean = query.trim().removeSurrounding("\"").removeSurrounding("'")
        if (clean.isEmpty()) return null
        val all = getAllFontsSnapshot()
        return all.find { it.id.equals(clean, ignoreCase = true) }
            ?: all.find { it.displayName.equals(clean, ignoreCase = true) }
            ?: all.find { it.familyName.equals(clean, ignoreCase = true) }
            ?: all.find { it.displayName.contains(clean, ignoreCase = true) }
    }

    fun requestSafFontPickerFromTerminal() {
        _safImportRequests.tryEmit(Unit)
    }

    suspend fun toggleFavorite(fontId: String): Boolean = withContext(Dispatchers.IO) {
        val current = fontDao.getFamilyById(fontId) ?: return@withContext false
        val next = !current.isFavorite
        fontDao.setFavorite(fontId, next)
        next
    }

    suspend fun renameFont(fontId: String, newName: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = newName.trim()
        if (clean.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("El nombre no puede estar vacío."))
        }
        val entity = fontDao.getFamilyById(fontId)
            ?: return@withContext Result.failure(IllegalArgumentException("Fuente no encontrada."))
        if (!FontOrigin.fromKey(entity.originKey).isMutableByUser) {
            return@withContext Result.failure(IllegalStateException("Solo se pueden renombrar fuentes importadas o descargadas."))
        }
        fontDao.renameFamily(fontId, clean)
        // Actualizar nombre visible en zonas que usen esta fuente
        settingsRepository.updateTypographySettings { typ ->
            val updatedAll = if (typ.allStyle.fontId == fontId) typ.allStyle.copy(fontName = clean) else typ.allStyle
            val updatedZones = typ.zoneStyles.mapValues { (_, st) ->
                if (st.fontId == fontId) st.copy(fontName = clean) else st
            }
            typ.copy(allStyle = updatedAll, zoneStyles = updatedZones)
        }
        ZephyrFontResolver.invalidateFont(fontId)
        Result.success(clean)
    }

    suspend fun deleteFont(fontId: String): Result<String> = withContext(Dispatchers.IO) {
        val withVariants = fontDao.getWithVariantsById(fontId)
            ?: return@withContext Result.failure(IllegalArgumentException("Fuente no encontrada."))
        val origin = FontOrigin.fromKey(withVariants.family.originKey)
        if (!origin.isMutableByUser) {
            return@withContext Result.failure(IllegalStateException("Las fuentes del sistema o incluidas no se pueden eliminar."))
        }

        val pathsToDelete = withVariants.variants.mapNotNull { it.filePath }.distinct()
        val folders = pathsToDelete.mapNotNull { File(it).parentFile }.distinct()
        pathsToDelete.forEach { path -> runCatching { File(path).delete() } }
        folders.forEach { dir ->
            if (dir.exists() && dir.isDirectory && (dir.listFiles()?.isEmpty() == true)) {
                runCatching { dir.delete() }
            }
        }

        fontDao.deleteFamilyById(fontId)
        ZephyrFontResolver.invalidateFont(fontId)

        // Revertir cualquier zona que usara la fuente eliminada hacia la fuente del sistema
        settingsRepository.updateTypographySettings { typ ->
            val nextAll = if (typ.allStyle.fontId == fontId) {
                typ.allStyle.copy(fontId = FontIds.SYSTEM_DEFAULT, fontName = "Fuente del sistema")
            } else typ.allStyle
            val nextZones = typ.zoneStyles.mapValues { (zone, st) ->
                if (st.fontId == fontId) {
                    st.copy(fontId = zone.defaultFontId, fontName = zone.defaultFontName)
                } else st
            }
            typ.copy(allStyle = nextAll, zoneStyles = nextZones)
        }
        ZephyrFontResolver.updateCatalog(getAllFontsSnapshot())
        Result.success("Fuente '${withVariants.family.displayName}' eliminada.")
    }

    /**
     * Importa múltiples archivos .ttf / .otf / .ttc elegidos desde el selector SAF.
     * Valida firma binaria y Typeface antes de registrarlos y agruparlos por familia en Room.
     */
    suspend fun importLocalFonts(uris: List<Uri>): FontImportBatchReport = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext FontImportBatchReport(emptyList(), emptyList())
        ZephyrDatabase.ensureBuiltInFontsSeeded(fontDao)

        val imported = mutableMapOf<String, FontFamilyRecord>()
        val failures = mutableListOf<String>()

        for (uri in uris) {
            val fileName = resolveUriDisplayName(uri) ?: "fuente_${System.currentTimeMillis()}.ttf"
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("ttf", "otf", "ttc")) {
                failures += "'$fileName': formato no admitido (usa .ttf, .otf o .ttc)."
                continue
            }

            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val data = input.readBytes()
                    if (data.size.toLong() > FontFileParser.MAX_FONT_FILE_BYTES) {
                        throw IllegalArgumentException("supera el máximo permitido de 25 MB")
                    }
                    data
                } ?: throw IllegalStateException("no se pudo abrir el archivo")
            }.getOrElse { err ->
                failures += "'$fileName': ${err.message ?: "error de lectura"}"
                continue
            }

            val tempFile = File(context.cacheDir, "import_probe_${System.nanoTime()}.$ext")
            try {
                tempFile.writeBytes(bytes)
                when (val parse = FontFileParser.inspectFile(tempFile, fileName, verifyAndroidTypeface = true)) {
                    is FontParseResult.Invalid -> {
                        failures += parse.reason
                    }
                    is FontParseResult.Success -> {
                        val meta = parse.metadata
                        val slug = slugify(meta.familyName)
                        val familyId = FontIds.importedId(slug)
                        val familyFolder = File(importedDir, slug).apply { mkdirs() }
                        val safeVariantName = buildString {
                            append(slug)
                            append("_w").append(meta.weight)
                            if (meta.isItalic) append("_italic")
                            append('.').append(ext)
                        }
                        val destFile = File(familyFolder, safeVariantName)
                        tempFile.copyTo(destFile, overwrite = true)

                        val existing = fontDao.getWithVariantsById(familyId)
                        val now = System.currentTimeMillis()
                        val existingVariants = existing?.variants?.map { it.toDomain() }.orEmpty()
                            .filterNot { it.weight == meta.weight && it.isItalic == meta.isItalic && it.filePath == destFile.absolutePath }
                        val newVariant = FontVariantInfo(
                            familyId = familyId,
                            weight = meta.weight,
                            isItalic = meta.isItalic,
                            subset = "local",
                            filePath = destFile.absolutePath,
                            sizeBytes = destFile.length()
                        )
                        val allVariants = existingVariants + newVariant
                        val allWeights = allVariants.map { it.weight }.distinct().sorted()
                        val totalSize = allVariants.sumOf { it.sizeBytes }
                        val record = FontFamilyRecord(
                            id = familyId,
                            displayName = existing?.family?.displayName ?: meta.familyName,
                            familyName = meta.familyName,
                            origin = FontOrigin.IMPORTED,
                            category = if (meta.familyName.contains("mono", ignoreCase = true) ||
                                meta.familyName.contains("code", ignoreCase = true)
                            ) "monospace" else "sans-serif",
                            subsets = listOf("local"),
                            weights = allWeights,
                            supportsItalic = allVariants.any { it.isItalic },
                            isVariable = meta.isVariable || (existing?.family?.isVariable == true),
                            axes = meta.axes.ifEmpty {
                                existing?.let { TypographySettingsCodec.decodeAxes(it.family.axesJson) }.orEmpty()
                            },
                            isFavorite = existing?.family?.isFavorite ?: false,
                            createdAt = existing?.family?.createdAt ?: now,
                            sizeBytes = totalSize,
                            sourceUrl = fileName,
                            licenseName = meta.licenseText,
                            licenseUrl = "",
                            variants = allVariants
                        )

                        fontDao.upsertFamily(FontFamilyEntity.fromDomain(record))
                        fontDao.deleteVariantsForFamily(familyId)
                        fontDao.insertVariants(allVariants.map { FontVariantEntity.fromDomain(it) })
                        ZephyrFontResolver.invalidateFont(familyId)
                        imported[familyId] = record
                    }
                }
            } finally {
                runCatching { tempFile.delete() }
            }
        }

        ZephyrFontResolver.updateCatalog(getAllFontsSnapshot())
        FontImportBatchReport(
            importedFamilies = imported.values.toList(),
            failures = failures
        )
    }

    /**
     * Consulta o actualiza el catálogo de Fontsource únicamente si la búsqueda online está activada
     * o devuelve la caché local si existe.
     */
    suspend fun loadInternetCatalog(forceRefresh: Boolean = false): Result<FontsourceCatalogSnapshot> {
        val allowed = settingsRepository.getCurrentSettings().typography.internetSearchEnabled
        _isCatalogLoading.value = true
        _catalogError.value = null
        val result = fontsourceApiClient.fetchCatalog(forceRefresh = forceRefresh, allowNetwork = allowed)
        _isCatalogLoading.value = false
        result.fold(
            onSuccess = { snap ->
                _catalogSnapshot.value = snap
                _catalogError.value = null
            },
            onFailure = { err ->
                _catalogError.value = err.message ?: "No se pudo consultar el catálogo online."
            }
        )
        return result
    }

    suspend fun fetchInternetFontDetail(fontId: String): Result<FontsourceDetail> {
        val allowed = settingsRepository.getCurrentSettings().typography.internetSearchEnabled
        return fontsourceApiClient.fetchFontDetail(fontId = fontId, allowNetwork = allowed)
    }

    /**
     * Descarga temporalmente un TTF para vista previa en vivo en el buscador antes de instalarlo.
     */
    suspend fun getOrDownloadPreviewFile(
        fontId: String,
        subset: String = "latin",
        weight: Int = 400,
        isVariable: Boolean = false
    ): Result<File> = withContext(Dispatchers.IO) {
        val previewFile = File(previewDir, "${fontId}_$weight.ttf")
        if (previewFile.exists() && previewFile.length() > 64L) {
            return@withContext Result.success(previewFile)
        }
        val allowed = settingsRepository.getCurrentSettings().typography.internetSearchEnabled
        fontsourceApiClient.downloadTtfFile(
            fontId = fontId,
            subset = subset,
            weight = weight,
            style = "normal",
            isVariable = isVariable,
            destFile = previewFile,
            allowNetwork = allowed
        )
    }

    /**
     * Descarga y registra en Room las variantes TTF seleccionadas de Fontsource para uso 100% offline.
     */
    suspend fun downloadInternetFont(
        fontId: String,
        familyDisplayName: String? = null,
        weights: List<Int> = listOf(400, 700),
        includeItalic: Boolean = false,
        subset: String = "latin"
    ): Result<FontFamilyRecord> = withContext(Dispatchers.IO) {
        val allowed = settingsRepository.getCurrentSettings().typography.internetSearchEnabled
        if (!allowed) {
            return@withContext Result.failure(
                IllegalStateException("Activa \"Buscar en internet (Fontsource)\" para descargar fuentes.")
            )
        }
        ZephyrDatabase.ensureBuiltInFontsSeeded(fontDao)

        val cleanId = fontId.trim().lowercase()
        _downloadState.value = FontDownloadState(
            fontId = cleanId,
            familyName = familyDisplayName ?: cleanId,
            isDownloading = true,
            progress = 0.05f,
            statusMessage = "Consultando variantes en Fontsource..."
        )

        val detail = fontsourceApiClient.fetchFontDetail(cleanId, allowNetwork = true).getOrElse { err ->
            _downloadState.value = FontDownloadState()
            return@withContext Result.failure(err)
        }

        val targetWeights = weights.filter { it in detail.weights }
            .ifEmpty { listOf(detail.weights.minByOrNull { kotlin.math.abs(it - 400) } ?: 400) }
        val targetStyles = if (includeItalic && detail.styles.contains("italic")) {
            listOf("normal", "italic")
        } else {
            listOf("normal")
        }
        val effectiveSubset = if (detail.subsets.contains(subset)) subset else detail.subsets.firstOrNull() ?: "latin"

        val roomFamilyId = FontIds.downloadedId(detail.id)
        val familyFolder = File(downloadedDir, detail.id).apply { mkdirs() }
        val existingVariants = fontDao.getWithVariantsById(roomFamilyId)?.variants?.map { it.toDomain() }
            .orEmpty()
            .toMutableList()

        val downloadQueue = if (detail.isVariable && targetWeights.size <= 1 && !includeItalic) {
            listOf((targetWeights.firstOrNull() ?: 400) to "normal")
        } else {
            targetWeights.flatMap { w -> targetStyles.map { st -> w to st } }
        }

        var downloadedAny = false
        var lastError: Throwable? = null
        downloadQueue.forEachIndexed { idx, (w, styleStr) ->
            _downloadState.value = FontDownloadState(
                fontId = detail.id,
                familyName = detail.family,
                isDownloading = true,
                progress = ((idx + 0.3f) / downloadQueue.size.coerceAtLeast(1)).coerceIn(0.1f, 0.92f),
                statusMessage = "Descargando ${detail.family} ($w $styleStr)..."
            )
            val fileName = "${detail.id}_${effectiveSubset}_${w}_$styleStr.ttf"
            val destFile = File(familyFolder, fileName)
            val dl = fontsourceApiClient.downloadTtfFile(
                fontId = detail.id,
                subset = effectiveSubset,
                weight = w,
                style = styleStr,
                isVariable = detail.isVariable,
                destFile = destFile,
                allowNetwork = true
            )
            dl.onSuccess { file ->
                val parse = FontFileParser.inspectFile(file, fileName, verifyAndroidTypeface = false)
                if (parse is FontParseResult.Success) {
                    downloadedAny = true
                    existingVariants.removeAll { it.weight == w && it.isItalic == (styleStr == "italic") && it.subset == effectiveSubset }
                    existingVariants += FontVariantInfo(
                        familyId = roomFamilyId,
                        weight = w,
                        isItalic = styleStr == "italic",
                        subset = effectiveSubset,
                        filePath = file.absolutePath,
                        sizeBytes = file.length()
                    )
                } else if (parse is FontParseResult.Invalid) {
                    lastError = IllegalStateException(parse.reason)
                    runCatching { file.delete() }
                }
            }.onFailure { err ->
                lastError = err
            }
        }

        if (!downloadedAny) {
            _downloadState.value = FontDownloadState()
            return@withContext Result.failure(
                lastError ?: IllegalStateException("No se pudo descargar ninguna variante TTF de ${detail.family}.")
            )
        }

        val firstFile = existingVariants.firstNotNullOfOrNull { it.filePath?.let(::File) }
        val inspectedAxes = firstFile?.let { f ->
            (FontFileParser.inspectFile(f, f.name, verifyAndroidTypeface = false) as? FontParseResult.Success)?.metadata?.axes
        }.orEmpty()

        val existingFamily = fontDao.getFamilyById(roomFamilyId)
        val record = FontFamilyRecord(
            id = roomFamilyId,
            displayName = existingFamily?.displayName ?: detail.family,
            familyName = detail.family,
            origin = FontOrigin.DOWNLOADED,
            category = detail.category,
            subsets = detail.subsets,
            weights = existingVariants.map { it.weight }.distinct().sorted(),
            supportsItalic = existingVariants.any { it.isItalic },
            isVariable = detail.isVariable || inspectedAxes.isNotEmpty(),
            axes = inspectedAxes,
            isFavorite = existingFamily?.isFavorite ?: false,
            createdAt = existingFamily?.createdAt ?: System.currentTimeMillis(),
            sizeBytes = existingVariants.sumOf { it.sizeBytes },
            sourceUrl = "https://fontsource.org/fonts/${detail.id}",
            licenseName = detail.licenseName,
            licenseUrl = detail.licenseUrl,
            variants = existingVariants
        )

        fontDao.upsertFamily(FontFamilyEntity.fromDomain(record))
        fontDao.deleteVariantsForFamily(roomFamilyId)
        fontDao.insertVariants(existingVariants.map { FontVariantEntity.fromDomain(it) })
        ZephyrFontResolver.invalidateFont(roomFamilyId)
        ZephyrFontResolver.updateCatalog(getAllFontsSnapshot())

        _downloadState.value = FontDownloadState(
            fontId = detail.id,
            familyName = detail.family,
            isDownloading = false,
            progress = 1f,
            statusMessage = "${detail.family} descargada offline."
        )
        Result.success(record)
    }

    // ==========================================
    // Aplicación de zonas, presets y paquetes JSON
    // ==========================================

    suspend fun applyFontToZone(zone: FontZone, font: FontFamilyRecord) {
        val defaultWeight = font.weights.minByOrNull { kotlin.math.abs(it - zone.defaultWeight) } ?: zone.defaultWeight
        settingsRepository.updateTypographySettings { cur ->
            val updated = cur.withZoneStyle(zone) { st ->
                st.copy(
                    fontId = font.id,
                    fontName = font.displayName,
                    weight = defaultWeight,
                    variableWght = if (font.isVariable) defaultWeight.toFloat() else null
                )
            }
            if (zone == FontZone.ALL) updated.copy(useSameForAll = true) else updated
        }
        if (zone == FontZone.ALL) {
            settingsRepository.setFontStyle(BuiltInFontCatalog.resolveLegacyFontStyle(font.id))
        }
    }

    suspend fun setUseSameForAll(useSame: Boolean) {
        settingsRepository.updateTypographySettings { it.copy(useSameForAll = useSame) }
    }

    suspend fun updateZoneStyle(zone: FontZone, transform: (ZoneTypographyStyle) -> ZoneTypographyStyle) {
        settingsRepository.updateTypographySettings { cur ->
            cur.withZoneStyle(zone, transform)
        }
    }

    suspend fun setGlobalScalePercent(percent: Int) {
        settingsRepository.updateTypographySettings {
            it.copy(globalScalePercent = percent.coerceIn(80, 150))
        }
    }

    suspend fun setFollowSystemFontScale(follow: Boolean) {
        settingsRepository.updateTypographySettings {
            it.copy(followSystemFontScale = follow)
        }
    }

    suspend fun setInternetSearchEnabled(enabled: Boolean) {
        settingsRepository.updateTypographySettings {
            it.copy(internetSearchEnabled = enabled)
        }
        if (!enabled) {
            _catalogError.value = null
        }
    }

    suspend fun applyPreset(preset: TypographyPreset) {
        settingsRepository.updateTypographySettings { cur ->
            DefaultTypographyPresets.applyPreset(cur, preset)
        }
    }

    suspend fun saveCustomPreset(name: String): Result<TypographyPreset> {
        val clean = name.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Escribe un nombre para el preset."))
        val cur = settingsRepository.getCurrentSettings().typography
        val preset = TypographyPreset(
            name = clean,
            isBuiltIn = false,
            useSameForAll = cur.useSameForAll,
            allStyle = cur.allStyle,
            zoneStyles = cur.zoneStyles,
            globalScalePercent = cur.globalScalePercent,
            followSystemFontScale = cur.followSystemFontScale
        )
        settingsRepository.updateTypographySettings { s ->
            val nextCustom = s.customPresets.filterNot { it.name.equals(clean, ignoreCase = true) } + preset
            s.copy(activePresetName = clean, customPresets = nextCustom)
        }
        return Result.success(preset)
    }

    suspend fun deleteCustomPreset(name: String) {
        settingsRepository.updateTypographySettings { s ->
            s.copy(customPresets = s.customPresets.filterNot { it.name.equals(name, ignoreCase = true) })
        }
    }

    suspend fun resetTypography() {
        val cur = settingsRepository.getCurrentSettings().typography
        settingsRepository.updateTypographySettings {
            TypographySystemSettings(
                internetSearchEnabled = cur.internetSearchEnabled,
                customPresets = cur.customPresets
            )
        }
    }

    suspend fun exportTypographyPackageToUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cur = settingsRepository.getCurrentSettings().typography
            val json = TypographySettingsCodec.encodeTypographyPackage(cur)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("No se pudo abrir el destino para escribir.")
            "Paquete de tipografía JSON exportado correctamente."
        }
    }

    suspend fun importTypographyPackageFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use {
                it.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("No se pudo leer el archivo JSON.")
            val decoded = TypographySettingsCodec.decodeTypographyPackage(raw)
                ?: error("El archivo no es un paquete de tipografía válido de MuZicBit.")
            val installedIds = getAllFontsSnapshot().map { it.id }.toSet()
            val sanitizedZones = decoded.zoneStyles.mapValues { (z, st) ->
                if (st.fontId in installedIds) st else st.copy(fontId = z.defaultFontId, fontName = z.defaultFontName)
            }
            val sanitizedAll = if (decoded.allStyle.fontId in installedIds) {
                decoded.allStyle
            } else {
                decoded.allStyle.copy(fontId = FontIds.SYSTEM_DEFAULT, fontName = "Fuente del sistema")
            }
            settingsRepository.updateTypographySettings { existing ->
                decoded.copy(
                    allStyle = sanitizedAll,
                    zoneStyles = sanitizedZones,
                    internetSearchEnabled = existing.internetSearchEnabled
                )
            }
            "Paquete de tipografía importado (${decoded.activePresetName})."
        }
    }

    private fun resolveUriDisplayName(uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) return cursor.getString(0) }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun slugify(raw: String): String {
        val clean = raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return clean.ifBlank { "custom_font_${System.currentTimeMillis()}" }
    }
}
