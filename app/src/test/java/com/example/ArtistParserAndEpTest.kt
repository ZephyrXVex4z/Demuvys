package com.example

import com.example.model.ArtistParser
import com.example.model.ArtistSettings
import com.example.model.EpAutoDetectMode
import com.example.model.ReleaseType
import com.example.model.ReleaseTypeDetector
import com.example.model.ReleaseTypeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistParserAndEpTest {

    private val defaultSettings = ArtistSettings()

    @Test
    fun parseRepeatedFlacValues_keepsAllArtists() {
        val credits = ArtistParser.parse(listOf("Daft Punk", "Pharrell Williams", "Nile Rodgers"), defaultSettings)
        assertEquals(listOf("Daft Punk", "Pharrell Williams", "Nile Rodgers"), credits.artists)
        assertEquals("Daft Punk", credits.primary)
        assertEquals("Daft Punk, Pharrell Williams, Nile Rodgers", credits.display)
    }

    @Test
    fun parseId3v24NullSeparated_stripsNullAndSplits() {
        val credits = ArtistParser.parse(listOf("Rosalía\u0000The Weeknd"), defaultSettings)
        assertEquals(listOf("Rosalía", "The Weeknd"), credits.artists)
        assertFalse(credits.display.contains('\u0000'))
    }

    @Test
    fun parseId3v23Semicolon_splitsByDefault() {
        val credits = ArtistParser.parse(listOf("A; B; C"), defaultSettings)
        assertEquals(listOf("A", "B", "C"), credits.artists)
    }

    @Test
    fun parseFeaturingAndCon_splitsWithCorrectRoles() {
        val credits = ArtistParser.parse(listOf("A feat. B"), defaultSettings)
        assertEquals(listOf("A", "B"), credits.artists)

        val roles = ArtistParser.parseWithRoles(listOf("A ft. B (con C)"), defaultSettings)
        assertEquals(listOf("A", "B", "C"), roles.map { it.first })
        assertEquals("PRIMARY", roles[0].second)
        assertEquals("FEATURED", roles[1].second)
        assertEquals("FEATURED", roles[2].second)
    }

    @Test
    fun parseExceptions_neverSplitsProtectedNames() {
        val slashSettings = defaultSettings.copy(splitSlash = true)
        val acdc = ArtistParser.parse(listOf("AC/DC"), slashSettings)
        assertEquals(listOf("AC/DC"), acdc.artists)

        val ampSettings = defaultSettings.copy(splitAmpersand = true)
        val simon = ArtistParser.parse(listOf("Simon & Garfunkel"), ampSettings)
        assertEquals(listOf("Simon & Garfunkel"), simon.artists)

        val commaSettings = defaultSettings.copy(splitComma = true)
        val tyler = ArtistParser.parse(listOf("Tyler, The Creator"), commaSettings)
        assertEquals(listOf("Tyler, The Creator"), tyler.artists)
    }

    @Test
    fun parseEmptyText_returnsEmptyCredits() {
        val credits = ArtistParser.parse(listOf("   ", "\u0000"), defaultSettings)
        assertTrue(credits.artists.isEmpty())
        assertEquals("", credits.display)
    }

    @Test
    fun displayArtistFallback_prefersAlbumArtistThenArtistThenFilenameThenUnknown() {
        assertEquals(
            "Album Artist",
            ArtistParser.resolveDisplayArtist(
                albumArtist = "Album Artist",
                artistDisplay = null,
                artist = "Track Artist",
                preferAlbumArtist = true
            )
        )
        assertEquals(
            "Track Artist",
            ArtistParser.resolveDisplayArtist(
                albumArtist = "",
                artistDisplay = null,
                artist = "Track Artist",
                preferAlbumArtist = true
            )
        )
        assertEquals(
            "Soda Stereo",
            ArtistParser.resolveDisplayArtist(
                albumArtist = "",
                artistDisplay = null,
                artist = "",
                fileName = "Soda Stereo - Persiana Americana.flac",
                folderPath = "/Music/Rock"
            )
        )
        assertEquals(
            "Artista desconocido",
            ArtistParser.resolveDisplayArtist(
                albumArtist = "",
                artistDisplay = null,
                artist = "<unknown>",
                fileName = "track01.mp3",
                folderPath = "/Music"
            )
        )
    }

    @Test
    fun albumDisplayArtist_returnsVariosArtistasWhenMoreThanThreeDistinctArtists() {
        val result = ArtistParser.resolveAlbumDisplayArtist(
            albumArtist = "",
            distinctSongArtists = listOf("Artista 1", "Artista 2", "Artista 3", "Artista 4"),
            fallbackSongArtist = "Artista 1",
            fileName = "01.mp3",
            folderPath = "/Music/Compilado"
        )
        assertEquals("Varios artistas", result)
    }

    @Test
    fun epDetection_tagAndSuffix() {
        val fromTag = ReleaseTypeDetector.detectAutoType(
            albumName = "Sessions",
            releaseTypeTags = listOf("ep"),
            mode = EpAutoDetectMode.TAG_OR_NAME
        )
        assertEquals(ReleaseType.EP to ReleaseTypeSource.TAG, fromTag)

        val fromSuffix = ReleaseTypeDetector.detectAutoType(
            albumName = "Midnight - EP",
            releaseTypeTags = emptyList(),
            mode = EpAutoDetectMode.TAG_OR_NAME
        )
        assertEquals(ReleaseType.EP to ReleaseTypeSource.AUTO, fromSuffix)
        assertEquals("Midnight", ReleaseTypeDetector.stripEpSuffix("Midnight - EP"))
        assertEquals("Midnight", ReleaseTypeDetector.stripEpSuffix("Midnight (EP)"))
        assertEquals("Midnight", ReleaseTypeDetector.stripEpSuffix("Midnight [EP]"))

        val disabled = ReleaseTypeDetector.detectAutoType(
            albumName = "Midnight - EP",
            releaseTypeTags = listOf("ep"),
            mode = EpAutoDetectMode.NEVER
        )
        assertNull(disabled)
    }

    @Test
    fun epDetection_durationIsSuggestionOnlyAndManualWins() {
        val fiveTracks22MinMs = 22L * 60_000L
        assertTrue(ReleaseTypeDetector.isDurationSuggestion(5, fiveTracks22MinMs, EpAutoDetectMode.DURATION))
        assertFalse(ReleaseTypeDetector.isDurationSuggestion(5, fiveTracks22MinMs, EpAutoDetectMode.TAG_OR_NAME))

        val twelveTracks50MinMs = 50L * 60_000L
        assertFalse(ReleaseTypeDetector.isDurationSuggestion(12, twelveTracks50MinMs, EpAutoDetectMode.DURATION))

        assertFalse(ReleaseTypeDetector.shouldOverwriteExisting(ReleaseTypeSource.MANUAL, ReleaseTypeSource.TAG))
        assertFalse(ReleaseTypeDetector.shouldOverwriteExisting(ReleaseTypeSource.MANUAL, ReleaseTypeSource.AUTO))
        assertTrue(ReleaseTypeDetector.shouldOverwriteExisting(ReleaseTypeSource.AUTO, ReleaseTypeSource.TAG))
        assertTrue(ReleaseTypeDetector.shouldOverwriteExisting(null, ReleaseTypeSource.AUTO))
    }
}
