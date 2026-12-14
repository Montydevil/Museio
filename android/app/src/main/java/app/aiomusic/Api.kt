package app.aiomusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AlbumLite(val id: String, val title: String, val artist: String, val year: String, val cover: String)
data class TrackInfo(val number: Int, val title: String, val lengthMs: Long?)
data class AlbumFull(val id: String, val title: String, val artist: String, val year: String, val cover: String, val tracks: List<TrackInfo>)
data class StreamOpt(val description: String, val resolveUrl: String)
data class RemoteFile(val name: String, val trackNumber: Int?, val url: String)
data class JobView(val finished: Boolean, val status: String, val progress: Double, val jobUrl: String, val files: List<RemoteFile>)

private val http = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(90, TimeUnit.SECONDS)
    .build()

private suspend fun send(req: Request): JSONObject = withContext(Dispatchers.IO) {
    http.newCall(req).execute().use { r ->
        val t = r.body?.string().orEmpty()
        if (!r.isSuccessful) {
            val msg = runCatching { JSONObject(t).optString("message") }.getOrNull()
            throw IOException(if (!msg.isNullOrBlank()) msg else "HTTP ${r.code}")
        }
        JSONObject(t)
    }
}

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

suspend fun configureServer(server: String, cfg: JSONObject): String {
    var s = server.trim().trimEnd('/')
    if (!s.startsWith("http")) s = "http://$s"
    val body = cfg.toString().toRequestBody("application/json".toMediaType())
    return send(Request.Builder().url("$s/api/configure").post(body).build()).getString("manifestUrl")
}

class Api(val base: String) {
    private fun get(url: String) = Request.Builder().url(url).build()

    private fun lite(o: JSONObject) = AlbumLite(
        o.optString("id"), o.optString("name"), o.optString("artist"), o.optString("year"), o.optString("poster"),
    )

    private fun metas(o: JSONObject): List<AlbumLite> {
        val a = o.optJSONArray("metas") ?: return emptyList()
        return (0 until a.length()).map { lite(a.getJSONObject(it)) }
    }

    suspend fun search(q: String): List<AlbumLite> = metas(send(get("$base/catalog/album/search?search=${enc(q)}")))

    suspend fun catalog(id: String): List<AlbumLite> = metas(send(get("$base/catalog/album/${enc(id)}.json")))

    suspend fun album(id: String): AlbumFull {
        val m = send(get("$base/meta/album/${enc(id)}")).getJSONObject("meta")
        val ta = m.optJSONArray("tracks")
        val tracks = (0 until (ta?.length() ?: 0)).map {
            val t = ta!!.getJSONObject(it)
            TrackInfo(t.optInt("number", it + 1), t.optString("title"), if (t.isNull("lengthMs")) null else t.optLong("lengthMs"))
        }
        return AlbumFull(id, m.optString("name"), m.optString("artist"), m.optString("year"), m.optString("poster"), tracks)
    }

    suspend fun streams(id: String): List<StreamOpt> {
        val a = send(get("$base/stream/album/${enc(id)}")).optJSONArray("streams") ?: return emptyList()
        return (0 until a.length()).map {
            val s = a.getJSONObject(it)
            StreamOpt(s.optString("description"), s.optString("resolveUrl"))
        }
    }

    suspend fun job(url: String): JobView {
        val o = send(get(url))
        val ta = o.optJSONArray("tracks")
        val files = (0 until (ta?.length() ?: 0)).map {
            val t = ta!!.getJSONObject(it)
            RemoteFile(t.optString("name"), if (t.isNull("trackNumber")) null else t.optInt("trackNumber"), t.optString("url"))
        }
        return JobView(o.optBoolean("finished"), o.optString("status"), o.optDouble("progress", 0.0), o.optString("jobUrl"), files)
    }
}
