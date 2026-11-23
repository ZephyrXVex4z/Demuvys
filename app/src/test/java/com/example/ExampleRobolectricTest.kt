package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.DefaultLyricsPresets
import com.example.model.LyricsAlignment
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsPreset
import com.example.model.LyricsPresetCodec
import com.example.model.LyricsSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Zephyr", appName)
    }

    @Test
    fun `lyricsPresetCodec round-trips presets and per-song offsets`() {
        val custom = listOf(
            LyricsPreset(
                name = "Concierto",
                isBuiltIn = false,
                settings = LyricsSettings(
                    presetName = "Concierto",
                    fontSizeSp = 28f,
                    alignment = LyricsAlignment.RIGHT,
                    inactiveBlurDp = 5f,
                    backgroundMode = LyricsBackgroundMode.AMOLED_BLACK,
                    autoScroll = false
                )
            )
        )
        val decodedPresets = LyricsPresetCodec.decodePresets(LyricsPresetCodec.encodePresets(custom))
        assertEquals(1, decodedPresets.size)
        assertEquals("Concierto", decodedPresets[0].name)
        assertEquals(28f, decodedPresets[0].settings.fontSizeSp, 0.01f)
        assertEquals(LyricsAlignment.RIGHT, decodedPresets[0].settings.alignment)
        assertEquals(5f, decodedPresets[0].settings.inactiveBlurDp, 0.01f)
        assertEquals(LyricsBackgroundMode.AMOLED_BLACK, decodedPresets[0].settings.backgroundMode)
        assertFalse(decodedPresets[0].settings.autoScroll)

        val offsets = mapOf("content://song/1" to 300L, "content://song/2" to -250L)
        val decodedOffsets = LyricsPresetCodec.decodeOffsets(LyricsPresetCodec.encodeOffsets(offsets))
        assertEquals(offsets, decodedOffsets)
        assertTrue(DefaultLyricsPresets.builtInPresets.any { it.name == "Karaoke" })
    }
}
