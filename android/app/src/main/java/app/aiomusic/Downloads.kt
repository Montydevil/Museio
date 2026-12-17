package app.aiomusic

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class DlAlbum(val info: AlbumLite, val tracks: List<TrackInfo>)

enum class DlFormat { FLAC, OPUS }

class Downloads(ctx: Context) {
    private val dir = File(ctx.filesDir, "downloads").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val lock = Mutex()
    private val client = OkHttpClient.Builder()
        .addInterceptor(Net.auth)
        .addNetworkInterceptor(Net.guard)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    var albums by mutableStateOf<List<DlAlbum>>(emptyList())
    val files = mutableStateMapOf<String, String>()
    val progress = mutableStateMapOf<String, Float>()

    var batchTotal by mutableStateOf(0)
    var batchDone by mutableStateOf(0)
    val busy: Boolean get() = batchTotal > 0

    init {
        load()
    }

    private fun load() {
        try {
            if (!indexFile.exists()) return
            val arr = JSONArray(indexFile.readText())
            val list = ArrayList<DlAlbum>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ts = o.getJSONArray("tracks")
                val tracks = ArrayList<TrackInfo>()
                for (k in 0 until ts.length()) {
                    val t = ts.getJSONObject(k)
                    val file = t.getString("file")
                    if (!File(dir, file).exists()) continue
                    tracks.add(
                        TrackInfo(
                            t.getString("id"), t.getInt("number"), t.getInt("disc"),
                            t.getString("title"), t.getString("artist"),
                            if (t.has("len")) t.getLong("len") else null,
                        ),
                    )
                    files[t.getString("id")] = file
                }
                if (tracks.isNotEmpty()) {
                    val info = AlbumLite(o.getString("id"), o.getString("title"), o.getString("artist"), o.getString("year"), Net.strip(o.getString("cover")))
                    list.add(DlAlbum(info, tracks))
                }
            }
            albums = list
            if (list.isNotEmpty()) save()
            Logs.i("downloads", "Loaded ${list.size} downloaded album(s), ${files.size} track(s)")
        } catch (e: Exception) {
            Logs.e("downloads", "Could not read download index: ${e.message}")
        }
    }

    private fun save() {
        try {
            val arr = JSONArray()
            for (a in albums) {
                val ts = JSONArray()
                for (t in a.tracks) {
                    val o = JSONObject()
                        .put("id", t.id).put("number", t.number).put("disc", t.disc)
                        .put("title", t.title).put("artist", t.artist)
                        .put("file", files[t.id] ?: "")
                    if (t.lengthMs != null) o.put("len", t.lengthMs)
                    ts.put(o)
                }
                arr.put(
                    JSONObject()
                        .put("id", a.info.id).put("title", a.info.title).put("artist", a.info.artist)
                        .put("year", a.info.year).put("cover", Net.strip(a.info.cover)).put("tracks", ts),
                )
            }
            indexFile.writeText(arr.toString())
        } catch (e: Exception) {
            Logs.e("downloads", "Could not save download index: ${e.message}")
        }
    }

    fun fileFor(id: String): File? = files[id]?.let { File(dir, it) }

    fun asFull(id: String): AlbumFull? = albums.firstOrNull { it.info.id == id }?.let { AlbumFull(it.info, it.tracks) }

    fun sizeBytes(): Long = files.values.sumOf { File(dir, it).length() }

    fun isDownloaded(id: String): Boolean = files.containsKey(id)

    private fun extOf(disposition: String?, type: String?): String {
        val name = disposition?.let { Regex("filename[*]?=(?:UTF-8'')?\"?([^\";]+)").find(it)?.groupValues?.get(1) }
        val fromName = name?.substringAfterLast('.', "")?.filter { it.isLetterOrDigit() }?.lowercase().orEmpty()
        if (fromName.isNotEmpty() && fromName.length <= 5) return fromName
        val t = type?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return when (t) {
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/wav", "audio/x-wav" -> "wav"
            else -> "audio"
        }
    }

    private suspend fun saveCover(info: AlbumLite): String = withContext(Dispatchers.IO) {
        if (!info.cover.startsWith("http")) return@withContext info.cover
        val f = File(dir, "cover_${info.id}.jpg")
        try {
            if (!f.exists()) {
                client.newCall(Request.Builder().url(info.cover).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val body = r.body ?: throw IOException("Empty response")
                    f.outputStream().use { out -> body.byteStream().copyTo(out) }
                }
            }
            Uri.fromFile(f).toString()
        } catch (e: Exception) {
            f.delete()
            Logs.w("downloads", "Cover for ${info.title} not saved: ${e.message}")
            Net.strip(info.cover)
        }
    }

    private suspend fun fetch(url: String, t: TrackInfo): String = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val part = File(dir, "${t.id}.part")
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
                val ext = extOf(r.header("Content-Disposition"), r.header("Content-Type"))
                val body = r.body ?: throw IOException("Empty response")
                val total = body.contentLength()
                var done = 0L
                var last = 0L
                body.byteStream().use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            ensureActive()
                            val now = System.currentTimeMillis()
                            if (total > 0 && now - last > 250) {
                                last = now
                                progress[t.id] = done.toFloat() / total
                            }
                        }
                    }
                }
                val name = "${t.id}.$ext"
                val dest = File(dir, name)
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) throw IOException("Could not save file")
                Logs.v("downloads", "Saved ${t.title} as $name, $done bytes in ${System.currentTimeMillis() - t0} ms")
                name
            }
        } catch (e: Throwable) {
            part.delete()
            throw e
        }
    }

    private suspend fun commit(info: AlbumLite, cover: String, t: TrackInfo, file: String) {
        withContext(Dispatchers.IO) {
            lock.withLock {
                val cur = albums.firstOrNull { it.info.id == info.id }
                val tracks = ((cur?.tracks ?: emptyList()).filter { it.id != t.id } + t)
                    .sortedWith(compareBy({ it.disc }, { it.number }))
                val da = DlAlbum(info.copy(cover = cover), tracks)
                files[t.id] = file
                albums = (albums.filter { it.info.id != info.id } + da).sortedBy { it.info.title.lowercase() }
                save()
            }
        }
    }

    private fun urlFor(j: Jelly, id: String, format: DlFormat, kbps: Int): String =
        if (format == DlFormat.OPUS) j.streamUrl(id, true, kbps) else j.originalUrl(id)

    private fun pending(id: String): Boolean = !files.containsKey(id) && !progress.containsKey(id)

    private fun begin(count: Int) {
        if (busy) throw IOException("Another download is still running")
        batchDone = 0
        batchTotal = count
    }

    private fun end() {
        batchTotal = 0
        batchDone = 0
    }

    private suspend fun runGroup(j: Jelly, info: AlbumLite, list: List<TrackInfo>, format: DlFormat, kbps: Int): Int {
        val todo = list.filter { pending(it.id) }
        if (todo.isEmpty()) return 0
        todo.forEach { progress[it.id] = 0f }
        var failed = 0
        try {
            val cover = saveCover(info)
            for (t in todo) {
                try {
                    val name = fetch(urlFor(j, t.id, format, kbps), t)
                    commit(info, cover, t, name)
                    Logs.i("downloads", "Downloaded ${t.title} (${format.name})")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    Logs.e("downloads", "Failed ${t.title}: ${e.message}")
                } finally {
                    progress.remove(t.id)
                    batchDone++
                }
            }
        } finally {
            todo.forEach { progress.remove(it.id) }
        }
        return failed
    }

    suspend fun download(j: Jelly, a: AlbumFull, list: List<TrackInfo>, format: DlFormat = DlFormat.FLAC, kbps: Int = 128) {
        val count = list.count { pending(it.id) }
        if (count == 0) return
        begin(count)
        Logs.i("downloads", "Downloading $count track(s) from ${a.info.title} as ${format.name}")
        var failed = 0
        try {
            failed = runGroup(j, a.info, list, format, kbps)
        } finally {
            end()
        }
        if (failed > 0) throw IOException("$failed of $count downloads failed. See Logs.")
    }

    suspend fun downloadTracks(j: Jelly, tracks: List<TrackLite>, format: DlFormat, kbps: Int) {
        val fresh = tracks.distinctBy { it.id }.filter { pending(it.id) }
        if (fresh.isEmpty()) return
        begin(fresh.size)
        Logs.i("downloads", "Downloading ${fresh.size} track(s) as ${format.name}")
        var failed = 0
        try {
            for ((albumId, group) in fresh.groupBy { it.albumId }) {
                val first = group.first()
                val existing = albums.firstOrNull { it.info.id == albumId }
                val info = existing?.info ?: AlbumLite(albumId, first.album.ifBlank { "Unknown album" }, first.artist, "", first.cover)
                val base = existing?.tracks?.maxOfOrNull { it.number } ?: 0
                val infos = group.mapIndexed { i, t -> TrackInfo(t.id, base + i + 1, 1, t.title, t.artist, t.lengthMs) }
                failed += runGroup(j, info, infos, format, kbps)
            }
        } finally {
            end()
        }
        if (failed > 0) throw IOException("$failed of ${fresh.size} downloads failed. See Logs.")
    }

    suspend fun removeAlbum(id: String) {
        withContext(Dispatchers.IO) {
            lock.withLock {
                val a = albums.firstOrNull { it.info.id == id }
                if (a != null) {
                    a.tracks.forEach {
                        fileFor(it.id)?.delete()
                        files.remove(it.id)
                    }
                    File(dir, "cover_$id.jpg").delete()
                    albums = albums.filter { it.info.id != id }
                    save()
                    Logs.i("downloads", "Removed download: ${a.info.title}")
                }
            }
        }
    }
}
