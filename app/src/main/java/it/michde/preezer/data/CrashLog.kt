package it.michde.preezer.data

import android.content.Context
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * Salva l'ultimo crash non gestito in `filesDir/crash/last_crash.txt`.
 * Alla riapertura l'app mostra i dettagli all'utente (che può copiarli) e poi cancella il file.
 * Tutte le operazioni sono best-effort: se il disco non risponde, il crash originale prosegue.
 */
object CrashLog {
    private const val MAX_CHARS = 64_000

    private fun dir(context: Context) = File(context.filesDir, "crash")

    private fun file(context: Context) = File(dir(context), "last_crash.txt")

    fun record(context: Context, thread: Thread, error: Throwable) {
        runCatching {
            val text = buildString {
                append("Data: ").append(DateFormat.getDateTimeInstance().format(Date())).append('\n')
                append("Thread: ").append(thread.name).append('\n')
                append(error.stackTraceToString())
            }
            dir(context).mkdirs()
            file(context).writeText(text.take(MAX_CHARS))
        }
    }

    fun read(context: Context): String? = runCatching {
        file(context).takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}
