package it.michde.preezer.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    @Test
    fun parsesStandardAndEnhancedLrcWithWords() {
        val lrc = """
            [00:10.50] Neon horizon in the night
            [00:14.00] <00:14.00>Shining <00:15.20>through <00:16.10>the <00:16.60>stars
        """.trimIndent()
        val parsed = LyricsParser.parseLrc(lrc)
        assertNotNull(parsed)
        assertTrue(parsed!!.synced)
        assertEquals(2, parsed.lines.size)
        assertEquals(10_500L, parsed.lines[0].startMs)
        assertEquals(5, parsed.lines[0].words.size)
        assertEquals("Shining through the stars", parsed.lines[1].text)
        assertEquals(4, parsed.lines[1].words.size)
        assertEquals(15_200L, parsed.lines[1].words[1].startMs)
        assertEquals(0, LyricsParser.activeLineIndex(parsed.lines, 12_000L))
        assertEquals(1, LyricsParser.activeLineIndex(parsed.lines, 14_000L))
    }

    @Test
    fun parsesDeezerSyncJson() {
        val raw = """
            {
              "LYRICS_SYNC_JSON": [
                {"line": ""},
                {"milliseconds": "5200", "duration": "2800", "line": "First futuristic line"},
                {"milliseconds": "8500", "duration": "3000", "line": "Second glowing line"}
              ]
            }
        """.trimIndent()
        val parsed = LyricsParser.parseDeezer(Json.parseToJsonElement(raw))
        assertNotNull(parsed)
        assertTrue(parsed!!.synced)
        assertEquals(2, parsed.lines.size)
        assertEquals(5_200L, parsed.lines[0].startMs)
        assertEquals(8_000L, parsed.lines[0].endMs)
        assertEquals(3, parsed.lines[0].words.size)
    }
}
