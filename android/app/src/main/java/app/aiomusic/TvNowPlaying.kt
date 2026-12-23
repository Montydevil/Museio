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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player as MediaPlayer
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
    box: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeTint: Color? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val tint = if (active && activeTint != null) activeTint else Color.White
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
            tint = if (focused) (if (active && activeTint != null) activeTint else Color.Black) else tint,
            modifier = Modifier.size(iconSize),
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

    val btn = if (showLyrics) 60.dp else 72.dp
    val btnIcon = if (showLyrics) 32.dp else 40.dp
    val bigBtn = if (showLyrics) 80.dp else 96.dp
    val bigIcon = if (showLyrics) 46.dp else 56.dp

    Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0F))) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 24.dp),
            horizontalArrangement = if (showLyrics) Arrangement.spacedBy(40.dp) else Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showLyrics) {
                Box(Modifier.weight(0.55f).fillMaxHeight().padding(start = 72.dp)) {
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
                modifier = if (showLyrics) {
                    Modifier.weight(0.45f).fillMaxHeight()
                } else {
                    Modifier.widthIn(max = 600.dp).fillMaxWidth(0.6f).fillMaxHeight()
                },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = vm.nowArt,
                        contentDescription = vm.nowTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF1C1C22)),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        vm.nowTitle,
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        vm.nowArtist,
                        color = Color(0xCCFFFFFF),
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (vm.nowQuality.isNotEmpty()) {
                        Text(vm.nowQuality, color = Color(0x99FFFFFF), fontSize = 15.sp, maxLines = 1)
                    }
                    Spacer(Modifier.height(12.dp))
                    val frac = if (vm.duration > 0) (vm.position.toFloat() / vm.duration).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(6.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(clock(vm.position), color = Color(0x99FFFFFF), fontSize = 14.sp)
                        Text(clock(vm.duration), color = Color(0x99FFFFFF), fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvButton(
                        Icons.Filled.Shuffle, "Shuffle", btn, btnIcon,
                        active = vm.shuffleOn, activeTint = Accent,
                    ) { vm.toggleShuffle() }
                    TvButton(Icons.Filled.SkipPrevious, "Previous", btn, btnIcon) { vm.prev() }
                    TvButton(
                        if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        "Play or pause",
                        bigBtn,
                        bigIcon,
                        Modifier.focusRequester(playFocus),
                    ) { vm.toggle() }
                    TvButton(Icons.Filled.SkipNext, "Next", btn, btnIcon) { vm.next() }
                    TvButton(
                        if (showLyrics) Icons.Filled.MicOff else Icons.Filled.Mic,
                        "Lyrics", btn, btnIcon,
                        active = showLyrics, activeTint = Accent,
                    ) { showLyrics = !showLyrics }
                    TvButton(
                        if (vm.repeatState == MediaPlayer.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat", btn, btnIcon,
                        active = vm.repeatState != MediaPlayer.REPEAT_MODE_OFF, activeTint = Accent,
                    ) { vm.cycleRepeat() }
                }
            }
        }

        TvButton(
            Icons.AutoMirrored.Filled.ArrowBack, "Back", 56.dp, 30.dp,
            Modifier.align(Alignment.TopStart).padding(start = 32.dp, top = 24.dp),
        ) { vm.showNow = false }
    }
}
