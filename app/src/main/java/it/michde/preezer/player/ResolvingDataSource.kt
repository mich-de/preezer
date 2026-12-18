package it.michde.preezer.player

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import it.michde.preezer.data.DeezerApi
import it.michde.preezer.data.DeezerClient
import it.michde.preezer.data.Track
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Risolve l'URI sintetico `preezer://track/<id>` nello stream vero al momento del
 * caricamento (thread di loading di ExoPlayer, quindi qui è lecito bloccare):
 *
 * 1. brano completo via gw-light ([DeezerClient.resolveStream], richiede ARL valido)
 *    → delega a [DeezerDataSource] con URI `deezer://<id>?cdn=…` (decrittazione al volo);
 * 2. altrimenti anteprima 30 s con URL fresco se quello in cache è scaduto
 *    → delega a [DefaultHttpDataSource] (pass-through https, niente decrittazione).
 *
 * Le risoluzioni sono in cache per qualche minuto: seek e riaperture dello stesso brano
 * non rifanno le chiamate gw-light. Su errore di riproduzione il motore invalida la
 * cache del brano ([Factory.invalidate]) così il prossimo tentativo ri-risolve da zero.
 * L'ARL non passa mai da qui né finisce nei log.
 */
@OptIn(UnstableApi::class)
class ResolvingDataSource(
    private val factory: Factory,
) : DataSource {

    private var delegate: DataSource? = null
    private var uri: Uri? = null
    private val listeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        delegate?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val trackId = dataSpec.uri.lastPathSegment?.toLongOrNull()
            ?: throw IOException("URI brano non valido: ${dataSpec.uri}")
        val resolved = factory.resolve(trackId)
        val inner: DataSource = if (resolved.full) {
            DeezerDataSource()
        } else {
            DefaultHttpDataSource.Factory().createDataSource()
        }
        listeners.forEach(inner::addTransferListener)
        delegate = inner
        return inner.open(dataSpec.buildUpon().setUri(resolved.uri).build())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate?.read(buffer, offset, length)
            ?: throw IOException("DataSource non aperto")

    override fun getUri(): Uri? = uri

    override fun close() {
        try {
            delegate?.close()
        } finally {
            delegate = null
        }
    }

    @OptIn(UnstableApi::class)
    class Factory(
        private val api: DeezerApi,
        private val client: DeezerClient,
        private val trackLookup: (Long) -> Track?,
        private val onResolved: (trackId: Long, full: Boolean) -> Unit,
    ) : DataSource.Factory {

        data class Resolved(val uri: Uri, val full: Boolean, val expiresAtMs: Long)

        private val cache = ConcurrentHashMap<Long, Resolved>()

        override fun createDataSource(): DataSource = ResolvingDataSource(this)

        /** Dimentica la risoluzione in cache (URL CDN/anteprima scaduto o errore). */
        fun invalidate(trackId: Long) {
            cache.remove(trackId)
        }

        internal fun resolve(trackId: Long): Resolved {
            cache[trackId]?.takeIf { it.expiresAtMs > System.currentTimeMillis() }?.let {
                onResolved(trackId, it.full)
                return it
            }
            val resolved = runBlocking { resolveFresh(trackId) }
            if (cache.size > MAX_CACHE) {
                val now = System.currentTimeMillis()
                cache.entries.removeAll { it.value.expiresAtMs <= now }
                if (cache.size > MAX_CACHE) cache.clear()
            }
            cache[trackId] = resolved
            onResolved(trackId, resolved.full)
            return resolved
        }

        private suspend fun resolveFresh(trackId: Long): Resolved {
            // 1. Brano completo (login automatico se c'è un ARL valido).
            val full = runCatching {
                withTimeoutOrNull(8_000) { client.resolveStream(trackId.toString()) }
            }
                .onFailure {
                    android.util.Log.e(
                        "Preezer",
                        "resolveStream fallito id=$trackId: ${it.javaClass.simpleName}: ${it.message}",
                    )
                }
                .getOrNull()
            if (full != null) {
                val uri = "deezer://$trackId?cdn=${URLEncoder.encode(full.cdnUrl, "UTF-8")}".toUri()
                // URL CDN firmati: prudente ri-risolvere dopo qualche minuto.
                return Resolved(uri, full = true, expiresAtMs = System.currentTimeMillis() + FULL_TTL_MS)
            }
            // 2. Fallback: anteprima 30 s, rinnovata se scaduta o sconosciuta.
            val known = trackLookup(trackId)?.preview.orEmpty()
            val url = if (known.isNotBlank() && !PreviewExpiry.isExpired(known)) {
                known
            } else {
                runCatching {
                    withTimeoutOrNull(5_000) { api.freshTrack(trackId).preview }
                }.getOrNull().orEmpty()
            }
            if (url.isBlank()) throw IOException("Nessuno stream disponibile per il brano $trackId")
            val expiry = PreviewExpiry.expiryMs(url)
            return Resolved(
                url.toUri(),
                full = false,
                expiresAtMs = expiry?.minus(30_000) ?: (System.currentTimeMillis() + FULL_TTL_MS),
            )
        }

        private companion object {
            const val FULL_TTL_MS = 4 * 60_000L
            const val MAX_CACHE = 256
        }
    }
}

/** Scadenza degli URL firmati di anteprima (`hdnea=exp=…`). Logica pura, testabile. */
object PreviewExpiry {
    private val EXPIRY = Regex("""exp=(\d+)""")

    /** Istante di scadenza in ms epoch, o null se l'URL non dichiara scadenza. */
    fun expiryMs(url: String): Long? =
        EXPIRY.find(url)?.groupValues?.get(1)?.toLongOrNull()?.times(1000)

    /** `true` se l'URL firmato scade entro 30 s. URL senza scadenza: considerati validi. */
    fun isExpired(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val exp = expiryMs(url) ?: return false
        return exp < nowMs + 30_000
    }
}
