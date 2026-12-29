package com.example.data.explorer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioHeaderParser
import com.example.model.ExplorerRecentEntry
import com.example.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

enum class ExplorerRootKind(val label: String) {
    INTERNAL("Almacenamiento interno"),
    EXTERNAL_SD("Tarjeta SD / USB"),
    SAF_FOLDER("Carpeta autorizada"),
    APP_SANDBOX("Espacio Demuvys")
}

data class ExplorerRoot(
    val id: String,
    val label: String,
    val kind: ExplorerRootKind,
    val uri: String,
    val filePath: String? = null,
    val isWritable: Boolean = true,
    val isLibraryFolder: Boolean = false
)

data class ExplorerItem(
    val uri: String,
    val name: String,
    val isDirectory: Boolean,
    val extension: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String?,
    val isAudio: Boolean,
    val isLrc: Boolean,
    val isInLibrary: Boolean,
    val filePath: String? = null,
    val parentLabel: String = ""
)

data class ExplorerBatchResult(
    val successCount: Int,
    val failedCount: Int,
    val message: String
)

/**
 * Repositorio del explorador de archivos offline:
 * - Descubre almacenamiento interno, volúmenes externos/SD/USB y carpetas autorizadas por SAF.
 * - Soporta navegación, reproducción directa de archivos externos (fuera de Room),
 *   gestión de archivos (crear carpeta, renombrar, copiar, mover, eliminar) e historial de recientes.
 */
class FileExplorerRepository(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository
) {

    fun observeRecents(): Flow<List<ExplorerRecentEntry>> =
        settingsRepository.settingsFlow.map { it.explorerRecents }

    suspend fun clearRecents() {
        settingsRepository.clearExplorerRecents()
    }

    suspend fun removeRecent(uri: String) {
        settingsRepository.removeExplorerRecent(uri)
    }

    suspend fun discoverRoots(): List<ExplorerRoot> = withContext(Dispatchers.IO) {
        val roots = mutableListOf<ExplorerRoot>()
        val seenUris = HashSet<String>()

        // 1. Almacenamiento interno estándar
        runCatching {
            val primary = Environment.getExternalStorageDirectory()
            if (primary != null && primary.exists() && primary.isDirectory) {
                val uri = Uri.fromFile(primary).toString()
                if (seenUris.add(uri)) {
                    roots += ExplorerRoot(
                        id = "internal_primary",
                        label = "Interno",
                        kind = ExplorerRootKind.INTERNAL,
                        uri = uri,
                        filePath = primary.absolutePath,
                        isWritable = primary.canWrite()
                    )
                }
            }
        }

        // 2. Volúmenes externos / SD / USB detectados por StorageManager (API 30+) o externalFilesDirs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                sm?.storageVolumes?.forEachIndexed { idx, vol ->
                    val dir = vol.directory
                    if (dir != null && dir.exists() && dir.isDirectory) {
                        val uri = Uri.fromFile(dir).toString()
                        if (seenUris.add(uri)) {
                            val label = vol.getDescription(context).takeIf { !it.isNullOrBlank() }
                                ?: if (vol.isRemovable) "SD / USB ${idx + 1}" else "Volumen ${idx + 1}"
                            roots += ExplorerRoot(
                                id = "vol_$idx",
                                label = label,
                                kind = if (vol.isRemovable) ExplorerRootKind.EXTERNAL_SD else ExplorerRootKind.INTERNAL,
                                uri = uri,
                                filePath = dir.absolutePath,
                                isWritable = dir.canWrite()
                            )
                        }
                    }
                }
            }
        } else {
            runCatching {
                context.getExternalFilesDirs(null).filterNotNull().forEachIndexed { idx, appDir ->
                    val path = appDir.absolutePath
                    val volumePath = path.substringBefore("/Android/data", "")
                    if (volumePath.isNotBlank()) {
                        val rootDir = File(volumePath)
                        if (rootDir.exists() && rootDir.isDirectory) {
                            val uri = Uri.fromFile(rootDir).toString()
                            if (seenUris.add(uri)) {
                                roots += ExplorerRoot(
                                    id = "ext_$idx",
                                    label = if (idx == 0) "Interno" else "Externo $idx",
                                    kind = if (idx == 0) ExplorerRootKind.INTERNAL else ExplorerRootKind.EXTERNAL_SD,
                                    uri = uri,
                                    filePath = rootDir.absolutePath,
                                    isWritable = rootDir.canWrite()
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Carpetas SAF con permisos persistidos y carpetas registradas en la biblioteca
        val libraryFolders = runCatching { libraryRepository.observeFolders().first() }.getOrDefault(emptyList())
        val libraryUris = libraryFolders.map { it.treeUri }.toSet()

        libraryFolders.forEach { folder ->
            if (seenUris.add(folder.treeUri)) {
                roots += ExplorerRoot(
                    id = "lib_${folder.treeUri.hashCode()}",
                    label = folder.displayName,
                    kind = ExplorerRootKind.SAF_FOLDER,
                    uri = folder.treeUri,
                    isWritable = true,
                    isLibraryFolder = true
                )
            }
        }

        runCatching {
            context.contentResolver.persistedUriPermissions.forEach { perm ->
                val uriStr = perm.uri.toString()
                if (perm.isReadPermission && seenUris.add(uriStr)) {
                    val doc = DocumentFile.fromTreeUri(context, perm.uri)
                    val label = doc?.name ?: perm.uri.lastPathSegment?.substringAfterLast(':') ?: "Carpeta SAF"
                    roots += ExplorerRoot(
                        id = "saf_${uriStr.hashCode()}",
                        label = label,
                        kind = ExplorerRootKind.SAF_FOLDER,
                        uri = uriStr,
                        isWritable = perm.isWritePermission,
                        isLibraryFolder = uriStr in libraryUris
                    )
                }
            }
        }

        // 4. Carpeta privada de Zephyr (siempre accesible y escribible para pruebas / backups / descargas locales)
        val appSandbox = context.filesDir
        val sandboxUri = Uri.fromFile(appSandbox).toString()
        if (seenUris.add(sandboxUri)) {
            roots += ExplorerRoot(
                id = "zephyr_sandbox",
                label = "Zephyr local",
                kind = ExplorerRootKind.APP_SANDBOX,
                uri = sandboxUri,
                filePath = appSandbox.absolutePath,
                isWritable = true
            )
        }

        roots
    }

    suspend fun authorizeSafFolder(treeUri: Uri): Result<ExplorerRoot> = withContext(Dispatchers.IO) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(treeUri, flags) }
                .onFailure {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            treeUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                }
            val doc = DocumentFile.fromTreeUri(context, treeUri)
            val label = doc?.name ?: treeUri.lastPathSegment?.substringAfterLast(':') ?: "Carpeta SAF"
            ExplorerRoot(
                id = "saf_${treeUri.toString().hashCode()}",
                label = label,
                kind = ExplorerRootKind.SAF_FOLDER,
                uri = treeUri.toString(),
                isWritable = doc?.canWrite() ?: false,
                isLibraryFolder = false
            )
        }
    }

    suspend fun listDirectory(
        directoryUri: String,
        audioOnly: Boolean = false
    ): Result<List<ExplorerItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val knownSongUris = libraryRepository.getAllSongsSnapshot().mapTo(HashSet()) { it.uri }
            val uri = Uri.parse(directoryUri)
            val items = mutableListOf<ExplorerItem>()

            if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) {
                val dir = File(uri.path ?: directoryUri)
                if (!dir.exists() || !dir.isDirectory) {
                    error("La carpeta no existe o no es accesible: ${dir.absolutePath}")
                }
                val children = dir.listFiles() ?: emptyArray()
                val parentLabel = dir.name.ifBlank { "Raíz" }
                for (child in children) {
                    val name = child.name
                    if (name.startsWith(".")) continue
                    val isDir = child.isDirectory
                    val ext = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
                    val isAudio = !isDir && AudioHeaderParser.isSupportedAudioFile(name, null)
                    val isLrc = !isDir && ext == "lrc"
                    if (audioOnly && !isDir && !isAudio) continue
                    val childUri = Uri.fromFile(child).toString()
                    items += ExplorerItem(
                        uri = childUri,
                        name = name,
                        isDirectory = isDir,
                        extension = ext,
                        sizeBytes = if (isDir) 0L else child.length(),
                        lastModifiedMs = child.lastModified(),
                        mimeType = if (isAudio) "audio/*" else null,
                        isAudio = isAudio,
                        isLrc = isLrc,
                        isInLibrary = childUri in knownSongUris,
                        filePath = child.absolutePath,
                        parentLabel = parentLabel
                    )
                }
            } else {
                val docId = extractSafDocumentId(uri)
                    ?: error("No hay permisos SAF sobre esta carpeta.")
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, docId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                )
                val parentLabel = DocumentFile.fromSingleUri(context, uri)?.name
                    ?: DocumentFile.fromTreeUri(context, uri)?.name
                    ?: "SAF"
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val childDocId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol) else continue
                        if (name.isNullOrBlank() || name.startsWith(".")) continue
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                        val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        val size = if (!isDir && sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val modified = if (modCol >= 0) cursor.getLong(modCol) else 0L
                        val ext = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
                        val isAudio = !isDir && AudioHeaderParser.isSupportedAudioFile(name, mime)
                        val isLrc = !isDir && ext == "lrc"
                        if (audioOnly && !isDir && !isAudio) continue
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(uri, childDocId).toString()
                        items += ExplorerItem(
                            uri = childUri,
                            name = name,
                            isDirectory = isDir,
                            extension = ext,
                            sizeBytes = size,
                            lastModifiedMs = modified,
                            mimeType = mime,
                            isAudio = isAudio,
                            isLrc = isLrc,
                            isInLibrary = childUri in knownSongUris,
                            filePath = null,
                            parentLabel = parentLabel
                        )
                    }
                }
            }

            items.sortedWith(
                compareByDescending<ExplorerItem> { it.isDirectory }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            )
        }
    }

    suspend fun buildExternalSongFromUri(
        uriStr: String,
        displayNameHint: String? = null,
        sizeHint: Long = 0L,
        folderLabel: String = "Explorador"
    ): Song? = withContext(Dispatchers.IO) {
        val existing = runCatching {
            libraryRepository.resolveSongsByUris(listOf(uriStr)).firstOrNull()
        }.getOrNull()

        if (existing != null) {
            settingsRepository.addExplorerRecent(
                ExplorerRecentEntry(
                    uri = existing.uri,
                    displayName = existing.fileName.ifBlank { existing.title },
                    extension = existing.format.lowercase(),
                    sizeBytes = existing.sizeBytes,
                    folderLabel = folderLabel,
                    openedAt = System.currentTimeMillis(),
                    isFromLibrary = true
                )
            )
            return@withContext existing
        }

        val uri = Uri.parse(uriStr)
        val resolvedName = displayNameHint?.takeIf { it.isNotBlank() }
            ?: resolveFileName(uri)
            ?: "Audio externo"
        val resolvedSize = if (sizeHint > 0L) sizeHint else resolveFileSize(uri)
        val parsed = runCatching {
            AudioHeaderParser.parse(context, uri, resolvedName, resolvedSize)
        }.getOrNull() ?: return@withContext null

        val lrcUri = findSiblingLrcUri(uri, resolvedName)
        val ext = resolvedName.substringAfterLast('.', parsed.format.lowercase()).lowercase()
        val ephemeralId = -abs(uriStr.hashCode().toLong()).coerceAtLeast(1L)

        settingsRepository.addExplorerRecent(
            ExplorerRecentEntry(
                uri = uriStr,
                displayName = resolvedName,
                extension = ext,
                sizeBytes = resolvedSize,
                folderLabel = folderLabel,
                openedAt = System.currentTimeMillis(),
                isFromLibrary = false
            )
        )

        Song(
            id = ephemeralId,
            uri = uriStr,
            fileName = resolvedName,
            folderPath = folderLabel,
            folderUri = "",
            title = parsed.title,
            artist = parsed.artist,
            album = parsed.album,
            albumArtist = parsed.albumArtist,
            year = parsed.year,
            genre = parsed.genre,
            composer = parsed.composer,
            trackNumber = parsed.trackNumber,
            discNumber = parsed.discNumber,
            durationMs = parsed.durationMs,
            sizeBytes = resolvedSize,
            format = parsed.format,
            bitDepth = parsed.bitDepth,
            sampleRate = parsed.sampleRate,
            bitrateKbps = parsed.bitrateKbps,
            channels = parsed.channels,
            lrcUri = lrcUri,
            isSingle = false,
            isFavorite = false,
            dateAdded = System.currentTimeMillis(),
            dateModified = System.currentTimeMillis(),
            containerFormat = parsed.containerFormat,
            codecName = parsed.codecName,
            isPlayable = parsed.isPlayable,
            unsupportedReason = parsed.unsupportedReason
        )
    }

    suspend fun createFolder(parentUriStr: String, folderName: String): Result<ExplorerItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanName = folderName.trim().replace("/", "_")
                require(cleanName.isNotBlank()) { "El nombre de carpeta no puede estar vacío." }
                val uri = Uri.parse(parentUriStr)
                if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) {
                    val parentDir = File(uri.path ?: parentUriStr)
                    val newDir = File(parentDir, cleanName)
                    require(!newDir.exists()) { "Ya existe una carpeta llamada '$cleanName'." }
                    check(newDir.mkdirs()) { "No se pudo crear la carpeta (sin permisos de escritura)." }
                    ExplorerItem(
                        uri = Uri.fromFile(newDir).toString(),
                        name = newDir.name,
                        isDirectory = true,
                        extension = "",
                        sizeBytes = 0L,
                        lastModifiedMs = newDir.lastModified(),
                        mimeType = null,
                        isAudio = false,
                        isLrc = false,
                        isInLibrary = false,
                        filePath = newDir.absolutePath,
                        parentLabel = parentDir.name
                    )
                } else {
                    val docId = extractSafDocumentId(uri)
                        ?: error("No hay acceso SAF de escritura en esta carpeta.")
                    val targetParentDocUri = DocumentsContract.buildDocumentUriUsingTree(uri, docId)
                    val createdUri = DocumentsContract.createDocument(
                        context.contentResolver,
                        targetParentDocUri,
                        DocumentsContract.Document.MIME_TYPE_DIR,
                        cleanName
                    ) ?: error("El proveedor SAF no permitió crear la carpeta.")
                    ExplorerItem(
                        uri = createdUri.toString(),
                        name = cleanName,
                        isDirectory = true,
                        extension = "",
                        sizeBytes = 0L,
                        lastModifiedMs = System.currentTimeMillis(),
                        mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                        isAudio = false,
                        isLrc = false,
                        isInLibrary = false,
                        parentLabel = "SAF"
                    )
                }
            }
        }

    suspend fun renameItem(item: ExplorerItem, newName: String): Result<ExplorerItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = newName.trim().replace("/", "_")
                require(clean.isNotBlank()) { "Nombre inválido." }
                val uri = Uri.parse(item.uri)
                if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) {
                    val src = File(item.filePath ?: uri.path ?: item.uri)
                    require(src.exists()) { "El elemento ya no existe." }
                    val dst = File(src.parentFile, clean)
                    require(!dst.exists()) { "Ya existe '$clean'." }
                    check(src.renameTo(dst)) { "No se pudo renombrar '${item.name}'." }
                    val ext = if (dst.isDirectory) "" else clean.substringAfterLast('.', "").lowercase()
                    item.copy(
                        uri = Uri.fromFile(dst).toString(),
                        name = dst.name,
                        extension = ext,
                        filePath = dst.absolutePath,
                        isAudio = !dst.isDirectory && AudioHeaderParser.isSupportedAudioFile(clean, null),
                        isLrc = !dst.isDirectory && ext == "lrc"
                    )
                } else {
                    val renamedUri = DocumentsContract.renameDocument(context.contentResolver, uri, clean)
                        ?: error("El almacenamiento SAF rechazó el cambio de nombre.")
                    val ext = if (item.isDirectory) "" else clean.substringAfterLast('.', "").lowercase()
                    item.copy(
                        uri = renamedUri.toString(),
                        name = clean,
                        extension = ext,
                        isAudio = !item.isDirectory && AudioHeaderParser.isSupportedAudioFile(clean, item.mimeType),
                        isLrc = !item.isDirectory && ext == "lrc"
                    )
                }
            }
        }

    suspend fun copyOrMoveItems(
        items: List<ExplorerItem>,
        targetDirUri: String,
        move: Boolean
    ): ExplorerBatchResult = withContext(Dispatchers.IO) {
        var success = 0
        var failed = 0
        val targetUri = Uri.parse(targetDirUri)
        val isFileDest = targetUri.scheme == "file" || targetUri.scheme.isNullOrBlank()
        val targetFileDir = if (isFileDest) File(targetUri.path ?: targetDirUri) else null
        val targetDocId = if (!isFileDest) extractSafDocumentId(targetUri) else null

        if ((isFileDest && (targetFileDir == null || !targetFileDir.isDirectory)) ||
            (!isFileDest && targetDocId == null)
        ) {
            return@withContext ExplorerBatchResult(0, items.size, "Carpeta destino no accesible.")
        }

        items.forEach { item ->
            val ok = runCatching {
                if (item.isDirectory) {
                    if (isFileDest && targetFileDir != null && item.filePath != null) {
                        val srcDir = File(item.filePath)
                        val dstDir = uniqueTargetFile(targetFileDir, srcDir.name)
                        srcDir.copyRecursively(dstDir, overwrite = false)
                        if (move) srcDir.deleteRecursively()
                        true
                    } else {
                        false
                    }
                } else {
                    val srcUri = Uri.parse(item.uri)
                    val mime = item.mimeType ?: "application/octet-stream"
                    if (isFileDest && targetFileDir != null) {
                        val dstFile = uniqueTargetFile(targetFileDir, item.name)
                        context.contentResolver.openInputStream(srcUri)?.use { input ->
                            dstFile.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("No se pudo leer origen.")
                        if (move) deleteSingleItemInternal(item)
                        true
                    } else if (targetDocId != null) {
                        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(targetUri, targetDocId)
                        val createdUri = DocumentsContract.createDocument(
                            context.contentResolver,
                            parentDocUri,
                            mime,
                            item.name
                        ) ?: error("No se pudo crear destino SAF.")
                        context.contentResolver.openInputStream(srcUri)?.use { input ->
                            context.contentResolver.openOutputStream(createdUri)?.use { output ->
                                input.copyTo(output)
                            } ?: error("No se pudo escribir destino SAF.")
                        } ?: error("No se pudo leer origen.")
                        if (move) deleteSingleItemInternal(item)
                        true
                    } else false
                }
            }.getOrDefault(false)
            if (ok) success++ else failed++
        }

        val verb = if (move) "movido" else "copiado"
        val msg = "$success elemento(s) ${verb}s" + if (failed > 0) " ($failed con error)" else "."
        ExplorerBatchResult(success, failed, msg)
    }

    suspend fun deleteItems(items: List<ExplorerItem>): ExplorerBatchResult = withContext(Dispatchers.IO) {
        var success = 0
        var failed = 0
        val deletedSongIds = mutableListOf<Long>()
        val knownByUri = libraryRepository.getAllSongsSnapshot().associateBy { it.uri }

        items.forEach { item ->
            val ok = runCatching { deleteSingleItemInternal(item) }.getOrDefault(false)
            if (ok) {
                success++
                settingsRepository.removeExplorerRecent(item.uri)
                knownByUri[item.uri]?.let { deletedSongIds += it.id }
            } else {
                failed++
            }
        }
        if (deletedSongIds.isNotEmpty()) {
            libraryRepository.removeSongsByIds(deletedSongIds)
        }
        val msg = "$success elemento(s) eliminado(s)" + if (failed > 0) " ($failed sin permiso)" else "."
        ExplorerBatchResult(success, failed, msg)
    }

    private fun deleteSingleItemInternal(item: ExplorerItem): Boolean {
        val uri = Uri.parse(item.uri)
        return if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) {
            val file = File(item.filePath ?: uri.path ?: item.uri)
            if (file.isDirectory) file.deleteRecursively() else file.delete()
        } else {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrElse {
                val doc = DocumentFile.fromSingleUri(context, uri)
                    ?: DocumentFile.fromTreeUri(context, uri)
                doc?.delete() ?: false
            }
        }
    }

    private fun extractSafDocumentId(uri: Uri): String? = runCatching {
        if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.getDocumentId(uri)
        } else if (DocumentsContract.isTreeUri(uri)) {
            DocumentsContract.getTreeDocumentId(uri)
        } else {
            null
        }
    }.getOrNull()

    private fun resolveFileName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.path?.let { File(it).name }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) return c.getString(0)
                }
        }
        return DocumentFile.fromSingleUri(context, uri)?.name
            ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun resolveFileSize(uri: Uri): Long {
        if (uri.scheme == "file") return uri.path?.let { File(it).length() } ?: 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) return c.getLong(0)
                }
        }
        return DocumentFile.fromSingleUri(context, uri)?.length() ?: 0L
    }

    private fun findSiblingLrcUri(audioUri: Uri, fileName: String): String? {
        val base = fileName.substringBeforeLast('.')
        if (audioUri.scheme == "file") {
            val file = File(audioUri.path ?: return null)
            val lrc = File(file.parentFile, "$base.lrc")
            return if (lrc.exists() && lrc.isFile) Uri.fromFile(lrc).toString() else null
        }
        return null
    }

    private fun uniqueTargetFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val base = desiredName.substringBeforeLast('.', desiredName)
        val ext = desiredName.substringAfterLast('.', "")
        var i = 1
        while (candidate.exists()) {
            val next = if (ext.isBlank() || base == desiredName) "${base}_$i" else "${base}_$i.$ext"
            candidate = File(dir, next)
            i++
        }
        return candidate
    }

    suspend fun importFolderToLibrary(treeUriStr: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(treeUriStr)
            require(uri.scheme == "content") {
                "Solo las carpetas autorizadas por SAF (selector de carpetas) pueden importarse a Room."
            }
            libraryRepository.addAndScanFolder(uri)
        }
    }
}
