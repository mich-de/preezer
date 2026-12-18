package it.michde.preezer.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import it.michde.preezer.MainActivity
import it.michde.preezer.R
import it.michde.preezer.data.ImportStore
import it.michde.preezer.data.LocalUserStore
import it.michde.preezer.data.Track
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Servizio di riproduzione (foreground, tipo mediaPlayback) con MediaLibrarySession:
 * è la superficie per Android Auto, notifica, lock screen e comandi vocali.
 * Il player è quello unico di [PlaybackEngine], condiviso con la UI telefono.
 *
 * Albero di navigazione volutamente basso e guidabile in sicurezza, in italiano:
 * Preferiti / Ascoltati di recente (solo con ARL), Top brani, Playlist in classifica,
 * Radio, Generi. Toccare un brano in auto imposta come coda l'intera lista da cui
 * proviene, partendo dal brano scelto. Senza ARL le liste pubbliche restano
 * disponibili e i brani suonano come anteprime 30 s: degrada, non crasha.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private lateinit var engine: PlaybackEngine
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var foregroundFallbackPending = false

    /** Liste brani già caricate per contesto: toccare un brano ricostruisce la coda. */
    private val listCache = ConcurrentHashMap<String, List<Track>>()

    /** Voci contenitore (playlist/radio/generi) già caricate: niente rete a ogni apertura. */
    private val containerCache = ConcurrentHashMap<String, List<MediaItem>>()

    /**
     * Se Media3 non ha ancora promosso il servizio a foreground (es. rete lenta in
     * buffering), Android 12+ uccide il processo dopo 5 s. Dopo 2,5 s promuoviamo
     * noi il servizio: con la notifica media se c'è già, altrimenti con una minimale.
     */
    private val foregroundFallback = Runnable {
        foregroundFallbackPending = false
        runCatching {
            val manager = getSystemService(NotificationManager::class.java)
            val existing = manager.activeNotifications
                ?.firstOrNull { it.id == NOTIFICATION_ID }
                ?.notification
            val notification = existing ?: fallbackNotification()
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        }.onFailure {
            android.util.Log.e("Preezer", "foreground fallback fallito: ${it.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundFallbackPending) {
            foregroundFallbackPending = true
            mainHandler.postDelayed(foregroundFallback, 2_500L)
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun fallbackNotification(): android.app.Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.playback_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { setShowBadge(false) }
                manager.createNotificationChannel(channel)
            }
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_preezer)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Riproduzione in corso")
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        engine = PlaybackEngine.get(this)
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, engine.exo, LibraryCallback())
            .setSessionActivity(sessionActivity)
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.playback_channel_name)
                .build()
                .apply { setSmallIcon(R.drawable.ic_stat_preezer) },
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Musica in riproduzione (es. in auto): il servizio resta. In pausa: si chiude,
        // la resumption resta disponibile dalla coda salvata.
        if (!engine.exo.playWhenReady) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(foregroundFallback)
        engine.persist()
        session?.release()
        session = null
        scope.cancel()
        super.onDestroy()
    }

    private fun hasArl(): Boolean =
        getSharedPreferences("preezer", Context.MODE_PRIVATE)
            .getString("arl", "").orEmpty().isNotBlank()

    /**
     * Ogni callback verso Android Auto completa sempre entro [CALLBACK_TIMEOUT_MS]:
     * su timeout/errore risponde il fallback (lista vuota / item originali), mai
     * un future appeso, che in auto è uno spinner infinito. Le API hanno timeout
     * di 30 s: senza questo tetto il browse restava in caricamento per mezzo minuto.
     */
    private fun <T> future(fallback: () -> T, block: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        scope.launch {
            val value = try {
                withTimeoutOrNull(CALLBACK_TIMEOUT_MS) { block() } ?: fallback()
            } catch (e: Exception) {
                android.util.Log.e("Preezer", "callback auto fallita: ${e.message}")
                fallback()
            }
            result.set(value)
        }
        return result
    }

    /** Liste importate lette fuori dal main thread (file su disco). */
    private suspend fun importedLists() =
        withContext(Dispatchers.IO) { ImportStore(this@PlaybackService).load() }

    // --- Catalogo ---------------------------------------------------------------

    /** Brani di un contesto lista (cache + API esistenti), mai eccezioni verso l'auto. */
    private suspend fun tracksForContext(context: String): List<Track> {
        listCache[context]?.let { return it }
        val tracks = runCatching {
            when {
                context == MediaIds.CTX_FAVORITES -> {
                    val local = LocalUserStore(this@PlaybackService).favorites()
                    val server = if (hasArl()) {
                        runCatching { engine.client.favoriteTrackIds() }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    val ids = (server + local).distinct().take(MAX_LIBRARY_IDS)
                    if (ids.isEmpty()) emptyList() else engine.api.tracksByIds(ids)
                }
                context == MediaIds.CTX_RECENT -> {
                    val local = LocalUserStore(this@PlaybackService).recent()
                    val server = if (hasArl()) {
                        runCatching { engine.client.recentTrackIds() }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    val ids = (local + server).distinct().take(MAX_LIBRARY_IDS)
                    if (ids.isEmpty()) emptyList() else engine.api.tracksByIds(ids)
                }
                context == MediaIds.CTX_CHART -> engine.api.chart().tracks.data
                context == MediaIds.CTX_QUEUE -> engine.queue
                MediaIds.contextId(context, "playlist") != null ->
                    engine.api.playlistTracks(MediaIds.contextId(context, "playlist")!!)
                MediaIds.contextId(context, "radio") != null ->
                    engine.api.radioTracks(MediaIds.contextId(context, "radio")!!)
                MediaIds.contextId(context, "genre") != null ->
                    engine.api.genreChart(MediaIds.contextId(context, "genre")!!)
                MediaIds.importedContextId(context) != null -> {
                    val list = importedLists()
                        .firstOrNull { it.id == MediaIds.importedContextId(context) }
                    val ids = list?.songs?.mapNotNull { it.deezerId } ?: emptyList()
                    if (ids.isEmpty()) emptyList() else engine.api.tracksByIds(ids)
                }
                MediaIds.searchQueryOf(context) != null ->
                    engine.api.searchTracks(MediaIds.searchQueryOf(context)!!)
                else -> emptyList()
            }
        }.onFailure {
            android.util.Log.e("Preezer", "catalogo auto $context fallito: ${it.message}")
        }.getOrDefault(emptyList())
            .filter { it.readable }
            .take(MAX_TRACKS)
        engine.registerTracks(tracks)
        if (tracks.isNotEmpty() && context != MediaIds.CTX_QUEUE) {
            if (listCache.size > MAX_LIST_CACHE) listCache.clear()
            listCache[context] = tracks
        }
        return tracks
    }

    private suspend fun childrenOf(parentId: String): List<MediaItem> = when (parentId) {
        // Radici speciali richieste da Android Auto (ripresa / suggeriti).
        MediaIds.ROOT_RECENT ->
            if (engine.queue.isNotEmpty()) trackItems(MediaIds.CTX_QUEUE)
            else trackItems(MediaIds.CTX_RECENT)
        MediaIds.ROOT_SUGGESTED -> trackItems(MediaIds.CTX_CHART)
        MediaIds.ROOT -> buildList {
            if (hasArl()) {
                add(browsableItem(MediaIds.SECTION_FAVORITES, "Preferiti", "I tuoi brani preferiti"))
                add(
                    browsableItem(
                        MediaIds.SECTION_RECENT,
                        "Ascoltati di recente",
                        "La tua cronologia Deezer",
                    ),
                )
            }
            if (importedLists().isNotEmpty()) {
                add(browsableItem(MediaIds.SECTION_IMPORTED, "La tua musica", "YouTube Music e Shazam importati"))
            }
            add(browsableItem(MediaIds.SECTION_CHART, "Top brani", "Classifica Deezer"))
            add(
                browsableItem(
                    MediaIds.SECTION_PLAYLISTS,
                    "Playlist in classifica",
                    "Le playlist più ascoltate",
                ),
            )
            add(browsableItem(MediaIds.SECTION_RADIOS, "Radio", "Mix e radio Deezer"))
            add(browsableItem(MediaIds.SECTION_GENRES, "Generi", "Classifiche per genere"))
        }

        MediaIds.SECTION_IMPORTED -> importedLists()
            .filter { it.matched > 0 }
            .take(MAX_CONTAINERS)
            .map { list ->
                browsableItem(
                    mediaId = MediaIds.imported(list.id),
                    title = list.title,
                    subtitle = "${list.matched} brani",
                )
            }

        MediaIds.SECTION_FAVORITES -> trackItems(MediaIds.CTX_FAVORITES)
        MediaIds.SECTION_RECENT -> trackItems(MediaIds.CTX_RECENT)
        MediaIds.SECTION_CHART -> trackItems(MediaIds.CTX_CHART)

        MediaIds.SECTION_PLAYLISTS -> cachedContainers(parentId) {
            runCatching { engine.api.chart().playlists.data }
                .getOrDefault(emptyList())
                .take(MAX_CONTAINERS)
                .map { playlist ->
                    browsableItem(
                        mediaId = MediaIds.playlist(playlist.id),
                        title = playlist.title,
                        subtitle = listOfNotNull(
                            playlist.owner,
                            playlist.trackCount.takeIf { it > 0 }?.let { "$it brani" },
                        ).joinToString(" · ").ifBlank { null },
                        artworkUri = playlist.pictureMedium,
                    )
                }
        }

        MediaIds.SECTION_RADIOS -> cachedContainers(parentId) {
            runCatching { engine.api.radios() }
                .getOrDefault(emptyList())
                .take(MAX_CONTAINERS)
                .map { radio ->
                    browsableItem(MediaIds.radio(radio.id), radio.title, artworkUri = radio.pictureMedium)
                }
        }

        MediaIds.SECTION_GENRES -> cachedContainers(parentId) {
            runCatching { engine.api.genres() }
                .getOrDefault(emptyList())
                .take(MAX_CONTAINERS)
                .map { genre ->
                    browsableItem(MediaIds.genre(genre.id), genre.name, artworkUri = genre.pictureMedium)
                }
        }

        else -> {
            val context = when {
                MediaIds.importedIdOf(parentId) != null ->
                    MediaIds.importedContext(MediaIds.importedIdOf(parentId)!!)
                MediaIds.containerId(parentId, "playlist") != null ->
                    MediaIds.playlistContext(MediaIds.containerId(parentId, "playlist")!!)
                MediaIds.containerId(parentId, "radio") != null ->
                    MediaIds.radioContext(MediaIds.containerId(parentId, "radio")!!)
                MediaIds.containerId(parentId, "genre") != null ->
                    MediaIds.genreContext(MediaIds.containerId(parentId, "genre")!!)
                else -> null
            }
            if (context != null) trackItems(context) else emptyList()
        }
    }

    private suspend fun cachedContainers(
        key: String,
        load: suspend () -> List<MediaItem>,
    ): List<MediaItem> {
        containerCache[key]?.let { return it }
        val items = load()
        if (items.isNotEmpty()) containerCache[key] = items
        return items
    }

    private suspend fun trackItems(context: String): List<MediaItem> =
        tracksForContext(context).map { it.toBrowseMediaItem(context) }

    /** Risolve un mediaId di brano nel Track corrispondente (registro o API). */
    private suspend fun resolveTrack(mediaId: String): Track? {
        val ref = MediaIds.parseTrack(mediaId) ?: return null
        engine.trackById(ref.trackId)?.let { return it }
        if (ref.context != null) {
            tracksForContext(ref.context).firstOrNull { it.id == ref.trackId }?.let { return it }
        }
        return runCatching { engine.api.freshTrack(ref.trackId) }.getOrNull()
            ?.also { engine.registerTracks(listOf(it)) }
    }

    private fun paged(items: List<MediaItem>, page: Int, pageSize: Int): ImmutableList<MediaItem> {
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) {
            return ImmutableList.copyOf(if (page == 0) items else emptyList())
        }
        val from = page * pageSize
        if (from >= items.size) return ImmutableList.of()
        return ImmutableList.copyOf(items.subList(from, minOf(from + pageSize, items.size)))
    }

    // --- Callback sessione --------------------------------------------------------

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val rootId = when {
                params?.isRecent == true -> MediaIds.ROOT_RECENT
                params?.isSuggested == true -> MediaIds.ROOT_SUGGESTED
                else -> MediaIds.ROOT
            }
            val root = MediaItem.Builder()
                .setMediaId(rootId)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Preezer")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build(),
                )
                .build()
            return future({ LibraryResult.ofItem(root, params) }) { LibraryResult.ofItem(root, params) }
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            future({ LibraryResult.ofItemList(ImmutableList.of(), params) }) {
                LibraryResult.ofItemList(paged(childrenOf(parentId), page, pageSize), params)
            }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            future({ LibraryResult.ofError(LibraryResult.RESULT_ERROR_UNKNOWN) }) {
            val item = when {
                mediaId == MediaIds.ROOT ->
                    browsableItem(MediaIds.ROOT, "Preezer")
                mediaId.startsWith("section:") ->
                    browsableItem(mediaId, sectionTitle(mediaId))
                MediaIds.parseTrack(mediaId) != null ->
                    resolveTrack(mediaId)?.toBrowseMediaItem(
                        MediaIds.parseTrack(mediaId)?.context ?: MediaIds.CTX_CHART,
                    )
                MediaIds.containerId(mediaId, "playlist") != null -> {
                    val id = MediaIds.containerId(mediaId, "playlist")!!
                    val playlist = runCatching { engine.api.playlist(id) }.getOrNull()
                    browsableItem(
                        mediaId,
                        playlist?.title ?: "Playlist",
                        artworkUri = playlist?.pictureMedium,
                    )
                }
                else -> browsableItem(mediaId, "Preezer")
            }
            if (item != null) {
                LibraryResult.ofItem(item, null)
            } else {
                LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            scope.launch {
                val count = try {
                    withTimeoutOrNull(CALLBACK_TIMEOUT_MS) {
                        tracksForContext(MediaIds.searchContext(query)).size
                    } ?: 0
                } catch (e: Exception) {
                    0
                }
                session.notifySearchResultChanged(browser, query, count, params)
            }
            return future({ LibraryResult.ofVoid(params) }) { LibraryResult.ofVoid(params) }
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            future({ LibraryResult.ofItemList(ImmutableList.of(), params) }) {
            val context = MediaIds.searchContext(query)
            LibraryResult.ofItemList(paged(trackItems(context), page, pageSize), params)
        }

        /**
         * Riproduzione da auto/voce: un singolo brano con contesto diventa l'intera
         * lista come coda; una search query ("riproduci X su Preezer") diventa i
         * risultati di ricerca; più brani espliciti restano quelli, in ordine.
         */
        override fun onSetMediaItems(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            future({
                MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs)
            }) {
            val searchQuery = mediaItems.firstOrNull()
                ?.requestMetadata?.searchQuery?.takeIf { it.isNotBlank() }
            when {
                searchQuery != null -> {
                    val results = tracksForContext(MediaIds.searchContext(searchQuery))
                    if (results.isEmpty()) {
                        MediaSession.MediaItemsWithStartPosition(
                            emptyList(), C.INDEX_UNSET, C.TIME_UNSET,
                        )
                    } else {
                        val (items, start) = engine.adoptQueue(results, results.first().id)
                        MediaSession.MediaItemsWithStartPosition(items, start, 0L)
                    }
                }

                mediaItems.size == 1 -> {
                    val ref = MediaIds.parseTrack(mediaItems.single().mediaId)
                    val contextTracks = ref?.context?.let { tracksForContext(it) }.orEmpty()
                    if (ref != null && contextTracks.isNotEmpty()) {
                        val (items, start) = engine.adoptQueue(contextTracks, ref.trackId)
                        MediaSession.MediaItemsWithStartPosition(items, start, startPositionMs)
                    } else {
                        val track = mediaItems.single().mediaId
                            .let { resolveTrack(it) }
                        if (track != null) {
                            val (items, start) = engine.adoptQueue(listOf(track), track.id)
                            MediaSession.MediaItemsWithStartPosition(items, start, startPositionMs)
                        } else {
                            MediaSession.MediaItemsWithStartPosition(
                                mediaItems, startIndex, startPositionMs,
                            )
                        }
                    }
                }

                else -> {
                    val tracks = mediaItems.mapNotNull { resolveTrack(it.mediaId) }
                    if (tracks.isEmpty()) {
                        MediaSession.MediaItemsWithStartPosition(
                            mediaItems, startIndex, startPositionMs,
                        )
                    } else {
                        val startId = tracks.getOrNull(startIndex.coerceAtLeast(0))?.id
                        val (items, start) = engine.adoptQueue(tracks, startId)
                        MediaSession.MediaItemsWithStartPosition(items, start, startPositionMs)
                    }
                }
            }
        }

        override fun onAddMediaItems(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = future({ mediaItems }) {
            val searchQuery = mediaItems.firstOrNull()
                ?.requestMetadata?.searchQuery?.takeIf { it.isNotBlank() }
            val tracks = if (searchQuery != null) {
                tracksForContext(MediaIds.searchContext(searchQuery))
            } else {
                mediaItems.mapNotNull { resolveTrack(it.mediaId) }
            }
            if (tracks.isEmpty()) mediaItems else engine.appendToQueue(tracks)
        }

        override fun onPlaybackResumption(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            future({
                MediaSession.MediaItemsWithStartPosition(
                    emptyList(), C.INDEX_UNSET, C.TIME_UNSET,
                )
            }) {
            val resumption = engine.resumption()
            if (resumption == null) {
                MediaSession.MediaItemsWithStartPosition(
                    emptyList(), C.INDEX_UNSET, C.TIME_UNSET,
                )
            } else {
                val (items, start, position) = resumption
                MediaSession.MediaItemsWithStartPosition(items, start, position)
            }
        }

        private fun sectionTitle(mediaId: String): String = when (mediaId) {
            MediaIds.SECTION_FAVORITES -> "Preferiti"
            MediaIds.SECTION_RECENT -> "Ascoltati di recente"
            MediaIds.SECTION_CHART -> "Top brani"
            MediaIds.SECTION_PLAYLISTS -> "Playlist in classifica"
            MediaIds.SECTION_RADIOS -> "Radio"
            MediaIds.SECTION_GENRES -> "Generi"
            else -> "Preezer"
        }
    }

    private companion object {
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "preezer_playback"

        /** Liste in auto corte e sicure da scorrere guidando. */
        const val MAX_TRACKS = 50
        const val MAX_CONTAINERS = 30
        const val MAX_LIST_CACHE = 64

        /** Tetto per ogni callback auto: oltre, fallback immediato (niente spinner). */
        const val CALLBACK_TIMEOUT_MS = 8_000L

        /** Preferiti/recenti: ogni id è una richiesta API, cap prudente. */
        const val MAX_LIBRARY_IDS = 30
    }
}
