package it.michde.preezer.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Singola parola con finestra temporale per l'effetto sweep karaoke parola-per-parola. */
data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

/** Riga di testo (sincronizzata al millisecondo o statica). */
data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
)

/** Testo completo di un brano, pronto per il rendering Karaoke in tempo reale. */
data class TrackLyrics(
    val lines: List<LyricLine>,
    val synced: Boolean,
    val instrumental: Boolean = false,
    val source: String = "",
)

object LyricsParser {
    private val lrcLineRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordTagRegex = Regex("""<(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?>([^<]+)""")

    private fun toMs(minStr: String, secStr: String, fracStr: String?): Long {
        val m = minStr.toLongOrNull() ?: 0L
        val s = secStr.toLongOrNull() ?: 0L
        val frac = when (fracStr?.length ?: 0) {
            0 -> 0L
            1 -> (fracStr!!.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr!!.toLongOrNull() ?: 0L) * 10L
            else -> fracStr!!.take(3).toLongOrNull() ?: 0L
        }
        return m * 60_000L + s * 1_000L + frac
    }

    /** Estrae testi sincronizzati o plain da `song.getLyrics` di Deezer gw-light. */
    fun parseDeezer(element: JsonElement?): TrackLyrics? {
        val obj = element as? JsonObject ?: return null
        val syncArr = obj["LYRICS_SYNC_JSON"] as? JsonArray
        if (syncArr != null && syncArr.isNotEmpty()) {
            val raw = mutableListOf<Triple<Long, Long?, String>>()
            for (item in syncArr) {
                val o = item as? JsonObject ?: continue
                val line = (o["line"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val msStr = (o["milliseconds"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val durStr = (o["duration"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val tsStr = (o["lrc_timestamp"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val startMs = msStr.toLongOrNull()
                    ?: lrcLineRegex.find(tsStr)?.let {
                        toMs(it.groupValues[1], it.groupValues[2], it.groupValues.getOrNull(3))
                    }
                    ?: continue
                if (line.isEmpty()) continue
                raw += Triple(startMs, durStr.toLongOrNull()?.takeIf { it > 0 }, line)
            }
            if (raw.isNotEmpty()) {
                val sorted = raw.sortedBy { it.first }
                val lines = sorted.mapIndexed { idx, (start, explicitDur, text) ->
                    val nextStart = sorted.getOrNull(idx + 1)?.first ?: (start + 4_500L)
                    val end = if (explicitDur != null) {
                        (start + explicitDur).coerceAtMost(nextStart.coerceAtLeast(start + 300L))
                    } else {
                        (nextStart - 80L).coerceAtLeast(start + 400L)
                    }
                    LyricLine(
                        startMs = start,
                        endMs = end,
                        text = text,
                        words = buildWords(text, start, end),
                    )
                }
                return TrackLyrics(lines = lines, synced = true, source = "Deezer")
            }
        }
        val plain = (obj["LYRICS_TEXT"] as? JsonPrimitive)?.content?.trim().orEmpty()
        return parsePlain(plain, "Deezer")
    }

    /** Analizza formato LRC standard (`[mm:ss.xx]`) ed Enhanced LRC (`<mm:ss.xx>parola`). */
    fun parseLrc(lrc: String, source: String = "LRCLIB"): TrackLyrics? {
        if (lrc.isBlank()) return null
        data class RawEntry(val startMs: Long, val rawBody: String)
        val entries = mutableListOf<RawEntry>()
        for (rawLine in lrc.lineSequence()) {
            val matches = lrcLineRegex.findAll(rawLine).toList()
            if (matches.isEmpty()) continue
            val body = rawLine.substring(matches.last().range.last + 1).trim()
            if (body.isEmpty()) continue
            for (m in matches) {
                val ms = toMs(m.groupValues[1], m.groupValues[2], m.groupValues.getOrNull(3))
                entries += RawEntry(ms, body)
            }
        }
        if (entries.isEmpty()) return null
        val sorted = entries.sortedBy { it.startMs }
        val lines = sorted.mapIndexed { idx, entry ->
            val nextStart = sorted.getOrNull(idx + 1)?.startMs ?: (entry.startMs + 4_500L)
            val lineEnd = (nextStart - 80L).coerceAtLeast(entry.startMs + 450L)
            val wordMatches = wordTagRegex.findAll(entry.rawBody).toList()
            if (wordMatches.isNotEmpty()) {
                val cleanWords = mutableListOf<LyricWord>()
                val sb = StringBuilder()
                wordMatches.forEachIndexed { wIdx, wm ->
                    val wStart = toMs(wm.groupValues[1], wm.groupValues[2], wm.groupValues.getOrNull(3))
                    val nextWStart = wordMatches.getOrNull(wIdx + 1)?.let {
                        toMs(it.groupValues[1], it.groupValues[2], it.groupValues.getOrNull(3))
                    } ?: lineEnd
                    val token = wm.groupValues[4].trim()
                    if (token.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(token)
                        cleanWords += LyricWord(token, wStart, nextWStart.coerceAtLeast(wStart + 80L))
                    }
                }
                val fullText = sb.toString()
                LyricLine(
                    startMs = entry.startMs,
                    endMs = cleanWords.lastOrNull()?.endMs ?: lineEnd,
                    text = fullText,
                    words = cleanWords.ifEmpty { buildWords(fullText, entry.startMs, lineEnd) },
                )
            } else {
                LyricLine(
                    startMs = entry.startMs,
                    endMs = lineEnd,
                    text = entry.rawBody,
                    words = buildWords(entry.rawBody, entry.startMs, lineEnd),
                )
            }
        }
        return TrackLyrics(lines = lines, synced = true, source = source)
    }

    fun parsePlain(plain: String?, source: String = "LRCLIB"): TrackLyrics? {
        val cleaned = plain?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (cleaned.isEmpty()) return null
        return TrackLyrics(
            lines = cleaned.map { LyricLine(startMs = 0L, endMs = 0L, text = it) },
            synced = false,
            source = source,
        )
    }

    /** Distribuisce la durata vocale della riga tra le singole parole in base alla lunghezza sillabica e punteggiatura. */
    fun buildWords(text: String, startMs: Long, endMs: Long): List<LyricWord> {
        val tokens = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val available = (endMs - startMs).coerceAtLeast(350L)
        // Evita che una pausa strumentale lunga a fine riga rallenti innaturalmente l'ultima parola.
        val naturalMax = (text.length * 92L + tokens.size * 65L).coerceAtLeast(1_250L)
        val singSpan = minOf(available, naturalMax)

        val weights = tokens.map { w ->
            val pauseBonus = if (w.endsWith(",") || w.endsWith(".") || w.endsWith("!") || w.endsWith("?")) 2.2f else 0f
            w.length.coerceAtLeast(1) + 1.4f + pauseBonus
        }
        val totalWeight = weights.sum().coerceAtLeast(1f)
        var cursor = startMs
        return tokens.mapIndexed { i, token ->
            val slice = ((weights[i] / totalWeight) * singSpan).toLong().coerceAtLeast(60L)
            val wStart = cursor
            val wEnd = if (i == tokens.lastIndex) (startMs + singSpan).coerceAtLeast(wStart + 60L) else (wStart + slice)
            cursor = wEnd
            LyricWord(token, wStart, wEnd)
        }
    }

    /** Indice della riga attiva al tempo [positionMs] (-1 durante l'intro prima della prima riga). */
    fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}

/** Risolve e mette in cache i testi sincronizzati (prima Deezer gw-light, poi LRCLIB pubblico). */
class LyricsRepository(private val deezerClient: DeezerClient) {
    @Serializable
    private data class LrcLibEntry(
        val trackName: String = "",
        val artistName: String = "",
        val albumName: String = "",
        val duration: Double = 0.0,
        val instrumental: Boolean = false,
        val plainLyrics: String? = null,
        val syncedLyrics: String? = null,
    )

    private val json = DeezerJson.json
    private val cache = ConcurrentHashMap<Long, TrackLyrics>()
    private val missing = ConcurrentHashMap.newKeySet<Long>()

    private val http by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 10_000
                connectTimeoutMillis = 6_000
                socketTimeoutMillis = 8_000
            }
        }
    }

    fun cached(trackId: Long): TrackLyrics? = cache[trackId]

    suspend fun getLyrics(track: Track): TrackLyrics? {
        cache[track.id]?.let { return it }
        if (track.id in missing) return null

        // 1. Prova Deezer gw-light (se ha già i timestamp sincronizzati è perfetto).
        val deezer = LyricsParser.parseDeezer(deezerClient.songLyricsJson(track.id))
        if (deezer != null && deezer.synced) {
            cache[track.id] = deezer
            return deezer
        }

        // 2. Prova LRCLIB (gratuito, funziona anche senza ARL e spesso ha syncedLyrics LRC).
        val lrcLib = fetchFromLrcLib(track)
        val chosen = when {
            lrcLib != null && lrcLib.synced -> lrcLib
            deezer != null -> deezer
            else -> lrcLib
        }
        if (chosen != null) {
            cache[track.id] = chosen
        } else {
            missing += track.id
        }
        return chosen
    }

    private suspend fun fetchFromLrcLib(track: Track): TrackLyrics? = runCatching {
        val title = track.displayTitle.trim()
        val artist = track.artist?.name?.trim().orEmpty()
        if (title.isEmpty()) return null

        val response = http.get("https://lrclib.net/api/search") {
            header("User-Agent", "Preezer Android (https://github.com/mich-de/preezer)")
            parameter("track_name", title)
            if (artist.isNotEmpty()) parameter("artist_name", artist)
        }
        val entries: List<LrcLibEntry> = if (response.status.isSuccess()) {
            runCatching { json.decodeFromString<List<LrcLibEntry>>(response.bodyAsText()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }.ifEmpty {
            // Fallback query libera se track_name + artist_name era troppo specifico (es. feat./remaster).
            val cleanTitle = title.replace(Regex("""\s*\([^)]*\)\s*"""), " ").trim()
            val q = "$artist $cleanTitle".trim()
            val r2 = http.get("https://lrclib.net/api/search") {
                header("User-Agent", "Preezer Android (https://github.com/mich-de/preezer)")
                parameter("q", q)
            }
            if (r2.status.isSuccess()) {
                runCatching { json.decodeFromString<List<LrcLibEntry>>(r2.bodyAsText()) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }
        if (entries.isEmpty()) return null

        val normTitle = ImportParse.normalize(title)
        val normArtist = ImportParse.normalize(artist)
        val best = entries.maxByOrNull { e ->
            var score = 0
            val et = ImportParse.normalize(e.trackName)
            val ea = ImportParse.normalize(e.artistName)
            if (et == normTitle) score += 12 else if (et.contains(normTitle) || normTitle.contains(et)) score += 6
            if (normArtist.isNotEmpty() && (ea == normArtist || ea.contains(normArtist) || normArtist.contains(ea))) score += 10
            if (!e.syncedLyrics.isNullOrBlank()) score += 15
            else if (!e.plainLyrics.isNullOrBlank()) score += 4
            if (track.duration > 0 && e.duration > 0) {
                val diff = abs(e.duration - track.duration)
                when {
                    diff <= 3.0 -> score += 8
                    diff <= 8.0 -> score += 4
                    diff > 25.0 -> score -= 8
                }
            }
            score
        } ?: return null

        when {
            !best.syncedLyrics.isNullOrBlank() -> LyricsParser.parseLrc(best.syncedLyrics)
            best.instrumental -> TrackLyrics(emptyList(), synced = false, instrumental = true, source = "LRCLIB")
            !best.plainLyrics.isNullOrBlank() -> LyricsParser.parsePlain(best.plainLyrics)
            else -> null
        }
    }.getOrNull()
}
