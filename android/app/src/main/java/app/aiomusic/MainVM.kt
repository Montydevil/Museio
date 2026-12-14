package app.aiomusic

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject

class MainVM(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    var api: Api? = null

    var configured by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")

    var home by mutableStateOf<List<Pair<String, List<AlbumLite>>>>(emptyList())
    var loadingHome by mutableStateOf(false)
    var results by mutableStateOf<List<AlbumLite>>(emptyList())
    var searching by mutableStateOf(false)
    var recents by mutableStateOf<List<AlbumLite>>(emptyList())
    var album by mutableStateOf<AlbumFull?>(null)
    var status by mutableStateOf("")

    var nowTitle by mutableStateOf("")
    var nowArtist by mutableStateOf("")
    var nowArt by mutableStateOf("")
    var nowId by mutableStateOf("")
    var isPlaying by mutableStateOf(false)
    var position by mutableStateOf(0L)
    var duration by mutableStateOf(0L)
    var showNow by mutableStateOf(false)
    val hasNow: Boolean get() = nowTitle.isNotEmpty()

    private var controller: MediaController? = null
    private val sessions = mutableMapOf<String, AlbumSession>()
    private var playJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            this@MainVM.isPlaying = isPlaying
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            sync()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            sync()
        }
    }

    fun initPlayer() {
        if (controller != null) return
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            controller = future.get()
            controller?.addListener(listener)
            sync()
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun sync() {
        val c = controller ?: return
        val m = c.mediaMetadata
        nowTitle = m.title?.toString().orEmpty()
        nowArtist = m.artist?.toString().orEmpty()
        nowArt = m.artworkUri?.toString().orEmpty()
        nowId = c.currentMediaItem?.mediaId.orEmpty()
        isPlaying = c.isPlaying
    }

    fun tick() {
        val c = controller ?: return
        position = c.currentPosition
        val d = c.duration
        duration = if (d == C.TIME_UNSET) 0L else d
    }

    fun seek(ms: Long) { controller?.seekTo(ms) }
    fun toggle() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun next() { controller?.seekToNextMediaItem() }
    fun prev() { controller?.let { if (it.currentPosition > 3000) it.seekTo(0) else it.seekToPreviousMediaItem() } }

    fun connect(server: String, text: String) {
        viewModelScope.launch {
            busy = true
            error = ""
            try {
                val t = text.trim()
                val manifest: String = if (t.startsWith("http")) {
                    t
                } else {
                    if (server.isBlank()) throw IllegalArgumentException("Enter your server address")
                    val obj = JSONObject(t)
                    val direct = obj.optString("manifestUrl")
                    if (direct.isNotBlank() && direct != "null") direct else configureServer(server, obj.optJSONObject("config") ?: obj)
                }
                val b = manifest.substringBefore("/manifest.json").trimEnd('/')
                store.manifestBase = b
                store.server = server.trim()
                api = Api(b)
                configured = true
                showSettings = false
                recents = store.recents()
                loadHome()
            } catch (e: CancellationException) {
                throw e
            } catch (e: JSONException) {
                error = "That is not valid JSON. Paste the whole export from the addon page."
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                busy = false
            }
        }
    }

    fun disconnect() {
        playJob?.cancel()
        controller?.stop()
        controller?.clearMediaItems()
        store.clear()
        sessions.clear()
        api = null
        configured = false
        showSettings = false
        album = null
        home = emptyList()
        results = emptyList()
        recents = emptyList()
        nowTitle = ""
        showNow = false
    }

    fun loadHome() {
        val a = api ?: return
        viewModelScope.launch {
            loadingHome = true
            val out = mutableListOf<Pair<String, List<AlbumLite>>>()
            for ((id, title) in listOf("dz-charts" to "Top Albums", "dz-new" to "New Releases")) {
                try {
                    val l = a.catalog(id)
                    if (l.isNotEmpty()) out.add(title to l)
                } catch (e: Exception) {
                }
            }
            home = out
            loadingHome = false
        }
    }

    fun search(q: String) {
        val a = api ?: return
        if (q.isBlank()) return
        viewModelScope.launch {
            searching = true
            error = ""
            try {
                results = a.search(q.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                searching = false
            }
        }
    }

    fun openAlbum(id: String) {
        val a = api ?: return
        viewModelScope.launch {
            status = ""
            error = ""
            try {
                val full = a.album(id)
                sessions.getOrPut(id) { AlbumSession(full) }
                album = full
                val lite = AlbumLite(full.id, full.title, full.artist, full.year, full.cover)
                recents = (listOf(lite) + recents.filter { it.id != id }).take(20)
                store.saveRecents(recents)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            }
        }
    }

    fun play(n: Int) {
        val a = album ?: return
        val s = sessions[a.id] ?: return
        val client = api ?: return
        playJob?.cancel()
        playJob = viewModelScope.launch {
            try {
                status = "Finding a source..."
                if (!Resolver.ensureSource(client, s, n) { status = it }) {
                    status = "No source has an exact match for '${a.tracks[n].title}'"
                    return@launch
                }
                queueAndPlay(s, n, false)
                status = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Error: ${e.message}"
            }
        }
    }

    fun playAlbum(shuffle: Boolean) {
        val a = album ?: return
        val s = sessions[a.id] ?: return
        val client = api ?: return
        playJob?.cancel()
        playJob = viewModelScope.launch {
            try {
                status = "Finding a source..."
                var ok = -1
                for (n in 0 until minOf(a.tracks.size, 3)) {
                    if (Resolver.ensureSource(client, s, n) { status = it }) {
                        ok = n
                        break
                    }
                }
                if (ok < 0) {
                    status = "No source has exact matches for this album yet"
                    return@launch
                }
                queueAndPlay(s, ok, shuffle)
                status = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Error: ${e.message}"
            }
        }
    }

    private fun queueAndPlay(s: AlbumSession, n: Int, shuffle: Boolean) {
        val c = controller ?: throw IllegalStateException("Player is not ready yet, try again")
        val items = ArrayList<MediaItem>()
        var start = -1
        s.album.tracks.forEachIndexed { i, t ->
            val k = s.map.getOrElse(i) { -1 }
            if (k >= 0) {
                if (i == n) start = items.size
                val md = MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(s.album.artist)
                    .setAlbumTitle(s.album.title)
                    .setTrackNumber(t.number)
                if (s.album.cover.isNotBlank()) md.setArtworkUri(Uri.parse(s.album.cover))
                items.add(
                    MediaItem.Builder()
                        .setMediaId("${s.album.id}#$i")
                        .setUri(s.files[k].url)
                        .setMediaMetadata(md.build())
                        .build(),
                )
            }
        }
        if (items.isEmpty()) throw IllegalStateException("No playable files in that source")
        if (start < 0) start = 0
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(items, start, 0L)
        c.prepare()
        c.play()
    }

    init {
        val b = store.manifestBase
        if (b.isNotEmpty()) {
            api = Api(b)
            configured = true
            recents = store.recents()
            loadHome()
        }
    }
}
