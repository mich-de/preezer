package it.michde.preezer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Schermata "Preferiti": brani salvati su Deezer, ordine alfabetico, max 200. */
@Composable
fun FavoritesScreen(actions: Actions) {
    Loader("favorites", load = {
        val ids = actions.vm.client.favoriteTrackIds()
        if (ids.isEmpty()) {
            emptyList()
        } else {
            actions.vm.api.tracksByIds(ids).sortedBy { it.title.lowercase() }.take(200)
        }
    }) { tracks ->
        if (tracks.isEmpty()) {
            Centered {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Nessun preferito ancora", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = {}) { Text("Tocca il cuore di un brano per salvarlo") }
                }
            }
            return@Loader
        }
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                Text(
                    "Preferiti",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
                )
            }
            item {
                Text(
                    if (tracks.size == 1) "1 brano" else "${formatCount(tracks.size)} brani",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            trackItems(tracks, actions.vm, actions.openTrack)
            item { Attribution() }
        }
    }
}
