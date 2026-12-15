package app.aiomusic

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val HomeHeaderHeight = 72.dp

@Composable
fun MonoLogo(width: Dp, color: Color) {
    Canvas(Modifier.size(width, width * (532f / 620f))) {
        val s = size.width / 620f
        val bars = listOf(
            floatArrayOf(202.5f, 358.5f, 307f),
            floatArrayOf(335.5f, 246f, 532f),
            floatArrayOf(468.5f, 327.5f, 369f),
            floatArrayOf(601.5f, 246f, 532f),
            floatArrayOf(734.5f, 358.5f, 307f),
        )
        for (b in bars) {
            drawRoundRect(
                color = color,
                topLeft = Offset((b[0] - 202f) * s, (b[1] - 246f) * s),
                size = Size(87f * s, b[2] * s),
                cornerRadius = CornerRadius(43.5f * s, 43.5f * s),
            )
        }
    }
}

@Composable
fun HomeHeader(state: LazyListState, server: String, modifier: Modifier = Modifier) {
    val range = with(LocalDensity.current) { 90.dp.toPx() }
    val t by remember(state, range) {
        derivedStateOf {
            val raw = if (state.firstVisibleItemIndex > 0) range else state.firstVisibleItemScrollOffset.toFloat()
            (raw / range).coerceIn(0f, 1f)
        }
    }
    val host = server.removePrefix("https://").removePrefix("http://").trimEnd('/')
    Row(
        modifier.fillMaxWidth()
            .height(HomeHeaderHeight - 24.dp * t)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoLogo(44.dp - 20.dp * t, MaterialTheme.colorScheme.onBackground)
        if (t < 1f) {
            Spacer(Modifier.width(12.dp))
            Column(Modifier.graphicsLayer { alpha = (1f - t * 1.5f).coerceIn(0f, 1f) }) {
                Text("Museio", fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (host.isNotEmpty()) {
                    Text(
                        host, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
