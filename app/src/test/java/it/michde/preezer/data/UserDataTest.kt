package it.michde.preezer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDataTest {

    @Test
    fun roundTripKeepsFavoritesRecentAndLists() {
        val backup = PreezerBackup(
            exportedAt = 1_700_000_000_000L,
            favorites = listOf(3135556L, 42L),
            recent = listOf(3135556L, 99L),
            importedLists = listOf(
                ImportedList(
                    id = "yt-123",
                    title = "Mix estate",
                    source = "youtube",
                    songs = listOf(
                        ImportedSong("Titolo", "Artista", 3135556L, "src1"),
                        ImportedSong("Solo testo", "Artista"),
                    ),
                ),
            ),
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(backup))
        assertEquals(backup.copy(), decoded)
    }

    @Test
    fun decodeNormalizesInvalidIdsAndDuplicates() {
        val text = """
            {
              "schema": 1,
              "favorites": [5, 5, -1, 0, 7],
              "recent": [9, 9, -3],
              "importedLists": [
                {"id": "a", "title": "Prima", "source": "shazam"},
                {"id": "a", "title": "Duplicata", "source": "shazam"},
                {"id": "", "title": "Senza id", "source": "shazam"}
              ]
            }
        """.trimIndent()
        val decoded = BackupCodec.decode(text)
        assertEquals(listOf(5L, 7L), decoded.favorites)
        assertEquals(listOf(9L), decoded.recent)
        assertEquals(1, decoded.importedLists.size)
        assertEquals("Prima", decoded.importedLists.first().title)
    }

    @Test
    fun defaultSchemaForMinimalJson() {
        val decoded = BackupCodec.decode("{}")
        assertEquals(PreezerBackup.SCHEMA, decoded.schema)
        assertTrue(decoded.favorites.isEmpty())
        assertTrue(decoded.importedLists.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsFutureSchema() {
        BackupCodec.decode("""{"schema":99}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroSchema() {
        BackupCodec.decode("""{"schema":0}""")
    }

    @Test
    fun fileNameContainsDateAndJsonExtension() {
        val name = BackupCodec.fileName(1_700_000_000_000L)
        assertTrue(name.matches(Regex("""preezer-backup-\d{4}-\d{2}-\d{2}\.json""")))
    }

    @Test
    fun invalidJsonFails() {
        val failed = runCatching { BackupCodec.decode("non-json") }.isFailure
        assertTrue(failed)
    }

    @Test
    fun encodeOmitsNothingDangerous() {
        val text = BackupCodec.encode(PreezerBackup(favorites = listOf(1L)))
        assertFalse(text.contains("arl", ignoreCase = true))
    }
}
