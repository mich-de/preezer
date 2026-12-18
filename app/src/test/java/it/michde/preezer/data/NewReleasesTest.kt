package it.michde.preezer.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class NewReleasesTest {

    private val friday = LocalDate.of(2026, 12, 18)
    private val saturday = LocalDate.of(2026, 12, 19)
    private val sunday = LocalDate.of(2026, 12, 20)
    private val monday = LocalDate.of(2026, 12, 14)

    private fun album(id: Long, date: String?) = Album(
        id = id,
        title = "Album $id",
        artist = Artist(id = id, name = "Artista $id"),
        releaseDate = date,
    )

    @Test
    fun todayAndTomorrowCoverSingleDates() {
        assertEquals(setOf(friday), ReleaseFilter.TODAY.dates(friday))
        assertEquals(setOf(saturday), ReleaseFilter.TOMORROW.dates(friday))
    }

    @Test
    fun weekendOnFridayIsSaturdayAndSunday() {
        assertEquals(setOf(saturday, sunday), ReleaseFilter.WEEKEND.dates(friday))
    }

    @Test
    fun weekendOnSaturdayIncludesBothDays() {
        assertEquals(setOf(saturday, sunday), ReleaseFilter.WEEKEND.dates(saturday))
    }

    @Test
    fun weekendOnSundayIsOnlySunday() {
        assertEquals(setOf(sunday), ReleaseFilter.WEEKEND.dates(sunday))
    }

    @Test
    fun weekendFromMondayPointsToNextSaturday() {
        assertEquals(setOf(saturday, sunday), ReleaseFilter.WEEKEND.dates(monday))
    }

    @Test
    fun filterKeepsOnlyRequestedDateAndSortsNewestFirst() {
        val albums = listOf(
            album(1, "2026-12-18"),
            album(2, "2026-12-19"),
            album(3, "2026-12-20"),
            album(4, "2026-12-21"),
            album(5, null),
            album(6, "not-a-date"),
        )

        assertEquals(listOf(1L), filterNewReleases(albums, ReleaseFilter.TODAY, friday).map { it.id })
        assertEquals(listOf(2L), filterNewReleases(albums, ReleaseFilter.TOMORROW, friday).map { it.id })
        assertEquals(
            listOf(3L, 2L),
            filterNewReleases(albums, ReleaseFilter.WEEKEND, friday).map { it.id },
        )
    }

    @Test
    fun filterRemovesDuplicateAlbums() {
        val albums = listOf(
            album(7, "2026-12-18"),
            album(7, "2026-12-18"),
        )

        assertEquals(1, filterNewReleases(albums, ReleaseFilter.TODAY, friday).size)
    }
}
