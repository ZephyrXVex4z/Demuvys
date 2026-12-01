package com.example.data.fonts

import android.graphics.Typeface
import com.example.model.FontAxisInfo
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Resultado de inspeccionar un archivo de fuente (.ttf, .otf, .ttc).
 */
sealed class FontParseResult {
    data class Success(val metadata: ParsedFontMetadata) : FontParseResult()
    data class Invalid(val reason: String) : FontParseResult()
}

data class ParsedFontMetadata(
    val familyName: String,
    val subfamilyName: String,
    val fullName: String,
    val weight: Int,
    val isItalic: Boolean,
    val isVariable: Boolean,
    val axes: List<FontAxisInfo>,
    val formatLabel: String,
    val licenseText: String,
    val sizeBytes: Long
)

/**
 * Analizador puro en Kotlin para tablas binarias TrueType/OpenType (`sfnt` y `ttcf`).
 * Valida la firma mágica, límites de tabla y tamaño máximo (25 MB) sin ejecutar código.
 */
object FontFileParser {
    const val MAX_FONT_FILE_BYTES: Long = 25L * 1024L * 1024L

    private const val SFNT_TRUETYPE_1 = 0x00010000
    private const val SFNT_OPENTYPE_CFF = 0x4F54544F // "OTTO"
    private const val SFNT_APPLE_TRUE = 0x74727565   // "true"
    private const val SFNT_TTC = 0x74746366          // "ttcf"

    fun hasValidFontSignature(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val tag = readInt32BE(bytes, 0)
        return tag == SFNT_TRUETYPE_1 ||
            tag == SFNT_OPENTYPE_CFF ||
            tag == SFNT_APPLE_TRUE ||
            tag == SFNT_TTC
    }

    fun inspectFile(
        file: File,
        originalFileName: String = file.name,
        verifyAndroidTypeface: Boolean = true
    ): FontParseResult {
        if (!file.exists() || !file.isFile) {
            return FontParseResult.Invalid("El archivo de fuente no existe.")
        }
        val size = file.length()
        if (size <= 0L) {
            return FontParseResult.Invalid("El archivo '$originalFileName' está vacío.")
        }
        if (size > MAX_FONT_FILE_BYTES) {
            return FontParseResult.Invalid("El archivo '$originalFileName' supera el límite de 25 MB.")
        }
        val bytes = runCatching { file.readBytes() }.getOrElse {
            return FontParseResult.Invalid("No se pudo leer '$originalFileName': ${it.message ?: "error de E/S"}")
        }
        val parsed = inspectBytes(bytes, originalFileName)
        if (parsed is FontParseResult.Invalid) return parsed

        if (verifyAndroidTypeface) {
            val loadOk = runCatching {
                val tf = Typeface.createFromFile(file)
                tf != null
            }.getOrDefault(false)
            if (!loadOk) {
                return FontParseResult.Invalid("Android no pudo cargar '$originalFileName' como tipografía válida.")
            }
        }
        return parsed
    }

    fun inspectBytes(bytes: ByteArray, fileName: String = "font.ttf"): FontParseResult {
        if (bytes.size < 12) {
            return FontParseResult.Invalid("Archivo demasiado pequeño para ser una fuente TTF/OTF válida.")
        }
        if (bytes.size.toLong() > MAX_FONT_FILE_BYTES) {
            return FontParseResult.Invalid("La fuente supera el tamaño máximo permitido (25 MB).")
        }

        val headerTag = readInt32BE(bytes, 0)
        val sfntOffset = when (headerTag) {
            SFNT_TRUETYPE_1, SFNT_OPENTYPE_CFF, SFNT_APPLE_TRUE -> 0
            SFNT_TTC -> {
                if (bytes.size < 16) {
                    return FontParseResult.Invalid("Colección .ttc incompleta o dañada.")
                }
                val numFonts = readInt32BE(bytes, 8)
                if (numFonts <= 0) {
                    return FontParseResult.Invalid("La colección .ttc no contiene fuentes.")
                }
                val firstOffset = readInt32BE(bytes, 12)
                if (firstOffset < 12 || firstOffset + 12 > bytes.size) {
                    return FontParseResult.Invalid("Tabla de offsets inválida en colección .ttc.")
                }
                val subTag = readInt32BE(bytes, firstOffset)
                if (subTag != SFNT_TRUETYPE_1 && subTag != SFNT_OPENTYPE_CFF && subTag != SFNT_APPLE_TRUE) {
                    return FontParseResult.Invalid("Fuente interna inválida dentro de colección .ttc.")
                }
                firstOffset
            }
            else -> return FontParseResult.Invalid("El archivo '$fileName' no es una fuente TTF, OTF ni TTC válida.")
        }

        val actualSfntTag = readInt32BE(bytes, sfntOffset)
        val formatLabel = when {
            headerTag == SFNT_TTC -> "TTC"
            actualSfntTag == SFNT_OPENTYPE_CFF -> "OTF"
            else -> "TTF"
        }

        val numTables = readUInt16BE(bytes, sfntOffset + 4)
        if (numTables <= 0 || numTables > 128) {
            return FontParseResult.Invalid("Número de tablas OpenType inválido en '$fileName'.")
        }
        val directoryEnd = sfntOffset + 12 + (numTables * 16)
        if (directoryEnd > bytes.size) {
            return FontParseResult.Invalid("Directorio de tablas truncado en '$fileName'.")
        }

        val tables = HashMap<String, Pair<Int, Int>>(numTables)
        for (i in 0 until numTables) {
            val recOff = sfntOffset + 12 + i * 16
            val tag = String(bytes, recOff, 4, StandardCharsets.ISO_8859_1)
            val offset = readInt32BE(bytes, recOff + 8)
            val length = readInt32BE(bytes, recOff + 12)
            if (offset >= 0 && length > 0 && offset.toLong() + length.toLong() <= bytes.size.toLong()) {
                tables[tag] = offset to length
            }
        }

        if (!tables.containsKey("head") && !tables.containsKey("name")) {
            return FontParseResult.Invalid("Faltan tablas esenciales OpenType ('head'/'name') en '$fileName'.")
        }

        val nameInfo = tables["name"]?.let { (off, len) -> parseNameTable(bytes, off, len) }
        val os2Info = tables["OS/2"]?.let { (off, len) -> parseOs2Table(bytes, off, len) }
        val fvarAxes = tables["fvar"]?.let { (off, len) -> parseFvarTable(bytes, off, len) }.orEmpty()

        val fallbackBaseName = fileName.substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { "Fuente importada" }

        val familyName = (nameInfo?.typographicFamily?.takeIf { it.isNotBlank() }
            ?: nameInfo?.family?.takeIf { it.isNotBlank() }
            ?: fallbackBaseName).trim()
        val subfamily = (nameInfo?.typographicSubfamily?.takeIf { it.isNotBlank() }
            ?: nameInfo?.subfamily?.takeIf { it.isNotBlank() }
            ?: inferSubfamilyFromFileName(fileName)).trim()
        val fullName = nameInfo?.fullName?.takeIf { it.isNotBlank() }
            ?: "$familyName $subfamily".trim()

        val weight = os2Info?.first?.coerceIn(100, 900) ?: inferWeightFromLabel("$subfamily $fileName")
        val isItalic = os2Info?.second ?: subfamily.contains("italic", ignoreCase = true) ||
            subfamily.contains("oblique", ignoreCase = true)

        return FontParseResult.Success(
            ParsedFontMetadata(
                familyName = familyName,
                subfamilyName = subfamily,
                fullName = fullName,
                weight = weight,
                isItalic = isItalic,
                isVariable = fvarAxes.isNotEmpty(),
                axes = fvarAxes,
                formatLabel = formatLabel,
                licenseText = nameInfo?.license.orEmpty().ifBlank { "Licencia local del archivo" },
                sizeBytes = bytes.size.toLong()
            )
        )
    }

    private data class ParsedNameStrings(
        val family: String = "",
        val subfamily: String = "",
        val fullName: String = "",
        val license: String = "",
        val typographicFamily: String = "",
        val typographicSubfamily: String = ""
    )

    private fun parseNameTable(bytes: ByteArray, tableOffset: Int, tableLength: Int): ParsedNameStrings {
        if (tableLength < 6) return ParsedNameStrings()
        val count = readUInt16BE(bytes, tableOffset + 2)
        val stringOffset = readUInt16BE(bytes, tableOffset + 4)
        val storageStart = tableOffset + stringOffset
        if (storageStart > tableOffset + tableLength) return ParsedNameStrings()

        val bestById = HashMap<Int, Pair<Int, String>>() // nameId -> (priority, value)
        val maxRecs = ((tableLength - 6) / 12).coerceAtMost(count)
        for (i in 0 until maxRecs) {
            val rec = tableOffset + 6 + i * 12
            val platformId = readUInt16BE(bytes, rec)
            val encodingId = readUInt16BE(bytes, rec + 2)
            val languageId = readUInt16BE(bytes, rec + 4)
            val nameId = readUInt16BE(bytes, rec + 6)
            val length = readUInt16BE(bytes, rec + 8)
            val strRelOffset = readUInt16BE(bytes, rec + 10)
            if (nameId !in setOf(1, 2, 4, 13, 16, 17) || length <= 0) continue

            val absStart = storageStart + strRelOffset
            val absEnd = absStart + length
            if (absStart < tableOffset || absEnd > tableOffset + tableLength || absEnd > bytes.size) continue

            val decoded = when (platformId) {
                0, 3 -> String(bytes, absStart, length, StandardCharsets.UTF_16BE)
                1 -> if (encodingId == 0) String(bytes, absStart, length, StandardCharsets.ISO_8859_1) else ""
                else -> String(bytes, absStart, length, StandardCharsets.UTF_8)
            }.trim().replace("\u0000", "")

            if (decoded.isEmpty()) continue
            val priority = when {
                platformId == 3 && languageId == 0x0409 -> 40
                platformId == 3 -> 30
                platformId == 0 -> 25
                platformId == 1 && languageId == 0 -> 15
                else -> 10
            }
            val prev = bestById[nameId]
            if (prev == null || priority > prev.first) {
                bestById[nameId] = priority to decoded
            }
        }

        return ParsedNameStrings(
            family = bestById[1]?.second.orEmpty(),
            subfamily = bestById[2]?.second.orEmpty(),
            fullName = bestById[4]?.second.orEmpty(),
            license = bestById[13]?.second.orEmpty().take(160),
            typographicFamily = bestById[16]?.second.orEmpty(),
            typographicSubfamily = bestById[17]?.second.orEmpty()
        )
    }

    private fun parseOs2Table(bytes: ByteArray, tableOffset: Int, tableLength: Int): Pair<Int, Boolean>? {
        if (tableLength < 64) return null
        val usWeightClass = readUInt16BE(bytes, tableOffset + 4)
        val fsSelection = readUInt16BE(bytes, tableOffset + 62)
        val isItalic = (fsSelection and 0x0001) != 0 || (fsSelection and 0x0200) != 0
        val weight = if (usWeightClass in 100..1000) usWeightClass.coerceIn(100, 900) else 400
        return weight to isItalic
    }

    private fun parseFvarTable(bytes: ByteArray, tableOffset: Int, tableLength: Int): List<FontAxisInfo> {
        if (tableLength < 16) return emptyList()
        val axesArrayOffset = readUInt16BE(bytes, tableOffset + 4)
        val axisCount = readUInt16BE(bytes, tableOffset + 8)
        val axisSize = readUInt16BE(bytes, tableOffset + 10)
        if (axisCount <= 0 || axisCount > 16 || axisSize < 20) return emptyList()

        val result = mutableListOf<FontAxisInfo>()
        for (i in 0 until axisCount) {
            val off = tableOffset + axesArrayOffset + i * axisSize
            if (off + 20 > tableOffset + tableLength || off + 20 > bytes.size) break
            val tag = String(bytes, off, 4, StandardCharsets.ISO_8859_1)
            val minVal = readFixed1616BE(bytes, off + 4)
            val defVal = readFixed1616BE(bytes, off + 8)
            val maxVal = readFixed1616BE(bytes, off + 12)
            val label = when (tag) {
                "wght" -> "Grosor"
                "slnt" -> "Inclinación"
                "ital" -> "Cursiva"
                "wdth" -> "Anchura"
                "opsz" -> "Tamaño óptico"
                else -> tag
            }
            result += FontAxisInfo(
                tag = tag,
                name = label,
                minValue = minVal,
                defaultValue = defVal,
                maxValue = maxVal
            )
        }
        return result
    }

    private fun inferSubfamilyFromFileName(fileName: String): String {
        val base = fileName.substringBeforeLast('.').lowercase()
        return when {
            "bold" in base && "italic" in base -> "Bold Italic"
            "semibold" in base -> "SemiBold"
            "bold" in base -> "Bold"
            "medium" in base -> "Medium"
            "light" in base -> "Light"
            "italic" in base -> "Italic"
            else -> "Regular"
        }
    }

    private fun inferWeightFromLabel(label: String): Int {
        val lower = label.lowercase()
        return when {
            "thin" in lower -> 100
            "extralight" in lower || "ultralight" in lower -> 200
            "light" in lower -> 300
            "medium" in lower -> 500
            "semibold" in lower || "demibold" in lower -> 600
            "extrabold" in lower || "ultrabold" in lower -> 800
            "black" in lower || "heavy" in lower -> 900
            "bold" in lower -> 700
            else -> 400
        }
    }

    private fun readInt32BE(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun readUInt16BE(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 8) or
            (bytes[offset + 1].toInt() and 0xFF)
    }

    private fun readFixed1616BE(bytes: ByteArray, offset: Int): Float {
        return readInt32BE(bytes, offset).toFloat() / 65536f
    }
}
