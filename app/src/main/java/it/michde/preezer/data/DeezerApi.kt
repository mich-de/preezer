package it.michde.preezer.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.random.Random

/** Errore applicativo: l'API risponde HTTP 200 con `{"error":{"type","message","code"}}`. */
class DeezerException(message: String, val code: Int) : IOException(message)

@Serializable
private data class LoginResponse(
    val results: LoginResults = LoginResults(),
)

@Serializable
private data class LoginResults(
    @SerialName("USER_TOKEN")
    val USER_TOKEN: String = "",
)

@Serializable
private data class CreateAccountResponse(
    val results: CreateAccountResults? = null,
    /** In successo è un array vuoto `[]`, in errore un oggetto `{type,message,code}`. */
    val error: kotlinx.serialization.json.JsonElement? = null,
) {
    fun errorMessage(): String {
        val obj = error as? kotlinx.serialization.json.JsonObject ?: return "Unknown error"
        return obj["message"]?.jsonPrimitive?.contentOrNull ?: "Unknown error"
    }
}

@Serializable
private data class CreateAccountResults(
    val arl: String? = null,
)


/**
 * Client dell'API pubblica Deezer (https://api.deezer.com), solo endpoint senza autenticazione.
 * Le risposte sono tenute in cache per [cacheTtlMs]: tornare indietro tra le schermate non ricarica.
 */
class DeezerApi(
    private val baseUrl: String = "https://api.deezer.com",
    private val cacheTtlMs: Long = 5 * 60_000,
    private val fetcher: (String) -> String = ::httpGet,
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val cache = object : LinkedHashMap<String, Pair<Long, JsonElement>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, JsonElement>>) = size > 100
    }
    private var newReleasesCache: Pair<Long, List<Album>>? = null

    private val ktorClient by lazy {
        HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(json)
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 30000
                connectTimeoutMillis = 15000
                socketTimeoutMillis = 30000
            }
        }
    }

    suspend fun chart(): Chart = get("chart/0?limit=20", Chart.serializer())
    suspend fun genres(): List<Genre> = page("genre", Genre.serializer()).filter { it.id != 0L }
    suspend fun radios(): List<Radio> = page("radio?limit=30", Radio.serializer())

    suspend fun searchTracks(q: String) = page("search/track?q=${enc(q)}&limit=50", Track.serializer())
    suspend fun searchArtists(q: String) = page("search/artist?q=${enc(q)}&limit=50", Artist.serializer())
    suspend fun searchAlbums(q: String) = page("search/album?q=${enc(q)}&limit=50", Album.serializer())
    suspend fun searchPlaylists(q: String) = page("search/playlist?q=${enc(q)}&limit=50", Playlist.serializer())

    suspend fun artist(id: Long) = get("artist/$id", Artist.serializer())
    suspend fun artistTop(id: Long) = page("artist/$id/top?limit=20", Track.serializer())
    suspend fun artistAlbums(id: Long) = page("artist/$id/albums?limit=100", Album.serializer())
    suspend fun artistRelated(id: Long) = page("artist/$id/related?limit=20", Artist.serializer())

    suspend fun album(id: Long) = get("album/$id", Album.serializer())

    /** I brani di `/album/{id}/tracks` non contengono l'album: lo reinserisco per copertina e deep link. */
    suspend fun albumTracks(album: Album) =
        page("album/${album.id}/tracks?limit=200", Track.serializer()).map { it.copy(album = album) }

    suspend fun playlist(id: Long) = get("playlist/$id", Playlist.serializer())
    suspend fun playlistTracks(id: Long) = page("playlist/$id/tracks?limit=200", Track.serializer())

    suspend fun genreChart(id: Long) = page("chart/$id/tracks?limit=20", Track.serializer())
    suspend fun genreArtists(id: Long) = page("genre/$id/artists", Artist.serializer())
    suspend fun genreRadios(id: Long) = page("genre/$id/radios", Radio.serializer())
    suspend fun radioTracks(id: Long) = page("radio/$id/tracks?limit=40", Track.serializer())

    /** Traccia letta senza cache: serve un URL di anteprima appena firmato. */
    suspend fun freshTrack(id: Long) = get("track/$id", Track.serializer(), useCache = false)

    /**
     * Brani della playlist "Radar Weekly" (nuove uscite aggiornate ogni venerdì da Deezer).
     * Una sola richiesta, in cache 5 minuti; base per Fresh Mix e per [newReleases].
     */
    suspend fun freshTracks(): List<Track> =
        page("playlist/$RADAR_WEEKLY_PLAYLIST_ID/tracks?limit=$NEW_RELEASES_LIMIT", Track.serializer())

    /**
     * Album delle nuove uscite evidenziate da Deezer nella playlist Radar Weekly.
     * La playlist viene aggiornata ogni venerdì; si leggono i primi 40 brani e i relativi
     * album (con `release_date`) per restare sotto la quota pubblica di 50 richieste/5 s.
     * Il risultato è in cache 30 minuti perché la lista cambia al massimo una volta a settimana.
     */
    suspend fun newReleases(): List<Album> {
        synchronized(this) {
            newReleasesCache
                ?.takeIf { System.currentTimeMillis() - it.first < NEW_RELEASES_TTL_MS }
                ?.let { return it.second }
        }
        val tracks = freshTracks()
        val albumIds = tracks.mapNotNull { it.album?.id }.distinct()
        val albums = coroutineScope {
            albumIds.map { id ->
                async {
                    try {
                        get("album/$id", Album.serializer())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }.distinctBy { it.id }
            .sortedWith(
                compareByDescending<Album> { it.releaseDate.orEmpty() }
                    .thenBy { it.artist?.name.orEmpty().lowercase() }
                    .thenBy { it.title.lowercase() },
            )
        if (albums.isNotEmpty()) {
            synchronized(this) {
                newReleasesCache = System.currentTimeMillis() to albums
            }
        }
        return albums
    }

    /**
     * Brani per id, recuperati singolarmente in parallelo: l'endpoint pubblico non accetta
     * `GET /track?ids=` (risponde "Unknown path components: /track") e un id morto altrimenti
     * farebbe fallire l'intero lotto, quindi ogni fetch è isolata e i fallimenti si scartano.
     */
    suspend fun tracksByIds(ids: List<Long>): List<Track> {
        if (ids.isEmpty()) return emptyList()
        return coroutineScope {
            ids.map { id -> async { runCatching { get("track/$id", Track.serializer()) }.getOrNull() } }
                .awaitAll()
                .filterNotNull()
        }
    }

    /**
     * Genera un nuovo ARL (token di autenticazione Deezer) creando un account temporaneo.
     */
    suspend fun generateArl(): Result<GeneratedArl> = runCatching {
        withContext(Dispatchers.IO) {
            val gwUrl = "https://www.deezer.com/us/ajax/gw-light.php"
            val rnd = Random
            val randomString = { len: Int ->
                val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
                (1..len).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
            }
            val email = "deezerbot${randomString(8)}@outlook.com"
            val password = "Dz${randomString(10)}!A1"
            val username = "dzuser${randomString(6)}"

            // 1. Fetch anonymous API token
            val cid = rnd.nextInt(999999)
            val userDataUrl = "$gwUrl?method=deezer.getUserData&input=3&api_version=1.0&api_token=&cid=$cid"
            val userDataResponse = ktorClient.post(userDataUrl) {
                header("User-Agent", "Mozilla/5.0 DeezerKotlin/1.0")
                contentType(ContentType.Application.Json)
                setBody("""{"APP_NAME":"Deezer"}""")
            }
            val userDataBody = userDataResponse.bodyAsText()
            val userData = json.decodeFromString<LoginResponse>(userDataBody)
            val apiToken = userData.results.USER_TOKEN
            require(apiToken.isNotEmpty()) { "No API token returned" }

            // 2. Create account -> returns arl
            val createUrl = "$gwUrl?method=user.create&input=3&api_version=1.0&api_token=$apiToken&cid=${rnd.nextInt(999999)}"
            val createResponse = ktorClient.post(createUrl) {
                header("User-Agent", "Mozilla/5.0 DeezerKotlin/1.0")
                contentType(ContentType.Application.Json)
                setBody(
                    """{"APP_NAME":"Deezer","EMAIL":"$email","PASSWORD":"$password","BLOG_NAME":"$username","SEX":"M","BIRTHDAY":"1995-06-15","JOURNEY_VERSION":"unlogged_smart_and_login_web_v1"}"""
                )
            }
            val createBody = createResponse.bodyAsText()
            if (createBody.contains("Access Denied") || !createBody.trimStart().startsWith("{")) {
                throw IllegalStateException(
                    "Registrazione bloccata da Deezer (WAF): il metodo user.create non è più " +
                        "disponibile. Incolla un ARL esistente (cookie del browser su deezer.com)."
                )
            }
            val create = json.decodeFromString<CreateAccountResponse>(createBody)
            val newArl = create.results?.arl
            require(!newArl.isNullOrEmpty()) { "Account creation failed: ${create.errorMessage()}" }

            GeneratedArl(
                arl = newArl,
                email = email,
                password = password,
                username = username,
            )
        }
    }

    private suspend fun <T> page(path: String, item: KSerializer<T>): List<T> =
        get(path, Page.serializer(item)).data

    private suspend fun <T> get(path: String, serializer: KSerializer<T>, useCache: Boolean = true): T =
        json.decodeFromJsonElement(serializer, element(path, useCache))

    private suspend fun element(relative: String, useCache: Boolean): JsonElement = withContext(Dispatchers.IO) {
        if (useCache) {
            synchronized(cache) { cache[relative] }
                ?.takeIf { System.currentTimeMillis() - it.first < cacheTtlMs }
                ?.let { return@withContext it.second }
        }
        var attempt = 0
        while (true) {
            val element = json.parseToJsonElement(fetcher("$baseUrl/$relative"))
            val error = (element as? JsonObject)?.get("error") as? JsonObject
            if (error == null) {
                if (useCache) synchronized(cache) { cache[relative] = System.currentTimeMillis() to element }
                return@withContext element
            }
            val code = error["code"]?.jsonPrimitive?.intOrNull ?: -1
            // code 4 = quota superata (50 richieste / 5 s): attendo e riprovo.
            if (code == QUOTA_EXCEEDED && attempt < 2) {
                attempt++
                delay(1_500L * attempt)
                continue
            }
            throw DeezerException(error["message"]?.jsonPrimitive?.contentOrNull ?: "Errore API Deezer", code)
        }
        @Suppress("UNREACHABLE_CODE")
        throw IllegalStateException()
    }

    companion object {
        const val QUOTA_EXCEEDED = 4
        private const val RADAR_WEEKLY_PLAYLIST_ID = 1282495565L
        private const val NEW_RELEASES_LIMIT = 40
        private const val NEW_RELEASES_TTL_MS = 30 * 60_000L

        private fun enc(q: String) = URLEncoder.encode(q.trim(), "UTF-8").replace("+", "%20")

        private fun httpGet(url: String): String {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.setRequestProperty("Accept", "application/json")
                val status = conn.responseCode
                if (status !in 200..299) throw IOException("HTTP $status")
                return conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
    }
}
