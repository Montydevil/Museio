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
    val uid = vm.store.userId
    val state = rememberLazyListState()
    val ids = vm.playlists.map { it.id }
    var order by remember(ids, uid) { mutableStateOf(PlaylistOrder.apply(ctx, uid, vm.playlists)) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var active by remember { mutableStateOf(false) }
    var dragDx by remember { mutableFloatStateOf(0f) }
    var settle by remember { mutableStateOf<Job?>(null) }

    fun checkSwap() {
        val id = dragId ?: return
        val info = state.layoutInfo.visibleItemsInfo
        val cur = info.firstOrNull { it.key == id } ?: return
        val center = cur.offset + dragDx + cur.size / 2f
        val target = info.firstOrNull {
            it.key != id && center >= it.offset && center <= it.offset + it.size
        } ?: return
        val from = order.indexOfFirst { it.id == id }
        val to = order.indexOfFirst { it.id == target.key }
        if (from < 0 || to < 0 || from == to) return
        val m = order.toMutableList()
        m.add(to, m.removeAt(from))
        order = m
        dragDx += (cur.offset - target.offset).toFloat()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun finish() {
        if (dragId == null) return
        active = false
        PlaylistOrder.save(ctx, uid, order.map { it.id })
        settle = scope.launch {
            animate(
                initialValue = dragDx,
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow),
            ) { v, _ -> dragDx = v }
            dragId = null
        }
    }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val maxStep = 20f
        while (isActive && active) {
            withFrameNanos { }
            val id = dragId ?: continue
            val info = state.layoutInfo
            val cur = info.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val zone = cur.size * 0.4f
            val left = cur.offset + dragDx - info.viewportStartOffset
            val right = info.viewportEndOffset - (cur.offset + dragDx + cur.size)
            val step = when {
                left < zone -> -maxStep * ((zone - left) / zone).coerceIn(0f, 1f)
                right < zone -> maxStep * ((zone - right) / zone).coerceIn(0f, 1f)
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
            val info = state.layoutInfo
            val curItem = info.visibleItemsInfo.firstOrNull { it.key == p.id }
            val clampedDx = if (curItem != null) {
                val minDx = (info.viewportStartOffset - curItem.offset).toFloat()
                val maxDx = (info.viewportEndOffset - (curItem.offset + curItem.size)).toFloat()
                dragDx.coerceIn(minDx, maxDx)
            } else dragDx
            Box(
                Modifier
                    .then(place)
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        translationX = if (dragging) clampedDx else 0f
                        scaleX = scale
                        scaleY = scale
                    }
                    .pointerInput(p.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                settle?.cancel()
                                dragId = p.id
                                dragDx = 0f
                                active = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDragEnd = { finish() },
                            onDragCancel = { finish() },
                            onDrag = { change, amount ->
                                change.consume()
                                dragDx += amount.x
                                checkSwap()
                            },
                        )
                    },
            ) {
                MixCard(p.name, p.count, listOf(p.cover)) { if (dragId == null) onOpen(p) }
            }
        }
    }
}
