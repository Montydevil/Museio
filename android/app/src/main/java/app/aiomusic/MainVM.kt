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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

class MainVM(app: Application) : AndroidViewModel(app) {
    val store = Store(app)

    init {
        Logs.init(File(app.filesDir, "logs"), store.verbose)
        Lyrics.init(app)
        Updater.cleanup(app)
    }

    val dl = Downloads(app)
    private var jelly: Jelly? = null
    private var pendingAlbumId: String? = null

    val appVersion: String = Updater.installed(app)
    var update by mutableStateOf<UpdateInfo?>(null)
    var updateDismissed by mutableStateOf(false)
    var updateMsg by mutableStateOf("")
    var updating by mutableStateOf(false)
    var updateProgress by mutableStateOf(0f)
    private var lastCheck = 0L

    var signedIn by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var showLogs by mutableStateOf(false)
    var showDownloads by mutableStateOf(false)
    var offline by mutableStateOf(store.offline)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var userName by mutableStateOf(store.userName)
    var opus by mutableStateOf(store.opus)
    var kbps by mutableStateOf(store.kbps)

    var recent by mutableStateOf<List<AlbumLite>>(emptyList())
    var discover by mutableStateOf<List<AlbumLite>>(emptyList())
    var loadingHome by mutableStateOf(false)
    var results by mutableStateOf<List<AlbumLite>>(emptyList())
    var searching by mutableStateOf(false)
    var library by mutableStateOf<List<AlbumLite>>(emptyList())
    var libraryDone by mutableStateOf(false)
    var loadingLibrary by mutableStateOf(false)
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

    var lyrics by mutableStateOf<List<LyricLine>>(emptyList())
    var lyricsLoading by mutableStateOf(false)
    private var lyricsId = ""

    private var controller: MediaController? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            this@MainVM.isPlaying = isPlaying
            Logs.v("player", if (isPlaying) "Playing" else "Paused or stopped")
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            sync()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            sync()
            Logs.v("player", "Track changed (reason $reason): $nowTitle")
        }

        override fun onPlayerError(error: PlaybackException) {
            Logs.e("player", "Playback error ${error.errorCodeName}: ${error.message}")
            status = "Playback error: ${error.errorCodeName}"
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
            Logs.i("player", "Player connected")
            sync()
            tryPending()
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

    fun playFromWidget(id: String) {
        pendingAlbumId = id
        tryPending()
    }

    private fun tryPending() {
        val id = pendingAlbumId ?: return
        val j = jelly ?: return
        if (controller == null) return
        pendingAlbumId = null
        val r = WidgetData.recents(getApplication<Application>()).firstOrNull { it.id == id } ?: return
        val cover = j.originalUrl(id).replace("/Download?", "/Images/Primary?maxHeight=640&quality=90&")
        val lite = AlbumLite(r.id, r.title, r.artist, "", cover)
        Logs.i("widget", "Playing ${r.title} from the widget")
        viewModelScope.launch {
            try {
                val full = if (offline) dl.asFull(id) else j.tracks(lite)
                if (full == null) {
                    status = "This album is not downloaded"
                    return@launch
                }
                album = full
                queue(full, 0, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val local = dl.asFull(id)
                if (local != null) {
                    album = local
                    queue(local, 0, false)
                } else {
                    fail(e)
                }
            }
        }
    }

    fun checkUpdate(manual: Boolean) {
        if (offline) {
            if (manual) updateMsg = "Turn off offline mode to check for updates"
            return
        }
        val now = System.currentTimeMillis()
        if (!manual && now - lastCheck < 600_000L) return
        lastCheck = now
        if (manual) updateMsg = "Checking..."
        viewModelScope.launch {
            try {
                val info = Updater.check()
                if (info != null && Updater.newer(info.version, appVersion)) {
                    update = info
                    if (manual) updateDismissed = false
                    updateMsg = "Version ${info.version} is available"
                    Logs.i("update", "Update available: ${info.version} (installed $appVersion)")
                } else {
                    update = null
                    if (manual) updateMsg = "You are up to date ($appVersion)"
                    Logs.v("update", "No update (installed $appVersion)")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("update", "Update check failed: ${e.message}")
                if (manual) updateMsg = "Could not check: ${e.message}"
            }
        }
    }

    fun installUpdate() {
        val info = update ?: return
        if (updating) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            updating = true
            updateProgress = 0f
            try {
                val f = Updater.download(ctx, info) { updateProgress = it }
                val ok = Updater.install(ctx, f)
                updateMsg = if (ok) "Opening the installer..." else "Allow installs from Museio, then tap Update again"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.e("update", "Update failed: ${e.message}")
                updateMsg = "Update failed: ${e.message}"
            } finally {
                updating = false
            }
        }
    }

    fun loadLyrics() {
        val id = nowId
        if (id.isEmpty() || id == lyricsId) return
        lyricsId = id
        lyrics = emptyList()
        val cached = Lyrics.cached(id)
        if (cached != null) {
            lyrics = cached
            Logs.v("lyrics", "Using saved lyrics for $nowTitle (${cached.size} lines)")
            return
        }
        if (offline) return
        val j = jelly ?: return
        viewModelScope.launch {
            lyricsLoading = true
            try {
                val l = Lyrics.fetch(Lyrics.urlFrom(j.originalUrl(id), id))
                if (lyricsId == id) lyrics = l
                Logs.v("lyrics", "Lyrics for $nowTitle: ${l.size} lines")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("lyrics", "Could not load lyrics: ${e.message}")
            } finally {
                lyricsLoading = false
            }
        }
    }

    @JvmName("chooseOpus")
    fun setOpus(v: Boolean) {
        opus = v
        store.opus = v
        Logs.i("settings", if (v) "Streaming quality: Opus" else "Streaming quality: FLAC")
    }

    @JvmName("chooseKbps")
    fun setKbps(v: Int) {
        kbps = v
        store.kbps = v
        Logs.i("settings", "Opus bitrate: $v kbps")
    }

    fun switchOffline(v: Boolean) {
        offline = v
        store.offline = v
        Logs.i("settings", if (v) "Offline mode on" else "Offline mode off")
        album = null
        results = emptyList()
        library = emptyList()
        libraryDone = false
        error = ""
        status = ""
        if (!v) loadHome()
    }

    fun toggleVerbose(v: Boolean) {
        Logs.verbose = v
        store.verbose = v
        Logs.i("logs", if (v) "Verbose logging on" else "Verbose logging off")
    }

    private fun start(l: Login) {
        jelly = Jelly(l, store.deviceId)
        userName = l.userName
        signedIn = true
        showSettings = false
        Logs.i("auth", "Signed in as ${l.userName} on ${l.server} (offline mode: $offline)")
        loadHome()
        tryPending()
    }

    fun signIn(server: String, user: String, pass: String) {
        viewModelScope.launch {
            busy = true
            error = ""
            Logs.i("auth", "Signing in to ${normalizeServer(server)} as ${user.trim()}")
            try {
                val l = jellyfinLogin(server, user.trim(), pass, store.deviceId)
                store.save(l)
                start(l)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.e("auth", "Sign in failed: ${e.message}")
                error = e.message ?: e.toString()
            } finally {
                busy = false
            }
        }
    }

    fun signOut() {
        Logs.i("auth", "Signed out")
        controller?.stop()
        controller?.clearMediaItems()
        store.signOut()
        jelly = null
        signedIn = false
        showSettings = false
        showLogs = false
        showDownloads = false
        album = null
        recent = emptyList()
        discover = emptyList()
        results = emptyList()
        library = emptyList()
        libraryDone = false
        nowTitle = ""
        showNow = false
        error = ""
    }

    private fun fail(e: Exception) {
        Logs.e("app", "Request failed: ${e.message}")
        if (e is HttpError && e.code == 401) {
            signOut()
            error = "Session expired. Sign in again."
        } else {
            error = e.message ?: e.toString()
        }
    }

    fun loadHome() {
        if (offline) return
        val j = jelly ?: return
        viewModelScope.launch {
            loadingHome = true
            try {
                recent = j.recent()
                discover = j.random()
                Logs.i("browse", "Home loaded: ${recent.size} recent, ${discover.size} discover")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                loadingHome = false
            }
        }
    }

    fun loadLibrary() {
        if (offline) return
        val j = jelly ?: return
        if (loadingLibrary || libraryDone) return
        viewModelScope.launch {
            loadingLibrary = true
            try {
                val page = j.page(library.size, 100)
                library = library + page
                if (page.size < 100) libraryDone = true
                Logs.v("browse", "Library page loaded: ${page.size} albums, ${library.size} total")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                loadingLibrary = false
            }
        }
    }

    fun search(q: String) {
        if (q.isBlank()) return
        if (offline) {
            val s = q.trim().lowercase()
            results = dl.albums.map { it.info }.filter { it.title.lowercase().contains(s) || it.artist.lowercase().contains(s) }
            Logs.v("browse", "Offline search '$s': ${results.size} result(s)")
            return
        }
        val j = jelly ?: return
        viewModelScope.launch {
            searching = true
            error = ""
            try {
                results = j.search(q.trim())
                Logs.v("browse", "Search '${q.trim()}': ${results.size} result(s)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                searching = false
            }
        }
    }

    fun openAlbum(a: AlbumLite) {
        status = ""
        error = ""
        if (offline) {
            album = dl.asFull(a.id)
            if (album == null) status = "This album is not downloaded"
            Logs.v("browse", "Opened downloaded album ${a.title}")
            return
        }
        val j = jelly ?: return
        viewModelScope.launch {
            try {
                album = j.tracks(a)
                Logs.v("browse", "Opened album ${a.title} with ${album?.tracks?.size} tracks")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val local = dl.asFull(a.id)
                if (local != null && e !is HttpError) {
                    album = local
                    status = "Server unreachable. Showing the downloaded copy."
                    Logs.w("browse", "Server unreachable, using downloaded copy of ${a.title}")
                } else {
                    fail(e)
                }
            }
        }
    }

    fun play(n: Int) {
        val a = album ?: return
        queue(a, n, false)
    }

    fun playAlbum(shuffle: Boolean) {
        val a = album ?: return
        if (a.tracks.isEmpty()) {
            status = "This album has no tracks"
            return
        }
        queue(a, if (shuffle) a.tracks.indices.random() else 0, shuffle)
    }

    private fun queue(a: AlbumFull, n: Int, shuffle: Boolean) {
        val j = jelly ?: return
        val c = controller
        if (c == null) {
            status = "Player is not ready yet, try again"
            return
        }
        val playable = a.tracks.filter { dl.files.containsKey(it.id) || !offline }
        if (playable.isEmpty()) {
            status = if (offline) "Nothing downloaded to play" else "This album has no tracks"
            return
        }
        val startId = a.tracks.getOrNull(n)?.id
        val start = playable.indexOfFirst { it.id == startId }.coerceAtLeast(0)
        var localCount = 0
        val items = playable.map { t ->
            val local = dl.fileFor(t.id)
            val uri = if (local != null) {
                localCount++
                Uri.fromFile(local).toString()
            } else {
                j.streamUrl(t.id, opus, kbps)
            }
            val md = MediaMetadata.Builder()
                .setTitle(t.title)
                .setArtist(t.artist)
                .setAlbumTitle(a.info.title)
                .setTrackNumber(t.number)
                .setArtworkUri(Uri.parse(a.info.cover))
                .build()
            MediaItem.Builder()
                .setMediaId(t.id)
                .setUri(uri)
                .setMediaMetadata(md)
                .build()
        }
        Logs.i("player", "Playing ${a.info.title}: ${items.size} track(s), $localCount from downloads, shuffle=$shuffle")
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(items, start, 0L)
        c.prepare()
        c.play()
        status = ""
        viewModelScope.launch { WidgetData.record(getApplication<Application>(), a.info) }
    }

    fun downloadAlbum() {
        val a = album ?: return
        runDownload(a, a.tracks)
    }

    fun downloadTrack(t: TrackInfo) {
        val a = album ?: return
        runDownload(a, listOf(t))
    }

    private fun runDownload(a: AlbumFull, list: List<TrackInfo>) {
        if (offline) {
            status = "Turn off offline mode to download"
            return
        }
        val j = jelly ?: return
        viewModelScope.launch {
            status = ""
            try {
                dl.download(j, a, list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Download failed"
            }
            for (t in list) {
                if (dl.files.containsKey(t.id) && Lyrics.cached(t.id) == null) {
                    try {
                        Lyrics.save(t.id, Lyrics.urlFrom(j.originalUrl(t.id), t.id))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Logs.w("lyrics", "Lyrics not saved for ${t.title}: ${e.message}")
                    }
                }
            }
        }
    }

    fun removeAlbumDownload(id: String) {
        viewModelScope.launch {
            val ids = dl.asFull(id)?.tracks?.map { it.id }.orEmpty()
            dl.removeAlbum(id)
            ids.forEach { Lyrics.delete(it) }
            if (offline && album?.info?.id == id) album = null
        }
    }

    init {
        if (store.token.isNotEmpty() && store.userId.isNotEmpty() && store.server.isNotEmpty()) {
            start(Login(store.server, store.userId, store.token, store.userName))
        }
    }
}
