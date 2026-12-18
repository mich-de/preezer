package it.michde.preezer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class Tab(val screen: Screen, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab(Screen.Home, "Home", Icons.Home),
    Tab(Screen.Explore, "Esplora", Icons.Explore),
    Tab(Screen.Library, "La tua musica", Icons.Heart),
    Tab(Screen.Search, "Cerca", Icons.Search),
)

/** Telefono: barra in basso. Tablet e TV (≥600dp): rail laterale, più comodo con il telecomando. */
@Composable
fun PreezerApp(vm: AppViewModel) {
    val context = LocalContext.current
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val states = rememberSaveableStateHolder()
    val actions = remember(vm) {
        Actions(vm) { type, id ->
            vm.player.pause()
            openInDeezer(context, type, id)
        }
    }

    var playerOpen by rememberSaveable { mutableStateOf(false) }

    // Tasto indietro: prima chiude il player intero, poi risale la pila di schermate.
    BackHandler(enabled = playerOpen) { playerOpen = false }
    BackHandler(enabled = !playerOpen && vm.stack.size > 1) { vm.back() }

    val snackState = remember { SnackbarHostState() }
    LaunchedEffect(vm.snack) {
        vm.snack?.let {
            snackState.showSnackbar(it)
            vm.clearSnack()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackState) },
            bottomBar = {
                if (!wide) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = vm.rootTab == tab.screen,
                                onClick = { vm.selectTab(tab.screen) },
                                icon = { Icon(tab.icon, contentDescription = null) },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                MaterialTheme.colorScheme.background,
                            ),
                        ),
                    )
                    .padding(padding),
            ) {
                Row(Modifier.fillMaxSize()) {
                    if (wide) {
                        NavigationRail(windowInsets = WindowInsets(0), containerColor = MaterialTheme.colorScheme.background) {
                            tabs.forEach { tab ->
                                NavigationRailItem(
                                    selected = vm.rootTab == tab.screen,
                                    onClick = { vm.selectTab(tab.screen) },
                                    icon = { Icon(tab.icon, contentDescription = null) },
                                    label = { Text(tab.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    ),
                                )
                            }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxSize()) {
                        TopBar(vm)
                        UpdateBanner(vm)
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val screen = vm.current
                            states.SaveableStateProvider(screen.key) { ScreenContent(screen, actions) }
                        }
                        MiniPlayer(vm, actions, onExpand = { playerOpen = true })
                    }
                }
            }
        }
        if (playerOpen && vm.player.current != null) {
            PlayerScreen(
                vm = vm,
                onCollapse = { playerOpen = false },
                onOpen = { type, id ->
                    playerOpen = false
                    vm.player.pause()
                    openInDeezer(context, type, id)
                },
                onArtist = { artist ->
                    playerOpen = false
                    vm.open(Screen.ArtistDetail(artist.id, artist.name))
                },
            )
        }
    }

    vm.crashLog?.let { log -> CrashDialog(log, onDismiss = { vm.dismissCrashLog() }) }
}

/** Banner aggiornamento disponibile: scarica l'APK e apre l'installazione di sistema. */
@Composable
private fun UpdateBanner(vm: AppViewModel) {
    val update = (vm.updateStatus as? UpdateStatus.Available)?.update ?: return
    if (vm.updateBannerDismissed) return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Update,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(
                        "Aggiornamento ${update.version} disponibile",
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (vm.downloadedApkPath != null) "Scaricato: pronto da installare" else "Versione installata: ${vm.versionName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!vm.updateDownloading) {
                    Button(
                        onClick = {
                            if (vm.downloadedApkPath != null) vm.installUpdate() else vm.downloadUpdate()
                        },
                    ) { Text(if (vm.downloadedApkPath != null) "Installa" else "Scarica") }
                }
                IconButton(onClick = { vm.dismissUpdateBanner() }) {
                    Icon(Icons.Close, contentDescription = "Chiudi")
                }
            }
            if (vm.updateDownloading) {
                LinearProgressIndicator(
                    progress = { vm.updateProgress / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
            vm.updateError?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** Dettagli dell'ultimo crash non gestito, con possibilità di copiarli. */
@Composable
private fun CrashDialog(log: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Preezer si era chiusa in modo imprevisto") },
        text = {
            Column {
                Text("Dettagli tecnici dell'ultimo errore:", style = MaterialTheme.typography.bodySmall)
                Text(
                    log,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(top = 8.dp).verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Chiudi") } },
        dismissButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }) { Text("Copia dettagli") }
        },
    )
}

@Composable
private fun TopBar(vm: AppViewModel) {
    val title = when (val s = vm.current) {
        Screen.Home -> "Preezer"
        Screen.Search -> "Cerca"
        Screen.Settings -> "Impostazioni"
        Screen.Explore -> "Esplora"
        Screen.Favorites -> "Preferiti"
        Screen.Library -> "La tua musica"
        is Screen.ImportedDetail -> s.title
        is Screen.ArtistDetail -> s.name
        is Screen.AlbumDetail -> s.title
        is Screen.PlaylistDetail -> s.title
        is Screen.GenreDetail -> s.name
        is Screen.RadioDetail -> s.title
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
    ) {
        if (vm.stack.size > 1) {
            IconButton(onClick = { vm.back() }) { Icon(Icons.Back, contentDescription = "Indietro") }
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.5).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        if (vm.current != Screen.Search) {
            IconButton(onClick = { vm.selectTab(Screen.Search) }) {
                Icon(Icons.Search, contentDescription = "Cerca")
            }
        }
        IconButton(onClick = { vm.selectTab(Screen.Settings) }) {
            Icon(Icons.Settings, contentDescription = "Impostazioni")
        }
    }
}

/** Mini player in stile Deezer: pillola viola flottante, play a sinistra, cuore e frecce a destra.
 *  Tocca il testo/la pillola per aprire il player completo. */
@Composable
private fun MiniPlayer(vm: AppViewModel, actions: Actions, onExpand: () -> Unit) {
    val player = vm.player
    val track = player.current ?: return
    val favorite = track.id in vm.favoriteIds
    Surface(
        onClick = onExpand,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
            IconButton(onClick = player::toggle) {
                if (player.isBuffering) {
                    CircularProgressIndicator(
                        Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                } else {
                    Icon(
                        if (player.isPlaying) Icons.Pause else Icons.Play,
                        contentDescription = if (player.isPlaying) "Pausa" else "Riproduci",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(
                    track.displayTitle,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val artist = track.artist
                if (artist != null) {
                    Text(
                        artist.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { vm.open(Screen.ArtistDetail(artist.id, artist.name)) }
                            .padding(vertical = 2.dp),
                    )
                } else {
                    Text(
                        track.artist?.name.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = { vm.toggleFavorite(track) }) {
                Icon(
                    Icons.Heart,
                    contentDescription = if (favorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                    tint = if (favorite) Color.White else Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(24.dp),
                )
            }
            IconButton(onClick = player::previous) {
                Icon(Icons.Previous, contentDescription = "Precedente", tint = Color.White, modifier = Modifier.size(26.dp))
            }
            IconButton(onClick = player::next) {
                Icon(Icons.Next, contentDescription = "Successivo", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
    }
}
