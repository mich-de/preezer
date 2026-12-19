package it.michde.preezer.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import it.michde.preezer.R
import it.michde.preezer.data.Artist
import it.michde.preezer.data.Track
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val fallback = painterResource(R.drawable.art_fallback_cover)
    if (url.isNullOrBlank()) {
        Image(
            painter = fallback,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        )
    } else {
        AsyncImage(
            model = url,
            placeholder = fallback,
            error = fallback,
            fallback = fallback,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

/** Card copertina + testo. Su TV il focus del telecomando la ingrandisce e la contorna. */
@Composable
fun MediaCard(
    title: String,
    subtitle: String?,
    image: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(150.dp),
    circle: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "cardScale")
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(16.dp),
        color = if (focused) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
        border = if (focused) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Column(Modifier.padding(8.dp)) {
            Artwork(
                image,
                Modifier.fillMaxWidth().aspectRatio(1f),
                if (circle) CircleShape else RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
        )
    }
}

/** Hero in cima alla Home/Esplora: artwork olografico Nano Banana, etichetta MIX INFINITO, FAB play luminoso. */
@Composable
fun FlowHero(
    title: String,
    subtitle: String,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onPlay,
        shape = RoundedCornerShape(28.dp),
        color = Color(0xFF120724),
        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(R.drawable.bg_flow_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            // Leggero velo scuro a sinistra per mantenere il testo sempre nitidissimo sopra l'onda olografica.
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.00f to Color(0xFF0E051D).copy(alpha = 0.72f),
                                0.55f to Color(0xFF140729).copy(alpha = 0.36f),
                                1.00f to Color.Transparent,
                            ),
                        ),
                    ),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(20.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                    ) {
                        Text(
                            "MIX INFINITO",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.4.sp,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-1).sp,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.90f),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Surface(
                    shape = CircleShape,
                    color = Color.White,
                    shadowElevation = 10.dp,
                    modifier = Modifier.size(60.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.PlayRounded,
                            contentDescription = title,
                            tint = Color(0xFF6B1FD4),
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Gradienti vivaci associati agli sfondi illustrati Nano Banana per le card dei mix. */
val MixViolet = listOf(Color(0xFF7B2FF7), Color(0xFFF107A3))
val MixSunset = listOf(Color(0xFFFF5F6D), Color(0xFFFFC371))
val MixOcean = listOf(Color(0xFF00C6FB), Color(0xFF005BEA))
val MixLime = listOf(Color(0xFF11998E), Color(0xFF38EF7D))
val MixFire = listOf(Color(0xFFF83600), Color(0xFFF9D423))

fun mixArtworkFor(colors: List<Color>): Int = when (colors.firstOrNull()) {
    MixSunset.first(), MixFire.first() -> R.drawable.bg_card_sunset
    MixOcean.first() -> R.drawable.bg_card_ocean
    MixLime.first() -> R.drawable.bg_card_emerald
    else -> R.drawable.bg_card_violet
}

/** Card illustrata Nano Banana per un mix casuale: tocco = parte subito in shuffle. */
@Composable
fun MixCard(
    title: String,
    subtitle: String,
    colors: List<Color>,
    modifier: Modifier = Modifier.width(206.dp),
    onClick: () -> Unit,
) {
    val accent = colors.firstOrNull() ?: MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF130B22),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.50f)),
        modifier = modifier.height(116.dp),
    ) {
        Box(Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(mixArtworkFor(colors)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.18f),
                                Color.Black.copy(alpha = 0.68f),
                            ),
                        ),
                    ),
            )
            Column(
                Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier.size(30.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Shuffle,
                                contentDescription = "Mix",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Text(
                        "MIX",
                        color = Color.White.copy(alpha = 0.94f),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp,
                    )
                }
                Column {
                    Text(
                        title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        subtitle,
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Banner illustrato Nano Banana a tutta larghezza per avviare un mix da una lista o artista. */
@Composable
fun MixBanner(
    title: String,
    subtitle: String,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val accent = colors.firstOrNull() ?: MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF130B22),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.50f)),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(mixArtworkFor(colors)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.68f),
                                Color.Black.copy(alpha = 0.35f),
                            ),
                        ),
                    ),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.22f),
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Shuffle,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        title,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        subtitle,
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Icon(Icons.PlayRounded, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
        }
    }
}

/** Illustrazione olografica Nano Banana per schermate vuote (Preferiti, Ricerca, ecc.). */
@Composable
fun EmptyStateArt(title: String, subtitle: String) {
    Centered {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 24.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color(0xFF0E071B),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)),
                shadowElevation = 12.dp,
                modifier = Modifier.size(148.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.art_fallback_cover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
fun <T> Shelf(title: String, items: List<T>, key: (T) -> Any, card: @Composable (T) -> Unit) {
    if (items.isEmpty()) return
    SectionTitle(title)
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(items, key = key) { card(it) }
    }
}

/** Righe brano: tocco = ascolto, swipe destra = metti in coda, swipe sinistra = preferiti. */
fun LazyListScope.trackItems(
    tracks: List<Track>,
    vm: AppViewModel,
    onOpen: (Track) -> Unit,
    showArt: Boolean = true,
    limit: Int = tracks.size,
    onArtist: ((Artist) -> Unit)? = null,
) {
    itemsIndexed(tracks.take(limit), key = { i, t -> "track-${t.id}-$i" }) { i, track ->
        val current = vm.player.current
        TrackRow(
            track = track,
            isCurrent = current?.id == track.id,
            showArt = showArt,
            number = i + 1,
            onPlay = { vm.player.play(tracks, i) },
            onOpen = { onOpen(track) },
            onDownload = { vm.download(track) },
            isDownloading = track.id in vm.downloadingIds,
            isDownloaded = track.id in vm.downloadedIds,
            isFavorite = track.id in vm.favoriteIds,
            onToggleFavorite = { vm.toggleFavorite(track) },
            onEnqueue = { vm.enqueueNext(track) },
            onArtist = onArtist,
        )
    }
}

@Composable
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    showArt: Boolean,
    number: Int,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    onDownload: (() -> Unit)? = null,
    isDownloading: Boolean = false,
    isDownloaded: Boolean = false,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onEnqueue: (() -> Unit)? = null,
    onArtist: ((Artist) -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val swipeThreshold = with(density) { 72.dp.toPx() }
    val maxSwipe = with(density) { 124.dp.toPx() }
    val edgeGuardPx = with(density) { 28.dp.toPx() }

    var swipeOffset by remember(track.id) { mutableFloatStateOf(0f) }
    var swiping by remember(track.id) { mutableStateOf(false) }
    var crossed by remember(track.id) { mutableStateOf(false) }

    val animOffset by animateFloatAsState(
        targetValue = swipeOffset,
        animationSpec = if (swiping) tween(0) else spring(stiffness = Spring.StiffnessMedium),
        label = "trackSwipe",
    )

    val highlight = when {
        focused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        isCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        abs(animOffset) > 1f -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> Color.Transparent
    }

    val swipeEnabled = onEnqueue != null || onToggleFavorite != null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(12.dp)),
    ) {
        // Sfondo rivelato durante lo swipe orizzontale (destra = In coda, sinistra = Preferito).
        if (abs(animOffset) > 1f) {
            val rightSwipe = animOffset > 0f
            val progress = (abs(animOffset) / swipeThreshold).coerceIn(0f, 1f)
            val bgColor = if (rightSwipe) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f + 0.60f * progress)
            } else {
                Color(0xFFD81B60).copy(alpha = 0.25f + 0.60f * progress)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (rightSwipe) Arrangement.Start else Arrangement.End,
                modifier = Modifier
                    .matchParentSize()
                    .background(bgColor)
                    .padding(horizontal = 16.dp),
            ) {
                val badgeScale = 0.85f + 0.20f * progress
                if (rightSwipe) {
                    Icon(
                        Icons.QueueAdd,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer { scaleX = badgeScale; scaleY = badgeScale },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "In coda",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Text(
                        if (isFavorite) "Rimuovi" else "Preferito",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Heart,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer { scaleX = badgeScale; scaleY = badgeScale },
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = animOffset }
                .clip(RoundedCornerShape(12.dp))
                .then(
                    if (abs(animOffset) > 1f) {
                        Modifier.background(MaterialTheme.colorScheme.background)
                    } else {
                        Modifier
                    },
                )
                .background(highlight)
                .then(
                    if (swipeEnabled) {
                        Modifier.pointerInput(track.id, onEnqueue != null, onToggleFavorite != null) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                // Lascia libero il bordo sinistro per il gesto "indietro" di navigazione.
                                if (down.position.x < edgeGuardPx) return@awaitEachGesture
                                var overSlop = 0f
                                val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                    val allowRight = over > 0f && onEnqueue != null
                                    val allowLeft = over < 0f && onToggleFavorite != null
                                    if (allowRight || allowLeft) {
                                        change.consume()
                                        overSlop = over
                                    }
                                } ?: return@awaitEachGesture

                                swiping = true
                                crossed = false
                                val minX = if (onToggleFavorite != null) -maxSwipe else 0f
                                val maxX = if (onEnqueue != null) maxSwipe else 0f
                                swipeOffset = overSlop.coerceIn(minX, maxX)

                                val completed = horizontalDrag(drag.id) { change ->
                                    val dx = change.positionChange().x
                                    change.consume()
                                    // Leggera resistenza elastica oltre la soglia.
                                    val factor = if (abs(swipeOffset) > swipeThreshold) 0.45f else 0.85f
                                    swipeOffset = (swipeOffset + dx * factor).coerceIn(minX, maxX)
                                    val nowCrossed = abs(swipeOffset) >= swipeThreshold
                                    if (nowCrossed && !crossed) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    crossed = nowCrossed
                                }

                                val finalOffset = swipeOffset
                                swiping = false
                                swipeOffset = 0f
                                crossed = false
                                if (completed) {
                                    when {
                                        finalOffset >= swipeThreshold -> onEnqueue?.invoke()
                                        finalOffset <= -swipeThreshold -> onToggleFavorite?.invoke()
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .clickable(interactionSource = interaction, indication = ripple(), onClick = onPlay)
                .alpha(if (track.hasPreview) 1f else 0.45f)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            if (showArt) {
                Artwork(track.album?.coverMedium, Modifier.size(48.dp), RoundedCornerShape(6.dp))
            } else {
                Text(
                    "$number",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(32.dp),
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    track.displayTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val artist = track.artist
                val artistLine = listOfNotNull(if (track.explicit) "E" else null, artist?.name).joinToString(" · ")
                if (artist != null && onArtist != null) {
                    Text(
                        artistLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onArtist(artist) }
                            .padding(vertical = 2.dp),
                    )
                } else {
                    Text(
                        artistLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onToggleFavorite != null) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        Icons.Heart,
                        contentDescription = if (isFavorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                        modifier = Modifier.size(20.dp),
                        tint = if (isFavorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            IconButton(onClick = onOpen) {
                Icon(
                    Icons.OpenExternal,
                    contentDescription = "Ascolta su Deezer",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onDownload != null) {
                IconButton(onClick = onDownload, enabled = !isDownloading) {
                    when {
                        isDownloading -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                        isDownloaded -> Icon(
                            Icons.Check,
                            contentDescription = "Già scaricato",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        else -> Icon(Icons.Download, contentDescription = "Scarica", modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

/** Intestazione dettaglio in stile Deezer: copertina grande centrata, titolo pesante,
 *  riga azioni con pulsante "Su Deezer" e FAB play viola a destra. */
@Composable
fun DetailHeader(
    image: String?,
    title: String,
    subtitle: String?,
    onPlayAll: (() -> Unit)?,
    onOpen: (() -> Unit)?,
    onMix: (() -> Unit)? = null,
    circle: Boolean = false,
    extra: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Artwork(
            image,
            Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally),
            if (circle) CircleShape else RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.5).sp,
            maxLines = 3,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        extra?.invoke()
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (onOpen != null) {
                OutlinedButton(onClick = onOpen, shape = RoundedCornerShape(24.dp)) {
                    Icon(Icons.OpenExternal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Su Deezer", Modifier.padding(start = 6.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            if (onMix != null) {
                Surface(
                    onClick = onMix,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            Icons.Shuffle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Mix",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
            if (onPlayAll != null) {
                Surface(
                    onClick = onPlayAll,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Play,
                            contentDescription = "Riproduci",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Contenitore pull-to-refresh riutilizzabile sulle liste verticali. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
    content: @Composable BoxScope.() -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        content = content,
    )
}

/** Carica [load] all'ingresso nella schermata; spinner iniziale, errore con "Riprova", poi [content] con pull-to-refresh. */
@Composable
fun <T> Loader(
    key: Any,
    load: suspend () -> T,
    onRefreshExtra: (suspend () -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    var attempt by remember(key) { mutableIntStateOf(0) }
    var state by remember(key) { mutableStateOf<Load<T>>(Load.Loading) }
    var refreshing by remember(key) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(key, attempt) {
        state = Load.Loading
        state = try {
            Load.Ready(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(e.userMessage())
        }
    }

    when (val s = state) {
        Load.Idle, Load.Loading -> Centered { CircularProgressIndicator() }
        is Load.Failed -> ErrorMessage(s.message) { attempt++ }
        is Load.Ready -> RefreshBox(
            refreshing = refreshing,
            onRefresh = {
                if (!refreshing) {
                    refreshing = true
                    scope.launch {
                        try {
                            onRefreshExtra?.invoke()
                            state = Load.Ready(load())
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Mantiene i contenuti già caricati se il refresh fallisce.
                        } finally {
                            refreshing = false
                        }
                    }
                }
            },
        ) {
            content(s.value)
        }
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
fun ErrorMessage(message: String, onRetry: () -> Unit) {
    Centered {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onRetry) { Text("Riprova") }
        }
    }
}

@Composable
fun Attribution() {
    Text(
        "Dati e anteprime da 30 s forniti da Deezer. L'ascolto completo avviene nell'app Deezer.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
    )
}

fun formatDuration(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

fun formatCount(n: Int): String = NumberFormat.getIntegerInstance(Locale.ITALY).format(n)
