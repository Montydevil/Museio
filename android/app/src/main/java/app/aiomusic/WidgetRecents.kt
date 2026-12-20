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

object WidgetRecents {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var controller: MediaController? = null
    private var connecting = false
    private var pendingPlay: String? = null
    private var lastKey = ""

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
        if (n < 2) return
        val ids = (0 until n).map { c.getMediaItemAt(it).mediaId }
        if (ids.any { it.startsWith("pod:") }) return
        val key = ids.joinToString(",")
        if (key == lastKey) return
        lastKey = key
        val cover = c.getMediaItemAt(0).mediaMetadata.artworkUri?.toString().orEmpty()
        scope.launch {
            try {
                val m = match(app, ids.toSet())
                if (m != null) {
                    Logs.v("widget", "Recording a recent playlist for the widget")
                    WidgetData.record(app, AlbumLite("pl_" + m.first, m.second, "Playlist", "", cover))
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
        val files = dir.listFiles() ?: return null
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
        var bestDiff = Int.MAX_VALUE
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
            if (pl.isEmpty() || !pl.containsAll(queue) || queue.size * 10 < pl.size * 9) continue
            val diff = pl.size - queue.size
            if (diff < bestDiff) {
                bestDiff = diff
                bestId = id
            }
        }
        val id = bestId ?: return null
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
