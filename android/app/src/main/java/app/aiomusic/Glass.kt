package app.aiomusic

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

fun Modifier.carved(shape: Shape, width: Dp = 1.5.dp): Modifier = this.drawWithContent {
    drawContent()
    val s = width.toPx()
    val outer = shape.createOutline(size, layoutDirection, this)
    drawOutline(
        outer,
        Brush.linearGradient(
            listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent, Color.White.copy(alpha = 0.40f)),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
        style = Stroke(s),
    )
    inset(s) {
        val inner = shape.createOutline(size, layoutDirection, this)
        drawOutline(
            inner,
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.35f), Color.Transparent, Color.Black.copy(alpha = 0.30f)),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
            style = Stroke(s * 0.7f),
        )
    }
}

fun Modifier.glass(shape: Shape, tint: Color = Color.White, strength: Float = 1f): Modifier =
    this.clip(shape)
        .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.22f * strength), tint.copy(alpha = 0.08f * strength))))
        .carved(shape)

@Composable
fun CarvedLine(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(4.dp)) {
        val px = 1.2.dp.toPx()
        val dark = Brush.horizontalGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f), Color.Black.copy(alpha = 0.5f), Color.Transparent),
        )
        val light = Brush.horizontalGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = 0.4f), Color.White.copy(alpha = 0.4f), Color.Transparent),
        )
        drawLine(dark, Offset(0f, px), Offset(size.width, px), strokeWidth = px, cap = StrokeCap.Butt)
        drawLine(light, Offset(0f, px * 2f), Offset(size.width, px * 2f), strokeWidth = px, cap = StrokeCap.Butt)
    }
}

@Composable
fun GlowToggle(icon: ImageVector, desc: String, on: Boolean, glow: Color, onClick: () -> Unit) {
    val a by animateFloatAsState(if (on) 1f else 0f, tween(320), label = "glow")
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier.size(52.dp)
            .drawBehind {
                if (a > 0.01f) {
                    drawCircle(
                        Brush.radialGradient(
                            listOf(glow.copy(alpha = 0.70f * a), glow.copy(alpha = 0.25f * a), Color.Transparent),
                            center = center,
                            radius = size.minDimension * 0.95f,
                        ),
                        radius = size.minDimension * 0.95f,
                    )
                }
            }
            .graphicsLayer { val s = 1f + 0.12f * a; scaleX = s; scaleY = s }
            .clickable(interactionSource = src, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = lerp(Color.White.copy(alpha = 0.42f), Color.White, a), modifier = Modifier.size(26.dp))
        Box(
            Modifier.align(Alignment.BottomCenter).size(5.dp)
                .graphicsLayer { alpha = a }
                .background(glow, androidx.compose.foundation.shape.CircleShape),
        )
    }
}

@Composable
fun PlayPauseButton(playing: Boolean, size: Dp, tint: Color, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val held by src.collectIsPressedAsState()
    val morph by animateFloatAsState(if (playing) 1f else 0f, tween(280, easing = FastOutSlowInEasing), label = "morph")
    val bump = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(playing) {
        if (first) {
            first = false
            return@LaunchedEffect
        }
        bump.animateTo(0.62f, tween(110))
        bump.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow))
    }
    val press by animateFloatAsState(if (held) 0.78f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "press")
    Box(
        Modifier.size(size)
            .graphicsLayer { val s = press * bump.value; scaleX = s; scaleY = s }
            .clickable(interactionSource = src, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.PlayArrow, "Play", tint = tint,
            modifier = Modifier.size(size * 0.7f).graphicsLayer {
                alpha = 1f - morph
                val k = 0.6f + 0.4f * (1f - morph)
                scaleX = k
                scaleY = k
                rotationZ = -30f * morph
            },
        )
        Icon(
            Icons.Filled.Pause, "Pause", tint = tint,
            modifier = Modifier.size(size * 0.7f).graphicsLayer {
                alpha = morph
                val k = 0.6f + 0.4f * morph
                scaleX = k
                scaleY = k
                rotationZ = 30f * (1f - morph)
            },
        )
    }
}

@Composable
fun SkipButton(icon: ImageVector, desc: String, dir: Int, size: Dp, iconSize: Dp, tint: Color, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val held by src.collectIsPressedAsState()
    val press by animateFloatAsState(if (held) 0.8f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "skipPress")
    val pop = remember { Animatable(1f) }
    val nudge = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val d = LocalDensity.current.density
    Box(
        Modifier.size(size)
            .graphicsLayer {
                val s = press * pop.value
                scaleX = s
                scaleY = s
                translationX = nudge.value * d
            }
            .clickable(interactionSource = src, indication = null) {
                onClick()
                scope.launch {
                    pop.animateTo(0.72f, tween(80))
                    pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
                }
                scope.launch {
                    nudge.animateTo(dir * 12f, tween(90))
                    nudge.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(iconSize))
    }
}
