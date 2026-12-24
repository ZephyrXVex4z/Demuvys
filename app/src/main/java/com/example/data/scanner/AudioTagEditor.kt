package com.example.data.scanner

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import com.example.text.Id3WriteVersion
import kotlin.math.abs

sealed class CoverArtUpdate {
    data object Keep : CoverArtUpdate()
    data object Remove : CoverArtUpdate()
    data class Replace(val bytes: ByteArray, val mimeType: String = "image/jpeg") : CoverArtUpdate()
}

data class AudioMetadataEdit(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val composer: String,
    val trackNumber: Int,
    val discNumber: Int,
    val year: Int,
    val coverArt: CoverArtUpdate = CoverArtUpdate.Keep,
    val createBackup: Boolean = false,
    val artists: List<String> = emptyList(),
    val albumArtists: List<String> = emptyList()
)

data class BatchAudioMetadataEdit(
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val composer: String? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val autoNumberTracks: Boolean = false,
    val coverArt: CoverArtUpdate = CoverArtUpdate.Keep,
    val createBackup: Boolean = false
)

data class TagEditOutcome(
    val fileUpdated: Boolean,
    val formatSupported: Boolean,
    val message: String,
    val validationFailed: Boolean = false,
    val backupCreatedPath: String? = null
)

data class Mp4ValidationResult(
    val isValid: Boolean,
    val error: String? = null,
    val durationMs: Long = 0L,
    val sampleCount: Long = 0L,
    val totalSampleBytes: Long = 0L
)

/**
 * Editor binario de metadatos 100% offline y de bajo consumo de RAM (streaming vía archivos temporales)
 * para FLAC (Vorbis Comment + PICTURE), MP3 (ID3v2.3) y M4A/MP4/ALAC (iTunes ilst + ajuste stco/co64).
 */
class AudioTagEditor(private val context: Context) {

    @VisibleForTesting
    internal var mediaExtractorVerifier: ((originalFile: File, editedFile: File) -> String?)? = null

    fun isEditableFormat(format: String, fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val f = format.uppercase()
        return ext in setOf("flac", "mp3", "m4a", "mp4", "alac") ||
            f in setOf("FLAC", "MP3", "M4A", "ALAC", "AAC")
    }

    suspend fun writeTagsToUri(
        uri: Uri,
        fileName: String,
        format: String,
        edit: AudioMetadataEdit,
        folderUri: String? = null,
        createBackup: Boolean = edit.createBackup,
        id3WriteVersion: Id3WriteVersion = Id3WriteVersion.V2_3_UTF16
    ): TagEditOutcome = withContext(Dispatchers.IO) {
        if (!isEditableFormat(format, fileName)) {
            return@withContext TagEditOutcome(
                fileUpdated = false,
                formatSupported = false,
                message = "Formato '$format': metadatos actualizados solo en biblioteca local."
            )
        }

        val inputTmp = File.createTempFile("zephyr_tag_in_", ".tmp", context.cacheDir)
        val outputTmp = File.createTempFile("zephyr_tag_out_", ".tmp", context.cacheDir)

        try {
            val copied = copyUriToTemp(uri, inputTmp)
            if (!copied || inputTmp.length() < 12L) {
                return@withContext TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = true,
                    message = "No se pudo leer el archivo original."
                )
            }

            val ext = detectFormat(inputTmp, fileName, format)
            val transformed = when (ext) {
                "FLAC" -> editFlacFile(inputTmp, outputTmp, edit)
                "MP3" -> editMp3File(inputTmp, outputTmp, edit, id3WriteVersion)
                "M4A" -> editMp4File(inputTmp, outputTmp, edit)
                else -> false
            }

            if (!transformed || outputTmp.length() < 12L) {
                return@withContext TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = false,
                    validationFailed = (ext == "M4A"),
                    message = "Estructura binaria no compatible; archivo original intacto."
                )
            }

            if (ext == "M4A") {
                val validation = validateMp4Output(
                    originalFile = inputTmp,
                    editedFile = outputTmp,
                    verifyWithMediaExtractor = true
                )
                if (!validation.isValid) {
                    return@withContext TagEditOutcome(
                        fileUpdated = false,
                        formatSupported = true,
                        validationFailed = true,
                        message = "Validación M4A fallida; archivo original intacto: ${validation.error ?: "estructura inválida"}."
                    )
                }
            }

            // Validar el archivo reescrito antes de reemplazar el original
            val postValidation = AudioHeaderParser.validateAudioFile(
                context = context,
                uri = Uri.fromFile(outputTmp),
                fileName = fileName,
                sizeBytes = outputTmp.length()
            )
            if (postValidation != null) {
                return@withContext TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = true,
                    validationFailed = true,
                    message = "Validación posterior fallida; archivo original intacto (${postValidation.second})."
                )
            }

            val backupPath = if (createBackup) {
                createOriginalBackup(
                    uri = uri,
                    originalCopy = inputTmp,
                    fileName = fileName,
                    folderUri = folderUri
                )
            } else {
                null
            }

            val wroteBack = writeTempToUri(outputTmp, uri)
            if (wroteBack) {
                val backupSuffix = if (backupPath != null) " Copia .bak creada." else ""
                TagEditOutcome(
                    fileUpdated = true,
                    formatSupported = true,
                    message = "Metadatos guardados en el archivo ($ext) y en Room.$backupSuffix",
                    backupCreatedPath = backupPath
                )
            } else {
                TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = true,
                    message = "Carpeta SAF sin permiso de escritura; cambios guardados solo en MuZicBit.",
                    backupCreatedPath = backupPath
                )
            }
        } catch (e: Exception) {
            TagEditOutcome(
                fileUpdated = false,
                formatSupported = true,
                message = "Solo guardado en MuZicBit (${e.message ?: "error de escritura"})."
            )
        } finally {
            inputTmp.delete()
            outputTmp.delete()
        }
    }

    /**
     * Escribe o limpia la calificación en estrellas dentro de las etiquetas del archivo cuando el formato
     * lo permite (MP3: ID3v2.3 POPM; FLAC: Vorbis Comment `RATING`), conservando todos los demás tags.
     */
    suspend fun writeRatingToUri(
        uri: Uri,
        fileName: String,
        format: String,
        ratingStars: Float
    ): TagEditOutcome = withContext(Dispatchers.IO) {
        val extGuess = fileName.substringAfterLast('.', "").lowercase()
        val f = format.uppercase()
        val potentiallySupported = extGuess in setOf("mp3", "flac") || f in setOf("MP3", "FLAC")
        if (!potentiallySupported) {
            return@withContext TagEditOutcome(
                fileUpdated = false,
                formatSupported = false,
                message = "Formato '$format': calificación guardada en la app."
            )
        }

        val inputTmp = File.createTempFile("zephyr_rate_in_", ".tmp", context.cacheDir)
        val outputTmp = File.createTempFile("zephyr_rate_out_", ".tmp", context.cacheDir)
        try {
            if (!copyUriToTemp(uri, inputTmp) || inputTmp.length() < 4L) {
                return@withContext TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = true,
                    message = "No se pudo leer el archivo para escribir etiqueta; calificación guardada en la app."
                )
            }
            val detected = detectFormat(inputTmp, fileName, format)
            val transformed = when (detected) {
                "FLAC" -> writeFlacRating(inputTmp, outputTmp, ratingStars)
                "MP3" -> writeMp3PopmRating(inputTmp, outputTmp, ratingStars)
                else -> false
            }
            if (!transformed || outputTmp.length() < 4L) {
                return@withContext TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = false,
                    message = "Formato '$detected' sin soporte de etiqueta; calificación guardada en la app."
                )
            }
            val wroteBack = writeTempToUri(outputTmp, uri)
            if (wroteBack) {
                TagEditOutcome(
                    fileUpdated = true,
                    formatSupported = true,
                    message = if (ratingStars > 0f) {
                        "Etiqueta de calificación escrita en $detected."
                    } else {
                        "Etiqueta de calificación limpiada en $detected."
                    }
                )
            } else {
                TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = true,
                    message = "Carpeta SAF sin permiso de escritura; calificación guardada solo en MuZicBit."
                )
            }
        } catch (e: Exception) {
            TagEditOutcome(
                fileUpdated = false,
                formatSupported = true,
                message = "Solo guardado en MuZicBit (${e.message ?: "error de escritura"})."
            )
        } finally {
            inputTmp.delete()
            outputTmp.delete()
        }
    }

    fun writeFlacRating(inputFile: File, outputFile: File, ratingStars: Float): Boolean {
        RandomAccessFile(inputFile, "r").use { raf ->
            val magic = ByteArray(4)
            if (raf.read(magic) != 4 || String(magic, Charsets.ISO_8859_1) != "fLaC") {
                return false
            }
            data class FlacBlock(val type: Int, val payload: ByteArray)
            val preservedBlocks = mutableListOf<FlacBlock>()
            var existingComments = LinkedHashMap<String, String>()
            var audioOffset = 4L

            while (raf.filePointer + 4 <= raf.length()) {
                val hdr = ByteArray(4)
                raf.readFully(hdr)
                val b0 = hdr[0].toInt() and 0xFF
                val isLast = (b0 and 0x80) != 0
                val blockType = b0 and 0x7F
                val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                    ((hdr[2].toInt() and 0xFF) shl 8) or
                    (hdr[3].toInt() and 0xFF)
                if (len < 0 || raf.filePointer + len > raf.length()) return false
                val payload = ByteArray(len)
                raf.readFully(payload)
                if (blockType == 4) {
                    existingComments = parseVorbisCommentPayload(payload)
                } else {
                    preservedBlocks += FlacBlock(blockType, payload)
                }
                audioOffset = raf.filePointer
                if (isLast) break
            }

            val updatedComments = LinkedHashMap(existingComments)
            if (ratingStars > 0.05f) {
                val pct = kotlin.math.round(ratingStars * 20f).toInt().coerceIn(10, 100)
                updatedComments["RATING"] = pct.toString()
            } else {
                updatedComments.remove("RATING")
            }

            val finalBlocks = mutableListOf<FlacBlock>()
            preservedBlocks.filter { it.type == 0 }.forEach { finalBlocks += it }
            if (finalBlocks.isEmpty()) return false
            preservedBlocks.filter { it.type != 0 && it.type != 6 }.forEach { finalBlocks += it }
            finalBlocks += FlacBlock(4, buildVorbisCommentPayload(updatedComments))
            preservedBlocks.filter { it.type == 6 }.forEach { finalBlocks += it }

            FileOutputStream(outputFile).use { out ->
                out.write("fLaC".toByteArray(Charsets.ISO_8859_1))
                finalBlocks.forEachIndexed { idx, block ->
                    val isLast = idx == finalBlocks.lastIndex
                    val firstByte = (if (isLast) 0x80 else 0x00) or (block.type and 0x7F)
                    val len = block.payload.size
                    out.write(firstByte)
                    out.write((len ushr 16) and 0xFF)
                    out.write((len ushr 8) and 0xFF)
                    out.write(len and 0xFF)
                    out.write(block.payload)
                }
                raf.seek(audioOffset)
                val buffer = ByteArray(65_536)
                while (true) {
                    val r = raf.read(buffer)
                    if (r <= 0) break
                    out.write(buffer, 0, r)
                }
                out.flush()
            }
            return true
        }
    }

    fun writeMp3PopmRating(inputFile: File, outputFile: File, ratingStars: Float): Boolean {
        data class Id3Frame(val id: String, val flags: ByteArray, val data: ByteArray)
        RandomAccessFile(inputFile, "r").use { raf ->
            var audioOffset = 0L
            val preservedFrames = mutableListOf<Id3Frame>()

            if (raf.length() >= 10) {
                val hdr = ByteArray(10)
                raf.readFully(hdr)
                if (hdr[0] == 'I'.code.toByte() && hdr[1] == 'D'.code.toByte() && hdr[2] == '3'.code.toByte()) {
                    val major = hdr[3].toInt() and 0xFF
                    val tagSize = decodeSynchsafe(hdr, 6)
                    val tagEnd = (10L + tagSize).coerceAtMost(raf.length())
                    audioOffset = tagEnd

                    if (major == 3 || major == 4) {
                        val tagBytes = ByteArray((tagEnd - 10L).toInt())
                        raf.readFully(tagBytes)
                        var pos = 0
                        while (pos + 10 <= tagBytes.size) {
                            val id = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
                            if (id[0] == '\u0000') break
                            val frameSize = if (major == 4) {
                                decodeSynchsafe(tagBytes, pos + 4)
                            } else {
                                ((tagBytes[pos + 4].toInt() and 0xFF) shl 24) or
                                    ((tagBytes[pos + 5].toInt() and 0xFF) shl 16) or
                                    ((tagBytes[pos + 6].toInt() and 0xFF) shl 8) or
                                    (tagBytes[pos + 7].toInt() and 0xFF)
                            }
                            if (frameSize <= 0 || pos + 10 + frameSize > tagBytes.size) break
                            val flags = byteArrayOf(tagBytes[pos + 8], tagBytes[pos + 9])
                            val payload = tagBytes.copyOfRange(pos + 10, pos + 10 + frameSize)
                            pos += 10 + frameSize
                            if (id != "POPM") {
                                preservedFrames += Id3Frame(id, flags, payload)
                            }
                        }
                    }
                }
            }

            if (audioOffset == 0L && ratingStars <= 0.05f) {
                FileInputStream(inputFile).use { input ->
                    FileOutputStream(outputFile).use { out ->
                        input.copyTo(out, 65_536)
                        out.flush()
                    }
                }
                return true
            }

            val framesOut = ByteArrayOutputStream()
            preservedFrames.forEach { frame ->
                writeId3v23Frame(framesOut, frame.id, frame.flags, frame.data)
            }

            if (ratingStars > 0.05f) {
                val popmOut = ByteArrayOutputStream()
                popmOut.write("MuZicBit".toByteArray(Charsets.ISO_8859_1))
                popmOut.write(0x00)
                popmOut.write(ratingStarsToPopmByte(ratingStars))
                popmOut.write(byteArrayOf(0, 0, 0, 0))
                writeId3v23Frame(framesOut, "POPM", byteArrayOf(0, 0), popmOut.toByteArray())
            }

            val allFramesBytes = framesOut.toByteArray()
            FileOutputStream(outputFile).use { out ->
                out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
                out.write(encodeSynchsafe(allFramesBytes.size))
                out.write(allFramesBytes)

                raf.seek(audioOffset)
                val buffer = ByteArray(65_536)
                while (true) {
                    val r = raf.read(buffer)
                    if (r <= 0) break
                    out.write(buffer, 0, r)
                }
                out.flush()
            }
            return true
        }
    }

    private fun ratingStarsToPopmByte(ratingStars: Float): Int {
        val halfSteps = kotlin.math.round(ratingStars.coerceIn(0.5f, 5.0f) * 2f).toInt()
        return when (halfSteps) {
            1 -> 16
            2 -> 1
            3 -> 32
            4 -> 64
            5 -> 96
            6 -> 128
            7 -> 160
            8 -> 196
            9 -> 224
            else -> 255
        }
    }

    private fun copyUriToTemp(uri: Uri, dest: File): Boolean {
        return runCatching {
            if (uri.scheme == "file") {
                val src = File(uri.path ?: return false)
                src.inputStream().use { input ->
                    FileOutputStream(dest).use { out -> input.copyTo(out, 65_536) }
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { out -> input.copyTo(out, 65_536) }
                } ?: return false
            }
            true
        }.getOrDefault(false)
    }

    private fun writeTempToUri(src: File, uri: Uri): Boolean {
        if (uri.scheme == "file") {
            return runCatching {
                val target = File(uri.path ?: return false)
                FileInputStream(src).use { input ->
                    FileOutputStream(target, false).use { out ->
                        input.copyTo(out, 65_536)
                        out.flush()
                    }
                }
                true
            }.getOrDefault(false)
        }

        val viaStream = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                FileInputStream(src).use { input ->
                    input.copyTo(out, 65_536)
                    out.flush()
                }
            } != null
        }.getOrDefault(false)
        if (viaStream) return true

        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "rwt")?.use { pfd ->
                FileOutputStream(pfd.fileDescriptor).use { out ->
                    out.channel.truncate(0L)
                    FileInputStream(src).use { input ->
                        input.copyTo(out, 65_536)
                    }
                    out.flush()
                }
            } != null
        }.getOrDefault(false)
    }

    private fun detectFormat(file: File, fileName: String, format: String): String {
        val magic = ByteArray(12)
        RandomAccessFile(file, "r").use { raf ->
            raf.read(magic)
        }
        if (magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
            magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte()
        ) return "FLAC"

        if (magic[4] == 'f'.code.toByte() && magic[5] == 't'.code.toByte() &&
            magic[6] == 'y'.code.toByte() && magic[7] == 'p'.code.toByte()
        ) return "M4A"

        if (magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() &&
            magic[2] == '3'.code.toByte()
        ) return "MP3"

        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            ext == "flac" || format.equals("FLAC", true) -> "FLAC"
            ext == "mp3" || format.equals("MP3", true) -> "MP3"
            ext in setOf("m4a", "mp4", "alac") || format.uppercase() in setOf("M4A", "ALAC", "AAC") -> "M4A"
            else -> format.uppercase()
        }
    }

    // =========================================================================
    // 1. FLAC (Vorbis Comment block 4 + Picture block 6)
    // =========================================================================

    fun editFlacFile(inputFile: File, outputFile: File, edit: AudioMetadataEdit): Boolean {
        RandomAccessFile(inputFile, "r").use { raf ->
            val magic = ByteArray(4)
            if (raf.read(magic) != 4 || String(magic, Charsets.ISO_8859_1) != "fLaC") {
                return false
            }

            data class FlacBlock(val type: Int, val payload: ByteArray)

            val preservedBlocks = mutableListOf<FlacBlock>()
            val preservedCommentPairs = mutableListOf<Pair<String, String>>()
            val managedVorbisKeys = setOf(
                "TITLE", "ARTIST", "ARTISTS", "ALBUM", "ALBUMARTIST", "ALBUMARTISTS",
                "GENRE", "COMPOSER", "TRACKNUMBER", "DISCNUMBER", "DATE"
            )
            var audioOffset = 4L

            while (raf.filePointer + 4 <= raf.length()) {
                val hdr = ByteArray(4)
                raf.readFully(hdr)
                val b0 = hdr[0].toInt() and 0xFF
                val isLast = (b0 and 0x80) != 0
                val blockType = b0 and 0x7F
                val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                    ((hdr[2].toInt() and 0xFF) shl 8) or
                    (hdr[3].toInt() and 0xFF)
                if (len < 0 || raf.filePointer + len > raf.length()) return false

                val payload = ByteArray(len)
                raf.readFully(payload)

                when (blockType) {
                    4 -> {
                        parseVorbisCommentPairs(payload).forEach { (k, v) ->
                            if (k !in managedVorbisKeys) preservedCommentPairs.add(k to v)
                        }
                    }
                    6 -> if (edit.coverArt is CoverArtUpdate.Keep) {
                        preservedBlocks += FlacBlock(6, payload)
                    }
                    else -> preservedBlocks += FlacBlock(blockType, payload)
                }

                audioOffset = raf.filePointer
                if (isLast) break
            }

            val updatedPairs = mutableListOf<Pair<String, String>>()
            updatedPairs.addAll(preservedCommentPairs)
            fun addIfPresent(k: String, v: String) {
                val clean = v.replace("\u0000", "").trim()
                if (clean.isNotEmpty()) updatedPairs.add(k to clean)
            }
            addIfPresent("TITLE", edit.title)
            val artistValues = if (edit.artists.isNotEmpty()) {
                edit.artists.map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }
            } else {
                com.example.model.ArtistParser.splitForWriting(edit.artist)
            }
            artistValues.forEach { addIfPresent("ARTIST", it) }
            addIfPresent("ALBUM", edit.album)
            val albumArtistValues = if (edit.albumArtists.isNotEmpty()) {
                edit.albumArtists.map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }
            } else {
                com.example.model.ArtistParser.splitForWriting(edit.albumArtist)
            }
            albumArtistValues.forEach { addIfPresent("ALBUMARTIST", it) }
            addIfPresent("GENRE", edit.genre)
            addIfPresent("COMPOSER", edit.composer)
            addIfPresent("TRACKNUMBER", edit.trackNumber.takeIf { it > 0 }?.toString().orEmpty())
            addIfPresent("DISCNUMBER", edit.discNumber.takeIf { it > 0 }?.toString().orEmpty())
            addIfPresent("DATE", edit.year.takeIf { it > 0 }?.toString().orEmpty())

            val finalBlocks = mutableListOf<FlacBlock>()
            // STREAMINFO (0) siempre primero
            preservedBlocks.filter { it.type == 0 }.forEach { finalBlocks += it }
            if (finalBlocks.isEmpty()) return false
            preservedBlocks.filter { it.type != 0 && it.type != 6 }.forEach { finalBlocks += it }
            finalBlocks += FlacBlock(4, buildVorbisCommentPayloadPairs(updatedPairs))

            when (val art = edit.coverArt) {
                is CoverArtUpdate.Keep -> preservedBlocks.filter { it.type == 6 }.forEach { finalBlocks += it }
                is CoverArtUpdate.Remove -> Unit
                is CoverArtUpdate.Replace -> finalBlocks += FlacBlock(6, buildFlacPicturePayload(art.bytes, art.mimeType))
            }

            FileOutputStream(outputFile).use { out ->
                out.write("fLaC".toByteArray(Charsets.ISO_8859_1))
                finalBlocks.forEachIndexed { idx, block ->
                    val isLast = idx == finalBlocks.lastIndex
                    val firstByte = (if (isLast) 0x80 else 0x00) or (block.type and 0x7F)
                    val len = block.payload.size
                    out.write(firstByte)
                    out.write((len ushr 16) and 0xFF)
                    out.write((len ushr 8) and 0xFF)
                    out.write(len and 0xFF)
                    out.write(block.payload)
                }
                raf.seek(audioOffset)
                val buffer = ByteArray(65_536)
                while (true) {
                    val r = raf.read(buffer)
                    if (r <= 0) break
                    out.write(buffer, 0, r)
                }
                out.flush()
            }
            return true
        }
    }

    private fun parseVorbisCommentPairs(payload: ByteArray): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        if (payload.size < 8) return list
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = bb.getInt()
        if (vendorLen < 0 || 8 + vendorLen > payload.size) return list
        bb.position(4 + vendorLen)
        val count = bb.getInt()
        for (i in 0 until count) {
            if (bb.remaining() < 4) break
            val len = bb.getInt()
            if (len < 0 || len > bb.remaining()) break
            val bytes = ByteArray(len)
            bb.get(bytes)
            val entry = com.example.text.TextEncodingFixer.decodeGenericTagBytes(bytes)
            val eqIdx = entry.indexOf('=')
            if (eqIdx > 0) {
                val key = entry.substring(0, eqIdx).uppercase()
                val value = entry.substring(eqIdx + 1)
                list.add(key to value)
            }
        }
        return list
    }

    private fun parseVorbisCommentPayload(payload: ByteArray): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        parseVorbisCommentPairs(payload).forEach { (k, v) -> map[k] = v }
        return map
    }

    private fun buildVorbisCommentPayloadPairs(comments: List<Pair<String, String>>): ByteArray {
        val vendor = "Zephyr TagLib".toByteArray(Charsets.UTF_8)
        val encoded = comments
            .filter { it.second.isNotBlank() }
            .map { "${it.first}=${it.second}".toByteArray(Charsets.UTF_8) }

        val out = ByteArrayOutputStream()
        writeIntLE(out, vendor.size)
        out.write(vendor)
        writeIntLE(out, encoded.size)
        encoded.forEach { bytes ->
            writeIntLE(out, bytes.size)
            out.write(bytes)
        }
        return out.toByteArray()
    }

    private fun buildVorbisCommentPayload(comments: Map<String, String>): ByteArray {
        return buildVorbisCommentPayloadPairs(comments.entries.map { it.key to it.value })
    }

    private fun buildFlacPicturePayload(imageBytes: ByteArray, mimeType: String): ByteArray {
        val mime = mimeType.toByteArray(Charsets.US_ASCII)
        val out = ByteArrayOutputStream()
        writeIntBE(out, 3) // Front cover
        writeIntBE(out, mime.size)
        out.write(mime)
        writeIntBE(out, 0) // description length
        writeIntBE(out, 0) // width
        writeIntBE(out, 0) // height
        writeIntBE(out, 0) // depth
        writeIntBE(out, 0) // colors
        writeIntBE(out, imageBytes.size)
        out.write(imageBytes)
        return out.toByteArray()
    }

    // =========================================================================
    // 2. MP3 (ID3v2.3 UTF-16LE o ID3v2.4 UTF-8)
    // =========================================================================

    fun editMp3File(
        inputFile: File,
        outputFile: File,
        edit: AudioMetadataEdit,
        id3WriteVersion: Id3WriteVersion = Id3WriteVersion.V2_3_UTF16
    ): Boolean {
        val writeV24 = id3WriteVersion == Id3WriteVersion.V2_4_UTF8
        val managedFrameIds = setOf("TIT2", "TPE1", "TALB", "TPE2", "TCON", "TCOM", "TRCK", "TPOS", "TYER", "TDRC")
        data class Id3Frame(val id: String, val flags: ByteArray, val data: ByteArray)

        RandomAccessFile(inputFile, "r").use { raf ->
            var audioOffset = 0L
            val preservedFrames = mutableListOf<Id3Frame>()

            if (raf.length() >= 10) {
                val hdr = ByteArray(10)
                raf.readFully(hdr)
                if (hdr[0] == 'I'.code.toByte() && hdr[1] == 'D'.code.toByte() && hdr[2] == '3'.code.toByte()) {
                    val major = hdr[3].toInt() and 0xFF
                    val tagSize = decodeSynchsafe(hdr, 6)
                    val tagEnd = (10L + tagSize).coerceAtMost(raf.length())
                    audioOffset = tagEnd

                    if (major == 3 || major == 4) {
                        val tagBytes = ByteArray((tagEnd - 10L).toInt())
                        raf.readFully(tagBytes)
                        var pos = 0
                        while (pos + 10 <= tagBytes.size) {
                            val id = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
                            if (id[0] == '\u0000') break
                            val frameSize = if (major == 4) {
                                decodeSynchsafe(tagBytes, pos + 4)
                            } else {
                                ((tagBytes[pos + 4].toInt() and 0xFF) shl 24) or
                                    ((tagBytes[pos + 5].toInt() and 0xFF) shl 16) or
                                    ((tagBytes[pos + 6].toInt() and 0xFF) shl 8) or
                                    (tagBytes[pos + 7].toInt() and 0xFF)
                            }
                            if (frameSize <= 0 || pos + 10 + frameSize > tagBytes.size) break
                            val flags = byteArrayOf(tagBytes[pos + 8], tagBytes[pos + 9])
                            val payload = tagBytes.copyOfRange(pos + 10, pos + 10 + frameSize)
                            pos += 10 + frameSize

                            if (id == "APIC") {
                                if (edit.coverArt is CoverArtUpdate.Keep) {
                                    preservedFrames += Id3Frame(id, flags, payload)
                                }
                            } else if (id !in managedFrameIds) {
                                preservedFrames += Id3Frame(id, flags, payload)
                            }
                        }
                    }
                }
            }

            val framesOut = ByteArrayOutputStream()
            fun writeFrame(id: String, flags: ByteArray, payload: ByteArray) {
                if (writeV24) {
                    writeId3v24Frame(framesOut, id, flags, payload)
                } else {
                    writeId3v23Frame(framesOut, id, flags, payload)
                }
            }

            fun writeTextFrame(id: String, value: String) {
                if (value.isBlank()) return
                val payload = if (writeV24) {
                    val utf8 = value.toByteArray(Charsets.UTF_8)
                    ByteArray(1 + utf8.size).apply {
                        this[0] = 0x03 // UTF-8 sin BOM (ID3v2.4)
                        System.arraycopy(utf8, 0, this, 1, utf8.size)
                    }
                } else {
                    val utf16 = value.toByteArray(Charsets.UTF_16LE)
                    ByteArray(3 + utf16.size).apply {
                        this[0] = 0x01 // UTF-16 con BOM (ID3v2.3)
                        this[1] = 0xFF.toByte()
                        this[2] = 0xFE.toByte()
                        System.arraycopy(utf16, 0, this, 3, utf16.size)
                    }
                }
                writeFrame(id, byteArrayOf(0, 0), payload)
            }

            val artistValues = if (edit.artists.isNotEmpty()) {
                edit.artists.map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }
            } else {
                com.example.model.ArtistParser.splitForWriting(edit.artist)
            }
            val albumArtistValues = if (edit.albumArtists.isNotEmpty()) {
                edit.albumArtists.map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }
            } else {
                com.example.model.ArtistParser.splitForWriting(edit.albumArtist)
            }
            val serializedArtist = if (writeV24) {
                com.example.model.ArtistParser.joinForId3v24(artistValues)
            } else {
                com.example.model.ArtistParser.joinForId3v23(artistValues)
            }.ifBlank { edit.artist }
            val serializedAlbumArtist = if (writeV24) {
                com.example.model.ArtistParser.joinForId3v24(albumArtistValues)
            } else {
                com.example.model.ArtistParser.joinForId3v23(albumArtistValues)
            }.ifBlank { edit.albumArtist }

            writeTextFrame("TIT2", edit.title)
            writeTextFrame("TPE1", serializedArtist)
            writeTextFrame("TALB", edit.album)
            writeTextFrame("TPE2", serializedAlbumArtist)
            writeTextFrame("TCON", edit.genre)
            writeTextFrame("TCOM", edit.composer)
            if (edit.trackNumber > 0) writeTextFrame("TRCK", edit.trackNumber.toString())
            if (edit.discNumber > 0) writeTextFrame("TPOS", edit.discNumber.toString())
            if (edit.year > 0) {
                writeTextFrame(if (writeV24) "TDRC" else "TYER", edit.year.toString())
            }

            preservedFrames.forEach { frame ->
                writeFrame(frame.id, frame.flags, frame.data)
            }

            if (edit.coverArt is CoverArtUpdate.Replace) {
                val mimeBytes = edit.coverArt.mimeType.toByteArray(Charsets.ISO_8859_1)
                val apic = ByteArrayOutputStream()
                apic.write(0x00) // ISO-8859-1 MIME
                apic.write(mimeBytes)
                apic.write(0x00) // null terminator
                apic.write(0x03) // Front cover
                apic.write(0x00) // empty description
                apic.write(edit.coverArt.bytes)
                writeFrame("APIC", byteArrayOf(0, 0), apic.toByteArray())
            }

            val allFramesBytes = framesOut.toByteArray()
            val versionMajor: Byte = if (writeV24) 4 else 3
            FileOutputStream(outputFile).use { out ->
                out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), versionMajor, 0, 0))
                out.write(encodeSynchsafe(allFramesBytes.size))
                out.write(allFramesBytes)

                raf.seek(audioOffset)
                val buffer = ByteArray(65_536)
                while (true) {
                    val r = raf.read(buffer)
                    if (r <= 0) break
                    out.write(buffer, 0, r)
                }
                out.flush()
            }
            return true
        }
    }

    private fun writeId3v23Frame(out: ByteArrayOutputStream, id: String, flags: ByteArray, payload: ByteArray) {
        out.write(id.toByteArray(Charsets.ISO_8859_1), 0, 4)
        writeIntBE(out, payload.size)
        out.write(flags, 0, 2)
        out.write(payload)
    }

    private fun writeId3v24Frame(out: ByteArrayOutputStream, id: String, flags: ByteArray, payload: ByteArray) {
        out.write(id.toByteArray(Charsets.ISO_8859_1), 0, 4)
        out.write(encodeSynchsafe(payload.size))
        out.write(flags, 0, 2)
        out.write(payload)
    }

    // =========================================================================
    // 3. M4A / MP4 / ALAC (moov/udta/meta/ilst + stco/co64 offset relocation)
    // =========================================================================

    private data class Mp4BoxRange(
        val type: String,
        val start: Long,
        val size: Long
    )

    fun editMp4File(inputFile: File, outputFile: File, edit: AudioMetadataEdit): Boolean {
        RandomAccessFile(inputFile, "r").use { raf ->
            val fileLen = raf.length()
            val topBoxes = mutableListOf<Mp4BoxRange>()
            var pos = 0L
            val hdr = ByteArray(16)
            while (pos + 8 <= fileLen) {
                raf.seek(pos)
                raf.read(hdr, 0, 8)
                val size32 = ByteBuffer.wrap(hdr, 0, 4).order(ByteOrder.BIG_ENDIAN).getInt().toLong() and 0xFFFFFFFFL
                val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
                val headerSize = if (size32 == 1L) 16 else 8
                val actualSize = when (size32) {
                    0L -> fileLen - pos
                    1L -> {
                        if (pos + 16 > fileLen) return false
                        raf.read(hdr, 8, 8)
                        ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).getLong()
                    }
                    else -> size32
                }
                if (actualSize < headerSize || pos + actualSize > fileLen) return false
                topBoxes += Mp4BoxRange(type, pos, actualSize)
                pos += actualSize
            }
            if (pos != fileLen) return false

            val moovBox = topBoxes.find { it.type == "moov" } ?: return false
            if (moovBox.size > 32L * 1024L * 1024L) return false

            val oldMoovBytes = ByteArray(moovBox.size.toInt())
            raf.seek(moovBox.start)
            raf.readFully(oldMoovBytes)

            val rebuiltMoov = rebuildMoovBox(oldMoovBytes, edit) ?: return false
            val oldMoovEnd = moovBox.start + moovBox.size
            val delta = rebuiltMoov.size.toLong() - moovBox.size
            val finalMoovBytes = if (delta != 0L) {
                shiftMp4ChunkOffsets(rebuiltMoov, thresholdOffset = oldMoovEnd, delta = delta) ?: return false
            } else {
                rebuiltMoov
            }

            FileOutputStream(outputFile).use { out ->
                // Copiar bytes anteriores a moov (funciona tanto con moov al inicio como con moov al final tras mdat)
                copyRange(raf, 0L, moovBox.start, out)
                // Escribir nuevo moov
                out.write(finalMoovBytes)
                // Copiar bytes posteriores a moov (ej. mdat cuando moov está al inicio)
                copyRange(raf, oldMoovEnd, fileLen - oldMoovEnd, out)
                out.flush()
            }
            return true
        }
    }

    /**
     * Valida un M4A temporal antes de sobrescribir el original:
     * 1. Todos los átomos top-level y el árbol dentro de moov son íntegros (sin tamaños inválidos/truncados).
     * 2. Existe pista de audio en stsd y los offsets stco/co64 caen dentro de mdat.
     * 3. La duración (mvhd/mdhd) y el conteo/tamaños de muestras (stsz) coinciden con el original.
     * 4. MediaExtractor abre el archivo editado con al menos una pista de audio y duración coherente.
     */
    fun validateMp4Output(
        originalFile: File,
        editedFile: File,
        verifyWithMediaExtractor: Boolean = true
    ): Mp4ValidationResult {
        val origSnapshot = parseMp4IntegritySnapshot(originalFile)
            ?: return Mp4ValidationResult(false, error = "El archivo M4A original no tiene una estructura MP4 válida.")
        val editSnapshot = parseMp4IntegritySnapshot(editedFile)
            ?: return Mp4ValidationResult(false, error = "El archivo M4A editado tiene átomos corruptos o truncados.")

        if (!editSnapshot.hasFtyp || !editSnapshot.hasMoov || !editSnapshot.hasMdat) {
            return Mp4ValidationResult(false, error = "Faltan átomos obligatorios (ftyp/moov/mdat) en el M4A editado.")
        }
        if (!editSnapshot.hasAudioStsd) {
            return Mp4ValidationResult(false, error = "No se encontró pista de audio válida en stsd del M4A editado.")
        }
        if (origSnapshot.stszTracks.isEmpty() || editSnapshot.stszTracks.isEmpty()) {
            return Mp4ValidationResult(false, error = "Tabla de muestras stsz ausente en M4A.")
        }
        if (origSnapshot.stszTracks.size != editSnapshot.stszTracks.size) {
            return Mp4ValidationResult(false, error = "El número de tablas stsz cambió (${origSnapshot.stszTracks.size} vs ${editSnapshot.stszTracks.size}).")
        }
        for (i in origSnapshot.stszTracks.indices) {
            val a = origSnapshot.stszTracks[i]
            val b = editSnapshot.stszTracks[i]
            if (a.sampleCount != b.sampleCount ||
                a.uniformSampleSize != b.uniformSampleSize ||
                a.totalSampleBytes != b.totalSampleBytes ||
                a.tableSha256 != b.tableSha256
            ) {
                return Mp4ValidationResult(
                    false,
                    error = "stsz no coincide en pista ${i + 1} (muestras ${a.sampleCount} vs ${b.sampleCount}, bytes ${a.totalSampleBytes} vs ${b.totalSampleBytes})."
                )
            }
        }
        if (origSnapshot.mvhdDurationMs != editSnapshot.mvhdDurationMs ||
            origSnapshot.mdhdDurationsMs != editSnapshot.mdhdDurationsMs
        ) {
            return Mp4ValidationResult(
                false,
                error = "La duración no coincide (original=${origSnapshot.bestDurationMs}ms vs editado=${editSnapshot.bestDurationMs}ms)."
            )
        }
        if (origSnapshot.chunkOffsets.size != editSnapshot.chunkOffsets.size) {
            return Mp4ValidationResult(
                false,
                error = "El número de offsets stco/co64 cambió (${origSnapshot.chunkOffsets.size} vs ${editSnapshot.chunkOffsets.size})."
            )
        }
        if (editSnapshot.chunkOffsets.isNotEmpty() && editSnapshot.mdatRanges.isNotEmpty()) {
            val allInsideMdat = editSnapshot.chunkOffsets.all { off ->
                editSnapshot.mdatRanges.any { (start, end) -> off in start until end }
            }
            if (!allInsideMdat) {
                return Mp4ValidationResult(false, error = "Offsets stco/co64 apuntan fuera de mdat.")
            }
        }

        if (verifyWithMediaExtractor) {
            val extractorErr = runMediaExtractorValidation(originalFile, editedFile)
            if (extractorErr != null) {
                return Mp4ValidationResult(false, error = extractorErr)
            }
        }

        val totalSamples = editSnapshot.stszTracks.sumOf { it.sampleCount }
        val totalBytes = editSnapshot.stszTracks.sumOf { it.totalSampleBytes }
        return Mp4ValidationResult(
            isValid = true,
            durationMs = editSnapshot.bestDurationMs,
            sampleCount = totalSamples,
            totalSampleBytes = totalBytes
        )
    }

    private fun runMediaExtractorValidation(originalFile: File, editedFile: File): String? {
        mediaExtractorVerifier?.let { custom ->
            return custom(originalFile, editedFile)
        }
        // En JVM Robolectric los stubs nativos de MediaExtractor no implementan demuxing real.
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return null
        }
        val editedExtractor = MediaExtractor()
        val origExtractor = MediaExtractor()
        try {
            editedExtractor.setDataSource(editedFile.absolutePath)
            var audioTrackIdx = -1
            var editedDurationUs = -1L
            for (i in 0 until editedExtractor.trackCount) {
                val fmt = editedExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    audioTrackIdx = i
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        editedDurationUs = fmt.getLong(MediaFormat.KEY_DURATION)
                    }
                    break
                }
            }
            if (audioTrackIdx < 0) {
                return "MediaExtractor no encontró ninguna pista de audio en el M4A editado."
            }

            runCatching {
                origExtractor.setDataSource(originalFile.absolutePath)
                for (i in 0 until origExtractor.trackCount) {
                    val fmt = origExtractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/", ignoreCase = true) && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        val origUs = fmt.getLong(MediaFormat.KEY_DURATION)
                        if (origUs > 0L && (editedDurationUs <= 0L || abs(origUs - editedDurationUs) > 150_000L)) {
                            return "MediaExtractor detectó diferencia de duración (${origUs / 1000L}ms vs ${editedDurationUs / 1000L}ms)."
                        }
                        break
                    }
                }
            }
            return null
        } catch (e: Exception) {
            return "MediaExtractor no pudo abrir el M4A editado: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            runCatching { editedExtractor.release() }
            runCatching { origExtractor.release() }
        }
    }

    private fun createOriginalBackup(
        uri: Uri,
        originalCopy: File,
        fileName: String,
        folderUri: String?
    ): String? {
        if (uri.scheme == "file") {
            val target = File(uri.path ?: return null)
            val parent = target.parentFile ?: return null
            val bakFile = File(parent, "${target.name}.bak")
            return runCatching {
                FileInputStream(originalCopy).use { input ->
                    FileOutputStream(bakFile, false).use { out ->
                        input.copyTo(out, 65_536)
                        out.flush()
                    }
                }
                bakFile.absolutePath
            }.getOrNull()
        }

        if (!folderUri.isNullOrBlank()) {
            val safResult = runCatching {
                val treeRoot = DocumentFile.fromTreeUri(context, Uri.parse(folderUri)) ?: return@runCatching null
                val bakName = "${fileName.ifBlank { "audio.m4a" }}.bak"
                val existing = treeRoot.findFile(bakName)
                val targetDoc = existing ?: treeRoot.createFile("application/octet-stream", bakName)
                    ?: return@runCatching null
                context.contentResolver.openOutputStream(targetDoc.uri, "wt")?.use { out ->
                    FileInputStream(originalCopy).use { input ->
                        input.copyTo(out, 65_536)
                        out.flush()
                    }
                    targetDoc.uri.toString()
                }
            }.getOrNull()
            if (safResult != null) return safResult
        }

        // Respaldo interno garantizado si el proveedor SAF bloquea extensiones .bak arbitrarias
        return runCatching {
            val dir = File(context.filesDir, "tag_backups").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "audio.m4a" }
            val bakFile = File(dir, "$safeName.bak")
            FileInputStream(originalCopy).use { input ->
                FileOutputStream(bakFile, false).use { out ->
                    input.copyTo(out, 65_536)
                    out.flush()
                }
            }
            bakFile.absolutePath
        }.getOrNull()
    }

    private data class StszSnapshot(
        val sampleCount: Long,
        val uniformSampleSize: Long,
        val totalSampleBytes: Long,
        val tableSha256: String
    )

    private data class Mp4IntegritySnapshot(
        val hasFtyp: Boolean,
        val hasMoov: Boolean,
        val hasMdat: Boolean,
        val hasAudioStsd: Boolean,
        val mvhdDurationMs: Long,
        val mdhdDurationsMs: List<Long>,
        val stszTracks: List<StszSnapshot>,
        val chunkOffsets: List<Long>,
        val mdatRanges: List<Pair<Long, Long>>
    ) {
        val bestDurationMs: Long
            get() = mdhdDurationsMs.firstOrNull { it > 0L } ?: mvhdDurationMs
    }

    private fun parseMp4IntegritySnapshot(file: File): Mp4IntegritySnapshot? {
        if (!file.exists() || file.length() < 8L) return null
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            var pos = 0L
            var hasFtyp = false
            var hasMoov = false
            var hasMdat = false
            var moovRange: Pair<Long, Long>? = null
            val mdatRanges = mutableListOf<Pair<Long, Long>>()
            val hdr = ByteArray(16)

            while (pos + 8L <= fileLen) {
                raf.seek(pos)
                raf.readFully(hdr, 0, 8)
                val size32 = ByteBuffer.wrap(hdr, 0, 4).order(ByteOrder.BIG_ENDIAN).getInt().toLong() and 0xFFFFFFFFL
                val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
                val headerSize = if (size32 == 1L) 16 else 8
                val actualSize = when (size32) {
                    0L -> fileLen - pos
                    1L -> {
                        if (pos + 16L > fileLen) return null
                        raf.readFully(hdr, 8, 8)
                        ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).getLong()
                    }
                    else -> size32
                }
                if (actualSize < headerSize || pos + actualSize > fileLen) return null
                when (type) {
                    "ftyp" -> hasFtyp = true
                    "moov" -> {
                        hasMoov = true
                        moovRange = (pos + headerSize) to (pos + actualSize)
                    }
                    "mdat" -> {
                        hasMdat = true
                        mdatRanges += (pos + headerSize) to (pos + actualSize)
                    }
                }
                pos += actualSize
            }
            if (pos != fileLen || moovRange == null) return null

            val moovPayloadLen = (moovRange.second - moovRange.first)
            if (moovPayloadLen < 0L || moovPayloadLen > 32L * 1024L * 1024L) return null
            val moovPayload = ByteArray(moovPayloadLen.toInt())
            raf.seek(moovRange.first)
            raf.readFully(moovPayload)

            val bb = ByteBuffer.wrap(moovPayload).order(ByteOrder.BIG_ENDIAN)
            val audioEntryTypes = setOf("mp4a", "alac", "ec-3", "ac-3", "mlpa", "ac-4", "Opus", "fLaC", "samr", "sawb")
            val containerBoxes = setOf("trak", "mdia", "minf", "stbl", "udta", "ilst")
            var hasAudioStsd = false
            var mvhdDurationMs = 0L
            val mdhdDurationsMs = mutableListOf<Long>()
            val stszTracks = mutableListOf<StszSnapshot>()
            val chunkOffsets = mutableListOf<Long>()

            fun walk(start: Int, end: Int): Boolean {
                var p = start
                while (p < end) {
                    if (p + 8 > end) return false
                    val s32 = bb.getInt(p).toLong() and 0xFFFFFFFFL
                    val type = String(moovPayload, p + 4, 4, Charsets.ISO_8859_1)
                    val hdrLen = if (s32 == 1L) 16 else 8
                    val actual = when (s32) {
                        0L -> (end - p).toLong()
                        1L -> {
                            if (p + 16 > end) return false
                            bb.getLong(p + 8)
                        }
                        else -> s32
                    }
                    if (actual < hdrLen || p + actual > end) return false
                    val boxStart = p + hdrLen
                    val boxEnd = (p + actual).toInt()

                    when {
                        type == "meta" -> {
                            val childStart = if (boxStart + 4 <= boxEnd && isValidMetaChildStart(moovPayload, boxStart + 4, boxEnd)) {
                                boxStart + 4
                            } else {
                                boxStart
                            }
                            if (!walk(childStart, boxEnd)) return false
                        }
                        type in containerBoxes -> {
                            if (!walk(boxStart, boxEnd)) return false
                        }
                        type == "mvhd" -> {
                            mvhdDurationMs = parseHeaderDurationMs(moovPayload, boxStart, boxEnd)
                        }
                        type == "mdhd" -> {
                            mdhdDurationsMs += parseHeaderDurationMs(moovPayload, boxStart, boxEnd)
                        }
                        type == "stsd" && boxStart + 8 <= boxEnd -> {
                            val entryCount = bb.getInt(boxStart + 4)
                            var ep = boxStart + 8
                            repeat(entryCount.coerceAtLeast(0)) {
                                if (ep + 8 > boxEnd) return false
                                val entrySize = bb.getInt(ep).toLong() and 0xFFFFFFFFL
                                val entryType = String(moovPayload, ep + 4, 4, Charsets.ISO_8859_1)
                                if (entrySize < 8L || ep + entrySize > boxEnd) return false
                                if (entryType in audioEntryTypes) hasAudioStsd = true
                                ep = (ep + entrySize).toInt()
                            }
                        }
                        type == "stsz" -> {
                            if (boxStart + 12 > boxEnd) return false
                            val sampleSize = bb.getInt(boxStart + 4).toLong() and 0xFFFFFFFFL
                            val sampleCount = bb.getInt(boxStart + 8).toLong() and 0xFFFFFFFFL
                            val digest = MessageDigest.getInstance("SHA-256")
                            val totalBytes = if (sampleSize > 0L) {
                                sampleSize * sampleCount
                            } else {
                                var sum = 0L
                                var ep = boxStart + 12
                                for (i in 0 until sampleCount.toInt().coerceAtLeast(0)) {
                                    if (ep + 4 > boxEnd) return false
                                    val entry = bb.getInt(ep).toLong() and 0xFFFFFFFFL
                                    sum += entry
                                    digest.update(moovPayload, ep, 4)
                                    ep += 4
                                }
                                sum
                            }
                            val hashHex = digest.digest().joinToString("") { "%02x".format(it) }
                            stszTracks += StszSnapshot(
                                sampleCount = sampleCount,
                                uniformSampleSize = sampleSize,
                                totalSampleBytes = totalBytes,
                                tableSha256 = hashHex
                            )
                        }
                        type == "stco" -> {
                            if (boxStart + 8 > boxEnd) return false
                            val count = bb.getInt(boxStart + 4)
                            if (count < 0 || boxStart + 8L + count.toLong() * 4L > boxEnd) return false
                            var ep = boxStart + 8
                            for (i in 0 until count) {
                                chunkOffsets += (bb.getInt(ep).toLong() and 0xFFFFFFFFL)
                                ep += 4
                            }
                        }
                        type == "co64" -> {
                            if (boxStart + 8 > boxEnd) return false
                            val count = bb.getInt(boxStart + 4)
                            if (count < 0 || boxStart + 8L + count.toLong() * 8L > boxEnd) return false
                            var ep = boxStart + 8
                            for (i in 0 until count) {
                                chunkOffsets += bb.getLong(ep)
                                ep += 8
                            }
                        }
                    }
                    p = boxEnd
                }
                return p == end
            }

            if (!walk(0, moovPayload.size)) return null
            return Mp4IntegritySnapshot(
                hasFtyp = hasFtyp,
                hasMoov = hasMoov,
                hasMdat = hasMdat,
                hasAudioStsd = hasAudioStsd,
                mvhdDurationMs = mvhdDurationMs,
                mdhdDurationsMs = mdhdDurationsMs,
                stszTracks = stszTracks,
                chunkOffsets = chunkOffsets,
                mdatRanges = mdatRanges
            )
        }
    }

    private fun isValidMetaChildStart(data: ByteArray, pos: Int, end: Int): Boolean {
        if (pos + 8 > end) return pos == end
        val bb = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        val size = bb.getInt(pos).toLong() and 0xFFFFFFFFL
        return size >= 8L && pos + size <= end
    }

    private fun parseHeaderDurationMs(data: ByteArray, start: Int, end: Int): Long {
        if (start + 4 > end) return 0L
        val version = data[start].toInt() and 0xFF
        val bb = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        return if (version == 1) {
            if (start + 32 > end) return 0L
            val timescale = bb.getInt(start + 20).toLong() and 0xFFFFFFFFL
            val duration = bb.getLong(start + 24)
            if (timescale > 0L && duration > 0L) (duration * 1000L) / timescale else 0L
        } else {
            if (start + 20 > end) return 0L
            val timescale = bb.getInt(start + 12).toLong() and 0xFFFFFFFFL
            val duration = bb.getInt(start + 16).toLong() and 0xFFFFFFFFL
            if (timescale > 0L && duration > 0L) (duration * 1000L) / timescale else 0L
        }
    }

    private fun copyRange(raf: RandomAccessFile, start: Long, length: Long, out: FileOutputStream) {
        if (length <= 0L) return
        raf.seek(start)
        var remaining = length
        val buffer = ByteArray(65_536)
        while (remaining > 0L) {
            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
            val r = raf.read(buffer, 0, toRead)
            if (r <= 0) break
            out.write(buffer, 0, r)
            remaining -= r
        }
    }

    private data class RawAtom(val type: String, val payload: ByteArray)

    private fun parseChildAtoms(data: ByteArray, startOffset: Int, endOffset: Int): List<RawAtom>? {
        val result = mutableListOf<RawAtom>()
        var pos = startOffset
        val bb = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        while (pos + 8 <= endOffset) {
            val size = bb.getInt(pos).toLong() and 0xFFFFFFFFL
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            val headerLen = if (size == 1L) 16 else 8
            val actualSize = if (size == 1L) bb.getLong(pos + 8) else size
            if (actualSize < headerLen || pos + actualSize > endOffset) return null
            val payload = data.copyOfRange(pos + headerLen, (pos + actualSize).toInt())
            result += RawAtom(type, payload)
            pos = (pos + actualSize).toInt()
        }
        return result
    }

    private fun wrapAtom(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + payload.size)
        writeIntBE(out, 8 + payload.size)
        out.write(type.toByteArray(Charsets.ISO_8859_1), 0, 4)
        out.write(payload)
        return out.toByteArray()
    }

    private fun rebuildMoovBox(oldMoovBoxBytes: ByteArray, edit: AudioMetadataEdit): ByteArray? {
        if (oldMoovBoxBytes.size < 8) return null
        val rootSize32 = ByteBuffer.wrap(oldMoovBoxBytes, 0, 4).order(ByteOrder.BIG_ENDIAN).getInt().toLong() and 0xFFFFFFFFL
        val rootHeaderLen = if (rootSize32 == 1L && oldMoovBoxBytes.size >= 16) 16 else 8
        val moovChildren = parseChildAtoms(oldMoovBoxBytes, rootHeaderLen, oldMoovBoxBytes.size) ?: return null
        val otherMoovChildren = moovChildren.filter { it.type != "udta" }
        val oldUdta = moovChildren.find { it.type == "udta" }
        val udtaChildren = if (oldUdta != null) {
            parseChildAtoms(oldUdta.payload, 0, oldUdta.payload.size) ?: emptyList()
        } else emptyList()

        val otherUdtaChildren = udtaChildren.filter { it.type != "meta" }
        val oldMeta = udtaChildren.find { it.type == "meta" }

        // meta es FullBox: 4 bytes (version + flags) seguidos de átomos hijos
        val metaChildren = if (oldMeta != null && oldMeta.payload.size >= 4) {
            parseChildAtoms(oldMeta.payload, 4, oldMeta.payload.size) ?: emptyList()
        } else emptyList()

        val hdlrAtom = metaChildren.find { it.type == "hdlr" }
            ?: RawAtom(
                "hdlr",
                byteArrayOf(
                    0, 0, 0, 0, // version + flags
                    0, 0, 0, 0, // pre_defined
                    'm'.code.toByte(), 'd'.code.toByte(), 'i'.code.toByte(), 'r'.code.toByte(),
                    'a'.code.toByte(), 'p'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(),
                    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
                )
            )
        val otherMetaChildren = metaChildren.filter { it.type != "hdlr" && it.type != "ilst" }
        val oldIlst = metaChildren.find { it.type == "ilst" }
        val ilstItems = if (oldIlst != null) {
            parseChildAtoms(oldIlst.payload, 0, oldIlst.payload.size) ?: emptyList()
        } else emptyList()

        val managedKeys = setOf("\u00A9nam", "\u00A9ART", "\u00A9alb", "aART", "\u00A9gen", "\u00A9wrt", "\u00A9day", "trkn", "disk")
        val preservedIlst = ilstItems.filter { item ->
            if (item.type == "covr") edit.coverArt is CoverArtUpdate.Keep
            else item.type !in managedKeys
        }

        val ilstOut = ByteArrayOutputStream()
        fun addTextItem(tag: String, value: String) {
            if (value.isBlank()) return
            val dataAtom = buildMp4DataAtom(1, value.toByteArray(Charsets.UTF_8))
            ilstOut.write(wrapAtom(tag, dataAtom))
        }

        addTextItem("\u00A9nam", edit.title)
        val mp4Artists = if (edit.artists.isNotEmpty()) {
            edit.artists.map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }
        } else {
            com.example.model.ArtistParser.splitForWriting(edit.artist)
        }
        if (mp4Artists.size > 1) {
            val dataAtomsOut = ByteArrayOutputStream()
            mp4Artists.forEach { artistName ->
                dataAtomsOut.write(buildMp4DataAtom(1, artistName.toByteArray(Charsets.UTF_8)))
            }
            ilstOut.write(wrapAtom("\u00A9ART", dataAtomsOut.toByteArray()))
        } else {
            addTextItem("\u00A9ART", mp4Artists.firstOrNull() ?: edit.artist)
        }
        addTextItem("\u00A9alb", edit.album)
        val mp4AlbumArtists = if (edit.albumArtists.isNotEmpty()) {
            edit.albumArtists.map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }
        } else {
            com.example.model.ArtistParser.splitForWriting(edit.albumArtist)
        }
        if (mp4AlbumArtists.size > 1) {
            val dataAtomsOut = ByteArrayOutputStream()
            mp4AlbumArtists.forEach { aa ->
                dataAtomsOut.write(buildMp4DataAtom(1, aa.toByteArray(Charsets.UTF_8)))
            }
            ilstOut.write(wrapAtom("aART", dataAtomsOut.toByteArray()))
        } else {
            addTextItem("aART", mp4AlbumArtists.firstOrNull() ?: edit.albumArtist)
        }
        addTextItem("\u00A9gen", edit.genre)
        addTextItem("\u00A9wrt", edit.composer)
        if (edit.year > 0) addTextItem("\u00A9day", edit.year.toString())

        if (edit.trackNumber > 0) {
            val trkn = byteArrayOf(0, 0, ((edit.trackNumber ushr 8) and 0xFF).toByte(), (edit.trackNumber and 0xFF).toByte(), 0, 0, 0, 0)
            ilstOut.write(wrapAtom("trkn", buildMp4DataAtom(0, trkn)))
        }
        if (edit.discNumber > 0) {
            val disk = byteArrayOf(0, 0, ((edit.discNumber ushr 8) and 0xFF).toByte(), (edit.discNumber and 0xFF).toByte(), 0, 0)
            ilstOut.write(wrapAtom("disk", buildMp4DataAtom(0, disk)))
        }

        if (edit.coverArt is CoverArtUpdate.Replace) {
            val dataType = if (edit.coverArt.mimeType.contains("png", true)) 14 else 13
            ilstOut.write(wrapAtom("covr", buildMp4DataAtom(dataType, edit.coverArt.bytes)))
        }

        preservedIlst.forEach { item ->
            ilstOut.write(wrapAtom(item.type, item.payload))
        }

        val newMetaPayload = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // version + flags
            write(wrapAtom("hdlr", hdlrAtom.payload))
            write(wrapAtom("ilst", ilstOut.toByteArray()))
            otherMetaChildren.forEach { write(wrapAtom(it.type, it.payload)) }
        }.toByteArray()

        val newUdtaPayload = ByteArrayOutputStream().apply {
            otherUdtaChildren.forEach { write(wrapAtom(it.type, it.payload)) }
            write(wrapAtom("meta", newMetaPayload))
        }.toByteArray()

        val newMoovPayload = ByteArrayOutputStream().apply {
            otherMoovChildren.forEach { write(wrapAtom(it.type, it.payload)) }
            write(wrapAtom("udta", newUdtaPayload))
        }.toByteArray()

        return wrapAtom("moov", newMoovPayload)
    }

    private fun buildMp4DataAtom(dataType: Int, valueBytes: ByteArray): ByteArray {
        val payload = ByteArrayOutputStream(8 + valueBytes.size)
        writeIntBE(payload, dataType) // version(1B)=0 + flags/type(3B)
        writeIntBE(payload, 0) // locale
        payload.write(valueBytes)
        return wrapAtom("data", payload.toByteArray())
    }

    /**
     * Ajusta todos los offsets stco / co64 dentro de moov cuando el tamaño de moov cambia antes de mdat.
     * Devuelve null si algún offset de 32 bits se desborda.
     */
    private fun shiftMp4ChunkOffsets(moovBytes: ByteArray, thresholdOffset: Long, delta: Long): ByteArray? {
        val copy = moovBytes.copyOf()
        val bb = ByteBuffer.wrap(copy).order(ByteOrder.BIG_ENDIAN)
        val containerBoxes = setOf("moov", "trak", "mdia", "minf", "stbl")

        fun walk(start: Int, end: Int): Boolean {
            var pos = start
            while (pos + 8 <= end) {
                val size32 = bb.getInt(pos).toLong() and 0xFFFFFFFFL
                val type = String(copy, pos + 4, 4, Charsets.ISO_8859_1)
                val headerSize = if (size32 == 1L) 16 else 8
                val actualSize = when (size32) {
                    0L -> (end - pos).toLong()
                    1L -> {
                        if (pos + 16 > end) return false
                        bb.getLong(pos + 8)
                    }
                    else -> size32
                }
                if (actualSize < headerSize || pos + actualSize > end) return false
                val boxEnd = (pos + actualSize).toInt()
                when {
                    type in containerBoxes -> if (!walk(pos + headerSize, boxEnd)) return false
                    type == "stco" && pos + 16 <= boxEnd -> {
                        val entryCount = bb.getInt(pos + 12)
                        var entryPos = pos + 16
                        for (i in 0 until entryCount) {
                            if (entryPos + 4 > boxEnd) return false
                            val oldOff = bb.getInt(entryPos).toLong() and 0xFFFFFFFFL
                            if (oldOff >= thresholdOffset) {
                                val newOff = oldOff + delta
                                if (newOff < 0L || newOff > 0xFFFFFFFFL) return false
                                bb.putInt(entryPos, newOff.toInt())
                            }
                            entryPos += 4
                        }
                    }
                    type == "co64" && pos + 16 <= boxEnd -> {
                        val entryCount = bb.getInt(pos + 12)
                        var entryPos = pos + 16
                        for (i in 0 until entryCount) {
                            if (entryPos + 8 > boxEnd) return false
                            val oldOff = bb.getLong(entryPos)
                            if (oldOff >= thresholdOffset) {
                                val newOff = oldOff + delta
                                if (newOff < 0L) return false
                                bb.putLong(entryPos, newOff)
                            }
                            entryPos += 8
                        }
                    }
                }
                pos = boxEnd
            }
            return true
        }

        return if (walk(0, copy.size)) copy else null
    }

    private fun MutableMap<String, String>.putOrRemove(key: String, value: String) {
        if (value.isBlank()) remove(key) else put(key, value)
    }

    private fun writeIntLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun writeIntBE(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun decodeSynchsafe(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0x7F) shl 21) or
            ((buf[offset + 1].toInt() and 0x7F) shl 14) or
            ((buf[offset + 2].toInt() and 0x7F) shl 7) or
            (buf[offset + 3].toInt() and 0x7F)
    }

    private fun encodeSynchsafe(value: Int): ByteArray = byteArrayOf(
        ((value ushr 21) and 0x7F).toByte(),
        ((value ushr 14) and 0x7F).toByte(),
        ((value ushr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )
}
