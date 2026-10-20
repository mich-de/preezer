package it.michde.preezer.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import it.michde.preezer.data.DeezerApi
import it.michde.preezer.data.DeezerClient
import it.michde.preezer.data.Track
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Coda di brani. Con un ARL valido riproduce il brano completo (stream decrittato al volo da
 * [DeezerDataSource]), altrimenti ricade sull'anteprima da 30 s. Gli URL di anteprima scadono dopo
 * circa 15 minuti, quindi prima di riprodurre un brano scaduto (o dopo un errore di rete) rileggo
 * la traccia per avere un URL nuovo. Va usato dal main thread, come ExoPlayer.
 */
class PreviewPlayer(
    context: Context,
    private val api: DeezerApi,
    private val client: DeezerClient,
    private val scope: CoroutineScope,
) {

    private val exo = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, DeezerDataSource.Factory())))
        .build()

    /** true quando l'ultimo caricamento ha usato il brano completo. */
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

    /** Con lo shuffle attivo [next] salta a un indice casuale diverso dal corrente. */
    var shuffle by mutableStateOf(false)

    /** Ripete all'infinito il brano corrente; il setter applica subito la modalità a ExoPlayer. */
    private val repeatOneState = mutableStateOf(false)
    var repeatOne: Boolean
        get() = repeatOneState.value
        set(value) {
            repeatOneState.value = value
            exo.repeatMode = if (value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }

    val current: Track? get() = queue.getOrNull(index)

    private var loadJob: Job? = null
    private var retriedCurrent = false

    init {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) skip(1)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!retriedCurrent) {
                    retriedCurrent = true
                    load(index, refresh = true)
                } else {
                    skip(1)
                }
            }
        })
    }

    fun play(tracks: List<Track>, start: Int) {
        if (tracks.isEmpty()) return
        queue = tracks
        load(start.coerceIn(tracks.indices))
    }

    fun toggle() {
        when {
            exo.isPlaying -> exo.pause()
            exo.playbackState == Player.STATE_READY -> exo.play()
            index in queue.indices -> load(index)
        }
    }

    fun next() = skip(1)

    fun previous() {
        if (exo.currentPosition > 3_000) exo.seekTo(0) else skip(-1)
    }

    fun pause() = exo.pause()

    /** Posizione in ms del brano corrente. */
    fun positionMs(): Long = exo.currentPosition

    /** Durata in ms del brano corrente, 0 se ancora sconosciuta. */
    fun durationMs(): Long = if (exo.duration > 0) exo.duration else 0L

    fun seekTo(ms: Long) = exo.seekTo(ms)

    /** Avanzamento 0..1 del brano corrente, letto a polling dalla UI. */
    fun progress(): Float {
        val duration = exo.duration
        return if (duration > 0) (exo.currentPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
    }

    fun release() {
        loadJob?.cancel()
        exo.release()
    }

    private fun skip(delta: Int) {
        // Con lo shuffle avanti scelgo un indice casuale diverso da quello corrente.
        val target = if (delta > 0 && shuffle && queue.size > 1) {
            generateSequence { Random.nextInt(queue.size) }.first { it != index }
        } else {
            index + delta
        }
        if (target in queue.indices) {
            load(target)
        } else {
            exo.stop()
            isPlaying = false
        }
    }

    private fun load(i: Int, refresh: Boolean = false) {
        loadJob?.cancel()
        if (!refresh) retriedCurrent = false
        index = i
        val track = queue[i]
        if (!track.readable) {
            skip(1)
            return
        }
        loadJob = scope.launch {
            // 1. Provo il brano completo (richiede ARL valido).
            val full = if (client.loggedIn || client.login()) {
                runCatching { client.resolveStream(track.id.toString()) }
                    .onFailure { android.util.Log.e("Preezer", "resolveStream fallito: ${it.javaClass.simpleName}: ${it.message}") }
                    .getOrNull()
            } else {
                android.util.Log.e("Preezer", "login fallito: ${client.lastError}")
                null
            }

            if (index != i) return@launch
            if (full != null) {
                isFullTrack = true
                val mediaItem = MediaItem.fromUri("deezer://${track.id}?cdn=${java.net.URLEncoder.encode(full.cdnUrl, "UTF-8")}")
                exo.setMediaSource(
                    ProgressiveMediaSource.Factory(DeezerDataSource.Factory())
                        .createMediaSource(mediaItem),
                )
                exo.prepare()
                exo.play()
                return@launch
            }

            // 2. Fallback: anteprima da 30 s.
            isFullTrack = false
            val url = if (refresh || track.preview.isBlank() || isExpired(track.preview)) {
                runCatching { api.freshTrack(track.id).preview }.getOrDefault("")
            } else {
                track.preview
            }
            if (index != i) return@launch
            if (url.isBlank()) {
                skip(1)
                return@launch
            }
            exo.setMediaItem(MediaItem.fromUri(url))
            exo.prepare()
            exo.play()
        }
    }

    companion object {
        private val EXPIRY = Regex("exp=(\\d+)")

        /** `true` se l'URL firmato scade entro 30 s. URL senza scadenza: considerati validi. */
        fun isExpired(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
            val exp = EXPIRY.find(url)?.groupValues?.get(1)?.toLongOrNull() ?: return false
            return exp * 1000 < nowMs + 30_000
        }
    }
}
