package app.aiomusic

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import android.content.Intent
import android.media.MediaRouter2
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

data class QueueRow(val id: String, val title: String, val artist: String, val art: String)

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
    private var retryJob: Job? = null
    var results by mutableStateOf<List<AlbumLite>>(emptyList())
    var searching by mutableStateOf(false)
    var library by mutableStateOf<List<AlbumLite>>(emptyList())
    var libraryDone by mutableStateOf(false)
    var loadingLibrary by mutableStateOf(false)
    var album by mutableStateOf<AlbumFull?>(null)
    var status by mutableStateOf("")

    var recommended by mutableStateOf<List<TrackLite>>(emptyList())
    var recoLoading by mutableStateOf(false)
    var trendGlobal by mutableStateOf<List<TrackLite>>(emptyList())
    var trendGlobalMsg by mutableStateOf("")
    var trendLocal by mutableStateOf<List<TrackLite>>(emptyList())
    var trendLocalMsg by mutableStateOf("")
    var trendLoading by mutableStateOf(false)
    var countries by mutableStateOf(LocalPrefs.countries(app))
    val country: String get() = countries.firstOrNull().orEmpty()
    var trendByCountry by mutableStateOf<List<CountryTrend>>(emptyList())
    var playlists by mutableStateOf<List<PlaylistLite>>(emptyList())
    var playlist by mutableStateOf<PlaylistFull?>(null)
    var playlistLoadingId by mutableStateOf<String?>(null)

    var nowTitle by mutableStateOf("")
    var nowArtist by mutableStateOf("")
    var nowAlbum by mutableStateOf("")
    var nowArt by mutableStateOf("")
    var nowId by mutableStateOf("")
    var nowFav by mutableStateOf(false)
    var isPlaying by mutableStateOf(false)
    var shuffleOn by mutableStateOf(false)
    var repeatState by mutableStateOf(Player.REPEAT_MODE_OFF)
    var position by mutableStateOf(0L)
    var duration by mutableStateOf(0L)
    var showNow by mutableStateOf(false)
    var showQueue by mutableStateOf(false)
    var queue by mutableStateOf<List<QueueRow>>(emptyList())
    var queueIndex by mutableStateOf(0)
    var nowQuality by mutableStateOf("")
    val hasNow: Boolean get() = nowTitle.isNotEmpty()

    var lyrics by mutableStateOf<List<LyricLine>>(emptyList())
    var lyricsLoading by mutableStateOf(false)
    private var lyricsId = ""
    private var favFor = ""

    private var controller: MediaController? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            this@MainVM.isPlaying = isPlaying
            Logs.v("player", if (isPlaying) "Playing" else "Paused or stopped")
            savePod()
            podTimer(isPlaying)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            sync()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            resumePod(mediaItem, reason)
            sync()
            Logs.v("player", "Track changed (reason $reason): $nowTitle")
        }

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            nowQuality = qualityOf(tracks)
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) savePod()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            shuffleOn = shuffleModeEnabled
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            repeatState = repeatMode
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (showQueue) refreshQueue()
        }

        override fun onPlayerError(error: PlaybackException) {
            Logs.e("player", "Playback error ${error.errorCodeName}: ${error.message}")
            status = "Playback error: ${error.errorCodeName}"
        }
    }

    private fun qualityOf(tracks: androidx.media3.common.Tracks): String {
    val g = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return ""
    if (g.length == 0) return ""
    val f = g.getTrackFormat(0)
    val mime = f.sampleMimeType.orEmpty().lowercase()
    val codec = when {
        mime.contains("flac") -> "FLAC"
        mime.contains("opus") -> "Opus"
        mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
        mime.contains("mp4a") || mime.contains("aac") -> "AAC"
        mime.contains("vorbis") -> "Vorbis"
        mime.contains("raw") -> "WAV"
        else -> mime.substringAfter('/').uppercase()
    }
    val parts = mutableListOf(codec)
    if (codec == "FLAC") parts.add("Lossless")
    var kb = if (f.bitrate > 0) f.bitrate / 1000 else 0
    if (kb == 0 && codec == "Opus" && opus) kb = kbps
    if (kb > 0) parts.add("$kb kbps")
    if (f.sampleRate > 0) {
        val khz = String.format(java.util.Locale.US, "%.1f", f.sampleRate / 1000.0).removeSuffix(".0")
        parts.add("$khz kHz")
    }
    return parts.joinToString(" - ")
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
            controller?.let { nowQuality = qualityOf(it.currentTracks) }
            tryPending()
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun sync() {
        val c = controller ?: return
        val m = c.mediaMetadata
        nowTitle = m.title?.toString().orEmpty()
        nowArtist = m.artist?.toString().orEmpty()
        nowAlbum = m.albumTitle?.toString().orEmpty()
        nowArt = m.artworkUri?.toString().orEmpty()
        nowId = c.currentMediaItem?.mediaId.orEmpty()
        isPlaying = c.isPlaying
        shuffleOn = c.shuffleModeEnabled
        repeatState = c.repeatMode
        if (!nowId.startsWith("pod:") && c.playbackParameters.speed != 1f) c.setPlaybackSpeed(1f)
        if (nowId.startsWith("pod:")) {
            if (c.repeatMode != Player.REPEAT_MODE_OFF) c.repeatMode = Player.REPEAT_MODE_OFF
            if (c.shuffleModeEnabled) c.shuffleModeEnabled = false
        }
        speed = c.playbackParameters.speed
        if (nowId != favFor) {
            favFor = nowId
            loadFavorite(nowId)
        }
    }

    fun livePosition(): Long = controller?.currentPosition ?: position

    private var podJob: Job? = null

    private fun podTimer(on: Boolean) {
        podJob?.cancel()
        podJob = if (on) viewModelScope.launch {
            while (true) {
                delay(5000)
                savePod()
            }
        } else null
    }

    private fun savePod() {
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId.orEmpty()
        if (!id.startsWith("pod:")) return
        val d = c.duration
        if (d == C.TIME_UNSET || d <= 0L) return
        val p = c.currentPosition
        val ctx = getApplication<Application>()
        PodcastStore.load(ctx)
        if (c.playbackState == Player.STATE_ENDED || p >= d - 2000L) {
            PodcastStore.markPlayed(ctx, id)
        } else if (p >= 3000L) {
            PodcastStore.saveProgress(ctx, id, p, d)
        }
    }

    private fun resumePod(item: MediaItem?, reason: Int) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        val id = item?.mediaId.orEmpty()
        if (!id.startsWith("pod:")) return
        val ctx = getApplication<Application>()
        PodcastStore.load(ctx)
        val saved = PodcastStore.progress[id]?.first ?: return
        controller?.seekTo(saved)
    }

    fun tick() {
        val c = controller ?: return
        position = c.currentPosition
        val d = c.duration
        duration = if (d == C.TIME_UNSET) 0L else d
    }

    fun seek(ms: Long) { controller?.seekTo(ms) }

    var speed by mutableStateOf(1f)

    fun changeSpeed(v: Float) {
        speed = v
        controller?.setPlaybackSpeed(v)
    }

    fun skipBy(ms: Long) {
        val c = controller ?: return
        val d = c.duration
        val t = (c.currentPosition + ms).coerceAtLeast(0L)
        c.seekTo(if (d != C.TIME_UNSET) t.coerceAtMost(d) else t)
    }

    fun openNowPodcast() {
        val md = controller?.mediaMetadata ?: return
        val feed = md.extras?.getString("feed").orEmpty()
        val title = md.albumTitle?.toString().orEmpty()
        val known = PodcastStore.subs.firstOrNull { it.feed == feed || it.title == title }
        val p = known ?: if (feed.isNotEmpty()) {
            Podcast(feed, title, md.extras?.getString("author").orEmpty(), md.extras?.getString("art").orEmpty())
        } else null
        if (p == null) {
            status = "Podcast page unavailable"
            return
        }
        showNow = false
        PodcastNav.open(p, false)
    }
    fun toggle() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun next() { controller?.seekToNextMediaItem() }
    fun prev() { controller?.let { if (it.currentPosition > 3000) it.seekTo(0) else it.seekToPreviousMediaItem() } }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun refreshQueue() {
        val c = controller ?: return
        queue = (0 until c.mediaItemCount).map {
            val m = c.getMediaItemAt(it)
            QueueRow(
                m.mediaId,
                m.mediaMetadata.title?.toString().orEmpty(),
                m.mediaMetadata.artist?.toString().orEmpty(),
                m.mediaMetadata.artworkUri?.toString().orEmpty(),
            )
        }
        queueIndex = c.currentMediaItemIndex
    }

    fun jumpTo(i: Int) {
        val c = controller ?: return
        c.seekTo(i, 0L)
        c.play()
        queueIndex = i
    }

    fun addQueueItem(item: MediaItem): Boolean {
        val c = controller ?: return false
        val wasEmpty = c.mediaItemCount == 0
        c.addMediaItem(item)
        if (wasEmpty) c.prepare()
        if (showQueue) refreshQueue()
        return true
    }

    fun addNowToQueue(): Boolean {
        val c = controller ?: return false
        val item = c.currentMediaItem ?: return false
        c.addMediaItem(item)
        if (showQueue) refreshQueue()
        return true
    }

    fun openOutput() {
        val ctx = getApplication<Application>()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                MediaRouter2.getInstance(ctx).showSystemOutputSwitcher()
            } else if (Build.VERSION.SDK_INT >= 29) {
                ctx.startActivity(Intent(Settings.Panel.ACTION_VOLUME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                ctx.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (e: Exception) {
            Logs.w("output", "Could not open the output picker: ${e.message}")
            status = "Could not open the output picker"
        }
    }

    private fun loadFavorite(id: String) {
        nowFav = false
        if (id.isEmpty() || offline) return
        val j = jelly ?: return
        viewModelScope.launch {
            try {
                val f = j.isFavorite(id)
                if (favFor == id) nowFav = f
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("favourite", "Could not read favourite: ${e.message}")
            }
        }
    }

    fun toggleFavorite() {
        val id = nowId
        if (id.isEmpty()) return
        if (offline) {
            status = "Turn off offline mode to change favourites"
            return
        }
        val j = jelly ?: return
        val want = !nowFav
        nowFav = want
        viewModelScope.launch {
            try {
                j.setFavorite(id, want)
                val verifyFav = runCatching { j.isFavorite(id) }.getOrNull()
                if (verifyFav != null && favFor == id) nowFav = verifyFav
                Logs.i("favourite", if (want) "Added to favourites" else "Removed from favourites")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (favFor == id) nowFav = !want
                Logs.w("favourite", "Could not change favourite: ${e.message}")
                status = "Could not change favourite"
                android.widget.Toast.makeText(getApplication<Application>(), "Could not change favourite: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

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
        Updater.removeInstalled(getApplication<Application>())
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
        playlist = null
        results = emptyList()
        library = emptyList()
        libraryDone = false
        error = ""
        status = ""
        if (v) loadRows(false) else loadHome()
    }

    fun toggleVerbose(v: Boolean) {
        Logs.verbose = v
        store.verbose = v
        Logs.i("logs", if (v) "Verbose logging on" else "Verbose logging off")
    }

    private fun today(): Long = System.currentTimeMillis() / 86_400_000L

    private fun localTracks(): List<TrackLite> =
        dl.albums.mapNotNull { dl.asFull(it.info.id) }.flatMap { f ->
            f.tracks.filter { dl.files.containsKey(it.id) }.map { t ->
                TrackLite(t.id, t.title, t.artist, f.info.title, f.info.id, f.info.cover, t.lengthMs, emptyList(), emptyList())
            }
        }

    fun historyCount(): Int = Taste.load(getApplication<Application>()).size

    fun clearHistory() {
        val ctx = getApplication<Application>()
        Taste.clear(ctx)
        LocalPrefs.clearIds(ctx, "reco_" + LocalPrefs.user(ctx))
        recommended = emptyList()
        Logs.i("settings", "Listening history cleared")
        loadRecommended(true)
    }

    fun addCountry(code: String) {
        if (code.isEmpty() || countries.contains(code)) return
        val ctx = getApplication<Application>()
        countries = countries + code
        LocalPrefs.setCountries(ctx, countries)
        Logs.i("settings", "Trending country added")
        loadTrending()
    }

    fun removeCountry(code: String) {
        val ctx = getApplication<Application>()
        LocalPrefs.dropChart(ctx, "c_" + code.lowercase())
        LocalPrefs.dropChart(ctx, "m_c_" + code.lowercase())
        countries = countries.filter { it != code }
        LocalPrefs.setCountries(ctx, countries)
        trendByCountry = trendByCountry.filter { it.code != code }
        trendLocal = trendByCountry.firstOrNull()?.tracks.orEmpty()
        trendLocalMsg = trendByCountry.firstOrNull()?.msg.orEmpty()
        Logs.i("settings", "Trending country removed")
    }

    fun loadRows(force: Boolean) {
        loadRecommended(force)
        loadTrending(force)
        loadPlaylists()
    }

    fun loadRecommended(force: Boolean) {
        val ctx = getApplication<Application>()
        val key = "reco_" + LocalPrefs.user(ctx)
        viewModelScope.launch {
            recoLoading = true
            try {
                val day = today()
                val heard = Taste.load(ctx).values
                val saved = if (force) null else LocalPrefs.ids(ctx, key, day)
                if (offline) {
                    val local = localTracks()
                    val byId = local.associateBy { it.id }
                    val fromSaved = saved?.mapNotNull { byId[it] }.orEmpty()
                    recommended = if (fromSaved.size >= 5) fromSaved else Recommender.offline(local, heard, day)
                } else {
                    val j = jelly ?: return@launch
                    var list = if (saved != null) Recommender.byIds(j, saved) else emptyList()
                    if (list.size < 5) {
                        list = Recommender.online(j, heard, day)
                        LocalPrefs.saveIds(ctx, key, day, list.map { it.id })
                    }
                    recommended = list
                }
                Logs.i("reco", "Recommended mix ready: ${recommended.size} tracks")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("reco", "Could not build the mix: ${e.message}")
            } finally {
                recoLoading = false
            }
        }
    }

    fun loadTrending(force: Boolean = false) {
        viewModelScope.launch {
            trendLoading = true
            try {
                val g = trend("global", force)
                trendGlobal = g.first
                trendGlobalMsg = g.second
                val out = mutableListOf<CountryTrend>()
                for (code in countries) {
                    val c = trend("c_" + code.lowercase(), force)
                    out.add(CountryTrend(code, c.first, c.second))
                }
                trendByCountry = out
                trendLocal = out.firstOrNull()?.tracks.orEmpty()
                trendLocalMsg = out.firstOrNull()?.msg.orEmpty()
            } finally {
                trendLoading = false
            }
        }
    }

    private suspend fun trend(key: String, force: Boolean = false): Pair<List<TrackLite>, String> {
        val ctx = getApplication<Application>()
        val day = today()
        try {
            var saved = LocalPrefs.chart(ctx, key)
            val old = saved
            val stale = force || old == null || old.entries.isEmpty() || System.currentTimeMillis() - old.at > 20 * 3_600_000L
            if (!offline && stale) {
                val fresh = if (key == "global") Charts.global() else Charts.country(key.removePrefix("c_"))
                LocalPrefs.saveChart(ctx, key, fresh)
                LocalPrefs.clearIds(ctx, "m_$key")
                saved = LocalPrefs.chart(ctx, key)
            }
            val entries = saved?.entries
            if (entries.isNullOrEmpty()) {
                return Pair(emptyList(), if (offline) "Connect once to load this chart" else "No chart available")
            }
            val tracks: List<TrackLite> = if (offline) {
                Charts.matchLocal(entries, localTracks())
            } else {
                val j = jelly ?: return Pair(emptyList(), "")
                val ids = if (force) null else LocalPrefs.ids(ctx, "m_$key", day)
                if (!ids.isNullOrEmpty()) {
                    Recommender.byIds(j, ids)
                } else {
                    val m = Charts.matchLibrary(j, entries)
                    Logs.i("charts", "Chart $key matched ${m.size} of ${entries.size} entries")
                    if (m.isNotEmpty()) LocalPrefs.saveIds(ctx, "m_$key", day, m.map { it.id })
                    m
                }
            }
            return Pair(tracks, if (tracks.isEmpty()) "None of this chart is in your library" else "")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("charts", "Chart failed: ${e.message}")
            return Pair(emptyList(), if (e is HttpError && e.code == 404) "No chart available" else "Chart unavailable")
        }
    }

    fun loadPlaylists() {
        if (offline) {
            playlists = emptyList()
            return
        }
        val j = jelly ?: return
        if (playlists.isEmpty()) j.cachedPlaylists()?.let { playlists = it }
        viewModelScope.launch {
            try {
                playlists = j.playlists()
                Logs.i("browse", "Playlists loaded: ${playlists.size}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("browse", "Could not load playlists: ${e.message}")
            }
        }
    }

    fun openPlaylist(p: PlaylistLite) {
        status = ""
        val j = jelly ?: return
        val saved = j.cachedPlaylist(p.id)
        playlist = PlaylistFull(p, saved ?: emptyList())
        playlistLoadingId = if (saved == null && !offline) p.id else null
        if (offline) return
        viewModelScope.launch {
            try {
                val fresh = j.refreshPlaylist(p.id) { head ->
                    if (saved == null && playlist?.info?.id == p.id) playlist = PlaylistFull(p, head)
                }
                if (playlist?.info?.id == p.id) playlist = PlaylistFull(p, fresh)
                Logs.v("browse", "Opened playlist ${p.name}: ${fresh.size} tracks")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (saved == null) {
                    if (playlist?.info?.id == p.id) playlist = null
                    fail(e)
                } else {
                    Logs.w("browse", "Showing saved playlist ${p.name}: ${e.message}")
                }
            } finally {
                if (playlistLoadingId == p.id) playlistLoadingId = null
            }
        }
    }

    private fun start(l: Login) {
        LocalPrefs.setUser(getApplication<Application>(), l.userId)
        jelly = Jelly(l, store.deviceId, File(getApplication<Application>().filesDir, "cache"))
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
        playlist = null
        recent = emptyList()
        discover = emptyList()
        recommended = emptyList()
        trendGlobal = emptyList()
        trendLocal = emptyList()
        playlists = emptyList()
        results = emptyList()
        library = emptyList()
        libraryDone = false
        nowTitle = ""
        showNow = false
        showQueue = false
        error = ""
    }

    private fun fail(e: Exception) {
        Logs.e("app", "Request failed: ${e.message}")
        if (e is HttpError && e.code == 401) {
            signOut()
            error = "Session expired. Sign in again."
        } else {
            error = e.message ?: e.toString()
            startReconnectRetry()
        }
    }

    private fun notifyConnectionLost() {
        val ctx = getApplication<Application>()
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val channelId = "server_connection"
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(channelId, "Server Connection", NotificationManager.IMPORTANCE_HIGH)
            nm.createNotificationChannel(ch)
        }
        val n = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Cannot connect to server")
            .setContentText("Please retry again once the server is back online.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Could not reach the server after retrying for 5 minutes. Please retry again once the server is back online."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(1001, n)
    }

    fun startReconnectRetry() {
        if (retryJob?.isActive == true || offline) return
        retryJob = viewModelScope.launch {
            val totalDuration = 300_000L // 5 minutes
            val interval = 30_000L      // 30 seconds
            val attempts = (totalDuration / interval).toInt()
            var succeeded = false
            for (i in 1..attempts) {
                delay(interval)
                if (offline) break
                Logs.i("connect", "Auto-reconnect attempt $i of $attempts...")
                try {
                    Connect.verify(store.server)
                    loadHome()
                    succeeded = true
                    Logs.i("connect", "Auto-reconnect succeeded on attempt $i")
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logs.w("connect", "Auto-reconnect attempt $i failed: ${e.message}")
                }
            }
            if (!succeeded && !offline) {
                notifyConnectionLost()
            }
        }
    }

    fun loadHome() {
        loadRows(false)
        if (offline) return
        val j = jelly ?: return
        viewModelScope.launch {
            loadingHome = true
            try {
                recent = j.recent()
                discover = j.random()
                Logs.i("browse", "Home loaded: ${recent.size} recent, ${discover.size} discover")
                error = ""
                retryJob?.cancel()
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

    fun playMediaItems(items: List<MediaItem>, index: Int) {
        val c = controller
        if (c == null) {
            status = "Player is not ready yet, try again"
            return
        }
        c.shuffleModeEnabled = false
        c.setMediaItems(items, index, 0L)
        c.prepare()
        c.play()
    }

    fun playList(list: List<TrackLite>, index: Int, shuffle: Boolean = false) {
        val j = jelly ?: return
        val c = controller
        if (c == null) {
            status = "Player is not ready yet, try again"
            return
        }
        val playable = list.filter { dl.files.containsKey(it.id) || !offline }
        if (playable.isEmpty()) {
            status = if (offline) "Nothing downloaded to play" else "Nothing to play"
            return
        }
        val startId = list.getOrNull(index)?.id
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
                .setAlbumTitle(t.album)
                .setArtworkUri(Uri.parse(t.cover))
                .build()
            MediaItem.Builder()
                .setMediaId(t.id)
                .setUri(uri)
                .setMediaMetadata(md)
                .build()
        }
        Logs.i("player", "Playing a list: ${items.size} track(s), $localCount from downloads, shuffle=$shuffle")
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(items, start, 0L)
        c.prepare()
        c.play()
        status = ""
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

    fun stopPlayback() {
        val c = controller
        c?.stop()
        c?.clearMediaItems()
        nowTitle = ""
        nowArtist = ""
        nowAlbum = ""
        nowArt = ""
        nowId = ""
        isPlaying = false
        showNow = false
        queue = emptyList()
    }
}
