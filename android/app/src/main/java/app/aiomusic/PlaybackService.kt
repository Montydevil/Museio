package app.aiomusic

import android.content.Intent
import android.graphics.Bitmap
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var exo: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastArt = "\u0000"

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
        Output.attach(player)
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                pushWidget(p)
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
                if (playbackState == Player.STATE_ENDED) exo?.currentMediaItem?.let { note(it, true) }
            }
        })
        session = MediaSession.Builder(this, player).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = exo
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

    private fun pushWidget(p: Player) {
        val md = p.mediaMetadata
        val title = md.title?.toString().orEmpty()
        val artist = md.artist?.toString().orEmpty()
        val art = md.artworkUri?.toString().orEmpty()
        val playing = p.isPlaying
        val ctx = applicationContext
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
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        Output.detach()
        session?.run {
            player.release()
            release()
        }
        session = null
        exo = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "app.museio.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "app.museio.widget.NEXT"
        const val ACTION_PREV = "app.museio.widget.PREV"
    }
}
