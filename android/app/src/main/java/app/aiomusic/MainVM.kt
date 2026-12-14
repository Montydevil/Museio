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
import kotlinx.coroutines.launch

class MainVM(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    private var jelly: Jelly? = null

    var signedIn by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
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

    private var controller: MediaController? = null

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

    @JvmName("chooseOpus")
    fun setOpus(v: Boolean) {
        opus = v
        store.opus = v
    }

    @JvmName("chooseKbps")
    fun setKbps(v: Int) {
        kbps = v
        store.kbps = v
    }

    private fun start(l: Login) {
        jelly = Jelly(l, store.deviceId)
        userName = l.userName
        signedIn = true
        showSettings = false
        loadHome()
    }

    fun signIn(server: String, user: String, pass: String) {
        viewModelScope.launch {
            busy = true
            error = ""
            try {
                val l = jellyfinLogin(server, user.trim(), pass, store.deviceId)
                store.save(l)
                start(l)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                busy = false
            }
        }
    }

    fun signOut() {
        controller?.stop()
        controller?.clearMediaItems()
        store.signOut()
        jelly = null
        signedIn = false
        showSettings = false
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
        if (e is HttpError && e.code == 401) {
            signOut()
            error = "Session expired. Sign in again."
        } else {
            error = e.message ?: e.toString()
        }
    }

    fun loadHome() {
        val j = jelly ?: return
        viewModelScope.launch {
            loadingHome = true
            try {
                recent = j.recent()
                discover = j.random()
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
        val j = jelly ?: return
        if (loadingLibrary || libraryDone) return
        viewModelScope.launch {
            loadingLibrary = true
            try {
                val page = j.page(library.size, 100)
                library = library + page
                if (page.size < 100) libraryDone = true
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
        val j = jelly ?: return
        if (q.isBlank()) return
        viewModelScope.launch {
            searching = true
            error = ""
            try {
                results = j.search(q.trim())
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
        val j = jelly ?: return
        viewModelScope.launch {
            status = ""
            error = ""
            try {
                album = j.tracks(a)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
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
        if (a.tracks.isEmpty()) {
            status = "This album has no tracks"
            return
        }
        val items = a.tracks.map { t ->
            val md = MediaMetadata.Builder()
                .setTitle(t.title)
                .setArtist(t.artist)
                .setAlbumTitle(a.info.title)
                .setTrackNumber(t.number)
                .setArtworkUri(Uri.parse(a.info.cover))
                .build()
            MediaItem.Builder()
                .setMediaId(t.id)
                .setUri(j.streamUrl(t.id, opus, kbps))
                .setMediaMetadata(md)
                .build()
        }
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(items, n, 0L)
        c.prepare()
        c.play()
        status = ""
    }

    init {
        if (store.token.isNotEmpty() && store.userId.isNotEmpty() && store.server.isNotEmpty()) {
            start(Login(store.server, store.userId, store.token, store.userName))
        }
    }
}
