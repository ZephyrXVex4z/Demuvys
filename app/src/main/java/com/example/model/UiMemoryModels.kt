package com.example.model

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nivel de persistencia de la memoria de interfaz (posición de scroll, pestaña, detalles y filtros).
 */
enum class UiMemoryMode(val key: String, val label: String) {
    OFF("off", "Desactivado"),
    SESSION("session", "Mientras la app esté abierta"),
    ALWAYS("always", "Siempre");

    companion object {
        fun fromKey(raw: String?): UiMemoryMode? = when (raw?.trim()?.lowercase()) {
            "off", "desactivado", "none", "0", "false" -> OFF
            "session", "sesion", "sesión", "ram" -> SESSION
            "always", "siempre", "on", "1", "true" -> ALWAYS
            else -> null
        }
    }
}

/**
 * Ventana de caducidad (TTL) para la memoria de interfaz.
 */
enum class UiMemoryTtl(val hours: Int, val label: String) {
    ONE_HOUR(1, "1 h"),
    SIX_HOURS(6, "6 h"),
    TWENTY_FOUR_HOURS(24, "24 h"),
    NEVER(0, "Nunca");

    companion object {
        val allowedHours = listOf(1, 6, 24, 0)

        fun fromHours(hours: Int?): UiMemoryTtl =
            entries.find { it.hours == hours } ?: TWENTY_FOUR_HOURS

        fun parseHours(raw: String?): Int? = when (raw?.trim()?.lowercase()) {
            "0", "never", "nunca", "inf", "infinite" -> 0
            "1", "1h" -> 1
            "6", "6h" -> 6
            "24", "24h", "1d" -> 24
            else -> raw?.trim()?.toIntOrNull()?.takeIf { it >= 0 }
        }
    }
}

/**
 * Pantalla de arranque cuando la app se abre sin acceso directo o Intent específico.
 */
enum class AppStartDestination(val key: String, val label: String) {
    RESUME("resume", "Donde me quedé"),
    LIBRARY_START("library_start", "Biblioteca desde el inicio");

    companion object {
        fun fromKey(raw: String?): AppStartDestination? = when (raw?.trim()?.lowercase()) {
            "resume", "last", "donde_me_quede" -> RESUME
            "library_start", "library", "inicio", "biblioteca" -> LIBRARY_START
            else -> null
        }
    }
}

@Immutable
data class ScrollAnchor(
    val itemKey: String? = null,
    val index: Int = 0,
    val offsetPx: Int = 0,
    val updatedAtMs: Long = 0L
)

@Immutable
data class CrossDetailRef(
    val type: String, // "album", "artist", "genre"
    val id: String
)

@Immutable
data class DetailUiMemory(
    val sortKey: String = "album_order",
    val searchVisible: Boolean = false,
    val searchQuery: String = "",
    val showThumbnails: Boolean? = null
)

@Immutable
data class LibraryUiMemory(
    val activeTabKey: String = "songs",
    val selectedAlbumName: String? = null,
    val selectedArtistName: String? = null,
    val selectedFolderPath: String? = null,
    val selectedPlaylistId: Long? = null,
    val selectedSmartPlaylistId: Long? = null,
    val crossDetailStack: List<CrossDetailRef> = emptyList(),
    val showSearchBar: Boolean = false,
    val searchQuery: String = "",
    val sortFieldKey: String? = null,
    val sortOrderKey: String? = null,
    val ratingFilterKey: String? = null,
    val communityFilterKey: String? = null,
    val albumCollectionSortKey: String? = null,
    val artistCollectionSortKey: String? = null,
    val details: Map<String, DetailUiMemory> = emptyMap()
)

@Immutable
data class SettingsUiMemory(
    val activeCategoryId: String? = null,
    val subPage: String? = null,
    val searchQuery: String = ""
)

@Immutable
data class ExplorerUiMemory(
    val activeRootUri: String? = null,
    val breadcrumbs: List<Pair<String, String>> = emptyList(),
    val showRecents: Boolean = false,
    val audioOnly: Boolean = true,
    val searchQuery: String = ""
)

@Immutable
data class EqualizerUiMemory(
    val activeSectionKey: String = "EQ"
)

@Immutable
data class AssistantUiMemory(
    val lastSeenMessageCount: Int = 0
)

@Immutable
data class UiMemorySnapshot(
    val currentRoute: String = "library",
    val library: LibraryUiMemory = LibraryUiMemory(),
    val settings: SettingsUiMemory = SettingsUiMemory(),
    val explorer: ExplorerUiMemory = ExplorerUiMemory(),
    val equalizer: EqualizerUiMemory = EqualizerUiMemory(),
    val assistant: AssistantUiMemory = AssistantUiMemory(),
    val scrolls: Map<String, ScrollAnchor> = emptyMap(),
    val lastUpdatedMs: Long = 0L
)

/**
 * Serializador compacto para persistir la memoria de interfaz en DataStore privado.
 * Excluye explícitamente cualquier texto de búsqueda (searchQuery) para proteger la privacidad.
 */
object UiMemoryCodec {
    private const val MAX_SCROLLS = 80
    private const val MAX_DETAILS = 60

    fun encodeForDisk(snapshot: UiMemorySnapshot): String {
        val root = JSONObject()
        root.put("v", 1)
        root.put("currentRoute", snapshot.currentRoute)
        root.put("lastUpdatedMs", snapshot.lastUpdatedMs)

        val lib = snapshot.library
        val libObj = JSONObject().apply {
            put("activeTabKey", lib.activeTabKey)
            lib.selectedAlbumName?.let { put("selectedAlbumName", it) }
            lib.selectedArtistName?.let { put("selectedArtistName", it) }
            lib.selectedFolderPath?.let { put("selectedFolderPath", it) }
            lib.selectedPlaylistId?.let { put("selectedPlaylistId", it) }
            lib.selectedSmartPlaylistId?.let { put("selectedSmartPlaylistId", it) }
            put("crossDetailStack", JSONArray().apply {
                lib.crossDetailStack.forEach { ref ->
                    put(JSONObject().put("type", ref.type).put("id", ref.id))
                }
            })
            put("showSearchBar", false)
            lib.sortFieldKey?.let { put("sortFieldKey", it) }
            lib.sortOrderKey?.let { put("sortOrderKey", it) }
            lib.ratingFilterKey?.let { put("ratingFilterKey", it) }
            lib.communityFilterKey?.let { put("communityFilterKey", it) }
            lib.albumCollectionSortKey?.let { put("albumCollectionSortKey", it) }
            lib.artistCollectionSortKey?.let { put("artistCollectionSortKey", it) }
            val detailsObj = JSONObject()
            lib.details.entries.toList().takeLast(MAX_DETAILS).forEach { (k, d) ->
                detailsObj.put(
                    k,
                    JSONObject().apply {
                        put("sortKey", d.sortKey)
                        d.showThumbnails?.let { put("showThumbnails", it) }
                    }
                )
            }
            put("details", detailsObj)
        }
        root.put("library", libObj)

        val stObj = JSONObject().apply {
            snapshot.settings.activeCategoryId?.let { put("activeCategoryId", it) }
            snapshot.settings.subPage?.let { put("subPage", it) }
        }
        root.put("settings", stObj)

        val expObj = JSONObject().apply {
            snapshot.explorer.activeRootUri?.let { put("activeRootUri", it) }
            put("breadcrumbs", JSONArray().apply {
                snapshot.explorer.breadcrumbs.forEach { (uri, name) ->
                    put(JSONObject().put("uri", uri).put("name", name))
                }
            })
            put("showRecents", snapshot.explorer.showRecents)
            put("audioOnly", snapshot.explorer.audioOnly)
        }
        root.put("explorer", expObj)

        root.put("equalizer", JSONObject().put("activeSectionKey", snapshot.equalizer.activeSectionKey))
        root.put("assistant", JSONObject().put("lastSeenMessageCount", snapshot.assistant.lastSeenMessageCount))

        val scrollsObj = JSONObject()
        snapshot.scrolls.entries
            .sortedByDescending { it.value.updatedAtMs }
            .take(MAX_SCROLLS)
            .forEach { (key, anchor) ->
                scrollsObj.put(
                    key,
                    JSONObject().apply {
                        anchor.itemKey?.let { put("k", it) }
                        put("i", anchor.index)
                        put("o", anchor.offsetPx)
                        put("t", anchor.updatedAtMs)
                    }
                )
            }
        root.put("scrolls", scrollsObj)
        return root.toString()
    }

    fun decodeFromDisk(raw: String?): UiMemorySnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            val currentRoute = root.optString("currentRoute", "library").ifBlank { "library" }
            val lastUpdatedMs = root.optLong("lastUpdatedMs", 0L)

            val libObj = root.optJSONObject("library")
            val crossStack = mutableListOf<CrossDetailRef>()
            val stackArr = libObj?.optJSONArray("crossDetailStack")
            if (stackArr != null) {
                for (i in 0 until stackArr.length()) {
                    val o = stackArr.optJSONObject(i) ?: continue
                    val type = o.optString("type", "").trim()
                    val id = o.optString("id", "").trim()
                    if (type.isNotEmpty() && id.isNotEmpty()) {
                        crossStack += CrossDetailRef(type, id)
                    }
                }
            }
            val details = LinkedHashMap<String, DetailUiMemory>()
            val detailsObj = libObj?.optJSONObject("details")
            if (detailsObj != null) {
                val keys = detailsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val o = detailsObj.optJSONObject(k) ?: continue
                    details[k] = DetailUiMemory(
                        sortKey = o.optString("sortKey", "album_order"),
                        searchVisible = false,
                        searchQuery = "",
                        showThumbnails = if (o.has("showThumbnails")) o.optBoolean("showThumbnails") else null
                    )
                }
            }

            val library = if (libObj != null) {
                LibraryUiMemory(
                    activeTabKey = libObj.optString("activeTabKey", "songs").ifBlank { "songs" },
                    selectedAlbumName = libObj.optStringOrNull("selectedAlbumName"),
                    selectedArtistName = libObj.optStringOrNull("selectedArtistName"),
                    selectedFolderPath = libObj.optStringOrNull("selectedFolderPath"),
                    selectedPlaylistId = if (libObj.has("selectedPlaylistId")) libObj.optLong("selectedPlaylistId").takeIf { it > 0L } else null,
                    selectedSmartPlaylistId = if (libObj.has("selectedSmartPlaylistId")) libObj.optLong("selectedSmartPlaylistId").takeIf { it > 0L } else null,
                    crossDetailStack = crossStack,
                    showSearchBar = false,
                    searchQuery = "",
                    sortFieldKey = libObj.optStringOrNull("sortFieldKey"),
                    sortOrderKey = libObj.optStringOrNull("sortOrderKey"),
                    ratingFilterKey = libObj.optStringOrNull("ratingFilterKey"),
                    communityFilterKey = libObj.optStringOrNull("communityFilterKey"),
                    albumCollectionSortKey = libObj.optStringOrNull("albumCollectionSortKey"),
                    artistCollectionSortKey = libObj.optStringOrNull("artistCollectionSortKey"),
                    details = details
                )
            } else LibraryUiMemory()

            val stObj = root.optJSONObject("settings")
            val settings = SettingsUiMemory(
                activeCategoryId = stObj?.optStringOrNull("activeCategoryId"),
                subPage = stObj?.optStringOrNull("subPage"),
                searchQuery = ""
            )

            val expObj = root.optJSONObject("explorer")
            val crumbs = mutableListOf<Pair<String, String>>()
            val crumbsArr = expObj?.optJSONArray("breadcrumbs")
            if (crumbsArr != null) {
                for (i in 0 until crumbsArr.length()) {
                    val o = crumbsArr.optJSONObject(i) ?: continue
                    val u = o.optString("uri", "")
                    val n = o.optString("name", "")
                    if (u.isNotBlank()) crumbs += u to n
                }
            }
            val explorer = ExplorerUiMemory(
                activeRootUri = expObj?.optStringOrNull("activeRootUri"),
                breadcrumbs = crumbs,
                showRecents = expObj?.optBoolean("showRecents", false) ?: false,
                audioOnly = expObj?.optBoolean("audioOnly", true) ?: true,
                searchQuery = ""
            )

            val eqObj = root.optJSONObject("equalizer")
            val equalizer = EqualizerUiMemory(
                activeSectionKey = eqObj?.optString("activeSectionKey", "EQ")?.ifBlank { "EQ" } ?: "EQ"
            )

            val astObj = root.optJSONObject("assistant")
            val assistant = AssistantUiMemory(
                lastSeenMessageCount = (astObj?.optInt("lastSeenMessageCount", 0) ?: 0).coerceAtLeast(0)
            )

            val scrolls = LinkedHashMap<String, ScrollAnchor>()
            val scrollsObj = root.optJSONObject("scrolls")
            if (scrollsObj != null) {
                val keys = scrollsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val o = scrollsObj.optJSONObject(key) ?: continue
                    scrolls[key] = ScrollAnchor(
                        itemKey = o.optStringOrNull("k"),
                        index = o.optInt("i", 0).coerceAtLeast(0),
                        offsetPx = o.optInt("o", 0).coerceAtLeast(0),
                        updatedAtMs = o.optLong("t", lastUpdatedMs)
                    )
                }
            }

            UiMemorySnapshot(
                currentRoute = currentRoute,
                library = library,
                settings = settings,
                explorer = explorer,
                equalizer = equalizer,
                assistant = assistant,
                scrolls = scrolls,
                lastUpdatedMs = lastUpdatedMs
            )
        }.getOrNull()
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "")
        return value.takeIf { it.isNotBlank() }
    }
}
