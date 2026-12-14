package app.aiomusic

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player as MediaPlayer
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PH = Color(0xFF8E8E93)
private val White70 = Color.White.copy(alpha = 0.7f)

private fun clearOf(progress: Float): Float = ((1f - progress) * 2f).coerceIn(0f, 1f)

private class DockShape(
    val t: Float,
    val side: Float,
    val miniH: Float,
    val bottom: Float,
    val openR: Float,
    val miniR: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val left = side * t
        val right = size.width - side * t
        val b = size.height - bottom * t
        val top = (size.height - bottom - miniH) * t
        val rt = openR + (miniR - openR) * t
        val rb = miniR * t
        return Outline.Rounded(
            RoundRect(
                left = left, top = top, right = right, bottom = b,
                topLeftCornerRadius = CornerRadius(rt),
                topRightCornerRadius = CornerRadius(rt),
                bottomRightCornerRadius = CornerRadius(rb),
                bottomLeftCornerRadius = CornerRadius(rb),
            ),
        )
    }
}

@Composable
fun PlayerHost(vm: MainVM) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heightPx = with(density) { maxHeight.toPx() }
        val sidePx = with(density) { 10.dp.toPx() }
        val miniHPx = with(density) { 60.dp.toPx() }
        val navInset = WindowInsets.navigationBars.getBottom(density)
        val bottomPx = with(density) { 86.dp.toPx() } + navInset
        val openR = with(density) { 28.dp.toPx() }
        val miniR = with(density) { 22.dp.toPx() }
        val offset = remember { Animatable(heightPx) }
        val settle = remember { spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow) }
        LaunchedEffect(vm.showNow) {
            offset.animateTo(if (vm.showNow) 0f else heightPx, settle)
        }
        val progress = remember(heightPx) { { (1f - offset.value / heightPx).coerceIn(0f, 1f) } }
        val visible by remember(heightPx) { derivedStateOf { offset.value < heightPx - 1f } }
        val dragState = rememberDraggableState { d ->
            scope.launch { offset.snapTo((offset.value + d).coerceIn(0f, heightPx)) }
        }
        if (visible) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = progress()
                        alpha = (p / 0.15f).coerceIn(0f, 1f)
                        shape = DockShape(1f - p, sidePx, miniHPx, bottomPx, openR, miniR)
                        clip = true
                    }
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        onDragStopped = { v ->
                            val close = offset.value > heightPx * 0.22f || v > 1500f
                            if (close) {
                                vm.showNow = false
                                scope.launch { offset.animateTo(heightPx, settle) }
                            } else {
                                vm.showNow = true
                                scope.launch { offset.animateTo(0f, settle) }
                            }
                        },
                    ),
            ) { NowPlaying(vm, progress) }
        }
    }
}

@Composable
private fun NowPlaying(vm: MainVM, progress: () -> Float) {
    LaunchedEffect(Unit) {
        while (true) {
            vm.tick()
            delay(500)
        }
    }
    LaunchedEffect(vm.nowId) { vm.loadLyrics() }
    val ctx = LocalContext.current
    val blurOk = Build.VERSION.SDK_INT >= 31
    val art by rememberArtColors(vm.nowArt)
    val base by animateColorAsState(art?.base ?: Color(0xFF1C1C1E), tween(600), label = "base")
    val glow by animateColorAsState(art?.accent ?: MaterialTheme.colorScheme.primary, tween(600), label = "glow")
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showOutput by rememberSaveable { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = maxOf(vm.duration, 1L).toFloat()
    val slabShape = remember { RoundedCornerShape(32.dp) }
    val artShape = remember { RoundedCornerShape(24.dp) }
    BackHandler(enabled = showOutput) { showOutput = false }

    Box(Modifier.fillMaxSize().background(base)) {
        if (!blurOk) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(vm.nowArt).size(20).build(),
                contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AsyncImage(
            model = vm.nowArt, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val clear = clearOf(progress())
                val s = 1.25f - 0.25f * clear
                scaleX = s
                scaleY = s
                if (blurOk) {
                    val r = 120f * (1f - clear)
                    if (r > 0.5f) renderEffect = BlurEffect(r, r, TileMode.Clamp)
                } else {
                    alpha = clear
                }
            },
        )
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = 0.25f + 0.75f * (1f - clearOf(progress())) }
                .background(Brush.verticalGradient(listOf(base.copy(alpha = 0.50f), Color.Black.copy(alpha = 0.78f)))),
        )
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(
                Modifier.fillMaxSize().systemBarsPadding().padding(10.dp)
                    .graphicsLayer { alpha = ((progress() - 0.5f) * 2f).coerceIn(0f, 1f) }
                    .glass(slabShape),
            ) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(36.dp).clickable { vm.showNow = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.width(44.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.55f)))
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                        val side = minOf(maxWidth, maxHeight)
                        Box(Modifier.size(side)) {
                            if (showLyrics) {
                                LyricsPane(vm, Modifier.fillMaxSize())
                            } else {
                                AsyncImage(
                                    model = vm.nowArt, contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(artShape).background(PH).carved(artShape),
                                )
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(vm.nowTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(vm.nowArtist, fontSize = 16.sp, color = glow, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { vm.toggleFavorite() }) {
                            Icon(
                                if (vm.nowFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                "Favourite",
                                tint = if (vm.nowFav) glow else Color.White,
                            )
                        }
                    }
                    Slider(
                        value = (drag ?: vm.position.toFloat()).coerceIn(0f, dur),
                        onValueChange = { drag = it },
                        onValueChangeFinished = {
                            drag?.let { vm.seek(it.toLong()) }
                            drag = null
                        },
                        valueRange = 0f..dur,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White, activeTrackColor = glow,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                        ),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmt(drag?.toLong() ?: vm.position), fontSize = 12.sp, color = White70)
                        Text(fmt(vm.duration), fontSize = 12.sp, color = White70)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        GlowToggle(Icons.Filled.Shuffle, "Shuffle", vm.shuffleOn, glow) { vm.toggleShuffle() }
                        SkipButton(Icons.Filled.SkipPrevious, "Previous", -1, 56.dp, 38.dp, Color.White) { vm.prev() }
                        PlayPauseButton(vm.isPlaying, 76.dp, Color.White) { vm.toggle() }
                        SkipButton(Icons.Filled.SkipNext, "Next", 1, 56.dp, 38.dp, Color.White) { vm.next() }
                        GlowToggle(
                            if (vm.repeatState == MediaPlayer.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            "Repeat",
                            vm.repeatState != MediaPlayer.REPEAT_MODE_OFF,
                            glow,
                        ) { vm.cycleRepeat() }
                    }
                    CarvedLine(Modifier.padding(top = 6.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        PlayerAction(Icons.Filled.Speaker, "Output", showOutput, glow, Modifier.weight(1f)) { showOutput = true }
                        PlayerAction(Icons.AutoMirrored.Filled.QueueMusic, "Queue", vm.showQueue, glow, Modifier.weight(1f)) { vm.showQueue = true }
                        PlayerAction(Icons.Filled.MusicNote, "Lyrics", showLyrics, glow, Modifier.weight(1f)) { showLyrics = !showLyrics }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = showOutput,
            enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220)),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.92f, animationSpec = tween(150)),
        ) {
            OutputCard(base, glow) { showOutput = false }
        }
    }
    if (vm.showQueue) QueueSheet(vm)
}

@Composable
private fun PlayerAction(icon: ImageVector, label: String, active: Boolean, glow: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).clickable { onClick() }.padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (active) glow else Color.White, modifier = Modifier.size(24.dp))
        Text(label, fontSize = 12.sp, color = if (active) glow else White70)
    }
}

@Composable
fun MiniPlayer(vm: MainVM) {
    val art by rememberArtColors(vm.nowArt)
    val tint by animateColorAsState(art?.base ?: Color(0xFF2C2C2E), tween(600), label = "mini")
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
            .shadow(10.dp, shape)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.90f), tint.copy(alpha = 0.72f))))
            .glass(shape, strength = 0.8f)
            .clickable { vm.showNow = true }
            .pointerInput(Unit) {
                detectVerticalDragGestures { _, dy -> if (dy < -10f) vm.showNow = true }
            },
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = vm.nowArt, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(PH),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(vm.nowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(vm.nowArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = White70)
                }
                PlayPauseButton(vm.isPlaying, 44.dp, Color.White) { vm.toggle() }
                SkipButton(Icons.Filled.SkipNext, "Next", 1, 44.dp, 28.dp, Color.White) { vm.next() }
            }
        }
    }
}

@Composable
private fun LyricsPane(vm: MainVM, modifier: Modifier) {
    val lines = vm.lyrics
    val synced = lines.any { it.startMs >= 0 }
    val idx = if (synced) lines.indexOfLast { it.startMs >= 0 && it.startMs <= vm.position } else -1
    val state = rememberLazyListState()
    val shape = RoundedCornerShape(24.dp)
    LaunchedEffect(idx) {
        if (idx >= 0) state.animateScrollToItem((idx - 2).coerceAtLeast(0))
    }
    Box(
        modifier.clip(shape).background(Color.Black.copy(alpha = 0.28f)).carved(shape),
        contentAlignment = Alignment.Center,
    ) {
        if (lines.isEmpty()) {
            Text(if (vm.lyricsLoading) "Loading lyrics..." else "No lyrics for this track", color = White70)
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(18.dp)) {
                itemsIndexed(lines) { i, l ->
                    Text(
                        l.text.ifBlank { "..." },
                        fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Start,
                        color = if (!synced || i == idx) Color.White else Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(vm: MainVM) {
    LaunchedEffect(Unit) { vm.refreshQueue() }
    val state = rememberLazyListState()
    LaunchedEffect(vm.queue.size) {
        if (vm.queue.isNotEmpty()) state.scrollToItem(vm.queueIndex.coerceIn(0, vm.queue.size - 1))
    }
    ModalBottomSheet(onDismissRequest = { vm.showQueue = false }) {
        Text("Queue", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        if (vm.queue.isEmpty()) {
            Text("Nothing in the queue", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), state = state) {
            itemsIndexed(vm.queue) { i, q ->
                val on = i == vm.queueIndex
                Row(
                    Modifier.fillMaxWidth().clickable { vm.jumpTo(i) }.padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = q.art, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(PH),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) acc else MaterialTheme.colorScheme.onSurface)
                        Text(q.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
