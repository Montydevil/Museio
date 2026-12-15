package app.aiomusic

import android.content.Context
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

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
    val uid = vm.store.userId
    val state = rememberLazyListState()
    val ids = vm.playlists.map { it.id }
    var order by remember(ids, uid) { mutableStateOf(PlaylistOrder.apply(ctx, uid, vm.playlists)) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDx by remember { mutableFloatStateOf(0f) }

    fun finish() {
        if (dragId != null) PlaylistOrder.save(ctx, uid, order.map { it.id })
        dragId = null
        dragDx = 0f
    }

    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(order, key = { it.id }) { p ->
            val dragging = dragId == p.id
            Box(
                Modifier
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        translationX = if (dragging) dragDx else 0f
                        val s = if (dragging) 1.06f else 1f
                        scaleX = s
                        scaleY = s
                    }
                    .pointerInput(p.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                dragId = p.id
                                dragDx = 0f
                            },
                            onDragEnd = { finish() },
                            onDragCancel = { finish() },
                            onDrag = { change, amount ->
                                change.consume()
                                dragDx += amount.x
                                val info = state.layoutInfo.visibleItemsInfo
                                val cur = info.firstOrNull { it.key == p.id }
                                if (cur != null) {
                                    val center = cur.offset + dragDx + cur.size / 2f
                                    val target = info.firstOrNull {
                                        it.key != p.id && center >= it.offset && center <= it.offset + it.size
                                    }
                                    if (target != null) {
                                        val from = order.indexOfFirst { it.id == p.id }
                                        val to = order.indexOfFirst { it.id == target.key }
                                        if (from >= 0 && to >= 0 && from != to) {
                                            val m = order.toMutableList()
                                            m.add(to, m.removeAt(from))
                                            order = m
                                            dragDx += (cur.offset - target.offset).toFloat()
                                        }
                                    }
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
