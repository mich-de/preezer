package it.michde.preezer.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.michde.preezer.R
import it.michde.preezer.data.LyricLine
import it.michde.preezer.data.LyricsParser
import it.michde.preezer.data.Track
import it.michde.preezer.data.TrackLyrics
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

private val CyberCyan = Color(0xFF00F0FF)
private val CyberViolet = Color(0xFFB45CFF)
private val CyberMagenta = Color(0xFFFF2E93)

/**
 * Gesture pinch a due dita (senza interferire con lo scroll verticale a un dito della LazyColumn):
 * - allarga con due dita (pinch-out) -> entra a pieno schermo;
 * - stringi con due dita (pinch-in) -> esce dal pieno schermo.
 */
private fun Modifier.pinchFullScreenGesture(
    isFullScreen: Boolean,
    onChangeFullScreen: (Boolean) -> Unit,
): Modifier = pointerInput(isFullScreen) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var zoomAcc = 1f
        var triggered = false
        do {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } >= 2 && !triggered) {
                val z = event.calculateZoom()
                zoomAcc *= z
                event.changes.forEach { it.consume() }
                if (!isFullScreen && zoomAcc > 1.20f) {
                    triggered = true
                    onChangeFullScreen(true)
                } else if (isFullScreen && zoomAcc < 0.82f) {
                    triggered = true
                    onChangeFullScreen(false)
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

/**
 * Overlay Karaoke immersivo a PIENO SCHERMO:
 * - occupa il 100% dello schermo con caratteri giganti, sfondo olografico 3D e barra laser inferiore;
 * - gesture: swipe giù dall'intestazione o pinch-in a due dita per tornare al giradischi;
 *   swipe orizzontale sull'intestazione per cambiare brano; tocco su una riga per saltare a quel punto.
 */
@Composable
fun FullScreenKaraokeOverlay(
    track: Track,
    lyricsState: Load<TrackLyrics?>,
    discAngle: Float,
    posMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isBuffering: Boolean,
    backProgress: Float = 0f,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekMs: (Long) -> Unit,
    onExitFullScreen: () -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val dismissThreshold = with(density) { 92.dp.toPx() }
    val skipThreshold = with(density) { 64.dp.toPx() }
    val backSlidePx = with(density) { 130.dp.toPx() }

    var dragDown by remember { mutableFloatStateOf(0f) }
    var draggingDown by remember { mutableStateOf(false) }
    var headerDragX by remember(track.id) { mutableFloatStateOf(0f) }
    var headerCrossed by remember(track.id) { mutableStateOf(false) }

    val animDown by animateFloatAsState(
        targetValue = dragDown,
        animationSpec = if (draggingDown) tween(0) else spring(stiffness = Spring.StiffnessMediumLow),
        label = "fullKaraokeDismiss",
    )

    val totalY = animDown + backProgress * backSlidePx
    val corner = if (totalY > 4f || backProgress > 0.01f) 28.dp else 0.dp
    val scale = 1f - backProgress * 0.05f
    val progress = if (durationMs > 0) (posMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = totalY
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(topStart = corner, topEnd = corner))
            .background(Color(0xFF07030E))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF1E0B3B),
                        Color(0xFF0E051E),
                        Color(0xFF06030C),
                    ),
                ),
            ),
    ) {
        // Palco Karaoke a tutto schermo (senza bordo arrotondato esterno).
        KaraokeStage(
            lyricsState = lyricsState,
            coverUrl = track.album?.coverXl ?: track.album?.coverMedium,
            discAngle = discAngle,
            posMs = posMs,
            isPlaying = isPlaying,
            fullScreen = true,
            onToggleFullScreen = { wantFull ->
                if (!wantFull) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onExitFullScreen()
                }
            },
            onSeekMs = onSeekMs,
            modifier = Modifier.fillMaxSize(),
        )

        // Intestazione flottante compatta in alto: swipe giù = esci dal pieno schermo, swipe sinistra/destra = cambia brano.
        Column(
            Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color(0xFF0C051A).copy(alpha = 0.96f),
                            0.75f to Color(0xFF0C051A).copy(alpha = 0.78f),
                            1.00f to Color.Transparent,
                        ),
                    ),
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .pointerInput(onExitFullScreen) {
                    detectVerticalDragGestures(
                        onDragStart = { draggingDown = true },
                        onVerticalDrag = { change, amount ->
                            if (amount > 0f || dragDown > 0f) {
                                change.consume()
                                dragDown = (dragDown + amount).coerceAtLeast(0f)
                            }
                        },
                        onDragEnd = {
                            draggingDown = false
                            val close = dragDown >= dismissThreshold
                            dragDown = 0f
                            if (close) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onExitFullScreen()
                            }
                        },
                        onDragCancel = {
                            draggingDown = false
                            dragDown = 0f
                        },
                    )
                }
                .pointerInput(track.id) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            headerDragX = 0f
                            headerCrossed = false
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            headerDragX = (headerDragX + amount).coerceIn(-skipThreshold * 1.8f, skipThreshold * 1.8f)
                            val now = abs(headerDragX) >= skipThreshold
                            if (now && !headerCrossed) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            headerCrossed = now
                        },
                        onDragEnd = {
                            val fx = headerDragX
                            headerDragX = 0f
                            headerCrossed = false
                            when {
                                fx <= -skipThreshold -> onNext()
                                fx >= skipThreshold -> onPrevious()
                            }
                        },
                        onDragCancel = {
                            headerDragX = 0f
                            headerCrossed = false
                        },
                    )
                }
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // Pillola drag per tirare giù e uscire dallo schermo intero.
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
                    .size(width = 44.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(CyberCyan.copy(alpha = 0.45f)),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationX = headerDragX * 0.45f },
            ) {
                IconButton(onClick = onExitFullScreen) {
                    Icon(
                        Icons.ChevronDownThin,
                        contentDescription = "Torna al giradischi",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                // Mini-vinile rotante della traccia corrente
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    Artwork(
                        url = track.album?.coverMedium ?: track.album?.coverXl,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationZ = discAngle },
                        shape = CircleShape,
                    )
                    Image(
                        painter = painterResource(R.drawable.vinyl_overlay),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        track.displayTitle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        track.artist?.name.orEmpty(),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = CyberCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    onClick = onTogglePlay,
                    shape = CircleShape,
                    color = CyberViolet.copy(alpha = 0.28f),
                    border = BorderStroke(1.dp, CyberCyan.copy(alpha = 0.55f)),
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isBuffering) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(
                                if (isPlaying) Icons.PauseRounded else Icons.PlayRounded,
                                contentDescription = "Play/Pausa",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onExitFullScreen) {
                    Icon(
                        Icons.FullscreenExitThin,
                        contentDescription = "Riduci schermo intero",
                        tint = CyberCyan,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        // Sottile barra laser di avanzamento del brano sul bordo inferiore dello schermo.
        Column(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xFF080312).copy(alpha = 0.92f)),
                    ),
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(formatDuration((posMs / 1000).toInt()), fontSize = 11.sp, color = Color.White.copy(alpha = 0.55f))
                Text(
                    "Scorri giù o pizzica per il vinile",
                    fontSize = 11.sp,
                    color = CyberCyan.copy(alpha = 0.55f),
                )
                Text(formatDuration((durationMs / 1000).toInt()), fontSize = 11.sp, color = Color.White.copy(alpha = 0.55f))
            }
            Spacer(Modifier.height(4.dp))
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val y = size.height / 2f
                drawLine(
                    color = Color.White.copy(alpha = 0.14f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                val endX = size.width * progress
                if (endX > 1f) {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(CyberCyan, CyberViolet, CyberMagenta),
                            startX = 0f,
                            endX = endX,
                        ),
                        start = Offset(0f, y),
                        end = Offset(endX, y),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

/**
 * Palco olografico futuristico per Lyrics Karaoke in tempo reale (sia in riquadro che a pieno schermo):
 * - griglia prospettica neon animata + disco picture-disc olografico sullo sfondo;
 * - sweep laser lettera-per-lettera sincronizzato alla voce con bagliore ciano-viola-magenta;
 * - gesture pinch-out / pinch-in a due dita per passare a/da pieno schermo.
 */
@Composable
fun KaraokeStage(
    lyricsState: Load<TrackLyrics?>,
    coverUrl: String?,
    discAngle: Float,
    posMs: Long,
    isPlaying: Boolean,
    onSeekMs: (Long) -> Unit,
    modifier: Modifier = Modifier,
    fullScreen: Boolean = false,
    onToggleFullScreen: ((Boolean) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    var holoPhase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            holoPhase = (holoPhase + dt) % 1000f
        }
    }

    val shape = if (fullScreen) RectangleShape else RoundedCornerShape(28.dp)
    val border = if (fullScreen) {
        null
    } else {
        BorderStroke(
            width = 1.2.dp,
            brush = Brush.linearGradient(
                listOf(
                    CyberCyan.copy(alpha = 0.55f),
                    CyberViolet.copy(alpha = 0.55f),
                    CyberMagenta.copy(alpha = 0.45f),
                ),
            ),
        )
    }

    Surface(
        shape = shape,
        color = if (fullScreen) Color.Transparent else Color(0xFF0B0517).copy(alpha = 0.82f),
        border = border,
        modifier = modifier
            .fillMaxSize()
            .then(
                if (onToggleFullScreen != null) {
                    Modifier.pinchFullScreenGesture(fullScreen) { target ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleFullScreen(target)
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val stageHeight = maxHeight
            val density = LocalDensity.current

            // 1. Vinile Picture-Disc olografico semitrasparente che ruota sullo sfondo del palco karaoke.
            Box(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxSize(if (fullScreen) 0.84f else 0.76f)
                    .aspectRatio(1f)
                    .graphicsLayer { alpha = if (fullScreen) 0.13f else 0.15f },
                contentAlignment = Alignment.Center,
            ) {
                Artwork(
                    url = coverUrl,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = discAngle },
                    shape = CircleShape,
                )
                Image(
                    painter = painterResource(R.drawable.vinyl_overlay),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // 2. Effetto olografico futuristico: griglia cyber all'orizzonte + scanline laser.
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val horizonY = h * 0.70f

                val cols = 8
                for (i in -cols..cols) {
                    val topX = w * 0.5f + i * (w * 0.055f)
                    val botX = w * 0.5f + i * (w * 0.18f)
                    drawLine(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, CyberViolet.copy(alpha = 0.17f)),
                            startY = horizonY,
                            endY = h,
                        ),
                        start = Offset(topX, horizonY),
                        end = Offset(botX, h),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                val scroll = (holoPhase * 0.45f) % 1f
                for (row in 0..5) {
                    val t = ((row + scroll) / 6f).coerceIn(0f, 1f)
                    val y = horizonY + (h - horizonY) * (t * t)
                    drawLine(
                        color = CyberCyan.copy(alpha = 0.04f + 0.14f * t),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                val scanY = ((holoPhase * 0.16f) % 1f) * h
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            CyberCyan.copy(alpha = 0.20f),
                            CyberMagenta.copy(alpha = 0.20f),
                            Color.Transparent,
                        ),
                    ),
                    start = Offset(0f, scanY),
                    end = Offset(w, scanY),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }

            // 3. Contenuto testi.
            when (lyricsState) {
                Load.Idle, Load.Loading -> {
                    Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = CyberCyan, strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Sincronizzazione Karaoke…",
                            color = CyberCyan.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                is Load.Failed -> {
                    KaraokeMessage(
                        badge = "OFFLINE",
                        title = "Testo non raggiungibile",
                        subtitle = lyricsState.message,
                    )
                }

                is Load.Ready -> {
                    val data = lyricsState.value
                    when {
                        data == null || (data.lines.isEmpty() && !data.instrumental) -> {
                            KaraokeMessage(
                                badge = "NESSUN TESTO",
                                title = "Lyrics non disponibili",
                                subtitle = "Questo brano non ha ancora un testo sincronizzato nel catalogo.",
                            )
                        }
                        data.instrumental -> {
                            KaraokeMessage(
                                badge = "STRUMENTALE",
                                title = "Brano strumentale",
                                subtitle = "Goditi la musica: non ci sono parti vocali.",
                            )
                        }
                        else -> {
                            val lines = data.lines
                            val activeIdx = if (data.synced) LyricsParser.activeLineIndex(lines, posMs) else -1
                            val focusIdx = activeIdx.coerceAtLeast(0)
                            val listState = rememberLazyListState()
                            val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
                            var hadUserDrag by remember { mutableStateOf(false) }
                            if (isUserDragging) hadUserDrag = true

                            val halfStage = stageHeight * 0.50f
                            val approxHalfItemPx = with(density) { (if (fullScreen) 42.dp else 34.dp).roundToPx() }

                            // Porta il centro verticale esatto della riga `targetIdx` al 50% del palco.
                            suspend fun centerLine(targetIdx: Int, animate: Boolean) {
                                if (!data.synced || targetIdx !in lines.indices) return
                                // Attende il frame di layout corrente così altezza e offset della nuova riga attiva sono già misurati.
                                withFrameNanos { }
                                var info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
                                if (info == null) {
                                    if (animate) {
                                        listState.animateScrollToItem(targetIdx, scrollOffset = approxHalfItemPx)
                                    } else {
                                        listState.scrollToItem(targetIdx, scrollOffset = approxHalfItemPx)
                                    }
                                    withFrameNanos { }
                                    info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
                                }
                                if (info != null) {
                                    val delta = info.offset + info.size / 2f
                                    if (abs(delta) > 1f) {
                                        if (animate) {
                                            listState.animateScrollBy(
                                                value = delta,
                                                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                                            )
                                        } else {
                                            listState.scrollToItem(targetIdx, scrollOffset = (info.size / 2f).roundToInt())
                                        }
                                    }
                                }
                            }

                            // All'apertura o al cambio modalità full-screen, centra all'istante la riga attiva al frame 1.
                            LaunchedEffect(fullScreen, lines.size, stageHeight) {
                                if (data.synced && lines.isNotEmpty()) {
                                    centerLine(focusIdx, animate = false)
                                }
                            }

                            // Ad ogni cambio strofa cantata, scorre morbidamente tenendola sempre bloccata al centro.
                            LaunchedEffect(focusIdx) {
                                if (data.synced && !isUserDragging) {
                                    centerLine(focusIdx, animate = true)
                                }
                            }

                            // Se l'utente trascina col dito per sbirciare altre righe, appena stacca il dito riporta la parte cantata al centro.
                            LaunchedEffect(isUserDragging) {
                                if (data.synced && !isUserDragging && hadUserDrag && lines.isNotEmpty()) {
                                    delay(550)
                                    if (!isUserDragging) {
                                        hadUserDrag = false
                                        centerLine(focusIdx, animate = true)
                                    }
                                }
                            }

                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    top = halfStage,
                                    bottom = halfStage,
                                    start = if (fullScreen) 24.dp else 16.dp,
                                    end = if (fullScreen) 24.dp else 16.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(if (fullScreen) 22.dp else 14.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                itemsIndexed(lines, key = { i, l -> "lyr-$i-${l.startMs}" }) { index, line ->
                                    if (!data.synced) {
                                        Text(
                                            line.text,
                                            fontSize = if (fullScreen) 23.sp else 19.sp,
                                            lineHeight = if (fullScreen) 31.sp else 26.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White.copy(alpha = 0.88f),
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                        )
                                    } else {
                                        KaraokeSyncedLine(
                                            line = line,
                                            isActive = index == activeIdx,
                                            isReadyFirst = activeIdx == -1 && index == 0,
                                            distance = if (activeIdx < 0) index else abs(index - activeIdx),
                                            isPast = activeIdx >= 0 && index < activeIdx,
                                            posMs = posMs,
                                            fullScreen = fullScreen,
                                            onTap = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSeekMs(line.startMs)
                                            },
                                        )
                                    }
                                }
                            }

                            // Pallini countdown neon sopra la prima riga centrata durante l'intro strumentale.
                            if (data.synced && activeIdx == -1 && lines.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .align(Alignment.Center)
                                        .padding(bottom = if (fullScreen) 110.dp else 86.dp),
                                ) {
                                    IntroPulseIndicator(
                                        posMs = posMs,
                                        firstStartMs = lines.first().startMs,
                                        phase = holoPhase,
                                    )
                                }
                            }

                            if (!fullScreen) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(36.dp)
                                        .align(Alignment.TopCenter)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color(0xFF0C0519), Color.Transparent),
                                            ),
                                        ),
                                )
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .align(Alignment.BottomCenter)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Transparent, Color(0xFF0C0519)),
                                            ),
                                        ),
                                )

                                // Pillola in alto a destra: indica KARAOKE SYNC e apre lo schermo intero al tocco (oltre al pinch-out).
                                Surface(
                                    onClick = { onToggleFullScreen?.invoke(true) },
                                    shape = CircleShape,
                                    color = Color(0xFF160A2C).copy(alpha = 0.90f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (data.synced) CyberCyan.copy(alpha = 0.55f) else CyberViolet.copy(alpha = 0.4f),
                                    ),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(12.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (data.synced) CyberCyan else CyberViolet),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (data.synced) "SCHERMO INTERO" else "ESPANDI",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 1.2.sp,
                                            color = Color.White,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Icon(
                                            Icons.FullscreenThin,
                                            contentDescription = "Schermo intero",
                                            tint = CyberCyan,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KaraokeSyncedLine(
    line: LyricLine,
    isActive: Boolean,
    isReadyFirst: Boolean = false,
    distance: Int,
    isPast: Boolean,
    posMs: Long,
    fullScreen: Boolean,
    onTap: () -> Unit,
) {
    val targetScale = when {
        isActive -> if (fullScreen) 1.06f else 1.04f
        isReadyFirst -> 1.0f
        distance == 1 -> 0.94f
        distance == 2 -> 0.89f
        else -> 0.84f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "lyricScale",
    )

    if (!isActive) {
        val alpha = when {
            isReadyFirst -> 0.72f
            distance == 1 -> 0.48f
            distance == 2 -> 0.26f
            distance == 3 -> 0.15f
            else -> 0.09f
        }
        val baseColor = if (isPast) Color(0xFFD5B8FF) else Color.White
        Text(
            text = line.text,
            fontSize = if (fullScreen) 22.sp else 19.sp,
            lineHeight = if (fullScreen) 30.sp else 25.sp,
            fontWeight = FontWeight.Bold,
            color = baseColor.copy(alpha = alpha),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onTap)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        return
    }

    val spanEnd = line.words.lastOrNull()?.endMs ?: line.endMs
    val lineProgress = ((posMs - line.startMs).toFloat() / (spanEnd - line.startMs).coerceAtLeast(1L))
        .coerceIn(0f, 1f)

    val annotated = buildAnnotatedString {
        if (line.words.isEmpty()) {
            withStyle(
                SpanStyle(
                    color = Color.White,
                    shadow = Shadow(color = CyberCyan, blurRadius = 24f),
                ),
            ) { append(line.text) }
        } else {
            val wordCount = line.words.size.coerceAtLeast(1)
            line.words.forEachIndexed { wIdx, word ->
                if (wIdx > 0) append(' ')
                val wordColorBase = lerp(CyberCyan, CyberMagenta, (wIdx.toFloat() / wordCount).coerceIn(0f, 1f))
                val sungTint = lerp(Color.White, wordColorBase, 0.28f)
                when {
                    posMs >= word.endMs -> {
                        withStyle(
                            SpanStyle(
                                color = sungTint,
                                shadow = Shadow(
                                    color = wordColorBase.copy(alpha = 0.85f),
                                    blurRadius = 22f,
                                ),
                            ),
                        ) { append(word.text) }
                    }
                    posMs <= word.startMs -> {
                        withStyle(
                            SpanStyle(color = Color.White.copy(alpha = 0.32f)),
                        ) { append(word.text) }
                    }
                    else -> {
                        val wFrac = ((posMs - word.startMs).toFloat() / (word.endMs - word.startMs).coerceAtLeast(1L))
                            .coerceIn(0f, 1f)
                        val len = word.text.length.coerceAtLeast(1)
                        val cursor = wFrac * len
                        word.text.forEachIndexed { cIdx, ch ->
                            val cFill = (cursor - cIdx).coerceIn(0f, 1f)
                            when {
                                cFill >= 0.99f -> {
                                    withStyle(
                                        SpanStyle(
                                            color = Color.White,
                                            shadow = Shadow(color = CyberCyan, blurRadius = 28f),
                                        ),
                                    ) { append(ch) }
                                }
                                cFill <= 0.01f -> {
                                    withStyle(
                                        SpanStyle(color = Color.White.copy(alpha = 0.34f)),
                                    ) { append(ch) }
                                }
                                else -> {
                                    val edgeColor = lerp(Color.White.copy(alpha = 0.36f), CyberCyan, cFill)
                                    withStyle(
                                        SpanStyle(
                                            color = lerp(edgeColor, Color.White, cFill * 0.65f),
                                            shadow = Shadow(
                                                color = CyberMagenta.copy(alpha = cFill),
                                                blurRadius = 32f * cFill,
                                            ),
                                        ),
                                    ) { append(ch) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        CyberCyan.copy(alpha = 0.11f),
                        CyberViolet.copy(alpha = 0.20f),
                        CyberMagenta.copy(alpha = 0.11f),
                    ),
                ),
            )
            .clickable(onClick = onTap)
            .padding(horizontal = 16.dp, vertical = if (fullScreen) 16.dp else 12.dp),
    ) {
        Text(
            text = annotated,
            fontSize = if (fullScreen) 28.sp else 23.sp,
            lineHeight = if (fullScreen) 36.sp else 30.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.fillMaxWidth(0.76f).height(4.dp)) {
            val w = size.width
            val y = size.height / 2f
            drawLine(
                color = Color.White.copy(alpha = 0.14f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            val tipX = w * lineProgress
            if (tipX > 1f) {
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(CyberCyan, CyberViolet, CyberMagenta),
                        startX = 0f,
                        endX = tipX,
                    ),
                    start = Offset(0f, y),
                    end = Offset(tipX, y),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White, CyberCyan.copy(alpha = 0.6f), Color.Transparent),
                        center = Offset(tipX, y),
                        radius = 9.dp.toPx(),
                    ),
                    radius = 9.dp.toPx(),
                    center = Offset(tipX, y),
                )
            }
        }
    }
}

@Composable
private fun IntroPulseIndicator(posMs: Long, firstStartMs: Long, phase: Float) {
    val countdown = if (firstStartMs > 0) {
        (1f - ((firstStartMs - posMs).toFloat() / firstStartMs.coerceAtLeast(1L))).coerceIn(0f, 1f)
    } else {
        0f
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0..2) {
            val lit = countdown >= (i + 1) / 3.4f
            val pulse = 0.85f + 0.25f * sin(phase * 4f + i * 1.1f)
            Box(
                Modifier
                    .padding(horizontal = 6.dp)
                    .size(if (lit) 12.dp else 9.dp)
                    .graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                    .clip(CircleShape)
                    .background(if (lit) CyberCyan else Color.White.copy(alpha = 0.26f)),
            )
        }
    }
}

@Composable
private fun KaraokeMessage(badge: String, title: String, subtitle: String) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = CyberViolet.copy(alpha = 0.22f),
            border = BorderStroke(1.dp, CyberCyan.copy(alpha = 0.45f)),
        ) {
            Text(
                badge,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.5.sp,
                color = CyberCyan,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.68f),
            textAlign = TextAlign.Center,
        )
    }
}
