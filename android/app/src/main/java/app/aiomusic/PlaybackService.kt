package app.aiomusic

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private var exo: ExoPlayer? = null
    private var autoPlayer: AutoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastArt = "\u0000"

    private val main = Handler(Looper.getMainLooper())
    private var savedItems: List<MediaItem> = emptyList()
    private var savedIndex = 0
    private var savedPos = 0L
    private var savedPlay = false
    private var savedRepeat = Player.REPEAT_MODE_OFF
    private var savedShuffle = false
    private var ticks = 0

    private var castCtx: CastContext? = null
    private var client: RemoteMediaClient? = null
    private var mirroring = false
    private var savedVolume = 1f
    private var remoteContentId: String? = null
    private var lastLocalCmd = 0L
    private var lastQueueLoad = 0L
    private val castIds = mutableListOf<String>()

    private val ticker = object : Runnable {
        override fun run() {
            capture(false)
            ticks++
            if (ticks % 5 == 0) {
                persist()
                savePod()
            }
            main.postDelayed(this, 1000L)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(p: Player, events: Player.Events) {
            pushWidget(p)
            if (p === exo) {
                if (p.mediaItemCount == 0 && events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                    savedItems = emptyList()
                    savedIndex = 0
                    savedPos = 0L
                    persist()
                } else if (p.mediaItemCount > 0) {
                    capture(false)
                    if (events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                        events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                        events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
                    ) persist()
                }
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            updateLayout()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            updateLayout()
        }

        override fun onPlayerError(error: PlaybackException) {
            Logs.e("player", "Playback error ${error.errorCodeName}: ${error.message}")
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem != null) {
                val md = mediaItem.mediaMetadata
                Logs.v("art", "Track art for ${md.title}: ${artInfo(md.artworkUri?.toString().orEmpty())}")
            }
            autoPlayer?.refresh()
            updateLayout()
            if (!mirroring || mediaItem == null) return
            if (mediaItem.mediaId == remoteContentId) {
                extendCastQueue()
                return
            }
            Logs.i("cast", "Track changed, loading it on the Cast device")
            loadOnCast(0L, exo?.playWhenReady ?: true)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!mirroring) return
            lastLocalCmd = System.currentTimeMillis()
            try {
                if (playWhenReady) client?.play() else client?.pause()
            } catch (e: Exception) {
                Logs.w("cast", "Could not mirror play/pause: ${e.message}")
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (mirroring && reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex == newPosition.mediaItemIndex) {
                lastLocalCmd = System.currentTimeMillis()
                try {
                    client?.seek(MediaSeekOptions.Builder().setPosition(newPosition.positionMs).build())
                } catch (e: Exception) {
                    Logs.w("cast", "Could not mirror seek: ${e.message}")
                }
            }
            val item = oldPosition.mediaItem ?: return
            if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex) return
            val listened = when (reason) {
                Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> true
                Player.DISCONTINUITY_REASON_SKIP, Player.DISCONTINUITY_REASON_SEEK -> oldPosition.positionMs >= 30_000L
                else -> return
            }
            note(item, listened)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) session?.player?.currentMediaItem?.let { note(it, true) }
        }
    }

    private val remoteCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val c = client ?: return
            val status = c.mediaStatus ?: return
            val p = exo ?: return
            val now = System.currentTimeMillis()
            val remoteId = status.mediaInfo?.contentId
            if (remoteId != null && now - lastQueueLoad > 5000L && castIds.contains(remoteId) && remoteId != remoteContentId) {
                remoteContentId = remoteId
                if (remoteId != p.currentMediaItem?.mediaId) followRemoteSkip(remoteId)
            }
            if (now - lastLocalCmd < 3000L) return
            val state = status.playerState
            if (state == MediaStatus.PLAYER_STATE_PAUSED && p.playWhenReady) {
                Logs.i("cast", "Cast device paused, pausing the phone player")
                p.pause()
            } else if (state == MediaStatus.PLAYER_STATE_PLAYING && !p.playWhenReady) {
                Logs.i("cast", "Cast device resumed, resuming the phone player")
                p.play()
            }
        }
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(s: CastSession, sessionId: String) = startMirroring()

        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = startMirroring()

        override fun onSessionEnded(s: CastSession, error: Int) = stopMirroring()

        override fun onSessionStartFailed(s: CastSession, error: Int) {
            Logs.e("cast", "Cast session failed to start (code $error)")
        }

        override fun onSessionStarting(s: CastSession) {}

        override fun onSessionEnding(s: CastSession) {}

        override fun onSessionResuming(s: CastSession, sessionId: String) {}

        override fun onSessionResumeFailed(s: CastSession, error: Int) {}

        override fun onSessionSuspended(s: CastSession, reason: Int) {}
    }

    override fun onCreate() {
        super.onCreate()
        Net.load(applicationContext)
        val resolver = object : ResolvingDataSource.Resolver {
            override fun resolveDataSpec(dataSpec: DataSpec): DataSpec = Net.resolve(dataSpec)
        }
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(false)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000)
        val sources = DefaultDataSource.Factory(this, ResolvingDataSource.Factory(http, resolver))
        val artLoader = DataSourceBitmapLoader(MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor()), sources)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(sources))
            .setAudioAttributes(
                AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        exo = player
        restore(player)
        Output.attach(player)
        player.addListener(listener)
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val wrapped = AutoPlayer(player)
        autoPlayer = wrapped
        session = MediaLibrarySession.Builder(this, wrapped, AutoLibrary(applicationContext, scope) { seekBy(it) })
            .setSessionActivity(openApp)
            .setBitmapLoader(artLoader)
            .build()
        updateLayout()
        initCast()
        main.postDelayed(ticker, 1000L)
    }

    private fun seekBy(delta: Long) {
        val p = exo ?: return
        val d = p.duration
        val t = (p.currentPosition + delta).coerceAtLeast(0L)
        p.seekTo(if (d != C.TIME_UNSET) t.coerceAtMost(d) else t)
    }

    private fun updateLayout() {
        val p = exo
        val pod = p?.currentMediaItem?.mediaId.orEmpty().startsWith("pod:")
        session?.setCustomLayout(
            if (pod) {
                AutoLibrary.podButtons()
            } else {
                AutoLibrary.musicButtons(p?.shuffleModeEnabled ?: false, p?.repeatMode ?: Player.REPEAT_MODE_OFF)
            },
        )
    }

    private fun savePod() {
        val p = exo ?: return
        val id = p.currentMediaItem?.mediaId.orEmpty()
        if (!id.startsWith("pod:") || !p.isPlaying) return
        val d = p.duration
        if (d == C.TIME_UNSET || d <= 0L) return
        val pos = p.currentPosition
        val ctx = applicationContext
        PodcastStore.load(ctx)
        if (pos >= d - 2000L) PodcastStore.markPlayed(ctx, id) else if (pos >= 3000L) PodcastStore.saveProgress(ctx, id, pos, d)
    }

    private fun prefs() = applicationContext.getSharedPreferences("museio_queue", Context.MODE_PRIVATE)

    private fun capture(full: Boolean) {
        val p = session?.player ?: return
        if (p.mediaItemCount == 0) return
        if (full || p.mediaItemCount != savedItems.size) {
            savedItems = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
        }
        savedIndex = p.currentMediaItemIndex.coerceAtLeast(0)
        savedPos = p.currentPosition.coerceAtLeast(0L)
        savedPlay = p.playWhenReady
        savedRepeat = p.repeatMode
        savedShuffle = p.shuffleModeEnabled
    }

    private fun persist() {
        val e = prefs().edit()
        if (savedItems.isEmpty()) {
            e.clear().apply()
            return
        }
        val arr = JSONArray()
        for (m in savedItems) {
            val uri = m.localConfiguration?.uri?.toString() ?: continue
            val md = m.mediaMetadata
            arr.put(
                JSONObject()
                    .put("id", m.mediaId)
                    .put("uri", Net.strip(uri))
                    .put("mime", m.localConfiguration?.mimeType ?: "")
                    .put("title", md.title?.toString() ?: "")
                    .put("artist", md.artist?.toString() ?: "")
                    .put("album", md.albumTitle?.toString() ?: "")
                    .put("art", Net.strip(md.artworkUri?.toString() ?: "")),
            )
        }
        e.putString("items", arr.toString())
            .putInt("index", savedIndex)
            .putLong("pos", savedPos)
            .putInt("repeat", savedRepeat)
            .putBoolean("shuffle", savedShuffle)
            .apply()
    }

    private fun restore(player: ExoPlayer) {
        try {
            val sp = prefs()
            val raw = sp.getString("items", null) ?: return
            val arr = JSONArray(raw)
            val items = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val md = MediaMetadata.Builder()
                    .setTitle(o.optString("title"))
                    .setArtist(o.optString("artist"))
                    .setAlbumTitle(o.optString("album"))
                val art = Net.strip(o.optString("art"))
                if (art.isNotEmpty()) md.setArtworkUri(Uri.parse(art))
                val b = MediaItem.Builder()
                    .setMediaId(o.optString("id"))
                    .setUri(Net.strip(o.getString("uri")))
                    .setMediaMetadata(md.build())
                val mime = o.optString("mime")
                if (mime.isNotEmpty()) b.setMimeType(mime)
                b.build()
            }
            if (items.isEmpty()) return
            val index = sp.getInt("index", 0).coerceIn(0, items.size - 1)
            val pos = sp.getLong("pos", 0L).coerceAtLeast(0L)
            player.setMediaItems(items, index, pos)
            player.repeatMode = sp.getInt("repeat", Player.REPEAT_MODE_OFF)
            player.shuffleModeEnabled = sp.getBoolean("shuffle", false)
            player.playWhenReady = false
            player.prepare()
            savedItems = items
            savedIndex = index
            savedPos = pos
            persist()
            Logs.i("player", "Restored the last queue (${items.size} tracks)")
        } catch (e: Exception) {
            Logs.w("player", "Could not restore the last queue: ${e.message}")
        }
    }

    private fun initCast() {
        try {
            val cc = CastContext.getSharedInstance(applicationContext)
            castCtx = cc
            cc.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
            if (cc.sessionManager.currentCastSession?.isConnected == true) startMirroring()
        } catch (e: Exception) {
            Logs.w("cast", "Cast not started: ${e.message}")
        }
    }

    private fun castUrl(id: String): String? {
        val st = Store(applicationContext)
        if (st.server.isEmpty() || st.token.isEmpty() || id.isEmpty()) return null
        return "${st.server}/Audio/${enc(id)}/universal?UserId=${enc(st.userId)}&api_key=${st.token}" +
            "&Container=mp3,aac,flac,ogg,opus&TranscodingContainer=mp3&AudioCodec=mp3"
    }

    private fun queueItem(item: MediaItem, autoplay: Boolean): MediaQueueItem? {
        val url = castUrl(item.mediaId) ?: return null
        val md = item.mediaMetadata
        val meta = com.google.android.gms.cast.MediaMetadata(com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_MUSIC_TRACK)
        meta.putString(com.google.android.gms.cast.MediaMetadata.KEY_TITLE, md.title?.toString().orEmpty())
        meta.putString(com.google.android.gms.cast.MediaMetadata.KEY_ARTIST, md.artist?.toString().orEmpty())
        meta.putString(com.google.android.gms.cast.MediaMetadata.KEY_ALBUM_TITLE, md.albumTitle?.toString().orEmpty())
        val art = md.artworkUri?.toString().orEmpty()
        if (art.startsWith("http")) meta.addImage(WebImage(Uri.parse(Net.keyed(art))))
        val info = MediaInfo.Builder(item.mediaId)
            .setContentUrl(url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType("audio/mpeg")
            .setMetadata(meta)
            .build()
        return MediaQueueItem.Builder(info).setAutoplay(autoplay).setPreloadTime(15.0).build()
    }

    private fun startMirroring() {
        val player = exo ?: return
        val rc = castCtx?.sessionManager?.currentCastSession?.remoteMediaClient
        if (rc == null) {
            Logs.w("cast", "Cast session has no remote media client")
            return
        }
        try {
            client?.unregisterCallback(remoteCallback)
            client = rc
            if (!mirroring) savedVolume = player.volume
            mirroring = true
            player.volume = 0f
            rc.registerCallback(remoteCallback)
            Logs.i("cast", "Mirroring the phone player to the Cast device")
            if (player.currentMediaItem != null) loadOnCast(player.currentPosition, player.playWhenReady)
        } catch (e: Exception) {
            Logs.e("cast", "Could not start mirroring: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun stopMirroring() {
        try {
            client?.unregisterCallback(remoteCallback)
        } catch (_: Exception) {
        }
        client = null
        if (mirroring) {
            exo?.volume = savedVolume
            mirroring = false
            Logs.i("cast", "Mirroring stopped, playing on this phone")
        }
        castIds.clear()
        remoteContentId = null
    }

    private fun loadOnCast(positionMs: Long, play: Boolean) {
        val c = client ?: return
        val p = exo ?: return
        val cur = p.currentMediaItem ?: return
        try {
            if (castUrl(cur.mediaId) == null) {
                Logs.w("cast", "Cannot cast: not signed in")
                return
            }
            val prev = p.previousMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { p.getMediaItemAt(it) }
            val next = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { p.getMediaItemAt(it) }
            val seq = listOfNotNull(prev, cur, next)
            val startIndex = if (prev != null) 1 else 0
            val items = seq.mapIndexedNotNull { i, m -> queueItem(m, if (i == startIndex) play else true) }
            if (items.size != seq.size) return
            lastLocalCmd = System.currentTimeMillis()
            lastQueueLoad = System.currentTimeMillis()
            castIds.clear()
            castIds.addAll(seq.map { it.mediaId })
            remoteContentId = cur.mediaId
            Logs.i("cast", "Loading a Cast queue of ${items.size} (start=$startIndex, play=$play)")
            c.queueLoad(items.toTypedArray(), startIndex, MediaStatus.REPEAT_MODE_REPEAT_OFF, positionMs, null)
        } catch (e: Exception) {
            Logs.e("cast", "Could not load on the Cast device: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun followRemoteSkip(contentId: String) {
        val p = exo ?: return
        var target = -1
        for (i in 0 until p.mediaItemCount) {
            if (p.getMediaItemAt(i).mediaId == contentId) {
                target = i
                break
            }
        }
        if (target < 0 || target == p.currentMediaItemIndex) return
        Logs.i("cast", "Cast screen changed track, following it")
        if (target == p.nextMediaItemIndex) p.seekToNextMediaItem()
        else if (target == p.previousMediaItemIndex) p.seekToPreviousMediaItem()
        else p.seekTo(target, 0L)
    }

    private fun extendCastQueue() {
        val p = exo ?: return
        val c = client ?: return
        try {
            val ni = p.nextMediaItemIndex
            if (ni == C.INDEX_UNSET) return
            val next = p.getMediaItemAt(ni)
            if (castIds.contains(next.mediaId)) return
            val qi = queueItem(next, true) ?: return
            castIds.add(next.mediaId)
            c.queueInsertItems(arrayOf(qi), MediaQueueItem.INVALID_ITEM_ID, null)
        } catch (e: Exception) {
            Logs.w("cast", "Could not extend the Cast queue: ${e.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = session?.player
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> if (p != null) {
                if (p.isPlaying) p.pause() else p.play()
            }
            ACTION_NEXT -> p?.seekToNextMediaItem()
            ACTION_PREV -> p?.seekToPreviousMediaItem()
            ACTION_BACK10 -> p?.let { it.seekTo((it.currentPosition - 10_000L).coerceAtLeast(0L)) }
            ACTION_FWD10 -> p?.let {
                val d = it.duration
                val t = it.currentPosition + 10_000L
                it.seekTo(if (d != C.TIME_UNSET) t.coerceAtMost(d) else t)
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun note(item: MediaItem, listened: Boolean) {
        val md = item.mediaMetadata
        Taste.record(applicationContext, item.mediaId, md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(), listened)
    }

    private fun setQueued(ctx: Context, queued: Boolean) {
        ctx.getSharedPreferences("museio_widget", Context.MODE_PRIVATE).edit().putBoolean("queued", queued).apply()
    }

    private fun artInfo(a: String): String {
        if (a.isEmpty()) return "no artwork address"
        val u = Net.strip(a).toHttpUrlOrNull()
        if (u != null) return "${u.scheme}://${u.host}${u.encodedPath}"
        return "${Uri.parse(a).scheme.orEmpty()} address, not a web address"
    }

    private fun pushWidget(p: Player) {
        val md = p.mediaMetadata
        val title = md.title?.toString().orEmpty()
        val artist = md.artist?.toString().orEmpty()
        val art = md.artworkUri?.toString().orEmpty()
        val playing = p.isPlaying
        val queued = p.mediaItemCount > 0
        val ctx = applicationContext
        setQueued(ctx, queued)
        ctx.getSharedPreferences("museio_widget", Context.MODE_PRIVATE).edit()
            .putBoolean("pod", p.currentMediaItem?.mediaId.orEmpty().startsWith("pod:")).apply()
        if (title.isEmpty() && art.isEmpty()) {
            scope.launch {
                WidgetData.saveNow(ctx, WidgetData.title(ctx), WidgetData.artist(ctx), false, WidgetData.color(ctx))
                MuseioWidget.render(ctx)
            }
            return
        }
        scope.launch {
            var color = WidgetData.color(ctx)
            if (art != lastArt) {
                lastArt = art
                val t0 = System.currentTimeMillis()
                val bmp = if (art.isEmpty()) null else ArtLoader.load(art, 200)
                val outcome = when {
                    art.isEmpty() -> "no artwork address"
                    bmp != null -> "loaded ${bmp.width}x${bmp.height} in ${System.currentTimeMillis() - t0} ms"
                    else -> "load failed after ${System.currentTimeMillis() - t0} ms"
                }
                Logs.v("art", "Widget art for $title: $outcome (${artInfo(art)})")
                val f = WidgetData.artFile(ctx)
                if (bmp != null) {
                    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    color = ArtLoader.tint(bmp)
                } else {
                    f.delete()
                    color = ArtLoader.DEFAULT_TINT
                }
            }
            WidgetData.saveNow(ctx, title, artist, playing, color)
            MuseioWidget.render(ctx)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        capture(true)
        persist()
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(ticker)
        capture(true)
        persist()
        val ctx = applicationContext
        setQueued(ctx, false)
        WidgetData.saveNow(ctx, WidgetData.title(ctx), WidgetData.artist(ctx), false, WidgetData.color(ctx))
        MuseioWidget.render(ctx)
        scope.cancel()
        Output.detach()
        try {
            castCtx?.sessionManager?.removeSessionManagerListener(sessionListener, CastSession::class.java)
        } catch (_: Exception) {
        }
        stopMirroring()
        session?.release()
        session = null
        exo?.release()
        exo = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "app.museio.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "app.museio.widget.NEXT"
        const val ACTION_PREV = "app.museio.widget.PREV"
        const val ACTION_BACK10 = "app.museio.widget.BACK10"
        const val ACTION_FWD10 = "app.museio.widget.FWD10"
    }
}
