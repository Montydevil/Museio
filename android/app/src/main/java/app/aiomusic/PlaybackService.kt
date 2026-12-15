package app.aiomusic

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.framework.CastContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var exo: ExoPlayer? = null
    private var cast: CastPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastArt = "\u0000"

    private val main = Handler(Looper.getMainLooper())
    private var savedItems: List<MediaItem> = emptyList()
    private var savedIndex = 0
    private var savedPos = 0L
    private var savedPlay = false
    private var savedRepeat = Player.REPEAT_MODE_OFF
    private var savedShuffle = false
    private var swapping = false
    private var ticks = 0
    private var castStart = 0
    private var castCount = 0

    private val castConverter = object : MediaItemConverter {
        private val base = DefaultMediaItemConverter()

        override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem = base.toMediaQueueItem(castItem(mediaItem))

        override fun toMediaItem(item: MediaQueueItem): MediaItem = base.toMediaItem(item)
    }

    private val ticker = object : Runnable {
        override fun run() {
            capture(false)
            ticks++
            if (ticks % 5 == 0) persist()
            main.postDelayed(this, 1000L)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(p: Player, events: Player.Events) {
            pushWidget(p)
            if (p === session?.player && !swapping) {
                if (p === exo && p.mediaItemCount == 0 && events.contains(Player.EVENT_TIMELINE_CHANGED)) {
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

        override fun onPlayerError(error: PlaybackException) {
            Logs.e("player", "Playback error ${error.errorCodeName}: ${error.message}")
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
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

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000)
        val sources = DefaultDataSource.Factory(this, http)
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
        session = MediaSession.Builder(this, player).build()
        initCast()
        main.postDelayed(ticker, 1000L)
    }

    private fun prefs() = applicationContext.getSharedPreferences("museio_queue", Context.MODE_PRIVATE)

    private fun capture(full: Boolean) {
        if (swapping) return
        val p = session?.player ?: return
        if (p.mediaItemCount == 0) return
        if (p === exo) {
            if (full || p.mediaItemCount != savedItems.size) {
                savedItems = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
            }
            savedIndex = p.currentMediaItemIndex.coerceAtLeast(0)
        } else {
            if (p.mediaItemCount != castCount) {
                val byId = savedItems.associateBy { it.mediaId }
                savedItems = (0 until p.mediaItemCount).map { i ->
                    val m = p.getMediaItemAt(i)
                    byId[m.mediaId] ?: m
                }
                castStart = 0
                castCount = savedItems.size
            }
            savedIndex = (castStart + p.currentMediaItemIndex).coerceAtLeast(0)
        }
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
                    .put("uri", uri)
                    .put("mime", m.localConfiguration?.mimeType ?: "")
                    .put("title", md.title?.toString() ?: "")
                    .put("artist", md.artist?.toString() ?: "")
                    .put("album", md.albumTitle?.toString() ?: "")
                    .put("art", md.artworkUri?.toString() ?: ""),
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
                val art = o.optString("art")
                if (art.isNotEmpty()) md.setArtworkUri(Uri.parse(art))
                val b = MediaItem.Builder()
                    .setMediaId(o.optString("id"))
                    .setUri(o.getString("uri"))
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
            Logs.i("player", "Restored the last queue (${items.size} tracks)")
        } catch (e: Exception) {
            Logs.w("player", "Could not restore the last queue: ${e.message}")
        }
    }

    private fun initCast() {
        try {
            val cc = CastContext.getSharedInstance(applicationContext)
            val cp = CastPlayer(cc, castConverter)
            cp.addListener(listener)
            cp.setSessionAvailabilityListener(object : SessionAvailabilityListener {
                override fun onCastSessionAvailable() {
                    swapTo(cp)
                }

                override fun onCastSessionUnavailable() {
                    exo?.let { swapTo(it) }
                }
            })
            cast = cp
        } catch (e: Exception) {
            Logs.w("cast", "Cast player not started: ${e.message}")
        }
    }

    private fun castItem(item: MediaItem): MediaItem {
        val st = Store(applicationContext)
        val id = item.mediaId
        if (st.server.isEmpty() || st.token.isEmpty() || id.isEmpty()) return item
        val url = "${st.server}/Audio/${enc(id)}/universal?UserId=${enc(st.userId)}&api_key=${st.token}" +
            "&Container=mp3,aac,flac,ogg,opus&TranscodingContainer=mp3&AudioCodec=mp3"
        return item.buildUpon().setUri(url).setMimeType("audio/mpeg").build()
    }

    private fun swapTo(to: Player) {
        val s = session ?: return
        val from = s.player
        if (from === to) return
        capture(true)
        swapping = true
        var play = savedPlay
        try {
            val items = savedItems
            val index = savedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
            val pos = savedPos
            play = if (from.mediaItemCount > 0) from.playWhenReady else savedPlay
            from.pause()
            if (items.isNotEmpty()) {
                if (to === cast) {
                    val end = (index + CAST_WINDOW).coerceAtMost(items.size)
                    val list = items.subList(index, end)
                    castStart = index
                    castCount = list.size
                    Logs.i("cast", "Sending ${list.size} of ${items.size} tracks to the Cast device")
                    to.setMediaItems(list, 0, pos)
                } else {
                    to.setMediaItems(items, index, pos)
                }
                to.repeatMode = savedRepeat
                to.shuffleModeEnabled = savedShuffle
                to.playWhenReady = play
                to.prepare()
            }
            from.stop()
            from.clearMediaItems()
            s.player = to
        } catch (e: Exception) {
            Logs.e("cast", "Could not switch output: ${e.javaClass.simpleName}: ${e.message}")
            try {
                from.playWhenReady = play
            } catch (_: Exception) {
            }
            return
        } finally {
            swapping = false
        }
        persist()
        Logs.i("cast", if (to === cast) "Playing on a Cast device" else "Playing on this phone")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = session?.player
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> if (p != null) {
                if (p.isPlaying) p.pause() else p.play()
            }
            ACTION_NEXT -> p?.seekToNextMediaItem()
            ACTION_PREV -> p?.seekToPreviousMediaItem()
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

    private fun pushWidget(p: Player) {
        val md = p.mediaMetadata
        val title = md.title?.toString().orEmpty()
        val artist = md.artist?.toString().orEmpty()
        val art = md.artworkUri?.toString().orEmpty()
        val playing = p.isPlaying
        val queued = p.mediaItemCount > 0
        val ctx = applicationContext
        setQueued(ctx, queued)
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
                val bmp = if (art.isEmpty()) null else ArtLoader.load(art, 200)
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

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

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
        cast?.setSessionAvailabilityListener(null)
        session?.release()
        session = null
        exo?.release()
        cast?.release()
        exo = null
        cast = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "app.museio.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "app.museio.widget.NEXT"
        const val ACTION_PREV = "app.museio.widget.PREV"
        private const val CAST_WINDOW = 200
    }
}
