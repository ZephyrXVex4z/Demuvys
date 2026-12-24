package com.example.data.backup

import android.content.Context
import android.net.Uri
import com.example.data.db.EqAssignmentEntity
import com.example.data.db.EqPresetCodec
import com.example.data.db.EqPresetDao
import com.example.data.db.EqPresetEntity
import com.example.data.db.PlaylistDao
import com.example.data.db.PlaylistEntity
import com.example.data.db.PlaylistSongCrossRef
import com.example.data.db.PlaylistTransitionDao
import com.example.data.db.PlaylistTransitionEntity
import com.example.data.db.SmartPlaylistDao
import com.example.data.db.SmartPlaylistEntity
import com.example.data.db.SongDao
import com.example.data.db.AlbumReleaseTypeDao
import com.example.data.db.AlbumReleaseTypeEntity
import com.example.data.db.SongRatingDao
import com.example.data.db.SongRatingEntity
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.AccentMode
import com.example.model.AdaptiveEqMode
import com.example.model.AdaptiveEqSettings
import com.example.model.AdaptiveEqSpeed
import com.example.model.AnimationLevel
import com.example.model.AppThemeMode
import com.example.model.AudioDspSettings
import com.example.model.ConfigSnapshotSummary
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.CrossfeedPreset
import com.example.model.CustomizationAndLabCodec
import com.example.model.DecoderPreference
import com.example.model.DetailCoverStyle
import com.example.model.DeviceAudioProfileCodec
import com.example.model.EffectsLevel
import com.example.model.EqMode
import com.example.model.EqState
import com.example.model.FontStyle
import com.example.model.IconCustomizationSettings
import com.example.model.IconSettingsCodec
import com.example.model.LastFmSettings
import com.example.model.LastFmSettingsCodec
import com.example.model.LibraryTab
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsColorSource
import com.example.model.LyricsFontOption
import com.example.model.LyricsFontWeight
import com.example.model.LyricsLineTransition
import com.example.model.LyricsPanelSize
import com.example.model.LyricsPresetCodec
import com.example.model.LyricsProviderCodec
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsSettings
import com.example.model.LyricsWordEffect
import com.example.model.MacroAndCommandCodec
import com.example.model.NotificationCustomizationSettings
import com.example.model.OnlineLyricsMode
import com.example.model.OutputEncodingPreference
import com.example.model.PlayerStyle
import com.example.model.RatingKeyHelper
import com.example.model.RatingSettings
import com.example.model.RatingSettingsCodec
import com.example.model.ReplayGainMode
import com.example.model.SmartPlaylist
import com.example.model.SmartRuleCodec
import com.example.model.SmartSortBy
import com.example.model.TypographySettingsCodec
import com.example.model.TypographySystemSettings
import com.example.model.UiDensity
import com.example.model.UserSettings
import com.example.model.ViewMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupRestoreReport(
    val success: Boolean,
    val playlistsRestored: Int = 0,
    val smartPlaylistsRestored: Int = 0,
    val eqPresetsRestored: Int = 0,
    val songsMatched: Int = 0,
    val message: String
)

/**
 * Gestor de copias de seguridad y exportación offline en JSON para Zephyr:
 * incluye ajustes generales, personalización de letras (presets + offsets), ecualizador,
 * playlists manuales, playlists inteligentes y marcas de favoritos/sencillos.
 */
class ZephyrBackupManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val eqRepository: EqRepository,
    private val eqPresetDao: EqPresetDao,
    private val playlistDao: PlaylistDao,
    private val smartPlaylistDao: SmartPlaylistDao,
    private val songDao: SongDao,
    private val logManager: ZephyrLogManager? = null,
    private val songRatingDao: SongRatingDao? = null,
    private val playlistTransitionDao: PlaylistTransitionDao? = null,
    private val albumReleaseTypeDao: AlbumReleaseTypeDao? = null
) {

    private val backupsDir: File
        get() = File(context.filesDir, "backups").apply { if (!exists()) mkdirs() }

    private val snapshotsDir: File
        get() = File(context.filesDir, "config_snapshots").apply { if (!exists()) mkdirs() }

    private val exportsDir: File
        get() = File(context.filesDir, "exports").apply { if (!exists()) mkdirs() }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val settings = settingsRepository.getCurrentSettings()
        val eqState = eqRepository.eqState.value
        val customEq = eqPresetDao.getCustomPresetsSnapshot().map { it.toDomain() }
        val eqAssignments = eqPresetDao.getAllAssignmentsSnapshot()
        val playlists = playlistDao.getAllPlaylistsSnapshot()
        val smartPlaylists = smartPlaylistDao.getAllSmartPlaylistsSnapshot()
            .filter { !it.isBuiltIn }
            .map { it.toDomain() }
        val allSongs = songDao.getAllSongsSnapshot()

        val root = JSONObject().apply {
            put("zephyrBackupVersion", 1)
            put("exportedAt", System.currentTimeMillis())
            put("appName", "MuZicBit")

            put("settings", encodeSettings(settings))
            put("eqState", encodeEqState(eqState))
            put("customEqPresets", JSONArray().apply {
                customEq.forEach { put(JSONObject(EqPresetCodec.exportPresetJson(it))) }
            })
            put("eqAssignments", JSONArray().apply {
                eqAssignments.forEach { a ->
                    put(JSONObject().put("targetKey", a.targetKey).put("presetName", a.presetName))
                }
            })

            put("playlists", JSONArray().apply {
                playlists.forEach { pl ->
                    val plSongs = playlistDao.getPlaylistSongsSnapshot(pl.id)
                    val plTransitions = playlistTransitionDao?.getTransitionsSnapshot(pl.id).orEmpty()
                    val plObj = JSONObject().apply {
                        put("name", pl.name)
                        put("description", pl.description)
                        put("createdAt", pl.createdAt)
                        put("isMixed", pl.isMixed)
                        put("autoMixEnabled", pl.autoMixEnabled)
                        put("autoMixSortModeKey", pl.autoMixSortModeKey)
                        put("tracks", JSONArray().apply {
                            plSongs.forEach { s ->
                                put(
                                    JSONObject()
                                        .put("uri", s.uri)
                                        .put("title", s.title)
                                        .put("artist", s.artist)
                                )
                            }
                        })
                        if (plTransitions.isNotEmpty()) {
                            val idToUri = plSongs.associate { it.id to it.uri }
                            put("transitions", JSONArray().apply {
                                plTransitions.forEach { tr ->
                                    put(
                                        JSONObject()
                                            .put("pairIndex", tr.pairIndex)
                                            .put("fromUri", idToUri[tr.fromSongId].orEmpty())
                                            .put("toUri", idToUri[tr.toSongId].orEmpty())
                                            .put("transitionTypeKey", tr.transitionTypeKey)
                                            .put("transitionCurveKey", tr.transitionCurveKey)
                                            .put("effectTypeKey", tr.effectTypeKey)
                                            .put("effectParam", tr.effectParam.toDouble())
                                            .put("useBeats", tr.useBeats)
                                            .put("durationMs", tr.durationMs)
                                            .put("beats", tr.beats.toDouble())
                                            .put("cueOutMs", tr.cueOutMs)
                                            .put("cueInMs", tr.cueInMs)
                                            .put("matchBpm", tr.matchBpm)
                                    )
                                }
                            })
                        }
                    }
                    put(plObj)
                }
            })

            put("smartPlaylists", JSONArray().apply {
                smartPlaylists.forEach { sp ->
                    put(
                        JSONObject()
                            .put("name", sp.name)
                            .put("matchAll", sp.matchAll)
                            .put("sortBy", sp.sortBy.key)
                            .put("limitCount", sp.limitCount)
                            .put("rules", JSONArray(SmartRuleCodec.encodeRules(sp.rules)))
                    )
                }
            })

            put("favoritesUris", JSONArray().apply {
                allSongs.filter { it.isFavorite }.forEach { put(it.uri) }
            })
            put("singlesUris", JSONArray().apply {
                allSongs.filter { it.isSingle }.forEach { put(it.uri) }
            })
            val ratings = songRatingDao?.getAllSnapshot() ?: emptyList()
            put("songRatings", JSONArray().apply {
                ratings.forEach { r ->
                    put(
                        JSONObject()
                            .put("stableKey", r.stableKey)
                            .put("fallbackUri", r.fallbackUri)
                            .put("rating", r.rating.toDouble())
                            .put("ratedAtMs", r.ratedAtMs)
                            .put("title", r.title)
                            .put("artist", r.artist)
                            .put("album", r.album)
                            .put("durationMs", r.durationMs)
                    )
                }
            })
            val releaseTypes = albumReleaseTypeDao?.getAllSnapshot().orEmpty()
            put("albumReleaseTypes", JSONArray().apply {
                releaseTypes.forEach { rt ->
                    put(
                        JSONObject()
                            .put("albumKey", rt.albumKey)
                            .put("albumName", rt.albumName)
                            .put("albumArtist", rt.albumArtist)
                            .put("type", rt.type)
                            .put("source", rt.source)
                            .put("updatedAtMs", rt.updatedAtMs)
                    )
                }
            })
        }
        root.toString(2)
    }

    suspend fun importBackupJson(rawJson: String): BackupRestoreReport = withContext(Dispatchers.IO) {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return@withContext BackupRestoreReport(false, message = "JSON de respaldo inválido o corrupto.")

        if (!root.has("zephyrBackupVersion") && !root.has("settings") && !root.has("playlists")) {
            return@withContext BackupRestoreReport(false, message = "El archivo no corresponde a un respaldo de MuZicBit.")
        }

        // 1. Restaurar ajustes y letras
        root.optJSONObject("settings")?.let { settingsObj ->
            val decoded = decodeSettings(settingsObj)
            settingsRepository.restoreUserSettings(decoded)
        }

        // 2. Restaurar EQ presets propios, asignaciones y estado EQ
        var eqRestored = 0
        root.optJSONArray("customEqPresets")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val preset = EqPresetCodec.importPresetJson(obj.toString()) ?: continue
                val existing = eqPresetDao.getPresetByName(preset.name)
                if (existing == null || !existing.isBuiltIn) {
                    eqPresetDao.upsertPreset(
                        EqPresetEntity.fromDomain(preset.copy(id = existing?.id ?: 0L, isBuiltIn = false))
                    )
                    eqRestored++
                }
            }
        }
        root.optJSONArray("eqAssignments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("targetKey")
                val preset = obj.optString("presetName")
                if (key.isNotBlank() && preset.isNotBlank()) {
                    eqPresetDao.setAssignment(EqAssignmentEntity(key, preset))
                }
            }
        }
        root.optJSONObject("eqState")?.let { eqObj ->
            val restoredEq = decodeEqState(eqObj)
            eqRepository.applyRestoredState(restoredEq)
        }

        // Índice rápido de canciones locales para emparejar URIs o (título + artista)
        val allSongs = songDao.getAllSongsSnapshot()
        val byUri = allSongs.associateBy { it.uri }
        val byTitleArtist = allSongs.associateBy { "${it.title.lowercase()}|${it.artist.lowercase()}" }

        // 3. Restaurar Playlists manuales
        var playlistsRestored = 0
        var tracksMatched = 0
        root.optJSONArray("playlists")?.let { arr ->
            for (i in 0 until arr.length()) {
                val plObj = arr.optJSONObject(i) ?: continue
                val plName = plObj.optString("name").trim()
                if (plName.isEmpty()) continue
                val plDesc = plObj.optString("description", "")
                val isMixed = plObj.optBoolean("isMixed", false)
                val autoMixEnabled = plObj.optBoolean("autoMixEnabled", false)
                val autoMixSortMode = plObj.optString("autoMixSortModeKey", "harmonic")
                val existingPl = playlistDao.getPlaylistByName(plName)
                val plId = if (existingPl != null) {
                    if (plDesc.isNotBlank()) {
                        playlistDao.updatePlaylistDetails(existingPl.id, plName, plDesc)
                    }
                    playlistDao.setPlaylistMixed(existingPl.id, isMixed)
                    playlistDao.setPlaylistAutoMix(existingPl.id, autoMixEnabled, autoMixSortMode)
                    existingPl.id
                } else {
                    playlistDao.createPlaylist(
                        PlaylistEntity(
                            name = plName,
                            description = plDesc,
                            createdAt = plObj.optLong("createdAt", System.currentTimeMillis()),
                            isMixed = isMixed,
                            autoMixEnabled = autoMixEnabled,
                            autoMixSortModeKey = autoMixSortMode
                        )
                    )
                }
                playlistDao.clearPlaylistSongs(plId)

                val tracks = plObj.optJSONArray("tracks") ?: JSONArray()
                val restoredSongsInOrder = mutableListOf<Long>()
                for (t in 0 until tracks.length()) {
                    val tr = tracks.optJSONObject(t) ?: continue
                    val uri = tr.optString("uri")
                    val title = tr.optString("title")
                    val artist = tr.optString("artist")
                    val match = byUri[uri] ?: byTitleArtist["${title.lowercase()}|${artist.lowercase()}"]
                    if (match != null) {
                        playlistDao.addSongToPlaylist(PlaylistSongCrossRef(plId, match.id, t))
                        restoredSongsInOrder += match.id
                        tracksMatched++
                    }
                }
                val transitionsArr = plObj.optJSONArray("transitions")
                if (playlistTransitionDao != null && transitionsArr != null && restoredSongsInOrder.size >= 2) {
                    val trEntities = mutableListOf<PlaylistTransitionEntity>()
                    for (idx in 0 until transitionsArr.length()) {
                        val trObj = transitionsArr.optJSONObject(idx) ?: continue
                        val pIdx = trObj.optInt("pairIndex", idx).coerceIn(0, restoredSongsInOrder.size - 2)
                        val fromId = byUri[trObj.optString("fromUri")]?.id ?: restoredSongsInOrder[pIdx]
                        val toId = byUri[trObj.optString("toUri")]?.id ?: restoredSongsInOrder[pIdx + 1]
                        trEntities += PlaylistTransitionEntity(
                            playlistId = plId,
                            pairIndex = pIdx,
                            fromSongId = fromId,
                            toSongId = toId,
                            transitionTypeKey = trObj.optString("transitionTypeKey", "crossfade"),
                            transitionCurveKey = trObj.optString("transitionCurveKey", "equal_power"),
                            effectTypeKey = trObj.optString("effectTypeKey", "none"),
                            effectParam = trObj.optDouble("effectParam", 0.55).toFloat().coerceIn(0f, 1f),
                            useBeats = trObj.optBoolean("useBeats", true),
                            durationMs = trObj.optLong("durationMs", 6000L).coerceIn(300L, 24_000L),
                            beats = trObj.optDouble("beats", 16.0).toFloat().coerceIn(1f, 64f),
                            cueOutMs = trObj.optLong("cueOutMs", 0L).coerceAtLeast(0L),
                            cueInMs = trObj.optLong("cueInMs", 0L).coerceAtLeast(0L),
                            matchBpm = trObj.optBoolean("matchBpm", true)
                        )
                    }
                    playlistTransitionDao.replaceForPlaylist(plId, trEntities.distinctBy { it.pairIndex })
                }
                playlistsRestored++
            }
        }

        // 4. Restaurar Playlists inteligentes personalizadas
        var smartRestored = 0
        root.optJSONArray("smartPlaylists")?.let { arr ->
            for (i in 0 until arr.length()) {
                val spObj = arr.optJSONObject(i) ?: continue
                val name = spObj.optString("name").trim()
                if (name.isEmpty()) continue
                val existing = smartPlaylistDao.getByName(name)
                if (existing?.isBuiltIn == true) continue
                val rules = SmartRuleCodec.decodeRules(spObj.optJSONArray("rules")?.toString())
                val entity = SmartPlaylistEntity.fromDomain(
                    SmartPlaylist(
                        id = existing?.id ?: 0L,
                        name = name,
                        matchAll = spObj.optBoolean("matchAll", true),
                        rules = rules,
                        sortBy = SmartSortBy.fromKey(spObj.optString("sortBy", SmartSortBy.PLAY_COUNT_DESC.key)),
                        limitCount = spObj.optInt("limitCount", 100).coerceIn(1, 1000),
                        isBuiltIn = false
                    )
                )
                smartPlaylistDao.upsert(entity)
                smartRestored++
            }
        }

        // 5. Restaurar favoritos y sencillos
        root.optJSONArray("favoritesUris")?.let { arr ->
            for (i in 0 until arr.length()) {
                val uri = arr.optString(i)
                byUri[uri]?.let { songDao.setFavoriteStatus(it.id, true) }
            }
        }
        root.optJSONArray("singlesUris")?.let { arr ->
            for (i in 0 until arr.length()) {
                val uri = arr.optString(i)
                byUri[uri]?.let { songDao.setSingleStatus(it.id, true) }
            }
        }

        // 6. Combinar calificaciones con estrellas sin duplicar (gana fecha más reciente)
        var ratingsMerged = 0
        if (songRatingDao != null) {
            val ratingsArr = root.optJSONArray("songRatings")
            if (ratingsArr != null && ratingsArr.length() > 0) {
                val existingList = songRatingDao.getAllSnapshot()
                val existingByKey = existingList.associateBy { it.stableKey }.toMutableMap()
                val existingByUri = existingList
                    .filter { it.fallbackUri.isNotBlank() }
                    .associateBy { it.fallbackUri }
                    .toMutableMap()

                for (i in 0 until ratingsArr.length()) {
                    val rObj = ratingsArr.optJSONObject(i) ?: continue
                    val rawRating = rObj.optDouble("rating", 0.0).toFloat()
                    if (rawRating <= 0.05f) continue
                    val clampedRating = RatingKeyHelper.normalizeRatingValue(rawRating, allowHalfStars = true)
                    val rTitle = rObj.optString("title", "")
                    val rArtist = rObj.optString("artist", "")
                    val rAlbum = rObj.optString("album", "")
                    val rDuration = rObj.optLong("durationMs", 0L).coerceAtLeast(0L)
                    val rUri = rObj.optString("fallbackUri", "")
                    val rawKey = rObj.optString("stableKey", "").trim()
                    val matchedSong = byUri[rUri]
                        ?: byTitleArtist["${rTitle.lowercase()}|${rArtist.lowercase()}"]
                    val resolvedKey = rawKey.ifBlank {
                        if (matchedSong != null) {
                            RatingKeyHelper.computeStableKey(
                                matchedSong.title,
                                matchedSong.artist,
                                matchedSong.album,
                                matchedSong.durationMs
                            )
                        } else {
                            RatingKeyHelper.computeStableKey(rTitle, rArtist, rAlbum, rDuration)
                        }
                    }
                    val ratedAt = rObj.optLong("ratedAtMs", System.currentTimeMillis())

                    val existingMatch = existingByKey[resolvedKey]
                        ?: rUri.takeIf { it.isNotBlank() }?.let { existingByUri[it] }
                        ?: matchedSong?.let { ms ->
                            val songKey = RatingKeyHelper.computeStableKey(ms.title, ms.artist, ms.album, ms.durationMs)
                            existingByKey[songKey] ?: existingByUri[ms.uri]
                        }

                    if (existingMatch != null) {
                        if (ratedAt > existingMatch.ratedAtMs) {
                            val updated = existingMatch.copy(
                                fallbackUri = rUri.ifBlank { existingMatch.fallbackUri },
                                rating = clampedRating,
                                ratedAtMs = ratedAt,
                                title = rTitle.ifBlank { existingMatch.title },
                                artist = rArtist.ifBlank { existingMatch.artist },
                                album = rAlbum.ifBlank { existingMatch.album },
                                durationMs = if (rDuration > 0L) rDuration else existingMatch.durationMs
                            )
                            songRatingDao.upsert(updated)
                            existingByKey[updated.stableKey] = updated
                            if (updated.fallbackUri.isNotBlank()) {
                                existingByUri[updated.fallbackUri] = updated
                            }
                            ratingsMerged++
                        }
                    } else {
                        val fresh = SongRatingEntity(
                            stableKey = resolvedKey,
                            fallbackUri = rUri.ifBlank { matchedSong?.uri ?: "" },
                            rating = clampedRating,
                            ratedAtMs = ratedAt,
                            title = rTitle.ifBlank { matchedSong?.title ?: "" },
                            artist = rArtist.ifBlank { matchedSong?.artist ?: "" },
                            album = rAlbum.ifBlank { matchedSong?.album ?: "" },
                            durationMs = if (rDuration > 0L) rDuration else (matchedSong?.durationMs ?: 0L)
                        )
                        songRatingDao.upsert(fresh)
                        existingByKey[fresh.stableKey] = fresh
                        if (fresh.fallbackUri.isNotBlank()) {
                            existingByUri[fresh.fallbackUri] = fresh
                        }
                        ratingsMerged++
                    }
                }
            }
        }
        root.optJSONArray("albumReleaseTypes")?.let { arr ->
            val rtDao = albumReleaseTypeDao
            if (rtDao != null) {
                val restored = mutableListOf<AlbumReleaseTypeEntity>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val key = obj.optString("albumKey", "").trim()
                    if (key.isEmpty()) continue
                    restored.add(
                        AlbumReleaseTypeEntity(
                            albumKey = key,
                            albumName = obj.optString("albumName", ""),
                            albumArtist = obj.optString("albumArtist", ""),
                            type = obj.optString("type", "ALBUM"),
                            source = obj.optString("source", "MANUAL"),
                            updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                        )
                    )
                }
                if (restored.isNotEmpty()) {
                    rtDao.upsertAll(restored)
                }
            }
        }

        val ratingsNote = if (ratingsMerged > 0) ", $ratingsMerged calificaciones" else ""
        BackupRestoreReport(
            success = true,
            playlistsRestored = playlistsRestored,
            smartPlaylistsRestored = smartRestored,
            eqPresetsRestored = eqRestored,
            songsMatched = tracksMatched,
            message = "Restauración completa: $playlistsRestored playlists ($tracksMatched pistas), $smartRestored inteligentes, $eqRestored presets EQ$ratingsNote."
        )
    }

    suspend fun saveBackupToLocalFile(fileName: String? = null): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val rawName = fileName?.trim()?.takeIf { it.isNotEmpty() } ?: "zephyr_backup_$stamp.json"
        val cleanName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").let {
            if (it.endsWith(".json", true)) it else "$it.json"
        }
        val file = File(backupsDir, cleanName)
        file.writeText(exportBackupJson(), Charsets.UTF_8)
        file
    }

    suspend fun listLocalBackups(): List<File> = withContext(Dispatchers.IO) {
        backupsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json", true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    suspend fun restoreBackupFromLocalFile(fileNameOrLatest: String): BackupRestoreReport = withContext(Dispatchers.IO) {
        val target = if (fileNameOrLatest.equals("latest", ignoreCase = true)) {
            listLocalBackups().firstOrNull()
        } else {
            val clean = fileNameOrLatest.trim().let { if (it.endsWith(".json", true)) it else "$it.json" }
            File(backupsDir, clean).takeIf { it.exists() }
        }
        if (target == null || !target.exists()) {
            return@withContext BackupRestoreReport(false, message = "No se encontró el respaldo '$fileNameOrLatest'.")
        }
        importBackupJson(target.readText(Charsets.UTF_8))
    }

    suspend fun writeBackupToUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val json = exportBackupJson()
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } != null
        }.getOrDefault(false)
    }

    suspend fun readBackupFromUri(uri: Uri): BackupRestoreReport = withContext(Dispatchers.IO) {
        val json = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            }
        }.getOrNull() ?: return@withContext BackupRestoreReport(false, message = "No se pudo leer el archivo seleccionado.")
        importBackupJson(json)
    }

    suspend fun exportTextToLocalFile(fileName: String, content: String): File = withContext(Dispatchers.IO) {
        val cleanName = fileName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "export.txt" }
        val file = File(exportsDir, cleanName)
        file.writeText(content, Charsets.UTF_8)
        file
    }

    /**
     * Guarda un punto de restauración automático o manual de la configuración actual
     * (incluyendo ajustes, EQ, playlists, macros, comandos propios y estado de experiencia/plugins).
     */
    suspend fun saveConfigSnapshot(
        reason: String,
        capabilityManager: CapabilityManager? = null
    ): ConfigSnapshotSummary = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = "snap_$now"
        val fileName = "$id.json"
        val backupObj = JSONObject(exportBackupJson())
        val expState = capabilityManager?.getCurrentExperienceState()
        val modeKey = expState?.mode?.key ?: ExperienceMode.EXPERIMENTAL.key
        val disabledList = expState?.disabledCapabilities ?: emptySet()
        val optInList = expState?.enabledOptInCapabilities ?: emptySet()
        val ackList = expState?.acknowledgedWarnings ?: emptySet()

        val root = JSONObject().apply {
            put("id", id)
            put("createdAtMs", now)
            put("reason", reason.ifBlank { "Punto de restauración" })
            put("experienceMode", modeKey)
            put("disabledCapabilities", JSONArray().apply { disabledList.forEach { put(it) } })
            put("enabledOptInCapabilities", JSONArray().apply { optInList.forEach { put(it) } })
            put("acknowledgedWarnings", JSONArray().apply { ackList.forEach { put(it) } })
            put("backupPayload", backupObj)
        }
        File(snapshotsDir, fileName).writeText(root.toString(), Charsets.UTF_8)

        // Conservar únicamente los últimos 8 snapshots para mantener el almacenamiento ligero
        val allFiles = snapshotsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        if (allFiles.size > 8) {
            allFiles.drop(8).forEach { it.delete() }
        }

        logManager?.i(LogCategory.SYSTEM, "Snapshot", "Configuración guardada ($reason).")
        ConfigSnapshotSummary(
            id = id,
            fileName = fileName,
            createdAtMs = now,
            reason = reason.ifBlank { "Punto de restauración" },
            experienceModeKey = modeKey,
            disabledCapabilitiesCount = disabledList.size
        )
    }

    suspend fun listConfigSnapshots(): List<ConfigSnapshotSummary> = withContext(Dispatchers.IO) {
        val files = snapshotsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return@withContext emptyList()

        files.mapNotNull { file ->
            runCatching {
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                val disabledCount = obj.optJSONArray("disabledCapabilities")?.length() ?: 0
                ConfigSnapshotSummary(
                    id = obj.optString("id", file.nameWithoutExtension),
                    fileName = file.name,
                    createdAtMs = obj.optLong("createdAtMs", file.lastModified()),
                    reason = obj.optString("reason", "Punto de restauración"),
                    experienceModeKey = obj.optString("experienceMode", ExperienceMode.SIMPLE.key),
                    disabledCapabilitiesCount = disabledCount
                )
            }.getOrNull()
        }.sortedByDescending { it.createdAtMs }
    }

    suspend fun restoreConfigSnapshot(
        snapshotIdOrLatest: String = "latest",
        capabilityManager: CapabilityManager? = null
    ): BackupRestoreReport = withContext(Dispatchers.IO) {
        val list = listConfigSnapshots()
        val chosen = if (snapshotIdOrLatest.equals("latest", ignoreCase = true) || snapshotIdOrLatest.isBlank()) {
            list.firstOrNull()
        } else {
            list.find { it.id == snapshotIdOrLatest || it.fileName == snapshotIdOrLatest }
        } ?: return@withContext BackupRestoreReport(
            success = false,
            message = "No hay una configuración anterior guardada para restaurar."
        )

        val file = File(snapshotsDir, chosen.fileName)
        if (!file.exists()) {
            return@withContext BackupRestoreReport(false, message = "El snapshot '${chosen.fileName}' ya no existe.")
        }

        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull()
            ?: return@withContext BackupRestoreReport(false, message = "Snapshot corrupto: ${chosen.fileName}.")

        val payload = root.optJSONObject("backupPayload")
            ?: return@withContext BackupRestoreReport(false, message = "El snapshot no contiene datos de configuración.")

        val backupReport = importBackupJson(payload.toString())
        if (!backupReport.success) return@withContext backupReport

        if (capabilityManager != null) {
            val mode = ExperienceMode.fromKey(root.optString("experienceMode", ExperienceMode.EXPERIMENTAL.key))
            val disabled = mutableSetOf<String>()
            root.optJSONArray("disabledCapabilities")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) disabled += v
                }
            }
            val optIns = mutableSetOf<String>()
            root.optJSONArray("enabledOptInCapabilities")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) optIns += v
                }
            }
            val acks = mutableSetOf<String>()
            root.optJSONArray("acknowledgedWarnings")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) acks += v
                }
            }
            capabilityManager.restoreExperienceState(mode, disabled, acks, optIns)
        }

        val msg = "Configuración anterior restaurada (${chosen.reason} • ${chosen.formattedTime()})."
        logManager?.i(LogCategory.SYSTEM, "Snapshot", msg)
        backupReport.copy(message = msg)
    }

    private fun encodeSettings(s: UserSettings): JSONObject = JSONObject().apply {
        put("themeMode", s.themeMode.key)
        put("accentMode", s.accentMode.key)
        put("customAccentHex", s.customAccentHex)
        put("coverSize", s.coverSize.key)
        put("detailCoverStyle", s.detailCoverStyle.key)
        put("showQualityBadges", s.showQualityBadges)
        put("showBottomNavBar", s.showBottomNavBar)
        put("viewMode", s.viewMode.key)
        put("gridColumns", s.gridColumns)
        put("uiDensity", s.uiDensity.key)
        put("fontStyle", s.fontStyle.key)
        put("animationsEnabled", s.animationsEnabled)
        put("animationLevel", s.animationLevel.key)
        put("effectsLevel", s.effectsLevel.key)
        put("hapticsEnabled", s.hapticsEnabled)
        put("onlineLyricsSearchEnabled", s.onlineLyricsSearchEnabled)
        put("onlineLyricsMode", s.onlineLyricsMode.key)
        put("onlineLyricsWifiOnly", s.onlineLyricsWifiOnly)
        put("playerStyle", s.playerStyle.key)
        put("cornerStyle", s.cornerStyle.key)
        put("glassStyle", s.glassStyle.key)
        put("thinkingOrbsMode", s.thinkingOrbsMode.key)
        put("thinkingOrbsModeExplicitlySet", s.thinkingOrbsModeExplicitlySet)
        put("visibleTabs", JSONArray().apply { s.visibleTabs.forEach { put(it.key) } })
        put("crossfadeSeconds", s.crossfadeSeconds)
        put("gaplessEnabled", s.gaplessEnabled)
        put("autoScanOnLaunch", s.autoScanOnLaunch)
        put("alphaIndexMode", s.alphaIndexMode.key)
        put("showVisualizer", s.showVisualizer)
        put("visualizerMasterEnabled", s.visualizerMasterEnabled)
        put("visualizerQuality", s.visualizerQuality.key)
        put("startupScriptName", s.startupScriptName)
        put("lyrics", encodeLyrics(s.lyrics))
        put("customLyricsPresets", JSONArray(LyricsPresetCodec.encodePresets(s.customLyricsPresets)))
        put("lyricsSongOffsets", JSONObject(LyricsPresetCodec.encodeOffsets(s.lyricsSongOffsets)))
        put("lyricsOutputLatenciesMs", JSONObject(com.example.model.LyricsOutputLatencyCodec.encode(s.lyricsOutputLatenciesMs)))
        put("audioDsp", encodeAudioDsp(s.audioDsp))
        put("deviceProfilesAutoSwitch", s.deviceProfilesAutoSwitch)
        put("deviceProfiles", JSONObject(DeviceAudioProfileCodec.encodeMap(s.deviceProfiles)))
        put("notificationSettings", encodeNotif(s.notificationSettings))
        put("personalization", CustomizationAndLabCodec.encodePersonalization(s.personalization))
        put("zephyrLab", CustomizationAndLabCodec.encodeLab(s.zephyrLab))
        put("terminalAliases", JSONObject(CustomizationAndLabCodec.encodeAliases(s.terminalAliases)))
        put("macros", JSONArray(MacroAndCommandCodec.encodeMacros(s.macros)))
        put("customCommands", JSONArray(MacroAndCommandCodec.encodeCustomCommands(s.customCommands)))
        put("lastFm", LastFmSettingsCodec.encode(s.lastFm))
        put("icons", IconSettingsCodec.encode(s.icons))
        put("typography", JSONObject(TypographySettingsCodec.encodeSettings(s.typography)))
        put("lyricsProviderPrefs", JSONArray(LyricsProviderCodec.encode(s.lyricsProviderPrefs)))
        put("ratingSettings", JSONObject(RatingSettingsCodec.encode(s.ratingSettings)))
        put("onlineRatingSettings", JSONObject(com.example.model.OnlineRatingSettingsCodec.encode(s.onlineRatingSettings)))
        put("castSettings", com.example.model.CastSettingsCodec.encode(s.castSettings))
        put("hearingProtection", com.example.model.HearingProtectionCodec.encodeSettings(s.hearingProtection, stripPinForBackup = true))
        put("appUpdate", com.example.model.AppUpdateSettingsCodec.encode(s.appUpdate, includeCachedResponse = false))
        put("transition", JSONObject(com.example.model.TransitionSettingsCodec.encode(s.transition)))
        put("aiAssistant", com.example.model.AiAssistantSettingsCodec.encode(s.aiAssistant))
        put("showLicenseOnFirstLaunch", s.showLicenseOnFirstLaunch)
        put("hasAcceptedLicense", s.hasAcceptedLicense)
    }

    private fun decodeSettings(obj: JSONObject): UserSettings {
        val tabsArr = obj.optJSONArray("visibleTabs")
        val tabs = mutableListOf<LibraryTab>()
        if (tabsArr != null) {
            for (i in 0 until tabsArr.length()) {
                LibraryTab.fromKey(tabsArr.optString(i))?.let { tabs += it }
            }
        }
        val lyricsObj = obj.optJSONObject("lyrics")
        val lyrics = if (lyricsObj != null) decodeLyrics(lyricsObj) else LyricsSettings()
        val customLyrics = LyricsPresetCodec.decodePresets(obj.optJSONArray("customLyricsPresets")?.toString())
        val offsets = LyricsPresetCodec.decodeOffsets(obj.optJSONObject("lyricsSongOffsets")?.toString())
        val outputLatencies = com.example.model.LyricsOutputLatencyCodec.decode(
            obj.optJSONObject("lyricsOutputLatenciesMs")?.toString()
        )
        val dspObj = obj.optJSONObject("audioDsp")
        val audioDsp = if (dspObj != null) decodeAudioDsp(dspObj) else AudioDspSettings()
        val profiles = DeviceAudioProfileCodec.decodeMap(obj.optJSONObject("deviceProfiles")?.toString())
        val notifObj = obj.optJSONObject("notificationSettings")
        val notif = if (notifObj != null) decodeNotif(notifObj) else NotificationCustomizationSettings()
        val personalization = CustomizationAndLabCodec.decodePersonalization(obj.optJSONObject("personalization"))
        val zephyrLab = CustomizationAndLabCodec.decodeLab(obj.optJSONObject("zephyrLab"))
        val terminalAliases = CustomizationAndLabCodec.decodeAliases(obj.optJSONObject("terminalAliases")?.toString())
        val macros = MacroAndCommandCodec.decodeMacros(obj.optJSONArray("macros")?.toString())
        val customCommands = MacroAndCommandCodec.decodeCustomCommands(obj.optJSONArray("customCommands")?.toString())
        val lastFm = obj.optJSONObject("lastFm")?.let { LastFmSettingsCodec.decode(it) } ?: LastFmSettings()
        val icons = obj.optJSONObject("icons")?.let { IconSettingsCodec.decode(it) } ?: IconCustomizationSettings()
        val fontStyle = FontStyle.fromKey(obj.optString("fontStyle", FontStyle.DEFAULT.key))
        val typography = obj.optJSONObject("typography")?.let {
            TypographySettingsCodec.decodeSettings(it.toString())
        } ?: TypographySystemSettings.fromLegacyFontStyle(fontStyle)
        val providerPrefs = LyricsProviderCodec.decode(obj.optJSONArray("lyricsProviderPrefs")?.toString())
        val ratingSettings = obj.optJSONObject("ratingSettings")?.let {
            RatingSettingsCodec.decode(it.toString())
        } ?: RatingSettings()
        val onlineRatingSettings = obj.optJSONObject("onlineRatingSettings")?.let {
            com.example.model.OnlineRatingSettingsCodec.decode(it.toString())
        } ?: com.example.model.OnlineRatingSettings()
        val castSettings = obj.optJSONObject("castSettings")?.let {
            com.example.model.CastSettingsCodec.decode(it)
        } ?: com.example.model.CastSettings()
        val hearingProtection = obj.optJSONObject("hearingProtection")?.let {
            com.example.model.HearingProtectionCodec.decodeSettings(it.toString()).copy(
                pinEnabled = false,
                pinSalt = "",
                pinHash = ""
            )
        } ?: com.example.model.HearingProtectionSettings()
        val appUpdate = obj.optJSONObject("appUpdate")?.let {
            com.example.model.AppUpdateSettingsCodec.decode(it)
        } ?: com.example.model.AppUpdateSettings()
        val transitionSettings = obj.optJSONObject("transition")?.let {
            com.example.model.TransitionSettingsCodec.decode(it.toString())
        } ?: com.example.model.TransitionSettings()
        val aiAssistantSettings = obj.optJSONObject("aiAssistant")?.let {
            com.example.model.AiAssistantSettingsCodec.decode(it.toString())
        } ?: com.example.model.AiAssistantSettings()

        val legacyAnim = obj.optBoolean("animationsEnabled", true)
        val animLevel = obj.optString("animationLevel", "")
            .takeIf { it.isNotBlank() }
            ?.let { AnimationLevel.fromKey(it) }
            ?: if (legacyAnim) AnimationLevel.NORMAL else AnimationLevel.OFF
        val fxLevel = obj.optString("effectsLevel", "")
            .takeIf { it.isNotBlank() }
            ?.let { EffectsLevel.fromKey(it) }
            ?: EffectsLevel.fromAnimationLevel(animLevel)

        return UserSettings(
            themeMode = AppThemeMode.fromKey(obj.optString("themeMode", AppThemeMode.DARK.key)),
            accentMode = AccentMode.fromKey(obj.optString("accentMode", AccentMode.ALBUM.key)),
            customAccentHex = obj.optString("customAccentHex", "#00E5FF"),
            coverSize = CoverSize.fromKey(obj.optString("coverSize", CoverSize.MEDIUM.key)),
            detailCoverStyle = DetailCoverStyle.fromKey(obj.optString("detailCoverStyle", DetailCoverStyle.LARGE.key)),
            showQualityBadges = obj.optBoolean("showQualityBadges", true),
            showBottomNavBar = obj.optBoolean("showBottomNavBar", false),
            viewMode = ViewMode.fromKey(obj.optString("viewMode", ViewMode.LIST.key)),
            gridColumns = obj.optInt("gridColumns", 2).coerceIn(2, 4),
            uiDensity = UiDensity.fromKey(obj.optString("uiDensity", UiDensity.COMFORTABLE.key)),
            fontStyle = fontStyle,
            animationsEnabled = animLevel != AnimationLevel.OFF,
            animationLevel = animLevel,
            effectsLevel = fxLevel,
            hapticsEnabled = obj.optBoolean("hapticsEnabled", true),
            onlineLyricsSearchEnabled = obj.optBoolean("onlineLyricsSearchEnabled", false),
            onlineLyricsMode = OnlineLyricsMode.fromKey(obj.optString("onlineLyricsMode"))
                ?: OnlineLyricsMode.MANUAL,
            onlineLyricsWifiOnly = obj.optBoolean("onlineLyricsWifiOnly", false),
            playerStyle = PlayerStyle.fromKey(obj.optString("playerStyle", PlayerStyle.MODERN.key)),
            cornerStyle = CornerStyle.fromKey(obj.optString("cornerStyle", CornerStyle.ROUNDED.key)),
            glassStyle = com.example.model.GlassStyle.fromKey(obj.optString("glassStyle")) ?: com.example.model.GlassStyle.NORMAL,
            thinkingOrbsMode = com.example.model.ThinkingOrbsMode.fromKey(obj.optString("thinkingOrbsMode"))
                ?: com.example.model.ThinkingOrbsMode.NORMAL,
            thinkingOrbsModeExplicitlySet = obj.optBoolean("thinkingOrbsModeExplicitlySet", false),
            visibleTabs = tabs.distinct().ifEmpty { LibraryTab.defaultTabs() },
            crossfadeSeconds = obj.optInt("crossfadeSeconds", 0).coerceIn(0, 12),
            gaplessEnabled = obj.optBoolean("gaplessEnabled", true),
            autoScanOnLaunch = obj.optBoolean("autoScanOnLaunch", true),
            alphaIndexMode = com.example.model.AlphaIndexMode.fromKey(obj.optString("alphaIndexMode"))
                ?: com.example.model.AlphaIndexMode.AUTO,
            showVisualizer = obj.optBoolean("showVisualizer", true),
            visualizerMasterEnabled = obj.optBoolean("visualizerMasterEnabled", obj.optBoolean("showVisualizer", true)),
            visualizerQuality = com.example.model.VisualizerQuality.fromKey(obj.optString("visualizerQuality"))
                ?: com.example.model.VisualizerQuality.MEDIUM,
            startupScriptName = obj.optString("startupScriptName", "startup.zx"),
            lyrics = lyrics,
            customLyricsPresets = customLyrics,
            lyricsSongOffsets = offsets,
            lyricsOutputLatenciesMs = outputLatencies,
            audioDsp = audioDsp,
            deviceProfilesAutoSwitch = obj.optBoolean("deviceProfilesAutoSwitch", true),
            deviceProfiles = profiles,
            notificationSettings = notif,
            personalization = personalization,
            zephyrLab = zephyrLab,
            terminalAliases = terminalAliases,
            macros = macros,
            customCommands = customCommands,
            lastFm = lastFm,
            icons = icons,
            typography = typography,
            lyricsProviderPrefs = providerPrefs,
            ratingSettings = ratingSettings,
            onlineRatingSettings = onlineRatingSettings,
            castSettings = castSettings,
            hearingProtection = hearingProtection,
            appUpdate = appUpdate,
            transition = transitionSettings,
            aiAssistant = aiAssistantSettings,
            showLicenseOnFirstLaunch = obj.optBoolean("showLicenseOnFirstLaunch", false),
            hasAcceptedLicense = obj.optBoolean("hasAcceptedLicense", false)
        )
    }

    private fun encodeAudioDsp(d: AudioDspSettings): JSONObject = JSONObject().apply {
        put("outputEncodingPreference", d.outputEncodingPreference.key)
        put("decoderPreference", d.decoderPreference.key)
        put("replayGainEnabled", d.replayGainEnabled)
        put("replayGainMode", d.replayGainMode.key)
        put("replayGainPreampDb", d.replayGainPreampDb.toDouble())
        put("replayGainFallbackDb", d.replayGainFallbackDb.toDouble())
        put("replayGainPreventClipping", d.replayGainPreventClipping)
        put("normalizationEnabled", d.normalizationEnabled)
        put("normalizationTargetDb", d.normalizationTargetDb.toDouble())
        put("monoEnabled", d.monoEnabled)
        put("swapChannels", d.swapChannels)
        put("invertPhaseLeft", d.invertPhaseLeft)
        put("invertPhaseRight", d.invertPhaseRight)
        put("crossfeedEnabled", d.crossfeedEnabled)
        put("crossfeedPreset", d.crossfeedPreset.key)
        put("crossfeedLevelPercent", d.crossfeedLevelPercent)
        put("compressorEnabled", d.compressorEnabled)
        put("compressorThresholdDb", d.compressorThresholdDb.toDouble())
        put("compressorRatio", d.compressorRatio.toDouble())
        put("compressorAttackMs", d.compressorAttackMs.toDouble())
        put("compressorReleaseMs", d.compressorReleaseMs.toDouble())
        put("compressorMakeupGainDb", d.compressorMakeupGainDb.toDouble())
        put("ditherEnabled", d.ditherEnabled)
        put("ditherTargetBits", d.ditherTargetBits)
        put("ditherNoiseShaping", d.ditherNoiseShaping)
        put("audioSafeModeEnabled", d.audioSafeModeEnabled)
    }

    private fun decodeAudioDsp(obj: JSONObject): AudioDspSettings = AudioDspSettings(
        outputEncodingPreference = OutputEncodingPreference.fromKey(obj.optString("outputEncodingPreference", "float32")),
        decoderPreference = DecoderPreference.fromKey(obj.optString("decoderPreference", DecoderPreference.AUTO.key)),
        replayGainEnabled = obj.optBoolean("replayGainEnabled", false),
        replayGainMode = ReplayGainMode.fromKey(obj.optString("replayGainMode", "track")),
        replayGainPreampDb = obj.optDouble("replayGainPreampDb", 0.0).toFloat().coerceIn(-12f, 12f),
        replayGainFallbackDb = obj.optDouble("replayGainFallbackDb", 0.0).toFloat().coerceIn(-12f, 12f),
        replayGainPreventClipping = obj.optBoolean("replayGainPreventClipping", true),
        normalizationEnabled = obj.optBoolean("normalizationEnabled", false),
        normalizationTargetDb = obj.optDouble("normalizationTargetDb", -14.0).toFloat().coerceIn(-24f, -6f),
        monoEnabled = obj.optBoolean("monoEnabled", false),
        swapChannels = obj.optBoolean("swapChannels", false),
        invertPhaseLeft = obj.optBoolean("invertPhaseLeft", false),
        invertPhaseRight = obj.optBoolean("invertPhaseRight", false),
        crossfeedEnabled = obj.optBoolean("crossfeedEnabled", false),
        crossfeedPreset = CrossfeedPreset.fromKey(obj.optString("crossfeedPreset", "bauer")),
        crossfeedLevelPercent = obj.optInt("crossfeedLevelPercent", 35).coerceIn(0, 100),
        compressorEnabled = obj.optBoolean("compressorEnabled", false),
        compressorThresholdDb = obj.optDouble("compressorThresholdDb", -18.0).toFloat().coerceIn(-36f, 0f),
        compressorRatio = obj.optDouble("compressorRatio", 3.0).toFloat().coerceIn(1.2f, 12f),
        compressorAttackMs = obj.optDouble("compressorAttackMs", 12.0).toFloat().coerceIn(1f, 100f),
        compressorReleaseMs = obj.optDouble("compressorReleaseMs", 180.0).toFloat().coerceIn(30f, 1000f),
        compressorMakeupGainDb = obj.optDouble("compressorMakeupGainDb", 3.0).toFloat().coerceIn(0f, 18f),
        ditherEnabled = obj.optBoolean("ditherEnabled", false),
        ditherTargetBits = obj.optInt("ditherTargetBits", 16).coerceIn(16, 24),
        ditherNoiseShaping = obj.optBoolean("ditherNoiseShaping", true),
        audioSafeModeEnabled = obj.optBoolean("audioSafeModeEnabled", false)
    )

    private fun encodeNotif(n: NotificationCustomizationSettings): JSONObject = JSONObject().apply {
        put("showSeekButtons", n.showSeekButtons)
        put("showFavoriteButton", n.showFavoriteButton)
        put("showShuffleButton", n.showShuffleButton)
        put("showFormatInSubtitle", n.showFormatInSubtitle)
        put("colorized", n.colorized)
    }

    private fun decodeNotif(obj: JSONObject): NotificationCustomizationSettings = NotificationCustomizationSettings(
        showSeekButtons = obj.optBoolean("showSeekButtons", true),
        showFavoriteButton = obj.optBoolean("showFavoriteButton", true),
        showShuffleButton = obj.optBoolean("showShuffleButton", true),
        showFormatInSubtitle = obj.optBoolean("showFormatInSubtitle", true),
        colorized = obj.optBoolean("colorized", true)
    )

    private fun encodeLyrics(l: LyricsSettings): JSONObject = JSONObject().apply {
        put("presetName", l.presetName)
        put("fontSizeSp", l.fontSizeSp.toDouble())
        put("fontOption", l.fontOption.key)
        put("fontWeight", l.fontWeight.key)
        put("alignment", l.alignment.key)
        put("lineSpacingDp", l.lineSpacingDp)
        put("colorSource", l.colorSource.key)
        put("activeColorHex", l.activeColorHex)
        put("activeWordColorHex", l.activeWordColorHex)
        put("sungWordColorHex", l.sungWordColorHex)
        put("inactiveColorHex", l.inactiveColorHex)
        put("pastColorHex", l.pastColorHex)
        put("gradientEnabled", l.gradientEnabled)
        put("secondaryGradientHex", l.secondaryGradientHex)
        put("inactiveOpacity", l.inactiveOpacity.toDouble())
        put("inactiveBlurDp", l.inactiveBlurDp.toDouble())
        put("activeScale", l.activeScale.toDouble())
        put("animationType", l.animationType.key)
        put("lineTransition", l.lineTransition.key)
        put("wordByWordHighlight", l.wordByWordHighlight)
        put("wordEffect", l.wordEffect.key)
        put("wordEffectIntensity", l.wordEffectIntensity.toDouble())
        put("wordEffectDurationMs", l.wordEffectDurationMs)
        put("showTranslatedLyrics", l.showTranslatedLyrics)
        put("backgroundMode", l.backgroundMode.key)
        put("solidBackgroundHex", l.solidBackgroundHex)
        put("autoScroll", l.autoScroll)
        put("tapToSeek", l.tapToSeek)
        put("keepScreenOn", l.keepScreenOn)
        put("smoothClockEnabled", l.smoothClockEnabled)
        put("scrollSpeed", l.scrollSpeed.key)
        put("staggerEnabled", l.staggerEnabled)
        put("panelSize", l.panelSize.key)
        put("wordOffsetMs", l.wordOffsetMs.coerceIn(-300, 300))
    }

    private fun decodeLyrics(obj: JSONObject): LyricsSettings = LyricsSettings(
        presetName = obj.optString("presetName", "Pixel"),
        fontSizeSp = obj.optDouble("fontSizeSp", 22.0).toFloat().coerceIn(14f, 40f),
        fontOption = LyricsFontOption.fromKey(obj.optString("fontOption", "app")),
        fontWeight = LyricsFontWeight.fromKey(obj.optString("fontWeight", "bold")),
        alignment = LyricsAlignment.fromKey(obj.optString("alignment", "center")) ?: LyricsAlignment.CENTER,
        lineSpacingDp = obj.optInt("lineSpacingDp", 12).coerceIn(2, 28),
        colorSource = LyricsColorSource.fromKey(obj.optString("colorSource", "accent")),
        activeColorHex = obj.optString("activeColorHex", "#00E5FF"),
        activeWordColorHex = obj.optString("activeWordColorHex", ""),
        sungWordColorHex = obj.optString("sungWordColorHex", ""),
        inactiveColorHex = obj.optString("inactiveColorHex", ""),
        pastColorHex = obj.optString("pastColorHex", ""),
        gradientEnabled = obj.optBoolean("gradientEnabled", true),
        secondaryGradientHex = obj.optString("secondaryGradientHex", "#7C4DFF"),
        inactiveOpacity = obj.optDouble("inactiveOpacity", 0.50).toFloat().coerceIn(0.15f, 1.0f),
        inactiveBlurDp = obj.optDouble("inactiveBlurDp", 1.5).toFloat().coerceIn(0f, 12f),
        activeScale = obj.optDouble("activeScale", 1.10).toFloat().coerceIn(1.0f, 1.4f),
        animationType = LyricsAnimationType.fromKey(obj.optString("animationType", "smooth")) ?: LyricsAnimationType.SMOOTH,
        lineTransition = LyricsLineTransition.fromKey(obj.optString("lineTransition", "apple")) ?: LyricsLineTransition.APPLE_MUSIC,
        wordByWordHighlight = obj.optBoolean("wordByWordHighlight", true),
        wordEffect = LyricsWordEffect.fromKey(obj.optString("wordEffect", "fill")) ?: LyricsWordEffect.PROGRESSIVE_FILL,
        wordEffectIntensity = obj.optDouble("wordEffectIntensity", 0.72).toFloat().coerceIn(0f, 1f),
        wordEffectDurationMs = obj.optInt("wordEffectDurationMs", 260).coerceIn(120, 800),
        showTranslatedLyrics = obj.optBoolean("showTranslatedLyrics", true),
        backgroundMode = LyricsBackgroundMode.fromKey(obj.optString("backgroundMode", "gradient")) ?: LyricsBackgroundMode.COVER_GRADIENT,
        solidBackgroundHex = obj.optString("solidBackgroundHex", "#111622"),
        autoScroll = obj.optBoolean("autoScroll", true),
        tapToSeek = obj.optBoolean("tapToSeek", true),
        keepScreenOn = obj.optBoolean("keepScreenOn", true),
        smoothClockEnabled = obj.optBoolean("smoothClockEnabled", true),
        scrollSpeed = LyricsScrollSpeed.fromKey(obj.optString("scrollSpeed", "normal")) ?: LyricsScrollSpeed.NORMAL,
        staggerEnabled = obj.optBoolean("staggerEnabled", true),
        panelSize = LyricsPanelSize.fromKey(obj.optString("panelSize", "large")) ?: LyricsPanelSize.LARGE,
        wordOffsetMs = obj.optInt("wordOffsetMs", 0).coerceIn(-300, 300)
    )

    private fun encodeEqState(eq: EqState): JSONObject = JSONObject().apply {
        put("enabled", eq.enabled)
        put("mode", eq.mode.key)
        put("presetName", eq.presetName)
        put("bandCount", eq.bandCount)
        put("bands", JSONArray(EqPresetCodec.encodeBands(eq.bands)))
        put("basicBassDb", eq.basicBassDb.toDouble())
        put("basicMidDb", eq.basicMidDb.toDouble())
        put("basicTrebleDb", eq.basicTrebleDb.toDouble())
        put("bassBoostPercent", eq.bassBoostPercent)
        put("virtualizerPercent", eq.virtualizerPercent)
        put("preampDb", eq.preampDb.toDouble())
        put("limiterEnabled", eq.limiterEnabled)
        put("limiterThresholdDb", eq.limiterThresholdDb.toDouble())
        put("balanceLr", eq.balanceLr.toDouble())
        put("autoEqPerTrack", eq.autoEqPerTrack)
        put(
            "adaptive",
            JSONObject().apply {
                put("enabled", eq.adaptive.enabled)
                put("intensityPercent", eq.adaptive.intensityPercent)
                put("speed", eq.adaptive.speed.key)
                put("mode", eq.adaptive.mode.key)
                put("frozen", eq.adaptive.frozen)
                put("frozenOffsetsDb", JSONArray().apply {
                    eq.adaptive.frozenOffsetsDb.take(5).forEach { put(it.toDouble()) }
                })
            }
        )
    }

    private fun decodeEqState(obj: JSONObject): EqState {
        val bandCount = obj.optInt("bandCount", 10).coerceIn(10, 31)
        val bands = EqPresetCodec.decodeBands(obj.optJSONArray("bands")?.toString() ?: "[]")
        val adaptiveObj = obj.optJSONObject("adaptive")
        val adaptive = if (adaptiveObj != null) {
            val offsetsArr = adaptiveObj.optJSONArray("frozenOffsetsDb")
            val offsets = List(5) { idx ->
                (offsetsArr?.optDouble(idx, 0.0) ?: 0.0).toFloat().coerceIn(-6f, 6f)
            }
            AdaptiveEqSettings(
                enabled = adaptiveObj.optBoolean("enabled", false),
                intensityPercent = adaptiveObj.optInt("intensityPercent", 60).coerceIn(0, 100),
                speed = AdaptiveEqSpeed.fromKey(adaptiveObj.optString("speed")) ?: AdaptiveEqSpeed.MEDIUM,
                mode = AdaptiveEqMode.fromKey(adaptiveObj.optString("mode")) ?: AdaptiveEqMode.BOTH,
                frozen = adaptiveObj.optBoolean("frozen", false),
                frozenOffsetsDb = offsets
            )
        } else {
            AdaptiveEqSettings()
        }
        return EqState(
            enabled = obj.optBoolean("enabled", true),
            mode = if (obj.optString("mode") == EqMode.ADVANCED.key) EqMode.ADVANCED else EqMode.BASIC,
            presetName = obj.optString("presetName", "Plano"),
            bandCount = bandCount,
            bands = bands,
            basicBassDb = obj.optDouble("basicBassDb", 0.0).toFloat(),
            basicMidDb = obj.optDouble("basicMidDb", 0.0).toFloat(),
            basicTrebleDb = obj.optDouble("basicTrebleDb", 0.0).toFloat(),
            bassBoostPercent = obj.optInt("bassBoostPercent", 0).coerceIn(0, 100),
            virtualizerPercent = obj.optInt("virtualizerPercent", 0).coerceIn(0, 100),
            preampDb = obj.optDouble("preampDb", 0.0).toFloat().coerceIn(-15f, 12f),
            limiterEnabled = obj.optBoolean("limiterEnabled", true),
            limiterThresholdDb = obj.optDouble("limiterThresholdDb", -0.3).toFloat().coerceIn(-6f, 0f),
            balanceLr = obj.optDouble("balanceLr", 0.0).toFloat().coerceIn(-1f, 1f),
            autoEqPerTrack = obj.optBoolean("autoEqPerTrack", false),
            adaptive = adaptive
        )
    }
}
