package it.michde.preezer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.michde.preezer.data.Artist
import kotlinx.coroutines.delay

/** Player a schermo intero stile Deezer: copertina grande, seek, trasporto, shuffle e ripeti. */
@Composable
fun PlayerScreen(
    vm: AppViewModel,
    onCollapse: () -> Unit,
    onOpen: (DeezerLink, Long) -> Unit,
    onArtist: (Artist) -> Unit,
) {
    val track = vm.player.current ?: return
    var pos by remember { mutableLongStateOf(vm.player.positionMs()) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }

    // Posizione a polling; l'ultima lettura prima del break copre pause e seek.
    LaunchedEffect(vm.player.isPlaying, track.id) {
        while (true) {
            pos = vm.player.positionMs()
            if (!vm.player.isPlaying) break
            delay(250)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
                        Color.Transparent,
                        Color.Transparent,
                    ),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        // Riga in alto: riduci + etichetta "Brano" e album.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onCollapse) {
                Icon(Icons.ChevronDown, contentDescription = "Riduci", modifier = Modifier.size(28.dp))
            }
            Column(
                Modifier.weight(1f).padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Brano",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    track.album?.title?.takeIf { it.isNotBlank() } ?: track.artist?.name.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.size(48.dp)) // bilancia l'IconButton a sinistra
        }

        // Copertina quadrata: si adatta allo spazio verticale rimasto, così i controlli non si schiacciano.
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Artwork(
                track.album?.coverXl ?: track.album?.coverMedium,
                Modifier.widthIn(max = 360.dp).aspectRatio(1f),
                RoundedCornerShape(16.dp),
            )
        }

        Spacer(Modifier.height(8.dp))
        // Cuore, download e apertura in Deezer: cerchi outline.
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlineCircle {
                IconButton(onClick = { vm.toggleFavorite(track) }, modifier = Modifier.size(56.dp)) {
                    val favorite = track.id in vm.favoriteIds
                    Icon(
                        Icons.Heart,
                        contentDescription = if (favorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                        tint = if (favorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            OutlineCircle {
                IconButton(onClick = { vm.download(track) }, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Download,
                        contentDescription = "Scarica",
                        tint = if (track.id in vm.downloadedIds) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            OutlineCircle {
                IconButton(onClick = { onOpen(DeezerLink.Track, track.id) }, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.OpenExternal,
                        contentDescription = "Apri in Deezer",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }

        // Seek: tempi ai lati, slider 0..1.
        val duration = vm.player.durationMs()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                formatDuration((pos / 1000).toInt()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                formatDuration((duration / 1000).toInt()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            // Mentre trascino mostro il valore locale, così il polling non fa scattare lo slider.
            value = when {
                dragging -> dragValue
                duration > 0 -> (pos.toFloat() / duration).coerceIn(0f, 1f)
                else -> 0f
            },
            onValueChange = { v ->
                dragValue = v
                dragging = true
                if (duration > 0) vm.player.seekTo((v * duration).toLong())
            },
            onValueChangeFinished = { dragging = false },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )

        Spacer(Modifier.height(8.dp))
        Text(
            track.displayTitle,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        val artist = track.artist
        if (artist != null) {
            Text(
                artist.name,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onArtist(artist) }
                    .padding(vertical = 2.dp),
            )
        } else {
            Text(
                track.album?.title.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Trasporto: ripeti, precedente, play grande, successivo, shuffle.
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.player.repeatOne = !vm.player.repeatOne }, modifier = Modifier.size(52.dp)) {
                Icon(
                    Icons.Repeat,
                    contentDescription = "Ripeti",
                    tint = if (vm.player.repeatOne) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(28.dp),
                )
            }
            IconButton(onClick = { vm.player.previous() }, modifier = Modifier.size(56.dp)) {
                Icon(
                    Icons.Previous,
                    contentDescription = "Precedente",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(36.dp),
                )
            }
            Surface(
                onClick = { vm.player.toggle() },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(72.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (vm.player.isBuffering) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(32.dp),
                        )
                    } else {
                        Icon(
                            if (vm.player.isPlaying) Icons.Pause else Icons.Play,
                            contentDescription = "Riproduci o metti in pausa",
                            tint = Color.White,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
            }
            IconButton(onClick = { vm.player.next() }, modifier = Modifier.size(56.dp)) {
                Icon(
                    Icons.Next,
                    contentDescription = "Successivo",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(36.dp),
                )
            }
            IconButton(onClick = { vm.player.shuffle = !vm.player.shuffle }, modifier = Modifier.size(52.dp)) {
                Icon(
                    Icons.Shuffle,
                    contentDescription = "Casuale",
                    tint = if (vm.player.shuffle) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            if (vm.player.isFullTrack) "Brano completo" else "Anteprima 30 s",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Cerchio con bordo sottile attorno a un'icona azione. */
@Composable
private fun OutlineCircle(content: @Composable () -> Unit) {
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        content()
    }
}
