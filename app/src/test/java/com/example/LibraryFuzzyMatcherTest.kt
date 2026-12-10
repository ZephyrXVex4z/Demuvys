// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiCatalogBuilder
import com.example.ai.AiListeningStatsContext
import com.example.ai.AiPromptContextBuilder
import com.example.ai.AiResponseParser
import com.example.ai.FuzzyMatchResult
import com.example.ai.LibraryFuzzyMatcher
import com.example.data.db.SongDao
import com.example.data.security.AiCredentialStore
import com.example.di.appModule
import com.example.model.AiAction
import com.example.model.AiAssistantSettings
import com.example.model.AiCatalogAlbum
import com.example.model.AiCatalogArtist
import com.example.model.AiCatalogCounts
import com.example.model.AiCatalogDetailMode
import com.example.model.AiCatalogGenre
import com.example.model.AiCatalogIndex
import com.example.model.AiCatalogSong
import com.example.model.AiChatMessage
import com.example.model.AiChatRole
import com.example.model.AiPricingConfig
import com.example.model.AiProviderType
import com.example.model.AiUsageStats
import com.example.model.RatingLookup
import com.example.model.Song
import com.example.model.TopArtistStat
import com.example.terminal.TerminalEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LibraryFuzzyMatcherTest {

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    private fun startTestKoin(): org.koin.core.Koin {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return GlobalContext.getOrNull() ?: startKoin {
            allowOverride(true)
            androidContext(context)
            modules(appModule)
        }.koin
    }

    private fun testSong(
        id: Long,
        title: String,
        artist: String,
        album: String,
        year: Int = 2013,
        genre: String = "Electronic",
        playCount: Int = 5,
        uri: String = "content://media/external/audio/media/$id",
        fileName: String = "track_$id.flac",
        folderPath: String = "/storage/emulated/0/Music/$artist/$album"
    ): Song = Song(
        id = id,
        uri = uri,
        fileName = fileName,
        folderPath = folderPath,
        folderUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic",
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        year = year,
        genre = genre,
        trackNumber = id.toInt(),
        discNumber = 1,
        durationMs = 210_000L,
        sizeBytes = 25_000_000L,
        format = "FLAC",
        bitDepth = 24,
        sampleRate = 96000,
        bitrateKbps = 2100,
        channels = 2,
        lrcUri = null,
        isSingle = album.isBlank(),
        isFavorite = false,
        dateAdded = 1_700_000_000_000L,
        dateModified = 1_700_000_000_000L,
        playCount = playCount
    )

    private fun buildSampleCatalog(): AiCatalogIndex {
        val artists = listOf(
            AiCatalogArtist("a1", "AC/DC", "ac dc", 2, listOf("b1"), listOf("Rock")),
            AiCatalogArtist("a2", "Beyoncé", "beyonce", 2, listOf("b2"), listOf("Pop")),
            AiCatalogArtist("a3", "Daft Punk", "daft punk", 4, listOf("b3", "b4", "b5"), listOf("Electronic")),
            AiCatalogArtist("a4", "Mike Oldfield", "mike oldfield", 2, listOf("b6"), listOf("Progressive Rock"))
        )
        val albums = listOf(
            AiCatalogAlbum("b1", "Back In Black", "back in black", "a1", "AC/DC", 1980, 2, listOf(1L, 2L)),
            AiCatalogAlbum("b2", "Renaissance", "renaissance", "a2", "Beyoncé", 2022, 2, listOf(3L, 4L)),
            AiCatalogAlbum("b3", "Random Access Memories (10th Anniversary Edition)", "random access memories", "a3", "Daft Punk", 2023, 2, listOf(5L, 6L)),
            AiCatalogAlbum("b4", "Alive 2007 (Remastered)", "alive 2007", "a3", "Daft Punk", 2007, 2, listOf(7L, 8L)),
            AiCatalogAlbum("b5", "Discovery", "discovery", "a3", "Daft Punk", 2001, 2, listOf(9L, 10L)),
            AiCatalogAlbum("b6", "Discovery", "discovery", "a4", "Mike Oldfield", 1984, 2, listOf(11L, 12L))
        )
        val songs = listOf(
            AiCatalogSong(1L, "Hells Bells", "hells bells", "a1", "b1", 1, 1, 312_000L, "Rock", 5.0, 12, false, true),
            AiCatalogSong(3L, "Canción", "cancion", "a2", "b2", 1, 1, 210_000L, "Pop", 4.5, 9, false, false),
            AiCatalogSong(5L, "Get Lucky", "get lucky", "a3", "b3", 8, 1, 369_000L, "Electronic", 5.0, 40, false, true),
            AiCatalogSong(7L, "Around the World / Harder, Better, Faster, Stronger", "around the world harder better faster stronger", "a3", "b4", 3, 1, 342_000L, "Electronic", 5.0, 25, false, true),
            AiCatalogSong(9L, "One More Time", "one more time", "a3", "b5", 1, 1, 320_000L, "Electronic", 5.0, 50, false, true),
            AiCatalogSong(11L, "To France", "to france", "a4", "b6", 1, 1, 283_000L, "Progressive Rock", 4.5, 14, false, false)
        )
        return AiCatalogIndex(
            schema = 1,
            generatedAtMs = 1_700_000_000_000L,
            libraryHash = "abc123def456",
            counts = AiCatalogCounts(songs = songs.size, albums = albums.size, artists = artists.size),
            genres = listOf(
                AiCatalogGenre("Electronic", 3),
                AiCatalogGenre("Rock", 1),
                AiCatalogGenre("Pop", 1),
                AiCatalogGenre("Progressive Rock", 1)
            ),
            artists = artists,
            albums = albums,
            songs = songs
        )
    }

    @Test
    fun `fuzzy matcher resolves edition suffixes diacritics punctuation and ambiguity`() {
        val catalog = buildSampleCatalog()

        // 1. "Random Access Memories" -> "Random Access Memories (10th Anniversary Edition)"
        val ramResult = LibraryFuzzyMatcher.matchAlbum(catalog, "Random Access Memories")
        assertTrue(ramResult is FuzzyMatchResult.Found)
        assertEquals("b3", (ramResult as FuzzyMatchResult.Found).item.id)

        // 2. "Alive 2007" -> "Alive 2007 (Remastered)"
        val aliveResult = LibraryFuzzyMatcher.matchAlbum(catalog, "Alive 2007")
        assertTrue(aliveResult is FuzzyMatchResult.Found)
        assertEquals("b4", (aliveResult as FuzzyMatchResult.Found).item.id)

        // 3. "Beyonce" -> "Beyoncé"
        val beyonceResult = LibraryFuzzyMatcher.matchArtist(catalog, "Beyonce")
        assertTrue(beyonceResult is FuzzyMatchResult.Found)
        assertEquals("a2", (beyonceResult as FuzzyMatchResult.Found).item.id)

        // 4. "ACDC" -> "AC/DC"
        val acdcResult = LibraryFuzzyMatcher.matchArtist(catalog, "ACDC")
        assertTrue(acdcResult is FuzzyMatchResult.Found)
        assertEquals("a1", (acdcResult as FuzzyMatchResult.Found).item.id)

        // 5. Accented song title "Cancion" -> "Canción"
        val songResult = LibraryFuzzyMatcher.matchSong(catalog, "Cancion")
        assertTrue(songResult is FuzzyMatchResult.Found)
        assertEquals(3L, (songResult as FuzzyMatchResult.Found).item.id)

        // 6. Ambiguous duplicate album name across different artists -> Ambiguous
        val ambiguousAlbum = LibraryFuzzyMatcher.matchAlbum(catalog, "Discovery")
        assertTrue(ambiguousAlbum is FuzzyMatchResult.Ambiguous)
        val candidates = (ambiguousAlbum as FuzzyMatchResult.Ambiguous).candidates
        assertEquals(2, candidates.size)
        assertEquals(setOf("b5", "b6"), candidates.map { it.id }.toSet())
    }

    @Test
    fun `response parser handles fenced json plain text fallback whitelist rejection max 100 items and create_playlist`() {
        val fencedJson = """
            Claro, aquí tienes la respuesta:
            ```json
            {
              "mensaje": "Reproduciendo Random Access Memories de Daft Punk.",
              "accion": {"tipo": "play_album", "album_id": "b3", "album": "Random Access Memories", "artista": "Daft Punk"},
              "recomendaciones": {
                "en_biblioteca": [{"titulo": "Get Lucky", "artista": "Daft Punk", "album": "Random Access Memories", "id": "5"}],
                "externos": [{"artista": "Justice", "motivo": "Electro francés afín"}]
              }
            }
            ```
            ¡Disfruta!
        """.trimIndent()
        val parsedFenced = AiResponseParser.parse(fencedJson)
        assertTrue(parsedFenced.wasValidJson)
        assertNull(parsedFenced.rejectedActionReason)
        assertTrue(parsedFenced.accion is AiAction.PlayAlbum)
        assertEquals("b3", (parsedFenced.accion as AiAction.PlayAlbum).albumId)
        assertEquals(1, parsedFenced.enBiblioteca.size)
        assertEquals(1, parsedFenced.externos.size)

        val plainFallback = AiResponseParser.parse("Hola, hoy no encontré ese disco en tu catálogo.")
        assertFalse(plainFallback.wasValidJson)
        assertNull(plainFallback.accion)
        assertEquals("Hola, hoy no encontré ese disco en tu catálogo.", plainFallback.mensaje)

        val forbiddenVolume = AiResponseParser.parse(
            """{"mensaje":"Subo volumen","accion":{"tipo":"set_volume","value":100}}"""
        )
        assertTrue(forbiddenVolume.wasValidJson)
        assertNull(forbiddenVolume.accion)
        assertNotNull(forbiddenVolume.rejectedActionReason)
        assertTrue(forbiddenVolume.rejectedActionReason!!.contains("set_volume"))

        val forbiddenDelete = AiResponseParser.parse(
            """{"mensaje":"Borro archivos","accion":{"tipo":"delete_file","path":"/tmp/x"}}"""
        )
        assertNull(forbiddenDelete.accion)
        assertNotNull(forbiddenDelete.rejectedActionReason)

        val oversizedItemsJson = (1..140).joinToString(",") { it.toString() }
        val createQueue140 = AiResponseParser.parse(
            """{"mensaje":"Lista larga","accion":{"tipo":"create_queue","nombre":"Mega","items":[$oversizedItemsJson]}}"""
        )
        assertTrue(createQueue140.accion is AiAction.CreateQueue)
        assertEquals(AiAction.MAX_ACTION_ITEMS, (createQueue140.accion as AiAction.CreateQueue).items.size)

        val createPlaylist = AiResponseParser.parse(
            """{"mensaje":"Sugiero crear playlist","accion":{"tipo":"create_playlist","nombre":"Noche","items":[{"id":5,"titulo":"Get Lucky","artista":"Daft Punk"}]}}"""
        )
        val playlistAction = createPlaylist.accion as AiAction.CreatePlaylist
        assertEquals("Noche", playlistAction.name)
        assertEquals(1, playlistAction.items.size)
    }

    @Test
    fun `prompt context builder keeps deterministic cacheable prefix auto downgrades and honors listening stats toggle`() {
        val catalog = buildSampleCatalog()
        val baseSettings = AiAssistantSettings(
            enabled = true,
            networkEnabled = true,
            consentAccepted = true,
            catalogDetailMode = AiCatalogDetailMode.COMPACT,
            shareListeningStats = false
        )
        val payloadA = AiPromptContextBuilder.buildPayload(
            catalog = catalog,
            settings = baseSettings,
            userMessage = "Pon algo de Daft Punk",
            history = emptyList()
        )
        val payloadB = AiPromptContextBuilder.buildPayload(
            catalog = catalog,
            settings = baseSettings,
            userMessage = "Ahora recomienda rock",
            history = listOf(
                AiChatMessage(id = "1", role = AiChatRole.USER, text = "Pon algo de Daft Punk"),
                AiChatMessage(id = "2", role = AiChatRole.ASSISTANT, text = "Reproduciendo Daft Punk.")
            )
        )
        assertEquals(payloadA.systemPrompt, payloadB.systemPrompt)
        assertFalse(payloadA.turns.last().content.contains("<ESTADISTICAS_ESCUCHA>"))

        val statsContext = AiListeningStatsContext(
            topArtists = listOf(
                TopArtistStat(
                    artistName = "Daft Punk",
                    totalPlays = 115,
                    totalListenedMs = 500_000L,
                    trackCount = 4,
                    representativeUri = "content://media/external/audio/media/5"
                )
            ),
            topAlbums = emptyList(),
            recentlyPlayed = emptyList()
        )
        val payloadWithStats = AiPromptContextBuilder.buildPayload(
            catalog = catalog,
            settings = baseSettings.copy(shareListeningStats = true),
            userMessage = "¿Qué escucho más?",
            history = emptyList(),
            listeningStats = statsContext
        )
        assertTrue(payloadWithStats.turns.last().content.contains("<ESTADISTICAS_ESCUCHA>"))
        assertTrue(payloadWithStats.turns.last().content.contains("Daft Punk (115 plays)"))

        // Large enough catalog + tight token budget -> auto-downgrade WITH_SONGS -> COMPACT
        val tightBudgetSettings = baseSettings.copy(
            catalogDetailMode = AiCatalogDetailMode.WITH_SONGS,
            maxContextTokensEstimate = 1500
        )
        val bigSongs = (1..200).map { idx ->
            AiCatalogSong(
                id = idx.toLong(),
                title = "Very Long Symphonic Track Title Number $idx With Extra Descriptive Subtitle",
                titleNorm = "very long symphonic track title number $idx with extra descriptive subtitle",
                artistId = "a3",
                albumId = "b3",
                track = idx,
                disc = 1,
                durationMs = 200_000L,
                genre = "Electronic",
                rating = 5.0,
                playCount = idx,
                isSingle = false,
                isFavorite = false
            )
        }
        val bigCatalog = catalog.copy(
            counts = catalog.counts.copy(songs = bigSongs.size),
            songs = bigSongs
        )
        val downgradedPayload = AiPromptContextBuilder.buildPayload(
            catalog = bigCatalog,
            settings = tightBudgetSettings,
            userMessage = "Hola",
            history = emptyList()
        )
        assertTrue(downgradedPayload.downgradedFromSongsToCompact)
        assertEquals(AiCatalogDetailMode.COMPACT, downgradedPayload.effectiveDetailMode)
        assertEquals(0, downgradedPayload.includedSongs)
    }

    @Test
    fun `catalog builder writes atomic json without paths uris or filenames`() {
        val koin = startTestKoin()
        val songDao = koin.get<SongDao>()
        val builder = AiCatalogBuilder(songDao)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val targetFile = File(context.filesDir, "ai_test/catalog.json")
        if (targetFile.exists()) targetFile.delete()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()

        val songs = listOf(
            testSong(
                id = 101L,
                title = "Instant Crush",
                artist = "Daft Punk",
                album = "Random Access Memories",
                uri = "content://media/external/audio/media/999101",
                fileName = "05_instant_crush_secret_filename.flac",
                folderPath = "/storage/emulated/0/PrivateMusic/HiddenFolder"
            ),
            testSong(
                id = 102L,
                title = "Giorgio by Moroder",
                artist = "Daft Punk",
                album = "Random Access Memories",
                uri = "content://media/external/audio/media/999102",
                fileName = "03_giorgio.dsf",
                folderPath = "/sdcard/SecretRip"
            )
        )

        val output = builder.buildFromSongsAndWrite(
            songs = songs,
            targetFile = targetFile,
            ratingLookup = RatingLookup(),
            generatedAtMs = 1_700_000_000_000L
        )

        assertTrue(targetFile.exists())
        assertFalse(tmpFile.exists())
        assertEquals(2, output.index.counts.songs)
        assertEquals(1, output.index.counts.albums)
        assertEquals(1, output.index.counts.artists)

        val jsonText = targetFile.readText(Charsets.UTF_8)
        assertTrue(jsonText.contains("Instant Crush"))
        assertFalse(jsonText.contains("content://"))
        assertFalse(jsonText.contains("/storage/"))
        assertFalse(jsonText.contains("/sdcard/"))
        assertFalse(jsonText.contains(".flac"))
        assertFalse(jsonText.contains(".dsf"))
        assertFalse(jsonText.contains("PrivateMusic"))
        assertFalse(jsonText.contains("folderPath"))
        assertFalse(jsonText.contains("fileName"))

        targetFile.parentFile?.deleteRecursively()
    }

    @Test
    fun `pricing config and usage stats compute cached vs uncached cost and roll over on new day or month`() {
        val pricing = AiPricingConfig.defaultFor(AiProviderType.DEEPSEEK)
        val cost = pricing.estimateCostUsd(
            uncachedInputTokens = 1_000_000L,
            cachedInputTokens = 2_000_000L,
            outputTokens = 500_000L
        )
        // 0.28 + 2 * 0.028 + 0.5 * 0.42 = 0.28 + 0.056 + 0.21 = 0.546
        assertEquals(0.546, cost, 0.0001)

        val day1Ms = 1_735_689_600_000L // 2025-01-01 00:00:00 UTC
        val day2Ms = day1Ms + 24L * 60L * 60L * 1000L // +1 day (same month)
        val nextMonthMs = day1Ms + 32L * 24L * 60L * 60L * 1000L // February (next month)

        val afterFirstCall = AiUsageStats().recordCall(
            nowMs = day1Ms,
            uncachedInputTokens = 1000,
            cachedInputTokens = 2000,
            outputTokens = 300,
            pricing = pricing
        )
        assertEquals(1, afterFirstCall.dailyMessages)
        assertEquals(1, afterFirstCall.monthlyMessages)
        assertEquals(1, afterFirstCall.totalMessagesAllTime)

        val nextDayNormalized = afterFirstCall.normalizedForNow(day2Ms)
        assertEquals(0, nextDayNormalized.dailyMessages)
        assertEquals(1, nextDayNormalized.monthlyMessages)
        assertTrue(nextDayNormalized.monthlyEstimatedUsd > 0.0)

        val nextMonthNormalized = afterFirstCall.normalizedForNow(nextMonthMs)
        assertEquals(0, nextMonthNormalized.dailyMessages)
        assertEquals(0, nextMonthNormalized.monthlyMessages)
        assertEquals(0L, nextMonthNormalized.monthlyUncachedInputTokens)
        assertEquals(0.0, nextMonthNormalized.monthlyEstimatedUsd, 0.0)
        assertEquals(1, nextMonthNormalized.totalMessagesAllTime)
    }

    @Test
    fun `credential store encrypts masks and clears key and terminal engine never leaks inline key`() = runBlocking {
        val koin = startTestKoin()
        val credentialStore = koin.get<AiCredentialStore>()
        val terminalEngine = koin.get<TerminalEngine>()

        credentialStore.clearApiKey()
        assertFalse(credentialStore.hasApiKey())
        assertEquals("Sin clave guardada", credentialStore.status.value.maskedLabel)

        assertTrue(credentialStore.saveApiKey("sk-test-initial-9876"))
        assertTrue(credentialStore.hasApiKey())
        assertEquals("9876", credentialStore.getKeyLast4())
        assertEquals("••••9876", credentialStore.status.value.maskedLabel)
        assertEquals("sk-test-initial-9876", credentialStore.getApiKeyForProviderHost("api.deepseek.com"))
        assertNull(credentialStore.getApiKeyForProviderHost(""))

        // Ejecutar comando inline en terminal con un secreto real -> debe rechazarse y jamás registrarse
        val secretKey = "sk-secret12345"
        val cmdResult = terminalEngine.executeCommand("ai key set $secretKey")
        assertTrue(cmdResult.isError)

        // La clave previa NO se sobrescribe con un comando inline rechazado
        assertTrue(credentialStore.hasApiKey())
        assertEquals("9876", credentialStore.getKeyLast4())

        val allTerminalLines = terminalEngine.lines.value.joinToString("\n") { it.text }
        val allHistory = terminalEngine.history.value.joinToString("\n")
        assertFalse("Secret leaked into terminal output lines!", allTerminalLines.contains(secretKey))
        assertFalse("Secret leaked into terminal history!", allHistory.contains(secretKey))
        assertTrue(allTerminalLines.contains("[PROTEGIDO: clave omitida]"))
        assertTrue(allHistory.contains("[PROTEGIDO: clave omitida]"))

        credentialStore.clearApiKey()
        assertFalse(credentialStore.hasApiKey())
    }
}
