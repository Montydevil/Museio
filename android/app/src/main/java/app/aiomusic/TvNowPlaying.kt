package app.aiomusic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun TvButton(icon: ImageVector, desc: String, big: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val box = if (big) 72.dp else 56.dp
    Box(
        modifier
            .size(box)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color(0x33FFFFFF))
            .border(if (focused) 3.dp else 0.dp, Color.White, CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(if (big) 40.dp else 28.dp))
    }
}

@Composable
fun TvNowPlaying(vm: MainVM) {
    val playFocus = remember { FocusRequester() }

    BackHandler { vm.showNow = false }
    LaunchedEffect(Unit) { playFocus.requestFocus() }
    LaunchedEffect(vm.nowId) { vm.loadLyrics() }
    LaunchedEffect(Unit) {
        while (true) {
            vm.tick()
            delay(250)
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0B0F))
            .padding(horizontal = 56.dp, vertical = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(48.dp),
    ) {
        Column(Modifier.weight(0.42f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            AsyncImage(
                model = vm.nowArt,
                contentDescription = vm.nowTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1C1C22)),
            )
            Spacer(Modifier.height(20.dp))
            Text(vm.nowTitle, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(vm.nowArtist, color = Color(0xCCFFFFFF), fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (vm.nowQuality.isNotEmpty()) {
                Text(vm.nowQuality, color = Color(0x99FFFFFF), fontSize = 14.sp, maxLines = 1)
            }
            Spacer(Modifier.height(16.dp))
            val frac = if (vm.duration > 0) (vm.position.toFloat() / vm.duration).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(0.8f).height(4.dp))
            Row(Modifier.fillMaxWidth(0.8f).padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(clock(vm.position), color = Color(0x99FFFFFF), fontSize = 12.sp)
                Text(clock(vm.duration), color = Color(0x99FFFFFF), fontSize = 12.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                TvButton(Icons.Filled.SkipPrevious, "Previous", false) { vm.prev() }
                TvButton(if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause", true, Modifier.focusRequester(playFocus)) { vm.toggle() }
                TvButton(Icons.Filled.SkipNext, "Next", false) { vm.next() }
                TvButton(if (vm.nowFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favourite", false) { vm.toggleFavorite() }
                TvButton(Icons.Filled.Close, "Close", false) { vm.showNow = false }
            }
        }

        Box(Modifier.weight(0.58f).fillMaxHeight()) {
            val lines = vm.lyrics
            if (lines.isEmpty()) {
                Text(
                    if (vm.lyricsLoading) "Loading lyrics..." else "No lyrics for this track",
                    color = Color(0x80FFFFFF),
                    fontSize = 22.sp,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                val synced = lines.any { it.startMs >= 0 }
                val cur = if (synced) lines.indexOfLast { it.startMs in 0..vm.position } else -1
                val state = rememberLazyListState()
                LaunchedEffect(cur) {
                    if (cur >= 0) state.animateScrollToItem((cur - 2).coerceAtLeast(0))
                }
                LazyColumn(state = state, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(lines) { i, l ->
                        val on = !synced || i == cur
                        Text(
                            l.text.ifBlank { " " },
                            color = if (on) Color.White else Color(0x66FFFFFF),
                            fontSize = if (on && synced) 34.sp else 28.sp,
                            fontWeight = if (on && synced) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                    item { Spacer(Modifier.width(1.dp).height(240.dp)) }
                }
            }
        }
    }
}
