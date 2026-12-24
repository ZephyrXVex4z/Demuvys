package com.example.model

enum class ReleaseType(val id: String, val label: String) {
    ALBUM("ALBUM", "Álbum"),
    EP("EP", "EP");

    companion object {
        fun fromId(id: String?): ReleaseType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ALBUM
    }
}

enum class ReleaseTypeSource(val id: String) {
    MANUAL("MANUAL"),
    TAG("TAG"),
    AUTO("AUTO");

    companion object {
        fun fromId(id: String?): ReleaseTypeSource =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO
    }
}

enum class EpAutoDetectMode(val id: String, val label: String) {
    NEVER("never", "Nunca"),
    TAG_OR_NAME("tag", "Por etiqueta o nombre"),
    DURATION("duration", "También por duración");

    companion object {
        fun fromId(id: String?): EpAutoDetectMode =
            when (id?.lowercase()) {
                "never", "nunca" -> NEVER
                "duration", "duracion", "duración" -> DURATION
                else -> TAG_OR_NAME
            }
    }
}

data class EpSettings(
    val showEpsInAlbums: Boolean = false,
    val autoDetectMode: EpAutoDetectMode = EpAutoDetectMode.TAG_OR_NAME,
    val stripEpSuffixFromTitle: Boolean = false,
    val dismissedSuggestionKeys: Set<String> = emptySet()
)

data class EpSuggestion(
    val albumKey: String,
    val albumName: String,
    val albumArtist: String,
    val trackCount: Int,
    val totalDurationMs: Long,
    val reason: String,
    val artworkUri: String? = null
)

object ReleaseTypeDetector {
    const val MIN_DURATION_EP_TRACKS = 3
    const val MAX_DURATION_EP_TRACKS = 6
    const val MAX_DURATION_EP_MS = 30L * 60L * 1000L

    private val epSuffixRegex = Regex(
        pattern = """(?:\s+-\s*EP|\s+\(\s*EP\s*\)|\s+\[\s*EP\s*\])\s*$""",
        option = RegexOption.IGNORE_CASE
    )

    private val epTagTokenRegex = Regex(
        pattern = """(?:^|[\s;,/])ep(?:$|[\s;,/])""",
        option = RegexOption.IGNORE_CASE
    )

    fun buildAlbumKey(albumArtist: String?, albumName: String?): String {
        val artistNorm = albumArtist
            ?.replace("\u0000", "")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        val albumNorm = albumName
            ?.replace("\u0000", "")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        return "$artistNorm::$albumNorm"
    }

    fun isEpByTag(releaseTypeValues: Collection<String>): Boolean {
        return releaseTypeValues.any { raw ->
            val cleaned = raw.replace("\u0000", "").trim()
            cleaned.equals("ep", ignoreCase = true) || epTagTokenRegex.containsMatchIn(cleaned)
        }
    }

    fun hasEpNameSuffix(albumName: String?): Boolean {
        if (albumName.isNullOrBlank()) return false
        return epSuffixRegex.containsMatchIn(albumName.trim())
    }

    fun stripEpSuffix(albumName: String, enabled: Boolean = true): String {
        if (!enabled) return albumName
        val stripped = albumName.trim().replace(epSuffixRegex, "").trim()
        return stripped.ifEmpty { albumName }
    }

    fun detectAutoType(
        albumName: String?,
        releaseTypeTags: Collection<String>,
        mode: EpAutoDetectMode
    ): Pair<ReleaseType, ReleaseTypeSource>? {
        if (mode == EpAutoDetectMode.NEVER) return null
        if (isEpByTag(releaseTypeTags)) {
            return ReleaseType.EP to ReleaseTypeSource.TAG
        }
        if (hasEpNameSuffix(albumName)) {
            return ReleaseType.EP to ReleaseTypeSource.AUTO
        }
        return null
    }

    fun isDurationSuggestion(
        trackCount: Int,
        totalDurationMs: Long,
        mode: EpAutoDetectMode
    ): Boolean {
        if (mode != EpAutoDetectMode.DURATION) return false
        return trackCount in MIN_DURATION_EP_TRACKS..MAX_DURATION_EP_TRACKS &&
            totalDurationMs in 1L until MAX_DURATION_EP_MS
    }

    fun shouldOverwriteExisting(
        existingSource: ReleaseTypeSource?,
        newSource: ReleaseTypeSource
    ): Boolean {
        if (existingSource == null) return true
        if (existingSource == ReleaseTypeSource.MANUAL) return false
        if (newSource == ReleaseTypeSource.MANUAL) return true
        if (existingSource == ReleaseTypeSource.TAG && newSource == ReleaseTypeSource.AUTO) return false
        return true
    }

    fun formatDurationSummary(totalDurationMs: Long): String {
        val totalSeconds = (totalDurationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        return if (hours > 0L) "${hours} h ${minutes} min" else "$minutes min"
    }
}
