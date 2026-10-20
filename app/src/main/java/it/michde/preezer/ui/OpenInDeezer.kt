package it.michde.preezer.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri

/** Tipi di contenuto riconosciuti dai deep link dell'app Deezer. */
enum class DeezerLink(val path: String) { Track("track"), Album("album"), Artist("artist"), Playlist("playlist") }

/**
 * Passa l'ascolto completo all'app Deezer ufficiale (che usa l'account dell'utente).
 * Ordine: link https indirizzato al pacchetto Deezer → schema `deezer://` → qualsiasi app che apre il link.
 */
fun openInDeezer(context: Context, type: DeezerLink, id: Long) {
    val web = "https://www.deezer.com/${type.path}/$id"
    val attempts = listOf(
        Intent(Intent.ACTION_VIEW, web.toUri()).setPackage("deezer.android.app"),
        Intent(Intent.ACTION_VIEW, "deezer://www.deezer.com/${type.path}/$id".toUri()),
        Intent(Intent.ACTION_VIEW, web.toUri()),
    )
    for (intent in attempts) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            // provo il successivo
        }
    }
    Toast.makeText(context, "Installa l'app Deezer per l'ascolto completo", Toast.LENGTH_LONG).show()
}
