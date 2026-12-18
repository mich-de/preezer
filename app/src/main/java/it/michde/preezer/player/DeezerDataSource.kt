package it.michde.preezer.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import it.michde.preezer.data.Blowfish
import it.michde.preezer.data.StripeDecryptor
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * DataSource che apre l'URL CDN di un brano completo Deezer e ne decritta al volo il filtro
 * BF_CBC_STRIPE: ogni chunk da 2048 byte con indice % 3 == 0 è Blowfish-CBC, il resto è in chiaro.
 * Ogni chunk è decifrabile in modo indipendente (chiave fissa derivata da sng_id), quindi lo seek
 * viene allineato al chunk precedente e il decrittatore riparte dal conteggio giusto.
 *
 * L'URI passato a ExoPlayer ha forma `deezer://<trackId>?cdn=<url>`: il DataSource fa da wrapper
 * sull'URL CDN reale, che non deve essere conosciuto dal media source.
 */
@UnstableApi
class DeezerDataSource : BaseDataSource(/* isNetwork = */ true) {

    private var trackId: String = ""
    private var cdnUrl: String = ""
    private var connection: HttpURLConnection? = null
    private var input: InputStream? = null
    private var decryptor: StripeDecryptor? = null
    private var key = ByteArray(16)

    /** Byte chiari dello chunk corrente, in attesa di essere consumati dalla UI. */
    private var plain = ByteArray(0)
    private var plainOffset = 0
    private var streamEnded = false
    private var transferOpen = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        // URL https normali (anteprime, copertine): pass-through senza decrittazione.
        val scheme = dataSpec.uri.scheme
        if (scheme == "http" || scheme == "https") {
            trackId = ""
            cdnUrl = dataSpec.uri.toString()
            key = ByteArray(16)
            decryptor = null
        } else {
            // URI sintetico: deezer://<trackId>?cdn=<urlencoded>
            trackId = dataSpec.uri.host.orEmpty()
            cdnUrl = dataSpec.uri.getQueryParameter("cdn").orEmpty()
            key = Blowfish.deriveKey(trackId)
        }
        android.util.Log.i("PreezerDS", "open trackId='$trackId' cdn='${cdnUrl.take(70)}'")
        if (trackId.isEmpty() && cdnUrl.isEmpty() || cdnUrl.isEmpty()) {
            throw HttpDataSource.HttpDataSourceException(
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        key = Blowfish.deriveKey(trackId)
        try {
            val conn = URL(cdnUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000

            // Allinea lo seek al chunk precedente; i byte residui entro il chunk vengono
            // saltati sul OUTPUT decifrato, non sul grezzo (il chunk va decifrato per intero).
            val aligned = dataSpec.position - (dataSpec.position % Blowfish.CHUNK_SIZE)
            val skipInChunk = (dataSpec.position - aligned).toInt()
            if (aligned > 0) conn.setRequestProperty("Range", "bytes=$aligned-")

            conn.connect()
            connection = conn
            input = conn.inputStream.buffered()
            // Se il server ignora il Range (HTTP 200 invece di 206), salta i byte grezzi.
            if (aligned > 0 && conn.responseCode == 200) {
                var toSkip = aligned
                while (toSkip > 0) {
                    val skipped = input!!.skip(toSkip)
                    if (skipped <= 0) break
                    toSkip -= skipped
                }
                // I byte saltati includevano chunk cifrati → riallinea il decrittatore.
                decryptor = StripeDecryptor(trackId, initialChunkIndex = (aligned / Blowfish.CHUNK_SIZE).toInt())
            } else {
                decryptor = StripeDecryptor(trackId, initialChunkIndex = (aligned / Blowfish.CHUNK_SIZE).toInt())
            }
            plain = ByteArray(0)
            plainOffset = 0
            streamEnded = false
            if (skipInChunk > 0) {
                // Leggi e decifra il primo chunk (avanzando il contatore del decryptor!),
                // scartando i byte precedenti alla posizione richiesta sull'output chiaro.
                val first = readRawChunk()
                if (first != null) {
                    val clr = decryptor!!.feed(first)
                    plain = if (skipInChunk < clr.size) clr.copyOfRange(skipInChunk, clr.size) else ByteArray(0)
                    plainOffset = 0
                }
            }
            transferStarted(dataSpec)
            transferOpen = true
            // Lunghezza reale residua (non LENGTH_UNSET): con lunghezza ignota
            // ExoPlayer resta in caricamento e Android Auto gira all'infinito
            // pur con l'audio in riproduzione; inoltre lo seek resta disabilitato.
            val total = conn.contentLengthLong
            val remaining = when {
                total < 0 -> C.LENGTH_UNSET.toLong()
                conn.responseCode == 206 -> total - skipInChunk
                else -> total - aligned - skipInChunk
            }
            return if (dataSpec.length != C.LENGTH_UNSET.toLong() && remaining > 0) {
                minOf(remaining, dataSpec.length)
            } else {
                remaining
            }
        } catch (e: Exception) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                java.io.IOException(e),
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        // Aggrega più chunk decifrati per chiamata (fino a riempire la richiesta):
        // restituire 2 KB alla volta affamava il loader e teneva il buffering attivo.
        var copied = 0
        while (copied < length) {
            if (plainOffset >= plain.size) {
                if (streamEnded) break
                val chunk = readRawChunk()
                if (chunk == null) {
                    plain = decryptor?.finish() ?: ByteArray(0)
                    streamEnded = true
                    plainOffset = 0
                    if (plain.isEmpty()) break
                } else {
                    // feed() avanza il conteggio chunk (parity % 3) e decifra solo i chunk cifrati.
                    plain = decryptor?.feed(chunk) ?: chunk
                    plainOffset = 0
                    continue
                }
            }
            val toCopy = minOf(length - copied, plain.size - plainOffset)
            System.arraycopy(plain, plainOffset, buffer, offset + copied, toCopy)
            plainOffset += toCopy
            copied += toCopy
        }
        if (copied == 0) return C.RESULT_END_OF_INPUT
        bytesTransferred(copied)
        return copied
    }

    private var uri: Uri? = null

    override fun getUri(): Uri? = uri

    override fun close() {
        try {
            input?.close()
        } catch (_: Exception) {
        } finally {
            input = null
            connection?.disconnect()
            connection = null
            plain = ByteArray(0)
            if (transferOpen) {
                transferOpen = false
                transferEnded()
            }
        }
    }

    /** Legge esattamente 2048 byte (o il resto finale) dallo stream grezzo. */
    private fun readRawChunk(): ByteArray? {
        val stream = input ?: return null
        val size = Blowfish.CHUNK_SIZE
        val buf = ByteArray(size)
        var read = 0
        while (read < size) {
            val n = stream.read(buf, read, size - read)
            if (n < 0) break
            read += n
        }
        return if (read == 0) null else if (read == size) buf else buf.copyOf(read)
    }

    /** Factory per ExoPlayer: il trackId è nell'URI di ogni MediaItem, la factory è una sola. */
    @UnstableApi
    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = DeezerDataSource()
    }
}
