package it.michde.preezer.ui

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.michde.preezer.data.Album
import it.michde.preezer.data.Artist
import it.michde.preezer.data.DeezerApi
import it.michde.preezer.data.DeezerClient
import it.michde.preezer.data.GeneratedArl
import it.michde.preezer.data.Playlist
import it.michde.preezer.data.Track
import it.michde.preezer.player.PreviewPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Destinazioni dell'app. `key` identifica lo stato salvato (scroll) di ogni schermata. */
sealed interface Screen {
    val key: String

    data object Home : Screen { override val key = "home" }
    data object Search : Screen { override val key = "search" }
    data object Settings : Screen { override val key = "settings" }
    data object Explore : Screen { override val key = "explore" }
    data object Favorites : Screen { override val key = "favorites" }
    data class ArtistDetail(val id: Long, val name: String) : Screen { override val key = "artist/$id" }
    data class AlbumDetail(val id: Long, val title: String) : Screen { override val key = "album/$id" }
    data class PlaylistDetail(val id: Long, val title: String) : Screen { override val key = "playlist/$id" }
    data class GenreDetail(val id: Long, val name: String) : Screen { override val key = "genre/$id" }
    data class RadioDetail(val id: Long, val title: String) : Screen { override val key = "radio/$id" }
}

enum class SearchKind(val label: String) { Tracks("Brani"), Artists("Artisti"), Albums("Album"), Playlists("Playlist") }

/** Risultati di una ricerca: solo la lista del tipo selezionato è valorizzata. */
data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
)

sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val api = DeezerApi()
    val client = DeezerClient()
    val player = PreviewPlayer(app, api, client, viewModelScope)

    private val prefs = app.getSharedPreferences("preezer", Context.MODE_PRIVATE)

    var arl by mutableStateOf(prefs.getString("arl", "").orEmpty())
        private set

    /** Credenziali dell'account associato all'ARL in uso (note solo per ARL generate in-app). */
    var accountEmail by mutableStateOf(prefs.getString("arl_email", "").orEmpty())
        private set
    var accountPassword by mutableStateOf(prefs.getString("arl_password", "").orEmpty())
        private set
    var accountUsername by mutableStateOf(prefs.getString("arl_username", "").orEmpty())
        private set

    /** Stato del login gw-light per la UI delle impostazioni. */
    var loginState by mutableStateOf<Load<Unit>>(Load.Idle)
        private set

    var downloads by mutableStateOf<List<String>>(emptyList())
        private set

    /** ID dei brani attualmente in download (per lo spinner nella riga). */
    var downloadingIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** ID dei brani già scaricati (icona ✓). */
    var downloadedIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** ID dei brani preferiti (cuore), sincronizzati con l'account Deezer via ARL. */
    var favoriteIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** ID degli ultimi brani ascoltati (cronologia gw-light), per "Ascoltati di recente". */
    var recentPlayedIds by mutableStateOf<List<Long>>(emptyList())
        private set

    /** Messaggio breve da mostrare in snackbar. */
    var snack by mutableStateOf<String?>(null)
        private set

    fun clearSnack() { snack = null }

    init {
        if (arl.isNotEmpty()) {
            client.setArl(arl)
            viewModelScope.launch {
                loginState = if (client.login()) Load.Ready(Unit) else Load.Failed(client.lastError ?: "ARL non valido")
                if (loginState is Load.Ready) refreshLibrary()
            }
        }
    }

    /** Carica preferiti e cronologia (in background, errori silenziosi: la UI degrada a lista vuota). */
    private fun refreshLibrary() {
        viewModelScope.launch {
            favoriteIds = runCatching { client.favoriteTrackIds().toSet() }.getOrDefault(emptySet())
            recentPlayedIds = runCatching { client.recentTrackIds() }.getOrDefault(emptyList())
        }
    }

    /** Aggiunge/rimuove il brano dai preferiti Deezer (ottimistico, revert + snackbar su errore). */
    fun toggleFavorite(track: Track) {
        val was = track.id in favoriteIds
        favoriteIds = if (was) favoriteIds - track.id else favoriteIds + track.id
        viewModelScope.launch {
            val result = runCatching {
                if (was) client.favoriteSongRemove(track.id) else client.favoriteSongAdd(track.id)
            }
            result.onFailure {
                favoriteIds = if (was) favoriteIds + track.id else favoriteIds - track.id
                snack = "Preferiti non aggiornati: ${it.message}"
            }
        }
    }

    fun saveArl(value: String) {
        arl = value.trim()
        prefs.edit().putString("arl", arl).apply()
        client.setArl(arl)
        loginState = Load.Idle
        if (arl.isNotEmpty()) {
            viewModelScope.launch {
                loginState = if (client.login(force = true)) {
                    Load.Ready(Unit)
                } else {
                    Load.Failed(client.lastError ?: "ARL non valido")
                }
                if (loginState is Load.Ready) refreshLibrary()
            }
        }
    }

    /** Attiva un ARL generato in-app, salvando anche email/password/username dell'account. */
    fun useGeneratedArl(g: GeneratedArl) {
        arl = g.arl
        accountEmail = g.email
        accountPassword = g.password
        accountUsername = g.username
        prefs.edit()
            .putString("arl", g.arl)
            .putString("arl_email", g.email)
            .putString("arl_password", g.password)
            .putString("arl_username", g.username)
            .apply()
        client.setArl(g.arl)
        loginState = Load.Idle
        viewModelScope.launch {
            loginState = if (client.login(force = true)) Load.Ready(Unit) else Load.Failed(client.lastError ?: "ARL non valido")
            if (loginState is Load.Ready) refreshLibrary()
        }
    }

    /** Rimuove ARL e credenziali salvate. */
    fun clearArl() {
        arl = ""
        accountEmail = ""
        accountPassword = ""
        accountUsername = ""
        prefs.edit().remove("arl").remove("arl_email").remove("arl_password").remove("arl_username").apply()
        client.setArl("")
        loginState = Load.Idle
        favoriteIds = emptySet()
        recentPlayedIds = emptyList()
    }

    /** Scarica il brano completo (MP3 decrittato con ID3) nella cartella Preezer/Download. */
    fun download(track: Track) {
        android.util.Log.i("Preezer", "download richiesto: ${track.displayTitle} id=${track.id}")
        if (track.id in downloadingIds) return
        downloadingIds = downloadingIds + track.id
        snack = "Download di ${track.displayTitle}…"
        viewModelScope.launch {
            val result = client.downloadTrackBytes(track)
            downloadingIds = downloadingIds - track.id
            downloads = if (result.isSuccess) {
                val name = saveToMusic(track, result.getOrThrow())
                downloadedIds = downloadedIds + track.id
                snack = "Salvato in Music/Preezer: $name"
                downloads + name
            } else {
                android.util.Log.e("Preezer", "download fallito: ${result.exceptionOrNull()?.message}", result.exceptionOrNull())
                snack = "Errore download: ${result.exceptionOrNull()?.message}"
                downloads + "ERRORE ${track.displayTitle}: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    /** Inserisce i byte MP3 nella collezione pubblica Music tramite MediaStore (visibile da file manager/galleria). */
    private fun saveToMusic(track: Track, bytes: ByteArray): String {
        val resolver = getApplication<Application>().contentResolver
        val safeArtist = track.artist?.name.orEmpty().replace(Regex("""[<>:"/\\|?*]"""), "_").take(50)
        val safeTitle = track.displayTitle.replace(Regex("""[<>:"/\\|?*]"""), "_").take(100)
        val displayName = "$safeArtist - $safeTitle.mp3"

        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(android.provider.MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, "Music/Preezer")
            put(android.provider.MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw java.io.IOException("MediaStore insert fallito")
        resolver.openOutputStream(uri)?.use { it.write(bytes) }
            ?: throw java.io.IOException("openOutputStream fallito")
        values.clear()
        values.put(android.provider.MediaStore.Audio.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return displayName
    }

    /** Pila di navigazione; il primo elemento è la scheda attiva (Home o Cerca). */
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()
    val rootTab: Screen get() = stack.first()

    var query by mutableStateOf("")
        private set
    var searchKind by mutableStateOf(SearchKind.Tracks)
        private set
    var search by mutableStateOf<Load<SearchResults>>(Load.Idle)
        private set
    private var searchJob: Job? = null

    fun open(screen: Screen) {
        if (current != screen) stack.add(screen)
    }

    /** @return false se si è già alla radice (l'Activity gestisce l'uscita). */
    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun selectTab(tab: Screen) {
        stack.clear()
        stack.add(tab)
    }

    fun onQueryChange(value: String) {
        query = value
        runSearch(debounceMs = 350)
    }

    fun onSearchKindChange(kind: SearchKind) {
        searchKind = kind
        runSearch(debounceMs = 0)
    }

    private fun runSearch(debounceMs: Long) {
        searchJob?.cancel()
        val q = query.trim()
        if (q.length < 2) {
            search = Load.Idle
            return
        }
        val kind = searchKind
        searchJob = viewModelScope.launch {
            delay(debounceMs)
            search = Load.Loading
            search = try {
                Load.Ready(
                    when (kind) {
                        SearchKind.Tracks -> SearchResults(tracks = api.searchTracks(q))
                        SearchKind.Artists -> SearchResults(artists = api.searchArtists(q))
                        SearchKind.Albums -> SearchResults(albums = api.searchAlbums(q))
                        SearchKind.Playlists -> SearchResults(playlists = api.searchPlaylists(q))
                    },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Failed(e.userMessage())
            }
        }
    }

    override fun onCleared() {
        player.release()
    }
}

fun Throwable.userMessage(): String = when (this) {
    is it.michde.preezer.data.DeezerException -> "Deezer: $message"
    is java.net.UnknownHostException -> "Nessuna connessione"
    is java.net.SocketTimeoutException -> "Timeout di rete"
    else -> message ?: "Errore imprevisto"
}
