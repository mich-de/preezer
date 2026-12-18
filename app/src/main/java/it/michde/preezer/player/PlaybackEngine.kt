package it.michde.preezer.player

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import it.michde.preezer.data.DeezerApi
import it.michde.preezer.data.DeezerClient
import it.michde.preezer.data.Track
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.random.Random

/**
 * Motore di riproduzione unico del processo: un solo ExoPlayer condiviso da UI telefono
 * (via AppViewModel) e da [PlaybackService] (MediaLibrarySession per Android Auto,
 * notifica e lock screen). Niente due player in conflitto, niente stato duplicato.
 *
 * La coda è la playlist nativa di ExoPlayer: un MediaItem per brano con URI sintetico
 * `preezer://track/<id>` e metadata completi; lo stream vero (completo decrittato o
 * anteprima 30 s) lo risolve [ResolvingDataSource] al caricamento. Così next/prev,
 * shuffle, repeat, comandi auto/volante e resumption sono quelli nativi di Media3.
 *
 * Lo stato esposto alla UI (queue/index/current/isPlaying/…) è lo stesso di prima,
 * sincronizzato dal listener del player: vale anche quando il comando arriva dall'auto.
 * Va usato dal main thread, come ExoPlayer.
 */
@OptIn(UnstableApi::class)
class PlaybackEngine private constructor(context: Context) {

    private val appContext = context.applicationContext

    val api = DeezerApi()
    val client = DeezerClient()

    private val prefs = appContext.getSharedPreferences("preezer", Context.MODE_PRIVATE)
    private val playbackPrefs =
        appContext.getSharedPreferences("preezer_playback", Context.MODE_PRIVATE)

    /** Brani noti per id: servono al resolver (anteprima) e a ricostruire la coda. */
    private val registry = ConcurrentHashMap<Long, Track>()

    /** Ultimo esito di risoluzione per brano (completo vs anteprima). */
    private val resolvedFull = ConcurrentHashMap<Long, Boolean>()

    private val mainHandler = Handler(Looper.getMainLooper())

    private val dataSourceFactory = ResolvingDataSource.Factory(
        api = api,
        client = client,
        trackLookup = { registry[it] },
        onResolved = { trackId, full ->
            // Callback dal thread di loading di ExoPlayer: lo stato Compose va aggiornato sul main.
            if (resolvedFull.size > MAX_CACHE) resolvedFull.clear()
            resolvedFull[trackId] = full
            mainHandler.post { if (current?.id == trackId) isFullTrack = full }
        },
    )

    val exo: ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        // Buffer corti: con lo stream decrittato al volo il default (50 s) teneva
        // il player in BUFFERING a lungo e Android Auto mostrava lo spinner
        // anche con l'audio già in riproduzione.
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
                .setTargetBufferBytes(8 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build(),
        )
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()

    /** true quando il brano corrente sta suonando completo (non anteprima 30 s). */
    var isFullTrack by mutableStateOf(false)
        private set

    var queue by mutableStateOf<List<Track>>(emptyList())
        private set
    var index by mutableIntStateOf(-1)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isBuffering by mutableStateOf(false)
        private set

    /** Shuffle nativo ExoPlayer; il setter lo applica subito (anche da auto). */
    private val shuffleState = mutableStateOf(false)
    var shuffle: Boolean
        get() = shuffleState.value
        set(value) {
            shuffleState.value = value
            exo.shuffleModeEnabled = value
        }

    /** Ripete all'infinito il brano corrente; il setter applica subito la modalità. */
    private val repeatOneState = mutableStateOf(false)
    var repeatOne: Boolean
        get() = repeatOneState.value
        set(value) {
            repeatOneState.value = value
            exo.repeatMode = if (value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }

    val current: Track? get() = queue.getOrNull(index)

    /** Posizione salvata per la resumption (processo riavviato, coda non ancora caricata). */
    private var restoredPositionMs: Long = 0L

    private var consecutiveErrors = 0

    init {
        client.setArl(prefs.getString("arl", "").orEmpty())
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) persist()
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) consecutiveErrors = 0
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncIndexFromPlayer()
                isFullTrack = current?.id?.let { resolvedFull[it] } ?: false
                persist()
            }

            override fun onShuffleModeEnabledChanged(enabled: Boolean) {
                shuffleState.value = enabled
            }

            override fun onRepeatModeChanged(mode: Int) {
                repeatOneState.value = mode == Player.REPEAT_MODE_ONE
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) persist()
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e("Preezer", "errore riproduzione: ${error.errorCodeName} ${error.message}")
                // URL scaduto o stream guasto: dimentica la risoluzione e salta al
                // prossimo brano, senza loop infinito se falliscono tutti.
                current?.id?.let { dataSourceFactory.invalidate(it) }
                consecutiveErrors++
                val canSkip = consecutiveErrors < queue.size &&
                    (exo.hasNextMediaItem() || exo.shuffleModeEnabled)
                if (canSkip) {
                    exo.seekToNextMediaItem()
                    exo.prepare()
                    exo.play()
                } else {
                    exo.pause()
                }
            }
        })
        restorePersistedQueue()
    }

    // --- Comandi UI (stessa API di prima) -------------------------------------

    fun play(tracks: List<Track>, start: Int) {
        val readable = tracks.filter { it.readable }
        if (readable.isEmpty()) return
        val startId = tracks.getOrNull(start)?.id
        val startIndex = readable.indexOfFirst { it.id == startId }.takeIf { it >= 0 } ?: 0
        setQueue(readable, startIndex)
        exo.setMediaItems(readable.map { it.toQueueMediaItem() }, startIndex, 0L)
        exo.prepare()
        exo.play()
        startService()
    }

    /** Avvia un mix: shuffle attivo e partenza da un brano casuale della lista. */
    fun playMix(tracks: List<Track>) {
        val readable = tracks.filter { it.readable }
        if (readable.isEmpty()) return
        shuffle = true
        play(readable, Random.nextInt(readable.size))
    }

    /**
     * Inserisce [track] subito dopo il brano corrente nella coda (o avvia la riproduzione se vuota).
     * @return true se il brano è stato aggiunto/avviato.
     */
    fun enqueueNext(track: Track): Boolean {
        if (!track.readable) return false
        if (queue.isEmpty()) {
            play(listOf(track), 0)
            return true
        }
        registerTracks(listOf(track))
        val insertAt = (index + 1).coerceIn(0, queue.size)
        queue = queue.toMutableList().apply { add(insertAt, track) }
        if (exo.mediaItemCount > 0) {
            val exoIndex = (exo.currentMediaItemIndex + 1).coerceIn(0, exo.mediaItemCount)
            exo.addMediaItem(exoIndex, track.toQueueMediaItem())
        }
        persist()
        return true
    }

    fun toggle() {
        when {
            exo.isPlaying -> exo.pause()
            exo.mediaItemCount > 0 -> {
                if (exo.playbackState == Player.STATE_IDLE ||
                    exo.playbackState == Player.STATE_ENDED
                ) {
                    exo.prepare()
                }
                exo.play()
                startService()
            }
            queue.isNotEmpty() -> {
                // Coda ripristinata dopo riavvio processo: caricala ora.
                exo.setMediaItems(
                    queue.map { it.toQueueMediaItem() },
                    index.coerceIn(queue.indices),
                    restoredPositionMs,
                )
                exo.prepare()
                exo.play()
                startService()
            }
        }
    }

    fun next() {
        if (exo.mediaItemCount == 0) return
        exo.seekToNextMediaItem()
        if (exo.playbackState == Player.STATE_ENDED) exo.prepare()
    }

    fun previous() {
        if (exo.mediaItemCount == 0) return
        if (exo.currentPosition > 3_000) exo.seekTo(0) else exo.seekToPreviousMediaItem()
    }

    fun pause() = exo.pause()

    /** Posizione in ms del brano corrente. */
    fun positionMs(): Long =
        if (exo.mediaItemCount > 0) exo.currentPosition else restoredPositionMs

    /** Durata in ms del brano corrente, 0 se ancora sconosciuta. */
    fun durationMs(): Long = if (exo.duration > 0) exo.duration else 0L

    fun seekTo(ms: Long) = exo.seekTo(ms)

    /** Avanzamento 0..1 del brano corrente, letto a polling dalla UI. */
    fun progress(): Float {
        val duration = exo.duration
        return if (duration > 0) {
            (exo.currentPosition.toFloat() / duration).coerceIn(0f, 1f)
        } else {
            0f
        }
    }

    // --- Integrazione servizio / Android Auto ---------------------------------

    /** Registra brani noti (browse/search) per resolver e ricostruzione coda. */
    fun registerTracks(tracks: List<Track>) {
        if (registry.size > MAX_CACHE) registry.clear()
        tracks.forEach { registry[it.id] = it }
    }

    fun trackById(id: Long): Track? = registry[id]

    /**
     * Imposta la coda logica senza toccare il player: la sessione Media3 caricherà
     * i MediaItem restituiti. Usato quando l'utente tocca un brano in auto.
     */
    fun adoptQueue(tracks: List<Track>, startTrackId: Long?): Pair<List<MediaItem>, Int> {
        val readable = tracks.filter { it.readable }
        val start = readable.indexOfFirst { it.id == startTrackId }.takeIf { it >= 0 } ?: 0
        setQueue(readable, start)
        return readable.map { it.toQueueMediaItem() } to start
    }

    /** Accoda brani alla coda logica (addMediaItems dalla sessione). */
    fun appendToQueue(tracks: List<Track>): List<MediaItem> {
        val readable = tracks.filter { it.readable }
        registerTracks(readable)
        queue = queue + readable
        return readable.map { it.toQueueMediaItem() }
    }

    /**
     * Dati per la playback resumption: coda, indice e posizione salvati.
     * @return null se non c'è nulla da riprendere.
     */
    fun resumption(): Triple<List<MediaItem>, Int, Long>? {
        if (queue.isEmpty()) return null
        val start = index.coerceIn(queue.indices)
        val position = if (exo.mediaItemCount > 0) exo.currentPosition else restoredPositionMs
        return Triple(queue.map { it.toQueueMediaItem() }, start, position)
    }

    /** Salva coda/indice/posizione per resumption e riavvio processo. */
    fun persist() {
        if (queue.isEmpty()) return
        val position = if (exo.mediaItemCount > 0) exo.currentPosition else restoredPositionMs
        runCatching {
            playbackPrefs.edit()
                .putString(KEY_QUEUE, json.encodeToString(ListSerializer(Track.serializer()), queue))
                .putInt(KEY_INDEX, index)
                .putLong(KEY_POSITION, position)
                .putBoolean(KEY_SHUFFLE, shuffle)
                .putBoolean(KEY_REPEAT_ONE, repeatOne)
                .apply()
        }
    }

    // --- Interni ----------------------------------------------------------------

    private fun setQueue(tracks: List<Track>, startIndex: Int) {
        registerTracks(tracks)
        queue = tracks
        index = startIndex
        restoredPositionMs = 0L
        consecutiveErrors = 0
        isFullTrack = tracks.getOrNull(startIndex)?.id?.let { resolvedFull[it] } ?: false
    }

    /** Allinea indice (e coda, se la timeline è cambiata fuori dal nostro controllo). */
    private fun syncIndexFromPlayer() {
        if (exo.mediaItemCount != queue.size) {
            val rebuilt = (0 until exo.mediaItemCount).mapNotNull { i ->
                exo.getMediaItemAt(i).mediaId.toLongOrNull()?.let { registry[it] }
            }
            if (rebuilt.size == exo.mediaItemCount) queue = rebuilt
        }
        index = exo.currentMediaItemIndex
    }

    private fun restorePersistedQueue() {
        runCatching {
            val raw = playbackPrefs.getString(KEY_QUEUE, null) ?: return
            val tracks = json.decodeFromString(ListSerializer(Track.serializer()), raw)
                .filter { it.readable }
            if (tracks.isEmpty()) return
            registerTracks(tracks)
            queue = tracks
            index = playbackPrefs.getInt(KEY_INDEX, 0).coerceIn(tracks.indices)
            restoredPositionMs = playbackPrefs.getLong(KEY_POSITION, 0L)
            shuffle = playbackPrefs.getBoolean(KEY_SHUFFLE, false)
            repeatOne = playbackPrefs.getBoolean(KEY_REPEAT_ONE, false)
        }
    }

    /**
     * Avvia il servizio in foreground: la notifica media la posta Media3 appena il
     * player è in buffering/playing. Da Android Auto il servizio è già bindato dal
     * sistema, qui serve per la riproduzione avviata dal telefono.
     */
    private fun startService() {
        runCatching {
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, PlaybackService::class.java),
            )
        }.onFailure {
            android.util.Log.e("Preezer", "avvio servizio fallito: ${it.message}")
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val MAX_CACHE = 3000
        private const val KEY_QUEUE = "queue"
        private const val KEY_INDEX = "index"
        private const val KEY_POSITION = "position_ms"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_REPEAT_ONE = "repeat_one"

        @Volatile
        private var instance: PlaybackEngine? = null

        /** Istanza unica di processo, condivisa da UI e servizio. */
        fun get(context: Context): PlaybackEngine =
            instance ?: synchronized(this) {
                instance ?: PlaybackEngine(context).also { instance = it }
            }
    }
}
