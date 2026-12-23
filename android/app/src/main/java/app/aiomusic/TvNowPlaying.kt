package app.aiomusic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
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
private fun SeekBar(vm: MainVM) {
    var focused by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Long?>(null) }
    val dur = vm.duration

    LaunchedEffect(scrub) {
        val t = scrub ?: return@LaunchedEffect
        delay(700)
        vm.seek(t)
        scrub = null
    }

    val shown = scrub ?: vm.position
    val frac = if (dur > 0) (shown.toFloat() / dur).coerceIn(0f, 1f) else 0f

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { e ->
                    val left = e.key == Key.DirectionLeft
                    val right = e.key == Key.DirectionRight
                    if (e.type == KeyEventType.KeyDown && dur > 0 && (left || right)) {
                        val step = if (e.nativeKeyEvent.repeatCount > 3) 30_000L else 10_000L
                        val base = scrub ?: vm.position
                        scrub = (base + if (right) step else -step).coerceIn(0L, dur)
                        true
                    } else {
                        false
                    }
                }
                .focusable(),
            contentAlignment = Alignment.CenterStart,
        ) {
            LinearProgressIndicator(
                progress = { frac },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (focused) 12.dp else 6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(6.dp)),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(shown), color = if (focused) Color.White else Color(0x99FFFFFF), fontSize = 16.sp)
            Text(clock(dur), color = Color(0x99FFFFFF), fontSize = 16.sp)
        }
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

    val btn = if (showLyrics) 60.dp else 76.dp
    val btnIcon = if (showLyrics) 32.dp else 42.dp
    val bigBtn = if (showLyrics) 80.dp else 100.dp
    val bigIcon = if (showLyrics) 46.dp else 58.dp

    Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0F))) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 120.dp, end = 48.dp, top = 24.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(if (showLyrics) 0.55f else 1f).fillMaxHeight(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.Start,
            ) {
                if (showLyrics) {
                    Box(Modifier.weight(1f, fill = false).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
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
                    Spacer(Modifier.height(12.dp))
                    TrackText(vm, 28.sp, 19.sp, 14.sp)
                } else {
                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        AsyncImage(
                            model = vm.nowArt,
                            contentDescription = vm.nowTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxHeight()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1C1C22)),
                        )
                        Spacer(Modifier.width(36.dp))
                        Column(Modifier.weight(1f)) { TrackText(vm, 38.sp, 24.sp, 17.sp) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                SeekBar(vm)
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (showLyrics) 14.dp else 40.dp),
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
                        if (vm.repeatState == MediaPlayer.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat", btn, btnIcon,
                        active = vm.repeatState != MediaPlayer.REPEAT_MODE_OFF, activeTint = Accent,
                    ) { vm.cycleRepeat() }
                    TvButton(
                        if (showLyrics) Icons.Filled.MicOff else Icons.Filled.Mic,
                        "Lyrics", btn, btnIcon,
                        active = showLyrics, activeTint = Accent,
                    ) { showLyrics = !showLyrics }
                }
            }

            if (showLyrics) {
                Box(Modifier.weight(0.45f).fillMaxHeight()) {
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
        }

        TvButton(
            Icons.AutoMirrored.Filled.ArrowBack, "Back", 56.dp, 30.dp,
            Modifier.align(Alignment.TopStart).padding(start = 32.dp, top = 24.dp),
        ) { vm.showNow = false }
    }
}

@Composable
private fun TrackText(vm: MainVM, title: TextUnit, artist: TextUnit, quality: TextUnit) {
    Text(
        vm.nowTitle,
        color = Color.White,
        fontSize = title,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
    )
    Text(
        vm.nowArtist,
        color = Color(0xCCFFFFFF),
        fontSize = artist,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
    )
    if (vm.nowQuality.isNotEmpty()) {
        Text(vm.nowQuality, color = Color(0x99FFFFFF), fontSize = quality, maxLines = 1, softWrap = false)
    }
}
