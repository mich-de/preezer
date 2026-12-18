package it.michde.preezer.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import it.michde.preezer.data.Artist
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Player a schermo intero con giradischi Picture-Disc: copertina su tutto il vinile rotante e braccetto animato. */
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
    val backSlidePx = with(density) { 140.dp.toPx() }
    val coverThreshold = with(density) { 68.dp.toPx() }
    val maxCoverDrag = with(density) { 180.dp.toPx() }
    var dismissDrag by remember { mutableFloatStateOf(0f) }
    var isDismissDragging by remember { mutableStateOf(false) }
    var coverDrag by remember(track.id) { mutableFloatStateOf(0f) }
    var isCoverDragging by remember(track.id) { mutableStateOf(false) }
    var coverCrossed by remember(track.id) { mutableStateOf(false) }
    var heartBurst by remember { mutableStateOf(false) }

    // Rotazione continua con inerzia morbida: accelera in play e decelera fino a fermarsi in pausa senza resettare l'angolo.
    var discAngle by remember(track.id) { mutableFloatStateOf(0f) }
    val spinning = vm.player.isPlaying && !vm.player.isBuffering
    val spinFactor by animateFloatAsState(
        targetValue = if (spinning) 1f else 0f,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "vinylSpinFactor",
    )
    LaunchedEffect(spinFactor > 0.001f, track.id) {
        if (spinFactor <= 0.001f) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
            lastNanos = now
            // ~24°/s: fluido e leggibile come picture-disc in vinile.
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

    // Posizione a polling; l'ultima lettura prima del break copre pause e seek.
    LaunchedEffect(vm.player.isPlaying, track.id) {
        while (true) {
            pos = vm.player.positionMs()
            if (!vm.player.isPlaying) break
            delay(250)
        }
    }

    val duration = vm.player.durationMs()
    val trackProgress = when {
        dragging -> dragValue
        duration > 0 -> (pos.toFloat() / duration).coerceIn(0f, 1f)
        else -> 0f
    }

    // Angolo del braccetto: 0° = puntina sul solco esterno-medio (+ leggero avanzamento verso il centro), -25° = a riposo fuori dal disco.
    val armTargetDeg = if (vm.player.isPlaying) (trackProgress * 6.5f) else -25f
    val armAngle by animateFloatAsState(
        targetValue = armTargetDeg,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow),
        label = "tonearmAngle",
    )

    val totalTranslateY = animatedDismiss + backProgress * backSlidePx
    val sheetCorner = if (totalTranslateY > 4f || backProgress > 0.01f) 28.dp else 0.dp
    val sheetScale = 1f - (backProgress * 0.06f)
    val favorite = track.id in vm.favoriteIds
    val downloaded = track.id in vm.downloadedIds

    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = totalTranslateY
                scaleX = sheetScale
                scaleY = sheetScale
            }
            .clip(RoundedCornerShape(topStart = sheetCorner, topEnd = sheetCorner))
            .background(Color(0xFF0F0B16))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF2D1350),
                        Color(0xFF170D29),
                        Color(0xFF0F0B16),
                    ),
                ),
            )
            .pointerInput(onCollapse) {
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
            }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 10.dp),
    ) {
        // Pillola superiore: indica visivamente che il player si può trascinare verso il basso.
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 6.dp)
                .size(width = 42.dp, height = 4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.28f)),
        )
        // Riga in alto: riduci + etichetta "BRANO" e titolo album.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onCollapse) {
                Icon(
                    Icons.ChevronDown,
                    contentDescription = "Riduci",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
            Column(
                Modifier.weight(1f).padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "BRANO",
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 1.6.sp,
                    color = Color.White.copy(alpha = 0.62f),
                )
                Text(
                    track.album?.title?.takeIf { it.isNotBlank() } ?: track.artist?.name.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.size(48.dp))
        }

        // Giradischi Picture-Disc con braccetto metallico animato.
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            val stageSize: Dp = min(min(maxWidth, maxHeight), 380.dp)
            // Il disco occupa ~88% dello stage così lo snodo del braccetto in alto a destra sporge con naturalezza.
            val discSize: Dp = stageSize * 0.88f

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
                contentAlignment = Alignment.Center,
            ) {
                // Alone soffuso viola-nero sotto il piatto del vinile.
                Canvas(
                    Modifier
                        .size(discSize * 1.08f)
                        .graphicsLayer {
                            translationX = animatedCover * 0.65f
                            alpha = 1f - (abs(animatedCover) / maxCoverDrag).coerceIn(0f, 1f) * 0.35f
                        },
                ) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF9C3BFF).copy(alpha = 0.24f),
                                Color.Black.copy(alpha = 0.55f),
                                Color.Transparent,
                            ),
                        ),
                    )
                }

                // Disco in vinile Picture-Disc: la copertina copre TUTTA la superficie del disco.
                Box(
                    modifier = Modifier
                        .size(discSize)
                        .graphicsLayer {
                            translationX = animatedCover
                            // Trascinare orizzontalmente fa anche "scratchare" l'angolo del vinile.
                            alpha = 1f - (abs(animatedCover) / maxCoverDrag).coerceIn(0f, 1f) * 0.26f
                        }
                        .shadow(22.dp, CircleShape, ambientColor = Color.Black, spotColor = Color(0xFF9C3BFF))
                        .clip(CircleShape)
                        .background(Color(0xFF100E14)),
                    contentAlignment = Alignment.Center,
                ) {
                    // Copertina a pieno disco che ruota insieme ai solchi.
                    val effectiveAngle = discAngle + animatedCover * 0.28f
                    Artwork(
                        url = track.album?.coverXl ?: track.album?.coverMedium,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(3.5.dp)
                            .graphicsLayer { rotationZ = effectiveAngle },
                        shape = CircleShape,
                    )

                    // Solchi concentrici, fascia run-out interna, riflesso anisotropico fisso, bordo vinile e perno centrale.
                    Canvas(Modifier.fillMaxSize()) {
                        drawVinylOverlay(effectiveAngle)
                    }
                }

                // Braccetto del giradischi in alto a destra: tocco sullo snodo = alza/abbassa la puntina (Play/Pausa).
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // Quando cambi brano con swipe, il braccetto resta ancorato al piatto.
                            alpha = 1f - (abs(animatedCover) / maxCoverDrag).coerceIn(0f, 1f) * 0.15f
                        },
                ) {
                    drawTonearm(armAngle)
                }

                // Area cliccabile sullo snodo cardanico in alto a destra per alzare/posare il braccetto a tocco.
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-6).dp, y = 4.dp)
                        .size(68.dp)
                        .clip(CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.player.toggle()
                        },
                )

                // Feedback cuore al doppio tocco sul disco.
                if (heartScale > 0.02f) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.52f),
                        modifier = Modifier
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
                                tint = if (favorite) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.72f)
                                },
                                modifier = Modifier.size(44.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        // Cuore, download e apertura in Deezer: cerchi outline (bordo viola luminoso quando attivo).
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlineCircle(active = favorite) {
                IconButton(onClick = { vm.toggleFavorite(track) }, modifier = Modifier.size(54.dp)) {
                    Icon(
                        Icons.Heart,
                        contentDescription = if (favorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                        tint = if (favorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.White.copy(alpha = 0.72f)
                        },
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Spacer(Modifier.size(16.dp))
            OutlineCircle(active = downloaded) {
                IconButton(onClick = { vm.download(track) }, modifier = Modifier.size(54.dp)) {
                    Icon(
                        Icons.Download,
                        contentDescription = "Scarica",
                        tint = if (downloaded) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.White.copy(alpha = 0.72f)
                        },
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Spacer(Modifier.size(16.dp))
            OutlineCircle(active = false) {
                IconButton(onClick = { onOpen(DeezerLink.Track, track.id) }, modifier = Modifier.size(54.dp)) {
                    Icon(
                        Icons.OpenExternal,
                        contentDescription = "Apri in Deezer",
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(25.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        // Seek bar viola con tempi allineati sotto le estremità, come nel concept UX.
        Slider(
            value = trackProgress,
            onValueChange = { v ->
                dragValue = v
                dragging = true
                if (duration > 0) vm.player.seekTo((v * duration).toLong())
            },
            onValueChangeFinished = { dragging = false },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color.White.copy(alpha = 0.16f),
            ),
        )
        Row(
            Modifier.fillMaxWidth().offset(y = (-6).dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                formatDuration((pos / 1000).toInt()),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.62f),
            )
            Text(
                formatDuration((duration / 1000).toInt()),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.62f),
            )
        }

        Text(
            track.displayTitle,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        val artist = track.artist
        if (artist != null) {
            Text(
                artist.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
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
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.68f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Trasporto: ripeti, precedente, play grande con alone viola, successivo, shuffle.
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.player.repeatOne = !vm.player.repeatOne }, modifier = Modifier.size(52.dp)) {
                Icon(
                    Icons.Repeat,
                    contentDescription = "Ripeti",
                    tint = if (vm.player.repeatOne) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.White.copy(alpha = 0.65f)
                    },
                    modifier = Modifier.size(26.dp),
                )
            }
            IconButton(onClick = { vm.player.previous() }, modifier = Modifier.size(56.dp)) {
                Icon(
                    Icons.Previous,
                    contentDescription = "Precedente",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
            }
            Surface(
                onClick = { vm.player.toggle() },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(72.dp)
                    .shadow(18.dp, CircleShape, ambientColor = MaterialTheme.colorScheme.primary, spotColor = MaterialTheme.colorScheme.primary),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (vm.player.isBuffering) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(32.dp),
                        )
                    } else {
                        Icon(
                            if (vm.player.isPlaying) Icons.Pause else Icons.Play,
                            contentDescription = "Riproduci o metti in pausa",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                }
            }
            IconButton(onClick = { vm.player.next() }, modifier = Modifier.size(56.dp)) {
                Icon(
                    Icons.Next,
                    contentDescription = "Successivo",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
            }
            IconButton(onClick = { vm.player.shuffle = !vm.player.shuffle }, modifier = Modifier.size(52.dp)) {
                Icon(
                    Icons.Shuffle,
                    contentDescription = "Casuale",
                    tint = if (vm.player.shuffle) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.White.copy(alpha = 0.65f)
                    },
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            if (vm.player.isFullTrack) "Brano completo" else "Anteprima 30 s",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.48f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Disegna i dettagli realistici del vinile Picture-Disc sopra la copertina a tutta superficie:
 * micro-solchi concentrici, fascia run-out semitrasparente, riflesso diagonale anisotropico fisso,
 * bordo esterno nero lucido e perno metallico centrale.
 */
private fun DrawScope.drawVinylOverlay(discAngle: Float) {
    val c = center
    val r = size.minDimension / 2f

    // Leggera vignettatura radiale sul bordo per dare spessore tridimensionale al vinile.
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.82f to Color.Transparent,
                0.96f to Color.Black.copy(alpha = 0.28f),
                1.00f to Color.Black.copy(alpha = 0.78f),
            ),
            center = c,
            radius = r,
        ),
        radius = r,
        center = c,
    )

    // Fascia run-out / dead-wax interna (semitrasparente così la copertina continua fino al centro!).
    val runOutCenter = r * 0.36f
    val runOutWidth = r * 0.085f
    drawCircle(
        color = Color.Black.copy(alpha = 0.36f),
        radius = runOutCenter,
        center = c,
        style = Stroke(width = runOutWidth),
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.14f),
        radius = runOutCenter + runOutWidth * 0.5f,
        center = c,
        style = Stroke(width = 1.dp.toPx()),
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.12f),
        radius = runOutCenter - runOutWidth * 0.5f,
        center = c,
        style = Stroke(width = 1.dp.toPx()),
    )

    // Micro-solchi concentrici sull'intera zona incisa del picture-disc.
    val grooveCount = 26
    val startFrac = 0.42f
    val endFrac = 0.955f
    val step = (endFrac - startFrac) / grooveCount
    val thinPx = 0.9.dp.toPx()
    for (i in 0..grooveCount) {
        val frac = startFrac + i * step
        val gr = r * frac
        val isTrackGap = (i % 7 == 0 && i > 0 && i < grooveCount)
        drawCircle(
            color = if (isTrackGap) {
                Color.Black.copy(alpha = 0.26f)
            } else if (i % 2 == 0) {
                Color.Black.copy(alpha = 0.13f)
            } else {
                Color.White.copy(alpha = 0.065f)
            },
            radius = gr,
            center = c,
            style = Stroke(width = if (isTrackGap) thinPx * 1.9f else thinPx),
        )
    }

    // Micro-variazione della grana del vinile che ruota solidale col disco (rende visibile il giro anche su copertine uniformi).
    rotate(degrees = discAngle, pivot = c) {
        drawCircle(
            brush = Brush.sweepGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.05f),
                    0.25f to Color.Black.copy(alpha = 0.06f),
                    0.50f to Color.White.copy(alpha = 0.05f),
                    0.75f to Color.Black.copy(alpha = 0.06f),
                    1.00f to Color.White.copy(alpha = 0.05f),
                ),
                center = c,
            ),
            radius = r * 0.96f,
            center = c,
        )
    }

    // Riflesso anisotropico a doppio cono (fisso rispetto alla luce mentre la copertina gira sotto!).
    rotate(degrees = -38f, pivot = c) {
        drawCircle(
            brush = Brush.sweepGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.18f),
                    0.07f to Color.White.copy(alpha = 0.04f),
                    0.22f to Color.Transparent,
                    0.43f to Color.Transparent,
                    0.50f to Color.White.copy(alpha = 0.16f),
                    0.57f to Color.White.copy(alpha = 0.04f),
                    0.72f to Color.Transparent,
                    0.93f to Color.Transparent,
                    1.00f to Color.White.copy(alpha = 0.18f),
                ),
                center = c,
            ),
            radius = r * 0.985f,
            center = c,
        )
    }

    // Bordo esterno in vinile nero lucido con filo speculare.
    val rimStroke = 4.dp.toPx()
    drawCircle(
        color = Color(0xFF100E14),
        radius = r - rimStroke * 0.5f,
        center = c,
        style = Stroke(width = rimStroke),
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.22f),
        radius = r - rimStroke,
        center = c,
        style = Stroke(width = 1.dp.toPx()),
    )

    // Anellino di stampaggio centrale + perno metallico (spindle) del giradischi.
    drawCircle(
        color = Color.White.copy(alpha = 0.18f),
        radius = r * 0.115f,
        center = c,
        style = Stroke(width = 0.9.dp.toPx()),
    )
    val spindleR = (r * 0.043f).coerceAtLeast(5.dp.toPx())
    // Ombra attorno al perno
    drawCircle(
        color = Color.Black.copy(alpha = 0.65f),
        radius = spindleR * 1.32f,
        center = c,
    )
    // Perno in acciaio spazzolato (ruota impercettibilmente il riflesso o resta lucido)
    rotate(degrees = discAngle * 0.15f, pivot = c) {
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFF2F3F7), Color(0xFF8C909E), Color(0xFF2D2E36)),
                start = Offset(c.x - spindleR, c.y - spindleR),
                end = Offset(c.x + spindleR, c.y + spindleR),
            ),
            radius = spindleR,
            center = c,
        )
    }
    drawCircle(
        color = Color.White.copy(alpha = 0.75f),
        radius = spindleR * 0.28f,
        center = Offset(c.x - spindleR * 0.28f, c.y - spindleR * 0.28f),
    )
}

/**
 * Disegna il braccetto del giradischi (snodo cardanico in alto a destra, contrappeso,
 * tubo metallico curvo a S con ombra proiettata sul disco, ghiera, testina e finger-lift).
 */
private fun DrawScope.drawTonearm(armAngleDeg: Float) {
    val w = size.width
    val h = size.height
    val pivot = Offset(w * 0.855f, h * 0.135f)
    val baseR = w * 0.088f

    // Ombra sotto la base cardanica
    drawCircle(
        color = Color.Black.copy(alpha = 0.50f),
        radius = baseR * 1.10f,
        center = Offset(pivot.x + 2.dp.toPx(), pivot.y + 4.dp.toPx()),
    )
    // Piastra circolare esterna anodizzata scura
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF545763), Color(0xFF252730), Color(0xFF15161C)),
            start = Offset(pivot.x - baseR, pivot.y - baseR),
            end = Offset(pivot.x + baseR, pivot.y + baseR),
        ),
        radius = baseR,
        center = pivot,
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.22f),
        radius = baseR,
        center = pivot,
        style = Stroke(width = 1.2.dp.toPx()),
    )
    // 3 piccole viti metalliche sulla ghiera di base
    val screwDist = baseR * 0.76f
    for (deg in listOf(35.0, 155.0, 275.0)) {
        val rad = Math.toRadians(deg)
        val sx = pivot.x + (cos(rad) * screwDist).toFloat()
        val sy = pivot.y + (sin(rad) * screwDist).toFloat()
        drawCircle(color = Color(0xFF9EA2B0), radius = 1.8.dp.toPx(), center = Offset(sx, sy))
    }

    // Tutto il gruppo mobile (contrappeso + tubo a S + testina + puntina) ruota attorno a [pivot].
    rotate(degrees = armAngleDeg, pivot = pivot) {
        // Percorso curvo a S dal pivot fino all'attacco della testina (sul solco in basso a destra).
        val armEnd = Offset(w * 0.715f, h * 0.675f)
        val armPath = Path().apply {
            moveTo(pivot.x, pivot.y)
            cubicTo(
                w * 0.825f, h * 0.30f,
                w * 0.835f, h * 0.54f,
                armEnd.x, armEnd.y,
            )
        }

        val tubeW = (w * 0.022f).coerceAtLeast(6.5.dp.toPx())

        // 1. Ombra morbida proiettata dal tubo e dalla testina sul vinile sottostante
        translate(left = -3.dp.toPx(), top = 7.dp.toPx()) {
            drawPath(
                path = armPath,
                color = Color.Black.copy(alpha = 0.46f),
                style = Stroke(width = tubeW * 1.25f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // 2. Contrappeso posteriore cilindrico (sporge dietro lo snodo in alto a destra)
        rotate(degrees = 20f, pivot = pivot) {
            val cwW = baseR * 0.82f
            val cwH = baseR * 0.62f
            // Alberino del contrappeso
            drawLine(
                color = Color(0xFF8A8E9B),
                start = pivot,
                end = Offset(pivot.x, pivot.y - baseR * 1.38f),
                strokeWidth = tubeW * 0.85f,
                cap = StrokeCap.Round,
            )
            // Cilindro metallico del contrappeso
            val cwTopLeft = Offset(pivot.x - cwW / 2f, pivot.y - baseR * 1.32f)
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFF424550), Color(0xFFD6D9E4), Color(0xFF7B7F8C), Color(0xFF2B2D35)),
                    startX = cwTopLeft.x,
                    endX = cwTopLeft.x + cwW,
                ),
                topLeft = cwTopLeft,
                size = Size(cwW, cwH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            // Ghiera graduata nera sul contrappeso
            drawRect(
                color = Color(0xFF1A1B22),
                topLeft = Offset(cwTopLeft.x, cwTopLeft.y + cwH * 0.72f),
                size = Size(cwW, cwH * 0.22f),
            )
        }

        // 3. Tubo metallico principale a S (corpo gunmetal + anima cromata speculare)
        drawPath(
            path = armPath,
            color = Color(0xFF4A4D59),
            style = Stroke(width = tubeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = armPath,
            color = Color(0xFF9EA3B2),
            style = Stroke(width = tubeW * 0.62f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = armPath,
            color = Color(0xFFF3F5FA),
            style = Stroke(width = tubeW * 0.24f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // 4. Testina (headshell) inclinata lungo la tangente del solco + ghiera + finger-lift
        rotate(degrees = 44f, pivot = armEnd) {
            val hsW = baseR * 0.62f
            val hsL = baseR * 1.36f
            // Ombra della testina sul vinile
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = Offset(armEnd.x - hsW * 0.56f, armEnd.y + 4.dp.toPx()),
                size = Size(hsW * 1.05f, hsL),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )
            // Ghiera di serraggio tra tubo e testina
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFF4E515E), Color(0xFFE6E9F2), Color(0xFF5A5D6B)),
                    startX = armEnd.x - hsW * 0.42f,
                    endX = armEnd.x + hsW * 0.42f,
                ),
                topLeft = Offset(armEnd.x - hsW * 0.42f, armEnd.y - hsL * 0.16f),
                size = Size(hsW * 0.84f, hsL * 0.22f),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            // Levetta laterale finger-lift (per sollevare la puntina)
            val liftPath = Path().apply {
                moveTo(armEnd.x - hsW * 0.45f, armEnd.y + hsL * 0.34f)
                quadraticTo(
                    armEnd.x - hsW * 1.05f, armEnd.y + hsL * 0.42f,
                    armEnd.x - hsW * 1.12f, armEnd.y + hsL * 0.72f,
                )
            }
            drawPath(
                path = liftPath,
                color = Color(0xFFD5D8E2),
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
            )
            // Corpo testina in alluminio satinato
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFD0D4DF), Color(0xFF8C909E), Color(0xFF555866)),
                    start = Offset(armEnd.x - hsW / 2f, armEnd.y),
                    end = Offset(armEnd.x + hsW / 2f, armEnd.y + hsL),
                ),
                topLeft = Offset(armEnd.x - hsW / 2f, armEnd.y),
                size = Size(hsW, hsL),
                cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.32f),
                topLeft = Offset(armEnd.x - hsW / 2f, armEnd.y),
                size = Size(hsW, hsL),
                cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
                style = Stroke(width = 0.9.dp.toPx()),
            )
            // Due vitine della cartuccia sulla testina
            val screwY = armEnd.y + hsL * 0.66f
            drawCircle(
                color = Color(0xFF2B2D36),
                radius = 1.9.dp.toPx(),
                center = Offset(armEnd.x - hsW * 0.20f, screwY),
            )
            drawCircle(
                color = Color(0xFF2B2D36),
                radius = 1.9.dp.toPx(),
                center = Offset(armEnd.x + hsW * 0.20f, screwY),
            )
        }

        // 5. Calotta superiore dello snodo cardanico (copre l'innesto del tubo)
        val gimbalR = baseR * 0.56f
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF7B7F8D), Color(0xFF323540)),
                start = Offset(pivot.x - gimbalR, pivot.y - gimbalR),
                end = Offset(pivot.x + gimbalR, pivot.y + gimbalR),
            ),
            radius = gimbalR,
            center = pivot,
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.30f),
            radius = gimbalR,
            center = pivot,
            style = Stroke(width = 1.dp.toPx()),
        )
        val capR = baseR * 0.32f
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFF3F5FA), Color(0xFF8B8F9E), Color(0xFF474A57)),
                start = Offset(pivot.x - capR, pivot.y - capR),
                end = Offset(pivot.x + capR, pivot.y + capR),
            ),
            radius = capR,
            center = pivot,
        )
    }
}

/** Cerchio con bordo sottile attorno a un'icona azione (viola acceso quando [active]). */
@Composable
private fun OutlineCircle(active: Boolean = false, content: @Composable () -> Unit) {
    Surface(
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.24f),
        ),
    ) {
        content()
    }
}
