package com.example.data.scanner

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.BuildConfig
import com.example.data.db.AlbumReleaseTypeDao
import com.example.data.db.AlbumReleaseTypeEntity
import com.example.data.db.FolderDao
import com.example.data.db.FolderEntity
import com.example.data.db.HiddenSongDao
import com.example.data.db.SongArtistDao
import com.example.data.db.SongArtistEntity
import com.example.data.db.SongDao
import com.example.data.db.SongEntity
import com.example.data.db.SongRescanUpdate
import com.example.data.db.SongScanMetadataProjection
import com.example.data.preferences.SettingsRepository
import com.example.model.ArtistParser
import com.example.model.DecoderPreference
import com.example.model.EpAutoDetectMode
import com.example.model.ReleaseTypeDetector
import com.example.model.ReleaseTypeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Estado observable del escáner de biblioteca por carpetas.
 */
data class ScanProgressState(
    val isScanning: Boolean = false,
    val scannedFiles: Int = 0,
    val currentFolder: String = "",
    val lastResultSummary: String = ""
)

/**
 * Escáner recursivo de alto rendimiento usando Storage Access Framework (DocumentsContract).
 * Optimizado para bibliotecas de +10,000 canciones con inserción por lotes en Room,
 * prevención de duplicados por carpeta/subcarpeta/URI y detección automática de letras .lrc.
 */
class LibraryScanner(
    private val context: Context,
    private val songDao: SongDao,
    private val folderDao: FolderDao,
    private val hiddenSongDao: HiddenSongDao? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val songArtistDao: SongArtistDao? = null,
    private val albumReleaseTypeDao: AlbumReleaseTypeDao? = null
) {
    private data class ResolvedScanTarget(
        val folderUriForStorage: String,
        val rootDisplayName: String,
        val pruneOrphans: Boolean
    )

    private data class TreeScanResult(
        val addedCount: Int,
        val updatedCount: Int,
        val rootReadable: Boolean,
        val hadDirectoryError: Boolean
    )

    private val _scanState = MutableStateFlow(ScanProgressState())
    val scanState: StateFlow<ScanProgressState> = _scanState.asStateFlow()

    private val scanMutex = Mutex()
    private val rescanRequestedWhileBusy = AtomicBoolean(false)

    // Si registerFolder() detecta una carpeta ya registrada o subcarpeta de una existente,
    // guardamos el destino real para escanearla sin crear carpetas duplicadas ni borrar hermanas.
    private val resolvedScanTargetByUri = ConcurrentHashMap<String, ResolvedScanTarget>()

    /**
     * Registra una carpeta SAF si no existe ya ni es subcarpeta de otra carpeta ya agregada.
     * Devuelve false cuando ya está cubierta por una carpeta registrada, pero deja preparado
     * el destino de escaneo para que scanSingleFolder() detecte pistas/álbumes nuevos dentro de ella.
     */
    suspend fun registerFolder(treeUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val treeUriStr = treeUri.toString()
        val existingFolders = folderDao.getAllFolders()
        val newDocId = extractTreeDocId(treeUri)

        for (existing in existingFolders) {
            if (existing.treeUri == treeUriStr) {
                resolvedScanTargetByUri[treeUriStr] = ResolvedScanTarget(
                    folderUriForStorage = existing.treeUri,
                    rootDisplayName = existing.displayName,
                    pruneOrphans = true
                )
                return@withContext false
            }
            val existingDocId = extractTreeDocId(Uri.parse(existing.treeUri))
            if (isSameOrSubtree(candidateDocId = newDocId, ancestorDocId = existingDocId)) {
                val relativeSuffix = if (!newDocId.isNullOrBlank() && !existingDocId.isNullOrBlank() &&
                    newDocId.startsWith("$existingDocId/")
                ) {
                    newDocId.removePrefix("$existingDocId/").trim('/')
                } else {
                    ""
                }
                val resolvedPath = if (relativeSuffix.isNotBlank()) {
                    "${existing.displayName}/$relativeSuffix"
                } else {
                    DocumentFile.fromTreeUri(context, treeUri)?.name ?: existing.displayName
                }
                resolvedScanTargetByUri[treeUriStr] = ResolvedScanTarget(
                    folderUriForStorage = existing.treeUri,
                    rootDisplayName = resolvedPath,
                    pruneOrphans = false
                )
                return@withContext false
            }
        }

        resolvedScanTargetByUri.remove(treeUriStr)
        val doc = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext false
        val name = doc.name ?: treeUri.lastPathSegment ?: "Carpeta"
        folderDao.upsertFolder(
            FolderEntity(
                treeUri = treeUriStr,
                displayName = name,
                songCount = 0,
                lastScannedAt = 0L
            )
        )
        true
    }

    suspend fun removeFolder(treeUri: String) = withContext(Dispatchers.IO) {
        songDao.deleteAllSongsInFolder(treeUri)
        folderDao.deleteFolder(treeUri)
    }

    suspend fun scanAllFolders(): Int = withContext(Dispatchers.IO) {
        if (!scanMutex.tryLock()) {
            rescanRequestedWhileBusy.set(true)
            return@withContext 0
        }

        var totalNewAdded = 0
        try {
            do {
                rescanRequestedWhileBusy.set(false)
                val folders = folderDao.getAllFolders()
                if (folders.isEmpty()) {
                    _scanState.value = ScanProgressState(
                        isScanning = false,
                        lastResultSummary = "Sin carpetas añadidas"
                    )
                    return@withContext totalNewAdded
                }

                _scanState.value = ScanProgressState(
                    isScanning = true,
                    scannedFiles = 0,
                    currentFolder = "Iniciando..."
                )
                var passNewAdded = 0
                var passUpdatedCount = 0
                var unreadableFolders = 0

                try {
                    // Filtrar carpetas duplicadas/subcarpetas por seguridad antes de escanear
                    val uniqueFolders = deduplicateFolderHierarchy(folders)
                    val existingMeta = songDao.getAllScanMetadata()
                    val existingByUri = existingMeta.associateByTo(HashMap(existingMeta.size)) { it.uri }
                    val existingByDocId = HashMap<String, SongScanMetadataProjection>(existingMeta.size)
                    existingMeta.forEach { meta ->
                        extractDocIdFromUri(meta.uri)?.let { docId ->
                            existingByDocId[docId] = meta
                        }
                    }
                    val hiddenUrisGlobal = hiddenSongDao?.getAllUris()?.toHashSet() ?: emptySet()
                    val hiddenDocIdsGlobal = hiddenUrisGlobal.mapNotNullTo(HashSet()) { extractDocIdFromUri(it) }

                    val currentVersionCode = BuildConfig.VERSION_CODE
                    val lastRescanVersion = settingsRepository?.getLastRescanAppVersion() ?: -1
                    val forceReevaluateUnplayable = lastRescanVersion != currentVersionCode
                    val currentSettings = settingsRepository?.getCurrentSettings()
                    val decoderPreference = currentSettings?.audioDsp?.decoderPreference ?: DecoderPreference.AUTO
                    val epAutoDetectMode = currentSettings?.epSettings?.autoDetectMode ?: EpAutoDetectMode.TAG_OR_NAME
                    val releaseTypesCache = albumReleaseTypeDao?.getAllSnapshot()
                        ?.associateByTo(HashMap()) { it.albumKey }
                        ?: HashMap()

                    for (folder in uniqueFolders) {
                        val treeUri = Uri.parse(folder.treeUri)
                        val result = scanTreeFolder(
                            treeUri = treeUri,
                            storageFolderUri = folder.treeUri,
                            rootDisplayName = folder.displayName,
                            existingByUri = existingByUri,
                            existingByDocId = existingByDocId,
                            forceReevaluateUnplayable = forceReevaluateUnplayable,
                            decoderPreference = decoderPreference,
                            epAutoDetectMode = epAutoDetectMode,
                            releaseTypesCache = releaseTypesCache,
                            hiddenUrisGlobal = hiddenUrisGlobal,
                            hiddenDocIdsGlobal = hiddenDocIdsGlobal,
                            pruneOrphans = true
                        )
                        passNewAdded += result.addedCount
                        passUpdatedCount += result.updatedCount
                        if (!result.rootReadable) {
                            unreadableFolders++
                        }
                        val actualFolderCount = songDao.countSongsInFolder(folder.treeUri)
                        folderDao.updateFolderStats(folder.treeUri, actualFolderCount, System.currentTimeMillis())
                    }

                    if (unreadableFolders == 0) {
                        settingsRepository?.setLastRescanAppVersion(currentVersionCode)
                    }
                    totalNewAdded += passNewAdded

                    val summary = buildString {
                        append("Reescaneo completo: $passNewAdded pistas nuevas")
                        if (passUpdatedCount > 0) {
                            append(", $passUpdatedCount actualizadas")
                        }
                        if (unreadableFolders > 0) {
                            append(" ($unreadableFolders carpeta(s) sin acceso SAF)")
                        }
                    }
                    _scanState.value = ScanProgressState(
                        isScanning = false,
                        scannedFiles = passNewAdded,
                        currentFolder = "",
                        lastResultSummary = summary
                    )
                } catch (ce: CancellationException) {
                    _scanState.value = _scanState.value.copy(isScanning = false, currentFolder = "")
                    throw ce
                } catch (e: Exception) {
                    _scanState.value = ScanProgressState(
                        isScanning = false,
                        scannedFiles = passNewAdded,
                        currentFolder = "",
                        lastResultSummary = "Error al escanear: ${e.message ?: "desconocido"}"
                    )
                }
            } while (rescanRequestedWhileBusy.get())
        } finally {
            if (_scanState.value.isScanning) {
                _scanState.value = _scanState.value.copy(isScanning = false, currentFolder = "")
            }
            scanMutex.unlock()
        }
        totalNewAdded
    }

    suspend fun scanSingleFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        val treeUriStr = treeUri.toString()
        val resolvedTarget = resolvedScanTargetByUri.remove(treeUriStr)

        scanMutex.withLock {
            val storageFolderUri = resolvedTarget?.folderUriForStorage ?: treeUriStr
            val displayName = resolvedTarget?.rootDisplayName
                ?: DocumentFile.fromTreeUri(context, treeUri)?.name
                ?: "Carpeta"
            val pruneOrphans = resolvedTarget?.pruneOrphans ?: true

            _scanState.value = ScanProgressState(
                isScanning = true,
                scannedFiles = 0,
                currentFolder = displayName
            )

            var addedCount = 0
            try {
                val existingMeta = songDao.getAllScanMetadata()
                val existingByUri = existingMeta.associateByTo(HashMap(existingMeta.size)) { it.uri }
                val existingByDocId = HashMap<String, SongScanMetadataProjection>(existingMeta.size)
                existingMeta.forEach { meta ->
                    extractDocIdFromUri(meta.uri)?.let { docId ->
                        existingByDocId[docId] = meta
                    }
                }
                val hiddenUrisGlobal = hiddenSongDao?.getAllUris()?.toHashSet() ?: emptySet()
                val hiddenDocIdsGlobal = hiddenUrisGlobal.mapNotNullTo(HashSet()) { extractDocIdFromUri(it) }

                val currentVersionCode = BuildConfig.VERSION_CODE
                val lastRescanVersion = settingsRepository?.getLastRescanAppVersion() ?: -1
                val forceReevaluateUnplayable = lastRescanVersion != currentVersionCode
                val currentSettings = settingsRepository?.getCurrentSettings()
                val decoderPreference = currentSettings?.audioDsp?.decoderPreference ?: DecoderPreference.AUTO
                val epAutoDetectMode = currentSettings?.epSettings?.autoDetectMode ?: EpAutoDetectMode.TAG_OR_NAME
                val releaseTypesCache = albumReleaseTypeDao?.getAllSnapshot()
                    ?.associateByTo(HashMap()) { it.albumKey }
                    ?: HashMap()

                val result = scanTreeFolder(
                    treeUri = treeUri,
                    storageFolderUri = storageFolderUri,
                    rootDisplayName = displayName,
                    existingByUri = existingByUri,
                    existingByDocId = existingByDocId,
                    forceReevaluateUnplayable = forceReevaluateUnplayable,
                    decoderPreference = decoderPreference,
                    epAutoDetectMode = epAutoDetectMode,
                    releaseTypesCache = releaseTypesCache,
                    hiddenUrisGlobal = hiddenUrisGlobal,
                    hiddenDocIdsGlobal = hiddenDocIdsGlobal,
                    pruneOrphans = pruneOrphans
                )
                addedCount = result.addedCount
                val actualCount = songDao.countSongsInFolder(storageFolderUri)
                folderDao.updateFolderStats(storageFolderUri, actualCount, System.currentTimeMillis())

                val summary = if (!result.rootReadable) {
                    "No se pudo leer la carpeta '$displayName' (verifica permisos SAF)."
                } else if (result.updatedCount > 0) {
                    "Escaneadas ${result.addedCount} pistas nuevas y ${result.updatedCount} actualizadas ($actualCount total en $displayName)"
                } else {
                    "Escaneadas ${result.addedCount} pistas nuevas ($actualCount total en $displayName)"
                }
                _scanState.value = ScanProgressState(
                    isScanning = false,
                    scannedFiles = result.addedCount,
                    currentFolder = "",
                    lastResultSummary = summary
                )
            } catch (ce: CancellationException) {
                _scanState.value = _scanState.value.copy(isScanning = false, currentFolder = "")
                throw ce
            } catch (e: Exception) {
                _scanState.value = ScanProgressState(
                    isScanning = false,
                    scannedFiles = addedCount,
                    currentFolder = "",
                    lastResultSummary = "Error al escanear '$displayName': ${e.message ?: "desconocido"}"
                )
            } finally {
                if (_scanState.value.isScanning) {
                    _scanState.value = _scanState.value.copy(isScanning = false, currentFolder = "")
                }
            }
            addedCount
        }
    }

    private suspend fun scanTreeFolder(
        treeUri: Uri,
        storageFolderUri: String,
        rootDisplayName: String,
        existingByUri: MutableMap<String, SongScanMetadataProjection>,
        existingByDocId: MutableMap<String, SongScanMetadataProjection>,
        forceReevaluateUnplayable: Boolean,
        decoderPreference: DecoderPreference,
        epAutoDetectMode: EpAutoDetectMode,
        releaseTypesCache: MutableMap<String, AlbumReleaseTypeEntity>,
        hiddenUrisGlobal: Set<String> = emptySet(),
        hiddenDocIdsGlobal: Set<String> = emptySet(),
        pruneOrphans: Boolean = true
    ): TreeScanResult {
        val resolver = context.contentResolver
        val rootDocId = extractTreeDocId(treeUri)
            ?: return TreeScanResult(0, 0, rootReadable = false, hadDirectoryError = true)

        // URIs previamente guardados para esta carpeta (para limpiar los que ya no existan en disco)
        val previousFolderUris = if (pruneOrphans) songDao.getSongUrisForFolder(storageFolderUri) else emptyList()

        val discoveredUris = HashSet<String>(512)
        val batchBuffer = ArrayList<SongEntity>(NEW_SONG_BATCH_SIZE)
        val updateBatchBuffer = ArrayList<SongRescanUpdate>(UPDATE_SONG_BATCH_SIZE)
        val pendingUpdatedArtists = LinkedHashMap<Long, List<SongArtistEntity>>()
        val pendingReleaseTypes = LinkedHashMap<String, AlbumReleaseTypeEntity>()

        var newFilesCount = 0
        var updatedFilesCount = 0
        var rootReadable = false
        var hadDirectoryError = false
        var processedEntries = 0
        var lastProgressEmitMs = 0L

        suspend fun flushPendingReleaseTypes() {
            val dao = albumReleaseTypeDao ?: return
            if (pendingReleaseTypes.isEmpty()) return
            val toUpsert = pendingReleaseTypes.values.toList()
            pendingReleaseTypes.clear()
            dao.upsertAll(toUpsert)
        }

        suspend fun flushNewSongsBatch() {
            if (batchBuffer.isEmpty()) return
            val toInsert = batchBuffer.toList()
            batchBuffer.clear()
            songDao.insertSongsIgnore(toInsert)
            syncSongArtistsForBatch(toInsert)
            flushPendingReleaseTypes()
        }

        suspend fun flushUpdatedSongsBatch() {
            if (updateBatchBuffer.isEmpty()) return
            val toUpdate = updateBatchBuffer.toList()
            updateBatchBuffer.clear()
            songDao.applyRescannedUpdatesBatch(toUpdate)
            if (pendingUpdatedArtists.isNotEmpty()) {
                val dao = songArtistDao
                if (dao != null) {
                    val ids = pendingUpdatedArtists.keys.toList()
                    val allRows = pendingUpdatedArtists.values.flatten()
                    dao.replaceForSongs(ids, allRows)
                }
                pendingUpdatedArtists.clear()
            }
            flushPendingReleaseTypes()
        }

        fun emitProgressThrottled(currentPath: String, force: Boolean = false) {
            val now = SystemClock.uptimeMillis()
            if (force || now - lastProgressEmitMs >= PROGRESS_EMIT_INTERVAL_MS) {
                lastProgressEmitMs = now
                _scanState.value = _scanState.value.copy(
                    scannedFiles = newFilesCount,
                    currentFolder = currentPath
                )
            }
        }

        // Cola BFS para recorrido iterativo de todas las subcarpetas (sin desbordamiento de pila)
        val dirQueue = ArrayDeque<Pair<String, String>>()
        val visitedDirIds = HashSet<String>()
        dirQueue.add(rootDocId to rootDisplayName)
        visitedDirIds.add(rootDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        data class FoundEntry(
            val docId: String,
            val name: String,
            val mime: String,
            val size: Long,
            val modified: Long,
            val uri: Uri
        )

        try {
            while (dirQueue.isNotEmpty()) {
                val (currentDocId, currentPath) = dirQueue.removeFirst()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
                val audioFiles = mutableListOf<FoundEntry>()
                val lrcFilesByBaseName = HashMap<String, String>()

                val queryResult = runCatching {
                    resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                        val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        if (idCol < 0 || nameCol < 0 || mimeCol < 0) return@use false

                        while (cursor.moveToNext()) {
                            val docId = cursor.getString(idCol) ?: continue
                            val name = cursor.getString(nameCol) ?: continue
                            val mime = cursor.getString(mimeCol).orEmpty()
                            val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                            val modified = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L

                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                if (visitedDirIds.add(docId)) {
                                    dirQueue.add(docId to "$currentPath/$name")
                                }
                            } else {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                if (name.endsWith(".lrc", ignoreCase = true)) {
                                    lrcFilesByBaseName[name.substringBeforeLast('.').lowercase()] = docUri.toString()
                                } else if (name.endsWith(".ttml", ignoreCase = true)) {
                                    val base = name.substringBeforeLast('.').lowercase()
                                    if (!lrcFilesByBaseName.containsKey(base)) {
                                        lrcFilesByBaseName[base] = docUri.toString()
                                    }
                                } else if (AudioHeaderParser.isSupportedAudioFile(name, mime)) {
                                    audioFiles += FoundEntry(docId, name, mime, size, modified, docUri)
                                }
                            }
                        }
                        true
                    } ?: false
                }

                if (queryResult.isSuccess && queryResult.getOrDefault(false)) {
                    if (currentDocId == rootDocId) {
                        rootReadable = true
                    }
                } else {
                    hadDirectoryError = true
                    continue
                }

                emitProgressThrottled(currentPath)

                for (entry in audioFiles) {
                    processedEntries++
                    if (processedEntries % 64 == 0) {
                        yield()
                    }

                    val uriStr = entry.uri.toString()
                    val isHidden = uriStr in hiddenUrisGlobal || entry.docId in hiddenDocIdsGlobal
                    if (isHidden) {
                        continue
                    }
                    discoveredUris.add(uriStr)

                    val baseName = entry.name.substringBeforeLast('.').lowercase()
                    val matchingLrcUri = lrcFilesByBaseName[baseName]

                    val existing = existingByUri[uriStr] ?: existingByDocId[entry.docId]
                    if (existing != null) {
                        discoveredUris.add(existing.uri)
                        val sizeChanged = entry.size > 0L && entry.size != existing.sizeBytes
                        val modifiedChanged = entry.modified > 0L && entry.modified != existing.dateModified
                        val needsReevaluation = sizeChanged ||
                            modifiedChanged ||
                            existing.durationMs <= 0L ||
                            (forceReevaluateUnplayable && !existing.isPlayable)
                        if (!needsReevaluation) {
                            continue
                        }

                        val parsed = parseAudioSafely(
                            uri = entry.uri,
                            fileName = entry.name,
                            sizeBytes = entry.size,
                            decoderPreference = decoderPreference
                        ) ?: continue

                        val rawArtists = parsed.rawArtists.ifEmpty { listOf(parsed.artist) }
                        val credits = ArtistParser.parse(rawArtists)
                        val artistDisplayText = credits.display.ifBlank { parsed.artist }
                        val encodedArtists = if (credits.artists.isNotEmpty()) {
                            ArtistParser.encodeArtistsJson(credits.artists)
                        } else {
                            null
                        }

                        updateBatchBuffer += SongRescanUpdate(
                            songId = existing.id,
                            fileName = entry.name,
                            folderPath = currentPath,
                            durationMs = parsed.durationMs,
                            sizeBytes = entry.size,
                            format = parsed.format,
                            containerFormat = parsed.containerFormat,
                            codecName = parsed.codecName,
                            bitDepth = parsed.bitDepth,
                            sampleRate = parsed.sampleRate,
                            bitrateKbps = parsed.bitrateKbps,
                            channels = parsed.channels,
                            lrcUri = matchingLrcUri,
                            dateModified = entry.modified,
                            isPlayable = parsed.isPlayable,
                            unsupportedReason = parsed.unsupportedReason,
                            artist = if (encodedArtists != null) artistDisplayText else null,
                            artistsJson = encodedArtists,
                            artistDisplay = if (encodedArtists != null) artistDisplayText else null
                        )
                        if (encodedArtists != null && songArtistDao != null) {
                            val roleRows = ArtistParser.parseWithRoles(rawArtists).map { (name, role) ->
                                SongArtistEntity(songId = existing.id, artistName = name, role = role)
                            }
                            if (roleRows.isNotEmpty()) {
                                pendingUpdatedArtists[existing.id] = roleRows
                            }
                        }
                        queueDetectedEp(
                            albumName = parsed.album,
                            albumArtist = parsed.albumArtist,
                            releaseTypes = parsed.releaseTypes,
                            mode = epAutoDetectMode,
                            releaseTypesCache = releaseTypesCache,
                            pendingReleaseTypes = pendingReleaseTypes
                        )

                        val updatedProjection = existing.copy(
                            sizeBytes = entry.size,
                            dateModified = entry.modified,
                            isPlayable = parsed.isPlayable,
                            unsupportedReason = parsed.unsupportedReason,
                            containerFormat = parsed.containerFormat,
                            codecName = parsed.codecName,
                            durationMs = if (parsed.durationMs > 0L) parsed.durationMs else existing.durationMs
                        )
                        existingByUri[uriStr] = updatedProjection
                        existingByDocId[entry.docId] = updatedProjection
                        updatedFilesCount++

                        if (updateBatchBuffer.size >= UPDATE_SONG_BATCH_SIZE) {
                            flushUpdatedSongsBatch()
                            emitProgressThrottled(currentPath)
                        }
                        continue
                    }

                    val parsed = parseAudioSafely(
                        uri = entry.uri,
                        fileName = entry.name,
                        sizeBytes = entry.size,
                        decoderPreference = decoderPreference
                    ) ?: continue

                    val insertedStub = SongScanMetadataProjection(
                        id = 0L,
                        uri = uriStr,
                        sizeBytes = entry.size,
                        dateModified = entry.modified,
                        isPlayable = parsed.isPlayable,
                        unsupportedReason = parsed.unsupportedReason,
                        containerFormat = parsed.containerFormat,
                        codecName = parsed.codecName,
                        durationMs = parsed.durationMs,
                        bitDepth = parsed.bitDepth,
                        sampleRate = parsed.sampleRate,
                        bitrateKbps = parsed.bitrateKbps,
                        channels = parsed.channels
                    )
                    existingByUri[uriStr] = insertedStub
                    existingByDocId[entry.docId] = insertedStub

                    val parsedCredits = ArtistParser.parse(parsed.rawArtists.ifEmpty { listOf(parsed.artist) })
                    val finalArtistDisplay = parsedCredits.display.ifBlank { parsed.artist }
                    val finalArtistsJson = ArtistParser.encodeArtistsJson(parsedCredits.artists)
                    batchBuffer += SongEntity(
                        uri = uriStr,
                        fileName = entry.name,
                        folderPath = currentPath,
                        folderUri = storageFolderUri,
                        title = parsed.title,
                        artist = finalArtistDisplay,
                        album = parsed.album,
                        albumArtist = parsed.albumArtist,
                        year = parsed.year,
                        genre = parsed.genre,
                        composer = parsed.composer,
                        trackNumber = parsed.trackNumber,
                        discNumber = parsed.discNumber,
                        durationMs = parsed.durationMs,
                        sizeBytes = entry.size,
                        format = parsed.format,
                        containerFormat = parsed.containerFormat,
                        codecName = parsed.codecName,
                        bitDepth = parsed.bitDepth,
                        sampleRate = parsed.sampleRate,
                        bitrateKbps = parsed.bitrateKbps,
                        channels = parsed.channels,
                        lrcUri = matchingLrcUri,
                        isSingle = false,
                        isFavorite = false,
                        dateAdded = System.currentTimeMillis(),
                        dateModified = entry.modified,
                        isPlayable = parsed.isPlayable,
                        unsupportedReason = parsed.unsupportedReason,
                        artistsJson = finalArtistsJson,
                        artistDisplay = finalArtistDisplay
                    )
                    queueDetectedEp(
                        albumName = parsed.album,
                        albumArtist = parsed.albumArtist,
                        releaseTypes = parsed.releaseTypes,
                        mode = epAutoDetectMode,
                        releaseTypesCache = releaseTypesCache,
                        pendingReleaseTypes = pendingReleaseTypes
                    )

                    newFilesCount++
                    if (batchBuffer.size >= NEW_SONG_BATCH_SIZE) {
                        flushNewSongsBatch()
                        emitProgressThrottled(currentPath, force = true)
                    } else {
                        emitProgressThrottled(currentPath)
                    }
                }
            }
        } finally {
            runCatching { flushNewSongsBatch() }
            runCatching { flushUpdatedSongsBatch() }
            runCatching { flushPendingReleaseTypes() }
        }

        // Eliminar de la base de datos las canciones cuyo archivo ya no existe en la carpeta,
        // solo si la carpeta raíz se leyó correctamente y sin errores de consulta SAF.
        if (pruneOrphans && rootReadable && !hadDirectoryError) {
            if (discoveredUris.isEmpty()) {
                songDao.deleteAllSongsInFolder(storageFolderUri)
            } else {
                val orphans = previousFolderUris.filter { it !in discoveredUris }
                orphans.chunked(500).forEach { chunk ->
                    songDao.deleteSongsByUris(storageFolderUri, chunk)
                }
            }
        }

        return TreeScanResult(
            addedCount = newFilesCount,
            updatedCount = updatedFilesCount,
            rootReadable = rootReadable,
            hadDirectoryError = hadDirectoryError
        )
    }

    private fun parseAudioSafely(
        uri: Uri,
        fileName: String,
        sizeBytes: Long,
        decoderPreference: DecoderPreference
    ): ParsedAudioMetadata? {
        return runCatching {
            AudioHeaderParser.parse(
                context = context,
                uri = uri,
                fileName = fileName,
                sizeBytes = sizeBytes,
                decoderPreference = decoderPreference
            )
        }.getOrElse {
            val baseTitle = fileName.substringBeforeLast('.').ifBlank { fileName }
            val ext = fileName.substringAfterLast('.', "").uppercase().ifBlank { "AUDIO" }
            ParsedAudioMetadata(
                title = baseTitle,
                artist = "Artista desconocido",
                album = "Álbum desconocido",
                albumArtist = "Artista desconocido",
                year = 0,
                genre = "",
                composer = "",
                trackNumber = 0,
                discNumber = 1,
                durationMs = 0L,
                format = ext,
                bitDepth = 16,
                sampleRate = 44100,
                bitrateKbps = 0,
                channels = 2,
                containerFormat = ext,
                codecName = ext,
                isPlayable = true,
                unsupportedReason = null
            )
        }
    }

    private fun extractTreeDocId(uri: Uri): String? = runCatching {
        DocumentsContract.getTreeDocumentId(uri)
    }.getOrNull()

    private fun extractDocIdFromUri(uriStr: String): String? = runCatching {
        DocumentsContract.getDocumentId(Uri.parse(uriStr))
    }.getOrNull()

    private fun isSameOrSubtree(candidateDocId: String?, ancestorDocId: String?): Boolean {
        if (candidateDocId.isNullOrBlank() || ancestorDocId.isNullOrBlank()) return false
        if (candidateDocId == ancestorDocId) return true
        // En proveedores SAF (ej. primary:Music y primary:Music/Rock), la subcarpeta inicia con "ancestor/"
        return candidateDocId.startsWith("$ancestorDocId/")
    }

    private fun deduplicateFolderHierarchy(folders: List<FolderEntity>): List<FolderEntity> {
        val sorted = folders.sortedBy { extractTreeDocId(Uri.parse(it.treeUri))?.length ?: Int.MAX_VALUE }
        val result = mutableListOf<FolderEntity>()
        for (folder in sorted) {
            val docId = extractTreeDocId(Uri.parse(folder.treeUri))
            val alreadyCovered = result.any { parent ->
                val parentDocId = extractTreeDocId(Uri.parse(parent.treeUri))
                folder.treeUri == parent.treeUri || isSameOrSubtree(docId, parentDocId)
            }
            if (!alreadyCovered) {
                result += folder
            }
        }
        return result
    }

    private suspend fun syncSongArtistsForBatch(entities: List<SongEntity>) {
        val dao = songArtistDao ?: return
        if (entities.isEmpty()) return
        val uris = entities.map { it.uri }
        val persisted = uris.chunked(400).flatMap { songDao.getSongsByUris(it) }
        if (persisted.isEmpty()) return

        val songIds = ArrayList<Long>(persisted.size)
        val allRows = ArrayList<SongArtistEntity>(persisted.size * 2)
        persisted.forEach { entity ->
            val raw = ArtistParser.decodeArtistsJson(entity.artistsJson)
                .ifEmpty { listOf(entity.artistDisplay.ifBlank { entity.artist }) }
            val rows = ArtistParser.parseWithRoles(raw).map { (name, role) ->
                SongArtistEntity(songId = entity.id, artistName = name, role = role)
            }
            if (rows.isNotEmpty()) {
                songIds += entity.id
                allRows += rows
            }
        }
        if (songIds.isNotEmpty()) {
            dao.replaceForSongs(songIds, allRows)
        }
    }

    private fun queueDetectedEp(
        albumName: String,
        albumArtist: String,
        releaseTypes: List<String>,
        mode: EpAutoDetectMode,
        releaseTypesCache: MutableMap<String, AlbumReleaseTypeEntity>,
        pendingReleaseTypes: MutableMap<String, AlbumReleaseTypeEntity>
    ) {
        if (albumReleaseTypeDao == null) return
        val detected = ReleaseTypeDetector.detectAutoType(albumName, releaseTypes, mode) ?: return
        val key = ReleaseTypeDetector.buildAlbumKey(albumArtist, albumName)
        if (key == "::") return
        val existing = pendingReleaseTypes[key] ?: releaseTypesCache[key]
        val existingSource = existing?.let { ReleaseTypeSource.fromId(it.source) }
        if (!ReleaseTypeDetector.shouldOverwriteExisting(existingSource, detected.second)) {
            return
        }
        val entity = AlbumReleaseTypeEntity(
            albumKey = key,
            albumName = albumName.trim(),
            albumArtist = albumArtist.trim(),
            type = detected.first.id,
            source = detected.second.id,
            updatedAtMs = System.currentTimeMillis()
        )
        releaseTypesCache[key] = entity
        pendingReleaseTypes[key] = entity
    }

    companion object {
        private const val NEW_SONG_BATCH_SIZE = 150
        private const val UPDATE_SONG_BATCH_SIZE = 100
        private const val PROGRESS_EMIT_INTERVAL_MS = 250L
    }
}
