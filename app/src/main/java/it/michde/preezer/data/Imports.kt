package it.michde.preezer.data

import android.content.Context
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class ImportedSong(
    val title: String,
    val artist: String = "",
    val deezerId: Long? = null,
    val sourceId: String = "",
)

@Serializable
data class ImportedList(
    val id: String,
    val title: String,
    val source: String, // youtube | shazam | file
    val songs: List<ImportedSong> = emptyList(),
) {
    val matched: Int get() = songs.count { it.deezerId != null }
}

/** Liste importate + cache abbinamenti, solo sul dispositivo. */
class ImportStore(context: Context) {
    private val prefs = context.getSharedPreferences("preezer_imports", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): List<ImportedList> = runCatching {
        json.decodeFromString<List<ImportedList>>(prefs.getString("lists", "[]") ?: "[]")
    }.getOrDefault(emptyList())

    fun save(lists: List<ImportedList>) {
        prefs.edit().putString("lists", json.encodeToString(lists)).apply()
    }

    fun matchCache(): MutableMap<String, Long> = runCatching {
        json.decodeFromString<Map<String, Long>>(prefs.getString("matches", "{}") ?: "{}")
            .toMutableMap()
    }.getOrDefault(mutableMapOf())

    fun saveMatchCache(cache: Map<String, Long>) {
        prefs.edit().putString("matches", json.encodeToString(cache)).apply()
    }
}

object ImportParse {
    private val urlRegex = Regex("""https?://[^\s<>"']+""")

    fun urls(text: String): List<String> =
        urlRegex.findAll(text).map { it.value.trimEnd('.', ',', ')', ']') }.distinct().toList()

    fun youtubePlaylistId(text: String): String? {
        val m = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(text) ?: return null
        return m.groupValues[1]
    }

    fun isShazamUrl(url: String) = url.contains("shazam.com", true)

    /** Righe "Artista - Titolo" (anche ; o tab). Ignora URL e righe vuote/intestazioni. */
    fun textLines(text: String): List<ImportedSong> = text.lines().mapNotNull { raw ->
        var line = raw.trim().trim('"', '\'')
        if (line.isBlank() || line.startsWith("http", true)) return@mapNotNull null
        line = line.removePrefix("- ").removePrefix("• ").trim()
        val parts = when {
            " - " in line -> line.split(" - ", limit = 2)
            " – " in line -> line.split(" – ", limit = 2)
            " — " in line -> line.split(" — ", limit = 2)
            "\t" in line -> line.split("\t")
            ";" in line -> line.split(";")
            else -> return@mapNotNull null
        }.map { it.trim().trim('"') }.filter { it.isNotBlank() }
        if (parts.size < 2) return@mapNotNull null
        val (artist, title) = parts[0] to parts[1]
        if (artist.equals("artist", true) || artist.equals("artista", true)) null
        else ImportedSong(cleanTitle(title), cleanArtist(artist))
    }.distinctBy { normalize(it.artist + "|" + it.title) }

    fun cleanTitle(t: String): String = t
        .replace(Regex("""(?i)\s*[\(\[][^)\]]*(official|video|audio|lyrics?|visualizer|remaster)[^)\]]*[\)\]]"""), "")
        .replace(Regex("""(?i)\s*-\s*(official.*|lyrics?.*)$"""), "")
        .trim().ifBlank { t.trim() }

    fun cleanArtist(a: String): String = a
        .replace(Regex("""(?i)\s*-\s*topic$"""), "")
        .replace(Regex("""(?i)vevo$"""), "")
        .trim()

    fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("""\p{Mn}+"""), "")
        .replace(Regex("""[^a-z0-9]+"""), " ").trim()

    fun matchKey(song: ImportedSong) = normalize(song.artist + "|" + song.title)

    /** Da slug Shazam /song/<id>/<titolo-artista>: ultimo tentativo senza rete. */
    fun shazamSlug(url: String): ImportedSong? {
        val slug = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
        if (slug.isBlank() || slug.all { it.isDigit() }) return null
        val words = slug.replace('-', ' ').trim()
        return if (words.isBlank()) null else ImportedSong(words.replaceFirstChar { it.uppercase() })
    }

    fun parseOgTitle(html: String): ImportedSong? {
        val og = Regex("""<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']""")
            .find(html)?.groupValues?.get(1)
            ?: Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:title["']""")
                .find(html)?.groupValues?.get(1)
            ?: return null
        val text = og.replace("&amp;", "&").replace("&#39;", "'").trim()
        // "Titolo - Artista", "Titolo by Artista on Shazam", "Artista - Titolo"
        Regex("""(?i)^(.+?)\s+by\s+(.+?)(?:\s+on Shazam)?$""").find(text)?.let {
            return ImportedSong(cleanTitle(it.groupValues[1]), cleanArtist(it.groupValues[2]))
        }
        val clean = text.replace(Regex("""(?i)\s*\|\s*Shazam.*$"""), "")
        if (" - " in clean) {
            val p = clean.split(" - ", limit = 2)
            // Su Shazam og:title è di solito "Titolo - Artista".
            return ImportedSong(cleanTitle(p[0]), cleanArtist(p[1]))
        }
        return ImportedSong(cleanTitle(clean))
    }
}

/**
 * YouTube Music via Innertube (client WEB_REMIX), come i client non ufficiali.
 * Senza cookie: playlist pubbliche/non in elenco. Con cookie catturati dal login
 * WebView: playlist personali, piaciuti, cronologia. Cookie solo in locale.
 */
class YtMusicClient(private val cookie: String = "", private val bearer: String = "") {
    private val json = Json { ignoreUnknownKeys = true }

    data class YtPlaylistRef(val id: String, val title: String)

    private fun sapisid(): String? =
        Regex("""(?:^|;\s*)(?:__Secure-3PAPISID|SAPISID)=([^;]+)""").find(cookie)?.groupValues?.get(1)

    private suspend fun browse(browseId: String): JsonElement = withContext(Dispatchers.IO) {
        val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20251201.01.00","hl":"it","gl":"IT"},"user":{"lockedSafetyMode":false}},"browseId":"$browseId"}"""
        // Con Bearer OAuth niente parametro key: key+Bearer fa rifiutare la
        // richiesta (400/403) e la sync tornava vuota con accesso attivo.
        val url = URL(
            "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false" +
                if (bearer.isBlank()) "&key=AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30" else "",
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000; readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Origin", "https://music.youtube.com")
            setRequestProperty("Referer", "https://music.youtube.com/")
            setRequestProperty("X-Goog-AuthUser", "0")
            if (bearer.isNotBlank()) {
                // Accesso con codice dispositivo: token OAuth, niente cookie.
                setRequestProperty("Authorization", "Bearer $bearer")
                setRequestProperty("X-Goog-Request-Time", (System.currentTimeMillis() / 1000).toString())
            } else if (cookie.isNotBlank()) {
                setRequestProperty("Cookie", cookie)
            }
            if (bearer.isBlank()) sapisid()?.let { sid ->
                val ts = System.currentTimeMillis() / 1000
                val hash = MessageDigest.getInstance("SHA-1")
                    .digest("$ts $sid https://music.youtube.com".toByteArray())
                    .joinToString("") { "%02x".format(it) }
                setRequestProperty("Authorization", "SAPISIDHASH ${ts}_$hash")
            }
        }
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) {
            // Causa vera dal server (status/message), mai token nei messaggi.
            val err = runCatching {
                val e = json.parseToJsonElement(text).jsonObject["error"]?.jsonObject
                listOfNotNull(
                    e?.get("status")?.jsonPrimitive?.contentOrNull,
                    e?.get("message")?.jsonPrimitive?.contentOrNull?.take(120),
                ).joinToString(": ")
            }.getOrDefault("")
            throw IOException(
                "YouTube Music: errore $code" + if (err.isBlank()) "" else " ($err)" +
                    if (code == 401 || code == 403) " — accesso da rinnovare" else "",
            )
        }
        runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw IOException("YouTube Music: risposta non leggibile") }
    }

    suspend fun playlist(playlistId: String): ImportedList {
        val root = browse(if (playlistId.startsWith("VL")) playlistId else "VL$playlistId")
        val songs = parseSongs(root)
        if (songs.isEmpty()) {
            throw IOException(
                "YouTube Music ha risposto ma nessun brano leggibile in questa playlist " +
                    "(vuota, privata o formato cambiato): non è un problema di accesso",
            )
        }
        return ImportedList(
            id = "yt:$playlistId",
            title = parseHeaderTitle(root) ?: "Playlist YouTube Music",
            source = "youtube",
            songs = songs,
        )
    }

    suspend fun libraryPlaylists(): List<YtPlaylistRef> {
        var lastError: Exception? = null
        for (browseId in listOf("FEmusic_liked_playlists", "FEmusic_library_landing")) {
            try {
                val refs = parsePlaylistRefs(browse(browseId))
                if (refs.isNotEmpty()) return refs
            } catch (e: Exception) {
                lastError = e
            }
        }
        // Risposta valida ma zero playlist: libreria vuota, non accesso scaduto.
        if (lastError != null) throw lastError
        return emptyList()
    }

    private fun parsePlaylistRefs(root: JsonElement): List<YtPlaylistRef> {
            val out = mutableListOf<YtPlaylistRef>()
            walk(root) { obj ->
                for (key in listOf("musicTwoRowItemRenderer", "musicResponsiveListItemRenderer")) {
                    (obj[key] as? JsonObject)?.let { r ->
                        val browseId = findString(r, "browseId")
                        val cols = r["flexColumns"] as? JsonArray
                        val colTitle = (cols?.getOrNull(0) as? JsonObject)
                            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                            ?.let { runsText(it["text"]) }
                        val title = runsText(r["title"]) ?: simpleText(r["title"]) ?: colTitle
                        if (browseId != null && browseId.startsWith("VL") && !title.isNullOrBlank()) {
                            out += YtPlaylistRef(browseId.removePrefix("VL"), title)
                        }
                    }
                }
            }
            return out.distinctBy { it.id }
    }

    suspend fun likedSongs(): ImportedList = playlist("LM").copy(
        id = "yt:liked", title = "Brani piaciuti (YouTube Music)",
    )

    suspend fun history(): ImportedList {
        val root = browse("FEmusic_history")
        val songs = parseSongs(root)
        if (songs.isEmpty()) throw IOException("Cronologia YouTube Music vuota o non accessibile")
        return ImportedList("yt:history", "Ascoltati su YouTube Music", "youtube", songs)
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

        fun walk(el: JsonElement, fn: (JsonObject) -> Unit) {
            when (el) {
                is JsonObject -> { fn(el); el.values.forEach { walk(it, fn) } }
                is JsonArray -> el.forEach { walk(it, fn) }
                else -> Unit
            }
        }

        fun runsText(el: JsonElement?): String? {
            val runs = (el as? JsonObject)?.get("runs") as? JsonArray ?: return null
            return runs.mapNotNull {
                (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            }.joinToString("").trim().ifBlank { null }
        }

        fun simpleText(el: JsonElement?): String? =
            (el as? JsonObject)?.get("simpleText")?.jsonPrimitive?.contentOrNull

        fun findString(el: JsonElement, key: String): String? {
            var found: String? = null
            walk(el) { obj ->
                if (found == null) {
                    found = obj[key]?.jsonPrimitive?.contentOrNull
                }
            }
            return found
        }

        fun parseHeaderTitle(root: JsonElement): String? {
            var title: String? = null
            walk(root) { obj ->
                if (title == null) {
                    for (k in listOf("musicDetailHeaderRenderer", "musicImmersiveHeaderRenderer", "musicResponsiveHeaderRenderer")) {
                        (obj[k] as? JsonObject)?.let { title = runsText(it["title"]) ?: simpleText(it["title"]) }
                        if (title != null) break
                    }
                }
            }
            return title
        }

        fun parseSongs(root: JsonElement): List<ImportedSong> {
            val out = mutableListOf<ImportedSong>()
            walk(root) { obj ->
                (obj["musicResponsiveListItemRenderer"] as? JsonObject)?.let { r ->
                    val cols = r["flexColumns"] as? JsonArray ?: return@let
                    fun colText(i: Int): String? {
                        val col = cols.getOrNull(i) as? JsonObject ?: return null
                        val renderer = col["musicResponsiveListItemFlexColumnRenderer"] as? JsonObject
                        return runsText(renderer?.get("text"))
                    }
                    val title = colText(0) ?: return@let
                    // Sottotitolo: "Artista • Album • Anno" oppure "Brano • Artista • ..."
                    val sub = colText(1).orEmpty()
                    val parts = sub.split("•", "·").map { it.trim() }.filter { it.isNotBlank() }
                    val artist = when {
                        parts.isEmpty() -> ""
                        parts[0].equals("Brano", true) || parts[0].equals("Song", true) ||
                            parts[0].equals("Video", true) -> parts.getOrElse(1) { "" }
                        else -> parts[0]
                    }
                    val videoId = findString(r, "videoId").orEmpty()
                    out += ImportedSong(
                        ImportParse.cleanTitle(title),
                        ImportParse.cleanArtist(artist),
                        sourceId = videoId,
                    )
                }
                (obj["playlistPanelVideoRenderer"] as? JsonObject)?.let { r ->
                    val title = runsText(r["title"]) ?: simpleText(r["title"]) ?: return@let
                    val artist = runsText(r["longBylineText"]) ?: runsText(r["shortBylineText"]).orEmpty()
                    out += ImportedSong(
                        ImportParse.cleanTitle(title),
                        ImportParse.cleanArtist(artist.substringBefore("•").trim()),
                        sourceId = r["videoId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    )
                }
                (obj["playlistVideoRenderer"] as? JsonObject)?.let { r ->
                    val title = runsText(r["title"]) ?: simpleText(r["title"]) ?: return@let
                    val artist = runsText(r["shortBylineText"]).orEmpty()
                    out += ImportedSong(
                        ImportParse.cleanTitle(title),
                        ImportParse.cleanArtist(artist),
                        sourceId = r["videoId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    )
                }
            }
            return out.filter { it.title.isNotBlank() }
                .distinctBy { ImportParse.normalize(it.artist + "|" + it.title) }
                .take(200)
        }
    }
}

/** Pagina Shazam -> titolo/artista (OpenGraph). Null se non leggibile. */
suspend fun fetchShazamSong(url: String): ImportedSong? = withContext(Dispatchers.IO) {
    runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", YtMusicClient.UA)
            setRequestProperty("Accept-Language", "it-IT,it;q=0.9")
        }
        if (conn.responseCode !in 200..299) return@runCatching null
        val html = conn.inputStream.bufferedReader().readText().take(300_000)
        ImportParse.parseOgTitle(html)
    }.getOrNull() ?: ImportParse.shazamSlug(url)
}
