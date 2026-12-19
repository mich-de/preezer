package it.michde.preezer.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException

/**
 * Client autenticato gw-light di Deezer. Con un ARL valido fa login, ottiene il `track_token`
 * (song.getData) e lo scambia su media.deezer.com per l'URL CDN del brano completo (MP3_128/320, FLAC).
 * Il file è cifrato con BF_CBC_STRIPE: per ascoltarlo basta un [StripeDecryptor] sullo stream
 * (vedi player.DeezerDataSource), per salvarlo si decrittografa tutto e si applicano i tag ID3.
 */
class DeezerClient {
    private val json = DeezerJson.json

    private val client by lazy {
        HttpClient(OkHttp) {
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
        }
    }

    @Volatile private var arl: String = ""
    @Volatile private var apiToken: String = ""
    @Volatile private var licenseToken: String = ""
    @Volatile private var sid: String = ""
    @Volatile var loggedIn: Boolean = false
        private set
    @Volatile var lastError: String? = null
        private set

    /** Serializza i login: ExoPlayer e UI possono chiamare resolveStream in parallelo. */
    private val loginMutex = Mutex()

    fun setArl(value: String) {
        arl = value.trim()
        loggedIn = false
        apiToken = ""
        licenseToken = ""
        sid = ""
    }

    /** Login: valida l'ARL e raccoglie api_token + license_token. Idempotente. */
    suspend fun login(force: Boolean = false): Boolean = loginMutex.withLock {
        if (loggedIn && !force) return@withLock true
        if (arl.isEmpty()) return@withLock false
        return@withLock runCatching {
            val url = "$GW_URL?method=deezer.getUserData&input=3&api_version=1.0&api_token="
            val response = client.post(url) {
                header("Cookie", "arl=$arl")
                header("User-Agent", USER_AGENT)
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
            sid = response.headers.getAll("Set-Cookie")
                ?.mapNotNull { parseSidCookie(it) }
                ?.firstOrNull()
                .orEmpty()
            val body = response.bodyAsText()
            val parsed = json.decodeFromString<GwEnvelope<UserDataResults>>(body)
            val results = parsed.results
                ?: throw DeezerException(parsed.errorMessage(), parsed.errorCode)
            val user = results.USER ?: throw DeezerException("ARL non valido o scaduto", 4)
            require(results.checkForm.isNotEmpty() && user.userId.isNotEmpty() && user.userId != "0") {
                "ARL non valido o scaduto"
            }
            apiToken = results.checkForm
            licenseToken = user.OPTIONS?.licenseToken.orEmpty()
            loggedIn = true
            lastError = null
        }.onFailure {
            loggedIn = false
            lastError = it.message
        }.isSuccess
    }

    /** Risolve il piano di streaming del brano completo. Fa login automatico la prima volta. */
    suspend fun resolveStream(trackId: String, quality: String = "MP3_128"): StreamPlan {
        android.util.Log.i("PreezerNet", "resolveStream start id=$trackId loggedIn=$loggedIn")
        if (!login()) throw DeezerException("ARL mancante o non valido: vai in Impostazioni", 4)
        android.util.Log.i("PreezerNet", "login ok, getTrackToken...")
        val token = getTrackToken(trackId)
        android.util.Log.i("PreezerNet", "trackToken ok, resolving media...")
        return resolveMediaUrl(trackId, token, quality)
    }

    private suspend fun getTrackToken(trackId: String): String {
        val url = "$GW_URL?method=song.getData&input=3&api_version=1.0&api_token=$apiToken"
        android.util.Log.i("PreezerNet", "POST song.getData")
        val response = client.post(url) {
            header("Cookie", "arl=$arl; sid=$sid")
            header("User-Agent", USER_AGENT)
            contentType(ContentType.Application.Json)
            setBody("""{"sng_id":$trackId}""")
        }
        val body = response.bodyAsText()
        val parsed = json.decodeFromString<GwEnvelope<SongDataResults>>(body)
        val results = parsed.results
            ?: throw DeezerException("song.getData: ${parsed.errorMessage()}", parsed.errorCode)
        return results.trackToken.ifEmpty { results.FALLBACK?.trackToken }
            ?: throw DeezerException("Nessun track token per $trackId", -1)
    }

    /**
     * Chiamata gw-light generica: fa login, POSTa [body] su [method] e restituisce i `results`
     * come [JsonElement] (i metodi preferiti/cronologia hanno risposte dalla forma non stabile).
     */
    private suspend fun gwCall(method: String, body: String): JsonElement {
        if (!login()) throw DeezerException("ARL mancante o non valido: vai in Impostazioni", 4)
        val url = "$GW_URL?method=$method&input=3&api_version=1.0&api_token=$apiToken"
        android.util.Log.i("PreezerNet", "POST $method")
        val response = client.post(url) {
            header("Cookie", "arl=$arl; sid=$sid")
            header("User-Agent", USER_AGENT)
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val text = response.bodyAsText()
        val parsed = json.decodeFromString<GwEnvelope<JsonElement>>(text)
        android.util.Log.d("PreezerNet", "gw $method results=${parsed.results}".take(500))
        // In successo `error` è l'array vuoto []; un oggetto = errore (anche se `results` non è null).
        if (parsed.error is kotlinx.serialization.json.JsonObject) {
            throw DeezerException("$method: ${parsed.errorMessage()}", parsed.errorCode)
        }
        return parsed.results
            ?: throw DeezerException("$method: nessun risultato", -1)
    }

    /** favorite_song.add: aggiunge il brano ai preferiti. Il risultato si scarta, conta solo l'errore. */
    suspend fun favoriteSongAdd(trackId: Long) {
        gwCall("favorite_song.add", """{"SNG_ID":$trackId}""")
        android.util.Log.i("PreezerNet", "favoriteSongAdd ok id=$trackId")
    }

    /** favorite_song.remove: rimuove il brano dai preferiti. */
    suspend fun favoriteSongRemove(trackId: Long) {
        gwCall("favorite_song.remove", """{"SNG_ID":$trackId}""")
        android.util.Log.i("PreezerNet", "favoriteSongRemove ok id=$trackId")
    }

    /** song.getFavoriteIds: tutti gli id dei brani preferiti (SNG_ID raccolti ricorsivamente). */
    suspend fun favoriteTrackIds(): List<Long> {
        val results = gwCall("song.getFavoriteIds", """{"nb":1000,"start":0}""")
        val out = mutableSetOf<Long>()
        collectIds(results, out)
        android.util.Log.i("PreezerNet", "favoriteTrackIds: ${out.size} id")
        return out.toList().sorted()
    }

    /** user.getSongsHistory: id dei brani ascoltati di recente (SNG_ID; TRACK_ID e simili ignorati). */
    suspend fun recentTrackIds(): List<Long> {
        val results = gwCall("user.getSongsHistory", """{"nb":50,"start":0}""")
        val out = mutableSetOf<Long>()
        collectIds(results, out)
        android.util.Log.i("PreezerNet", "recentTrackIds: ${out.size} id")
        return out.toList().sorted()
    }

    /** song.getLyrics: testi sincronizzati (`LYRICS_SYNC_JSON`) o testo semplice (`LYRICS_TEXT`) via gw-light. */
    suspend fun songLyricsJson(trackId: Long): JsonElement? =
        if (arl.isBlank()) null else runCatching { gwCall("song.getLyrics", """{"sng_id":$trackId}""") }.getOrNull()

    /** Raccoglie ricorsivamente tutti gli id brano (`SNG_ID`/`sng_id`) presenti nell'albero JSON. */
    private fun collectIds(element: JsonElement, out: MutableSet<Long>) {
        when (element) {
            is JsonObject -> {
                listOf("SNG_ID", "sng_id").forEach { key ->
                    val prim = element[key] as? JsonPrimitive
                    val content = prim?.content
                    if (content != null && content.isNotEmpty() && content.all { it.isDigit() }) {
                        content.toLongOrNull()?.let { out += it }
                    }
                }
                element.values.forEach { collectIds(it, out) }
            }
            is JsonArray -> element.forEach { collectIds(it, out) }
            else -> Unit
        }
    }

    private suspend fun resolveMediaUrl(trackId: String, trackToken: String, quality: String): StreamPlan {
        val formats = when (quality) {
            "FLAC" -> """[{"cipher":"BF_CBC_STRIPE","format":"FLAC"},
                {"cipher":"BF_CBC_STRIPE","format":"MP3_320"},
                {"cipher":"BF_CBC_STRIPE","format":"MP3_128"}]"""
            "MP3_320" -> """[{"cipher":"BF_CBC_STRIPE","format":"MP3_320"},
                {"cipher":"BF_CBC_STRIPE","format":"MP3_128"}]"""
            else -> """[{"cipher":"BF_CBC_STRIPE","format":"MP3_128"},
                {"cipher":"BF_CBC_STRIPE","format":"MP3_64"}]"""
        }
        val body = """{
            "license_token":"$licenseToken",
            "media":[{"type":"FULL","formats":$formats}],
            "track_tokens":["$trackToken"]
        }"""
        android.util.Log.i("PreezerNet", "POST get_url")
        val response = client.post(MEDIA_URL) {
            header("User-Agent", USER_AGENT)
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val text = response.bodyAsText()
        val parsed = json.decodeFromString<MediaResponse>(text)
        val source = parsed.data.firstOrNull()?.media?.firstOrNull()?.sources?.firstOrNull()
            ?: throw DeezerException("get_url: ${parsed.errorMessage()}", parsed.error?.code ?: -1)
        val format = parsed.data.first().media.first().format
        return StreamPlan(
            trackId = trackId,
            cdnUrl = source.url,
            format = format,
        )
    }

    /** Scarica il brano completo decrittato e restituisce i byte MP3 pronti (tag ID3v2.3 incluso). */
    suspend fun downloadTrackBytes(
        track: Track,
        quality: String = "MP3_128",
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            android.util.Log.i("PreezerNet", "resolveStream...")
            val plan = resolveStream(track.id.toString(), quality)
            android.util.Log.i("PreezerNet", "GET cdn ${plan.cdnUrl.take(60)}")
            val response = client.get(plan.cdnUrl) { header("User-Agent", USER_AGENT) }
            val encrypted: ByteArray = response.body()
            android.util.Log.i("PreezerNet", "body=${encrypted.size} byte, decrypt...")
            val t0 = System.currentTimeMillis()
            val decryptor = StripeDecryptor(track.id.toString())
            val decrypted = decryptor.feed(encrypted) + decryptor.finish()
            android.util.Log.i("PreezerNet", "decrypt ok (${decrypted.size} byte, ${System.currentTimeMillis() - t0} ms)")

            val artworkUrl = track.album?.coverXl ?: track.album?.coverMedium
            val artwork: ByteArray? = artworkUrl?.let { url ->
                runCatching { client.get(url).body<ByteArray>() }.getOrNull()
            }

            val tag = buildId3v23Tag(
                track.displayTitle,
                track.artist?.name.orEmpty(),
                track.album?.title.orEmpty(),
                artwork,
            )
            tag + decrypted
        }
    }

    /** Scarica il brano completo decrittato, con tag ID3v2.3 (copertina inclusa), in [outputDir] (file diretto). */
    suspend fun downloadTrack(
        track: Track,
        quality: String = "MP3_128",
        outputDir: File,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = downloadTrackBytes(track, quality).getOrThrow()

            val safeArtist = track.artist?.name.orEmpty().replace(Regex("""[<>:"/\\|?*]"""), "_").take(50)
            val safeTitle = track.displayTitle.replace(Regex("""[<>:"/\\|?*]"""), "_").take(100)
            outputDir.mkdirs()
            val file = File(outputDir, "$safeArtist - $safeTitle.mp3")
            file.outputStream().use { out -> out.write(bytes) }
            file
        }
    }

    // --- ID3v2.3 -------------------------------------------------------------

    private fun buildId3v23Tag(title: String, artist: String, album: String, image: ByteArray?): ByteArray {
        val bos = java.io.ByteArrayOutputStream()

        fun textFrame(id: String, value: String) {
            val text = value.toByteArray(Charsets.UTF_8)
            val data = ByteArray(1 + text.size)
            data[0] = 3 // UTF-8
            System.arraycopy(text, 0, data, 1, text.size)
            bos.write(id.toByteArray(Charsets.US_ASCII))
            bos.write(bigEndian(data.size))
            bos.write(byteArrayOf(0, 0))
            bos.write(data)
        }

        textFrame("TIT2", title)
        textFrame("TPE1", artist)
        textFrame("TALB", album)

        if (image != null && image.isNotEmpty()) {
            val mime = "image/jpeg".toByteArray(Charsets.US_ASCII)
            val data = ByteArray(1 + mime.size + 1 + 1 + 1 + image.size)
            var o = 0
            data[o++] = 3
            System.arraycopy(mime, 0, data, o, mime.size); o += mime.size
            data[o++] = 0
            data[o++] = 3 // copertina frontale
            data[o++] = 0
            System.arraycopy(image, 0, data, o, image.size)
            bos.write("APIC".toByteArray(Charsets.US_ASCII))
            bos.write(bigEndian(data.size))
            bos.write(byteArrayOf(0, 0))
            bos.write(data)
        }

        val frames = bos.toByteArray()
        val header = ByteArray(10)
        header[0] = 'I'.code.toByte(); header[1] = 'D'.code.toByte(); header[2] = '3'.code.toByte()
        header[3] = 3; header[4] = 0; header[5] = 0
        System.arraycopy(synchsafe(frames.size), 0, header, 6, 4)
        return header + frames
    }

    private fun bigEndian(v: Int) = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte(),
    )

    private fun synchsafe(v: Int) = byteArrayOf(
        ((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(),
        ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte(),
    )

    private fun parseSidCookie(setCookie: String?): String {
        setCookie ?: return ""
        val part = setCookie.split(";").firstOrNull { it.trim().startsWith("sid=", ignoreCase = true) }
        return part?.trim()?.removePrefix("sid=")?.trim().orEmpty()
    }

    companion object {
        const val GW_URL = "https://www.deezer.com/us/ajax/gw-light.php"
        const val MEDIA_URL = "https://media.deezer.com/v1/get_url"
        const val USER_AGENT = "Mozilla/5.0 Preezer/1.0"
    }
}
