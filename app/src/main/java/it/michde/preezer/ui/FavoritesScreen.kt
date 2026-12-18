package it.michde.preezer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Schermata "Preferiti": brani salvati su Deezer, con mix casuale e lista completa. */
@Composable
fun FavoritesScreen(actions: Actions) {
    Loader(
        "favorites",
        load = {
            val ids = actions.vm.favoriteIds.toList()
            if (ids.isEmpty()) {
                emptyList()
            } else {
                actions.vm.api.tracksByIds(ids).sortedBy { it.title.lowercase() }.take(200)
            }
        },
        onRefreshExtra = {
            if (actions.vm.arl.isNotEmpty()) actions.vm.refreshLibraryNow()
        },
    ) { tracks ->
        if (tracks.isEmpty()) {
            LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
                item {
                    Centered {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "Nessun preferito ancora",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                "Tocca il cuore o scorri a sinistra su un brano per salvarlo qui.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            return@Loader
        }
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                DetailHeader(
                    image = tracks.first().album?.coverXl ?: tracks.first().album?.coverMedium,
                    title = "Preferiti",
                    subtitle = if (tracks.size == 1) "1 brano" else "${formatCount(tracks.size)} brani",
                    onPlayAll = { actions.vm.player.play(tracks, 0) },
                    onOpen = null,
                    onMix = { actions.vm.player.playMix(tracks) },
                )
            }
            trackItems(tracks, actions.vm, actions.openTrack, onArtist = { actions.artist(it) })
            item { Attribution() }
        }
    }
}
