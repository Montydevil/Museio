package app.aiomusic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
private fun TvButton(
    icon: ImageVector,
    desc: String,
    big: Boolean,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeTint: Color? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val box = if (big) 68.dp else 52.dp
    val defaultTint = if (active && activeTint != null) activeTint else Color.White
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
        Icon(
            icon,
            desc,
            tint = if (focused) (if (active && activeTint != null) activeTint else Color.Black) else defaultTint,
            modifier = Modifier.size(if (big) 38.dp else 26.dp),
        )
    }
}

@Composable
fun TvNowPlaying(vm: MainVM) {
    val playFocus = remember { FocusRequester() }
    var showLyrics by rememberSaveable { mutableStateOf(false) }

    BackHandler { vm.showNow = false }
    LaunchedEffect(Unit) { playFocus.requestFocus() }
    LaunchedEffect(vm.nowId) { vm.loadLyrics() }
    LaunchedEffect(Unit) {
        while (true) {
            vm.tick()
            delay(200)
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0B0F))
            .padding(horizontal = 48.dp, vertical = 32.dp),
        horizontalArrangement = if (showLyrics) Arrangement.spacedBy(40.dp) else Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showLyrics) {
            Box(Modifier.weight(0.55f).fillMaxHeight()) {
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
                    val cur by remember(lines, vm.position) {
                        derivedStateOf {
                            if (synced) lines.indexOfLast { it.startMs in 0..vm.position } else -1
                        }
                    }
                    val state = rememberLazyListState()
                    var lastScrolled by remember { mutableIntStateOf(-1) }

                    LaunchedEffect(cur) {
                        if (cur >= 0 && cur != lastScrolled) {
                            lastScrolled = cur
                            val target = (cur - 2).coerceAtLeast(0)
                            state.animateScrollToItem(target)
                        }
                    }

                    LazyColumn(
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(lines, key = { index, item -> "$index-${item.startMs}" }) { i, l ->
                            val on = !synced || i == cur
                            Text(
                                text = l.text.ifBlank { " " },
                                color = if (on) Color.White else Color(0x66FFFFFF),
                                fontSize = if (on && synced) 32.sp else 24.sp,
                                lineHeight = if (on && synced) 42.sp else 32.sp,
                                fontWeight = if (on && synced) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                        item { Spacer(Modifier.width(1.dp).height(240.dp)) }
                    }
                }
            }
        }

        Column(
            modifier = if (showLyrics) Modifier.weight(0.45f).fillMaxHeight() else Modifier.fillMaxWidth(0.48f).fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AsyncImage(
                model = vm.nowArt,
                contentDescription = vm.nowTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(if (showLyrics) 0.85f else 0.75f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1C1C22)),
            )
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth(if (showLyrics) 0.85f else 0.75f)) {
                Text(
                    vm.nowTitle,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    vm.nowArtist,
                    color = Color(0xCCFFFFFF),
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (vm.nowQuality.isNotEmpty()) {
                    Text(vm.nowQuality, color = Color(0x99FFFFFF), fontSize = 13.sp, maxLines = 1)
                }
                Spacer(Modifier.height(14.dp))
                val frac = if (vm.duration > 0) (vm.position.toFloat() / vm.duration).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(4.dp))
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(clock(vm.position), color = Color(0x99FFFFFF), fontSize = 12.sp)
                    Text(clock(vm.duration), color = Color(0x99FFFFFF), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", false) { vm.showNow = false }
                TvButton(
                    if (vm.nowFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    "Favourite",
                    false,
                    active = vm.nowFav,
                    activeTint = Accent,
                ) { vm.toggleFavorite() }
                TvButton(Icons.Filled.SkipPrevious, "Previous", false) { vm.prev() }
                TvButton(
                    if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    "Play or pause",
                    true,
                    Modifier.focusRequester(playFocus),
                ) { vm.toggle() }
                TvButton(Icons.Filled.SkipNext, "Next", false) { vm.next() }
                TvButton(
                    if (showLyrics) Icons.Filled.MicOff else Icons.Filled.Mic,
                    "Lyrics",
                    false,
                    active = showLyrics,
                    activeTint = Accent,
                ) { showLyrics = !showLyrics }
                TvButton(Icons.Filled.Close, "Close", false) { vm.showNow = false }
            }
        }
    }
}
