package app.aiomusic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import androidx.core.graphics.ColorUtils
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
        .addInterceptor(Net.auth)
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
    private const val MAX_RECENTS = 9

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
        val bmp = ArtLoader.load(info.cover, 192)
        withContext(Dispatchers.IO) {
            if (bmp != null) {
                recentFile(ctx, info.id).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val old = recents(ctx)
            val list = (listOf(RecentAlbum(info.id, info.title, info.artist)) + old.filter { it.id != info.id }).take(MAX_RECENTS)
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

class MuseioWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MuseioGlanceWidget()

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun render(ctx: Context) {
            val app = ctx.applicationContext
            scope.launch {
                try {
                    MuseioWidgetStore.refresh(app)
                    MuseioGlanceWidget().updateAll(app)
                } catch (e: Exception) {
                    Logs.w("widget", "Draw failed: ${e.message}")
                }
            }
        }
    }
}
