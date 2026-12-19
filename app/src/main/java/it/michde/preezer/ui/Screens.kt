package it.michde.preezer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import it.michde.preezer.data.Album
import it.michde.preezer.data.Artist
import it.michde.preezer.data.Chart
import it.michde.preezer.data.GeneratedArl
import it.michde.preezer.data.Genre
import it.michde.preezer.data.Playlist
import it.michde.preezer.data.Radio
import it.michde.preezer.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Azioni comuni passate alle schermate. */
class Actions(val vm: AppViewModel, val openDeezer: (DeezerLink, Long) -> Unit) {
    val openTrack: (Track) -> Unit = { openDeezer(DeezerLink.Track, it.id) }
    fun artist(a: Artist) = vm.open(Screen.ArtistDetail(a.id, a.name))
    fun album(a: Album) = vm.open(Screen.AlbumDetail(a.id, a.title))
    fun playlist(p: Playlist) = vm.open(Screen.PlaylistDetail(p.id, p.title))
}

@Composable
fun ScreenContent(screen: Screen, actions: Actions) {
    when (screen) {
        Screen.Home -> HomeScreen(actions)
        Screen.Search -> SearchScreen(actions)
        Screen.Settings -> SettingsScreen(actions)
        Screen.Explore -> ExploreScreen(actions)
        Screen.Favorites -> FavoritesScreen(actions)
        Screen.Library -> LibraryScreen(actions)
        is Screen.ImportedDetail -> ImportedDetailScreen(screen, actions)
        is Screen.ArtistDetail -> ArtistScreen(screen, actions)
        is Screen.AlbumDetail -> AlbumScreen(screen, actions)
        is Screen.PlaylistDetail -> PlaylistScreen(screen, actions)
        is Screen.GenreDetail -> GenreScreen(screen, actions)
        is Screen.RadioDetail -> RadioScreen(screen, actions)
    }
}

private data class HomeData(
    val chart: Chart,
    val genres: List<Genre>,
    val mixes: List<Radio>,
    val recent: List<Track>,
    val fresh: List<Track>,
    val radioTracks: List<Track>,
)

private data class HomeMix(
    val title: String,
    val subtitle: String,
    val colors: List<Color>,
    val tracks: List<Track>,
)

@Composable
private fun HomeScreen(a: Actions) {
    val api = a.vm.api
    Loader(
        "home",
        load = {
            coroutineScope {
                val chart = async { api.chart() }
                val genres = async { api.genres() }
                val radios = async { runCatching { api.radios() }.getOrDefault(emptyList()) }
                val fresh = async { runCatching { api.freshTracks() }.getOrDefault(emptyList()) }
                val radioTracks = async {
                    val first = radios.await().firstOrNull() ?: return@async emptyList()
                    runCatching { api.radioTracks(first.id) }.getOrDefault(emptyList())
                }
                val recent = async {
                    runCatching {
                        val local = a.vm.recentPlayedIds
                        val ids = (local.ifEmpty { a.vm.client.recentTrackIds() }).take(30)
                        if (ids.isEmpty()) emptyList() else api.tracksByIds(ids)
                    }.getOrDefault(emptyList())
                }
                HomeData(
                    chart.await(),
                    genres.await(),
                    radios.await(),
                    recent.await(),
                    fresh.await(),
                    radioTracks.await(),
                )
            }
        },
        onRefreshExtra = {
            if (a.vm.arl.isNotEmpty()) a.vm.refreshLibraryNow()
        },
    ) { home ->
        val (chart, genres, mixes, recent, fresh, radioTracks) = home
        val homeMixes = buildList {
            if (chart.tracks.data.isNotEmpty()) {
                add(HomeMix("Top Mix", "${chart.tracks.data.size} brani di tendenza", MixViolet, chart.tracks.data))
            }
            if (fresh.isNotEmpty()) {
                add(HomeMix("Fresh Mix", "Nuove uscite della settimana", MixSunset, fresh))
            }
            if (radioTracks.isNotEmpty()) {
                add(HomeMix("Radio Mix", "Il meglio delle radio", MixOcean, radioTracks))
            }
            if (recent.size >= 2) {
                add(HomeMix("Recent Mix", "Riascolta in ordine casuale", MixLime, recent))
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                FlowHero(
                    title = "Flow",
                    subtitle = "Brani scelti per te, in continuazione",
                    onPlay = {
                        val t = chart.tracks.data
                        if (t.isNotEmpty()) a.vm.player.playMix(t)
                    },
                )
            }
            if (homeMixes.isNotEmpty()) {
                item { SectionTitle("I tuoi mix") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(homeMixes, key = { it.title }) { mix ->
                            MixCard(mix.title, mix.subtitle, mix.colors) {
                                a.vm.player.playMix(mix.tracks)
                            }
                        }
                    }
                }
            }
            if (recent.isNotEmpty()) item { SectionTitle("Ascoltati di recente") }
            if (recent.isNotEmpty()) item {
                Shelf("", recent, { "recent-${it.id}" }) { track ->
                    MediaCard(
                        track.displayTitle,
                        track.artist?.name,
                        track.album?.coverMedium,
                        { a.vm.player.play(recent, recent.indexOf(track)) },
                    )
                }
            }
            if (mixes.isNotEmpty()) item { SectionTitle("Mix per te") }
            if (mixes.isNotEmpty()) item {
                Shelf("", mixes, { "mix-${it.id}" }) {
                    MediaCard(it.title, null, it.pictureMedium, {
                        a.vm.open(Screen.RadioDetail(it.id, it.title))
                    })
                }
            }
            item { SectionTitle("Album in classifica") }
            item {
                Shelf("", chart.albums.data, { it.id }) {
                    MediaCard(it.title, it.artist?.name, it.coverMedium, { a.album(it) })
                }
            }
            item { SectionTitle("Artisti") }
            item {
                Shelf("", chart.artists.data, { it.id }) {
                    MediaCard(it.name, null, it.pictureMedium, { a.artist(it) }, circle = true)
                }
            }
            item { SectionTitle("Top brani") }
            trackItems(chart.tracks.data, a.vm, a.openTrack, limit = 10, onArtist = { a.artist(it) })
            item { SectionTitle("Playlist") }
            item {
                Shelf("", chart.playlists.data, { it.id }) {
                    MediaCard(it.title, it.owner, it.pictureMedium, { a.playlist(it) })
                }
            }
            item { SectionTitle("Generi") }
            item {
                Shelf("", genres, { it.id }) {
                    MediaCard(it.name, null, it.pictureMedium, { a.vm.open(Screen.GenreDetail(it.id, it.name)) })
                }
            }
            item { Attribution() }
        }
    }
}

@Composable
private fun SearchScreen(a: Actions) {
    val vm = a.vm
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize()) {
        TextField(
            value = vm.query,
            onValueChange = vm::onQueryChange,
            placeholder = { Text("Brani, artisti, album, playlist…") },
            leadingIcon = { Icon(Icons.Search, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchKind.entries.forEach { kind ->
                FilterChip(
                    selected = vm.searchKind == kind,
                    onClick = { vm.onSearchKindChange(kind) },
                    label = { Text(kind.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
        when (val s = vm.search) {
            Load.Idle -> EmptyStateArt(
                title = "Esplora il catalogo",
                subtitle = "Scrivi almeno 2 caratteri per cercare brani, artisti, album o playlist.",
            )
            Load.Loading -> Centered { CircularProgressIndicator() }
            is Load.Failed -> ErrorMessage(s.message) { vm.refreshSearch() }
            is Load.Ready -> RefreshBox(
                refreshing = false,
                onRefresh = { vm.refreshSearch() },
            ) {
                SearchResultsView(s.value, vm.searchKind, a)
            }
        }
    }
}

@Composable
private fun SearchResultsView(r: SearchResults, kind: SearchKind, a: Actions) {
    val empty = when (kind) {
        SearchKind.Tracks -> r.tracks.isEmpty()
        SearchKind.Artists -> r.artists.isEmpty()
        SearchKind.Albums -> r.albums.isEmpty()
        SearchKind.Playlists -> r.playlists.isEmpty()
    }
    if (empty) {
        EmptyStateArt(
            title = "Nessun risultato",
            subtitle = "Prova con un altro titolo o cambia filtro qui sopra.",
        )
        return
    }
    if (kind == SearchKind.Tracks) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            trackItems(r.tracks, a.vm, a.openTrack, onArtist = { a.artist(it) })
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = rememberLazyGridState(),
        contentPadding = PaddingValues(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        val card = Modifier.fillMaxWidth()
        when (kind) {
            SearchKind.Artists -> items(r.artists, key = { it.id }) {
                MediaCard(it.name, "${formatCount(it.fans)} fan", it.pictureMedium, { a.artist(it) }, card, circle = true)
            }
            SearchKind.Albums -> items(r.albums, key = { it.id }) {
                MediaCard(it.title, it.artist?.name, it.coverMedium, { a.album(it) }, card)
            }
            SearchKind.Playlists -> items(r.playlists, key = { it.id }) {
                MediaCard(it.title, it.owner, it.pictureMedium, { a.playlist(it) }, card)
            }
            SearchKind.Tracks -> Unit
        }
    }
}

private data class ArtistPage(val artist: Artist, val top: List<Track>, val albums: List<Album>, val related: List<Artist>)

@Composable
private fun ArtistScreen(s: Screen.ArtistDetail, a: Actions) {
    val api = a.vm.api
    Loader(s.key, load = {
        coroutineScope {
            val artist = async { api.artist(s.id) }
            val top = async { api.artistTop(s.id) }
            val albums = async { api.artistAlbums(s.id) }
            val related = async { api.artistRelated(s.id) }
            ArtistPage(artist.await(), top.await(), albums.await(), related.await())
        }
    }) { p ->
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                DetailHeader(
                    image = p.artist.pictureXl ?: p.artist.pictureMedium,
                    title = p.artist.name,
                    subtitle = "${formatCount(p.artist.fans)} fan · ${p.artist.albumCount} album",
                    onPlayAll = { a.vm.player.play(p.top, 0) }.takeIf { p.top.isNotEmpty() },
                    onOpen = { a.openDeezer(DeezerLink.Artist, p.artist.id) },
                    onMix = { a.vm.player.playMix(p.top) }.takeIf { p.top.isNotEmpty() },
                    circle = true,
                )
            }
            if (p.top.isNotEmpty()) item {
                MixBanner(
                    title = "This Is ${p.artist.name}",
                    subtitle = "Il meglio dell'artista, in ordine casuale",
                    colors = MixViolet,
                    onClick = { a.vm.player.playMix(p.top) },
                )
            }
            if (p.top.isNotEmpty()) item { SectionTitle("Brani più ascoltati") }
            trackItems(p.top, a.vm, a.openTrack, onArtist = { a.artist(it) })
            item {
                Shelf("Discografia", p.albums, { it.id }) {
                    MediaCard(it.title, it.releaseDate?.take(4), it.coverMedium, { a.album(it) })
                }
            }
            item {
                Shelf("Artisti simili", p.related, { it.id }) {
                    MediaCard(it.name, null, it.pictureMedium, { a.artist(it) }, circle = true)
                }
            }
            item { Attribution() }
        }
    }
}

@Composable
private fun AlbumScreen(s: Screen.AlbumDetail, a: Actions) {
    val api = a.vm.api
    Loader(s.key, load = {
        val album = api.album(s.id)
        album to api.albumTracks(album)
    }) { (album, tracks) ->
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                DetailHeader(
                    image = album.coverXl ?: album.coverMedium,
                    title = album.title,
                    subtitle = listOfNotNull(album.releaseDate?.take(4), "${tracks.size} brani").joinToString(" · "),
                    onPlayAll = { a.vm.player.play(tracks, 0) }.takeIf { tracks.isNotEmpty() },
                    onOpen = { a.openDeezer(DeezerLink.Album, album.id) },
                    onMix = { a.vm.player.playMix(tracks) }.takeIf { tracks.isNotEmpty() },
                    extra = album.artist?.let { artist ->
                        @Composable { TextButton(onClick = { a.artist(artist) }) { Text(artist.name) } }
                    },
                )
            }
            trackItems(tracks, a.vm, a.openTrack, showArt = false, onArtist = { a.artist(it) })
            item { Attribution() }
        }
    }
}

@Composable
private fun PlaylistScreen(s: Screen.PlaylistDetail, a: Actions) {
    val api = a.vm.api
    Loader(s.key, load = {
        coroutineScope {
            val playlist = async { api.playlist(s.id) }
            val tracks = async { api.playlistTracks(s.id) }
            playlist.await() to tracks.await()
        }
    }) { (playlist, tracks) ->
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                DetailHeader(
                    image = playlist.pictureXl ?: playlist.pictureMedium,
                    title = playlist.title,
                    subtitle = listOfNotNull(
                        playlist.owner?.let { "di $it" },
                        "${playlist.trackCount} brani",
                        "${formatCount(playlist.fans)} fan",
                    ).joinToString(" · "),
                    onPlayAll = { a.vm.player.play(tracks, 0) }.takeIf { tracks.isNotEmpty() },
                    onOpen = { a.openDeezer(DeezerLink.Playlist, playlist.id) },
                    onMix = { a.vm.player.playMix(tracks) }.takeIf { tracks.isNotEmpty() },
                )
            }
            trackItems(tracks, a.vm, a.openTrack, onArtist = { a.artist(it) })
            item { Attribution() }
        }
    }
}

@Composable
private fun GenreScreen(s: Screen.GenreDetail, a: Actions) {
    val api = a.vm.api
    Loader(s.key, load = {
        coroutineScope {
            val chart = async { api.genreChart(s.id) }
            val artists = async { api.genreArtists(s.id) }
            val radios = async { api.genreRadios(s.id) }
            Triple(chart.await(), artists.await(), radios.await())
        }
    }) { (chart, artists, radios) ->
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            if (chart.isNotEmpty()) item {
                MixBanner(
                    title = "Mix ${s.name}",
                    subtitle = "Brani del genere in ordine casuale",
                    colors = MixFire,
                ) { a.vm.player.playMix(chart) }
            }
            if (chart.isNotEmpty()) item { SectionTitle("Top brani") }
            trackItems(chart, a.vm, a.openTrack, limit = 10, onArtist = { a.artist(it) })
            item {
                Shelf("Radio", radios, { it.id }) {
                    MediaCard(it.title, null, it.pictureMedium, { a.vm.open(Screen.RadioDetail(it.id, it.title)) })
                }
            }
            item {
                Shelf("Artisti", artists, { it.id }) {
                    MediaCard(it.name, null, it.pictureMedium, { a.artist(it) }, circle = true)
                }
            }
            item { Attribution() }
        }
    }
}

@Composable
private fun RadioScreen(s: Screen.RadioDetail, a: Actions) {
    Loader(s.key, load = { a.vm.api.radioTracks(s.id) }) { tracks ->
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                DetailHeader(
                    image = tracks.firstOrNull()?.album?.coverXl ?: tracks.firstOrNull()?.album?.coverMedium,
                    title = s.title,
                    subtitle = "Radio · ${tracks.size} brani",
                    onPlayAll = { a.vm.player.play(tracks, 0) }.takeIf { tracks.isNotEmpty() },
                    onOpen = null,
                    onMix = { a.vm.player.playMix(tracks) }.takeIf { tracks.isNotEmpty() },
                )
            }
            trackItems(tracks, a.vm, a.openTrack, onArtist = { a.artist(it) })
            item { Attribution() }
        }
    }
}

@Composable
private fun SettingsScreen(a: Actions) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var generating by remember { mutableStateOf(false) }
    var generatedArl by remember { mutableStateOf<GeneratedArl?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingBackup by remember { mutableStateOf("") }
    val exportBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val text = pendingBackup
            scope.launch {
                val error = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
                            ?: error("File non scrivibile")
                    }.exceptionOrNull()?.message
                }
                a.vm.showMessage(if (error == null) "Backup esportato" else "Errore export: $error")
            }
        }
    }
    val importBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (text == null) a.vm.showMessage("Impossibile leggere il file scelto")
                else a.vm.restoreBackup(text)
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), state = rememberLazyListState()) {
        item { Text("Impostazioni", style = MaterialTheme.typography.headlineMedium) }
        item { Spacer(Modifier.height(16.dp)) }
        item {
            var draft by remember { mutableStateOf(a.vm.arl) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Il tuo ARL", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Incolla ARL") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { a.vm.saveArl(draft) },
                        enabled = draft.trim() != a.vm.arl,
                    ) { Text("Salva") }
                    if (a.vm.arl.isNotEmpty()) {
                        TextButton(onClick = { draft = ""; a.vm.clearArl() }) { Text("Rimuovi") }
                    }
                }
                Text(
                    when {
                        a.vm.arl.isEmpty() -> "Nessun ARL salvato"
                        else -> "ARL in uso sul dispositivo"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (a.vm.arl.isNotEmpty() && (a.vm.accountEmail.isNotEmpty() || a.vm.accountUsername.isNotEmpty())) {
            item { Spacer(Modifier.height(16.dp)) }
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Account in uso", style = MaterialTheme.typography.titleMedium)
                    ArlField("Email", a.vm.accountEmail.ifEmpty { "—" }, clipboard)
                    ArlField("Password", a.vm.accountPassword.ifEmpty { "—" }, clipboard)
                    if (a.vm.accountUsername.isNotEmpty()) {
                        ArlField("Username", a.vm.accountUsername, clipboard)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
        item { Text("Genera ARL", style = MaterialTheme.typography.titleMedium) }
        item { Text("Crea un nuovo token di autenticazione Deezer", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item {
            Button(
                onClick = {
                    generating = true
                    error = null
                    a.vm.viewModelScope.launch {
                        val result = a.vm.api.generateArl()
                        result.onSuccess {
                            generatedArl = it
                            generating = false
                        }.onFailure {
                            error = it.message ?: "Errore sconosciuto"
                            generating = false
                        }
                    }
                },
                enabled = !generating,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            ) {
                if (generating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (generating) "Generazione in corso..." else "Genera ARL")
            }
        }
        if (error != null) {
            item {
                ErrorMessage(error!!) {
                    error = null
                }
            }
        }
        if (generatedArl != null) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Token generato!", style = MaterialTheme.typography.titleMedium)
                    ArlField("ARL", generatedArl!!.arl, clipboard)
                    ArlField("Email", generatedArl!!.email, clipboard)
                    ArlField("Password", generatedArl!!.password, clipboard)
                    ArlField("Username", generatedArl!!.username, clipboard)
                    Button(
                        onClick = { a.vm.useGeneratedArl(generatedArl!!) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Usa questo ARL") }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
        item { Text("Backup e ripristino", style = MaterialTheme.typography.titleMedium) }
        item {
            Text(
                "Salva preferiti, cronologia e liste importate in un file JSON. Nel file picker scegli " +
                    "Google Drive per tenerlo nel tuo account Gmail. Non include ARL, password o token.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        item {
            Row(
                Modifier.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        pendingBackup = a.vm.backupJson()
                        exportBackup.launch(a.vm.backupFileName())
                    },
                ) { Text("Esporta backup") }
                OutlinedButton(onClick = { importBackup.launch(arrayOf("*/*")) }) {
                    Text("Importa backup")
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
        item {
            var tokenDraft by remember { mutableStateOf(a.vm.updateToken) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aggiornamenti", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Versione installata: ${a.vm.versionName}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = tokenDraft,
                    onValueChange = { tokenDraft = it },
                    label = { Text("Token GitHub (repo privato)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { a.vm.saveUpdateToken(tokenDraft) },
                        enabled = tokenDraft.trim() != a.vm.updateToken,
                    ) { Text("Salva token") }
                    OutlinedButton(
                        onClick = { a.vm.checkForUpdate(true) },
                        enabled = a.vm.updateStatus !is UpdateStatus.Checking && !a.vm.updateDownloading,
                    ) {
                        if (a.vm.updateStatus is UpdateStatus.Checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (a.vm.updateStatus is UpdateStatus.Checking) "Controllo..." else "Controlla aggiornamenti")
                    }
                }
                Text(
                    "Il token serve solo se il repository GitHub è privato. Resta salvato solo su questo dispositivo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (val st = a.vm.updateStatus) {
                    UpdateStatus.Idle -> Unit
                    UpdateStatus.Checking -> Text(
                        "Controllo in corso…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    UpdateStatus.UpToDate -> Text(
                        "Nessun aggiornamento disponibile",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    is UpdateStatus.Failed -> Text(st.message, color = MaterialTheme.colorScheme.error)
                    is UpdateStatus.Available -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Versione ${st.update.version} disponibile", style = MaterialTheme.typography.titleSmall)
                            if (st.update.notes.isNotBlank()) {
                                Text(
                                    st.update.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (a.vm.updateDownloading) {
                                LinearProgressIndicator(
                                    progress = { a.vm.updateProgress / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text("Download… ${a.vm.updateProgress}%", style = MaterialTheme.typography.bodySmall)
                            } else {
                                Button(
                                    onClick = {
                                        if (a.vm.downloadedApkPath != null) a.vm.installUpdate() else a.vm.downloadUpdate()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(if (a.vm.downloadedApkPath != null) "Installa aggiornamento" else "Scarica aggiornamento")
                                }
                            }
                            a.vm.updateError?.let { msg ->
                                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ArlField(label: String, value: String, clipboard: androidx.compose.ui.platform.ClipboardManager) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            trailingIcon = {
                IconButton(
                    onClick = { clipboard.setText(AnnotatedString(value)) }
                ) {
                    Icon(Icons.Copy, contentDescription = "Copia")
                }
            },
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodySmall,
        )
    }
}
