package app.aiomusic

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PH = Color(0xFF8E8E93)
private val White70 = Color.White.copy(alpha = 0.7f)

private fun clearOf(progress: Float): Float = ((1f - progress) * 2f).coerceIn(0f, 1f)

@Composable
fun PlayerHost(vm: MainVM) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val topShape = remember { RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heightPx = with(density) { maxHeight.toPx() }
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
                        translationY = offset.value
                        alpha = (progress() * 4f).coerceIn(0f, 1f)
                        shape = topShape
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
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = maxOf(vm.duration, 1L).toFloat()
    val slabShape = remember { RoundedCornerShape(32.dp) }
    val slabBrush = remember { Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.07f))) }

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
                    .clip(slabShape)
                    .background(slabBrush),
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
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(PH),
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
                        IconButton(onClick = { vm.toggleShuffle() }) {
                            Icon(Icons.Filled.Shuffle, "Shuffle", tint = if (vm.shuffleOn) glow else White70)
                        }
                        IconButton(onClick = { vm.prev() }, modifier = Modifier.size(56.dp)) {
                            Icon(Icons.Filled.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(36.dp))
                        }
                        Box(
                            Modifier.size(72.dp).clip(CircleShape).background(Color.White).clickable { vm.toggle() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                "Play or pause", tint = Color(0xFF111111), modifier = Modifier.size(42.dp),
                            )
                        }
                        IconButton(onClick = { vm.next() }, modifier = Modifier.size(56.dp)) {
                            Icon(Icons.Filled.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(36.dp))
                        }
                        IconButton(onClick = { vm.cycleRepeat() }) {
                            Icon(
                                if (vm.repeatState == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                "Repeat",
                                tint = if (vm.repeatState != androidx.media3.common.Player.REPEAT_MODE_OFF) glow else White70,
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        PlayerAction(Icons.Filled.Speaker, "Output", false, glow, Modifier.weight(1f)) { vm.openOutput() }
                        PlayerAction(Icons.AutoMirrored.Filled.QueueMusic, "Queue", vm.showQueue, glow, Modifier.weight(1f)) { vm.showQueue = true }
                        PlayerAction(Icons.Filled.MusicNote, "Lyrics", showLyrics, glow, Modifier.weight(1f)) { showLyrics = !showLyrics }
                    }
                }
            }
        }
    }
    if (vm.showQueue) QueueSheet(vm)
}

@Composable
private fun PlayerAction(icon: ImageVector, label: String, active: Boolean, glow: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable { onClick() }.padding(vertical = 8.dp),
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
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
            .shadow(8.dp, shape)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.95f), tint.copy(alpha = 0.80f))))
            .clickable { vm.showNow = true }
            .pointerInput(Unit) {
                detectVerticalDragGestures { _, dy -> if (dy < -10f) vm.showNow = true }
            },
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = vm.nowArt, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(PH),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(vm.nowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(vm.nowArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = White70)
                }
                IconButton(onClick = { vm.toggle() }) {
                    Icon(if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause", tint = Color.White)
                }
                IconButton(onClick = { vm.next() }) { Icon(Icons.Filled.SkipNext, "Next", tint = Color.White) }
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
    LaunchedEffect(idx) {
        if (idx >= 0) state.animateScrollToItem((idx - 2).coerceAtLeast(0))
    }
    Box(
        modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = 0.28f)),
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
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(PH),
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
