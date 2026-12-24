package com.example.model

enum class ArtistGroupingMode(val id: String, val label: String) {
    SEPARATE("separate", "Cada artista por separado"),
    FULL_TEXT("full_text", "Por el texto completo");

    companion object {
        fun fromId(id: String?): ArtistGroupingMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SEPARATE
    }
}

enum class ScrobbleArtistMode(val id: String, val label: String) {
    PRIMARY("primary", "Artista principal"),
    FULL("full", "Texto completo");

    companion object {
        fun fromId(id: String?): ScrobbleArtistMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: PRIMARY
    }
}

enum class ArtistJoinerOption(val token: String, val label: String) {
    COMMA(", ", "Coma (A, B)"),
    AMPERSAND(" & ", "Y comercial (A & B)"),
    DOT(" · ", "Punto medio (A · B)");

    companion object {
        fun fromToken(token: String?): ArtistJoinerOption =
            entries.firstOrNull { it.token == token } ?: COMMA
    }
}

data class ArtistSettings(
    val splitSlash: Boolean = false,
    val splitAmpersand: Boolean = false,
    val splitTimesX: Boolean = false,
    val splitComma: Boolean = false,
    val customSeparators: List<String> = emptyList(),
    val exceptions: List<String> = ArtistParser.DEFAULT_EXCEPTIONS,
    val joiner: String = ArtistJoinerOption.COMMA.token,
    val groupingMode: ArtistGroupingMode = ArtistGroupingMode.SEPARATE,
    val scrobbleArtistMode: ScrobbleArtistMode = ScrobbleArtistMode.PRIMARY,
    val id3v23Separator: String = ";"
) {
    fun normalizedId3v23Separator(): String = when (id3v23Separator) {
        "/" -> "/"
        ", " -> ", "
        else -> ";"
    }
}

data class ArtistCredits(
    val artists: List<String>,
    val display: String,
    val primary: String
)

object ArtistParser {
    const val UNKNOWN_ARTIST = "Artista desconocido"
    const val VARIOUS_ARTISTS = "Varios artistas"
    const val ROLE_PRIMARY = "PRIMARY"
    const val ROLE_FEATURED = "FEATURED"

    val DEFAULT_EXCEPTIONS: List<String> = listOf(
        "AC/DC",
        "Simon & Garfunkel",
        "Tyler, The Creator",
        "Earth, Wind & Fire",
        "Hall & Oates",
        "Daryl Hall & John Oates",
        "Tears for Fears",
        "Florence + The Machine",
        "Florence & The Machine",
        "Crosby, Stills & Nash",
        "Crosby, Stills, Nash & Young",
        "Peter, Paul & Mary",
        "Blood, Sweat & Tears",
        "Mumford & Sons",
        "Brooks & Dunn",
        "Ike & Tina Turner",
        "Belle & Sebastian",
        "Of Mice & Men",
        "Portugal. The Man",
        "Sunn O)))",
        "Echo & the Bunnymen",
        "Emerson, Lake & Palmer",
        "Kool & the Gang",
        "Gladys Knight & the Pips",
        "Tom Petty and the Heartbreakers",
        "Bob Marley & The Wailers",
        "Nick Cave & The Bad Seeds",
        "Huey Lewis & The News",
        "Smokey Robinson & The Miracles",
        "Above & Beyond",
        "Chase & Status",
        "Axwell Λ Ingrosso",
        "Sly & the Family Stone",
        "Captain & Tennille",
        "Macklemore & Ryan Lewis",
        "B.B. King",
        "21 Savage",
        "R.E.M."
    )

    @Volatile
    var activeSettings: ArtistSettings = ArtistSettings()

    private val collabRegex = Regex(
        pattern = """\s+(?:feat\.?|ft\.?|featuring|con)\s+""",
        option = RegexOption.IGNORE_CASE
    )

    private val trailingParenCollabRegex = Regex(
        pattern = """\s*[\(\[]\s*(?:feat\.?|ft\.?|featuring|con)\s+([^\)\]]+)[\)\]]""",
        option = RegexOption.IGNORE_CASE
    )

    private val leadingCollabRegex = Regex(
        pattern = """^(?:feat\.?|ft\.?|featuring|con)\s+""",
        option = RegexOption.IGNORE_CASE
    )

    private val filenameArtistTitleRegex = Regex(
        pattern = """^\s*(?:\d{1,3}[\s._-]+)?(.+?)\s+-\s+(.+?)\s*$"""
    )

    private val genericFolderNames = setOf(
        "music", "musica", "música", "audio", "downloads", "download",
        "descargas", "songs", "canciones", "unknown", "unknown album",
        "unknown artist", "root", "sdcard", "emulated", "0", "internal",
        "tracks", "mp3", "flac", "media", "library", "biblioteca", "whatsapp",
        "telegram", "recordings", "grabaciones", "podcasts", "ringtones"
    )

    fun parse(
        rawValues: List<String>,
        settings: ArtistSettings = activeSettings
    ): ArtistCredits {
        val flattened = mutableListOf<String>()
        for (raw in rawValues) {
            if (raw.isEmpty()) continue
            val parts = raw.split('\u0000')
            for (part in parts) {
                val cleaned = part.replace("\u0000", "").trim()
                if (cleaned.isNotEmpty()) {
                    flattened.add(cleaned)
                }
            }
        }
        if (flattened.isEmpty()) {
            return ArtistCredits(
                artists = emptyList(),
                display = "",
                primary = ""
            )
        }

        val result = LinkedHashMap<String, String>() // lower -> display casing
        for (value in flattened) {
            val splitItems = splitSingleValue(value, settings)
            for (item in splitItems) {
                val normalized = cleanArtistToken(item)
                if (normalized.isNotEmpty()) {
                    val key = normalized.lowercase()
                    if (!result.containsKey(key)) {
                        result[key] = normalized
                    }
                }
            }
        }

        val list = result.values.toList()
        val display = formatDisplay(list, settings.joiner)
        val primary = list.firstOrNull().orEmpty()
        return ArtistCredits(
            artists = list,
            display = display,
            primary = primary
        )
    }

    fun parseSingle(
        raw: String?,
        settings: ArtistSettings = activeSettings
    ): ArtistCredits {
        if (raw.isNullOrBlank()) {
            return ArtistCredits(emptyList(), "", "")
        }
        return parse(listOf(raw), settings)
    }

    fun parseWithRoles(
        rawValues: List<String>,
        settings: ArtistSettings = activeSettings
    ): List<Pair<String, String>> {
        val flattened = rawValues
            .flatMap { it.split('\u0000') }
            .map { it.replace("\u0000", "").trim() }
            .filter { it.isNotEmpty() }
        if (flattened.isEmpty()) return emptyList()

        val seen = LinkedHashSet<String>()
        val entries = mutableListOf<Pair<String, String>>()

        flattened.forEach { value ->
            val collabExtracted = extractParentheticalCollabs(value)
            val mainParts = splitSingleValue(collabExtracted.first, settings)
            mainParts.forEachIndexed { idx, part ->
                val clean = cleanArtistToken(part)
                if (clean.isNotEmpty() && seen.add(clean.lowercase())) {
                    val role = if (entries.isEmpty() && idx == 0) ROLE_PRIMARY else ROLE_PRIMARY
                    entries.add(clean to role)
                }
            }
            for (collabText in collabExtracted.second) {
                val collabParts = splitSingleValue(collabText, settings)
                for (part in collabParts) {
                    val clean = cleanArtistToken(part)
                    if (clean.isNotEmpty() && seen.add(clean.lowercase())) {
                        entries.add(clean to ROLE_FEATURED)
                    }
                }
            }
        }

        // Also mark artists that originally followed inline feat./ft./featuring/con as FEATURED
        val joinedRaw = flattened.joinToString("; ")
        val inlineSplit = collabRegex.split(joinedRaw)
        if (inlineSplit.size > 1) {
            val featuredLower = mutableSetOf<String>()
            for (i in 1 until inlineSplit.size) {
                splitSingleValue(inlineSplit[i], settings).forEach { token ->
                    val clean = cleanArtistToken(token)
                    if (clean.isNotEmpty()) featuredLower.add(clean.lowercase())
                }
            }
            val primaryKey = entries.firstOrNull()?.first?.lowercase()
            return entries.map { (name, role) ->
                val key = name.lowercase()
                if (key != primaryKey && key in featuredLower) name to ROLE_FEATURED else name to role
            }
        }
        return entries
    }

    fun formatDisplay(
        artists: List<String>,
        joiner: String = activeSettings.joiner
    ): String {
        val cleaned = artists
            .map { it.replace("\u0000", "").trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        if (cleaned.isEmpty()) return ""
        return cleaned.joinToString(joiner.ifEmpty { ArtistJoinerOption.COMMA.token })
    }

    fun encodeArtistsJson(artists: List<String>): String {
        val clean = artists
            .map { it.replace("\u0000", "").trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        if (clean.isEmpty()) return "[]"
        val sb = StringBuilder("[")
        clean.forEachIndexed { idx, item ->
            if (idx > 0) sb.append(',')
            sb.append('"')
            for (ch in item) {
                when (ch) {
                    '\\' -> sb.append("\\\\")
                    '"' -> sb.append("\\\"")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (ch.code < 0x20) {
                        sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
            sb.append('"')
        }
        sb.append(']')
        return sb.toString()
    }

    fun decodeArtistsJson(rawJson: String?): List<String> {
        val s = rawJson?.trim().orEmpty()
        if (s.length < 2 || !s.startsWith('[') || !s.endsWith(']')) return emptyList()
        val result = mutableListOf<String>()
        var i = 1
        while (i < s.length - 1) {
            while (i < s.length - 1 && (s[i].isWhitespace() || s[i] == ',')) i++
            if (i >= s.length - 1) break
            if (s[i] != '"') {
                while (i < s.length - 1 && s[i] != ',') i++
                continue
            }
            i++ // skip opening quote
            val buf = StringBuilder()
            while (i < s.length - 1) {
                val ch = s[i++]
                if (ch == '"') break
                if (ch == '\\' && i < s.length) {
                    when (val esc = s[i++]) {
                        '"', '\\', '/' -> buf.append(esc)
                        'n' -> buf.append('\n')
                        'r' -> buf.append('\r')
                        't' -> buf.append('\t')
                        'b' -> buf.append('\b')
                        'f' -> buf.append('\u000C')
                        'u' -> if (i + 4 <= s.length) {
                            val code = s.substring(i, i + 4).toIntOrNull(16)
                            if (code != null) buf.append(code.toChar())
                            i += 4
                        }
                        else -> buf.append(esc)
                    }
                } else {
                    buf.append(ch)
                }
            }
            val cleaned = buf.toString().replace("\u0000", "").trim()
            if (cleaned.isNotEmpty()) result.add(cleaned)
        }
        return result
    }

    fun splitForWriting(
        rawInput: String,
        settings: ArtistSettings = activeSettings
    ): List<String> {
        val credits = parseSingle(rawInput, settings)
        return credits.artists
    }

    fun joinForId3v23(
        artists: List<String>,
        settings: ArtistSettings = activeSettings
    ): String {
        val clean = artists.map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }
        val sep = settings.normalizedId3v23Separator()
        return when (sep) {
            "/" -> clean.joinToString("/")
            ", " -> clean.joinToString(", ")
            else -> clean.joinToString("; ")
        }
    }

    fun joinForId3v24(artists: List<String>): String {
        val clean = artists.map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }
        return clean.joinToString("\u0000")
    }

    fun isMeaningfulArtist(value: String?): Boolean {
        val trimmed = value?.replace("\u0000", "")?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()
        return lower != "<unknown>" &&
            lower != "unknown" &&
            lower != "unknown artist" &&
            lower != "artista desconocido" &&
            lower != "desconocido" &&
            lower != "null" &&
            lower != "n/a"
    }

    fun inferArtistFromFilenameOrFolder(
        fileName: String?,
        folderPath: String?
    ): String? {
        if (!fileName.isNullOrBlank()) {
            val baseName = fileName.substringAfterLast('/').substringAfterLast('\\')
                .substringBeforeLast('.')
                .trim()
            val match = filenameArtistTitleRegex.find(baseName)
            if (match != null) {
                val candidate = match.groupValues[1].trim()
                if (isMeaningfulArtist(candidate) &&
                    candidate.length in 2..80 &&
                    !candidate.all { it.isDigit() }
                ) {
                    return candidate
                }
            }
        }
        if (!folderPath.isNullOrBlank()) {
            val segments = folderPath.replace('\\', '/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (segments.size >= 2) {
                val parent = segments[segments.size - 2]
                if (isMeaningfulArtist(parent) && parent.lowercase() !in genericFolderNames) {
                    return parent
                }
            }
            val last = segments.lastOrNull()
            if (last != null && isMeaningfulArtist(last) && last.lowercase() !in genericFolderNames) {
                return last
            }
        }
        return null
    }

    fun resolveDisplayArtist(
        albumArtist: String?,
        artistDisplay: String?,
        artist: String?,
        artists: List<String> = emptyList(),
        fileName: String? = null,
        folderPath: String? = null,
        preferAlbumArtist: Boolean = false,
        joiner: String = activeSettings.joiner
    ): String {
        val cleanedAlbumArtist = albumArtist?.replace("\u0000", "")?.trim().orEmpty()
        val cleanedDisplay = artistDisplay?.replace("\u0000", "")?.trim().orEmpty()
        val cleanedArtist = artist?.replace("\u0000", "")?.trim().orEmpty()
        val cleanedListDisplay = if (artists.isNotEmpty()) formatDisplay(artists, joiner) else ""

        val ordered = if (preferAlbumArtist) {
            listOf(cleanedAlbumArtist, cleanedDisplay, cleanedListDisplay, cleanedArtist)
        } else {
            listOf(cleanedDisplay, cleanedListDisplay, cleanedArtist, cleanedAlbumArtist)
        }

        for (candidate in ordered) {
            if (isMeaningfulArtist(candidate)) {
                return candidate
            }
        }

        val inferred = inferArtistFromFilenameOrFolder(fileName, folderPath)
        if (!inferred.isNullOrBlank()) return inferred

        return UNKNOWN_ARTIST
    }

    fun resolveAlbumDisplayArtist(
        albumArtist: String?,
        distinctSongArtists: Collection<String>,
        fallbackSongArtist: String? = null,
        fileName: String? = null,
        folderPath: String? = null,
        joiner: String = activeSettings.joiner
    ): String {
        val cleanedAlbumArtist = albumArtist?.replace("\u0000", "")?.trim().orEmpty()
        if (isMeaningfulArtist(cleanedAlbumArtist)) {
            return cleanedAlbumArtist
        }
        val unique = distinctSongArtists
            .flatMap { parseSingle(it, activeSettings).artists.ifEmpty { listOf(it) } }
            .map { it.replace("\u0000", "").trim() }
            .filter { isMeaningfulArtist(it) }
            .distinctBy { it.lowercase() }
        if (unique.size > 3) {
            return VARIOUS_ARTISTS
        }
        if (unique.isNotEmpty()) {
            return formatDisplay(unique, joiner)
        }
        if (isMeaningfulArtist(fallbackSongArtist)) {
            return fallbackSongArtist!!.replace("\u0000", "").trim()
        }
        val inferred = inferArtistFromFilenameOrFolder(fileName, folderPath)
        if (!inferred.isNullOrBlank()) return inferred
        return UNKNOWN_ARTIST
    }

    fun resolveScrobbleArtist(
        artists: List<String>,
        artistDisplay: String?,
        artist: String?,
        mode: ScrobbleArtistMode = activeSettings.scrobbleArtistMode
    ): String {
        val primary = artists.firstOrNull { isMeaningfulArtist(it) }
            ?: parseSingle(artistDisplay.takeIf { isMeaningfulArtist(it) } ?: artist).primary
        val full = resolveDisplayArtist(
            albumArtist = null,
            artistDisplay = artistDisplay,
            artist = artist,
            artists = artists
        )
        return when (mode) {
            ScrobbleArtistMode.PRIMARY -> primary.ifBlank { full }
            ScrobbleArtistMode.FULL -> full
        }
    }

    private fun extractParentheticalCollabs(input: String): Pair<String, List<String>> {
        val collabs = mutableListOf<String>()
        val main = trailingParenCollabRegex.replace(input) { match ->
            collabs.add(match.groupValues[1].trim())
            " "
        }.trim()
        return main to collabs
    }

    private fun splitSingleValue(value: String, settings: ArtistSettings): List<String> {
        val (baseText, parenCollabs) = extractParentheticalCollabs(value)
        val rawTokens = mutableListOf<String>()
        rawTokens.addAll(splitProtectingExceptions(baseText, settings))
        for (collab in parenCollabs) {
            rawTokens.addAll(splitProtectingExceptions(collab, settings))
        }
        return rawTokens
    }

    private fun splitProtectingExceptions(text: String, settings: ArtistSettings): List<String> {
        var working = text.replace("\u0000", "").trim()
        if (working.isEmpty()) return emptyList()

        // Mask exceptions longest-first so "Crosby, Stills, Nash & Young" wins over shorter substrings.
        val placeholders = linkedMapOf<String, String>()
        val sortedExceptions = settings.exceptions
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .sortedByDescending { it.length }

        sortedExceptions.forEachIndexed { idx, exception ->
            val regex = Regex(Regex.escape(exception), RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(working)) {
                val token = "\u0001ARTEXC_${idx}\u0002"
                working = regex.replace(working) { match ->
                    placeholders[token] = match.value
                    token
                }
            }
        }

        // Always split by native semicolon and collaboration keywords.
        var pieces = listOf(working)
        pieces = pieces.flatMap { it.split(';') }
        pieces = pieces.flatMap { collabRegex.split(it) }

        if (settings.splitSlash) {
            pieces = pieces.flatMap { it.split('/') }
        }
        if (settings.splitAmpersand) {
            pieces = pieces.flatMap { it.split(Regex("""\s+&\s+""")) }
        }
        if (settings.splitTimesX) {
            pieces = pieces.flatMap { it.split(Regex("""\s+[xX×]\s+""")) }
        }
        if (settings.splitComma) {
            pieces = pieces.flatMap { it.split(',') }
        }
        for (customSep in settings.customSeparators) {
            val sep = customSep
            if (sep.isNotEmpty()) {
                pieces = pieces.flatMap { it.split(sep) }
            }
        }

        return pieces.mapNotNull { piece ->
            var restored = piece.trim()
            if (restored.isEmpty()) return@mapNotNull null
            for ((token, original) in placeholders) {
                restored = restored.replace(token, original)
            }
            restored.replace(leadingCollabRegex, "").trim().takeIf { it.isNotEmpty() }
        }
    }

    private fun cleanArtistToken(token: String): String {
        return token
            .replace("\u0000", "")
            .replace('\u0001', ' ')
            .replace('\u0002', ' ')
            .trim()
            .trim(',', ';', '/', ' ')
            .replace(Regex("""\s{2,}"""), " ")
    }
}
