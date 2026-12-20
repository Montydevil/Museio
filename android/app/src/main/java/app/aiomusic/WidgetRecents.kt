package app.aiomusic

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

data class OpenPlaylist(val id: String, val name: String, val cover: String, val trackIds: Set<String>)

object WidgetRecents {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var controller: MediaController? = null
    private var connecting = false
    private var pendingPlay: String? = null
    private var lastKey = ""

    @Volatile
    var openPlaylist: (() -> OpenPlaylist?)? = null

    fun attach(ctx: Context) {
        if (controller != null || connecting) return
        connecting = true
        val app = ctx.applicationContext
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            connecting = false
            try {
                val c = future.get()
                controller = c
                c.addListener(object : Player.Listener {
                    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) inspect(app, c)
                    }
                })
                Logs.v("widget", "Widget recents connected to the player")
                val p = pendingPlay
                if (p != null) {
                    pendingPlay = null
                    playPlaylist(app, p)
                }
            } catch (e: Exception) {
                Logs.w("widget", "Widget recents could not connect to the player: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun inspect(app: Context, c: MediaController) {
        val n = c.mediaItemCount
        if (n < 1) return
        val items = (0 until n).map { c.getMediaItemAt(it) }
        val ids = items.map { it.mediaId }
        if (ids.any { it.startsWith("pod:") }) return
        val trackCover = items[0].mediaMetadata.artworkUri?.toString().orEmpty()

        val open = try {
            openPlaylist?.invoke()
        } catch (e: Exception) {
            null
        }
        if (open != null && ids.any { it in open.trackIds }) {
            Logs.v("widget", "Playing from the open playlist ($n queued), adding it to the widget")
            scope.launch {
                try {
                    val bmp = if (open.cover.isNotEmpty()) ArtLoader.load(open.cover, 192) else null
                    val cover = if (bmp != null) open.cover else trackCover
                    WidgetData.record(app, AlbumLite("pl_" + open.id, open.name, "Playlist", "", cover))
                } catch (e: Exception) {
                    Logs.w("widget", "Could not record a recent playlist: ${e.message}")
                }
            }
            return
        }

        if (n < 2) {
            Logs.v("widget", "Single track queued and no playlist is open, nothing to record")
            return
        }
        val key = ids.joinToString(",")
        if (key == lastKey) return
        lastKey = key
        val albums = items.map { it.mediaMetadata.albumTitle?.toString().orEmpty() }.toSet()
        if (albums.size == 1) {
            Logs.v("widget", "Queue of $n tracks is one album, not a playlist")
            return
        }
        scope.launch {
            try {
                val m = match(app, ids.toSet())
                if (m != null) {
                    Logs.v("widget", "Queue of $n tracks matched a saved playlist, adding it to the widget")
                    WidgetData.record(app, AlbumLite("pl_" + m.first, m.second, "Playlist", "", trackCover))
                }
            } catch (e: Exception) {
                Logs.w("widget", "Could not record a recent playlist: ${e.message}")
            }
        }
    }

    private fun match(app: Context, queue: Set<String>): Pair<String, String>? {
        val st = Store(app)
        val dir = File(app.cacheDir, "browse")
        val prefix = "${st.server.hashCode()}_${st.userId}_"
        val files = dir.listFiles()
        if (files == null) {
            Logs.v("widget", "No saved playlists found on this phone (no browse folder)")
            return null
        }
        val names = HashMap<String, String>()
        try {
            val f = File(dir, prefix + "playlists.json")
            if (f.exists()) {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    names[o.getString("id")] = o.optString("name")
                }
            }
        } catch (_: Exception) {
        }
        var bestId: String? = null
        var bestScore = -1
        var seen = 0
        var bestOverlap = 0
        var bestSize = 0
        for (f in files) {
            val nm = f.name
            if (!nm.startsWith(prefix + "pl_") || !nm.endsWith(".json")) continue
            val id = nm.removePrefix(prefix + "pl_").removeSuffix(".json")
            val pl = try {
                val a = JSONArray(f.readText())
                (0 until a.length()).map { a.getJSONObject(it).getString("id") }.toSet()
            } catch (_: Exception) {
                continue
            }
            seen++
            if (pl.isEmpty()) continue
            val overlap = queue.count { it in pl }
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                bestSize = pl.size
            }
            if (overlap * 10 < queue.size * 9) continue
            if (queue.size * 2 < pl.size) continue
            val score = overlap * 1000 - kotlin.math.abs(pl.size - queue.size)
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        val id = bestId
        if (id == null) {
            Logs.v("widget", "No playlist matched: $seen saved playlists, best overlap $bestOverlap of ${queue.size} queued (that playlist has $bestSize)")
            return null
        }
        return Pair(id, names[id].orEmpty().ifBlank { "Playlist" })
    }

    fun playPlaylist(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val c = controller
        if (c == null) {
            pendingPlay = id
            attach(app)
            return
        }
        scope.launch {
            try {
                val st = Store(app)
                val j = Jelly(Login(st.server, st.userId, st.token, st.userName), st.deviceId, File(app.cacheDir, "browse"))
                val dl = Downloads(app)
                val tracks = if (!st.offline) {
                    j.playlistTracks(id)
                } else {
                    j.cachedPlaylist(id).orEmpty().filter { dl.isDownloaded(it.id) }
                }
                if (tracks.isEmpty()) {
                    Logs.w("widget", "The playlist from the widget has no playable tracks")
                    return@launch
                }
                val items = tracks.map { t ->
                    val file = dl.fileFor(t.id)
                    val uri = if (file != null && file.exists()) Uri.fromFile(file).toString() else j.streamUrl(t.id, st.opus, st.kbps)
                    val md = MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album)
                    if (t.cover.isNotEmpty()) md.setArtworkUri(Uri.parse(t.cover))
                    MediaItem.Builder().setMediaId(t.id).setUri(uri).setMediaMetadata(md.build()).build()
                }
                Logs.i("widget", "Playing a playlist from the widget: ${items.size} tracks")
                withContext(Dispatchers.Main) {
                    c.shuffleModeEnabled = false
                    c.setMediaItems(items, 0, 0L)
                    c.prepare()
                    c.play()
                }
            } catch (e: Exception) {
                Logs.w("widget", "Could not play the playlist from the widget: ${e.message}")
            }
        }
    }
}
