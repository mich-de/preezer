package it.michde.preezer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaIdsTest {

    @Test
    fun trackIdRoundTripWithContext() {
        val mediaId = MediaIds.track(MediaIds.CTX_FAVORITES, 3135553L)
        val ref = MediaIds.parseTrack(mediaId)
        assertEquals(MediaIds.CTX_FAVORITES, ref?.context)
        assertEquals(3135553L, ref?.trackId)
    }

    @Test
    fun containerContextsRoundTrip() {
        assertEquals(42L, MediaIds.contextId(MediaIds.playlistContext(42L), "playlist"))
        assertEquals(7L, MediaIds.contextId(MediaIds.radioContext(7L), "radio"))
        assertEquals(9L, MediaIds.contextId(MediaIds.genreContext(9L), "genre"))
        assertNull(MediaIds.contextId(MediaIds.CTX_CHART, "playlist"))

        val ref = MediaIds.parseTrack(MediaIds.track(MediaIds.playlistContext(42L), 100L))
        assertEquals("playlist-42", ref?.context)
        assertEquals(100L, ref?.trackId)
    }

    @Test
    fun searchContextRoundTripWithSpecialChars() {
        val query = "daft punk & co: live?"
        val context = MediaIds.searchContext(query)
        assertEquals(query, MediaIds.searchQueryOf(context))
        // Il contesto non deve contenere ':' che romperebbe il parsing del mediaId.
        val ref = MediaIds.parseTrack(MediaIds.track(context, 55L))
        assertEquals(context, ref?.context)
        assertEquals(55L, ref?.trackId)
        assertNull(MediaIds.searchQueryOf(MediaIds.CTX_CHART))
    }

    @Test
    fun bareQueueIdParsesWithoutContext() {
        val ref = MediaIds.parseTrack(MediaIds.queueTrack(123L))
        assertNull(ref?.context)
        assertEquals(123L, ref?.trackId)
    }

    @Test
    fun nonTrackIdsDoNotParse() {
        assertNull(MediaIds.parseTrack(MediaIds.ROOT))
        assertNull(MediaIds.parseTrack(MediaIds.SECTION_CHART))
        assertNull(MediaIds.parseTrack(MediaIds.playlist(42L)))
        assertNull(MediaIds.parseTrack("track:favorites:abc"))
        assertNull(MediaIds.parseTrack(""))
    }

    @Test
    fun containerIdsParse() {
        assertEquals(42L, MediaIds.containerId(MediaIds.playlist(42L), "playlist"))
        assertEquals(7L, MediaIds.containerId(MediaIds.radio(7L), "radio"))
        assertNull(MediaIds.containerId(MediaIds.playlist(42L), "radio"))
        assertNull(MediaIds.containerId(MediaIds.SECTION_RADIOS, "radio"))
    }
}
