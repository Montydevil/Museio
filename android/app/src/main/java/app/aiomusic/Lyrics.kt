package app.aiomusic

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class LyricLine(val startMs: Long, val text: String)

object Lyrics {
    private var dir: File? = null
    private val client = OkHttpClient.Builder()
        .addInterceptor(Net.auth)
        .addNetworkInterceptor(Net.guard)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "lyrics").apply { mkdirs() }
    }

    private fun file(id: String) = File(dir, "$id.json")

    fun urlFrom(originalUrl: String, id: String): String = originalUrl.replace("/Items/$id/Download", "/Audio/$id/Lyrics")

    fun parse(raw: String): List<LyricLine> {
        val arr = JSONObject(raw).optJSONArray("Lyrics") ?: return emptyList()
        val out = ArrayList<LyricLine>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val start = if (o.has("Start")) o.optLong("Start") / 10000 else -1L
            out.add(LyricLine(start, o.optString("Text")))
        }
        return out
    }

    fun cached(id: String): List<LyricLine>? {
        val f = file(id)
        if (!f.exists()) return null
        return try {
            parse(f.readText())
        } catch (e: Exception) {
            null
        }
    }

    fun delete(id: String) {
        file(id).delete()
    }

    private suspend fun raw(url: String): String? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.code == 404) {
                null
            } else if (!r.isSuccessful) {
                throw IOException("HTTP ${r.code}")
            } else {
                r.body?.string()
            }
        }
    }

    suspend fun fetch(url: String): List<LyricLine> {
        val r = raw(url) ?: return emptyList()
        return parse(r)
    }

    suspend fun save(id: String, url: String) {
        val r = raw(url) ?: return
        withContext(Dispatchers.IO) { file(id).writeText(r) }
    }
}
