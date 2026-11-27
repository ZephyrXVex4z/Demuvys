package com.example.data.icons

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.vector.PathParser
import androidx.documentfile.provider.DocumentFile
import com.example.data.preferences.SettingsRepository
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.AppIcon
import com.example.model.IconCustomizationSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

data class IconPackGlyph(
    val pathData: String,
    val viewportWidth: Float = 24f,
    val viewportHeight: Float = 24f
)

data class IconPackData(
    val name: String,
    val revision: Long = System.currentTimeMillis(),
    val glyphs: Map<String, IconPackGlyph> = emptyMap(),
    val sourceType: String = "json"
)

data class IconPackImportReport(
    val success: Boolean,
    val packName: String = "",
    val importedCount: Int = 0,
    val rejectedCount: Int = 0,
    val message: String
)

/**
 * Gestor de paquetes de iconos .svg (carpeta SAF) y .json con sanitización estricta de rutas.
 * Rechaza scripts, esquemas peligrosos, atributos de evento, elementos embebidos y comandos SVG inválidos.
 */
class IconPackManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val logManager: ZephyrLogManager? = null
) {
    private val packsDir: File
        get() = File(context.filesDir, "icon_packs").apply { if (!exists()) mkdirs() }

    private val _installedPacks = MutableStateFlow<List<String>>(emptyList())
    val installedPacks: StateFlow<List<String>> = _installedPacks.asStateFlow()

    private val _activePack = MutableStateFlow<IconPackData?>(null)
    val activePack: StateFlow<IconPackData?> = _activePack.asStateFlow()

    init {
        refreshInstalledListSync()
    }

    fun refreshInstalledListSync() {
        val names = packsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json", ignoreCase = true) }
            ?.map { it.nameWithoutExtension }
            ?.sorted()
            ?: emptyList()
        _installedPacks.value = names
    }

    suspend fun loadActivePackFromSettings() = withContext(Dispatchers.IO) {
        val packName = settingsRepository.getCurrentSettings().icons.activePackName
        if (packName.isBlank() || packName.equals(IconCustomizationSettings.PACK_BUILTIN, ignoreCase = true)) {
            _activePack.value = null
            return@withContext
        }
        val file = resolvePackFile(packName)
        if (file == null || !file.exists()) {
            _activePack.value = null
            return@withContext
        }
        val parsed = runCatching { parseSanitizedPackJson(file.readText(Charsets.UTF_8), packName) }.getOrNull()
        _activePack.value = parsed?.first
    }

    suspend fun activatePack(packName: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = packName.trim()
        if (clean.isEmpty() || clean.equals(IconCustomizationSettings.PACK_BUILTIN, ignoreCase = true)) {
            _activePack.value = null
            settingsRepository.updateIconSettings { it.copy(activePackName = IconCustomizationSettings.PACK_BUILTIN) }
            return@withContext Result.success("Paquete integrado de MuZicBit activado.")
        }
        val file = resolvePackFile(clean)
            ?: return@withContext Result.failure(IllegalArgumentException("No existe el paquete '$clean'."))
        val (pack, _) = parseSanitizedPackJson(file.readText(Charsets.UTF_8), clean)
            ?: return@withContext Result.failure(IllegalStateException("El paquete '$clean' no contiene rutas válidas."))
        _activePack.value = pack
        settingsRepository.updateIconSettings { it.copy(activePackName = pack.name) }
        logManager?.i(LogCategory.SYSTEM, "AppIcons", "Paquete de iconos activado: ${pack.name} (${pack.glyphs.size} iconos)")
        Result.success("Paquete '${pack.name}' activado (${pack.glyphs.size} iconos).")
    }

    suspend fun deletePack(packName: String): Boolean = withContext(Dispatchers.IO) {
        val file = resolvePackFile(packName) ?: return@withContext false
        val deleted = file.delete()
        refreshInstalledListSync()
        if (_activePack.value?.name.equals(packName, ignoreCase = true)) {
            _activePack.value = null
            settingsRepository.updateIconSettings { it.copy(activePackName = IconCustomizationSettings.PACK_BUILTIN) }
        }
        deleted
    }

    suspend fun importFromJsonUri(uri: Uri): IconPackImportReport = withContext(Dispatchers.IO) {
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                if (bytes.size > MAX_JSON_PACK_BYTES) return@runCatching null
                bytes.toString(Charsets.UTF_8)
            }
        }.getOrNull() ?: return@withContext IconPackImportReport(
            success = false,
            message = "No se pudo leer el archivo JSON o excede el tamaño permitido (2 MB)."
        )
        val fallbackName = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "custom_pack"
        importFromJsonString(raw, fallbackName)
    }

    suspend fun importFromJsonString(rawJson: String, fallbackName: String = "custom_pack"): IconPackImportReport =
        withContext(Dispatchers.IO) {
            val result = parseSanitizedPackJson(rawJson, fallbackName)
                ?: return@withContext IconPackImportReport(
                    success = false,
                    message = "JSON inválido o bloqueado por contener rutas SVG no seguras."
                )
            val (pack, rejected) = result
            if (pack.glyphs.isEmpty()) {
                return@withContext IconPackImportReport(
                    success = false,
                    rejectedCount = rejected,
                    message = "No se encontró ningún icono con trazado SVG válido."
                )
            }
            persistPack(pack)
            _activePack.value = pack
            settingsRepository.updateIconSettings { it.copy(activePackName = pack.name) }
            logManager?.i(LogCategory.SYSTEM, "AppIcons", "Paquete JSON importado: ${pack.name} (${pack.glyphs.size} ok, $rejected rechazados)")
            IconPackImportReport(
                success = true,
                packName = pack.name,
                importedCount = pack.glyphs.size,
                rejectedCount = rejected,
                message = "Paquete '${pack.name}' importado (${pack.glyphs.size} iconos, $rejected rechazados)."
            )
        }

    suspend fun importFromSvgFolder(treeUri: Uri): IconPackImportReport = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext IconPackImportReport(false, message = "No se pudo abrir la carpeta seleccionada.")

        val packName = sanitizePackName(rootDoc.name ?: "svg_pack")
        val glyphs = LinkedHashMap<String, IconPackGlyph>()
        var rejected = 0

        val files = rootDoc.listFiles().filter { it.isFile && (it.name?.endsWith(".svg", true) == true) }
        for (doc in files) {
            val fileName = doc.name ?: continue
            val stem = fileName.substringBeforeLast('.').trim()
            val mappedIcon = AppIcon.fromKey(stem)
            val canonicalKey = mappedIcon?.key ?: stem.lowercase().replace('-', '_')
            if (canonicalKey.isBlank()) {
                rejected++
                continue
            }
            val rawSvg = runCatching {
                context.contentResolver.openInputStream(doc.uri)?.use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.size > MAX_SINGLE_SVG_BYTES) null else bytes.toString(Charsets.UTF_8)
                }
            }.getOrNull()
            if (rawSvg == null) {
                rejected++
                continue
            }
            val glyph = SvgSanitizer.sanitizeSvgDocument(rawSvg)
            if (glyph != null) {
                glyphs[canonicalKey] = glyph
            } else {
                rejected++
            }
        }

        if (glyphs.isEmpty()) {
            return@withContext IconPackImportReport(
                success = false,
                rejectedCount = rejected,
                message = "No se encontraron archivos .svg válidos en la carpeta."
            )
        }

        val pack = IconPackData(
            name = packName,
            revision = System.currentTimeMillis(),
            glyphs = glyphs,
            sourceType = "svg_folder"
        )
        persistPack(pack)
        _activePack.value = pack
        settingsRepository.updateIconSettings { it.copy(activePackName = pack.name) }
        logManager?.i(LogCategory.SYSTEM, "AppIcons", "Carpeta SVG importada: ${pack.name} (${glyphs.size} ok, $rejected rechazados)")
        IconPackImportReport(
            success = true,
            packName = pack.name,
            importedCount = glyphs.size,
            rejectedCount = rejected,
            message = "Carpeta '${pack.name}' importada (${glyphs.size} iconos SVG, $rejected omitidos)."
        )
    }

    suspend fun exportActivePackJson(): String = withContext(Dispatchers.IO) {
        val active = _activePack.value
        val packName = active?.name ?: "MuZicBit Built-in"
        val glyphsObj = JSONObject()
        AppIcon.entries.forEach { icon ->
            val override = active?.glyphs?.get(icon.key)
            if (override != null) {
                glyphsObj.put(
                    icon.key,
                    JSONObject()
                        .put("path", override.pathData)
                        .put("viewportWidth", override.viewportWidth.toDouble())
                        .put("viewportHeight", override.viewportHeight.toDouble())
                )
            } else {
                glyphsObj.put(icon.key, icon.outlinePath)
            }
        }
        JSONObject().apply {
            put("format", "muzicbit-icon-pack-v1")
            put("name", packName)
            put("exportedAt", System.currentTimeMillis())
            put("icons", glyphsObj)
        }.toString(2)
    }

    suspend fun exportActivePackToUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val json = exportActivePackJson()
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } != null
        }.getOrDefault(false)
    }

    private fun persistPack(pack: IconPackData) {
        val safeName = sanitizePackName(pack.name)
        val iconsObj = JSONObject()
        pack.glyphs.forEach { (k, g) ->
            iconsObj.put(
                k,
                JSONObject()
                    .put("path", g.pathData)
                    .put("viewportWidth", g.viewportWidth.toDouble())
                    .put("viewportHeight", g.viewportHeight.toDouble())
            )
        }
        val root = JSONObject().apply {
            put("format", "muzicbit-icon-pack-v1")
            put("name", safeName)
            put("revision", pack.revision)
            put("sourceType", pack.sourceType)
            put("icons", iconsObj)
        }
        File(packsDir, "$safeName.json").writeText(root.toString(), Charsets.UTF_8)
        refreshInstalledListSync()
    }

    private fun resolvePackFile(name: String): File? {
        val safe = sanitizePackName(name)
        val file = File(packsDir, "$safe.json")
        return if (file.exists() && file.isFile) file else null
    }

    private fun parseSanitizedPackJson(rawJson: String, fallbackName: String): Pair<IconPackData, Int>? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val iconsObj = root.optJSONObject("icons") ?: root
        val packName = sanitizePackName(root.optString("name", fallbackName).ifBlank { fallbackName })
        val revision = root.optLong("revision", System.currentTimeMillis())
        val glyphs = LinkedHashMap<String, IconPackGlyph>()
        var rejected = 0

        val keys = iconsObj.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            if (rawKey in setOf("format", "name", "revision", "sourceType", "exportedAt")) continue
            val canonicalKey = AppIcon.fromKey(rawKey)?.key ?: rawKey.trim().lowercase().replace('-', '_')
            val value = iconsObj.opt(rawKey)
            val candidateGlyph = when (value) {
                is String -> {
                    if (value.trimStart().startsWith("<")) {
                        SvgSanitizer.sanitizeSvgDocument(value)
                    } else {
                        SvgSanitizer.sanitizePathOnly(value)?.let { IconPackGlyph(it) }
                    }
                }
                is JSONObject -> {
                    val path = value.optString("path", "").ifBlank { value.optString("d", "") }
                    val vw = value.optDouble("viewportWidth", 24.0).toFloat().coerceIn(1f, 4096f)
                    val vh = value.optDouble("viewportHeight", 24.0).toFloat().coerceIn(1f, 4096f)
                    SvgSanitizer.sanitizePathOnly(path)?.let { IconPackGlyph(it, vw, vh) }
                }
                null -> null
                else -> null
            }
            if (candidateGlyph != null) {
                glyphs[canonicalKey] = candidateGlyph
            } else {
                rejected++
            }
        }

        return IconPackData(
            name = packName,
            revision = revision,
            glyphs = glyphs,
            sourceType = root.optString("sourceType", "json")
        ) to rejected
    }

    companion object {
        private const val MAX_SINGLE_SVG_BYTES = 64 * 1024
        private const val MAX_JSON_PACK_BYTES = 2 * 1024 * 1024

        fun sanitizePackName(raw: String): String {
            val clean = raw.trim()
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                .trim('_')
                .take(40)
            return if (clean.isBlank() || clean.equals(IconCustomizationSettings.PACK_BUILTIN, ignoreCase = true)) {
                "pack_personalizado"
            } else {
                clean
            }
        }
    }
}

/**
 * Sanitizador estricto de documentos SVG y strings de atributo `d`.
 * Acepta únicamente geometría vectorial segura convertible mediante PathParser.
 */
object SvgSanitizer {
    private val DANGEROUS_PATTERNS = listOf(
        Regex("<\\s*script\\b", RegexOption.IGNORE_CASE),
        Regex("javascript\\s*:", RegexOption.IGNORE_CASE),
        Regex("vbscript\\s*:", RegexOption.IGNORE_CASE),
        Regex("data\\s*:\\s*text/html", RegexOption.IGNORE_CASE),
        Regex("<\\s*foreignobject\\b", RegexOption.IGNORE_CASE),
        Regex("<\\s*iframe\\b", RegexOption.IGNORE_CASE),
        Regex("<\\s*object\\b", RegexOption.IGNORE_CASE),
        Regex("<\\s*embed\\b", RegexOption.IGNORE_CASE),
        Regex("<\\s*use\\b", RegexOption.IGNORE_CASE),
        Regex("xlink:href\\s*=", RegexOption.IGNORE_CASE),
        Regex("\\bhref\\s*=", RegexOption.IGNORE_CASE),
        Regex("@import", RegexOption.IGNORE_CASE),
        Regex("expression\\s*\\(", RegexOption.IGNORE_CASE),
        Regex("\\bon[a-z]+\\s*=", RegexOption.IGNORE_CASE)
    )

    private val VALID_PATH_DATA_REGEX = Regex("^[MmLlHhVvCcSsQqTtAaZz0-9.,+\\-\\sEe]+$")
    private val PATH_ATTR_REGEX = Regex("<\\s*path\\b[^>]*\\bd\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val VIEWBOX_REGEX = Regex("viewBox\\s*=\\s*[\"']\\s*[0-9.+\\-]+\\s+[0-9.+\\-]+\\s+([0-9.]+)\\s+([0-9.]+)\\s*[\"']", RegexOption.IGNORE_CASE)
    private val CIRCLE_REGEX = Regex("<\\s*circle\\b([^>]*)/?>", RegexOption.IGNORE_CASE)
    private val RECT_REGEX = Regex("<\\s*rect\\b([^>]*)/?>", RegexOption.IGNORE_CASE)
    private val LINE_REGEX = Regex("<\\s*line\\b([^>]*)/?>", RegexOption.IGNORE_CASE)

    fun sanitizePathOnly(rawPath: String?): String? {
        if (rawPath.isNullOrBlank()) return null
        val trimmed = rawPath.trim()
        if (trimmed.length > 16_384) return null
        if (DANGEROUS_PATTERNS.any { it.containsMatchIn(trimmed) }) return null
        if (!VALID_PATH_DATA_REGEX.matches(trimmed)) return null
        val parsed = runCatching { PathParser().parsePathString(trimmed).toNodes() }.getOrNull() ?: return null
        if (parsed.isEmpty()) return null
        return trimmed
    }

    fun sanitizeSvgDocument(rawSvg: String?): IconPackGlyph? {
        if (rawSvg.isNullOrBlank()) return null
        if (rawSvg.length > 65_536) return null
        if (DANGEROUS_PATTERNS.any { it.containsMatchIn(rawSvg) }) return null
        if (!rawSvg.contains("<svg", ignoreCase = true)) return null

        var vw = 24f
        var vh = 24f
        VIEWBOX_REGEX.find(rawSvg)?.let { m ->
            val w = m.groupValues[1].toFloatOrNull()
            val h = m.groupValues[2].toFloatOrNull()
            if (w != null && h != null && w in 1f..4096f && h in 1f..4096f) {
                vw = w
                vh = h
            }
        }

        val paths = mutableListOf<String>()
        PATH_ATTR_REGEX.findAll(rawSvg).forEach { match ->
            val d = match.groupValues[1]
            sanitizePathOnly(d)?.let { paths += it }
        }
        CIRCLE_REGEX.findAll(rawSvg).forEach { match ->
            convertCircleToPath(match.groupValues[1])?.let { paths += it }
        }
        RECT_REGEX.findAll(rawSvg).forEach { match ->
            convertRectToPath(match.groupValues[1])?.let { paths += it }
        }
        LINE_REGEX.findAll(rawSvg).forEach { match ->
            convertLineToPath(match.groupValues[1])?.let { paths += it }
        }

        if (paths.isEmpty()) return null
        val combined = paths.joinToString(" ")
        val validCombined = sanitizePathOnly(combined) ?: return null
        return IconPackGlyph(validCombined, vw, vh)
    }

    private fun extractFloatAttr(attrs: String, name: String, defaultValue: Float? = null): Float? {
        val m = Regex("\\b$name\\s*=\\s*[\"']([0-9.+\\-]+)(?:px)?[\"']", RegexOption.IGNORE_CASE).find(attrs)
        return m?.groupValues?.get(1)?.toFloatOrNull() ?: defaultValue
    }

    private fun convertCircleToPath(attrs: String): String? {
        val cx = extractFloatAttr(attrs, "cx", 12f) ?: return null
        val cy = extractFloatAttr(attrs, "cy", 12f) ?: return null
        val r = extractFloatAttr(attrs, "r") ?: return null
        if (r <= 0f) return null
        return "M${cx - r},$cy A$r,$r 0 1,0 ${cx + r},$cy A$r,$r 0 1,0 ${cx - r},$cy Z"
    }

    private fun convertRectToPath(attrs: String): String? {
        val x = extractFloatAttr(attrs, "x", 0f) ?: 0f
        val y = extractFloatAttr(attrs, "y", 0f) ?: 0f
        val w = extractFloatAttr(attrs, "width") ?: return null
        val h = extractFloatAttr(attrs, "height") ?: return null
        if (w <= 0f || h <= 0f) return null
        return "M$x,$y H${x + w} V${y + h} H$x Z"
    }

    private fun convertLineToPath(attrs: String): String? {
        val x1 = extractFloatAttr(attrs, "x1") ?: return null
        val y1 = extractFloatAttr(attrs, "y1") ?: return null
        val x2 = extractFloatAttr(attrs, "x2") ?: return null
        val y2 = extractFloatAttr(attrs, "y2") ?: return null
        return "M$x1,$y1 L$x2,$y2"
    }
}
