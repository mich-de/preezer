package it.michde.preezer.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import it.michde.preezer.R
import it.michde.preezer.data.Artist
import it.michde.preezer.data.LyricsParser
import it.michde.preezer.data.TrackLyrics
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private val NeonPurple = Color(0xFFA03EFF)
private val NeonPurpleBright = Color(0xFFB45CFF)
private val MutedLabel = Color(0xFFA39BB5)

// Coordinate calibrate sul PNG 3D `vinyl_tonearm.png` (563x768, centro esatto del perno cardanico).
private const val TONEARM_ASPECT = 563f / 768f
private const val TONEARM_PIVOT_X = 0.7244f
private const val TONEARM_PIVOT_Y = 0.2760f

/** Player a schermo intero fotorealistico con vinile Picture-Disc rotante e braccetto 3D animato. */
@Composable
fun PlayerScreen(
    vm: AppViewModel,
    onCollapse: () -> Unit,
    onOpen: (DeezerLink, Long) -> Unit,
    onArtist: (Artist) -> Unit,
    backProgress: Float = 0f,
) {
    val track = vm.player.current ?: return
    val haptic = LocalHapticFeedback.current
    var pos by remember { mutableLongStateOf(vm.player.positionMs()) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }

    val density = LocalDensity.current
    val dismissThreshold = with(density) { 104.dp.toPx() }
    val openLyricsThreshold = with(density) { 68.dp.toPx() }
    val maxUpPull = with(density) { 40.dp.toPx() }
    val backSlidePx = with(density) { 140.dp.toPx() }
    val coverThreshold = with(density) { 68.dp.toPx() }
    val maxCoverDrag = with(density) { 180.dp.toPx() }
    var dismissDrag by remember { mutableFloatStateOf(0f) }
    var isDismissDragging by remember { mutableStateOf(false) }
    var upPullCrossed by remember { mutableStateOf(false) }
    var coverDrag by remember(track.id) { mutableFloatStateOf(0f) }
    var isCoverDragging by remember(track.id) { mutableStateOf(false) }
    var coverCrossed by remember(track.id) { mutableStateOf(false) }
    var heartBurst by remember { mutableStateOf(false) }
    var karaokeOpen by rememberSaveable { mutableStateOf(false) }
    var karaokeFullScreen by rememberSaveable { mutableStateOf(false) }
    var fullKaraokeBackProgress by remember { mutableFloatStateOf(0f) }

    // Tasto/gesto indietro: se le lyrics sono a pieno schermo torna prima al player, senza chiuderlo tutto.
    PredictiveBackHandler(enabled = karaokeFullScreen) { progress ->
        try {
            progress.collect { event -> fullKaraokeBackProgress = event.progress }
            fullKaraokeBackProgress = 0f
            karaokeFullScreen = false
        } catch (_: CancellationException) {
            fullKaraokeBackProgress = 0f
        }
    }
    var lyricsState by remember(track.id) {
        mutableStateOf<Load<TrackLyrics?>>(
            vm.lyrics.cached(track.id)?.let { Load.Ready(it) } ?: Load.Loading,
        )
    }

    // Pre-carica i testi sincronizzati (Deezer gw-light -> fallback LRCLIB) a ogni cambio brano.
    LaunchedEffect(track.id) {
        val cached = vm.lyrics.cached(track.id)
        if (cached != null) {
            lyricsState = Load.Ready(cached)
            return@LaunchedEffect
        }
        lyricsState = Load.Loading
        lyricsState = try {
            Load.Ready(vm.lyrics.getLyrics(track))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(e.userMessage())
        }
    }

    // Rotazione continua con inerzia morbida: accelera in play e decelera fino a fermarsi in pausa senza resettare l'angolo.
    var discAngle by remember(track.id) { mutableFloatStateOf(0f) }
    val spinning = vm.player.isPlaying && !vm.player.isBuffering
    val spinFactor by animateFloatAsState(
        targetValue = if (spinning) 1f else 0f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "vinylSpinFactor",
    )
    LaunchedEffect(spinFactor > 0.001f, track.id) {
        if (spinFactor <= 0.001f) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
            lastNanos = now
            discAngle = (discAngle + dtSec * 24f * spinFactor) % 360f
        }
    }

    val animatedDismiss by animateFloatAsState(
        targetValue = dismissDrag,
        animationSpec = if (isDismissDragging) tween(0) else spring(stiffness = Spring.StiffnessMediumLow),
        label = "playerDismiss",
    )
    val animatedCover by animateFloatAsState(
        targetValue = coverDrag,
        animationSpec = if (isCoverDragging) tween(0) else spring(stiffness = Spring.StiffnessMediumLow),
        label = "coverSwipe",
    )
    val heartScale by animateFloatAsState(
        targetValue = if (heartBurst) 1.15f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "heartScale",
    )

    LaunchedEffect(heartBurst) {
        if (heartBurst) {
            delay(550)
            heartBurst = false
        }
    }

    // Posizione ad alta frequenza (33 ms ~30fps in modalità Karaoke per sweep laser fluido, 200 ms sul vinile).
    val highFreqClock = karaokeOpen || karaokeFullScreen
    LaunchedEffect(vm.player.isPlaying, track.id, highFreqClock) {
        val stepMs = if (highFreqClock) 33L else 200L
        while (true) {
            pos = vm.player.positionMs()
            if (!vm.player.isPlaying) break
            delay(stepMs)
        }
    }

    val duration = vm.player.durationMs()
    val trackProgress = when {
        dragging -> dragValue
        duration > 0 -> (pos.toFloat() / duration).coerceIn(0f, 1f)
        else -> 0f
    }

    // Braccetto 3D: -12° sul solco esterno-medio che avanza dolcemente fino a -3.5° verso fine brano; -35° parcheggiato fuori dal vinile in pausa.
    val armTargetDeg = if (vm.player.isPlaying) (-12.0f + trackProgress * 8.5f) else -35.0f
    val armAngle by animateFloatAsState(
        targetValue = armTargetDeg,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow),
        label = "tonearmAngle",
    )

    val visualOffsetY = if (animatedDismiss >= 0f) animatedDismiss else (animatedDismiss * 0.45f).coerceAtLeast(-maxUpPull)
    val totalTranslateY = visualOffsetY + backProgress * backSlidePx
    val sheetCorner = if (totalTranslateY > 4f || backProgress > 0.01f) 28.dp else 0.dp
    val sheetScale = 1f - (backProgress * 0.06f)
    val favorite = track.id in vm.favoriteIds
    val downloaded = track.id in vm.downloadedIds
    val downloading = track.id in vm.downloadingIds

    Box(Modifier.fillMaxSize()) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = totalTranslateY
                scaleX = sheetScale
                scaleY = sheetScale
            }
            .clip(RoundedCornerShape(topStart = sheetCorner, topEnd = sheetCorner))
            .background(Color(0xFF0A0612))
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to Color(0xFF231040),
                        0.42f to Color(0xFF1A0B31),
                        0.78f to Color(0xFF0F071C),
                        1.00f to Color(0xFF090510),
                    ),
                ),
            )
            .pointerInput(onCollapse, karaokeOpen, karaokeFullScreen) {
                if (karaokeOpen || karaokeFullScreen) return@pointerInput
                detectVerticalDragGestures(
                    onDragStart = {
                        isDismissDragging = true
                        upPullCrossed = false
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        dismissDrag += dragAmount
                        val nowUp = dismissDrag <= -openLyricsThreshold
                        if (nowUp && !upPullCrossed) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        upPullCrossed = nowUp
                    },
                    onDragEnd = {
                        isDismissDragging = false
                        val finalDrag = dismissDrag
                        dismissDrag = 0f
                        upPullCrossed = false
                        when {
                            finalDrag > dismissThreshold -> onCollapse()
                            finalDrag <= -openLyricsThreshold -> karaokeFullScreen = true
                        }
                    },
                    onDragCancel = {
                        isDismissDragging = false
                        dismissDrag = 0f
                        upPullCrossed = false
                    },
                )
            },
    ) {
        // Alone ambientale viola soffuso dietro la zona del giradischi.
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF4B1D8C).copy(alpha = 0.34f),
                        Color(0xFF250E47).copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.36f),
                    radius = size.minDimension * 0.72f,
                ),
                center = Offset(size.width * 0.5f, size.height * 0.36f),
                radius = size.minDimension * 0.72f,
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 10.dp),
        ) {
            // Pillola drag superiore.
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
                    .size(width = 46.dp, height = 4.5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.24f)),
            )

            // Riga in alto: chevron sottile + etichetta BRANO / KARAOKE LIVE e titolo album (trascinabile giù anche in Karaoke).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(onCollapse, karaokeOpen) {
                        if (!karaokeOpen) return@pointerInput
                        detectVerticalDragGestures(
                            onDragStart = { isDismissDragging = true },
                            onVerticalDrag = { change, dragAmount ->
                                if (dragAmount > 0f || dismissDrag > 0f) {
                                    change.consume()
                                    dismissDrag = (dismissDrag + dragAmount).coerceAtLeast(0f)
                                }
                            },
                            onDragEnd = {
                                isDismissDragging = false
                                val close = dismissDrag > dismissThreshold
                                dismissDrag = 0f
                                if (close) onCollapse()
                            },
                            onDragCancel = {
                                isDismissDragging = false
                                dismissDrag = 0f
                            },
                        )
                    },
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        Icons.ChevronDownThin,
                        contentDescription = "Riduci",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Column(
                    Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        when {
                            karaokeOpen -> "KARAOKE LIVE"
                            vm.player.isFullTrack -> "BRANO"
                            else -> "ANTEPRIMA 30 S"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.8.sp,
                        color = if (karaokeOpen) Color(0xFF00F0FF) else MutedLabel,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        track.album?.title?.takeIf { it.isNotBlank() } ?: track.artist?.name.orEmpty(),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.size(48.dp))
            }

            // Palco centrale: transizione fluida tra Giradischi Picture-Disc 3D e Karaoke Olografico in tempo reale.
            Crossfade(
                targetState = karaokeOpen,
                animationSpec = tween(320),
                label = "vinylOrKaraoke",
                modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 2.dp),
            ) { showKaraoke ->
                if (showKaraoke) {
                    KaraokeStage(
                        lyricsState = lyricsState,
                        coverUrl = track.album?.coverXl ?: track.album?.coverMedium,
                        discAngle = discAngle,
                        posMs = pos,
                        isPlaying = vm.player.isPlaying,
                        onToggleFullScreen = { wantFull ->
                            if (wantFull) karaokeFullScreen = true
                        },
                        onSeekMs = { targetMs ->
                            pos = targetMs
                            vm.player.seekTo(targetMs)
                        },
                        modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
                    )
                } else {
                    BoxWithConstraints(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                val stageSize: Dp = min(min(maxWidth, maxHeight), 392.dp)
                val discSize: Dp = stageSize * 0.86f
                val discShiftX: Dp = -stageSize * 0.015f
                val discShiftY: Dp = stageSize * 0.020f

                val armHeight: Dp = stageSize * 0.67f
                val armWidth: Dp = armHeight * TONEARM_ASPECT
                val armOffsetX: Dp = stageSize * 0.840f - armWidth * TONEARM_PIVOT_X
                val armOffsetY: Dp = stageSize * 0.195f - armHeight * TONEARM_PIVOT_Y

                Box(
                    modifier = Modifier
                        .size(stageSize)
                        .pointerInput(track.id) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    isCoverDragging = true
                                    coverCrossed = false
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    coverDrag = (coverDrag + dragAmount).coerceIn(-maxCoverDrag, maxCoverDrag)
                                    val nowCrossed = abs(coverDrag) >= coverThreshold
                                    if (nowCrossed && !coverCrossed) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    coverCrossed = nowCrossed
                                },
                                onDragEnd = {
                                    isCoverDragging = false
                                    val finalDrag = coverDrag
                                    coverDrag = 0f
                                    coverCrossed = false
                                    when {
                                        finalDrag <= -coverThreshold -> vm.player.next()
                                        finalDrag >= coverThreshold -> vm.player.previous()
                                    }
                                },
                                onDragCancel = {
                                    isCoverDragging = false
                                    coverDrag = 0f
                                    coverCrossed = false
                                },
                            )
                        }
                        .pointerInput(track.id) {
                            detectTapGestures(
                                onDoubleTap = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    vm.toggleFavorite(track)
                                    heartBurst = true
                                },
                            )
                        },
                ) {
                    val effectiveAngle = discAngle + animatedCover * 0.28f
                    val fadeAlpha = 1f - (abs(animatedCover) / maxCoverDrag).coerceIn(0f, 1f) * 0.26f

                    // Ombra profonda sotto il piatto del vinile.
                    Canvas(
                        Modifier
                            .align(Alignment.Center)
                            .offset(x = discShiftX, y = discShiftY + 8.dp)
                            .size(discSize * 1.05f)
                            .graphicsLayer {
                                translationX = animatedCover * 0.7f
                                alpha = fadeAlpha
                            },
                    ) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.Black.copy(alpha = 0.75f),
                                    0.78f to Color.Black.copy(alpha = 0.52f),
                                    1.00f to Color.Transparent,
                                ),
                            ),
                        )
                    }

                    // Disco in vinile Picture-Disc.
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .offset(x = discShiftX, y = discShiftY)
                            .size(discSize)
                            .graphicsLayer {
                                translationX = animatedCover
                                alpha = fadeAlpha
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        // 1. Copertina circolare su tutta la superficie del disco (rientrata di 1.6% sotto il bordo nero esterno del vinile).
                        Artwork(
                            url = track.album?.coverXl ?: track.album?.coverMedium,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(discSize * 0.016f)
                                .graphicsLayer { rotationZ = effectiveAngle },
                            shape = CircleShape,
                        )

                        // 2. Micro-grana rotante dei solchi (rende visibile il movimento rotatorio anche sulle zone cromatiche uniformi).
                        Image(
                            painter = painterResource(R.drawable.vinyl_spin_grain),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = effectiveAngle },
                        )

                        // 3. Strato fotorealistico fisso: bordo 3D in vinile nero, 240 micro-solchi, riflesso diagonale, anello dead-wax lucido e perno metallico centrale.
                        Image(
                            painter = painterResource(R.drawable.vinyl_overlay),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // 4. Braccetto 3D fotorealistico in acciaio/alluminio satinato, imperniato esattamente sullo snodo cardanico.
                    Image(
                        painter = painterResource(R.drawable.vinyl_tonearm),
                        contentDescription = "Braccetto del giradischi",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset(x = armOffsetX, y = armOffsetY)
                            .size(width = armWidth, height = armHeight)
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(TONEARM_PIVOT_X, TONEARM_PIVOT_Y)
                                rotationZ = armAngle
                            },
                    )

                    // Tocco sullo snodo cardanico del braccetto = alza/posa la puntina sul disco (Play/Pausa).
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .offset(
                                x = stageSize * 0.840f - 36.dp,
                                y = stageSize * 0.195f - 36.dp,
                            )
                            .size(72.dp)
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.player.toggle()
                            },
                    )

                    // Animazione cuore al doppio tocco sul vinile.
                    if (heartScale > 0.02f) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.54f),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .offset(x = discShiftX, y = discShiftY)
                                .size(84.dp)
                                .graphicsLayer {
                                    scaleX = heartScale
                                    scaleY = heartScale
                                    alpha = heartScale.coerceIn(0f, 1f)
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Heart,
                                    contentDescription = null,
                                    tint = if (favorite) NeonPurple else Color.White.copy(alpha = 0.75f),
                                    modifier = Modifier.size(44.dp),
                                )
                            }
                        }
                    }
                }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            // Quattro pulsanti azione circolari a tratto sottile (Cuore, Karaoke Live, Download, Apri esterno).
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlineCircle(active = favorite) {
                    IconButton(onClick = { vm.toggleFavorite(track) }, modifier = Modifier.size(52.dp)) {
                        Icon(
                            if (favorite) Icons.Heart else Icons.HeartOutline,
                            contentDescription = if (favorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                            tint = if (favorite) NeonPurpleBright else Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(23.dp),
                        )
                    }
                }
                Spacer(Modifier.size(16.dp))
                val hasSyncedLyrics = (lyricsState as? Load.Ready)?.value?.synced == true
                OutlineCircle(
                    active = karaokeOpen,
                    accentColor = Color(0xFF00E5FF),
                ) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            karaokeOpen = !karaokeOpen
                        },
                        modifier = Modifier.size(52.dp),
                    ) {
                        Icon(
                            Icons.LyricsThin,
                            contentDescription = "Karaoke Lyrics",
                            tint = when {
                                karaokeOpen -> Color(0xFF00F0FF)
                                hasSyncedLyrics -> NeonPurpleBright
                                else -> Color.White.copy(alpha = 0.78f)
                            },
                            modifier = Modifier.size(23.dp),
                        )
                    }
                }
                Spacer(Modifier.size(16.dp))
                OutlineCircle(active = downloaded) {
                    IconButton(
                        onClick = { vm.download(track) },
                        enabled = !downloading,
                        modifier = Modifier.size(52.dp),
                    ) {
                        when {
                            downloading -> CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = NeonPurpleBright,
                            )
                            downloaded -> Icon(
                                Icons.Check,
                                contentDescription = "Già scaricato",
                                tint = NeonPurpleBright,
                                modifier = Modifier.size(23.dp),
                            )
                            else -> Icon(
                                Icons.DownloadThin,
                                contentDescription = "Scarica",
                                tint = Color.White.copy(alpha = 0.78f),
                                modifier = Modifier.size(23.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.size(16.dp))
                OutlineCircle(active = false) {
                    IconButton(onClick = { onOpen(DeezerLink.Track, track.id) }, modifier = Modifier.size(52.dp)) {
                        Icon(
                            Icons.OpenExternalThin,
                            contentDescription = "Apri in Deezer",
                            tint = Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            // Seek bar sottile con bagliore neon viola e tempi allineati sotto.
            NeonSeekBar(
                progress = trackProgress,
                onSeek = { v ->
                    dragValue = v
                    dragging = true
                    if (duration > 0) vm.player.seekTo((v * duration).toLong())
                },
                onSeekFinished = { dragging = false },
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    formatDuration((pos / 1000).toInt()),
                    fontSize = 13.sp,
                    color = MutedLabel,
                )
                Text(
                    formatDuration((duration / 1000).toInt()),
                    fontSize = 13.sp,
                    color = MutedLabel,
                )
            }

            Spacer(Modifier.height(10.dp))
            // Titolo brano grande + nome artista in viola luminoso.
            Text(
                track.displayTitle,
                fontSize = 25.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(2.dp))
            val artist = track.artist
            if (artist != null) {
                Text(
                    artist.name,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = NeonPurpleBright,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onArtist(artist) }
                        .padding(vertical = 2.dp),
                )
            } else {
                Text(
                    track.album?.title.orEmpty(),
                    fontSize = 15.sp,
                    color = MutedLabel,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(6.dp))
            // Trasporto inferiore con pulsante centrale immerso in un alone radiale neon viola.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { vm.player.repeatOne = !vm.player.repeatOne }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.RepeatThin,
                        contentDescription = "Ripeti",
                        tint = if (vm.player.repeatOne) NeonPurpleBright else MutedLabel,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = { vm.player.previous() }, modifier = Modifier.size(54.dp)) {
                    Icon(
                        Icons.Previous,
                        contentDescription = "Precedente",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Box(
                    modifier = Modifier.size(104.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Bagliore radiale neon viola attorno al tasto Play/Pausa.
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.00f to NeonPurple.copy(alpha = 0.62f),
                                    0.58f to NeonPurple.copy(alpha = 0.34f),
                                    0.82f to NeonPurple.copy(alpha = 0.12f),
                                    1.00f to Color.Transparent,
                                ),
                            ),
                        )
                    }
                    Surface(
                        onClick = { vm.player.toggle() },
                        shape = CircleShape,
                        color = NeonPurple,
                        modifier = Modifier
                            .size(72.dp)
                            .shadow(12.dp, CircleShape, ambientColor = NeonPurple, spotColor = NeonPurple),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (vm.player.isBuffering) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(30.dp),
                                )
                            } else {
                                Icon(
                                    if (vm.player.isPlaying) Icons.PauseRounded else Icons.PlayRounded,
                                    contentDescription = "Riproduci o metti in pausa",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = { vm.player.next() }, modifier = Modifier.size(54.dp)) {
                    Icon(
                        Icons.Next,
                        contentDescription = "Successivo",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
                IconButton(onClick = { vm.player.shuffle = !vm.player.shuffle }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.ShuffleThin,
                        contentDescription = "Casuale",
                        tint = if (vm.player.shuffle) NeonPurpleBright else MutedLabel,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            // Pillola inferiore gesture: scorri verso l'alto (o tocca) per aprire le Lyrics Karaoke a PIENO SCHERMO.
            val previewLyrics = (lyricsState as? Load.Ready)?.value
            val previewLine = remember(previewLyrics, pos / 250) {
                if (previewLyrics != null && previewLyrics.synced && previewLyrics.lines.isNotEmpty()) {
                    val idx = LyricsParser.activeLineIndex(previewLyrics.lines, pos).coerceAtLeast(0)
                    previewLyrics.lines.getOrNull(idx)?.text
                } else {
                    null
                }
            }
            Surface(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    karaokeFullScreen = true
                },
                shape = CircleShape,
                color = Color(0xFF170B2E).copy(alpha = 0.85f),
                border = BorderStroke(1.dp, Color(0xFF00F0FF).copy(alpha = 0.30f)),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 2.dp)
                    .pointerInput(Unit) {
                        var pullUp = 0f
                        detectVerticalDragGestures(
                            onDragStart = { pullUp = 0f },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                pullUp += amount
                            },
                            onDragEnd = {
                                if (pullUp <= -openLyricsThreshold * 0.55f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    karaokeFullScreen = true
                                }
                                pullUp = 0f
                            },
                        )
                    },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Icon(
                        Icons.LyricsThin,
                        contentDescription = null,
                        tint = Color(0xFF00F0FF),
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        previewLine?.takeIf { it.isNotBlank() } ?: "Scorri su per Karaoke a pieno schermo",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.FullscreenThin,
                        contentDescription = null,
                        tint = Color(0xFF00F0FF).copy(alpha = 0.8f),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }

    // Overlay Karaoke immersivo a PIENO SCHERMO (scorre dal basso con swipe-up / pinch-out).
    AnimatedVisibility(
        visible = karaokeFullScreen,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(220)),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(200)),
    ) {
        FullScreenKaraokeOverlay(
            track = track,
            lyricsState = lyricsState,
            discAngle = discAngle,
            posMs = pos,
            durationMs = duration,
            isPlaying = vm.player.isPlaying,
            isBuffering = vm.player.isBuffering,
            backProgress = fullKaraokeBackProgress,
            onTogglePlay = { vm.player.toggle() },
            onNext = { vm.player.next() },
            onPrevious = { vm.player.previous() },
            onSeekMs = { targetMs ->
                pos = targetMs
                vm.player.seekTo(targetMs)
            },
            onExitFullScreen = { karaokeFullScreen = false },
        )
    }
    }
}

/** Barra di avanzamento sottile con bagliore neon viola e cursore luminoso, fedele al concept UX. */
@Composable
private fun NeonSeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    onSeekFinished: () -> Unit,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    onSeek((offset.x / w).coerceIn(0f, 1f))
                    onSeekFinished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        onSeek((offset.x / w).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        onSeek((change.position.x / w).coerceIn(0f, 1f))
                    },
                    onDragEnd = onSeekFinished,
                    onDragCancel = onSeekFinished,
                )
            },
    ) {
        val trackStroke = 6.dp.toPx()
        val thumbR = 8.5.dp.toPx()
        val glowR = 20.dp.toPx()
        val y = size.height / 2f
        val startX = thumbR
        val endX = (size.width - thumbR).coerceAtLeast(startX + 1f)
        val thumbX = startX + (endX - startX) * clamped

        // Traccia inattiva scura arrotondata
        drawLine(
            color = Color(0xFF332B42),
            start = Offset(startX, y),
            end = Offset(endX, y),
            strokeWidth = trackStroke,
            cap = StrokeCap.Round,
        )

        // Alone morbido + traccia attiva viola neon
        if (thumbX > startX + 0.5f) {
            drawLine(
                color = NeonPurple.copy(alpha = 0.26f),
                start = Offset(startX, y),
                end = Offset(thumbX, y),
                strokeWidth = trackStroke * 2.4f,
                cap = StrokeCap.Round,
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFF8328E8), NeonPurple, NeonPurpleBright),
                    startX = startX,
                    endX = thumbX,
                ),
                start = Offset(startX, y),
                end = Offset(thumbX, y),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round,
            )
        }

        // Alone luminoso attorno al cursore + cursore circolare viola
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NeonPurpleBright.copy(alpha = 0.52f),
                    NeonPurple.copy(alpha = 0.18f),
                    Color.Transparent,
                ),
                center = Offset(thumbX, y),
                radius = glowR,
            ),
            radius = glowR,
            center = Offset(thumbX, y),
        )
        drawCircle(
            color = NeonPurpleBright,
            radius = thumbR,
            center = Offset(thumbX, y),
        )
    }
}

/** Cerchio sottile attorno a un'icona azione (bordo e leggero bagliore quando [active]). */
@Composable
private fun OutlineCircle(
    active: Boolean = false,
    accentColor: Color = NeonPurple,
    content: @Composable () -> Unit,
) {
    Box(contentAlignment = Alignment.Center) {
        if (active) {
            Canvas(Modifier.size(64.dp)) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.30f),
                            Color.Transparent,
                        ),
                    ),
                )
            }
        }
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(
                width = 1.3.dp,
                color = if (active) accentColor else Color(0xFF7B738A),
            ),
        ) {
            content()
        }
    }
}
