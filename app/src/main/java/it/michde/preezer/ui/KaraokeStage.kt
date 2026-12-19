package it.michde.preezer.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.michde.preezer.R
import it.michde.preezer.data.LyricLine
import it.michde.preezer.data.LyricsParser
import it.michde.preezer.data.TrackLyrics
import kotlin.math.abs
import kotlin.math.sin

private val CyberCyan = Color(0xFF00F0FF)
private val CyberViolet = Color(0xFFB45CFF)
private val CyberMagenta = Color(0xFFFF2E93)

/**
 * Palco olografico futuristico per Lyrics Karaoke in tempo reale:
 * - griglia prospettica neon animata + disco picture-disc olografico sullo sfondo;
 * - sweep laser lettera-per-lettera sincronizzato alla voce con bagliore ciano-viola-magenta;
 * - profondità 3D sulle righe passate/future e salto temporale (seek) toccando qualsiasi riga.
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
) {
    val haptic = LocalHapticFeedback.current
    var holoPhase by remember { mutableFloatStateOf(0f) }

    // Animazione fluida della griglia olografica e della scanline quando il brano suona.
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

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = Color(0xFF0B0517).copy(alpha = 0.82f),
        border = BorderStroke(
            width = 1.2.dp,
            brush = Brush.linearGradient(
                listOf(
                    CyberCyan.copy(alpha = 0.55f),
                    CyberViolet.copy(alpha = 0.55f),
                    CyberMagenta.copy(alpha = 0.45f),
                ),
            ),
        ),
        modifier = modifier.fillMaxSize(),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val stageHeight = maxHeight
            val density = LocalDensity.current

            // 1. Vinile Picture-Disc olografico semitrasparente che ruota sullo sfondo del palco karaoke.
            Box(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxSize(0.76f)
                    .aspectRatio(1f)
                    .graphicsLayer { alpha = 0.15f },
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

            // 2. Effetto olografico futuristico: griglia cyber all'orizzonte + particelle luminose + scanline laser.
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val horizonY = h * 0.72f

                // Raggi prospettici cyber-grid nella fascia inferiore
                val cols = 7
                for (i in -cols..cols) {
                    val topX = w * 0.5f + i * (w * 0.055f)
                    val botX = w * 0.5f + i * (w * 0.18f)
                    drawLine(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, CyberViolet.copy(alpha = 0.16f)),
                            startY = horizonY,
                            endY = h,
                        ),
                        start = Offset(topX, horizonY),
                        end = Offset(botX, h),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                val scroll = (holoPhase * 0.45f) % 1f
                for (row in 0..4) {
                    val t = ((row + scroll) / 5f).coerceIn(0f, 1f)
                    val y = horizonY + (h - horizonY) * (t * t)
                    drawLine(
                        color = CyberCyan.copy(alpha = 0.04f + 0.14f * t),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                // Scanline laser olografica verticale ultra-sottile
                val scanY = ((holoPhase * 0.18f) % 1f) * h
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

            // 3. Contenuto testi (spinner, stato vuoto, oppure Karaoke sincronizzato 60fps).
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
                            val listState = rememberLazyListState()
                            var lastUserTouchMs by remember { mutableLongStateOf(0L) }

                            if (listState.isScrollInProgress) {
                                lastUserTouchMs = System.currentTimeMillis()
                            }

                            // Auto-scroll fluido che centra la riga attiva nel mirino olografico.
                            val centerOffsetPx = with(density) { -(stageHeight * 0.30f).roundToPx() }
                            LaunchedEffect(activeIdx) {
                                if (data.synced && activeIdx >= 0) {
                                    val userRecentlyScrolled = System.currentTimeMillis() - lastUserTouchMs < 2_800L
                                    if (!userRecentlyScrolled) {
                                        runCatching {
                                            listState.animateScrollToItem(
                                                index = activeIdx,
                                                scrollOffset = centerOffsetPx,
                                            )
                                        }
                                    }
                                }
                            }

                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    top = stageHeight * 0.32f,
                                    bottom = stageHeight * 0.38f,
                                    start = 16.dp,
                                    end = 16.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                // Pallini countdown neon durante l'intro strumentale prima della prima strofa.
                                if (data.synced && activeIdx == -1 && lines.isNotEmpty()) {
                                    item(key = "intro-pulse") {
                                        IntroPulseIndicator(
                                            posMs = posMs,
                                            firstStartMs = lines.first().startMs,
                                            phase = holoPhase,
                                        )
                                    }
                                }

                                itemsIndexed(lines, key = { i, l -> "lyr-$i-${l.startMs}" }) { index, line ->
                                    if (!data.synced) {
                                        Text(
                                            line.text,
                                            fontSize = 19.sp,
                                            lineHeight = 26.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White.copy(alpha = 0.88f),
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                        )
                                    } else {
                                        KaraokeSyncedLine(
                                            line = line,
                                            isActive = index == activeIdx,
                                            distance = if (activeIdx < 0) (index + 1) else abs(index - activeIdx),
                                            isPast = activeIdx >= 0 && index < activeIdx,
                                            posMs = posMs,
                                            onTap = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                lastUserTouchMs = 0L
                                                onSeekMs(line.startMs)
                                            },
                                        )
                                    }
                                }
                            }

                            // Maschera di sfumatura morbida ai bordi superiore e inferiore del palco olografico.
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

                            // Badge stato LIVE KARAOKE / TESTO in alto a destra nel palco.
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF160A2C).copy(alpha = 0.86f),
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
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (data.synced) CyberCyan else CyberViolet),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (data.synced) "KARAOKE SYNC" else "TESTO",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 1.3.sp,
                                        color = Color.White,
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

@Composable
private fun KaraokeSyncedLine(
    line: LyricLine,
    isActive: Boolean,
    distance: Int,
    isPast: Boolean,
    posMs: Long,
    onTap: () -> Unit,
) {
    val targetScale = when {
        isActive -> 1.04f
        distance == 1 -> 0.94f
        distance == 2 -> 0.89f
        else -> 0.85f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "lyricScale",
    )

    if (!isActive) {
        val alpha = when (distance) {
            1 -> 0.50f
            2 -> 0.28f
            3 -> 0.16f
            else -> 0.10f
        }
        val baseColor = if (isPast) Color(0xFFD5B8FF) else Color.White
        Text(
            text = line.text,
            fontSize = 19.sp,
            lineHeight = 25.sp,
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

    // Riga ATTIVA: capsula HUD olografica + sweep neon lettera-per-lettera + raggio laser di avanzamento.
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
                    // Parola già cantata: accesa con bagliore neon ciano-viola.
                    posMs >= word.endMs -> {
                        withStyle(
                            SpanStyle(
                                color = sungTint,
                                shadow = Shadow(
                                    color = wordColorBase.copy(alpha = 0.85f),
                                    blurRadius = 20f,
                                ),
                            ),
                        ) { append(word.text) }
                    }
                    // Parola non ancora raggiunta: cristallo satinato semitrasparente.
                    posMs <= word.startMs -> {
                        withStyle(
                            SpanStyle(color = Color.White.copy(alpha = 0.32f)),
                        ) { append(word.text) }
                    }
                    // Parola IN CORSO: sweep laser fluido carattere-per-carattere!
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
                                            shadow = Shadow(color = CyberCyan, blurRadius = 26f),
                                        ),
                                    ) { append(ch) }
                                }
                                cFill <= 0.01f -> {
                                    withStyle(
                                        SpanStyle(color = Color.White.copy(alpha = 0.34f)),
                                    ) { append(ch) }
                                }
                                else -> {
                                    // Fronte d'onda laser incandescente sulla lettera esatta pronunciata adesso!
                                    val edgeColor = lerp(Color.White.copy(alpha = 0.36f), CyberCyan, cFill)
                                    withStyle(
                                        SpanStyle(
                                            color = lerp(edgeColor, Color.White, cFill * 0.65f),
                                            shadow = Shadow(
                                                color = CyberMagenta.copy(alpha = cFill),
                                                blurRadius = 30f * cFill,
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
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        CyberCyan.copy(alpha = 0.10f),
                        CyberViolet.copy(alpha = 0.18f),
                        CyberMagenta.copy(alpha = 0.10f),
                    ),
                ),
            )
            .clickable(onClick = onTap)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = annotated,
            fontSize = 23.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.3).sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        // Raggio laser sottile sotto la frase attiva con scintilla luminosa sulla punta.
        Canvas(Modifier.fillMaxWidth(0.72f).height(4.dp)) {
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
                        radius = 8.dp.toPx(),
                    ),
                    radius = 8.dp.toPx(),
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
