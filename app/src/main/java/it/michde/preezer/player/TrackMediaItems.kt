package it.michde.preezer.player

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import it.michde.preezer.data.Track

/**
 * Conversione Track → MediaItem per ExoPlayer, notifica, lock screen e Android Auto.
 *
 * L'URI è sintetico (`preezer://track/<id>`): lo stream vero (brano completo decrittato
 * o anteprima 30 s) viene risolto al momento del caricamento da [ResolvingDataSource],
 * così la coda è la playlist nativa di ExoPlayer e next/prev/shuffle/repeat, controlli
 * al volante e resumption funzionano senza codice speciale.
 */
fun Track.streamUri(): Uri = "preezer://track/$id".toUri()

// Copertina media (250px), non XL (1000px): Android Auto la scarica per ogni
// voce di lista e per il now playing; l'XL teneva lo schermo in caricamento.
fun Track.artworkUri(): Uri? = (album?.coverMedium ?: album?.coverXl)
    ?.takeIf { it.isNotBlank() }?.toUri()

fun Track.toMediaMetadata(browsable: Boolean = false): MediaMetadata =
    MediaMetadata.Builder()
        .setTitle(displayTitle)
        .setArtist(artist?.name?.takeIf { it.isNotBlank() })
        .setAlbumTitle(album?.title?.takeIf { it.isNotBlank() })
        .setAlbumArtist(artist?.name?.takeIf { it.isNotBlank() })
        .setArtworkUri(artworkUri())
        .setDurationMs(if (duration > 0) duration * 1000L else null)
        .setIsBrowsable(browsable)
        .setIsPlayable(!browsable)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .build()

/** MediaItem di coda: mediaId = trackId nudo, URI sintetico risolto al caricamento. */
fun Track.toQueueMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(MediaIds.queueTrack(id))
        .setUri(streamUri())
        .setMediaMetadata(toMediaMetadata())
        .build()

/** MediaItem sfogliabile in auto: il mediaId porta il contesto lista per ricostruire la coda. */
fun Track.toBrowseMediaItem(context: String): MediaItem =
    MediaItem.Builder()
        .setMediaId(MediaIds.track(context, id))
        .setUri(streamUri())
        .setMediaMetadata(toMediaMetadata())
        .build()

/** Voce sfogliabile non riproducibile (sezione, playlist, radio, genere). */
fun browsableItem(
    mediaId: String,
    title: String,
    subtitle: String? = null,
    artworkUri: String? = null,
): MediaItem =
    MediaItem.Builder()
        .setMediaId(mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle?.takeIf { it.isNotBlank() })
                .setArtworkUri(artworkUri?.takeIf { it.isNotBlank() }?.toUri())
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build(),
        )
        .build()
