package app.aiomusic

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.KeyEvent
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

class AutoPlayer(p: Player) : ForwardingPlayer(p) {
    private val subs = CopyOnWriteArraySet<Player.Listener>()

    override fun getAvailableCommands(): Player.Commands {
        val c = super.getAvailableCommands()
        if (!currentMediaItem?.mediaId.orEmpty().startsWith("pod:")) return c
        return c.buildUpon().removeAll(
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
        ).build()
    }

    override fun isCommandAvailable(command: Int): Boolean = getAvailableCommands().contains(command)

    override fun addListener(listener: Player.Listener) {
        subs.add(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        subs.remove(listener)
        super.removeListener(listener)
    }

    fun refresh() {
        val c = getAvailableCommands()
        subs.forEach { it.onAvailableCommandsChanged(c) }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
class AutoLibrary(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val seekBy: (Long) -> Unit,
) : MediaLibrarySession.Callback {
    private val store by lazy { Store(ctx) }
    private val main = Handler(Looper.getMainLooper())
    private val results = ConcurrentHashMap<String, List<MediaItem>>()

    @Volatile
    private var current: String? = null

    @Volatile
    private var screen: String = ROOT
    private var jc: Jelly? = null
    private var jKey = ""

    private class Hit(val t: TrackLite, val pl: String?)

    companion object {
        const val ROOT = "root"
        const val PLAYLISTS = "playlists"
        const val PODCASTS = "podcasts"
        const val PL = "pl:"
        const val PLT = "plt:"
        const val PLM = "plm:"
        const val MIX = "mix:"
        const val TRK = "trk:"
        const val PC = "pc:"
        const val PCE = "pce:"
        const val SEP = "\u001F"
        const val BACK10 = "app.museio.auto.BACK10"
        const val FWD10 = "app.museio.auto.FWD10"
        const val SHUFFLE = "app.museio.auto.SHUFFLE"
        const val REPEAT = "app.museio.auto.REPEAT"
        private const val MAX_ITEMS = 800
        private const val GRID = 2
        private const val LIST = 1
        private const val GROUP_DISCOVER = "Discover"
        private const val GROUP_MINE = "My playlists"
        private const val K_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val K_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val K_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val K_GROUP = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"
        private const val K_SEARCH = "android.media.browse.SEARCH_SUPPORTED"

        private val AA_KEYS = setOf(
            "1975b2f17177bc89a5dff31f9e64a6cae281a53dc1d1d59b1d147fe1c82afa00",
            "70811a3eacfd2e83e18da9bfede52df16ce91f2e69a44d21f18ab66991130771",
            "ac81142dab3cb535e555c31b1743d5ca4f7c796eb6f81036a38f4084ff16669d",
            "fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf",
        )

        private val ALLOWED: Map<String, Set<String>> = mapOf(
            "com.google.android.projection.gearhead" to AA_KEYS,
            "com.google.android.autosimulator" to setOf(
                "1975b2f17177bc89a5dff31f9e64a6cae281a53dc1d1d59b1d147fe1c82afa00",
            ),
            "com.google.android.googlequicksearchbox" to setOf(
                "1975b2f17177bc89a5dff31f9e64a6cae281a53dc1d1d59b1d147fe1c82afa00",
                "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83",
            ),
            "com.google.android.carassistant" to setOf(
                "17e28111062f97a860797a83705bf82c7cc02935566d4622bc4ecfee1bebf815",
                "74b6fbf710e8d90d44d340125889b42306a62c4379d0e5a66220e3a68abf90e2",
            ),
        )

        private val SYSTEM_PKGS = setOf(
            "android",
            "com.android.systemui",
            "com.android.bluetooth",
            "com.android.car.media",
        )

        fun podButtons(): ImmutableList<CommandButton> {
            Logs.va("Button layout set: podcast (back 10 s, forward 10 s)")
            return ImmutableList.of(
                CommandButton.Builder()
                    .setDisplayName("Back 10s")
                    .setIconResId(R.drawable.ic_auto_back10)
                    .setSessionCommand(SessionCommand(BACK10, Bundle.EMPTY))
                    .build(),
                CommandButton.Builder()
                    .setDisplayName("Forward 10s")
                    .setIconResId(R.drawable.ic_auto_fwd10)
                    .setSessionCommand(SessionCommand(FWD10, Bundle.EMPTY))
                    .build(),
            )
        }

        fun musicButtons(shuffleOn: Boolean, repeat: Int): ImmutableList<CommandButton> {
            Logs.va("Button layout set: music (shuffle=$shuffleOn, repeat=$repeat)")
            return ImmutableList.of(
                CommandButton.Builder()
                    .setDisplayName(if (shuffleOn) "Shuffle on" else "Shuffle off")
                    .setIconResId(if (shuffleOn) R.drawable.ic_auto_shuffle_on else R.drawable.ic_auto_shuffle_off)
                    .setSessionCommand(SessionCommand(SHUFFLE, Bundle.EMPTY))
                    .build(),
                CommandButton.Builder()
                    .setDisplayName(
                        when (repeat) {
                            Player.REPEAT_MODE_ONE -> "Repeat one"
                            Player.REPEAT_MODE_ALL -> "Repeat all"
                            else -> "Repeat off"
                        },
                    )
                    .setIconResId(
                        when (repeat) {
                            Player.REPEAT_MODE_ONE -> R.drawable.ic_auto_repeat_one
                            Player.REPEAT_MODE_ALL -> R.drawable.ic_auto_repeat_all
                            else -> R.drawable.ic_auto_repeat_off
                        },
                    )
                    .setSessionCommand(SessionCommand(REPEAT, Bundle.EMPTY))
                    .build(),
            )
        }
    }

    private fun kindOf(id: String) = when {
        id == ROOT -> "root"
        id == PLAYLISTS -> "playlists tab"
        id == PODCASTS -> "podcasts tab"
        id.startsWith(MIX) || id.startsWith(PLM) -> "discover list"
        id.startsWith(PLT) || id.startsWith(PL) -> "playlist"
        id.startsWith(PCE) -> "podcast episode"
        id.startsWith(PC) -> "podcast"
        id.startsWith(TRK) -> "track"
        else -> "other"
    }

    private fun isOwn(c: MediaSession.ControllerInfo) = c.uid == Process.myUid()

    private fun certDigests(pkg: String): Set<String> {
        val sigs = try {
            if (Build.VERSION.SDK_INT >= 28) {
                val si = ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                    ?: return emptySet()
                si.apkContentsSigners.toList()
            } else {
                @Suppress("DEPRECATION")
                val s = ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
                s?.toList().orEmpty()
            }
        } catch (e: Exception) {
            return emptySet()
        }
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { s -> md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    private fun isSystemApp(pkg: String): Boolean {
        if (pkg in SYSTEM_PKGS) return true
        return try {
            (ctx.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM) != 0
        } catch (e: Exception) {
            false
        }
    }

    private fun verdict(c: MediaSession.ControllerInfo): String? {
        if (isOwn(c)) return null
        val pkg = c.packageName
        val owned = ctx.packageManager.getPackagesForUid(c.uid)?.contains(pkg) == true
        if (!owned) return "the package name does not belong to the calling app"
        if (c.uid < Process.FIRST_APPLICATION_UID) return null
        val known = ALLOWED[pkg]
        if (known != null) {
            val digests = certDigests(pkg)
            if (digests.any { it in known }) return null
            val system = isSystemApp(pkg)
            if (system) {
                Logs.va("Accepted $pkg as a preinstalled app, certificate ${digests.joinToString(",")}")
                return null
            }
            return "certificate not recognised (found ${digests.size}: ${digests.joinToString(",")}; preinstalled=$system)"
        }
        val system = isSystemApp(pkg)
        if (c.isTrusted && system) return null
        return "unknown app (trusted=${c.isTrusted}, preinstalled=$system)"
    }

    private fun jelly(): Jelly? {
        if (store.server.isEmpty() || store.token.isEmpty() || store.userId.isEmpty()) return null
        val key = store.server + store.userId + store.token
        if (jc == null || key != jKey) {
            jc = Jelly(Login(store.server, store.userId, store.token, store.userName), store.deviceId, File(ctx.cacheDir, "browse"))
            jKey = key
        }
        return jc
    }

    private fun <T : Any> lib(block: suspend () -> LibraryResult<T>): ListenableFuture<LibraryResult<T>> {
        val f = SettableFuture.create<LibraryResult<T>>()
        scope.launch {
            try {
                f.set(block())
            } catch (e: CancellationException) {
                f.cancel(false)
            } catch (e: Exception) {
                Logs.w(Logs.AUTO, "Android Auto request failed: ${e.message}")
                f.set(LibraryResult.ofError<T>(LibraryResult.RESULT_ERROR_UNKNOWN))
            }
        }
        return f
    }

    private fun hints(browsable: Int, playable: Int, group: String? = null) = Bundle().apply {
        putInt(K_BROWSABLE, browsable)
        putInt(K_PLAYABLE, playable)
        if (group != null) putString(K_GROUP, group)
    }

    private fun folder(id: String, title: String, sub: String?, art: String?, type: Int, ex: Bundle?, tile: String? = null): MediaItem {
        val md = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(sub)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(type)
        val au = when {
            tile != null -> ArtProvider.tile(ctx, tile)
            !art.isNullOrEmpty() -> ArtProvider.uri(ctx, art)
            else -> null
        }
        if (au != null) md.setArtworkUri(au)
        if (ex != null) md.setExtras(ex)
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(md.build()).build()
    }

    private fun tabPlaylists() = folder(PLAYLISTS, "Playlists", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, hints(GRID, LIST))

    private fun tabPodcasts() = folder(PODCASTS, "Podcasts", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS, hints(GRID, LIST))

    private fun playlistFolder(p: PlaylistLite) =
        folder(PL + p.id, p.name, "${p.count} songs", p.cover, MediaMetadata.MEDIA_TYPE_PLAYLIST, hints(LIST, LIST, GROUP_MINE))

    private fun mixFolder(def: Pair<String, String>) =
        folder(def.first, def.second, null, null, MediaMetadata.MEDIA_TYPE_PLAYLIST, hints(LIST, LIST, GROUP_DISCOVER), def.second)

    private fun podcastFolder(p: Podcast) =
        folder(PC + p.feed, p.title, p.author, p.art, MediaMetadata.MEDIA_TYPE_PODCAST, hints(LIST, LIST))

    private fun trackItem(id: String, t: TrackLite): MediaItem {
        val md = MediaMetadata.Builder()
            .setTitle(t.title)
            .setArtist(t.artist)
            .setAlbumTitle(t.album)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        val au = if (t.cover.isNotEmpty()) ArtProvider.uri(ctx, t.cover) else null
        if (au != null) md.setArtworkUri(au)
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(md.build()).build()
    }

    private fun playable(t: TrackLite, j: Jelly, dl: Downloads): MediaItem {
        val file = dl.fileFor(t.id)
        val uri = if (file != null && file.exists()) Uri.fromFile(file).toString() else j.streamUrl(t.id, store.opus, store.kbps)
        val md = MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album)
        if (t.cover.isNotEmpty()) md.setArtworkUri(Uri.parse(t.cover))
        return MediaItem.Builder().setMediaId(t.id).setUri(uri).setMediaMetadata(md.build()).build()
    }

    private fun episodeBrowse(p: Podcast, e: Episode): MediaItem {
        val md = MediaMetadata.Builder()
            .setTitle(e.title)
            .setArtist(p.title)
            .setSubtitle(e.date)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST)
        val art = if (e.art.isNotBlank()) e.art else p.art
        val au = if (art.isNotBlank()) ArtProvider.uri(ctx, art) else null
        if (au != null) md.setArtworkUri(au)
        return MediaItem.Builder().setMediaId(PCE + p.feed + SEP + e.id).setMediaMetadata(md.build()).build()
    }

    private fun episodePlayable(p: Podcast, e: Episode): MediaItem {
        val md = MediaMetadata.Builder()
            .setTitle(e.title)
            .setArtist(p.title)
            .setAlbumTitle(p.title)
            .setExtras(Bundle().apply {
                putString("feed", p.feed)
                putString("art", p.art)
                putString("author", p.author)
            })
        if (e.art.isNotBlank()) md.setArtworkUri(Uri.parse(e.art))
        return MediaItem.Builder().setMediaId(e.id).setUri(PodcastDownloads.uriFor(ctx, e)).setMediaMetadata(md.build()).build()
    }

    private fun slice(all: List<MediaItem>, page: Int, size: Int): ImmutableList<MediaItem> {
        val n = if (size in 1..MAX_ITEMS) size else MAX_ITEMS
        val from = (page.toLong() * n).coerceAtMost(all.size.toLong()).toInt()
        return ImmutableList.copyOf(all.subList(from, minOf(all.size, from + n)))
    }

    private suspend fun playlists(): List<PlaylistLite> {
        val j = jelly() ?: return emptyList()
        val cached = j.cachedPlaylists()
        if (store.offline) return cached.orEmpty()
        return try {
            j.playlists()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cached ?: throw e
        }
    }

    private suspend fun visiblePlaylists(): List<PlaylistLite> {
        val hidden = HiddenPlaylists.ids(ctx, store.userId)
        return playlists().filter { it.id !in hidden }
    }

    private fun mixDefs(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        out.add(Pair(MIX + "reco", "Recommended Mix"))
        out.add(Pair(MIX + "global", "Trending Global"))
        for (code in LocalPrefs.countries(ctx)) {
            out.add(Pair(MIX + "c_" + code.lowercase(), "Trending " + code.uppercase()))
        }
        return out
    }

    private fun today(): Long = System.currentTimeMillis() / 86_400_000L

    private fun localTracks(dl: Downloads): List<TrackLite> =
        dl.albums.mapNotNull { dl.asFull(it.info.id) }.flatMap { f ->
            f.tracks.filter { dl.files.containsKey(it.id) }.map { t ->
                TrackLite(t.id, t.title, t.artist, f.info.title, f.info.id, f.info.cover, t.lengthMs, emptyList(), emptyList())
            }
        }

    private suspend fun recommendedTracks(): List<TrackLite> {
        val key = "reco_" + LocalPrefs.user(ctx)
        val day = today()
        val heard = Taste.load(ctx).values
        val saved = LocalPrefs.ids(ctx, key, day)
        if (store.offline) {
            val local = localTracks(Downloads(ctx))
            val byId = local.associateBy { it.id }
            val fromSaved = saved?.mapNotNull { byId[it] }.orEmpty()
            return if (fromSaved.size >= 5) fromSaved else Recommender.offline(local, heard, day)
        }
        val j = jelly() ?: return emptyList()
        var list = if (saved != null) Recommender.byIds(j, saved) else emptyList()
        if (list.size < 5) {
            list = Recommender.online(j, heard, day)
            LocalPrefs.saveIds(ctx, key, day, list.map { it.id })
        }
        return list
    }

    private suspend fun trendTracks(key: String): List<TrackLite> {
        val day = today()
        var saved = LocalPrefs.chart(ctx, key)
        val old = saved
        val stale = old == null || old.entries.isEmpty() || System.currentTimeMillis() - old.at > 20 * 3_600_000L
        if (!store.offline && stale) {
            val fresh = if (key == "global") Charts.global() else Charts.country(key.removePrefix("c_"))
            LocalPrefs.saveChart(ctx, key, fresh)
            LocalPrefs.clearIds(ctx, "m_$key")
            saved = LocalPrefs.chart(ctx, key)
        }
        val entries = saved?.entries
        if (entries.isNullOrEmpty()) return emptyList()
        if (store.offline) return Charts.matchLocal(entries, localTracks(Downloads(ctx)))
        val j = jelly() ?: return emptyList()
        val ids = LocalPrefs.ids(ctx, "m_$key", day)
        if (!ids.isNullOrEmpty()) return Recommender.byIds(j, ids)
        val m = Charts.matchLibrary(j, entries)
        if (m.isNotEmpty()) LocalPrefs.saveIds(ctx, "m_$key", day, m.map { it.id })
        return m
    }

    private suspend fun mixTracks(id: String): List<TrackLite> {
        val k = id.removePrefix(MIX)
        return if (k == "reco") recommendedTracks() else trendTracks(k)
    }

    private suspend fun tracksOf(id: String): List<TrackLite> {
        val j = jelly() ?: return emptyList()
        if (!store.offline) return j.playlistTracks(id)
        val dl = Downloads(ctx)
        return j.cachedPlaylist(id).orEmpty().filter { dl.isDownloaded(it.id) }
    }

    private suspend fun episodeList(feed: String): List<MediaItem> {
        PodcastStore.load(ctx)
        val p = PodcastStore.subs.firstOrNull { it.feed == feed } ?: return emptyList()
        return PodcastApi.episodes(feed, p.art).map { episodeBrowse(p, it) }
    }

    private fun hit(t: TrackLite, n: String) =
        t.title.lowercase().contains(n) || t.artist.lowercase().contains(n) || t.album.lowercase().contains(n)

    private suspend fun findTracks(q: String): List<Hit> {
        val n = q.trim().lowercase()
        val out = ArrayList<Hit>()
        val seen = HashSet<String>()
        val cur = current
        if (cur != null) {
            runCatching { tracksOf(cur) }.getOrDefault(emptyList()).filter { hit(it, n) }.forEach {
                if (seen.add(it.id)) out.add(Hit(it, cur))
            }
        }
        val j = jelly()
        if (j != null && !store.offline) {
            runCatching { j.tracksQuery("SearchTerm=${enc(q.trim())}&Limit=40") }.getOrDefault(emptyList()).forEach {
                if (seen.add(it.id)) out.add(Hit(it, null))
            }
        }
        return out
    }

    private suspend fun search(q: String): List<MediaItem> {
        val n = q.trim().lowercase()
        val scr = screen
        val out = ArrayList<MediaItem>()
        when {
            scr.startsWith(MIX) -> {
                mixTracks(scr).filter { hit(it, n) }.forEach { out.add(trackItem(PLM + scr + SEP + it.id, it)) }
            }
            scr.startsWith(PL) -> {
                val id = scr.removePrefix(PL)
                tracksOf(id).filter { hit(it, n) }.forEach { out.add(trackItem(PLT + id + SEP + it.id, it)) }
            }
            scr.startsWith(PC) -> {
                episodeList(scr.removePrefix(PC))
                    .filter { it.mediaMetadata.title?.toString().orEmpty().lowercase().contains(n) }
                    .forEach { out.add(it) }
            }
            scr == PLAYLISTS -> {
                mixDefs().filter { it.second.lowercase().contains(n) }.forEach { out.add(mixFolder(it)) }
                visiblePlaylists().filter { it.name.lowercase().contains(n) }.forEach { out.add(playlistFolder(it)) }
            }
            scr == PODCASTS -> {
                PodcastStore.load(ctx)
                PodcastStore.subs
                    .filter { it.title.lowercase().contains(n) || it.author.lowercase().contains(n) }
                    .forEach { out.add(podcastFolder(it)) }
            }
            else -> {
                for (h in findTracks(q)) {
                    out.add(trackItem(if (h.pl != null) PLT + h.pl + SEP + h.t.id else TRK + h.t.id, h.t))
                }
                mixDefs().filter { it.second.lowercase().contains(n) }.forEach { out.add(mixFolder(it)) }
                runCatching { visiblePlaylists() }.getOrDefault(emptyList())
                    .filter { it.name.lowercase().contains(n) }
                    .forEach { out.add(playlistFolder(it)) }
                PodcastStore.load(ctx)
                PodcastStore.subs
                    .filter { it.title.lowercase().contains(n) || it.author.lowercase().contains(n) }
                    .forEach { out.add(podcastFolder(it)) }
            }
        }
        return out
    }

    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
        val why = verdict(controller)
        if (why != null) {
            Logs.w(Logs.AUTO, "Refused a media connection from ${controller.packageName}: $why")
            return MediaSession.ConnectionResult.reject()
        }
        Logs.va("Connection accepted from ${controller.packageName}")
        val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
            .add(SessionCommand(BACK10, Bundle.EMPTY))
            .add(SessionCommand(FWD10, Bundle.EMPTY))
            .add(SessionCommand(SHUFFLE, Bundle.EMPTY))
            .add(SessionCommand(REPEAT, Bundle.EMPTY))
            .build()
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(cmds).build()
    }

    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent,
    ): Boolean {
        val ev: KeyEvent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }
        if (ev == null || ev.action != KeyEvent.ACTION_DOWN) return false
        if (!session.player.currentMediaItem?.mediaId.orEmpty().startsWith("pod:")) return false
        return when (ev.keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> {
                Logs.va("Media key during podcast: forward 10 s")
                seekBy(10_000L)
                true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> {
                Logs.va("Media key during podcast: back 10 s")
                seekBy(-10_000L)
                true
            }
            else -> false
        }
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        val p = session.player
        Logs.va("Button command from ${controller.packageName}: ${customCommand.customAction.substringAfterLast('.')}")
        when (customCommand.customAction) {
            BACK10 -> seekBy(-10_000L)
            FWD10 -> seekBy(10_000L)
            SHUFFLE -> p.shuffleModeEnabled = !p.shuffleModeEnabled
            REPEAT -> p.repeatMode = when (p.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        Logs.va("Library root requested by ${browser.packageName}")
        val root = folder(ROOT, "Museio", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, null)
        val ex = Bundle().apply {
            putBoolean(K_SUPPORTED, true)
            putBoolean(K_SEARCH, true)
            putInt(K_BROWSABLE, GRID)
            putInt(K_PLAYABLE, LIST)
        }
        return Futures.immediateFuture(LibraryResult.ofItem(root, LibraryParams.Builder().setExtras(ex).build()))
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val item = when (mediaId) {
            ROOT -> folder(ROOT, "Museio", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, null)
            PLAYLISTS -> tabPlaylists()
            PODCASTS -> tabPodcasts()
            else -> null
        }
        return Futures.immediateFuture(
            if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError<MediaItem>(LibraryResult.RESULT_ERROR_NOT_SUPPORTED),
        )
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = lib {
        screen = parentId
        val t0 = System.currentTimeMillis()
        val all: List<MediaItem> = when {
            parentId == ROOT -> {
                current = null
                listOf(tabPlaylists(), tabPodcasts())
            }
            parentId == PLAYLISTS -> {
                current = null
                val mine = visiblePlaylists().map { playlistFolder(it) }
                mixDefs().map { mixFolder(it) } + mine
            }
            parentId == PODCASTS -> {
                current = null
                PodcastStore.load(ctx)
                val subs = PodcastStore.subs.toList()
                Logs.va("Podcasts: ${subs.size} subscribed, ${subs.count { it.art.isNotBlank() }} with artwork")
                subs.map { podcastFolder(it) }
            }
            parentId.startsWith(MIX) -> {
                current = null
                mixTracks(parentId).map { trackItem(PLM + parentId + SEP + it.id, it) }
            }
            parentId.startsWith(PL) -> {
                val id = parentId.removePrefix(PL)
                current = id
                tracksOf(id).map { trackItem(PLT + id + SEP + it.id, it) }
            }
            parentId.startsWith(PC) -> {
                current = null
                episodeList(parentId.removePrefix(PC))
            }
            else -> emptyList()
        }
        Logs.va("Browse ${kindOf(parentId)}: ${all.size} items in ${System.currentTimeMillis() - t0} ms")
        ArtProvider.prefetch(ctx, all.take(80).map { it.mediaMetadata.artworkUri })
        LibraryResult.ofItemList(slice(all, page, pageSize), params)
    }

    private fun searchKey(q: String) = screen + SEP + q

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> {
        val key = searchKey(query)
        val where = kindOf(screen)
        scope.launch {
            val t0 = System.currentTimeMillis()
            val r = try {
                search(query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(Logs.AUTO, "Search failed: ${e.message}")
                emptyList()
            }
            Logs.va("Search in $where: ${r.size} results in ${System.currentTimeMillis() - t0} ms")
            if (results.size > 5) results.clear()
            results[key] = r
            main.post { session.notifySearchResultChanged(browser, query, r.size, params) }
        }
        return Futures.immediateFuture(LibraryResult.ofVoid())
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = lib {
        val r = results[searchKey(query)] ?: search(query)
        LibraryResult.ofItemList(slice(r, page, pageSize), params)
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> {
        if (isOwn(controller)) return Futures.immediateFuture(mediaItems)
        Logs.va("Add items request from ${controller.packageName}")
        val f = SettableFuture.create<MutableList<MediaItem>>()
        scope.launch {
            try {
                f.set(resolve(mediaItems, 0).mediaItems.toMutableList())
            } catch (e: CancellationException) {
                f.cancel(false)
            } catch (e: Exception) {
                Logs.w(Logs.AUTO, "Could not add items: ${e.message}")
                f.setException(e)
            }
        }
        return f
    }

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        if (isOwn(controller) && mediaItems.all { it.localConfiguration != null }) {
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs))
        }
        Logs.va("Play request from ${controller.packageName}")
        val f = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
        scope.launch {
            try {
                f.set(resolve(mediaItems, startIndex))
            } catch (e: CancellationException) {
                f.cancel(false)
            } catch (e: Exception) {
                Logs.w(Logs.AUTO, "Could not start playback: ${e.message}")
                f.setException(e)
            }
        }
        return f
    }

    private suspend fun resolve(items: List<MediaItem>, startIndex: Int): MediaSession.MediaItemsWithStartPosition {
        val first = items[startIndex.coerceIn(0, items.size - 1)]
        val id = first.mediaId
        if (id.startsWith(PCE)) {
            val parts = id.removePrefix(PCE).split(SEP, limit = 2)
            val feed = parts[0]
            val epId = parts.getOrElse(1) { "" }
            PodcastStore.load(ctx)
            val p = PodcastStore.subs.firstOrNull { it.feed == feed } ?: throw IllegalStateException("Not a subscribed podcast")
            val ep = PodcastApi.episodes(feed, p.art).firstOrNull { it.id == epId } ?: throw IllegalStateException("Episode not found")
            val saved = if (PodcastStore.isPlayed(epId)) 0L else PodcastStore.progress[epId]?.first ?: 0L
            Logs.va("Resolved podcast episode, resuming at ${saved / 1000} s")
            return MediaSession.MediaItemsWithStartPosition(listOf(episodePlayable(p, ep)), 0, saved)
        }
        val j = jelly() ?: throw IllegalStateException("Not signed in")
        val q = first.requestMetadata.searchQuery
        var idx = 0
        val tracks: List<TrackLite>
        when {
            id.startsWith(PLM) -> {
                val parts = id.removePrefix(PLM).split(SEP, limit = 2)
                tracks = mixTracks(parts[0])
                idx = tracks.indexOfFirst { it.id == parts.getOrElse(1) { "" } }.coerceAtLeast(0)
            }
            id.startsWith(MIX) -> tracks = mixTracks(id)
            id.startsWith(PLT) -> {
                val parts = id.removePrefix(PLT).split(SEP, limit = 2)
                tracks = tracksOf(parts[0])
                idx = tracks.indexOfFirst { it.id == parts.getOrElse(1) { "" } }.coerceAtLeast(0)
            }
            id.startsWith(TRK) -> tracks = j.tracksQuery("Ids=${enc(id.removePrefix(TRK))}")
            id.startsWith(PL) -> tracks = tracksOf(id.removePrefix(PL))
            q != null -> tracks = if (q.isBlank()) {
                playlists().firstOrNull()?.let { tracksOf(it.id) }.orEmpty()
            } else {
                findTracks(q).map { it.t }.take(50)
            }
            else -> throw UnsupportedOperationException(id)
        }
        if (tracks.isEmpty()) throw IllegalStateException("Nothing to play")
        val what = if (kindOf(id) == "other" && q != null) "voice search" else kindOf(id)
        Logs.va("Resolved $what: ${tracks.size} tracks, starting at ${idx + 1}")
        val dl = Downloads(ctx)
        return MediaSession.MediaItemsWithStartPosition(tracks.map { playable(it, j, dl) }, idx, C.TIME_UNSET)
    }
}
