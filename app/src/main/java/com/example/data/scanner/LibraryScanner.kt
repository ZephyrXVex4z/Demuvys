package com.example.data.scanner

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.data.db.FolderDao
import com.example.data.db.SongDao
import com.example.data.db.SongEntity
import com.example.data.db.SongUserFlags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.ArrayDeque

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
 * Optimizado para bibliotecas de +10,000 canciones con inserción por lotes en Room
 * y detección automática de archivos de letras .lrc en la misma carpeta/subcarpeta.
 */
class LibraryScanner(
    private val context: Context,
    private val songDao: SongDao,
    private val folderDao: FolderDao
) {
    private val _scanState = MutableStateFlow(ScanProgressState())
    val scanState: StateFlow<ScanProgressState> = _scanState.asStateFlow()

    suspend fun registerFolder(treeUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val doc = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext false
        val name = doc.name ?: treeUri.lastPathSegment ?: "Carpeta"
        folderDao.upsertFolder(
            com.example.data.db.FolderEntity(
                treeUri = treeUri.toString(),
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
        var totalIndexed = 0

        try {
            folders.forEach { folder ->
                val treeUri = Uri.parse(folder.treeUri)
                val count = scanTreeFolder(treeUri, folder.displayName)
                totalIndexed += count
                folderDao.updateFolderStats(folder.treeUri, count, System.currentTimeMillis())
            }
            _scanState.value = ScanProgressState(
                isScanning = false,
                scannedFiles = totalIndexed,
                currentFolder = "",
                lastResultSummary = "Escaneo completo: $totalIndexed canciones"
            )
        } catch (e: Exception) {
            _scanState.value = ScanProgressState(
                isScanning = false,
                scannedFiles = totalIndexed,
                lastResultSummary = "Error al escanear: ${e.message ?: "desconocido"}"
            )
        }
        totalIndexed
    }

    suspend fun scanSingleFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        val doc = DocumentFile.fromTreeUri(context, treeUri)
        val displayName = doc?.name ?: "Carpeta"
        _scanState.value = ScanProgressState(isScanning = true, scannedFiles = 0, currentFolder = displayName)
        val count = scanTreeFolder(treeUri, displayName)
        folderDao.updateFolderStats(treeUri.toString(), count, System.currentTimeMillis())
        _scanState.value = ScanProgressState(
            isScanning = false,
            scannedFiles = count,
            lastResultSummary = "Escaneadas $count canciones en $displayName"
        )
        count
    }

    private suspend fun scanTreeFolder(treeUri: Uri, rootDisplayName: String): Int {
        val resolver = context.contentResolver
        val treeUriString = treeUri.toString()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)

        // Preservar flags del usuario (isSingle, isFavorite, dateAdded)
        val existingFlagsMap: Map<String, SongUserFlags> =
            songDao.getExistingMetadataFlagsForFolder(treeUriString).associateBy { it.uri }

        val discoveredUris = ArrayList<String>(512)
        val batchBuffer = ArrayList<SongEntity>(250)
        var totalCount = 0

        // Cola BFS para recorrido iterativo de todas las subcarpetas (sin desbordamiento de pila)
        val dirQueue = ArrayDeque<Pair<String, String>>()
        dirQueue.add(rootDocId to rootDisplayName)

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
                        dirQueue.add(docId to "$currentPath/$name")
                    } else {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        if (name.endsWith(".lrc", ignoreCase = true)) {
                            lrcFilesByBaseName[name.substringBeforeLast('.').lowercase()] = docUri.toString()
                        } else if (AudioHeaderParser.isSupportedAudioFile(name, mime)) {
                            audioFiles += FoundEntry(docId, name, mime, size, modified, docUri)
                        }
                    }
                }
            }

            for (entry in audioFiles) {
                val uriStr = entry.uri.toString()
                discoveredUris += uriStr
                val baseName = entry.name.substringBeforeLast('.').lowercase()
                val matchingLrcUri = lrcFilesByBaseName[baseName]

                val parsed = AudioHeaderParser.parse(
                    context = context,
                    uri = entry.uri,
                    fileName = entry.name,
                    sizeBytes = entry.size
                )
                val oldFlags = existingFlagsMap[uriStr]

                batchBuffer += SongEntity(
                    uri = uriStr,
                    fileName = entry.name,
                    folderPath = currentPath,
                    folderUri = treeUriString,
                    title = parsed.title,
                    artist = parsed.artist,
                    album = parsed.album,
                    albumArtist = parsed.albumArtist,
                    year = parsed.year,
                    genre = parsed.genre,
                    trackNumber = parsed.trackNumber,
                    discNumber = parsed.discNumber,
                    durationMs = parsed.durationMs,
                    sizeBytes = entry.size,
                    format = parsed.format,
                    bitDepth = parsed.bitDepth,
                    sampleRate = parsed.sampleRate,
                    bitrateKbps = parsed.bitrateKbps,
                    channels = parsed.channels,
                    lrcUri = matchingLrcUri,
                    isSingle = oldFlags?.isSingle ?: false,
                    isFavorite = oldFlags?.isFavorite ?: false,
                    dateAdded = oldFlags?.dateAdded ?: System.currentTimeMillis(),
                    dateModified = entry.modified
                )

                totalCount++
                if (batchBuffer.size >= 250) {
                    songDao.upsertSongs(batchBuffer.toList())
                    batchBuffer.clear()
                    _scanState.value = _scanState.value.copy(
                        scannedFiles = totalCount,
                        currentFolder = currentPath
                    )
                }
            }
        }

        if (batchBuffer.isNotEmpty()) {
            songDao.upsertSongs(batchBuffer.toList())
            batchBuffer.clear()
        }

        // Eliminar archivos que ya no existen en la carpeta (chunked para evitar límite SQLite de variables)
        if (discoveredUris.isEmpty()) {
            songDao.deleteAllSongsInFolder(treeUriString)
        } else if (discoveredUris.size < 900) {
            songDao.deleteRemovedSongsInFolder(treeUriString, discoveredUris)
        } else {
            val activeSet = discoveredUris.toHashSet()
            val toDelete = existingFlagsMap.keys.filter { it !in activeSet }
            toDelete.chunked(500).forEach { chunk ->
                songDao.deleteSongsByUris(treeUriString, chunk)
            }
        }

        return totalCount
    }
}
