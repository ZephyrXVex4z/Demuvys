package com.example.data.scanner

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
    val coverArt: CoverArtUpdate = CoverArtUpdate.Keep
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
    val coverArt: CoverArtUpdate = CoverArtUpdate.Keep
)

data class TagEditOutcome(
    val fileUpdated: Boolean,
    val formatSupported: Boolean,
    val message: String
)

/**
 * Editor binario de metadatos 100% offline y de bajo consumo de RAM (streaming vía archivos temporales)
 * para FLAC (Vorbis Comment + PICTURE), MP3 (ID3v2.3) y M4A/MP4/ALAC (iTunes ilst + ajuste stco/co64).
 */
class AudioTagEditor(private val context: Context) {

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
        edit: AudioMetadataEdit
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
                "MP3" -> editMp3File(inputTmp, outputTmp, edit)
                "M4A" -> editMp4File(inputTmp, outputTmp, edit)
                else -> false
            }

            if (!transformed || outputTmp.length() < 12L) {
                return@withContext TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = false,
                    message = "Estructura binaria no compatible; guardado en base de datos."
                )
            }

            val wroteBack = writeTempToUri(outputTmp, uri)
            if (wroteBack) {
                TagEditOutcome(
                    fileUpdated = true,
                    formatSupported = true,
                    message = "Metadatos guardados en el archivo ($ext) y en Room."
                )
            } else {
                TagEditOutcome(
                    fileUpdated = false,
                    formatSupported = true,
                    message = "Carpeta SAF sin permiso de escritura; cambios guardados solo en Zephyr."
                )
            }
        } catch (e: Exception) {
            TagEditOutcome(
                fileUpdated = false,
                formatSupported = true,
                message = "Solo guardado en Zephyr (${e.message ?: "error de escritura"})."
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

                when (blockType) {
                    4 -> existingComments = parseVorbisCommentPayload(payload)
                    6 -> if (edit.coverArt is CoverArtUpdate.Keep) {
                        preservedBlocks += FlacBlock(6, payload)
                    }
                    else -> preservedBlocks += FlacBlock(blockType, payload)
                }

                audioOffset = raf.filePointer
                if (isLast) break
            }

            val updatedComments = LinkedHashMap(existingComments).apply {
                putOrRemove("TITLE", edit.title)
                putOrRemove("ARTIST", edit.artist)
                putOrRemove("ALBUM", edit.album)
                putOrRemove("ALBUMARTIST", edit.albumArtist)
                putOrRemove("GENRE", edit.genre)
                putOrRemove("COMPOSER", edit.composer)
                putOrRemove("TRACKNUMBER", edit.trackNumber.takeIf { it > 0 }?.toString().orEmpty())
                putOrRemove("DISCNUMBER", edit.discNumber.takeIf { it > 0 }?.toString().orEmpty())
                putOrRemove("DATE", edit.year.takeIf { it > 0 }?.toString().orEmpty())
            }

            val finalBlocks = mutableListOf<FlacBlock>()
            // STREAMINFO (0) siempre primero
            preservedBlocks.filter { it.type == 0 }.forEach { finalBlocks += it }
            if (finalBlocks.isEmpty()) return false
            preservedBlocks.filter { it.type != 0 && it.type != 6 }.forEach { finalBlocks += it }
            finalBlocks += FlacBlock(4, buildVorbisCommentPayload(updatedComments))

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

    private fun parseVorbisCommentPayload(payload: ByteArray): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (payload.size < 8) return map
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = bb.getInt()
        if (vendorLen < 0 || 8 + vendorLen > payload.size) return map
        bb.position(4 + vendorLen)
        val count = bb.getInt()
        for (i in 0 until count) {
            if (bb.remaining() < 4) break
            val len = bb.getInt()
            if (len < 0 || len > bb.remaining()) break
            val bytes = ByteArray(len)
            bb.get(bytes)
            val entry = String(bytes, Charsets.UTF_8)
            val eqIdx = entry.indexOf('=')
            if (eqIdx > 0) {
                val key = entry.substring(0, eqIdx).uppercase()
                val value = entry.substring(eqIdx + 1)
                map[key] = value
            }
        }
        return map
    }

    private fun buildVorbisCommentPayload(comments: Map<String, String>): ByteArray {
        val vendor = "Zephyr TagLib".toByteArray(Charsets.UTF_8)
        val encoded = comments.entries
            .filter { it.value.isNotBlank() }
            .map { "${it.key}=${it.value}".toByteArray(Charsets.UTF_8) }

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
    // 2. MP3 (ID3v2.3)
    // =========================================================================

    fun editMp3File(inputFile: File, outputFile: File, edit: AudioMetadataEdit): Boolean {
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
            fun writeTextFrame(id: String, value: String) {
                if (value.isBlank()) return
                val utf16 = value.toByteArray(Charsets.UTF_16LE)
                val payload = ByteArray(3 + utf16.size)
                payload[0] = 0x01 // UTF-16 con BOM
                payload[1] = 0xFF.toByte()
                payload[2] = 0xFE.toByte()
                System.arraycopy(utf16, 0, payload, 3, utf16.size)
                writeId3v23Frame(framesOut, id, byteArrayOf(0, 0), payload)
            }

            writeTextFrame("TIT2", edit.title)
            writeTextFrame("TPE1", edit.artist)
            writeTextFrame("TALB", edit.album)
            writeTextFrame("TPE2", edit.albumArtist)
            writeTextFrame("TCON", edit.genre)
            writeTextFrame("TCOM", edit.composer)
            if (edit.trackNumber > 0) writeTextFrame("TRCK", edit.trackNumber.toString())
            if (edit.discNumber > 0) writeTextFrame("TPOS", edit.discNumber.toString())
            if (edit.year > 0) writeTextFrame("TYER", edit.year.toString())

            preservedFrames.forEach { frame ->
                writeId3v23Frame(framesOut, frame.id, frame.flags, frame.data)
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
                writeId3v23Frame(framesOut, "APIC", byteArrayOf(0, 0), apic.toByteArray())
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

    private fun writeId3v23Frame(out: ByteArrayOutputStream, id: String, flags: ByteArray, payload: ByteArray) {
        out.write(id.toByteArray(Charsets.ISO_8859_1), 0, 4)
        writeIntBE(out, payload.size)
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
                val actualSize = when (size32) {
                    0L -> fileLen - pos
                    1L -> {
                        if (pos + 16 > fileLen) return false
                        raf.read(hdr, 8, 8)
                        ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).getLong()
                    }
                    else -> size32
                }
                if (actualSize < 8L || pos + actualSize > fileLen) return false
                topBoxes += Mp4BoxRange(type, pos, actualSize)
                pos += actualSize
            }

            val moovBox = topBoxes.find { it.type == "moov" } ?: return false
            if (moovBox.size > 32L * 1024L * 1024L) return false

            val oldMoovBytes = ByteArray(moovBox.size.toInt())
            raf.seek(moovBox.start)
            raf.readFully(oldMoovBytes)

            val rebuiltMoov = rebuildMoovBox(oldMoovBytes, edit) ?: return false
            val oldMoovEnd = moovBox.start + moovBox.size
            val delta = rebuiltMoov.size.toLong() - moovBox.size
            val finalMoovBytes = if (delta != 0L) {
                shiftMp4ChunkOffsets(rebuiltMoov, thresholdOffset = oldMoovEnd, delta = delta)
            } else {
                rebuiltMoov
            }

            FileOutputStream(outputFile).use { out ->
                // Copiar bytes anteriores a moov
                copyRange(raf, 0L, moovBox.start, out)
                // Escribir nuevo moov
                out.write(finalMoovBytes)
                // Copiar bytes posteriores a moov (ej. mdat y otros)
                copyRange(raf, oldMoovEnd, fileLen - oldMoovEnd, out)
                out.flush()
            }
            return true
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
        val moovChildren = parseChildAtoms(oldMoovBoxBytes, 8, oldMoovBoxBytes.size) ?: return null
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
        addTextItem("\u00A9ART", edit.artist)
        addTextItem("\u00A9alb", edit.album)
        addTextItem("aART", edit.albumArtist)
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
     */
    private fun shiftMp4ChunkOffsets(moovBytes: ByteArray, thresholdOffset: Long, delta: Long): ByteArray {
        val copy = moovBytes.copyOf()
        val bb = ByteBuffer.wrap(copy).order(ByteOrder.BIG_ENDIAN)
        val containerBoxes = setOf("moov", "trak", "mdia", "minf", "stbl")

        fun walk(start: Int, end: Int) {
            var pos = start
            while (pos + 8 <= end) {
                val size = bb.getInt(pos).toLong() and 0xFFFFFFFFL
                val type = String(copy, pos + 4, 4, Charsets.ISO_8859_1)
                if (size < 8L || pos + size > end) break
                val boxEnd = (pos + size).toInt()
                when {
                    type in containerBoxes -> walk(pos + 8, boxEnd)
                    type == "stco" && pos + 16 <= boxEnd -> {
                        val entryCount = bb.getInt(pos + 12)
                        var entryPos = pos + 16
                        for (i in 0 until entryCount) {
                            if (entryPos + 4 > boxEnd) break
                            val oldOff = bb.getInt(entryPos).toLong() and 0xFFFFFFFFL
                            if (oldOff >= thresholdOffset) {
                                bb.putInt(entryPos, (oldOff + delta).toInt())
                            }
                            entryPos += 4
                        }
                    }
                    type == "co64" && pos + 16 <= boxEnd -> {
                        val entryCount = bb.getInt(pos + 12)
                        var entryPos = pos + 16
                        for (i in 0 until entryCount) {
                            if (entryPos + 8 > boxEnd) break
                            val oldOff = bb.getLong(entryPos)
                            if (oldOff >= thresholdOffset) {
                                bb.putLong(entryPos, oldOff + delta)
                            }
                            entryPos += 8
                        }
                    }
                }
                pos = boxEnd
            }
        }

        walk(0, copy.size)
        return copy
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
