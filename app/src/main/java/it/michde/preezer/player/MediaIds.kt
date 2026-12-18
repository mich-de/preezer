package it.michde.preezer.player

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Schema dei mediaId esposti ad Android Auto / MediaLibrarySession.
 *
 * - `root` — radice dell'albero di navigazione
 * - `section:<nome>` — sezioni (favorites, recent, chart, playlists, radios, genres)
 * - `playlist:<id>` / `radio:<id>` / `genre:<id>` — contenitori sfogliabili
 * - `track:<contesto>:<trackId>` — brano dentro una lista: il contesto permette di
 *   ricostruire l'intera coda quando l'utente tocca il brano in auto.
 *   Contesti: `favorites`, `recent`, `chart`, `playlist-<id>`, `radio-<id>`,
 *   `genre-<id>`, `search-<query urlencoded>`.
 *
 * Solo logica pura (niente Android), così è testabile in unit test JVM.
 */
object MediaIds {
    const val ROOT = "root"
    const val ROOT_RECENT = "root:recent"
    const val ROOT_SUGGESTED = "root:suggested"

    const val SECTION_FAVORITES = "section:favorites"
    const val SECTION_RECENT = "section:recent"
    const val SECTION_CHART = "section:chart"
    const val SECTION_PLAYLISTS = "section:playlists"
    const val SECTION_RADIOS = "section:radios"
    const val SECTION_GENRES = "section:genres"
    const val SECTION_IMPORTED = "section:imported"

    // Contesti coda per le liste di brani.
    const val CTX_FAVORITES = "favorites"
    const val CTX_RECENT = "recent"
    const val CTX_CHART = "chart"
    const val CTX_QUEUE = "queue"

    fun playlist(id: Long) = "playlist:$id"
    fun radio(id: Long) = "radio:$id"
    fun genre(id: Long) = "genre:$id"

    fun playlistContext(id: Long) = "playlist-$id"
    fun imported(id: String) = "imported:" + URLEncoder.encode(id, "UTF-8")
    fun importedContext(id: String) = "imported-" + URLEncoder.encode(id, "UTF-8")
    fun importedIdOf(mediaId: String): String? = mediaId.removePrefix("imported:")
        .takeIf { it != mediaId }?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
    fun importedContextId(context: String): String? = context.removePrefix("imported-")
        .takeIf { it != context }?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
    fun radioContext(id: Long) = "radio-$id"
    fun genreContext(id: Long) = "genre-$id"
    fun searchContext(query: String) = "search-" + URLEncoder.encode(query.trim(), "UTF-8")

    /** mediaId di un brano dentro la lista [context]. */
    fun track(context: String, trackId: Long) = "track:$context:$trackId"

    /** mediaId "nudo" di un brano in coda di riproduzione (senza contesto lista). */
    fun queueTrack(trackId: Long) = trackId.toString()

    data class TrackRef(val context: String?, val trackId: Long)

    /**
     * Interpreta un mediaId di brano: `track:<contesto>:<id>` oppure id nudo.
     * @return null se il mediaId non è un brano.
     */
    fun parseTrack(mediaId: String): TrackRef? {
        if (mediaId.startsWith("track:")) {
            val rest = mediaId.removePrefix("track:")
            val sep = rest.lastIndexOf(':')
            if (sep <= 0) return null
            val id = rest.substring(sep + 1).toLongOrNull() ?: return null
            return TrackRef(rest.substring(0, sep), id)
        }
        val id = mediaId.toLongOrNull() ?: return null
        return TrackRef(null, id)
    }

    /** Id numerico di un contenitore `playlist:<id>`/`radio:<id>`/`genre:<id>`, o null. */
    fun containerId(mediaId: String, kind: String): Long? =
        mediaId.removePrefix("$kind:").takeIf { it != mediaId }?.toLongOrNull()

    /** Query originale da un contesto `search-<query urlencoded>`, o null. */
    fun searchQueryOf(context: String): String? =
        context.removePrefix("search-").takeIf { it != context }
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }

    /** Id numerico da un contesto tipo `playlist-<id>`, o null. */
    fun contextId(context: String, kind: String): Long? =
        context.removePrefix("$kind-").takeIf { it != context }?.toLongOrNull()
}
