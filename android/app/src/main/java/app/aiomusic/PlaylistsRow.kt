package app.aiomusic

import android.content.Context
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object PlaylistOrder {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("museio_order", Context.MODE_PRIVATE)

    fun apply(ctx: Context, user: String, list: List<PlaylistLite>): List<PlaylistLite> {
        val saved = prefs(ctx).getString("playlists_$user", "").orEmpty().split(",").filter { it.isNotEmpty() }
        if (saved.isEmpty()) return list
        val byId = list.associateBy { it.id }
        val known = saved.toSet()
        return saved.mapNotNull { byId[it] } + list.filter { it.id !in known }
    }

    fun save(ctx: Context, user: String, ids: List<String>) {
        prefs(ctx).edit().putString("playlists_$user", ids.joinToString(",")).apply()
    }
}

@Composable
fun PlaylistsRow(vm: MainVM, onOpen: (PlaylistLite) -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val slop = LocalViewConfiguration.current.touchSlop
    val uid = vm.store.userId
    val state = rememberLazyListState()
    val hidden = HiddenPlaylists.ids(ctx, uid)
    val shown = vm.playlists.filter { it.id !in hidden }
    val ids = shown.map { it.id }
    var order by remember(ids, uid) { mutableStateOf(PlaylistOrder.apply(ctx, uid, shown)) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var active by remember { mutableStateOf(false) }
    var moved by remember { mutableStateOf(false) }
    var dragTotal by remember { mutableFloatStateOf(0f) }
    var dragScreenX by remember { mutableFloatStateOf(0f) }
    var settle by remember { mutableStateOf<Job?>(null) }

    fun checkSwap() {
        val id = dragId ?: return
        if (!moved) return
        val from = order.indexOfFirst { it.id == id }
        if (from < 0) return
        val info = state.layoutInfo
        val cur = info.visibleItemsInfo.firstOrNull { it.key == id } ?: return
        val center = dragScreenX + cur.size / 2f

        val target = info.visibleItemsInfo.firstOrNull { item ->
            if (item.key == id) return@firstOrNull false
            val to = order.indexOfFirst { it.id == item.key }
            if (to < 0) return@firstOrNull false
            val targetCenter = item.offset + item.size / 2f
            (to > from && center > targetCenter) || (to < from && center < targetCenter)
        } ?: return

        val to = order.indexOfFirst { it.id == target.key }
        if (to < 0 || from == to) return
        val m = order.toMutableList()
        m.add(to, m.removeAt(from))
        order = m
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun finish() {
        val id = dragId ?: return
        active = false
        PlaylistOrder.save(ctx, uid, order.map { it.id })
        val info = state.layoutInfo
        val cur = info.visibleItemsInfo.firstOrNull { it.key == id }
        val targetScreenX = cur?.offset?.toFloat() ?: dragScreenX
        settle = scope.launch {
            animate(
                initialValue = dragScreenX,
                targetValue = targetScreenX,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
            ) { v, _ -> dragScreenX = v }
            dragId = null
            moved = false
        }
    }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val minSpeed = 8f
        val maxSpeed = 52f
        while (isActive && active) {
            withFrameNanos { }
            val id = dragId ?: continue
            if (!moved) continue
            val info = state.layoutInfo
            val cur = info.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val zone = cur.size * 0.75f
            val vStart = info.viewportStartOffset.toFloat()
            val vEnd = info.viewportEndOffset.toFloat()

            val leftMargin = dragScreenX - vStart
            val rightMargin = vEnd - (dragScreenX + cur.size)

            val step = when {
                leftMargin < zone -> {
                    val ratio = ((zone - leftMargin) / zone).coerceIn(0f, 1f)
                    -(minSpeed + (maxSpeed - minSpeed) * (ratio * ratio))
                }
                rightMargin < zone -> {
                    val ratio = ((zone - rightMargin) / zone).coerceIn(0f, 1f)
                    minSpeed + (maxSpeed - minSpeed) * (ratio * ratio)
                }
                else -> 0f
            }

            if (step != 0f) {
                state.scrollBy(step)
                checkSwap()
            }
        }
    }

    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(order, key = { it.id }) { p ->
            val dragging = dragId == p.id
            val scale by animateFloatAsState(
                targetValue = if (dragging && active) 1.06f else 1f,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
                label = "dragScale",
            )
            val place = if (dragging) Modifier else Modifier.animateItem(
                fadeInSpec = null,
                fadeOutSpec = null,
                placementSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
            )
            Box(
                Modifier
                    .then(place)
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        val curOffset = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == p.id }?.offset?.toFloat() ?: 0f
                        translationX = if (dragging) (dragScreenX - curOffset) else 0f
                        scaleX = scale
                        scaleY = scale
                    }
                    .pointerInput(p.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                settle?.cancel()
                                dragId = p.id
                                moved = false
                                dragTotal = 0f
                                val initial = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == p.id }?.offset?.toFloat() ?: 0f
                                dragScreenX = initial
                                active = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDragEnd = { finish() },
                            onDragCancel = { finish() },
                            onDrag = { change, amount ->
                                change.consume()
                                dragTotal += amount.x
                                if (!moved && kotlin.math.abs(dragTotal) >= slop) moved = true
                                if (moved) {
                                    val info = state.layoutInfo
                                    val itemSize = info.visibleItemsInfo.firstOrNull { it.key == p.id }?.size?.toFloat() ?: 300f
                                    val minX = info.viewportStartOffset.toFloat()
                                    val maxX = (info.viewportEndOffset - itemSize).coerceAtLeast(minX)
                                    dragScreenX = (dragScreenX + amount.x).coerceIn(minX, maxX)
                                    checkSwap()
                                }
                            },
                        )
                    },
            ) {
                MixCard(p.name, p.count, listOf(p.cover)) { if (dragId == null) onOpen(p) }
            }
        }
    }
}
