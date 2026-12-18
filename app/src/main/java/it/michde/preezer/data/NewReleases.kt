package it.michde.preezer.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Filtri rapidi della sezione "Nuove uscite" in Esplora. */
enum class ReleaseFilter(val label: String) {
    TODAY("Di oggi"),
    TOMORROW("Domani"),
    WEEKEND("Weekend"),
}

/**
 * Date coperte da un filtro. Il weekend è il prossimo sabato e domenica;
 * la domenica il weekend è solo il giorno corrente, perché il sabato è già passato.
 */
fun ReleaseFilter.dates(today: LocalDate): Set<LocalDate> = when (this) {
    ReleaseFilter.TODAY -> setOf(today)
    ReleaseFilter.TOMORROW -> setOf(today.plusDays(1))
    ReleaseFilter.WEEKEND -> {
        if (today.dayOfWeek == DayOfWeek.SUNDAY) {
            setOf(today)
        } else {
            val daysToSaturday = (DayOfWeek.SATURDAY.value - today.dayOfWeek.value + 7) % 7
            val saturday = today.plusDays(daysToSaturday.toLong())
            setOf(saturday, saturday.plusDays(1))
        }
    }
}

/** Data di pubblicazione Deezer in formato ISO (`YYYY-MM-DD`), se valida. */
fun Album.releaseDateOrNull(): LocalDate? = releaseDate?.let {
    try {
        LocalDate.parse(it.take(10))
    } catch (e: DateTimeParseException) {
        null
    }
}

/** Album usciti nelle date del filtro, dal più recente. */
fun filterNewReleases(
    albums: List<Album>,
    filter: ReleaseFilter,
    today: LocalDate,
): List<Album> {
    val dates = filter.dates(today)
    return albums
        .distinctBy { it.id }
        .filter { it.releaseDateOrNull() in dates }
        .sortedWith(
            compareByDescending<Album> { it.releaseDateOrNull() }
                .thenBy { it.artist?.name.orEmpty().lowercase() }
                .thenBy { it.title.lowercase() },
        )
}
