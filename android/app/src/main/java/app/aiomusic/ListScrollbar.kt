package app.aiomusic

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.lerp as lerpColor
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyColumn as BaseLazyColumn

private val MinThumb = 72.dp
private val HitWidth = 40.dp
private val BottomGap = 8.dp
private val RestWidth = 2.5.dp
private val BumpWidth = 22.dp
private val BumpMaxHeight = 110.dp
private const val HideDelayMs = 1200L
private const val GlideSeconds = 0.07f

private class ScrollMetrics(val total: Float, val viewport: Float, val scrolled: Float) {
    val maxScroll: Float get() = total - viewport
}

private class BarGeometry(val lineTop: Float, val length: Float, val track: Float, val maxScroll: Float, val scrolled: Float, val visible: Boolean)

private fun metricsOf(s: LazyListState): ScrollMetrics? {
    val info = s.layoutInfo
    val vis = info.visibleItemsInfo
    if (vis.isEmpty() || info.totalItemsCount == 0) return null
    val avg = vis.sumOf { it.size }.toFloat() / vis.size
    val viewport = (info.viewportEndOffset - info.viewportStartOffset - info.beforeContentPadding - info.afterContentPadding).toFloat()
    val total = avg * info.totalItemsCount
    val scrolled = s.firstVisibleItemIndex * avg + s.firstVisibleItemScrollOffset
    return ScrollMetrics(total, viewport, scrolled)
}

private fun bumpPath(w: Float, h: Float, restW: Float, p: Float): Path {
    val bw = restW + (w - restW) * p
    val nose = w - bw
    val left = w - restW
    return Path().apply {
        moveTo(left, 0f)
        cubicTo(left, h * 0.22f, nose, h * 0.28f, nose, h * 0.5f)
        cubicTo(nose, h * 0.72f, left, h * 0.78f, left, h)
        lineTo(w, h)
        lineTo(w, 0f)
        close()
    }
}

@Composable
fun ListScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    var dragging by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val target = remember { mutableFloatStateOf(0f) }
    val active = state.isScrollInProgress || dragging

    LaunchedEffect(active) {
        if (active) {
            shown = true
        } else {
            delay(HideDelayMs)
            shown = false
        }
    }
    LaunchedEffect(dragging) {
        if (!dragging) return@LaunchedEffect
        var last = 0L
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
            last = now
            val cur = metricsOf(state)?.scrolled ?: continue
            val diff = target.floatValue - cur
            if (abs(diff) > 0.5f) {
                val k = 1f - exp(-dt / GlideSeconds)
                state.scrollBy(diff * k)
            }
        }
    }
    val fade by animateFloatAsState(if (shown) 1f else 0f, tween(200), label = "sbFade")
    val bump by animateFloatAsState(if (dragging) 1f else 0f, tween(180, easing = FastOutSlowInEasing), label = "sbBump")

    BoxWithConstraints(modifier) {
        val heightPx = with(density) { maxHeight.toPx() }
        val trackH = heightPx - with(density) { BottomGap.toPx() }
        val m = metricsOf(state)
        val geo = if (m == null || m.maxScroll <= 1f || trackH <= 0f) {
            BarGeometry(0f, 0f, 0f, 0f, 0f, false)
        } else {
            val minThumb = with(density) { MinThumb.toPx() }
            val length = min(trackH, max(minThumb, trackH * trackH / (trackH + m.maxScroll)))
            val track = trackH - length
            val top = if (track > 0f) (m.scrolled / m.maxScroll).coerceIn(0f, 1f) * track else 0f
            BarGeometry(top, length, track, m.maxScroll, m.scrolled, true)
        }
        val latest = rememberUpdatedState(geo)
        val fadeNow = rememberUpdatedState(fade)

        if (geo.visible && fade > 0.01f) {
            val maxBump = with(density) { BumpMaxHeight.toPx() }
            val bumpH = min(trackH, geo.length + (max(geo.length, maxBump) - geo.length) * bump)
            val bumpTop = (geo.lineTop - (bumpH - geo.length) / 2f).coerceIn(0f, max(0f, trackH - bumpH))
            val restPx = with(density) { RestWidth.toPx() }
            val rest = scheme.onSurface.copy(alpha = 0.5f)
            val glass = scheme.surface.copy(alpha = 0.72f)
            val border = scheme.onSurface
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 2.dp)
                    .offset { IntOffset(0, bumpTop.roundToInt()) }
                    .size(BumpWidth, with(density) { bumpH.toDp() })
                    .graphicsLayer { alpha = fade }
                    .drawBehind {
                        val path = bumpPath(size.width, size.height, restPx, bump)
                        drawPath(path, lerpColor(rest, glass, bump))
                        if (bump > 0f) {
                            drawPath(
                                path,
                                Brush.linearGradient(
                                    listOf(Color.White.copy(alpha = 0.28f * bump), Color.White.copy(alpha = 0.04f * bump)),
                                    start = Offset.Zero,
                                    end = Offset(size.width, size.height),
                                ),
                            )
                            drawPath(path, border.copy(alpha = 0.35f * bump), style = Stroke(1.dp.toPx()))
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val logoAlpha = ((bump - 0.5f) / 0.5f).coerceIn(0f, 1f)
                if (logoAlpha > 0f) {
                    Icon(
                        painterResource(R.drawable.ic_widget_logo),
                        contentDescription = null,
                        tint = scheme.onSurface.copy(alpha = 0.9f * logoAlpha),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.TopEnd)
                .width(HitWidth)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val g = latest.value
                        val y = down.position.y
                        if (!g.visible || fadeNow.value < 0.05f || y < g.lineTop || y > g.lineTop + g.length) return@awaitEachGesture
                        down.consume()
                        target.floatValue = g.scrolled
                        dragging = true
                        drag(down.id) { change ->
                            val dy = change.positionChange().y
                            change.consume()
                            val cur = latest.value
                            if (cur.track > 0f) {
                                target.floatValue = (target.floatValue + dy * cur.maxScroll / cur.track).coerceIn(0f, cur.maxScroll)
                            }
                        }
                        dragging = false
                    }
                },
        )
    }
}

@Composable
fun ScrollbarLazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical = if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: LazyListScope.() -> Unit,
) {
    Box(modifier) {
        BaseLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = contentPadding,
            reverseLayout = reverseLayout,
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
        ListScrollbar(state, Modifier.matchParentSize())
    }
}
