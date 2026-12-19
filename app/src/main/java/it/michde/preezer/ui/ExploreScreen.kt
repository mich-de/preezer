package it.michde.preezer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.michde.preezer.R
import it.michde.preezer.data.Album
import it.michde.preezer.data.Chart
import it.michde.preezer.data.Genre
import it.michde.preezer.data.Radio
import it.michde.preezer.data.ReleaseFilter
import it.michde.preezer.data.Track
import it.michde.preezer.data.filterNewReleases
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate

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
    val fresh: List<Track>,
)

/** Schermata "Esplora": Flow, nuove uscite, generi, radio, playlist, top brani. */
@Composable
fun ExploreScreen(actions: Actions) {
    val api = actions.vm.api
    var releaseFilter by rememberSaveable { mutableStateOf(ReleaseFilter.TODAY) }
    var releaseAttempt by remember { mutableIntStateOf(0) }
    val releases by produceState<Load<List<Album>>>(Load.Loading, releaseAttempt) {
        value = Load.Loading
        value = try {
            Load.Ready(api.newReleases())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(e.userMessage())
        }
    }
    Loader(
        "explore",
        load = {
            coroutineScope {
                val chart = async { api.chart() }
                val genres = async { api.genres() }
                val radios = async { runCatching { api.radios() }.getOrDefault(emptyList()) }
                val fresh = async { runCatching { api.freshTracks() }.getOrDefault(emptyList()) }
                ExploreData(chart.await(), genres.await(), radios.await(), fresh.await())
            }
        },
        onRefreshExtra = { releaseAttempt++ },
    ) { d ->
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
            if (d.chart.tracks.data.isNotEmpty() || d.fresh.isNotEmpty()) {
                item { SectionTitle("Mix veloci") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (d.chart.tracks.data.isNotEmpty()) item(key = "mix-top") {
                            MixCard("Top Mix", "${d.chart.tracks.data.size} brani di tendenza", MixViolet) {
                                actions.vm.player.playMix(d.chart.tracks.data)
                            }
                        }
                        if (d.fresh.isNotEmpty()) item(key = "mix-fresh") {
                            MixCard("Fresh Mix", "Nuove uscite della settimana", MixSunset) {
                                actions.vm.player.playMix(d.fresh)
                            }
                        }
                    }
                }
            }
            item {
                NewReleasesSection(
                    state = releases,
                    filter = releaseFilter,
                    onFilterChange = { releaseFilter = it },
                    onRetry = { releaseAttempt++ },
                    onAlbum = { actions.vm.open(Screen.AlbumDetail(it.id, it.title)) },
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
                            GenreCard(
                                name = g.name,
                                color = genreColors[(g.id % genreColors.size).toInt()],
                                bgRes = genreArtworks[(g.id % genreArtworks.size).toInt()],
                            ) {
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
            trackItems(d.chart.tracks.data, actions.vm, actions.openTrack, limit = 10, onArtist = { actions.artist(it) })
            item { Attribution() }
        }
    }
}

/** Sezione "Nuove uscite" con filtri Di oggi / Domani / Weekend e card album. */
@Composable
private fun NewReleasesSection(
    state: Load<List<Album>>,
    filter: ReleaseFilter,
    onFilterChange: (ReleaseFilter) -> Unit,
    onRetry: () -> Unit,
    onAlbum: (Album) -> Unit,
) {
    SectionTitle("Nuove uscite")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReleaseFilter.entries.forEach { item ->
            FilterChip(
                selected = filter == item,
                onClick = { onFilterChange(item) },
                label = { Text(item.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
    when (state) {
        Load.Idle, Load.Loading -> Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(
                "Carico le nuove uscite…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is Load.Failed -> Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Nuove uscite non disponibili.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onRetry) { Text("Riprova") }
        }

        is Load.Ready -> {
            val today = LocalDate.now()
            val albums = remember(state.value, filter, today) {
                filterNewReleases(state.value, filter, today)
            }
            if (albums.isEmpty()) {
                Text(
                    when (filter) {
                        ReleaseFilter.TODAY -> "Nessuna nuova uscita oggi."
                        ReleaseFilter.TOMORROW -> "Nessuna nuova uscita domani."
                        ReleaseFilter.WEEKEND -> "Nessuna nuova uscita nel weekend."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(albums, key = { it.id }) { album ->
                        MediaCard(album.title, album.artist?.name, album.coverMedium, {
                            onAlbum(album)
                        })
                    }
                }
            }
        }
    }
}

private val genreArtworks = listOf(
    R.drawable.bg_card_violet,
    R.drawable.bg_card_sunset,
    R.drawable.bg_card_ocean,
    R.drawable.bg_card_emerald,
)

/** Card genere con sfondo olografico Nano Banana e testo bianco centrato. */
@Composable
private fun GenreCard(name: String, color: Color, bgRes: Int, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(156.dp)
            .height(94.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Image(
            painter = painterResource(bgRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            color.copy(alpha = 0.25f),
                            Color.Black.copy(alpha = 0.62f),
                        ),
                    ),
                ),
        )
        Text(
            name,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(10.dp),
        )
    }
}
