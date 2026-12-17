package com.example.data.memory

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppStartDestination
import com.example.model.AssistantUiMemory
import com.example.model.DetailUiMemory
import com.example.model.EqualizerUiMemory
import com.example.model.ExplorerUiMemory
import com.example.model.LibraryUiMemory
import com.example.model.ScrollAnchor
import com.example.model.SettingsUiMemory
import com.example.model.UiMemoryCodec
import com.example.model.UiMemoryMode
import com.example.model.UiMemorySnapshot
import com.example.model.UiMemoryTtl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.uiMemoryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "zephyr_ui_memory"
)

/**
 * Almacén único de memoria de interfaz (en RAM con persistencia opcional en DataStore privado).
 * Totalmente separado del historial de reproducción y excluido de respaldos/exportaciones.
 */
class UiMemoryStore private constructor(
    private val dataStore: DataStore<Preferences>?,
    private val clockMs: () -> Long
) {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.uiMemoryDataStore,
        clockMs = { System.currentTimeMillis() }
    )

    companion object {
        private val KEY_SNAPSHOT_JSON = stringPreferencesKey("ui_memory_snapshot_json")

        fun inMemory(clockMs: () -> Long = { System.currentTimeMillis() }): UiMemoryStore =
            UiMemoryStore(dataStore = null, clockMs = clockMs)
    }

    private val lock = Any()
    private val persistMutex = Mutex()
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var persistDebounceJob: Job? = null

    @Volatile
    var mode: UiMemoryMode = UiMemoryMode.ALWAYS
        private set

    @Volatile
    var ttlHours: Int = UiMemoryTtl.TWENTY_FOUR_HOURS.hours
        private set

    @Volatile
    var startDestination: AppStartDestination = AppStartDestination.RESUME
        private set

    @Volatile
    private var hydratedFromDisk: Boolean = false

    private var snapshot: UiMemorySnapshot = UiMemorySnapshot()

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun configure(
        mode: UiMemoryMode,
        ttlHours: Int,
        startDestination: AppStartDestination
    ) {
        val prevMode = this.mode
        this.mode = mode
        this.ttlHours = ttlHours.coerceAtLeast(0)
        this.startDestination = startDestination

        when (mode) {
            UiMemoryMode.OFF -> {
                synchronized(lock) {
                    snapshot = UiMemorySnapshot()
                }
                _revision.value++
                persistDebounceJob?.cancel()
                if (dataStore != null) {
                    storeScope.launch { clearDiskStore() }
                }
            }
            UiMemoryMode.SESSION -> {
                if (prevMode == UiMemoryMode.ALWAYS && dataStore != null) {
                    persistDebounceJob?.cancel()
                    storeScope.launch { clearDiskStore() }
                }
            }
            UiMemoryMode.ALWAYS -> Unit
        }
    }

    suspend fun hydrateFromDiskIfNeeded(forceReload: Boolean = false) {
        if (mode != UiMemoryMode.ALWAYS) {
            hydratedFromDisk = true
            return
        }
        val ds = dataStore ?: run {
            hydratedFromDisk = true
            return
        }
        if (hydratedFromDisk && !forceReload) return

        val raw = runCatching { ds.data.first()[KEY_SNAPSHOT_JSON] }.getOrNull()
        val decoded = UiMemoryCodec.decodeFromDisk(raw)
        hydratedFromDisk = true

        if (decoded == null) return
        if (isTimestampExpired(decoded.lastUpdatedMs)) {
            synchronized(lock) {
                snapshot = UiMemorySnapshot()
            }
            clearDiskStore()
            return
        }

        val prunedScrolls = decoded.scrolls.filterValues { !isTimestampExpired(it.updatedAtMs) }
        val cleaned = decoded.copy(scrolls = prunedScrolls)
        val normalized = if (startDestination == AppStartDestination.LIBRARY_START) {
            applyLibraryStartPolicy(cleaned)
        } else {
            cleaned
        }
        synchronized(lock) {
            // Solo aplica datos del disco si en RAM todavía no hubo actividad más reciente.
            if (forceReload || snapshot.lastUpdatedMs == 0L) {
                snapshot = normalized
            }
        }
        _revision.value++
    }

    internal fun applyLibraryStartPolicy(source: UiMemorySnapshot): UiMemorySnapshot =
        source.copy(
            currentRoute = "library",
            library = source.library.copy(
                activeTabKey = "songs",
                selectedAlbumName = null,
                selectedArtistName = null,
                selectedFolderPath = null,
                selectedPlaylistId = null,
                selectedSmartPlaylistId = null,
                crossDetailStack = emptyList(),
                searchQuery = "",
                showSearchBar = false
            ),
            settings = source.settings.copy(
                activeCategoryId = null,
                subPage = null,
                searchQuery = ""
            ),
            scrolls = source.scrolls - "library/songs"
        )

    fun shouldRestoreOnColdStart(): Boolean {
        if (mode != UiMemoryMode.ALWAYS) return false
        if (startDestination != AppStartDestination.RESUME) return false
        val snap = currentSnapshot()
        if (snap.lastUpdatedMs <= 0L) return false
        return !isTimestampExpired(snap.lastUpdatedMs)
    }

    fun currentSnapshot(): UiMemorySnapshot = synchronized(lock) {
        if (mode == UiMemoryMode.OFF) return@synchronized UiMemorySnapshot()
        if (snapshot.lastUpdatedMs > 0L && isTimestampExpired(snapshot.lastUpdatedMs)) {
            snapshot = UiMemorySnapshot()
            if (mode == UiMemoryMode.ALWAYS && dataStore != null) {
                storeScope.launch { clearDiskStore() }
            }
        }
        snapshot
    }

    fun getCurrentRoute(): String = currentSnapshot().currentRoute

    fun setCurrentRoute(route: String) {
        updateSnapshot { cur ->
            if (cur.currentRoute == route) cur else cur.copy(currentRoute = route)
        }
    }

    fun getScrollAnchor(screenKey: String): ScrollAnchor? {
        if (mode == UiMemoryMode.OFF || screenKey.isBlank()) return null
        val anchor = currentSnapshot().scrolls[screenKey] ?: return null
        if (anchor.updatedAtMs > 0L && isTimestampExpired(anchor.updatedAtMs)) {
            clearScrollAnchor(screenKey)
            return null
        }
        return anchor
    }

    fun saveScrollAnchor(
        screenKey: String,
        itemKey: String?,
        index: Int,
        offsetPx: Int
    ) {
        if (mode == UiMemoryMode.OFF || screenKey.isBlank()) return
        val safeIdx = index.coerceAtLeast(0)
        val safeOffset = offsetPx.coerceAtLeast(0)
        val cleanKey = itemKey?.takeIf { it.isNotBlank() }
        val now = clockMs()
        updateSnapshot(notifyRevision = false) { cur ->
            val existing = cur.scrolls[screenKey]
            if (existing != null &&
                existing.itemKey == cleanKey &&
                existing.index == safeIdx &&
                existing.offsetPx == safeOffset
            ) {
                return@updateSnapshot cur
            }
            val nextScrolls = cur.scrolls.toMutableMap()
            nextScrolls[screenKey] = ScrollAnchor(
                itemKey = cleanKey,
                index = safeIdx,
                offsetPx = safeOffset,
                updatedAtMs = now
            )
            cur.copy(scrolls = nextScrolls)
        }
    }

    fun clearScrollAnchor(screenKey: String) {
        if (screenKey.isBlank()) return
        updateSnapshot { cur ->
            if (!cur.scrolls.containsKey(screenKey)) cur
            else cur.copy(scrolls = cur.scrolls - screenKey)
        }
    }

    fun clearScrollAnchorsWithPrefix(prefix: String) {
        if (prefix.isBlank()) return
        updateSnapshot { cur ->
            val filtered = cur.scrolls.filterKeys { !it.startsWith(prefix) }
            if (filtered.size == cur.scrolls.size) cur else cur.copy(scrolls = filtered)
        }
    }

    fun getLibraryMemory(): LibraryUiMemory = currentSnapshot().library

    fun updateLibraryMemory(transform: (LibraryUiMemory) -> LibraryUiMemory) {
        updateSnapshot { cur ->
            val next = transform(cur.library)
            if (next == cur.library) cur else cur.copy(library = next)
        }
    }

    fun getDetailMemory(detailKey: String): DetailUiMemory? =
        if (mode == UiMemoryMode.OFF) null else currentSnapshot().library.details[detailKey]

    fun updateDetailMemory(detailKey: String, transform: (DetailUiMemory) -> DetailUiMemory) {
        if (detailKey.isBlank()) return
        updateLibraryMemory { lib ->
            val current = lib.details[detailKey] ?: DetailUiMemory()
            val updated = transform(current)
            if (updated == current && lib.details.containsKey(detailKey)) lib
            else lib.copy(details = lib.details + (detailKey to updated))
        }
    }

    fun getSettingsMemory(): SettingsUiMemory = currentSnapshot().settings

    fun updateSettingsMemory(transform: (SettingsUiMemory) -> SettingsUiMemory) {
        updateSnapshot { cur ->
            val next = transform(cur.settings)
            if (next == cur.settings) cur else cur.copy(settings = next)
        }
    }

    fun getExplorerMemory(): ExplorerUiMemory = currentSnapshot().explorer

    fun updateExplorerMemory(transform: (ExplorerUiMemory) -> ExplorerUiMemory) {
        updateSnapshot { cur ->
            val next = transform(cur.explorer)
            if (next == cur.explorer) cur else cur.copy(explorer = next)
        }
    }

    fun getEqualizerMemory(): EqualizerUiMemory = currentSnapshot().equalizer

    fun updateEqualizerMemory(transform: (EqualizerUiMemory) -> EqualizerUiMemory) {
        updateSnapshot { cur ->
            val next = transform(cur.equalizer)
            if (next == cur.equalizer) cur else cur.copy(equalizer = next)
        }
    }

    fun getAssistantMemory(): AssistantUiMemory = currentSnapshot().assistant

    fun updateAssistantMemory(transform: (AssistantUiMemory) -> AssistantUiMemory) {
        updateSnapshot { cur ->
            val next = transform(cur.assistant)
            if (next == cur.assistant) cur else cur.copy(assistant = next)
        }
    }

    fun invalidateMissingEntities(
        validAlbumNames: Set<String>,
        validArtistNames: Set<String>,
        validPlaylistIds: Set<Long>,
        validSmartPlaylistIds: Set<Long>,
        validFolderPaths: Set<String>
    ) {
        if (mode == UiMemoryMode.OFF) return
        updateSnapshot { cur ->
            val lib = cur.library
            val nextAlbum = lib.selectedAlbumName?.takeIf { it in validAlbumNames }
            val nextArtist = lib.selectedArtistName?.takeIf { it in validArtistNames }
            val nextFolder = lib.selectedFolderPath?.takeIf { it in validFolderPaths }
            val nextPlaylist = lib.selectedPlaylistId?.takeIf { it in validPlaylistIds }
            val nextSmart = lib.selectedSmartPlaylistId?.takeIf { it in validSmartPlaylistIds }
            val nextCross = lib.crossDetailStack.filter { ref ->
                when (ref.type) {
                    "album" -> ref.id in validAlbumNames
                    "artist" -> ref.id in validArtistNames
                    else -> true
                }
            }

            fun isDetailKeyValid(key: String): Boolean = when {
                key.startsWith("library/album-detail/") ->
                    key.removePrefix("library/album-detail/") in validAlbumNames
                key.startsWith("library/artist-detail/") ->
                    key.removePrefix("library/artist-detail/") in validArtistNames
                key.startsWith("library/playlist-detail/") ->
                    key.removePrefix("library/playlist-detail/").toLongOrNull()?.let { it in validPlaylistIds } ?: false
                key.startsWith("library/smart-playlist-detail/") ->
                    key.removePrefix("library/smart-playlist-detail/").toLongOrNull()?.let { it in validSmartPlaylistIds } ?: false
                key.startsWith("library/folder-detail/") ->
                    key.removePrefix("library/folder-detail/") in validFolderPaths
                else -> true
            }

            val nextDetails = lib.details.filterKeys { isDetailKeyValid(it) }
            val nextScrolls = cur.scrolls.filterKeys { isDetailKeyValid(it) }

            val nextLib = lib.copy(
                selectedAlbumName = nextAlbum,
                selectedArtistName = nextArtist,
                selectedFolderPath = nextFolder,
                selectedPlaylistId = nextPlaylist,
                selectedSmartPlaylistId = nextSmart,
                crossDetailStack = nextCross,
                details = nextDetails
            )
            if (nextLib == lib && nextScrolls.size == cur.scrolls.size) {
                cur
            } else {
                cur.copy(library = nextLib, scrolls = nextScrolls)
            }
        }
    }

    suspend fun clearAll() {
        persistDebounceJob?.cancel()
        synchronized(lock) {
            snapshot = UiMemorySnapshot()
        }
        _revision.value++
        clearDiskStore()
    }

    fun persistNowAsync() {
        persistDebounceJob?.cancel()
        storeScope.launch { persistNow() }
    }

    suspend fun persistNow() {
        val ds = dataStore ?: return
        persistMutex.withLock {
            if (mode != UiMemoryMode.ALWAYS) {
                runCatching { ds.edit { it.remove(KEY_SNAPSHOT_JSON) } }
                return@withLock
            }
            val snap = synchronized(lock) { snapshot }
            val json = UiMemoryCodec.encodeForDisk(snap)
            runCatching {
                ds.edit { it[KEY_SNAPSHOT_JSON] = json }
            }
        }
    }

    fun statusSummary(): String {
        val snap = currentSnapshot()
        val ttlStr = UiMemoryTtl.fromHours(ttlHours).label
        return "Memoria UI: ${mode.label} (${mode.key}) | Caducidad=$ttlStr | " +
            "Inicio=${startDestination.label} | Ruta='${snap.currentRoute}' | " +
            "Pestaña='${snap.library.activeTabKey}' | Scrolls=${snap.scrolls.size} | " +
            "Detalles=${snap.library.details.size}"
    }

    private fun updateSnapshot(
        notifyRevision: Boolean = true,
        transform: (UiMemorySnapshot) -> UiMemorySnapshot
    ) {
        if (mode == UiMemoryMode.OFF) return
        val changed = synchronized(lock) {
            val base = if (snapshot.lastUpdatedMs > 0L && isTimestampExpired(snapshot.lastUpdatedMs)) {
                UiMemorySnapshot()
            } else {
                snapshot
            }
            val next = transform(base)
            if (next == base) {
                false
            } else {
                snapshot = next.copy(lastUpdatedMs = clockMs())
                true
            }
        }
        if (changed) {
            if (notifyRevision) _revision.value++
            scheduleDiskPersist()
        }
    }

    private fun scheduleDiskPersist() {
        if (mode != UiMemoryMode.ALWAYS || dataStore == null) return
        persistDebounceJob?.cancel()
        persistDebounceJob = storeScope.launch {
            delay(600L)
            persistNow()
        }
    }

    private suspend fun clearDiskStore() {
        val ds = dataStore ?: return
        persistMutex.withLock {
            runCatching {
                ds.edit { it.remove(KEY_SNAPSHOT_JSON) }
            }
        }
    }

    private fun isTimestampExpired(updatedAtMs: Long): Boolean {
        if (ttlHours <= 0 || updatedAtMs <= 0L) return false
        val ttlMs = ttlHours.toLong() * 3_600_000L
        return (clockMs() - updatedAtMs) > ttlMs
    }
}
