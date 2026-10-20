package it.michde.preezer.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive


/** Risposta generica gw-light: in successo `error` è un array vuoto `[]`, in errore un oggetto. */
@Serializable
data class GwEnvelope<T>(
    val error: kotlinx.serialization.json.JsonElement? = null,
    val results: T? = null,
) {
    fun errorMessage(): String {
        val obj = error as? kotlinx.serialization.json.JsonObject ?: return "Unknown error"
        // I metodi gw-light usano messaggi tipo {"VALID_TOKEN_REQUIRED":"Invalid CSRF token"}.
        val first = obj.values.firstOrNull() ?: return "Unknown error"
        return first.toString().trim('"')
    }

    /** code dell'errore, se presente (altrimenti -1). */
    val errorCode: Int
        get() = (error as? kotlinx.serialization.json.JsonObject)
            ?.get("code")?.jsonPrimitive?.intOrNull ?: -1
}

/** deezer.getUserData: token anonimo (USER_TOKEN) oppure sessione loggata (checkForm + USER). */
@Serializable
data class UserDataResults(
    @SerialName("USER_TOKEN") val userToken: String = "",
    @SerialName("checkForm") val checkForm: String = "",
    val USER: GwUser? = null,
)

@Serializable
data class GwUser(
    @SerialName("USER_ID") val userId: String = "",
    val OPTIONS: GwUserOptions? = null,
)

@Serializable
data class GwUserOptions(
    @SerialName("license_token") val licenseToken: String = "",
)

/** user.create: restituisce il nuovo ARL. */
@Serializable
data class GwCreateAccountResults(
    val arl: String? = null,
)

/** song.getData: track_token per la risoluzione del media. */
@Serializable
data class SongDataResults(
    @SerialName("TRACK_TOKEN") val trackToken: String = "",
    val sng_id: String = "",
    val MD5_ORIGIN: String = "",
    val FALLBACK: SongFallback? = null,
)

@Serializable
data class SongFallback(
    @SerialName("TRACK_TOKEN") val trackToken: String = "",
)

/** media.deezer.com/v1/get_url. */
@Serializable
data class MediaResponse(
    val data: List<MediaData> = emptyList(),
    val error: MediaError? = null,
) {
    fun errorMessage(): String = error?.message ?: "no media data"
}

@Serializable
data class MediaError(val code: Int = 0, val message: String = "")

@Serializable
data class MediaData(
    val media: List<MediaItemSource> = emptyList(),
)

@Serializable
data class MediaItemSource(
    val format: String = "",
    val sources: List<MediaSource> = emptyList(),
)

@Serializable
data class MediaSource(val url: String = "")

/** Piano di riproduzione risolto per un brano. */
data class StreamPlan(
    val trackId: String,
    val cdnUrl: String,
    val format: String,
    val encrypted: Boolean = true,
)

@Serializable
object DeezerJson {
    val json = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }
}
