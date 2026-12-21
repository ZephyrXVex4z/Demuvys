package com.example

import com.example.text.TextEncodingFixer
import com.example.text.TextFallbackEncoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TextEncodingFixerTest {

    @Before
    fun resetFallback() {
        TextEncodingFixer.activeFallbackEncoding = TextFallbackEncoding.AUTO
    }

    @Test
    fun `repairMojibake fixes common Spanish mojibake and double encoding`() {
        assertEquals("Canción", TextEncodingFixer.repairMojibake("CanciÃ³n"))
        assertEquals("Niño", TextEncodingFixer.repairMojibake("NiÃ±o"))
        assertEquals("¿Qué pasa?", TextEncodingFixer.repairMojibake("Â¿QuÃ© pasa?"))
        assertEquals("é", TextEncodingFixer.repairMojibake("ÃƒÂ©"))
        assertEquals("’", TextEncodingFixer.repairMojibake("â€™"))
    }

    @Test
    fun `repairMojibake does not alter legitimate accented text or isolated A tilde`() {
        assertEquals("Ângela", TextEncodingFixer.repairMojibake("Ângela"))
        assertEquals("São Paulo", TextEncodingFixer.repairMojibake("São Paulo"))
        assertEquals("Ñandú", TextEncodingFixer.repairMojibake("Ñandú"))
        assertEquals("Ã", TextEncodingFixer.repairMojibake("Ã"))
    }

    @Test
    fun `decodeTagBytes handles Windows-1252 bytes 0xE9 and 0x92 and undefined C1 bytes`() {
        val bytes = byteArrayOf(0xE9.toByte(), 0x20, 0x92.toByte(), 0x20, 0x81.toByte())
        val decoded = TextEncodingFixer.decodeTagBytes(bytes, declaredEncoding = 0)
        assertEquals("é ’ \u0081", decoded)
    }

    @Test
    fun `decodeTagBytes treats ID3 encoding 0 containing valid non-ASCII UTF-8 as UTF-8`() {
        val utf8Bytes = "Canción del Niño".toByteArray(Charsets.UTF_8)
        val decoded = TextEncodingFixer.decodeTagBytes(utf8Bytes, declaredEncoding = 0)
        assertEquals("Canción del Niño", decoded)
    }

    @Test
    fun `decodeTagBytes handles UTF-16 LE BOM, BE BOM, and without BOM`() {
        val sample = "Música Española"

        val leBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(sample, TextEncodingFixer.decodeTagBytes(leBom, declaredEncoding = 1))

        val beBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charsets.UTF_16BE)
        assertEquals(sample, TextEncodingFixer.decodeTagBytes(beBom, declaredEncoding = 1))

        val leNoBom = sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(sample, TextEncodingFixer.decodeTagBytes(leNoBom, declaredEncoding = 1))

        val beNoBom = sample.toByteArray(Charsets.UTF_16BE)
        assertEquals(sample, TextEncodingFixer.decodeTagBytes(beNoBom, declaredEncoding = 1))
    }

    @Test
    fun `decodeTagBytes supports ID3v2_4 multi-value null separator and encoding 3 fallback`() {
        val multi = "Rock\u0000Pop\u0000Jazz\u0000".toByteArray(Charsets.UTF_8)
        assertEquals("Rock, Pop, Jazz", TextEncodingFixer.decodeTagBytes(multi, declaredEncoding = 3))

        val badUtf8 = byteArrayOf('C'.code.toByte(), 'a'.code.toByte(), 'f'.code.toByte(), 0xE9.toByte())
        assertEquals("Café", TextEncodingFixer.decodeTagBytes(badUtf8, declaredEncoding = 3))
    }

    @Test
    fun `decodeTextFileBytes reads Windows-1252, UTF-8 with BOM, and UTF-16 LE lyrics`() {
        val lyric = "[00:01.00]Corazón de melón\n[00:05.00]Niño feliz"

        // Windows-1252
        val cp1252Bytes = byteArrayOf(
            '['.code.toByte(), '0'.code.toByte(), '0'.code.toByte(), ':'.code.toByte(), '0'.code.toByte(), '1'.code.toByte(), '.'.code.toByte(), '0'.code.toByte(), '0'.code.toByte(), ']'.code.toByte(),
            'C'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'a'.code.toByte(), 'z'.code.toByte(), 0xF3.toByte(), 'n'.code.toByte(),
            '\r'.code.toByte(), '\n'.code.toByte(),
            'N'.code.toByte(), 'i'.code.toByte(), 0xF1.toByte(), 'o'.code.toByte()
        )
        assertEquals("[00:01.00]Corazón\nNiño", TextEncodingFixer.decodeTextFileBytes(cp1252Bytes))

        // UTF-8 with BOM
        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + lyric.toByteArray(Charsets.UTF_8)
        assertEquals(lyric, TextEncodingFixer.decodeTextFileBytes(utf8BomBytes))

        // UTF-16 LE with BOM
        val utf16LeBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + lyric.toByteArray(Charsets.UTF_16LE)
        assertEquals(lyric, TextEncodingFixer.decodeTextFileBytes(utf16LeBytes))
    }

    @Test
    fun `analyzeFieldIssue marks U+FFFD text as unrecoverable`() {
        val issue = TextEncodingFixer.analyzeFieldIssue("title", "Título", "Canci\uFFFDn")
        assertNotNull(issue)
        assertFalse(issue!!.isRecoverable)
        assertTrue(issue.reason.contains("FFFD"))
    }

    @Test
    fun `spanish collator orders N before Ñ and normalizes accents for search`() {
        val list = listOf("Ñandú", "Nube", "Árbol", "Avión", "Obra", "Ópera")
        val sorted = list.sortedWith(TextEncodingFixer.spanishCollator())
        assertEquals(listOf("Árbol", "Avión", "Nube", "Ñandú", "Obra", "Ópera"), sorted)
        assertEquals("cancion nino", TextEncodingFixer.normalizeForSearch("Canción Niño"))
    }
}
