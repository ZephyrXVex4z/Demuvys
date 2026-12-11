// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiActionExecutionResult
import com.example.ai.AiActionExecutor
import com.example.ai.AiAssistantRepository
import com.example.ai.AiCatalogBuilder
import com.example.ai.AiListeningStatsContext
import com.example.ai.AiLocalRetrieval
import com.example.ai.AiPromptContextBuilder
import com.example.ai.AiResponseParser
import com.example.ai.FuzzyMatchResult
import com.example.ai.LibraryFuzzyMatcher
import com.example.audio.PlaybackController
import com.example.data.db.SongDao
import com.example.data.db.SongEntity
import com.example.data.remote.AiAssistantClient
import com.example.data.repository.LibraryRepository
import com.example.data.security.AiCredentialStore
import com.example.di.appModule
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.model.AiAction
import com.example.model.AiAssistantSettings
import com.example.model.AiCatalogAlbum
import com.example.model.AiCatalogArtist
import com.example.model.AiCatalogCounts
import com.example.model.AiCatalogDetailMode
import com.example.model.AiCatalogGenre
import com.example.model.AiCatalogIndex
import com.example.model.AiCatalogSong
import com.example.model.AiChatHistoryCodec
import com.example.model.AiChatMessage
import com.example.model.AiChatRole
import com.example.model.AiPendingPlaylistConfirmation
import com.example.model.AiPricingConfig
import com.example.model.AiProviderType
import com.example.model.AiUsageStats
import com.example.model.RatingLookup
import com.example.model.Song
import com.example.model.TopArtistStat
import com.example.terminal.TerminalEngine
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CompletableFuture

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
            modules(
                appModule,
                module {
                    single {
                        PlaybackController(
                            context = androidContext(),
                            equalizerProcessor = get(),
                            settingsRepository = get(),
                            libraryRepository = get(),
                            dspCoordinator = get(),
                            audioDeviceMonitor = get(),
                            logManager = get(),
                            lastFmRepository = get(),
                            castManager = get(),
                            hearingProtectionManager = get(),
                            autoConnectToService = false
                        )
                    }
                }
            )
        }.koin
    }

    private fun <T> runOnIoPumpingMainLooper(block: suspend () -> T): T {
        val future = CompletableFuture.supplyAsync {
            runBlocking(Dispatchers.IO) { block() }
        }
        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())
        val deadlineMs = System.currentTimeMillis() + 15_000L
        while (!future.isDone) {
            mainShadow.idle()
            if (System.currentTimeMillis() > deadlineMs) {
                future.cancel(true)
                throw AssertionError("Timed out pumping main looper for IO->Main coroutine")
            }
            Thread.sleep(10)
        }
        return future.get()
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

    @Test
    fun `deepseek disables thinking by default uses deepseek-flash and 1000 max tokens and ignores reasoning content`() {
        assertEquals("deepseek-flash", AiProviderType.DEEPSEEK.defaultModel)
        assertEquals(1000, AiAssistantSettings().maxResponseTokens)

        val body = AiAssistantClient.buildOpenAiRequestBody(
            model = AiProviderType.DEEPSEEK.defaultModel,
            systemPrompt = "sys",
            turns = emptyList(),
            userPrompt = "hola",
            temperature = 0.3,
            maxTokens = 1000,
            extraRequestJson = "",
            disableThinking = true
        )
        assertEquals("deepseek-flash", body.getString("model"))
        assertEquals(1000, body.getInt("max_tokens"))
        assertEquals("disabled", body.getJSONObject("thinking").getString("type"))
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))

        val geminiBody = AiAssistantClient.buildGeminiRequestBody(
            systemPrompt = "sys",
            turns = emptyList(),
            userPrompt = "hola",
            temperature = 0.3,
            maxTokens = 1000,
            extraRequestJson = "",
            disableThinking = true
        )
        assertEquals(
            0,
            geminiBody.getJSONObject("generationConfig")
                .getJSONObject("thinkingConfig")
                .getInt("thinkingBudget")
        )

        val deepSeekCutResponse = """
            {
              "choices": [{
                "finish_reason": "length",
                "message": {
                  "role": "assistant",
                  "reasoning_content": "pensamiento interno oculto",
                  "content": null
                }
              }],
              "usage": {"prompt_tokens": 500, "completion_tokens": 700}
            }
        """.trimIndent()
        val parsedNullContent = AiAssistantClient.parseProviderResponse(AiProviderType.DEEPSEEK, deepSeekCutResponse)
        assertNotNull(parsedNullContent)
        assertEquals("", parsedNullContent!!.rawText)
        assertEquals("length", parsedNullContent.finishReason)
        assertEquals(700, parsedNullContent.outputTokens)
    }

    @Test
    fun `response parser recovers truncated mensaje without showing raw json and handles empty or broken json`() {
        val validJson = AiResponseParser.parse(
            """{"mensaje":"Poniendo TURR4ZO ahora.","accion":{"tipo":"play_song","titulo":"TURR4ZO","artista":"Trueno"}}"""
        )
        assertTrue(validJson.wasValidJson)
        assertFalse(validJson.parseError)
        assertTrue(validJson.accion is AiAction.PlaySong)

        val fenced = AiResponseParser.parse(
            "```json\n{\"mensaje\":\"Listo.\",\"accion\":{\"tipo\":\"pause\"}}\n```"
        )
        assertTrue(fenced.wasValidJson)
        assertEquals(AiAction.Pause, fenced.accion)

        // JSON cortado a mitad de string -> recupera "mensaje" y descarta el resto sin mostrar JSON crudo
        val truncatedMidString = """{"mensaje":"Poniendo PUMAS de Trueno ahora mis"""
        val recovered = AiResponseParser.parse(truncatedMidString)
        assertFalse(recovered.wasValidJson)
        assertTrue(recovered.recoveredFromTruncation)
        assertNull(recovered.accion)
        assertEquals("Poniendo PUMAS de Trueno ahora mis", recovered.mensaje)
        assertFalse(recovered.mensaje.contains("{"))

        // JSON roto antes de existir "mensaje" -> error explícito, jamás texto bruto JSON
        val brokenJson = """{"accion":{"tipo":"play_song","titulo":"TURR4ZO"""
        val broken = AiResponseParser.parse(brokenJson)
        assertTrue(broken.parseError)
        assertNull(broken.accion)
        assertFalse(broken.mensaje.contains("{"))
        assertFalse(broken.mensaje.contains("\"accion\""))

        // Respuesta vacía -> error explícito
        val empty = AiResponseParser.parse("   ")
        assertTrue(empty.parseError)
        assertNull(empty.accion)

        // JSON balanceado sin "mensaje" ni acciones -> jamás devuelve JSON crudo
        val emptyObject = AiResponseParser.parse("{}")
        assertTrue(emptyObject.wasValidJson)
        assertFalse(emptyObject.mensaje.contains("{"))
    }

    @Test
    fun `local retrieval finds PUMAS TURR4ZO and BIEN O MAL in variable block while keeping system prefix stable and executing on main thread`() {
        val koin = startTestKoin()
        val songDao = koin.get<SongDao>()
        val libraryRepository = koin.get<LibraryRepository>()
        val playbackController = koin.get<PlaybackController>()

        val truenoSongs = listOf(
            testSong(201L, "PUMAS", "Trueno", "BIEN O MAL", year = 2022, genre = "Hip-Hop", playCount = 30),
            testSong(202L, "TURR4ZO", "Trueno", "ATREV1DO", year = 2020, genre = "Hip-Hop", playCount = 25),
            testSong(203L, "TIERRA ZANTA", "Trueno", "BIEN O MAL", year = 2022, genre = "Hip-Hop", playCount = 18)
        )
        val typedCatalog = runBlocking {
            songDao.insertSongsIgnore(truenoSongs.map { SongEntity.fromDomain(it) })
            AiCatalogBuilder(songDao).buildIndexInMemory(truenoSongs)
        }
        val typedPumas = runBlocking {
            AiLocalRetrieval.findLocalMatches(
                userMessage = "reproduce PUMAS de Trueno",
                catalog = typedCatalog,
                libraryRepository = libraryRepository
            )
        }
        val typedTurrazo = runBlocking {
            AiLocalRetrieval.findLocalMatches(
                userMessage = "reproduce TURR4ZO",
                catalog = typedCatalog,
                libraryRepository = libraryRepository
            )
        }
        val typedAlbum = runBlocking {
            AiLocalRetrieval.findLocalMatches(
                userMessage = "reproduce el álbum BIEN O MAL de Trueno",
                catalog = typedCatalog,
                libraryRepository = libraryRepository
            )
        }

        assertTrue(typedPumas.any { it.songId == 201L && it.title == "PUMAS" })
        assertTrue(typedTurrazo.any { it.songId == 202L && it.title == "TURR4ZO" })
        assertTrue(typedAlbum.any { it.album == "BIEN O MAL" })

        val settings = AiAssistantSettings(enabled = true, networkEnabled = true, consentAccepted = true)
        val payload1 = AiPromptContextBuilder.buildPayload(
            catalog = typedCatalog,
            settings = settings,
            userMessage = "reproduce PUMAS de Trueno",
            history = emptyList(),
            localMatches = typedPumas
        )
        val payload2 = AiPromptContextBuilder.buildPayload(
            catalog = typedCatalog,
            settings = settings,
            userMessage = "reproduce TURR4ZO",
            history = emptyList(),
            localMatches = typedTurrazo
        )

        // Prefijo estático idéntico entre turnos distintos; coincidencias solo en bloque variable
        assertEquals(payload1.systemPrompt, payload2.systemPrompt)
        assertFalse(payload1.systemPrompt.contains("Coincidencias locales (id|"))
        assertFalse(payload1.systemPrompt.contains("201|PUMAS"))
        assertTrue(payload1.systemPrompt.contains("máximo 2 frases"))
        assertTrue(payload1.systemPrompt.contains("NUNCA pidas IDs al usuario"))
        assertTrue(payload1.turns.last().content.contains("<COINCIDENCIAS_LOCALES>"))
        assertTrue(payload1.turns.last().content.contains("201|PUMAS|Trueno|BIEN O MAL"))

        // Ejecución desde Dispatchers.IO sin excepción de hilo equivocado de MediaController
        val executor = AiActionExecutor(libraryRepository, playbackController)
        val resSong = runOnIoPumpingMainLooper {
            executor.execute(
                AiAction.PlaySong(songId = null, title = "TURR4ZO", artist = ""),
                typedCatalog
            )
        }
        assertTrue(resSong is AiActionExecutionResult.Executed)
        assertTrue((resSong as AiActionExecutionResult.Executed).receipt.summary.contains("TURR4ZO"))

        val resAlbum = runOnIoPumpingMainLooper {
            executor.execute(
                AiAction.PlayAlbum(albumId = null, album = "BIEN O MAL", artist = "Trueno"),
                typedCatalog
            )
        }
        assertTrue(resAlbum is AiActionExecutionResult.Executed)
        assertTrue((resAlbum as AiActionExecutionResult.Executed).receipt.summary.contains("BIEN O MAL"))
    }

    @Test
    fun `pending playlist persists in history supports llama la playlist X rename and ai log works without secrets`() = runBlocking {
        val koin = startTestKoin()
        val terminalEngine = koin.get<TerminalEngine>()
        val aiRepo = koin.get<AiAssistantRepository>()

        assertEquals("Gym", AiAssistantRepository.extractPendingPlaylistRenameTarget("llama la playlist Gym"))
        assertEquals("Noche Chill", AiAssistantRepository.extractPendingPlaylistRenameTarget("Ponle de nombre \"Noche Chill\""))

        val msgWithPending = AiChatMessage(
            id = "m_pending",
            role = AiChatRole.ASSISTANT,
            text = "He preparado esta playlist.",
            pendingPlaylist = AiPendingPlaylistConfirmation(
                playlistName = "Playlist Asistente",
                songIds = listOf(201L, 202L),
                previewLabels = listOf("PUMAS — Trueno", "TURR4ZO — Trueno")
            ),
            proposedActionSummary = "Acción propuesta pendiente: crear playlist \"Playlist Asistente\" (2 canciones)."
        )
        val encoded = AiChatHistoryCodec.encode(listOf(msgWithPending))
        val decoded = AiChatHistoryCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertNotNull(decoded.first().pendingPlaylist)
        assertEquals("Playlist Asistente", decoded.first().pendingPlaylist?.playlistName)
        assertEquals(listOf(201L, 202L), decoded.first().pendingPlaylist?.songIds)

        val capabilityManager = koin.get<CapabilityManager>()
        capabilityManager.completeInitialSelection(ExperienceMode.ADVANCED)

        val logRes = terminalEngine.executeCommand("ai log")
        assertFalse("ai log failed: ${logRes.message}", logRes.isError)
        assertNotNull(aiRepo.getDiagnosticLogs())
    }
}
