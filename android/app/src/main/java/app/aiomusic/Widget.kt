package app.aiomusic

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class RecentAlbum(val id: String, val title: String, val artist: String)

object ArtLoader {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    val DEFAULT_TINT: Int = 0xB0202030.toInt()

    suspend fun load(url: String, size: Int): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val bytes: ByteArray? = when {
                url.startsWith("http") -> client.newCall(Request.Builder().url(url).build()).execute().use {
                    if (it.isSuccessful) it.body?.bytes() else null
                }
                url.startsWith("file:") -> File(Uri.parse(url).path ?: "").takeIf { it.exists() }?.readBytes()
                else -> null
            }
            if (bytes == null) {
                null
            } else {
                val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (b == null) null else Bitmap.createScaledBitmap(b, size, size, true)
            }
        } catch (e: Exception) {
            null
        }
    }

    fun tint(b: Bitmap): Int {
        val px = Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0)
        return ColorUtils.setAlphaComponent(ColorUtils.blendARGB(px, Color.BLACK, 0.5f), 0xB0)
    }

    fun rounded(b: Bitmap, r: Float): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawRoundRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), r, r, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(b, 0f, 0f, p)
        return out
    }
}

object WidgetData {
    private fun p(ctx: Context) = ctx.getSharedPreferences("museio_widget", Context.MODE_PRIVATE)

    fun title(ctx: Context): String = p(ctx).getString("title", "") ?: ""
    fun artist(ctx: Context): String = p(ctx).getString("artist", "") ?: ""
    fun playing(ctx: Context): Boolean = p(ctx).getBoolean("playing", false)
    fun color(ctx: Context): Int = p(ctx).getInt("color", ArtLoader.DEFAULT_TINT)

    fun saveNow(ctx: Context, title: String, artist: String, playing: Boolean, color: Int) {
        p(ctx).edit().putString("title", title).putString("artist", artist)
            .putBoolean("playing", playing).putInt("color", color).apply()
    }

    fun artFile(ctx: Context) = File(ctx.cacheDir, "widget_art.png")

    fun recentFile(ctx: Context, id: String): File {
        val d = File(ctx.cacheDir, "recents")
        d.mkdirs()
        return File(d, "$id.png")
    }

    fun recents(ctx: Context): List<RecentAlbum> {
        return try {
            val arr = JSONArray(p(ctx).getString("recents", "[]") ?: "[]")
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                RecentAlbum(o.getString("id"), o.optString("title"), o.optString("artist"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun record(ctx: Context, info: AlbumLite) {
        val bmp = ArtLoader.load(info.cover, 96)
        withContext(Dispatchers.IO) {
            if (bmp != null) {
                recentFile(ctx, info.id).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val old = recents(ctx)
            val list = (listOf(RecentAlbum(info.id, info.title, info.artist)) + old.filter { it.id != info.id }).take(4)
            old.filter { o -> list.none { it.id == o.id } }.forEach { recentFile(ctx, it.id).delete() }
            val arr = JSONArray()
            list.forEach {
                arr.put(JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist))
            }
            p(ctx).edit().putString("recents", arr.toString()).apply()
        }
        MuseioWidget.render(ctx)
    }
}

class MuseioWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        render(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val a = intent.action ?: return
        if (a == ACTION_PLAY_PAUSE || a == ACTION_NEXT || a == ACTION_PREV) control(context, a, goAsync())
    }

    private fun control(ctx: Context, action: String, pending: PendingResult) {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token).buildAsync()
        f.addListener({
            try {
                val c = f.get()
                when (action) {
                    ACTION_PLAY_PAUSE -> if (c.isPlaying) c.pause() else c.play()
                    ACTION_NEXT -> c.seekToNextMediaItem()
                    ACTION_PREV -> c.seekToPreviousMediaItem()
                }
            } catch (e: Exception) {
                Logs.w("widget", "Control failed: ${e.message}")
            }
            Handler(Looper.getMainLooper()).postDelayed({
                MediaController.releaseFuture(f)
                pending.finish()
            }, 1500)
        }, ContextCompat.getMainExecutor(ctx))
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "app.museio.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "app.museio.widget.NEXT"
        const val ACTION_PREV = "app.museio.widget.PREV"

        fun render(ctx: Context) {
            val app = ctx.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    draw(app)
                } catch (e: Exception) {
                    Logs.w("widget", "Draw failed: ${e.message}")
                }
            }
        }

        private fun layoutFor(o: Bundle): Int {
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            return when {
                h < 90 -> R.layout.widget_compact
                w < 180 -> R.layout.widget_square
                else -> R.layout.widget_full
            }
        }

        private fun bc(ctx: Context, action: String, code: Int): PendingIntent {
            val i = Intent(ctx, MuseioWidget::class.java).setAction(action)
            return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun open(ctx: Context, albumId: String?, code: Int): PendingIntent {
            val i = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (albumId != null) i.putExtra("album_id", albumId)
            return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun draw(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, MuseioWidget::class.java))
            if (ids.isEmpty()) return
            val title = WidgetData.title(ctx)
            val artist = WidgetData.artist(ctx)
            val playing = WidgetData.playing(ctx)
            val color = WidgetData.color(ctx)
            val artFile = WidgetData.artFile(ctx)
            val art = if (artFile.exists()) BitmapFactory.decodeFile(artFile.path)?.let { ArtLoader.rounded(it, 16f) } else null
            val recents = WidgetData.recents(ctx).map { r ->
                val f = WidgetData.recentFile(ctx, r.id)
                val b = if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { ArtLoader.rounded(it, 10f) } else null
                Pair(r, b)
            }
            for (id in ids) {
                val layout = layoutFor(mgr.getAppWidgetOptions(id))
                val rv = RemoteViews(ctx.packageName, layout)
                rv.setInt(R.id.wbg, "setColorFilter", color)
                rv.setTextViewText(R.id.wtitle, title.ifEmpty { "Museio" })
                rv.setTextViewText(R.id.wartist, if (title.isEmpty()) "Nothing playing" else artist)
                if (art != null) rv.setImageViewBitmap(R.id.wart, art) else rv.setImageViewResource(R.id.wart, R.mipmap.ic_launcher)
                rv.setImageViewResource(R.id.wplay, if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
                rv.setOnClickPendingIntent(R.id.wplay, bc(ctx, ACTION_PLAY_PAUSE, 1))
                rv.setOnClickPendingIntent(R.id.wnext, bc(ctx, ACTION_NEXT, 2))
                rv.setOnClickPendingIntent(R.id.wprev, bc(ctx, ACTION_PREV, 3))
                rv.setOnClickPendingIntent(R.id.wroot, open(ctx, null, 4))
                if (layout == R.layout.widget_full) {
                    val slots = listOf(R.id.wr0, R.id.wr1, R.id.wr2, R.id.wr3)
                    for (i in slots.indices) {
                        val item = recents.getOrNull(i)
                        if (item == null) {
                            rv.setViewVisibility(slots[i], View.INVISIBLE)
                        } else {
                            rv.setViewVisibility(slots[i], View.VISIBLE)
                            if (item.second != null) rv.setImageViewBitmap(slots[i], item.second) else rv.setImageViewResource(slots[i], R.mipmap.ic_launcher)
                            rv.setOnClickPendingIntent(slots[i], open(ctx, item.first.id, 10 + i))
                        }
                    }
                }
                mgr.updateAppWidget(id, rv)
            }
        }
    }
}
