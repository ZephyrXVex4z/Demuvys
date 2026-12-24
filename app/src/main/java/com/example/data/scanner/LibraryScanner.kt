package com.example.data.scanner

import android.content.Context
import android.net.Uri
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
import com.example.data.db.SongScanMetadataProjection
import com.example.data.preferences.SettingsRepository
import com.example.model.ArtistParser
import com.example.model.DecoderPreference
import com.example.model.EpAutoDetectMode
import com.example.model.ReleaseTypeDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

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
    private val _scanState = MutableStateFlow(ScanProgressState())
    val scanState: StateFlow<ScanProgressState> = _scanState.asStateFlow()

    // URIs recién omitidas en registerFolder() por ser duplicadas o subcarpetas de una ya registrada
    private val skippedDuplicateFolderUris = ConcurrentHashMap.newKeySet<String>()

    /**
     * Registra una carpeta SAF si no existe ya ni es subcarpeta de otra carpeta ya agregada.
     * Devuelve false cuando se omite para evitar duplicar o escanear dos veces.
     */
    suspend fun registerFolder(treeUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val treeUriStr = treeUri.toString()
        val existingFolders = folderDao.getAllFolders()
        val newDocId = extractTreeDocId(treeUri)

        for (existing in existingFolders) {
            if (existing.treeUri == treeUriStr) {
                skippedDuplicateFolderUris.add(treeUriStr)
                _scanState.value = _scanState.value.copy(
                    lastResultSummary = "La carpeta '${existing.displayName}' ya está agregada."
                )
                return@withContext false
            }
            val existingDocId = extractTreeDocId(Uri.parse(existing.treeUri))
            if (isSameOrSubtree(candidateDocId = newDocId, ancestorDocId = existingDocId)) {
                skippedDuplicateFolderUris.add(treeUriStr)
                _scanState.value = _scanState.value.copy(
                    lastResultSummary = "Esta subcarpeta ya está incluida dentro de '${existing.displayName}'."
                )
                return@withContext false
            }
        }

        skippedDuplicateFolderUris.remove(treeUriStr)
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
        if (_scanState.value.isScanning) return@withContext 0
        val folders = folderDao.getAllFolders()
        if (folders.isEmpty()) {
            _scanState.value = ScanProgressState(
                isScanning = false,
                lastResultSummary = "Sin carpetas añadidas"
            )
            return@withContext 0
        }

        _scanState.value = ScanProgressState(isScanning = true, scannedFiles = 0, currentFolder = "Iniciando...")
        var totalNewAdded = 0
        var totalUpdatedCount = 0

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
            val forceReevaluateExisting = lastRescanVersion != currentVersionCode
            val decoderPreference = settingsRepository?.getCurrentSettings()?.audioDsp?.decoderPreference
                ?: DecoderPreference.AUTO

            uniqueFolders.forEach { folder ->
                val treeUri = Uri.parse(folder.treeUri)
                val (added, updated) = scanTreeFolder(
                    treeUri = treeUri,
                    rootDisplayName = folder.displayName,
                    existingByUri = existingByUri,
                    existingByDocId = existingByDocId,
                    forceReevaluateExisting = forceReevaluateExisting,
                    decoderPreference = decoderPreference,
                    hiddenUrisGlobal = hiddenUrisGlobal,
                    hiddenDocIdsGlobal = hiddenDocIdsGlobal
                )
                totalNewAdded += added
                totalUpdatedCount += updated
                val actualFolderCount = songDao.countSongsInFolder(folder.treeUri)
                folderDao.updateFolderStats(folder.treeUri, actualFolderCount, System.currentTimeMillis())
            }

            settingsRepository?.setLastRescanAppVersion(currentVersionCode)

            val summary = if (totalUpdatedCount > 0) {
                "Reescaneo completo: $totalNewAdded pistas nuevas, $totalUpdatedCount actualizadas"
            } else {
                "Reescaneo completo: $totalNewAdded pistas nuevas"
            }
            _scanState.value = ScanProgressState(
                isScanning = false,
                scannedFiles = totalNewAdded,
                currentFolder = "",
                lastResultSummary = summary
            )
        } catch (e: Exception) {
            _scanState.value = ScanProgressState(
                isScanning = false,
                scannedFiles = totalNewAdded,
                lastResultSummary = "Error al escanear: ${e.message ?: "desconocido"}"
            )
        }
        totalNewAdded
    }

    suspend fun scanSingleFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        val treeUriStr = treeUri.toString()
        // Si registerFolder() marcó la carpeta como duplicada o subcarpeta, no volvemos a escanear
        if (skippedDuplicateFolderUris.remove(treeUriStr)) {
            return@withContext 0
        }
        if (_scanState.value.isScanning) return@withContext 0

        val doc = DocumentFile.fromTreeUri(context, treeUri)
        val displayName = doc?.name ?: "Carpeta"
        _scanState.value = ScanProgressState(isScanning = true, scannedFiles = 0, currentFolder = displayName)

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
        val forceReevaluateExisting = lastRescanVersion != currentVersionCode
        val decoderPreference = settingsRepository?.getCurrentSettings()?.audioDsp?.decoderPreference
            ?: DecoderPreference.AUTO

        val (addedCount, updatedCount) = scanTreeFolder(
            treeUri = treeUri,
            rootDisplayName = displayName,
            existingByUri = existingByUri,
            existingByDocId = existingByDocId,
            forceReevaluateExisting = forceReevaluateExisting,
            decoderPreference = decoderPreference,
            hiddenUrisGlobal = hiddenUrisGlobal,
            hiddenDocIdsGlobal = hiddenDocIdsGlobal
        )
        val actualCount = songDao.countSongsInFolder(treeUriStr)
        folderDao.updateFolderStats(treeUriStr, actualCount, System.currentTimeMillis())
        val summary = if (updatedCount > 0) {
            "Escaneadas $addedCount pistas nuevas y $updatedCount actualizadas ($actualCount total en $displayName)"
        } else {
            "Escaneadas $addedCount pistas nuevas ($actualCount total en $displayName)"
        }
        _scanState.value = ScanProgressState(
            isScanning = false,
            scannedFiles = addedCount,
            lastResultSummary = summary
        )
        addedCount
    }

    private suspend fun scanTreeFolder(
        treeUri: Uri,
        rootDisplayName: String,
        existingByUri: MutableMap<String, SongScanMetadataProjection>,
        existingByDocId: MutableMap<String, SongScanMetadataProjection>,
        forceReevaluateExisting: Boolean,
        decoderPreference: DecoderPreference,
        hiddenUrisGlobal: Set<String> = emptySet(),
        hiddenDocIdsGlobal: Set<String> = emptySet()
    ): Pair<Int, Int> {
        val resolver = context.contentResolver
        val treeUriString = treeUri.toString()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)

        // URIs previamente guardados para esta carpeta (para limpiar los que ya no existan en disco)
        val previousFolderUris = songDao.getSongUrisForFolder(treeUriString)

        val discoveredUris = HashSet<String>(512)
        val batchBuffer = ArrayList<SongEntity>(250)
        var newFilesCount = 0
        var updatedFilesCount = 0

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

        while (dirQueue.isNotEmpty()) {
            val (currentDocId, currentPath) = dirQueue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)

            data class FoundEntry(
                val docId: String,
                val name: String,
                val mime: String,
                val size: Long,
                val modified: Long,
                val uri: Uri
            )

            val audioFiles = mutableListOf<FoundEntry>()
            val lrcFilesByBaseName = HashMap<String, String>()

            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: continue
                    val mime = cursor.getString(mimeCol).orEmpty()
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val modified = if (modCol >= 0) cursor.getLong(modCol) else System.currentTimeMillis()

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
            }

            for (entry in audioFiles) {
                val uriStr = entry.uri.toString()
                val isHidden = uriStr in hiddenUrisGlobal || entry.docId in hiddenDocIdsGlobal
                if (!isHidden) {
                    discoveredUris.add(uriStr)
                }
                if (isHidden) {
                    continue
                }

                val baseName = entry.name.substringBeforeLast('.').lowercase()
                val matchingLrcUri = lrcFilesByBaseName[baseName]

                val existing = existingByUri[uriStr] ?: existingByDocId[entry.docId]
                if (existing != null) {
                    val needsReevaluation = forceReevaluateExisting ||
                        entry.size != existing.sizeBytes ||
                        entry.modified != existing.dateModified
                    if (!needsReevaluation) {
                        continue
                    }

                    val parsed = AudioHeaderParser.parse(
                        context = context,
                        uri = entry.uri,
                        fileName = entry.name,
                        sizeBytes = entry.size,
                        decoderPreference = decoderPreference
                    )
                    val credits = ArtistParser.parse(parsed.rawArtists.ifEmpty { listOf(parsed.artist) })
                    val artistDisplayText = credits.display.ifBlank { parsed.artist }
                    songDao.updateRescannedSongInfo(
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
                        unsupportedReason = parsed.unsupportedReason
                    )
                    if (credits.artists.isNotEmpty()) {
                        songDao.updateSongArtists(
                            songId = existing.id,
                            artist = artistDisplayText,
                            artistsJson = ArtistParser.encodeArtistsJson(credits.artists),
                            artistDisplay = artistDisplayText
                        )
                        syncSongArtistsForSong(existing.id, parsed.rawArtists.ifEmpty { listOf(parsed.artist) })
                    }
                    detectAndPersistEp(parsed.album, parsed.albumArtist, parsed.releaseTypes)
                    val updatedProjection = existing.copy(
                        sizeBytes = entry.size,
                        dateModified = entry.modified,
                        isPlayable = parsed.isPlayable,
                        unsupportedReason = parsed.unsupportedReason,
                        containerFormat = parsed.containerFormat,
                        codecName = parsed.codecName
                    )
                    existingByUri[uriStr] = updatedProjection
                    existingByDocId[entry.docId] = updatedProjection
                    updatedFilesCount++
                    continue
                }

                val parsed = AudioHeaderParser.parse(
                    context = context,
                    uri = entry.uri,
                    fileName = entry.name,
                    sizeBytes = entry.size,
                    decoderPreference = decoderPreference
                )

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
                    folderUri = treeUriString,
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
                detectAndPersistEp(parsed.album, parsed.albumArtist, parsed.releaseTypes)

                newFilesCount++
                if (batchBuffer.size >= 250) {
                    val toInsert = batchBuffer.toList()
                    songDao.insertSongsIgnore(toInsert)
                    syncSongArtistsForBatch(toInsert)
                    batchBuffer.clear()
                    _scanState.value = _scanState.value.copy(
                        scannedFiles = newFilesCount,
                        currentFolder = currentPath
                    )
                }
            }
        }

        if (batchBuffer.isNotEmpty()) {
            val toInsert = batchBuffer.toList()
            songDao.insertSongsIgnore(toInsert)
            syncSongArtistsForBatch(toInsert)
            batchBuffer.clear()
        }

        // Eliminar de la base de datos las canciones cuyo archivo ya no existe en la carpeta
        if (discoveredUris.isEmpty()) {
            songDao.deleteAllSongsInFolder(treeUriString)
        } else {
            val orphans = previousFolderUris.filter { it !in discoveredUris }
            orphans.chunked(500).forEach { chunk ->
                songDao.deleteSongsByUris(treeUriString, chunk)
            }
        }

        return newFilesCount to updatedFilesCount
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

    private suspend fun syncSongArtistsForSong(songId: Long, rawArtists: List<String>) {
        val dao = songArtistDao ?: return
        val rolePairs = ArtistParser.parseWithRoles(rawArtists)
        val rows = rolePairs.map { (name, role) ->
            SongArtistEntity(songId = songId, artistName = name, role = role)
        }
        dao.replaceForSong(songId, rows)
    }

    private suspend fun syncSongArtistsForBatch(entities: List<SongEntity>) {
        val dao = songArtistDao ?: return
        if (entities.isEmpty()) return
        val uris = entities.map { it.uri }
        val persisted = uris.chunked(400).flatMap { songDao.getSongsByUris(it) }
        persisted.forEach { entity ->
            val raw = ArtistParser.decodeArtistsJson(entity.artistsJson)
                .ifEmpty { listOf(entity.artistDisplay.ifBlank { entity.artist }) }
            val rows = ArtistParser.parseWithRoles(raw).map { (name, role) ->
                SongArtistEntity(songId = entity.id, artistName = name, role = role)
            }
            if (rows.isNotEmpty()) {
                dao.replaceForSong(entity.id, rows)
            }
        }
    }

    private suspend fun detectAndPersistEp(
        albumName: String,
        albumArtist: String,
        releaseTypes: List<String>
    ) {
        val dao = albumReleaseTypeDao ?: return
        val mode = settingsRepository?.getCurrentSettings()?.epSettings?.autoDetectMode
            ?: EpAutoDetectMode.TAG_OR_NAME
        val detected = ReleaseTypeDetector.detectAutoType(albumName, releaseTypes, mode) ?: return
        val key = ReleaseTypeDetector.buildAlbumKey(albumArtist, albumName)
        if (key == "::") return
        val existing = dao.getByKey(key)
        val existingSource = existing?.let { com.example.model.ReleaseTypeSource.fromId(it.source) }
        if (!ReleaseTypeDetector.shouldOverwriteExisting(existingSource, detected.second)) {
            return
        }
        dao.upsert(
            AlbumReleaseTypeEntity(
                albumKey = key,
                albumName = albumName.trim(),
                albumArtist = albumArtist.trim(),
                type = detected.first.id,
                source = detected.second.id,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }
}
