package it.michde.preezer.data

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Decrittazione del filtro "BF_CBC_STRIPE" dei file Deezer: stream di chunk da 2048 byte,
 * di cui solo ogni terzo (indice % 3 == 0) è cifrato con Blowfish-CBC; gli altri passano in chiaro.
 */
object Blowfish {
    const val CHUNK_SIZE = 2048
    private val SECRET = "g4el58wc0zvf9na1".toByteArray()
    private val IV = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)

    fun deriveKey(trackId: String): ByteArray {
        val md5 = MessageDigest.getInstance("MD5").digest(trackId.toByteArray())
        val hex = md5.joinToString("") { "%02x".format(it) }
        val key = ByteArray(16)
        for (i in 0 until 16) {
            key[i] = (hex[i].code xor hex[i + 16].code xor SECRET[i].toInt()).toByte()
        }
        return key
    }

    fun decryptChunk(encrypted: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("Blowfish/CBC/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "Blowfish"), IvParameterSpec(IV))
        return cipher.doFinal(encrypted)
    }

    /** true se il chunk all'indice [chunkIndex] è cifrato. */
    fun isEncryptedChunk(chunkIndex: Int): Boolean = chunkIndex % 3 == 0
}

/**
 * Decrittatore sequenziale: alimentato con byte grezzi restituisce i byte chiari.
 * Usato sia per il download completo sia per lo streaming via [it.michde.preezer.player.DeezerDataSource].
 */
class StripeDecryptor(trackId: String, initialChunkIndex: Int = 0) {
    private val key = Blowfish.deriveKey(trackId)
    private var chunkIndex = initialChunkIndex
    private var buf = ByteArray(0)

    val nextChunkIndex: Int get() = chunkIndex

    fun feed(data: ByteArray): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        var offset = 0

        while (offset < data.size) {
            val need = Blowfish.CHUNK_SIZE - buf.size
            val take = minOf(need, data.size - offset)
            buf += data.copyOfRange(offset, offset + take)
            offset += take

            if (buf.size == Blowfish.CHUNK_SIZE) {
                output.write(
                    if (Blowfish.isEncryptedChunk(chunkIndex)) Blowfish.decryptChunk(buf, key) else buf
                )
                chunkIndex++
                buf = ByteArray(0)
            }
        }

        return output.toByteArray()
    }

    /** Byte chiari parziali dello chunk incompleto. */
    fun finish(): ByteArray {
        val result = buf
        buf = ByteArray(0)
        return result
    }
}
