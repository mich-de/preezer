package it.michde.preezer.ui

import android.content.pm.PackageManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

private data class Tab(val screen: Screen, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab(Screen.Home, "Home", Icons.Home),
    Tab(Screen.Explore, "Esplora", Icons.Explore),
    Tab(Screen.Library, "La tua musica", Icons.Heart),
    Tab(Screen.Search, "Cerca", Icons.Search),
)

private val tabScreens = tabs.map { it.screen }

/** Telefono: barra in basso. Tablet e TV (≥600dp): rail laterale, più comodo con il telecomando. */
@Composable
fun PreezerApp(vm: AppViewModel) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 600
    val isTv = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val states = rememberSaveableStateHolder()
    val actions = remember(vm) {
        Actions(vm) { type, id ->
            vm.player.pause()
            openInDeezer(context, type, id)
        }
    }

    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var playerBackProgress by remember { mutableFloatStateOf(0f) }
    var navBackProgress by remember { mutableFloatStateOf(0f) }

    // Gesto indietro predittivo: prima chiude il player intero con animazione progressiva,
    // poi risale la pila di schermate mostrando quella sottostante.
    PredictiveBackHandler(enabled = playerOpen) { progress ->
        try {
            progress.collect { event -> playerBackProgress = event.progress }
            playerBackProgress = 0f
            playerOpen = false
        } catch (_: CancellationException) {
            playerBackProgress = 0f
        }
    }
    PredictiveBackHandler(enabled = !playerOpen && vm.stack.size > 1) { progress ->
        try {
            progress.collect { event -> navBackProgress = event.progress }
            navBackProgress = 0f
            vm.back()
        } catch (_: CancellationException) {
            navBackProgress = 0f
        }
    }

    // Pager orizzontale per scorrere con il dito tra le 4 schede principali.
    val rootTabIndex = tabScreens.indexOf(vm.rootTab)
    val pagerState = rememberPagerState(initialPage = rootTabIndex.coerceAtLeast(0)) { tabs.size }
    var syncingTabFromVm by remember { mutableStateOf(false) }

    LaunchedEffect(rootTabIndex) {
        if (rootTabIndex >= 0 && pagerState.currentPage != rootTabIndex) {
            syncingTabFromVm = true
            try {
                pagerState.animateScrollToPage(rootTabIndex)
            } finally {
                syncingTabFromVm = false
            }
        }
    }
    LaunchedEffect(pagerState.settledPage, syncingTabFromVm) {
        if (!syncingTabFromVm && vm.stack.size == 1 && vm.current in tabScreens) {
            val settled = tabScreens[pagerState.settledPage]
            if (vm.rootTab != settled) vm.selectTab(settled)
        }
    }

    val activeTabScreen = if (vm.stack.size == 1 && vm.current in tabScreens) {
        tabScreens.getOrElse(pagerState.targetPage) { vm.rootTab }
    } else {
        vm.rootTab
    }

    // Swipe da bordo sinistro in-app per tornare indietro dalle schermate di dettaglio.
    val screenWidthPx = with(density) { config.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)
    val edgeZonePx = with(density) { 28.dp.toPx() }
    val edgeBackThresholdPx = (screenWidthPx * 0.26f).coerceAtMost(with(density) { 120.dp.toPx() })
    var edgeDragPx by remember(vm.current.key) { mutableFloatStateOf(0f) }
    var isEdgeDragging by remember(vm.current.key) { mutableStateOf(false) }
    var edgeCrossed by remember(vm.current.key) { mutableStateOf(false) }

    val animEdgeDrag by animateFloatAsState(
        targetValue = edgeDragPx,
        animationSpec = if (isEdgeDragging) tween(0) else spring(stiffness = Spring.StiffnessMediumLow),
        label = "edgeBack",
    )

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
                                selected = activeTabScreen == tab.screen,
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
                                    selected = activeTabScreen == tab.screen,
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
                        TopBar(vm, activeTabScreen)
                        UpdateBanner(vm)
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val currentScreen = vm.current
                            val onRootTab = vm.stack.size == 1 && currentScreen in tabScreens
                            val previousScreen = vm.stack.getOrNull(vm.stack.lastIndex - 1)
                            val backSlidePx = animEdgeDrag + navBackProgress * (screenWidthPx * 0.38f)
                            val backFraction = (backSlidePx / screenWidthPx).coerceIn(0f, 1f)

                            // Su telefono/tablet il pager resta montato sotto i dettagli: ritorno istantaneo e anteprima live durante lo swipe indietro.
                            if (!isTv || onRootTab) {
                                HorizontalPager(
                                    state = pagerState,
                                    userScrollEnabled = !isTv && onRootTab,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            if (!onRootTab && previousScreen in tabScreens && backSlidePx > 1f) {
                                                translationX = -with(density) { 28.dp.toPx() } * (1f - backFraction)
                                            }
                                        },
                                ) { page ->
                                    val tabScreen = tabs[page].screen
                                    states.SaveableStateProvider(tabScreen.key) {
                                        ScreenContent(tabScreen, actions)
                                    }
                                }
                            }

                            if (!onRootTab) {
                                // Se la schermata precedente è un altro dettaglio (non un tab), mostrala sotto durante lo swipe indietro.
                                if (previousScreen != null && previousScreen !in tabScreens && backSlidePx > 1f) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                translationX = -with(density) { 28.dp.toPx() } * (1f - backFraction)
                                            }
                                            .background(MaterialTheme.colorScheme.background),
                                    ) {
                                        states.SaveableStateProvider(previousScreen.key) {
                                            ScreenContent(previousScreen, actions)
                                        }
                                    }
                                }

                                if (backSlidePx > 1f) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.28f * (1f - backFraction))),
                                    )
                                }

                                val detailScale = 1f - (navBackProgress * 0.04f)
                                val detailCorner = if (backSlidePx > 2f) 20.dp else 0.dp
                                Surface(
                                    color = MaterialTheme.colorScheme.background,
                                    shape = RoundedCornerShape(topStart = detailCorner, bottomStart = detailCorner),
                                    shadowElevation = if (backSlidePx > 2f) 10.dp else 0.dp,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            translationX = backSlidePx
                                            scaleX = detailScale
                                            scaleY = detailScale
                                        }
                                        .then(
                                            if (!isTv && vm.stack.size > 1) {
                                                Modifier.pointerInput(currentScreen.key, vm.stack.size) {
                                                    awaitEachGesture {
                                                        val down = awaitFirstDown(requireUnconsumed = false)
                                                        if (down.position.x > edgeZonePx) return@awaitEachGesture
                                                        var overSlop = 0f
                                                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                                            if (over > 0f) {
                                                                change.consume()
                                                                overSlop = over
                                                            }
                                                        } ?: return@awaitEachGesture

                                                        isEdgeDragging = true
                                                        edgeCrossed = false
                                                        edgeDragPx = overSlop.coerceAtLeast(0f)

                                                        val completed = horizontalDrag(drag.id) { change ->
                                                            val dx = change.positionChange().x
                                                            change.consume()
                                                            edgeDragPx = (edgeDragPx + dx).coerceIn(0f, screenWidthPx)
                                                            val now = edgeDragPx >= edgeBackThresholdPx
                                                            if (now && !edgeCrossed) {
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                            edgeCrossed = now
                                                        }

                                                        val finalDrag = edgeDragPx
                                                        isEdgeDragging = false
                                                        edgeDragPx = 0f
                                                        edgeCrossed = false
                                                        if (completed && finalDrag >= edgeBackThresholdPx) {
                                                            vm.back()
                                                        }
                                                    }
                                                }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                                        Color.Transparent,
                                                    ),
                                                ),
                                            ),
                                    ) {
                                        states.SaveableStateProvider(currentScreen.key) {
                                            ScreenContent(currentScreen, actions)
                                        }
                                    }
                                }
                            }
                        }
                        MiniPlayer(vm, actions, onExpand = { playerOpen = true })
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = playerOpen && vm.player.current != null,
            enter = slideInVertically(initialOffsetY = { it / 3 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 3 }) + fadeOut(),
        ) {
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
                backProgress = playerBackProgress,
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
private fun TopBar(vm: AppViewModel, activeTabScreen: Screen) {
    val activeScreen = if (vm.stack.size == 1 && vm.current in tabScreens) activeTabScreen else vm.current
    val title = when (val s = activeScreen) {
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
        if (activeScreen != Screen.Search) {
            IconButton(onClick = { vm.selectTab(Screen.Search) }) {
                Icon(Icons.Search, contentDescription = "Cerca")
            }
        }
        IconButton(onClick = { if (vm.current != Screen.Settings) vm.open(Screen.Settings) }) {
            Icon(Icons.Settings, contentDescription = "Impostazioni")
        }
    }
}

/** Mini player in stile Deezer: pillola viola flottante, play a sinistra, cuore e frecce a destra.
 *  Tocca o scorri verso l'alto per aprire il player completo; scorri a sinistra/destra per cambiare brano. */
@Composable
private fun MiniPlayer(vm: AppViewModel, actions: Actions, onExpand: () -> Unit) {
    val player = vm.player
    val track = player.current ?: return
    val favorite = track.id in vm.favoriteIds
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val upThreshold = with(density) { 36.dp.toPx() }
    val skipThreshold = with(density) { 56.dp.toPx() }
    val maxHoriz = with(density) { 110.dp.toPx() }
    val maxUp = with(density) { 36.dp.toPx() }

    var dragX by remember(track.id) { mutableStateOf(0f) }
    var dragY by remember(track.id) { mutableStateOf(0f) }
    var axis by remember(track.id) { mutableStateOf(0) } // 0 = nessuno, 1 = orizzontale, 2 = verticale
    var dragging by remember(track.id) { mutableStateOf(false) }
    var crossed by remember(track.id) { mutableStateOf(false) }

    val animX by animateFloatAsState(
        targetValue = dragX,
        animationSpec = if (dragging) tween(0) else spring(stiffness = Spring.StiffnessMedium),
        label = "miniX",
    )
    val animY by animateFloatAsState(
        targetValue = dragY,
        animationSpec = if (dragging) tween(0) else spring(stiffness = Spring.StiffnessMedium),
        label = "miniY",
    )

    Surface(
        onClick = onExpand,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .graphicsLayer {
                translationX = animX
                translationY = animY
            }
            .pointerInput(track.id, onExpand) {
                detectDragGestures(
                    onDragStart = {
                        dragging = true
                        axis = 0
                        crossed = false
                    },
                    onDrag = { change, amount ->
                        if (axis == 0) {
                            axis = if (abs(amount.x) >= abs(amount.y)) 1 else 2
                        }
                        change.consume()
                        if (axis == 1) {
                            dragX = (dragX + amount.x).coerceIn(-maxHoriz, maxHoriz)
                            val now = abs(dragX) >= skipThreshold
                            if (now && !crossed) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            crossed = now
                        } else {
                            dragY = (dragY + amount.y).coerceIn(-maxUp, 0f)
                            val now = -dragY >= upThreshold * 0.85f
                            if (now && !crossed) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            crossed = now
                        }
                    },
                    onDragEnd = {
                        dragging = false
                        val fx = dragX
                        val fy = dragY
                        val usedAxis = axis
                        dragX = 0f
                        dragY = 0f
                        axis = 0
                        crossed = false
                        if (usedAxis == 1) {
                            when {
                                fx <= -skipThreshold -> player.next()
                                fx >= skipThreshold -> player.previous()
                            }
                        } else if (usedAxis == 2 && -fy >= upThreshold * 0.85f) {
                            onExpand()
                        }
                    },
                    onDragCancel = {
                        dragging = false
                        dragX = 0f
                        dragY = 0f
                        axis = 0
                        crossed = false
                    },
                )
            },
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
