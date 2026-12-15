package app.aiomusic

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun DownloadedMark(modifier: Modifier = Modifier, sizeDp: Dp = 16.dp, tint: Color = Color.Unspecified) {
    val c = if (tint == Color.Unspecified) acc else tint
    Canvas(modifier.size(sizeDp)) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.13f
        val chevron = Path().apply {
            moveTo(w * 0.24f, h * 0.26f)
            lineTo(w * 0.5f, h * 0.54f)
            lineTo(w * 0.76f, h * 0.26f)
        }
        drawPath(chevron, c, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(c, Offset(w * 0.2f, h * 0.8f), Offset(w * 0.8f, h * 0.8f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}
