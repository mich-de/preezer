package it.michde.preezer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportParseTest {
    @Test fun youtubePlaylistId() {
        assertEquals("PLabc-123", ImportParse.youtubePlaylistId("https://music.youtube.com/playlist?list=PLabc-123&x=1"))
        assertNull(ImportParse.youtubePlaylistId("https://music.youtube.com/watch?v=abc"))
    }

    @Test fun textLines() {
        val songs = ImportParse.textLines("Cantante - Titolo (Official Video)\nAltro; Secondo\nhttps://shazam.com/song/1/x\n")
        assertEquals(2, songs.size)
        assertEquals("Titolo", songs[0].title)
        assertEquals("Altro", songs[1].artist)
    }

    @Test fun ogTitleShazam() {
        val s = ImportParse.parseOgTitle(
            """<meta property="og:title" content="Volare - Domenico Modugno">""",
        )
        assertEquals("Volare", s?.title)
        assertEquals("Domenico Modugno", s?.artist)
        val s2 = ImportParse.parseOgTitle(
            """<meta content="Song by Artist on Shazam" property="og:title">""",
        )
        assertEquals("Artist", s2?.artist)
    }

    @Test fun innertubeSongs() {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"a":{"musicResponsiveListItemRenderer":{"flexColumns":[
              {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Titolo"}]}}},
              {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artista • Album • 2020"}]}}}
            ],"playlistItemData":{"videoId":"v1"}}}}""",
        )
        val songs = YtMusicClient.parseSongs(json)
        assertEquals(1, songs.size)
        assertEquals("Artista", songs[0].artist)
        assertEquals("v1", songs[0].sourceId)
    }

    @Test fun shazamCustomToken() {
        assertEquals(
            "abc.def-123",
            ShazamAuth.extractCustomToken(
                "https://www.shazam.com/validate-email/web?key=k&customtoken=abc.def-123&redirect=/x",
            ),
        )
        assertNull(ShazamAuth.extractCustomToken("https://www.shazam.com/song/1/x"))
    }

    @Test fun shazamLibraryJson() {
        val firestore = """{"documents":[{"fields":{"title":{"stringValue":"Volare"},
            "subtitle":{"stringValue":"Domenico Modugno"}}}]}"""
        val a = ShazamAuth.parseLibraryJson(firestore)
        assertEquals(1, a.size); assertEquals("Volare", a[0].title)
        val plain = """{"tags":[{"title":"Song","subtitle":"Artist","key":"42"}]}"""
        val b = ShazamAuth.parseLibraryJson(plain)
        assertEquals(1, b.size); assertEquals("Artist", b[0].artist)
    }

    @Test fun shazamGoogleErrorCausaVera() {
        val m = ShazamAuth.shazamGoogleError(400, "INVALID_IDP_RESPONSE : audience mismatch")
        assertTrue(m.contains("400")); assertTrue(m.contains("Accedi con email"))
        val m2 = ShazamAuth.shazamGoogleError(400, "OPERATION_NOT_ALLOWED")
        assertTrue(m2.contains("disattivato"))
    }

    @Test fun innertubePanelSongs() {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"a":{"playlistPanelVideoRenderer":{"title":{"runs":[{"text":"Titolo"}]},
              "longBylineText":{"runs":[{"text":"Artista • Album"}]},"videoId":"v9"}}}""",
        )
        val songs = YtMusicClient.parseSongs(json)
        assertEquals(1, songs.size); assertEquals("Artista", songs[0].artist)
    }
}
