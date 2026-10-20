package it.michde.preezer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.michde.preezer.data.Album
import it.michde.preezer.data.Chart
import it.michde.preezer.data.Genre
import it.michde.preezer.data.Radio
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Colori pieni per le card dei generi (stile Deezer Discover). */
private val genreColors = listOf(
    Color(0xFFE1384A),
    Color(0xFF5A75A8),
    Color(0xFF6E8F3B),
    Color(0xFFB8457E),
    Color(0xFF3B8E8A),
    Color(0xFF9A6BD8),
)

/** Dati caricati in parallelo per la schermata Esplora. */
private data class ExploreData(
    val chart: Chart,
    val genres: List<Genre>,
    val radios: List<Radio>,
)

/** Schermata "Esplora": Flow, generi, radio, playlist, top brani. */
@Composable
fun ExploreScreen(actions: Actions) {
    val api = actions.vm.api
    Loader("explore", load = {
        coroutineScope {
            val chart = async { api.chart() }
            val genres = async { api.genres() }
            val radios = async { runCatching { api.radios() }.getOrDefault(emptyList()) }
            ExploreData(chart.await(), genres.await(), radios.await())
        }
    }) { d ->
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                FlowHero(
                    title = "Flow",
                    subtitle = "Un mix infinito di preferiti e novità",
                    onPlay = {
                        val t = d.chart.tracks.data
                        if (t.isNotEmpty()) actions.vm.player.play(t, 0)
                    },
                )
            }
            if (d.genres.isNotEmpty()) {
                item { SectionTitle("I tuoi generi") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(d.genres, key = { it.id }) { g ->
                            GenreCard(g.name, genreColors[(g.id % genreColors.size).toInt()]) {
                                actions.vm.open(Screen.GenreDetail(g.id, g.name))
                            }
                        }
                    }
                }
            }
            if (d.radios.isNotEmpty()) {
                item { SectionTitle("Radio per te") }
                item {
                    Shelf("", d.radios, { it.id }) {
                        MediaCard(it.title, null, it.pictureMedium, {
                            actions.vm.open(Screen.RadioDetail(it.id, it.title))
                        })
                    }
                }
            }
            if (d.chart.playlists.data.isNotEmpty()) {
                item { SectionTitle("Playlist in classifica") }
                item {
                    Shelf("", d.chart.playlists.data, { it.id }) {
                        MediaCard(it.title, it.owner, it.pictureMedium, { actions.playlist(it) })
                    }
                }
            }
            item { SectionTitle("Top brani") }
            trackItems(d.chart.tracks.data, actions.vm, actions.openTrack, limit = 10)
            item { Attribution() }
        }
    }
}

/** Card genere a colore pieno con testo bianco centrato. */
@Composable
private fun GenreCard(name: String, color: Color, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(150.dp)
            .height(90.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color)
            .clickable(onClick = onClick),
    ) {
        Text(
            name,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(8.dp),
        )
    }
}
