package it.michde.preezer.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Lista paginata dell'API Deezer: `{"data":[...],"total":N,"next":"url"}`. */
@Serializable
data class Page<T>(
    val data: List<T> = emptyList(),
    val total: Int = 0,
    val next: String? = null,
)

@Serializable
data class Artist(
    val id: Long,
    val name: String = "",
    @SerialName("picture_medium") val pictureMedium: String? = null,
    @SerialName("picture_xl") val pictureXl: String? = null,
    @SerialName("nb_fan") val fans: Int = 0,
    @SerialName("nb_album") val albumCount: Int = 0,
)

@Serializable
data class Album(
    val id: Long,
    val title: String = "",
    @SerialName("cover_medium") val coverMedium: String? = null,
    @SerialName("cover_xl") val coverXl: String? = null,
    val artist: Artist? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("nb_tracks") val trackCount: Int = 0,
    @SerialName("record_type") val recordType: String? = null,
)

@Serializable
data class Track(
    val id: Long,
    val title: String = "",
    @SerialName("title_short") val titleShort: String? = null,
    val duration: Int = 0,
    /** URL MP3 dell'anteprima da 30 s, firmato e con scadenza (`hdnea=exp=…`). */
    val preview: String = "",
    @SerialName("explicit_lyrics") val explicit: Boolean = false,
    val readable: Boolean = true,
    val artist: Artist? = null,
    val album: Album? = null,
) {
    val displayTitle: String get() = titleShort?.takeIf { it.isNotBlank() } ?: title
    val hasPreview: Boolean get() = readable && preview.isNotBlank()
}

@Serializable
data class User(val id: Long = 0, val name: String = "")

@Serializable
data class Playlist(
    val id: Long,
    val title: String = "",
    val description: String? = null,
    @SerialName("picture_medium") val pictureMedium: String? = null,
    @SerialName("picture_xl") val pictureXl: String? = null,
    @SerialName("nb_tracks") val trackCount: Int = 0,
    val fans: Int = 0,
    /** Le liste (chart, ricerca) usano `user`, l'oggetto playlist usa `creator`. */
    val user: User? = null,
    val creator: User? = null,
) {
    val owner: String? get() = (creator ?: user)?.name?.takeIf { it.isNotBlank() }
}

@Serializable
data class Genre(
    val id: Long,
    val name: String = "",
    @SerialName("picture_medium") val pictureMedium: String? = null,
)

@Serializable
data class Radio(
    val id: Long,
    val title: String = "",
    @SerialName("picture_medium") val pictureMedium: String? = null,
)

@Serializable
data class Chart(
    val tracks: Page<Track> = Page(),
    val albums: Page<Album> = Page(),
    val artists: Page<Artist> = Page(),
    val playlists: Page<Playlist> = Page(),
)

data class GeneratedArl(
    val arl: String,
    val email: String,
    val password: String,
    val username: String,
)
