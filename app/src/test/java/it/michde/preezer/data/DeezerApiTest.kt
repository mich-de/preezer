package it.michde.preezer.data

import it.michde.preezer.player.PreviewExpiry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DeezerApiTest {

    // Estratto reale di /album/302127/tracks (campi ridotti).
    private val albumTracks = """
        {"data":[{"id":3135553,"readable":true,"title":"One More Time","title_short":"One More Time",
        "duration":320,"rank":896666,"explicit_lyrics":false,
        "preview":"https:\/\/cdnt-preview.dzcdn.net\/api\/1\/1\/f\/8\/c\/0\/f8c5.mp3?hdnea=exp=1792344633~acl=x",
        "artist":{"id":27,"name":"Daft Punk","tracklist":"x","type":"artist"},"type":"track"}],"total":14}
    """.trimIndent()

    @Test
    fun parsesTracksAndAttachesAlbum() = runBlocking {
        val api = DeezerApi(fetcher = { albumTracks })
        val album = Album(id = 302127, title = "Discovery", coverMedium = "cover")
        val tracks = api.albumTracks(album)
        assertEquals(1, tracks.size)
        val t = tracks.single()
        assertEquals("One More Time", t.displayTitle)
        assertEquals("Daft Punk", t.artist?.name)
        assertEquals(302127L, t.album?.id)
        assertTrue(t.hasPreview)
        assertTrue(t.preview.startsWith("https://cdnt-preview.dzcdn.net/"))
    }

    @Test
    fun apiErrorBecomesDeezerException() = runBlocking {
        val api = DeezerApi(fetcher = { """{"error":{"type":"DataException","message":"no data","code":800}}""" })
        try {
            api.artist(1)
            fail("attesa DeezerException")
        } catch (e: DeezerException) {
            assertEquals(800, e.code)
            assertEquals("no data", e.message)
        }
    }

    @Test
    fun quotaErrorIsRetried() = runBlocking {
        var calls = 0
        val api = DeezerApi(fetcher = {
            calls++
            if (calls == 1) """{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}"""
            else """{"id":27,"name":"Daft Punk","nb_fan":5000000}"""
        })
        val artist = api.artist(27)
        assertEquals(2, calls)
        assertEquals(5_000_000, artist.fans)
    }

    @Test
    fun responsesAreCachedExceptFreshTrack() = runBlocking {
        var calls = 0
        val api = DeezerApi(fetcher = { calls++; """{"id":1,"title":"x","preview":"p"}""" })
        api.artist(1)
        api.artist(1)
        assertEquals(1, calls)
        api.freshTrack(1)
        api.freshTrack(1)
        assertEquals(3, calls)
    }

    @Test
    fun searchQueryIsEncoded() = runBlocking {
        var url = ""
        val api = DeezerApi(fetcher = { url = it; """{"data":[]}""" })
        api.searchTracks("daft punk & co")
        assertEquals("https://api.deezer.com/search/track?q=daft%20punk%20%26%20co&limit=50", url)
    }

    @Test
    fun previewExpiry() {
        val now = 1_792_344_000_000L
        assertFalse(PreviewExpiry.isExpired("https://x/a.mp3?hdnea=exp=1792344633~acl=x", now))
        assertTrue(PreviewExpiry.isExpired("https://x/a.mp3?hdnea=exp=1792344010~acl=x", now))
        assertFalse(PreviewExpiry.isExpired("https://x/a.mp3", now))
    }
}
