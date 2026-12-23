package app.aiomusic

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun TvSideButton(
    icon: ImageVector,
    desc: String,
    big: Boolean = false,
    active: Boolean = false,
    activeTint: Color = Accent,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val sz = if (big) 54.dp else 42.dp
    val defaultTint = if (active) activeTint else Color.White
    Box(
        Modifier
            .size(sz)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color(0x28FFFFFF))
            .border(if (focused) 2.dp else 0.dp, Color.White, CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            desc,
            tint = if (focused) (if (active) activeTint else Color.Black) else defaultTint,
            modifier = Modifier.size(if (big) 30.dp else 22.dp),
        )
    }
}

@Composable
fun TvSidePlayer(vm: MainVM, modifier: Modifier = Modifier) {
    if (!vm.hasNow) return
    var artFocused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .width(320.dp)
            .padding(12.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier
                    .fillMaxWidth(0.85f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .border(if (artFocused) 3.dp else 0.dp, Color.White, RoundedCornerShape(14.dp))
                    .onFocusChanged { artFocused = it.isFocused }
                    .clickable { vm.showNow = true },
            ) {
                AsyncImage(
                    model = vm.nowArt,
                    contentDescription = "Expand Now Playing",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().background(Color(0xFF1C1C22)),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                vm.nowTitle,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(0.9f),
            )
            Text(
                vm.nowArtist,
                color = Color(0xCCFFFFFF),
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(0.9f),
            )
            Spacer(Modifier.height(10.dp))
            val frac = if (vm.duration > 0) (vm.position.toFloat() / vm.duration).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(0.9f).height(4.dp))
            Row(
                Modifier.fillMaxWidth(0.9f).padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(clock(vm.position), color = Color(0x99FFFFFF), fontSize = 11.sp)
                Text(clock(vm.duration), color = Color(0x99FFFFFF), fontSize = 11.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvSideButton(
                    if (vm.nowFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    "Favourite",
                    active = vm.nowFav,
                ) { vm.toggleFavorite() }
                TvSideButton(Icons.Filled.SkipPrevious, "Previous") { vm.prev() }
                TvSideButton(
                    if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    "Play/Pause",
                    big = true,
                ) { vm.toggle() }
                TvSideButton(Icons.Filled.SkipNext, "Next") { vm.next() }
            }
        }
    }
}
