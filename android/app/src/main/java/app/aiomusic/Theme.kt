package app.aiomusic

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PaletteOption(val id: String, val name: String, val color: Color)

val Palettes = listOf(
    PaletteOption("dynamic", "Material You", Color.Unspecified),
    PaletteOption("red", "Red", Color(0xFFFA2D48)),
    PaletteOption("blue", "Blue", Color(0xFF0A84FF)),
    PaletteOption("green", "Green", Color(0xFF30D158)),
    PaletteOption("purple", "Purple", Color(0xFFBF5AF2)),
    PaletteOption("orange", "Orange", Color(0xFFFF9F0A)),
    PaletteOption("pink", "Pink", Color(0xFFFF6482)),
)

object ThemeState {
    var mode by mutableStateOf("system")
    var palette by mutableStateOf("red")
    private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences("museio_theme", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(c)
        mode = p.getString("mode", "system") ?: "system"
        palette = p.getString("palette", "red") ?: "red"
    }

    fun set(c: Context, m: String, p: String) {
        mode = m
        palette = p
        prefs(c).edit().putString("mode", m).putString("palette", p).apply()
    }
}

val acc: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

private fun custom(a: Color, dark: Boolean): ColorScheme =
    if (dark) {
        darkColorScheme(
            primary = a, onPrimary = Color.White, background = Color(0xFF040405), surface = Color(0xFF0B0B0D),
            onBackground = Color.White, onSurface = Color.White,
            surfaceVariant = Color(0xFF151517), onSurfaceVariant = Color.White,
        )
    } else {
        lightColorScheme(
            primary = a, onPrimary = Color.White, background = Color.White, surface = Color.White,
            onBackground = Color.Black, onSurface = Color.Black,
            surfaceVariant = Color(0xFFF2F2F7), onSurfaceVariant = Color.Black,
        )
    }

private fun plainText(s: ColorScheme, dark: Boolean): ColorScheme {
    val t = if (dark) Color.White else Color.Black
    return s.copy(
        onBackground = t, onSurface = t, onSurfaceVariant = t,
        onPrimaryContainer = t, onSecondaryContainer = t, onTertiaryContainer = t,
    )
}

private fun deepen(s: ColorScheme, dark: Boolean): ColorScheme =
    if (!dark) {
        s
    } else {
        s.copy(
            background = Color(0xFF040405),
            surface = Color(0xFF0B0B0D),
            surfaceVariant = Color(0xFF151517),
            surfaceContainerLowest = Color(0xFF030304),
            surfaceContainerLow = Color(0xFF09090B),
            surfaceContainer = Color(0xFF0E0E10),
            surfaceContainerHigh = Color(0xFF141416),
            surfaceContainerHighest = Color(0xFF1A1A1D),
        )
    }

fun schemeFor(ctx: Context, dark: Boolean, palette: String): ColorScheme {
    if (palette == "dynamic" && Build.VERSION.SDK_INT >= 31) {
        return deepen(plainText(if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx), dark), dark)
    }
    val a = Palettes.firstOrNull { it.id == palette && it.color != Color.Unspecified }?.color ?: Accent
    return deepen(plainText(custom(a, dark), dark), dark)
}

fun swatchBrush(ctx: Context, o: PaletteOption): Brush {
    if (o.id == "dynamic") {
        if (Build.VERSION.SDK_INT >= 31) {
            val d = dynamicDarkColorScheme(ctx)
            return Brush.linearGradient(listOf(d.primary, d.tertiary))
        }
        return SolidColor(Accent)
    }
    return SolidColor(o.color)
}

private val GlassShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

private fun washFor(tint: Color, dark: Boolean): Brush = Brush.verticalGradient(
    listOf(
        tint.copy(alpha = if (dark) 0.12f else 0.22f),
        Color.Transparent,
        tint.copy(alpha = if (dark) 0.05f else 0.10f),
    ),
)

@Composable
fun isAppDark(): Boolean = when (ThemeState.mode) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun AppBackdrop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = isAppDark()
    val raw = schemeFor(ctx, dark, ThemeState.palette)
    Box(modifier.background(raw.background).background(washFor(raw.primary, dark))) { content() }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    remember(ctx) { ThemeState.load(ctx) }
    val dark = isAppDark()
    val raw = schemeFor(ctx, dark, ThemeState.palette)
    val scheme = raw.copy(
        background = Color.Transparent,
        surface = raw.surface.copy(alpha = 0.58f),
        surfaceVariant = raw.surfaceVariant.copy(alpha = 0.55f),
    )
    val wash = washFor(raw.primary, dark)
    MaterialTheme(colorScheme = scheme, shapes = GlassShapes) {
        Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = scheme.onBackground) {
            Box(Modifier.fillMaxSize().background(raw.background).background(wash)) { content() }
        }
    }
}

data class ArtColors(val base: Color, val accent: Color)

@Composable
fun rememberArtColors(url: String): State<ArtColors?> {
    val ctx = LocalContext.current
    return produceState<ArtColors?>(initialValue = null, url) {
        if (url.isEmpty()) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            try {
                val req = ImageRequest.Builder(ctx).data(url).allowHardware(false).size(160).build()
                val res = ctx.imageLoader.execute(req)
                val bmp = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                if (bmp == null) {
                    null
                } else {
                    val pal = Palette.from(bmp).maximumColorCount(16).generate()
                    val dom = pal.getDominantColor(0xFF2C2C2E.toInt())
                    val dark = pal.getDarkMutedColor(pal.getDarkVibrantColor(dom))
                    val vib = pal.getLightVibrantColor(pal.getVibrantColor(dom))
                    ArtColors(
                        Color(ColorUtils.blendARGB(dark, android.graphics.Color.BLACK, 0.25f)),
                        Color(ColorUtils.blendARGB(vib, android.graphics.Color.WHITE, 0.3f)),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }
}
