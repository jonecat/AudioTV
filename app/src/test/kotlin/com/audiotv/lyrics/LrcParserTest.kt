package com.audiotv.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun parsesSyncedLrcWithMultiTimestampsAndOffset() {
        val sample = """
            [ar:Test Artist]
            [ti:Test Song]
            [offset:500]
            [00:10.00]First line
            [00:20.50][01:00.00]Repeated chorus
            [00:35.250]<00:35.25>Enhanced <00:36.00>lyrics line
        """.trimIndent()

        val parsed = LrcParser.parse(sample)
        assertTrue(parsed.isSynced)
        assertEquals(4, parsed.lines.size)

        assertEquals(9_500L, parsed.lines[0].timestampMs)
        assertEquals("First line", parsed.lines[0].text)

        assertEquals(20_000L, parsed.lines[1].timestampMs)
        assertEquals("Repeated chorus", parsed.lines[1].text)

        assertEquals(34_750L, parsed.lines[2].timestampMs)
        assertEquals("Enhanced lyrics line", parsed.lines[2].text)

        assertEquals(59_500L, parsed.lines[3].timestampMs)
        assertEquals("Repeated chorus", parsed.lines[3].text)

        assertEquals(-1, parsed.findActiveLineIndex(5_000L))
        assertEquals(0, parsed.findActiveLineIndex(9_500L))
        assertEquals(0, parsed.findActiveLineIndex(19_999L))
        assertEquals(1, parsed.findActiveLineIndex(20_000L))
        assertEquals(3, parsed.findActiveLineIndex(120_000L))
    }

    @Test
    fun fallsBackToUnsyncedPlainLyrics() {
        val sample = """
            Line one without timestamps
            Line two without timestamps
        """.trimIndent()

        val parsed = LrcParser.parse(sample)
        assertFalse(parsed.isSynced)
        assertEquals(2, parsed.lines.size)
        assertEquals("Line one without timestamps", parsed.lines[0].text)
    }

    @Test
    fun decodesUtf8BomBytes() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val body = "[00:05.00]Hello TV".toByteArray(Charsets.UTF_8)
        val parsed = LrcParser.parseBytes(bom + body)
        assertTrue(parsed.isSynced)
        assertEquals(1, parsed.lines.size)
        assertEquals("Hello TV", parsed.lines[0].text)
    }
}
