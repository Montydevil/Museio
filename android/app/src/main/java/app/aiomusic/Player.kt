package app.aiomusic

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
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
import kotlin.math.min
import kotlin.math.roundToInt

private val PH = Color(0xFF8E8E93)
private val White70 = Color.White.copy(alpha = 0.7f)

private fun clearOf(progress: Float): Float = ((1f - progress) * 2f).coerceIn(0f, 1f)

private fun GraphicsLayerScope.blurBy(r: Float) {
    if (Build.VERSION.SDK_INT >= 31 && r > 0.5f) renderEffect = BlurEffect(r, r, TileMode.Clamp)
}

private fun Modifier.shrinkLayout(minScale: Float, t: () -> Float): Modifier = this.layout { m, c ->
    val p = m.measure(c)
    val s = 1f - (1f - minScale) * t()
    val h = (p.height * s).roundToInt()
    layout(p.width, h) {
        p.placeWithLayer(0, h - p.height) {
            scaleX = s
            scaleY = s
            transformOrigin = TransformOrigin(0.5f, 1f)
        }
    }
}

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
        var lastHeight by remember { mutableFloatStateOf(heightPx) }
        LaunchedEffect(vm.showNow, heightPx) {
            val resized = heightPx != lastHeight
            lastHeight = heightPx
            if (vm.showNow) {
                offset.animateTo(0f, settle)
            } else if (resized) {
                offset.snapTo(heightPx)
            } else {
                offset.animateTo(heightPx, settle)
            }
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
    val isPod = vm.nowId.startsWith("pod:")
    val dur = maxOf(vm.duration, 1L).toFloat()
    val seekAnim = remember { Animatable(0f) }
    val seekScope = rememberCoroutineScope()
    var holdUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(vm.position) {
        if (drag == null && System.currentTimeMillis() > holdUntil && !seekAnim.isRunning) seekAnim.snapTo(vm.position.toFloat())
    }
    val slabShape = remember { RoundedCornerShape(32.dp) }
    val artShape = remember { RoundedCornerShape(24.dp) }
    val lyricsT by animateFloatAsState(if (showLyrics) 1f else 0f, tween(320, easing = FastOutSlowInEasing), label = "lyricsT")
    BackHandler(enabled = showOutput) { showOutput = false }
    BackHandler(enabled = showLyrics && !showOutput) { showLyrics = false }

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
                Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 10.dp, vertical = 10.dp)
                    .graphicsLayer { alpha = ((progress() - 0.5f) * 2f).coerceIn(0f, 1f) }
                    .glass(slabShape),
            ) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(36.dp).clickable { vm.showNow = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.width(44.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.55f)))
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                        val side = minOf(maxWidth, (maxHeight - 28.dp).coerceAtLeast(0.dp))
                        Box(
                            Modifier.size(side).graphicsLayer {
                                val t = lyricsT
                                alpha = (1f - t).coerceIn(0f, 1f)
                                val s = 1f + 0.04f * t
                                scaleX = s
                                scaleY = s
                            },
                        ) {
                            AsyncImage(
                                model = vm.nowArt, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(artShape).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showLyrics = true },
                            )
                        }
                        if (vm.nowQuality.isNotEmpty()) {
                    Text(
                        vm.nowQuality, fontSize = 11.sp, color = White70, textAlign = TextAlign.Center, maxLines = 1,
                        modifier = Modifier.align(Alignment.Center).offset(y = side / 2 + 12.dp).graphicsLayer { alpha = 1f - lyricsT },
                    )
                }
                        if (lyricsT > 0.01f) {
                            LyricsPane(
                                vm, glow,
                                Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showLyrics = false }.graphicsLayer {
                                    val t = lyricsT
                                    alpha = t.coerceIn(0f, 1f)
                                    val s = 0.98f + 0.02f * t
                                    scaleX = s
                                    scaleY = s
                                },
                            )
                        }
                    }
                    Column(
                        Modifier.fillMaxWidth().graphicsLayer { scaleX = 1f - 0.12f * lyricsT; scaleY = 1f - 0.12f * lyricsT; transformOrigin = TransformOrigin(0.5f, 1f) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(vm.nowTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (isPod) {
                                    Text(
                                        vm.nowArtist, fontSize = 16.sp, color = glow, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { vm.openNowPodcast() },
                                    )
                                } else {
                                    ArtistLinks(vm, vm.nowArtist, androidx.compose.ui.text.TextStyle(fontSize = 16.sp), glow, enabled = true)
                                }
                            }
                            IconButton(onClick = { vm.toggleFavorite() }) {
                                Icon(
                                    if (vm.nowFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                    "Favourite",
                                    tint = if (vm.nowFav) glow else Color.White,
                                )
                            }
                            TrackMenuButton(vm)
                        }
                        Slider(
                            value = seekAnim.value.coerceIn(0f, dur),
                            onValueChange = { v ->
                                val jump = drag == null && kotlin.math.abs(v - seekAnim.value) > dur * 0.02f
                                seekScope.launch {
                                    if (jump) seekAnim.animateTo(v, tween(220, easing = FastOutSlowInEasing)) else seekAnim.snapTo(v)
                                }
                                drag = v
                            },
                            onValueChangeFinished = {
                                drag?.let { vm.seek(it.toLong()) }
                                holdUntil = System.currentTimeMillis() + 1200L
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
                            if (!isPod) GlowToggle(Icons.Filled.Shuffle, "Shuffle", vm.shuffleOn, glow) { vm.toggleShuffle() }
                            if (isPod) {
                                SkipButton(Icons.Filled.Replay10, "Back 10 seconds", -1, 56.dp, 38.dp, Color.White) { vm.skipBy(-10_000L) }
                            } else {
                                SkipButton(Icons.Filled.SkipPrevious, "Previous", -1, 56.dp, 38.dp, Color.White) { vm.prev() }
                            }
                            PlayPauseButton(vm.isPlaying, 76.dp, Color.White) { vm.toggle() }
                            if (isPod) {
                                SkipButton(Icons.Filled.Forward10, "Forward 10 seconds", 1, 56.dp, 38.dp, Color.White) { vm.skipBy(10_000L) }
                            } else {
                                SkipButton(Icons.Filled.SkipNext, "Next", 1, 56.dp, 38.dp, Color.White) { vm.next() }
                            }
                            if (!isPod) GlowToggle(
                                if (vm.repeatState == MediaPlayer.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                "Repeat",
                                vm.repeatState != MediaPlayer.REPEAT_MODE_OFF,
                                glow,
                            ) { vm.cycleRepeat() }
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !showLyrics,
                        enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)),
                        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
                    ) {
                        Column {
                            CarvedLine(Modifier.padding(top = 6.dp))
                            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                PlayerAction(Icons.Filled.Cast, "Output", showOutput, glow, Modifier.width(88.dp)) { showOutput = true }
                                if (isPod) SpeedAction(vm, glow, Modifier.width(88.dp))
                                PlayerAction(Icons.AutoMirrored.Filled.QueueMusic, "Queue", vm.showQueue, glow, Modifier.width(88.dp)) { vm.showQueue = true }
                            }
                        }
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
private fun SpeedAction(vm: MainVM, glow: Color, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val options = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { open = true }.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                Text(speedLabel(vm.speed), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (vm.speed != 1f) glow else Color.White)
            }
            Text("Speed", fontSize = 12.sp, color = if (vm.speed != 1f) glow else White70)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { s ->
                DropdownMenuItem(
                    text = { Text(speedLabel(s), color = if (s == vm.speed) glow else MaterialTheme.colorScheme.onSurface) },
                    onClick = {
                        vm.changeSpeed(s)
                        open = false
                    },
                )
            }
        }
    }
}

private fun speedLabel(s: Float): String = (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()) + "x"

@Composable
fun MiniPlayer(vm: MainVM) {
    val art by rememberArtColors(vm.nowArt)
    val tint by animateColorAsState(art?.base ?: Color(0xFF2C2C2E), tween(600), label = "mini")
    val shape = RoundedCornerShape(22.dp)
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    var cardWidthPx by remember { mutableFloatStateOf(0f) }

    Box(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
            .onSizeChanged { cardWidthPx = it.width.toFloat() }
            .graphicsLayer {
                translationX = offsetX.value
                val progress = if (cardWidthPx > 0f) (kotlin.math.abs(offsetX.value) / cardWidthPx).coerceIn(0f, 1f) else 0f
                alpha = 1f - progress * 0.85f
            }
            .shadow(10.dp, shape)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.90f), tint.copy(alpha = 0.72f))))
            .glass(shape, strength = 0.8f)
            .clickable { vm.showNow = true }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        val limit = if (cardWidthPx > 0f) cardWidthPx * 0.32f else 240f
                        val cur = offsetX.value
                        if (kotlin.math.abs(cur) > limit) {
                            val target = if (cur > 0) (cardWidthPx.takeIf { it > 0 } ?: 1000f) * 1.25f else -(cardWidthPx.takeIf { it > 0 } ?: 1000f) * 1.25f
                            scope.launch {
                                offsetX.animateTo(target, tween(180))
                                vm.stopPlayback()
                            }
                        } else {
                            scope.launch {
                                offsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow))
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            offsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow))
                        }
                    },
                    onDrag = { change, dragAmount ->
                        if (dragAmount.y < -12f && kotlin.math.abs(dragAmount.x) < 8f) {
                            change.consume()
                            vm.showNow = true
                        } else if (kotlin.math.abs(dragAmount.x) > 2f || kotlin.math.abs(offsetX.value) > 0f) {
                            change.consume()
                            scope.launch {
                                offsetX.snapTo(offsetX.value + dragAmount.x)
                            }
                        }
                    }
                )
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
                if (vm.nowId.startsWith("pod:")) SkipButton(Icons.Filled.Replay10, "Back 10 seconds", -1, 44.dp, 28.dp, Color.White) { vm.skipBy(-10_000L) }
                PlayPauseButton(vm.isPlaying, 44.dp, Color.White) { vm.toggle() }
                if (vm.nowId.startsWith("pod:")) {
                    SkipButton(Icons.Filled.Forward10, "Forward 10 seconds", 1, 44.dp, 28.dp, Color.White) { vm.skipBy(10_000L) }
                } else {
                    SkipButton(Icons.Filled.SkipNext, "Next", 1, 44.dp, 28.dp, Color.White) { vm.next() }
                }
            }
        }
    }
}

@Composable
private fun LyricRow(text: String, dist: Int, live: Boolean, glow: Color) {
    val lit = !live || dist == 0
    val alpha by animateFloatAsState(
        if (lit) 1f else (0.55f - 0.09f * (dist - 1)).coerceIn(0.18f, 0.55f),
        tween(200), label = "lyricAlpha",
    )
    val blur by animateFloatAsState(
        if (lit) 0f else min(3f + 2.5f * (dist - 1), 14f),
        tween(200), label = "lyricBlur",
    )
    val scale by animateFloatAsState(if (live && lit) 1.05f else 1f, tween(200), label = "lyricScale")
    Text(
        text.ifBlank { "\u266A" },
        fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Start,
        color = Color.White,
        style = TextStyle(shadow = if (live && lit) Shadow(glow.copy(alpha = 0.85f), Offset.Zero, 28f) else null),
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp).graphicsLayer {
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0.5f)
            blurBy(blur)
        },
    )
}

@Composable
private fun LyricsPane(vm: MainVM, glow: Color, modifier: Modifier) {
    val lines = vm.lyrics
    val synced = lines.any { it.startMs >= 0 }
    var pos by remember { mutableLongStateOf(vm.position) }
    LaunchedEffect(synced, vm.nowId) {
        if (!synced) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            pos = vm.livePosition()
        }
    }
    val idx = if (synced) lines.indexOfLast { it.startMs >= 0 && it.startMs <= pos } else -1
    val state = rememberLazyListState()
    val shape = RoundedCornerShape(24.dp)
    BoxWithConstraints(
        modifier.clip(shape).background(Color.Black.copy(alpha = 0.28f)).carved(shape),
        contentAlignment = Alignment.Center,
    ) {
        val half = maxHeight / 2
        LaunchedEffect(idx, lines.size) {
            if (idx >= 0) state.animateScrollToItem(idx)
        }
        if (lines.isEmpty()) {
            Text(if (vm.lyricsLoading) "Loading lyrics..." else "No lyrics for this track", color = White70)
        } else {
            LazyColumn(
                Modifier.fillMaxSize(), state = state,
                contentPadding = PaddingValues(
                    start = 22.dp, end = 22.dp,
                    top = (half - 30.dp).coerceAtLeast(0.dp), bottom = half,
                ),
            ) {
                itemsIndexed(lines) { i, l ->
                    LyricRow(l.text, if (synced) kotlin.math.abs(i - idx) else 0, synced && idx >= 0, glow)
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
    ModalBottomSheet(
        onDismissRequest = { vm.showQueue = false },
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = null,
    ) {
        AppBackdrop(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)),
                    )
                }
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
    }
}
