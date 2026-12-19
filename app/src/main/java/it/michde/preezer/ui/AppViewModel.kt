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
import it.michde.preezer.data.BackupCodec
import it.michde.preezer.data.CrashLog
import it.michde.preezer.data.GeneratedArl
import it.michde.preezer.data.ImportParse
import it.michde.preezer.data.ImportStore
import it.michde.preezer.data.ImportedList
import it.michde.preezer.data.ImportedSong
import it.michde.preezer.data.LocalUserStore
import it.michde.preezer.data.LyricsRepository
import it.michde.preezer.data.Playlist
import it.michde.preezer.data.PreezerBackup
import it.michde.preezer.data.ShazamAuth
import it.michde.preezer.data.YtMusicClient
import it.michde.preezer.data.YtOAuth
import it.michde.preezer.data.fetchShazamSong
import it.michde.preezer.data.Track
import it.michde.preezer.data.UpdateChecker
import it.michde.preezer.data.UpdateChecker.AvailableUpdate
import it.michde.preezer.data.UpdateInstaller
import it.michde.preezer.player.PlaybackEngine
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Stato del controllo aggiornamenti in-app. */
sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class Available(val update: AvailableUpdate) : UpdateStatus
    data object UpToDate : UpdateStatus
    data class Failed(val message: String) : UpdateStatus
}

/** Destinazioni dell'app. `key` identifica lo stato salvato (scroll) di ogni schermata. */
sealed interface Screen {
    val key: String

    data object Home : Screen { override val key = "home" }
    data object Search : Screen { override val key = "search" }
    data object Settings : Screen { override val key = "settings" }
    data object Explore : Screen { override val key = "explore" }
    data object Favorites : Screen { override val key = "favorites" }
    data object Library : Screen { override val key = "library" }
    data class ImportedDetail(val id: String, val title: String) : Screen { override val key = "imported/$id" }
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
    // Player, API e client gw-light sono quelli unici di processo (PlaybackEngine):
    // gli stessi che usa il PlaybackService per Android Auto/notifica. Così ARL,
    // coda e stato di riproduzione sono sempre coerenti tra telefono e auto.
    val player = PlaybackEngine.get(app)
    val api = player.api
    val client = player.client
    val lyrics = LyricsRepository(client)

    private val prefs = app.getSharedPreferences("preezer", Context.MODE_PRIVATE)
    private val userStore = LocalUserStore(app)

    /** Versione installata, letta dal package manager. */
    val versionName: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
    }.getOrDefault("")

    /** Dettagli dell'ultimo crash non gestito, mostrati una volta alla riapertura. */
    var crashLog by mutableStateOf(CrashLog.read(app))
        private set

    fun dismissCrashLog() {
        CrashLog.clear(getApplication())
        crashLog = null
    }

    // --- Aggiornamenti in-app (GitHub Releases) ---
    var updateToken by mutableStateOf(prefs.getString("update_token", "").orEmpty())
        private set
    var updateStatus by mutableStateOf<UpdateStatus>(UpdateStatus.Idle)
        private set
    var updateDownloading by mutableStateOf(false)
        private set
    var updateProgress by mutableStateOf(0)
        private set
    var downloadedApkPath by mutableStateOf<String?>(null)
        private set
    var updateError by mutableStateOf<String?>(null)
        private set
    var updateBannerDismissed by mutableStateOf(false)
        private set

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

    /** ID dei brani preferiti (cuore): cache locale + sincronizzazione con l'account Deezer via ARL. */
    var favoriteIds by mutableStateOf(userStore.favorites())
        private set

    /** ID degli ultimi brani ascoltati (cronologia locale + gw-light), per "Ascoltati di recente". */
    var recentPlayedIds by mutableStateOf(userStore.recent())
        private set

    /** Messaggio breve da mostrare in snackbar. */
    var snack by mutableStateOf<String?>(null)
        private set

    fun clearSnack() { snack = null }

    // --- La tua musica: import YouTube Music / Shazam (solo locale) ---
    private val importStore = ImportStore(app)
    var importedLists by mutableStateOf(importStore.load())
        private set
    var ytConnected by mutableStateOf(
        prefs.getString("yt_refresh", "").orEmpty().isNotBlank() ||
            prefs.getString("yt_cookie", "").orEmpty().isNotBlank(),
    )
        private set
    /** Codice dispositivo Google in attesa (YouTube Music o Shazam). Resta a
     *  schermo fino ad approvazione/scadenza vera, anche aprendo Chrome. */
    var ytDeviceCode by mutableStateOf<YtOAuth.DeviceCode?>(null)
        private set
    /** "yt" o "shazam": a chi serve il codice in corso. */
    var googleCodePurpose by mutableStateOf("yt")
        private set
    var googleCodeSecondsLeft by mutableStateOf(0)
        private set
    var googleCodeExpired by mutableStateOf(false)
        private set
    var shazamConnected by mutableStateOf(prefs.getString("shazam_id_token", "").orEmpty().isNotBlank())
        private set
    var shazamEmail by mutableStateOf(prefs.getString("shazam_email", "").orEmpty())
        private set
    private var ytPollJob: Job? = null
    var importing by mutableStateOf(false)
        private set

    private fun persistImports() { importStore.save(importedLists) }

    private fun upsertLists(new: List<ImportedList>) {
        val byId = importedLists.associateBy { it.id }.toMutableMap()
        new.forEach { byId[it.id] = it }
        importedLists = byId.values.sortedWith(
            compareBy<ImportedList> { if (it.id == "shazam") 0 else 1 }.thenBy { it.title.lowercase() },
        )
        persistImports()
    }

    fun deleteImported(id: String) {
        importedLists = importedLists.filter { it.id != id }
        persistImports()
    }

    /** Abbina i brani a Deezer (cache locale, max 4 ricerche in parallelo). */
    private suspend fun matchSongs(songs: List<ImportedSong>): List<ImportedSong> {
        val cache = importStore.matchCache()
        val sem = Semaphore(4)
        val out = coroutineScope {
            songs.map { song ->
                async {
                    if (song.deezerId != null) return@async song
                    val key = ImportParse.matchKey(song)
                    cache[key]?.let { return@async song.copy(deezerId = it.takeIf { id -> id > 0 }) }
                    val found = sem.withPermit {
                        runCatching {
                            val q = listOf(song.artist, song.title).filter { it.isNotBlank() }
                                .joinToString(" ")
                            val results = api.searchTracks(q).filter { it.readable }
                            val nt = ImportParse.normalize(song.title)
                            val na = ImportParse.normalize(song.artist)
                            results.maxByOrNull { t ->
                                var score = 0
                                val tt = ImportParse.normalize(t.displayTitle)
                                val ta = ImportParse.normalize(t.artist?.name.orEmpty())
                                if (tt == nt) score += 4 else if (tt.contains(nt) || nt.contains(tt)) score += 2
                                if (na.isNotBlank() && (ta == na || ta.contains(na) || na.contains(ta))) score += 3
                                score
                            }?.takeIf { t ->
                                val tt = ImportParse.normalize(t.displayTitle)
                                tt == nt || tt.contains(nt) || nt.contains(tt)
                            }
                        }.getOrNull()
                    }
                    synchronized(cache) { cache[key] = found?.id ?: 0L }
                    song.copy(deezerId = found?.id)
                }
            }.awaitAll()
        }
        importStore.saveMatchCache(cache)
        return out
    }

    private fun importJob(block: suspend () -> String) {
        if (importing) return
        importing = true
        viewModelScope.launch {
            snack = runCatching { block() }
                .getOrElse { it.message ?: "Importazione non riuscita" }
            importing = false
        }
    }

    /** Client YT Music: token OAuth (codice dispositivo) preferito, cookie come ripiego. */
    private suspend fun ytClient(forceRefresh: Boolean = false): YtMusicClient {
        var access = prefs.getString("yt_access", "").orEmpty()
        val refresh = prefs.getString("yt_refresh", "").orEmpty()
        val expires = prefs.getLong("yt_expires", 0L)
        if (refresh.isNotBlank() &&
            (forceRefresh || access.isBlank() || System.currentTimeMillis() > expires - 60_000)
        ) {
            val t = YtOAuth.refresh(refresh)
            access = t.access
            prefs.edit().putString("yt_access", t.access).putString("yt_refresh", t.refresh)
                .putLong("yt_expires", t.expiresAtMs).apply()
        }
        return YtMusicClient(prefs.getString("yt_cookie", "").orEmpty(), access)
    }

    fun importYtLink(text: String) = importJob {
        val id = ImportParse.youtubePlaylistId(text)
            ?: throw IllegalArgumentException("Link playlist YouTube non riconosciuto")
        val list = ytClient().playlist(id)
        val matched = list.copy(songs = matchSongs(list.songs))
        upsertLists(listOf(matched))
        "Importata «${matched.title}»: ${matched.matched}/${matched.songs.size} brani abbinati"
    }

    fun startYtDeviceLogin() = startGoogleLogin("yt")

    /** Shazam con Google: se ho già un token Google valido provo subito lo
     *  scambio Firebase, altrimenti nuovo codice dispositivo. */
    fun startShazamGoogleLogin() {
        val access = prefs.getString("yt_access", "").orEmpty()
        val idToken = prefs.getString("yt_id_token", "").orEmpty()
        val fresh = System.currentTimeMillis() < prefs.getLong("yt_expires", 0L) - 60_000
        if (access.isBlank() || !fresh) { startGoogleLogin("shazam"); return }
        viewModelScope.launch {
            runCatching { ShazamAuth.signInWithGoogle(access, idToken) }
                .onSuccess { session ->
                    saveShazamSession(session)
                    snack = runCatching { syncShazamInternal() }
                        .getOrElse { it.message ?: "Accesso Shazam riuscito" }
                }
                // Niente nuovo codice in automatico: se Shazam rifiuta il
                // token, un altro codice darebbe lo stesso rifiuto (loop).
                .onFailure { snack = it.message ?: "Accesso Shazam non riuscito" }
        }
    }

    /**
     * Accesso Google con codice: polling per TUTTA la validità del codice
     * (expires_in, ~30 min), countdown, slow_down rispettato, errori di rete
     * transitori ignorati. Stato nel ViewModel + persistito: aprire Chrome o
     * uscire dalla schermata non annulla niente, al rientro riprende.
     */
    private fun startGoogleLogin(purpose: String) {
        if (ytPollJob?.isActive == true && !googleCodeExpired) {
            googleCodePurpose = purpose
            return
        }
        googleCodePurpose = purpose
        googleCodeExpired = false
        ytPollJob = viewModelScope.launch {
            try {
                val code = YtOAuth.requestCode()
                val deadline = System.currentTimeMillis() + code.expiresInSec * 1000L
                prefs.edit().putString("gpending_device", code.deviceCode)
                    .putString("gpending_user", code.userCode)
                    .putString("gpending_url", code.verificationUrl)
                    .putString("gpending_purpose", purpose)
                    .putInt("gpending_interval", code.intervalSec)
                    .putLong("gpending_deadline", deadline).apply()
                pollGoogleCode(code, deadline)
            } catch (e: Exception) {
                snack = e.message ?: "Accesso Google non riuscito"
            }
        }
    }

    /** Riprende un codice in attesa dopo riavvio app/processo ucciso da Chrome. */
    private fun resumeGoogleLogin() {
        val device = prefs.getString("gpending_device", "").orEmpty()
        val deadline = prefs.getLong("gpending_deadline", 0L)
        if (device.isBlank() || deadline <= System.currentTimeMillis()) return
        googleCodePurpose = prefs.getString("gpending_purpose", "yt").orEmpty()
        val code = YtOAuth.DeviceCode(
            device, prefs.getString("gpending_user", "").orEmpty(),
            prefs.getString("gpending_url", "https://www.google.com/device").orEmpty(),
            prefs.getInt("gpending_interval", 5),
            ((deadline - System.currentTimeMillis()) / 1000).toInt(),
        )
        ytPollJob = viewModelScope.launch { pollGoogleCode(code, deadline) }
    }

    private suspend fun pollGoogleCode(code: YtOAuth.DeviceCode, deadline: Long) {
        ytDeviceCode = code
        googleCodeExpired = false
        var intervalSec = code.intervalSec.coerceAtLeast(5)
        var nextPoll = System.currentTimeMillis() + intervalSec * 1000L
        try {
            while (System.currentTimeMillis() < deadline) {
                googleCodeSecondsLeft =
                    ((deadline - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
                if (System.currentTimeMillis() >= nextPoll) {
                    nextPoll = System.currentTimeMillis() + intervalSec * 1000L
                    val poll = try {
                        YtOAuth.pollOnce(code.deviceCode)
                    } catch (e: Exception) {
                        val m = e.message.orEmpty()
                        if ("negato" in m || "scaduto" in m) throw e
                        null // rete transitoria: continuo fino a scadenza vera
                    }
                    when (poll) {
                        is YtOAuth.Poll.Done -> { onGoogleTokens(poll.tokens); return }
                        is YtOAuth.Poll.Pending -> if (poll.slowDown) intervalSec += 5
                        null -> Unit
                    }
                }
                delay(1000)
            }
            googleCodeSecondsLeft = 0
            googleCodeExpired = true
            clearPendingGoogle()
            snack = "Codice scaduto: tocca «Nuovo codice» e riprova con calma"
        } catch (e: Exception) {
            clearPendingGoogle()
            ytDeviceCode = null
            snack = e.message ?: "Accesso Google non riuscito"
        }
    }

    private fun clearPendingGoogle() {
        prefs.edit().remove("gpending_device").remove("gpending_user")
            .remove("gpending_url").remove("gpending_purpose")
            .remove("gpending_interval").remove("gpending_deadline").apply()
    }

    private suspend fun onGoogleTokens(tokens: YtOAuth.Tokens) {
        clearPendingGoogle()
        ytDeviceCode = null
        googleCodeExpired = false
        prefs.edit().putString("yt_access", tokens.access)
            .putString("yt_refresh", tokens.refresh)
            .putString("yt_id_token", tokens.idToken)
            .putLong("yt_expires", tokens.expiresAtMs).apply()
        ytConnected = true
        if (googleCodePurpose == "shazam") {
            snack = runCatching {
                saveShazamSession(ShazamAuth.signInWithGoogle(tokens.access, tokens.idToken))
                syncShazamInternal()
            }.getOrElse { it.message ?: "Accesso Shazam non riuscito" }
        } else {
            snack = "Accesso YouTube Music riuscito, sincronizzo le playlist…"
            syncYt()
        }
    }

    fun cancelYtDeviceLogin() {
        ytPollJob?.cancel()
        clearPendingGoogle()
        ytDeviceCode = null
        googleCodeExpired = false
    }

    fun clearYt() {
        cancelYtDeviceLogin()
        prefs.edit().remove("yt_cookie").remove("yt_access").remove("yt_refresh")
            .remove("yt_expires").apply()
        ytConnected = false
        snack = "Accesso YouTube Music rimosso (le liste importate restano)"
    }

    // --- Shazam: accesso con link via email ---
    fun sendShazamEmailLink(email: String) = importJob {
        val clean = email.trim()
        if (!clean.contains("@")) throw IllegalArgumentException("Inserisci l'email del tuo account Shazam")
        val deepLink = ShazamAuth.sendEmailLink(clean)
        prefs.edit().putString("shazam_email", clean).apply()
        shazamEmail = clean
        if (deepLink) {
            "Email inviata a $clean: apri il link di Shazam, dovrebbe riportarti qui"
        } else {
            "Email inviata a $clean: copia il link ricevuto e incollalo qui sotto"
        }
    }

    fun completeShazamLogin(text: String) = importJob {
        val session = ShazamAuth.completeFromLink(text, shazamEmail)
        saveShazamSession(session)
        "Accesso Shazam riuscito, leggo la tua libreria…".also { syncShazamInternal() }
    }

    private fun saveShazamSession(session: ShazamAuth.Session) {
        prefs.edit().putString("shazam_id_token", session.idToken)
            .putString("shazam_refresh", session.refreshToken)
            .putString("shazam_uid", session.uid)
            .putString("shazam_email", session.email).apply()
        shazamConnected = true
        if (session.email.isNotBlank()) shazamEmail = session.email
    }

    fun clearShazam() {
        prefs.edit().remove("shazam_id_token").remove("shazam_refresh").remove("shazam_uid").apply()
        shazamConnected = false
        snack = "Accesso Shazam rimosso (i brani importati restano)"
    }

    fun syncShazam() = importJob { syncShazamInternal() }

    private suspend fun syncShazamInternal(): String {
        val session = ShazamAuth.Session(
            prefs.getString("shazam_id_token", "").orEmpty(),
            prefs.getString("shazam_refresh", "").orEmpty(),
            prefs.getString("shazam_uid", "").orEmpty(),
            shazamEmail,
        )
        if (session.idToken.isBlank()) throw IllegalStateException("Prima accedi a Shazam")
        val (fresh, songs) = ShazamAuth.fetchLibrary(session)
        saveShazamSession(fresh)
        val existing = importedLists.firstOrNull { it.id == "shazam" }
        val merged = ((existing?.songs ?: emptyList()) + songs)
            .distinctBy { ImportParse.matchKey(it) }
        val matched = matchSongs(merged)
        upsertLists(listOf(ImportedList("shazam", "I miei Shazam", "shazam", matched)))
        return "Shazam: ${matched.count { it.deezerId != null }}/${matched.size} brani abbinati"
    }

    fun syncYt() = importJob {
        if (!ytConnected) throw IllegalStateException("Prima accedi a YouTube Music")
        var result = syncYtInternal(ytClient())
        // Token rifiutato ma non ancora scaduto a orologio: rinnovo forzato
        // e un solo ritentativo, poi errore con causa vera.
        val authFailed = result.first.isEmpty() &&
            result.second.any { "401" in it || "403" in it || "rinnovare" in it }
        if (authFailed && prefs.getString("yt_refresh", "").orEmpty().isNotBlank()) {
            result = syncYtInternal(ytClient(forceRefresh = true))
        }
        val (lists, errors) = result
        if (lists.isEmpty()) {
            throw IllegalStateException(
                "Nessuna lista letta da YouTube Music. Causa: " +
                    (errors.firstOrNull() ?: "libreria vuota sul tuo account") +
                    ". Se l'accesso risulta attivo, tocca «Rimuovi accesso» e rifallo con codice",
            )
        }
        val matched = lists.map { it.copy(songs = matchSongs(it.songs)) }
        upsertLists(matched)
        val total = matched.sumOf { it.songs.size }
        val ok = matched.sumOf { it.matched }
        "YouTube Music: ${matched.size} liste, $ok/$total brani abbinati" +
            if (errors.isEmpty()) "" else " (non lette: ${errors.distinct().joinToString()})"
    }

    /** @return liste lette + errori veri per sezione (mai ingoiati in silenzio). */
    private suspend fun syncYtInternal(
        client: YtMusicClient,
    ): Pair<List<ImportedList>, List<String>> {
        val lists = mutableListOf<ImportedList>()
        val errors = mutableListOf<String>()
        runCatching { client.likedSongs() }.onSuccess { lists += it }
            .onFailure { errors += "piaciuti: ${it.message}" }
        runCatching { client.history() }.onSuccess { lists += it }
            .onFailure { errors += "cronologia: ${it.message}" }
        val refs = runCatching { client.libraryPlaylists() }
            .onFailure { errors += "playlist: ${it.message}" }
            .getOrDefault(emptyList())
        for (ref in refs.take(15)) {
            if (ref.id == "LM") continue
            runCatching { client.playlist(ref.id) }
                .onSuccess { lists += it.copy(title = ref.title.ifBlank { it.title }) }
                .onFailure { errors += "«${ref.title}»: ${it.message}" }
        }
        return lists to errors
    }

    fun importShazamText(text: String) = importJob {
        val songs = mutableListOf<ImportedSong>()
        for (url in ImportParse.urls(text)) {
            when {
                ImportParse.isShazamUrl(url) -> fetchShazamSong(url)?.let { songs += it }
                ImportParse.youtubePlaylistId(url) != null -> {
                    val list = ytClient().playlist(ImportParse.youtubePlaylistId(url)!!)
                    val matched = list.copy(songs = matchSongs(list.songs))
                    upsertLists(listOf(matched))
                    return@importJob "Importata «${matched.title}»: ${matched.matched}/${matched.songs.size} abbinati"
                }
            }
        }
        songs += ImportParse.textLines(text)
        val unique = songs.distinctBy { ImportParse.matchKey(it) }
        if (unique.isEmpty()) {
            throw IllegalArgumentException(
                "Niente da importare: incolla un link Shazam o righe «Artista - Titolo»",
            )
        }
        val existing = importedLists.firstOrNull { it.id == "shazam" }
        val merged = ((existing?.songs ?: emptyList()) + unique)
            .distinctBy { ImportParse.matchKey(it) }
        val matched = matchSongs(merged)
        upsertLists(listOf(ImportedList("shazam", "I miei Shazam", "shazam", matched)))
        "Shazam: ${matched.count { it.deezerId != null }}/${matched.size} brani abbinati"
    }

    fun importFileText(text: String) = importJob {
        val songs = ImportParse.textLines(text)
        if (songs.isEmpty()) {
            throw IllegalArgumentException("File non riconosciuto: servono righe «Artista - Titolo»")
        }
        val matched = matchSongs(songs)
        val list = ImportedList(
            "file:${System.currentTimeMillis()}", "Importati da file", "file", matched,
        )
        upsertLists(listOf(list))
        "File importato: ${list.matched}/${list.songs.size} brani abbinati"
    }

    /** Testo condiviso da altre app (Shazam/YouTube) verso Preezer. */
    fun handleSharedText(text: String) {
        if (text.isBlank()) return
        selectTab(Screen.Library)
        if (ShazamAuth.extractCustomToken(text) != null) completeShazamLogin(text)
        else importShazamText(text)
    }

    /** Salva il token GitHub per leggere le release del repo privato. */
    fun saveUpdateToken(value: String) {
        updateToken = value.trim()
        prefs.edit().putString("update_token", updateToken).apply()
        updateStatus = UpdateStatus.Idle
        updateError = null
    }

    /**
     * Controlla se esiste una release più recente.
     * Con [userInitiated] false gli errori restano silenziosi (nessuna snackbar).
     */
    fun checkForUpdate(userInitiated: Boolean = true) {
        if (updateStatus is UpdateStatus.Checking || updateDownloading) return
        updateStatus = UpdateStatus.Checking
        updateError = null
        if (userInitiated) updateBannerDismissed = false
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { UpdateChecker.fetchLatest(versionName, updateToken, "Preezer/$versionName") }
            }
            result.onSuccess { update ->
                if (update != null) {
                    val cached = File(File(getApplication<Application>().cacheDir, "updates"), UpdateChecker.apkFileName(update.version))
                    downloadedApkPath = cached.takeIf { it.exists() && it.length() > 10_000 }?.absolutePath
                    updateProgress = if (downloadedApkPath != null) 100 else 0
                    updateStatus = UpdateStatus.Available(update)
                } else {
                    downloadedApkPath = null
                    updateStatus = UpdateStatus.UpToDate
                    if (userInitiated) snack = "Preezer è aggiornato ($versionName)"
                }
            }.onFailure { e ->
                val message = e.message ?: "Controllo aggiornamenti non riuscito"
                updateStatus = UpdateStatus.Failed(message)
                if (userInitiated) snack = message
            }
        }
    }

    /** Nasconde il banner di aggiornamento fino al prossimo controllo manuale. */
    fun dismissUpdateBanner() {
        updateBannerDismissed = true
    }

    /** Scarica l'APK dell'aggiornamento disponibile nella cache dell'app. */
    fun downloadUpdate() {
        val update = (updateStatus as? UpdateStatus.Available)?.update ?: return
        if (updateDownloading) return
        updateDownloading = true
        updateProgress = 0
        updateError = null
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    UpdateChecker.downloadApk(
                        getApplication(),
                        update,
                        updateToken,
                        "Preezer/$versionName",
                    ) { percent -> updateProgress = percent }
                }
            }
            updateDownloading = false
            result.onSuccess { file ->
                downloadedApkPath = file.absolutePath
                updateProgress = 100
                snack = "Aggiornamento ${update.version} scaricato: pronto da installare"
            }.onFailure { e ->
                updateError = e.message ?: "Download aggiornamento non riuscito"
                snack = "Download non riuscito: ${e.message}"
            }
        }
    }

    /** Verifica l'APK scaricato e apre il package installer di sistema. */
    fun installUpdate() {
        val path = downloadedApkPath
        if (path == null) {
            updateError = "Scarica prima l'aggiornamento"
            return
        }
        val app = getApplication<Application>()
        val file = File(path)
        if (!file.exists()) {
            downloadedApkPath = null
            updateError = "File aggiornamento mancante: riscarica"
            return
        }
        val currentCode = runCatching {
            PackageInfoCompat.getLongVersionCode(app.packageManager.getPackageInfo(app.packageName, 0))
        }.getOrDefault(0L)
        val problem = UpdateInstaller.verifyApk(app, file, currentCode)
        if (problem != null) {
            updateError = problem
            return
        }
        if (!UpdateInstaller.canInstall(app)) {
            updateError = "Consenti l'installazione di app sconosciute a Preezer, poi tocca Installa di nuovo"
            UpdateInstaller.openInstallPermissionSettings(app)
            return
        }
        updateError = null
        UpdateInstaller.install(app, file).onFailure { e ->
            updateError = e.message ?: "Installazione non avviata"
        }
    }

    private fun autoCheckUpdate() {
        if (updateToken.isNotBlank()) checkForUpdate(userInitiated = false)
    }

    init {
        resumeGoogleLogin()
        autoCheckUpdate()
        if (arl.isNotEmpty()) {
            client.setArl(arl)
            viewModelScope.launch {
                loginState = if (client.login()) Load.Ready(Unit) else Load.Failed(client.lastError ?: "ARL non valido")
                if (loginState is Load.Ready) refreshLibrary()
            }
        }
    }

    /**
     * Carica preferiti e cronologia dall'account e li unisce alla cache locale.
     * Se l'account (o l'ARL) è nuovo, i preferiti locali mancanti vengono riaggiunti
     * all'account in background: cambiare ARL non fa perdere i cuori.
     */
    private fun refreshLibrary() {
        viewModelScope.launch { refreshLibraryNow() }
    }

    /** Sincronizza preferiti e cronologia con Deezer (usato anche dal pull-to-refresh). */
    suspend fun refreshLibraryNow() {
        val serverFavorites = runCatching { client.favoriteTrackIds().toSet() }
        serverFavorites.onSuccess { server ->
            val local = userStore.favorites()
            val merged = server + local
            favoriteIds = merged
            userStore.saveFavorites(merged)
            val missing = local - server
            if (missing.isNotEmpty()) {
                val sem = Semaphore(4)
                coroutineScope {
                    missing.map { id ->
                        async {
                            sem.withPermit { runCatching { client.favoriteSongAdd(id) } }
                        }
                    }.awaitAll()
                }
            }
        }
        val serverRecent = runCatching { client.recentTrackIds() }
        serverRecent.onSuccess { server ->
            val merged = (server + userStore.recent()).distinct().take(50)
            recentPlayedIds = merged
            userStore.saveRecent(merged)
        }
    }

    /** Inserisce il brano subito dopo quello in riproduzione (gesture swipe su riga brano). */
    fun enqueueNext(track: Track) {
        val emptyBefore = player.queue.isEmpty()
        if (player.enqueueNext(track)) {
            snack = if (emptyBefore) {
                "Riproduzione di «${track.displayTitle}»"
            } else {
                "In coda: «${track.displayTitle}»"
            }
        } else {
            snack = "Brano non disponibile"
        }
    }

    /** Ricarica le liste importate salvate localmente. */
    fun reloadImports() {
        importedLists = importStore.load()
    }

    /** Aggiunge/rimuove il brano dai preferiti Deezer (ottimistico, revert + snackbar su errore). */
    fun toggleFavorite(track: Track) {
        val was = track.id in favoriteIds
        favoriteIds = if (was) favoriteIds - track.id else favoriteIds + track.id
        userStore.saveFavorites(favoriteIds)
        viewModelScope.launch {
            val result = runCatching {
                if (was) client.favoriteSongRemove(track.id) else client.favoriteSongAdd(track.id)
            }
            result.onFailure {
                favoriteIds = if (was) favoriteIds + track.id else favoriteIds - track.id
                userStore.saveFavorites(favoriteIds)
                snack = "Preferiti non aggiornati: ${it.message}"
            }
        }
    }

    /** JSON del backup portatile: preferiti, cronologia e liste importate (senza credenziali). */
    fun backupJson(): String = BackupCodec.encode(
        PreezerBackup(
            exportedAt = System.currentTimeMillis(),
            favorites = favoriteIds.sorted(),
            recent = recentPlayedIds,
            importedLists = importedLists,
        ),
    )

    fun backupFileName(): String = BackupCodec.fileName(System.currentTimeMillis())

    fun showMessage(message: String) {
        snack = message
    }

    /** Ripristina preferiti, cronologia e liste importate da un backup JSON. */
    fun restoreBackup(text: String) {
        val backup = runCatching { BackupCodec.decode(text) }.getOrElse {
            snack = "Backup non valido: ${it.message ?: "formato sconosciuto"}"
            return
        }
        val mergedFavorites = favoriteIds + backup.favorites
        favoriteIds = mergedFavorites
        userStore.saveFavorites(mergedFavorites)
        val mergedRecent = (backup.recent + recentPlayedIds).distinct().take(50)
        recentPlayedIds = mergedRecent
        userStore.saveRecent(mergedRecent)
        if (backup.importedLists.isNotEmpty()) upsertLists(backup.importedLists)
        snack = "Backup ripristinato: ${mergedFavorites.size} preferiti, ${importedLists.size} liste"
        if (loginState is Load.Ready) refreshLibrary()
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
        // Preferiti e cronologia restano in cache locale: un nuovo ARL non li cancella.
    }

    /** Scarica il brano completo (MP3 decrittato con ID3) nella cartella Preezer/Download. */
    fun download(track: Track) {
        android.util.Log.i("Preezer", "download richiesto: ${track.displayTitle} id=${track.id}")
        if (track.id in downloadingIds) return
        downloadingIds = downloadingIds + track.id
        snack = "Download di ${track.displayTitle}…"
        viewModelScope.launch {
            val bytesResult = client.downloadTrackBytes(track)
            // Scrittura su MediaStore fuori dal main thread: evita ANR con file grandi.
            val result = bytesResult.mapCatching { bytes ->
                withContext(Dispatchers.IO) { saveToMusic(track, bytes) }
            }
            downloadingIds = downloadingIds - track.id
            downloads = if (result.isSuccess) {
                val name = result.getOrThrow()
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

    fun refreshSearch() {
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

    // Niente release in onCleared: il player appartiene al processo/servizio e deve
    // continuare a suonare in background e in auto anche senza UI.
}

fun Throwable.userMessage(): String = when (this) {
    is it.michde.preezer.data.DeezerException -> "Deezer: $message"
    is java.net.UnknownHostException -> "Nessuna connessione"
    is java.net.SocketTimeoutException -> "Timeout di rete"
    else -> message ?: "Errore imprevisto"
}
