package app.aiomusic

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

private val W_WIDE = DpSize(250.dp, 110.dp)
private val W_LARGE = DpSize(250.dp, 350.dp)

private val W_PLAY_SIZE = 36.dp
private val W_SKIP_SIZE = 28.dp
private val W_LOGO_SIZE = 18.dp
private val W_CARD_PADDING = 14.dp

private const val W_SQUARE_RATIO = 1.25f

private const val W_GLASS_ALPHA = 0.62f
private val W_IDLE_BG = 0x99505050.toInt()
private val W_IDLE_BG_LIGHT = 0xB3F0F0F5.toInt()
private val W_BACKDROP_DARK = 0xFF1A1A1A.toInt()
private val W_BACKDROP_LIGHT = 0xFFE6E6E6.toInt()

private val W_TILE = 48.dp
private const val W_ROW_TILES = 5

data class RecentTile(val id: String, val name: String, val bitmap: Bitmap?)

data class ResolvedArt(val bitmap: Bitmap?, val accent: Int?)

data class WidgetSnapshot(
    val title: String,
    val artist: String,
    val playing: Boolean,
    val art: ResolvedArt,
    val recents: List<RecentTile>,
    val queued: Boolean = false,
    val pod: Boolean = false,
) {
    val hasTrack: Boolean get() = title.isNotEmpty()
}

object MuseioWidgetStore {
    private val _state = MutableStateFlow<WidgetSnapshot?>(null)
    val state: StateFlow<WidgetSnapshot?> = _state

    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val snapshot = withContext(Dispatchers.IO) {
            val artFile = WidgetData.artFile(app)
            val bmp = if (artFile.exists()) BitmapFactory.decodeFile(artFile.path) else null
            val art = ResolvedArt(bmp, bmp?.let { accentOf(it) })
            val recents = WidgetData.recents(app).map { r ->
                val f: File = WidgetData.recentFile(app, r.id)
                RecentTile(r.id, r.title, if (f.exists()) BitmapFactory.decodeFile(f.path) else null)
            }
            val queued = app.getSharedPreferences("museio_widget", Context.MODE_PRIVATE).getBoolean("queued", false)
            val pod = app.getSharedPreferences("museio_widget", Context.MODE_PRIVATE).getBoolean("pod", false)
            WidgetSnapshot(
                WidgetData.title(app),
                WidgetData.artist(app),
                WidgetData.playing(app),
                art,
                recents,
                queued,
                pod,
            )
        }
        _state.value = snapshot
    }

    private fun accentOf(bmp: Bitmap): Int {
        val palette = Palette.from(bmp).generate()
        val color = palette.getMutedColor(palette.getDominantColor(0xFF6B6B6B.toInt()))
        return color or 0xFF000000.toInt()
    }

    fun onColor(background: Int): Int {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        return if (ColorUtils.calculateContrast(white, background) >= ColorUtils.calculateContrast(black, background)) {
            white
        } else {
            black
        }
    }
}

class MuseioGlanceWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        MuseioWidgetStore.refresh(context)
        provideContent {
            val snapshot by MuseioWidgetStore.state.collectAsState()
            val current = snapshot
            if (current != null) {
                WWidgetContent(context, current)
            }
        }
    }
}

private fun wOpenApp(context: Context): Action =
    actionStartActivity(
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
    )

private fun wOpenItem(context: Context, itemId: String): Action =
    actionStartActivity(
        Intent(context, MainActivity::class.java).apply {
            data = Uri.parse("museio://widget/album/$itemId")
            putExtra("album_id", itemId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
    )

private fun wControl(context: Context, action: String): Action =
    actionStartService(Intent(context, PlaybackService::class.java).setAction(action), false)

@Composable
private fun WGlassCard(
    bg: ColorProvider,
    padding: Dp = W_CARD_PADDING,
    radius: Dp = 28.dp,
    content: @Composable () -> Unit,
) {
    Box(modifier = GlanceModifier.fillMaxSize().background(bg).cornerRadius(radius)) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ImageProvider(R.drawable.widget_glass_overlay)),
        ) {}
        Box(modifier = GlanceModifier.fillMaxSize().padding(padding)) {
            content()
        }
    }
}

@Composable
private fun WWidgetContent(context: Context, s: WidgetSnapshot) {
    val size = LocalSize.current
    val art = s.art
    val recents = s.recents
    val wide = size.width >= W_WIDE.width
    val compact = wide && size.height < 135.dp
    val showGrid = wide && size.height >= W_LARGE.height && recents.isNotEmpty()
    val showRow = wide && !showGrid && size.height >= 200.dp && recents.isNotEmpty()
    val twoByTwo = !wide && size.height.value < size.width.value * W_SQUARE_RATIO
    val showVerticalRecents = !wide && !twoByTwo && size.height >= 220.dp && recents.isNotEmpty()
    val accent = art.accent
    val tinted = s.playing && accent != null
    val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val idleBg = if (night) W_IDLE_BG else W_IDLE_BG_LIGHT
    val shownBg = if (tinted) ColorUtils.setAlphaComponent(accent!!, (W_GLASS_ALPHA * 255).toInt()) else idleBg
    val effectiveBg = ColorUtils.compositeColors(shownBg, if (night) W_BACKDROP_DARK else W_BACKDROP_LIGHT)
    val bgInt = if (tinted) accent!! else idleBg
    val fgInt = MuseioWidgetStore.onColor(effectiveBg)
    val bg = if (tinted) ColorProvider(Color(bgInt).copy(alpha = W_GLASS_ALPHA)) else ColorProvider(Color(idleBg))
    val fg = ColorProvider(Color(fgInt))
    val title = if (s.hasTrack) s.title else "Museio"
    val artist = if (s.hasTrack) s.artist else "Nothing playing"

    if (compact) {
        WGlassCard(bg, padding = 8.dp, radius = 24.dp) {
            Box(modifier = GlanceModifier.fillMaxSize()) {
                WCompactPlayer(context, s, art, title, artist, fg, fgInt, bgInt)
                Box(
                    modifier = GlanceModifier.fillMaxSize().padding(top = W_CARD_PADDING - 8.dp, end = W_CARD_PADDING - 8.dp),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    WLogo(fgInt, W_LOGO_SIZE)
                }
            }
        }
    } else if (wide) {
        WGlassCard(bg) {
            if (showGrid || showRow) {
                Column(modifier = GlanceModifier.fillMaxSize()) {
                    WWidePlayer(
                        context, s, art, title, artist, fg, fgInt, bgInt,
                        GlanceModifier.fillMaxWidth().height(100.dp),
                        48.dp, 36.dp, 100.dp,
                    )
                    Spacer(modifier = GlanceModifier.height(14.dp))
                    WDivider()
                    Spacer(modifier = GlanceModifier.height(14.dp))
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    if (showGrid) {
                        WRecentsGrid(context, recents, fgInt, fg)
                    } else {
                        WRecentsRow(context, recents, fgInt, fg)
                    }
                    Spacer(modifier = GlanceModifier.defaultWeight())
                }
            } else {
                WWidePlayer(context, s, art, title, artist, fg, fgInt, bgInt, GlanceModifier.fillMaxSize(), 52.dp, 38.dp, 84.dp)
            }
        }
    } else {
        WGlassCard(bg) {
            Column(modifier = GlanceModifier.fillMaxSize()) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    WArtView(art, 80.dp, fgInt, GlanceModifier.clickable(wOpenApp(context)))
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    Column(horizontalAlignment = Alignment.End) {
                        WLogo(fgInt, W_LOGO_SIZE)
                        Spacer(modifier = GlanceModifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WPlayButton(context, s, fgInt, bgInt, W_PLAY_SIZE)
                            Spacer(modifier = GlanceModifier.width(4.dp))
                            WNextControl(context, s, fgInt, W_SKIP_SIZE)
                        }
                    }
                }
                if (showVerticalRecents) {
                    Spacer(modifier = GlanceModifier.height(10.dp))
                    Text(
                        text = title,
                        style = TextStyle(color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                    Text(
                        text = artist,
                        style = TextStyle(color = fg, fontSize = 13.sp),
                        maxLines = 1,
                    )
                    Spacer(modifier = GlanceModifier.height(10.dp))
                    WDivider()
                    Spacer(modifier = GlanceModifier.height(8.dp))
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    WRecentsVertical(context, recents, fgInt, fg)
                    Spacer(modifier = GlanceModifier.defaultWeight())
                } else {
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    Text(
                        text = title,
                        style = TextStyle(color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                    Text(
                        text = artist,
                        style = TextStyle(color = fg, fontSize = 13.sp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun WDivider() {
    Box(
        modifier = GlanceModifier
            .fillMaxWidth()
            .height(2.dp)
            .background(ImageProvider(R.drawable.widget_divider_groove)),
    ) {}
}

@Composable
private fun WCompactPlayer(
    context: Context,
    s: WidgetSnapshot,
    art: ResolvedArt,
    title: String,
    artist: String,
    fg: ColorProvider,
    fgInt: Int,
    bgInt: Int,
) {
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        WArtView(art, 44.dp, fgInt, GlanceModifier.clickable(wOpenApp(context)), 16.dp)
        Spacer(modifier = GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = title,
                style = TextStyle(color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            Text(
                text = artist,
                style = TextStyle(color = fg, fontSize = 13.sp),
                maxLines = 1,
            )
        }
        Spacer(modifier = GlanceModifier.width(6.dp))
        WPrevControl(context, s, fgInt, W_SKIP_SIZE)
        Spacer(modifier = GlanceModifier.width(4.dp))
        WPlayButton(context, s, fgInt, bgInt, W_PLAY_SIZE)
        Spacer(modifier = GlanceModifier.width(4.dp))
        WNextControl(context, s, fgInt, W_SKIP_SIZE)
        Spacer(modifier = GlanceModifier.width(30.dp))
    }
}

@Composable
private fun WWidePlayer(
    context: Context,
    s: WidgetSnapshot,
    art: ResolvedArt,
    title: String,
    artist: String,
    fg: ColorProvider,
    fgInt: Int,
    bgInt: Int,
    modifier: GlanceModifier,
    playSize: Dp,
    skipSize: Dp,
    artSize: Dp,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.Top) {
        WArtView(art, artSize, fgInt, GlanceModifier.clickable(wOpenApp(context)))
        Spacer(modifier = GlanceModifier.width(14.dp))
        Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = title,
                        style = TextStyle(color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                    Text(
                        text = artist,
                        style = TextStyle(color = fg, fontSize = 14.sp),
                        maxLines = 1,
                    )
                }
                WLogo(fgInt, W_LOGO_SIZE)
            }
            Spacer(modifier = GlanceModifier.defaultWeight())
            Row(verticalAlignment = Alignment.CenterVertically) {
                WPrevControl(context, s, fgInt, skipSize)
                Spacer(modifier = GlanceModifier.width(10.dp))
                WPlayButton(context, s, fgInt, bgInt, playSize)
                Spacer(modifier = GlanceModifier.width(10.dp))
                WNextControl(context, s, fgInt, skipSize)
            }
        }
    }
}

@Composable
private fun WRecentsVertical(context: Context, recents: List<RecentTile>, fgInt: Int, fg: ColorProvider) {
    val shown = recents.take(4).chunked(2)
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        shown.forEach { rowTiles ->
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                rowTiles.forEach { tile ->
                    Column(modifier = GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        WRecentTileView(context, tile, fgInt, fg)
                    }
                }
                repeat(2 - rowTiles.size) {
                    Column(modifier = GlanceModifier.defaultWeight()) {}
                }
            }
            Spacer(modifier = GlanceModifier.height(6.dp))
        }
    }
}

@Composable
private fun WRecentsRow(context: Context, recents: List<RecentTile>, fgInt: Int, fg: ColorProvider) {
    val shown = recents.take(W_ROW_TILES)
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        shown.forEach { tile ->
            Column(modifier = GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                WRecentTileView(context, tile, fgInt, fg)
            }
        }
        repeat(W_ROW_TILES - shown.size) {
            Column(modifier = GlanceModifier.defaultWeight()) {}
        }
    }
}

@Composable
private fun WRecentsGrid(context: Context, recents: List<RecentTile>, fgInt: Int, fg: ColorProvider) {
    val rows = recents.take(9).chunked(3)
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        rows.forEach { rowTiles ->
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                rowTiles.forEach { tile ->
                    Column(modifier = GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        WRecentTileView(context, tile, fgInt, fg)
                    }
                }
                repeat(3 - rowTiles.size) {
                    Column(modifier = GlanceModifier.defaultWeight()) {}
                }
            }
            Spacer(modifier = GlanceModifier.height(4.dp))
        }
    }
}

@Composable
private fun WRecentTileView(
    context: Context,
    tile: RecentTile,
    fgInt: Int,
    fg: ColorProvider,
) {
    Column(
        modifier = GlanceModifier.fillMaxWidth().clickable(wOpenItem(context, tile.id)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val bmp = tile.bitmap
        if (bmp != null) {
            Image(
                provider = ImageProvider(bmp),
                contentDescription = tile.name,
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier.size(W_TILE).cornerRadius(8.dp),
            )
        } else {
            Box(
                modifier = GlanceModifier
                    .size(W_TILE)
                    .background(ColorProvider(Color(fgInt).copy(alpha = 0.2f)))
                    .cornerRadius(8.dp),
            ) {}
        }
        Text(
            text = tile.name,
            style = TextStyle(color = fg, fontSize = 10.sp, textAlign = TextAlign.Center),
            maxLines = 1,
            modifier = GlanceModifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun WArtView(
    art: ResolvedArt,
    size: Dp,
    placeholderTint: Int,
    modifier: GlanceModifier,
    radius: Dp = 14.dp,
) {
    val bmp = art.bitmap
    if (bmp != null) {
        Image(
            provider = ImageProvider(bmp),
            contentDescription = "Album art",
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).cornerRadius(radius),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .background(ColorProvider(Color(placeholderTint).copy(alpha = 0.2f)))
                .cornerRadius(radius),
        ) {}
    }
}

@Composable
private fun WLogo(tint: Int, size: Dp) {
    Image(
        provider = ImageProvider(R.drawable.ic_widget_logo),
        contentDescription = "Museio",
        colorFilter = ColorFilter.tint(ColorProvider(Color(tint))),
        modifier = GlanceModifier.size(size),
    )
}

@Composable
private fun WControlIcon(resId: Int, tint: Int, action: Action, size: Dp) {
    Box(modifier = GlanceModifier.size(size).clickable(action), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(resId),
            contentDescription = null,
            colorFilter = ColorFilter.tint(ColorProvider(Color(tint))),
            modifier = GlanceModifier.size(size * 0.8f),
        )
    }
}

@Composable
private fun WPrevControl(context: Context, s: WidgetSnapshot, fgInt: Int, size: Dp) {
    if (s.pod) {
        WSeekButton("-10", fgInt, wControl(context, PlaybackService.ACTION_BACK10), size)
    } else {
        WControlIcon(R.drawable.ic_widget_previous, fgInt, wControl(context, PlaybackService.ACTION_PREV), size)
    }
}

@Composable
private fun WNextControl(context: Context, s: WidgetSnapshot, fgInt: Int, size: Dp) {
    if (s.pod) {
        WSeekButton("+10", fgInt, wControl(context, PlaybackService.ACTION_FWD10), size)
    } else {
        WControlIcon(R.drawable.ic_widget_next, fgInt, wControl(context, PlaybackService.ACTION_NEXT), size)
    }
}

@Composable
private fun WSeekButton(label: String, tint: Int, action: Action, size: Dp) {
    Box(modifier = GlanceModifier.size(size).clickable(action), contentAlignment = Alignment.Center) {
        Text(
            text = label,
            style = TextStyle(color = ColorProvider(Color(tint)), fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun WPlayButton(context: Context, s: WidgetSnapshot, fgInt: Int, bgInt: Int, size: Dp) {
    val action = if (s.queued) wControl(context, PlaybackService.ACTION_PLAY_PAUSE) else wOpenApp(context)
    val icon = if (s.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
    Box(
        modifier = GlanceModifier
            .size(size)
            .background(ColorProvider(Color(fgInt)))
            .cornerRadius(size / 2)
            .clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = if (s.playing) "Pause" else "Play",
            colorFilter = ColorFilter.tint(ColorProvider(Color(bgInt or 0xFF000000.toInt()))),
            modifier = GlanceModifier.size(size * 0.55f),
        )
    }
}
