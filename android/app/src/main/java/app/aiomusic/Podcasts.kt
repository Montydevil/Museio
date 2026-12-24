package app.aiomusic

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Xml
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class Podcast(val feed: String, val title: String, val author: String, val art: String)

data class Episode(val id: String, val title: String, val audio: String, val date: String, val ms: Long?, val art: String, val desc: String = "")

object PodcastNav {
    var active by mutableStateOf(false)
    var current by mutableStateOf<Podcast?>(null)
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Podcast>>(emptyList())
    private var viaSearch = false

    fun showSearch() {
        current = null
        viaSearch = false
        active = true
    }

    fun open(p: Podcast, fromSearch: Boolean) {
        current = p
        viaSearch = fromSearch
        active = true
    }

    fun close() {
        if (current != null && viaSearch) {
            current = null
            viaSearch = false
        } else {
            reset()
        }
    }

    fun reset() {
        current = null
        viaSearch = false
        active = false
    }
}

object PodcastStore {
    val subs = mutableStateListOf<Podcast>()
    val played = mutableStateMapOf<String, Boolean>()
    private var loaded = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("museio_podcasts", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        loadProgress(ctx)
        try {
            val arr = JSONArray(prefs(ctx).getString("subs", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                subs.add(Podcast(o.getString("feed"), o.optString("title"), o.optString("author"), o.optString("art")))
            }
        } catch (e: Exception) {
            Logs.w("podcasts", "Could not read subscriptions: ${e.message}")
        }
        try {
            val pl = JSONArray(prefs(ctx).getString("played", "[]"))
            for (i in 0 until pl.length()) played[pl.getString(i)] = true
        } catch (e: Exception) {
            Logs.w("podcasts", "Could not read played episodes: ${e.message}")
        }
    }

    fun persist(ctx: Context) {
        val arr = JSONArray()
        for (p in subs) {
            arr.put(JSONObject().put("feed", p.feed).put("title", p.title).put("author", p.author).put("art", p.art))
        }
        prefs(ctx).edit().putString("subs", arr.toString()).apply()
    }

    val progress = mutableStateMapOf<String, Pair<Long, Long>>()

    private fun loadProgress(ctx: Context) {
        try {
            val o = JSONObject(prefs(ctx).getString("progress", "{}"))
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                progress[k] = Pair(a.getLong(0), a.getLong(1))
            }
        } catch (e: Exception) {
            Logs.w("podcasts", "Could not read episode progress: ${e.message}")
        }
    }

    private fun writeProgress(ctx: Context) {
        val o = JSONObject()
        for ((k, v) in progress) o.put(k, JSONArray().put(v.first).put(v.second))
        prefs(ctx).edit().putString("progress", o.toString()).apply()
    }

    fun clearProgress(ctx: Context, id: String) {
        if (progress.remove(id) != null) writeProgress(ctx)
    }

    fun saveProgress(ctx: Context, id: String, pos: Long, dur: Long) {
        progress[id] = Pair(pos, dur)
        writeProgress(ctx)
    }

    fun isSub(feed: String): Boolean = subs.any { it.feed == feed }

    fun isPlayed(id: String): Boolean = played[id] == true

    fun markPlayed(ctx: Context, id: String) {
        if (played[id] == true) {
            if (progress.remove(id) != null) writeProgress(ctx)
            return
        }
        played[id] = true
        prefs(ctx).edit().putString("played", JSONArray(played.keys.toList()).toString()).apply()
    }

    fun add(ctx: Context, p: Podcast) {
        if (isSub(p.feed)) return
        subs.add(p)
        persist(ctx)
    }

    fun remove(ctx: Context, feed: String) {
        subs.removeAll { it.feed == feed }
        persist(ctx)
    }
}

object PodcastApi {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun secure(u: String): String = if (u.startsWith("http://")) "https://" + u.removePrefix("http://") else u

    private fun get(url: String): String {
        val req = Request.Builder().url(secure(url)).header("User-Agent", "Museio").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body?.string().orEmpty()
        }
    }

    suspend fun search(q: String): List<Podcast> = withContext(Dispatchers.IO) {
        val url = "https://itunes.apple.com/search?media=podcast&entity=podcast&limit=25&term=" + URLEncoder.encode(q, "UTF-8")
        val arr = JSONObject(get(url)).optJSONArray("results") ?: return@withContext emptyList<Podcast>()
        (0 until arr.length()).mapNotNull {
            val o = arr.getJSONObject(it)
            val feed = o.optString("feedUrl")
            if (feed.isBlank()) null
            else Podcast(secure(feed), o.optString("collectionName"), o.optString("artistName"), o.optString("artworkUrl600").ifBlank { o.optString("artworkUrl100") })
        }.distinctBy { it.feed }
    }

    private fun parseDur(s: String): Long? {
        if (s.isBlank()) return null
        var sec = 0L
        for (part in s.split(":")) {
            val n = part.trim().toLongOrNull() ?: return null
            sec = sec * 60 + n
        }
        return sec * 1000
    }

    private fun fmtDate(s: String): String = try {
        val d = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", java.util.Locale.US).parse(s)
        if (d == null) s else java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(d)
    } catch (e: Exception) {
        s.take(16)
    }

    private fun clean(html: String): String {
        if (html.isBlank()) return ""
        val t = android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_COMPACT).toString()
        val sb = StringBuilder()
        for (ch in t) {
            if (ch.isWhitespace()) {
                if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
            } else {
                sb.append(ch)
            }
        }
        return sb.toString().trim().take(1500)
    }

    suspend fun episodes(feed: String, fallbackArt: String): List<Episode> = withContext(Dispatchers.IO) {
        val xml = get(feed)
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(StringReader(xml))
        val out = ArrayList<Episode>()
        var inItem = false
        var title = ""
        var audio = ""
        var guid = ""
        var date = ""
        var dur = ""
        var art = ""
        var desc = ""
        var chanArt = fallbackArt
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT && out.size < 300) {
            if (ev == XmlPullParser.START_TAG) {
                val n = p.name
                if (n == "item") {
                    inItem = true
                    title = ""
                    audio = ""
                    guid = ""
                    date = ""
                    dur = ""
                    art = ""
                    desc = ""
                } else if (inItem && n == "title") {
                    title = p.nextText().trim()
                } else if (inItem && n == "guid") {
                    guid = p.nextText().trim()
                } else if (inItem && n == "pubDate") {
                    date = p.nextText().trim()
                } else if (inItem && (n == "description" || n == "itunes:summary" || n == "content:encoded")) {
                    val t = p.nextText()
                    if (n == "description" || desc.isBlank()) desc = t
                } else if (inItem && n == "itunes:duration") {
                    dur = p.nextText().trim()
                } else if (inItem && n == "enclosure") {
                    audio = p.getAttributeValue(null, "url").orEmpty()
                } else if (n == "itunes:image") {
                    val h = p.getAttributeValue(null, "href").orEmpty()
                    if (inItem) art = h else if (h.isNotBlank()) chanArt = h
                }
            } else if (ev == XmlPullParser.END_TAG && p.name == "item") {
                inItem = false
                if (audio.isNotBlank()) {
                    out.add(Episode("pod:" + guid.ifBlank { audio }, title.ifBlank { "Episode" }, secure(audio), fmtDate(date), parseDur(dur), art.ifBlank { chanArt }, clean(desc)))
                }
            }
            ev = p.next()
        }
        out
    }
}

@Composable
private fun Cover(url: String, size: Dp) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

@Composable
fun PodcastSearchRow(p: Podcast, fromSearch: Boolean = false) {
    val ctx = LocalContext.current
    remember { PodcastStore.load(ctx) }
    var menu by remember { mutableStateOf(false) }
    val onHome = PodcastStore.isSub(p.feed)
    Row(
        Modifier.fillMaxWidth().clickable { PodcastNav.open(p, fromSearch) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(p.art, 56.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(p.author, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.MoreVert, "More options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(if (onHome) "Remove from home" else "Add to home") },
                    onClick = {
                        menu = false
                        if (onHome) PodcastStore.remove(ctx, p.feed) else PodcastStore.add(ctx, p)
                    },
                )
            }
        }
    }
}

@Composable
fun PodcastsRow() {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val slop = LocalViewConfiguration.current.touchSlop
    remember { PodcastStore.load(ctx) }
    val state = rememberLazyListState()
    val order = PodcastStore.subs
    var dragId by remember { mutableStateOf<String?>(null) }
    var active by remember { mutableStateOf(false) }
    var moved by remember { mutableStateOf(false) }
    var dragTotal by remember { mutableFloatStateOf(0f) }
    var dragScreenX by remember { mutableFloatStateOf(0f) }
    var settle by remember { mutableStateOf<Job?>(null) }

    fun checkSwap() {
        val id = dragId ?: return
        if (!moved) return
        val from = order.indexOfFirst { it.feed == id }
        if (from < 0) return
        val info = state.layoutInfo
        val cur = info.visibleItemsInfo.firstOrNull { it.key == id } ?: return
        val center = dragScreenX + cur.size / 2f

        val target = info.visibleItemsInfo.firstOrNull { item ->
            if (item.key == id) return@firstOrNull false
            val to = order.indexOfFirst { it.feed == item.key }
            if (to < 0) return@firstOrNull false
            val targetCenter = item.offset + item.size / 2f
            (to > from && center > targetCenter) || (to < from && center < targetCenter)
        } ?: return

        val to = order.indexOfFirst { it.feed == target.key }
        if (to < 0 || from == to) return
        order.add(to, order.removeAt(from))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun finish() {
        val id = dragId ?: return
        active = false
        if (moved) PodcastStore.persist(ctx)
        val info = state.layoutInfo
        val cur = info.visibleItemsInfo.firstOrNull { it.key == id }
        val targetScreenX = cur?.offset?.toFloat() ?: dragScreenX
        settle = scope.launch {
            animate(
                initialValue = dragScreenX,
                targetValue = targetScreenX,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
            ) { v, _ -> dragScreenX = v }
            dragId = null
            moved = false
        }
    }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val minSpeed = 8f
        val maxSpeed = 52f
        while (isActive && active) {
            withFrameNanos { }
            val id = dragId ?: continue
            if (!moved) continue
            val info = state.layoutInfo
            val cur = info.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val zone = cur.size * 0.75f
            val vStart = info.viewportStartOffset.toFloat()
            val vEnd = info.viewportEndOffset.toFloat()

            val leftMargin = dragScreenX - vStart
            val rightMargin = vEnd - (dragScreenX + cur.size)

            val step = when {
                leftMargin < zone -> {
                    val ratio = ((zone - leftMargin) / zone).coerceIn(0f, 1f)
                    -(minSpeed + (maxSpeed - minSpeed) * (ratio * ratio))
                }
                rightMargin < zone -> {
                    val ratio = ((zone - rightMargin) / zone).coerceIn(0f, 1f)
                    minSpeed + (maxSpeed - minSpeed) * (ratio * ratio)
                }
                else -> 0f
            }

            if (step != 0f) {
                state.scrollBy(step)
                checkSwap()
            }
        }
    }

    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(order.toList(), key = { it.feed }) { p ->
            val dragging = dragId == p.feed
            val scale by animateFloatAsState(
                targetValue = if (dragging && active) 1.06f else 1f,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
                label = "podDragScale",
            )
            val place = if (dragging) Modifier else Modifier.animateItem(
                fadeInSpec = null,
                fadeOutSpec = null,
                placementSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
            )
            Box(
                Modifier
                    .then(place)
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        val curOffset = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == p.feed }?.offset?.toFloat() ?: 0f
                        translationX = if (dragging) (dragScreenX - curOffset) else 0f
                        scaleX = scale
                        scaleY = scale
                    }
                    .pointerInput(p.feed) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                settle?.cancel()
                                dragId = p.feed
                                moved = false
                                dragTotal = 0f
                                val initial = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == p.feed }?.offset?.toFloat() ?: 0f
                                dragScreenX = initial
                                active = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDragEnd = { finish() },
                            onDragCancel = { finish() },
                            onDrag = { change, amount ->
                                change.consume()
                                dragTotal += amount.x
                                if (!moved && kotlin.math.abs(dragTotal) >= slop) moved = true
                                if (moved) {
                                    val info = state.layoutInfo
                                    val itemSize = info.visibleItemsInfo.firstOrNull { it.key == p.feed }?.size?.toFloat() ?: 400f
                                    val minX = info.viewportStartOffset.toFloat()
                                    val maxX = (info.viewportEndOffset - itemSize).coerceAtLeast(minX)
                                    dragScreenX = (dragScreenX + amount.x).coerceIn(minX, maxX)
                                    checkSwap()
                                }
                            },
                        )
                    },
            ) {
                Column(Modifier.width(140.dp).clickable { if (dragId == null) PodcastNav.open(p, false) }) {
                    Cover(p.art, 140.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(p.author, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item(key = "find") {
            Box(
                Modifier.size(140.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { PodcastNav.showSearch() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Add, "Find podcasts", tint = acc, modifier = Modifier.size(36.dp))
            }
        }
    }
}

@Composable
fun PodcastScreen(vm: MainVM) {
    val cur = PodcastNav.current
    if (cur != null) PodcastShow(vm, cur) else PodcastSearch()
}

@Composable
private fun PodcastSearch() {
    val ctx = LocalContext.current
    remember { PodcastStore.load(ctx) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun doSearch() {
        val t = PodcastNav.query.trim()
        if (t.isEmpty() || busy) return
        busy = true
        msg = ""
        scope.launch {
            try {
                PodcastNav.results = PodcastApi.search(t)
                if (PodcastNav.results.isEmpty()) msg = "No podcasts found"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("podcasts", "Search failed: ${e.message}")
                msg = "Could not search: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    val shown = if (PodcastNav.results.isNotEmpty()) PodcastNav.results else PodcastStore.subs.toList()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { PodcastNav.close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = acc) }
            Text("Podcasts", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedTextField(
            value = PodcastNav.query, onValueChange = { PodcastNav.query = it },
            placeholder = { Text("Search podcasts") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { doSearch() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (busy) Text("Searching...", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        if (PodcastNav.results.isEmpty() && PodcastStore.subs.isNotEmpty()) {
            Text("Your podcasts", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.feed }) { p -> PodcastSearchRow(p, true) }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PodcastShow(vm: MainVM, p: Podcast) {
    val ctx = LocalContext.current
    var eps by remember(p.feed) { mutableStateOf<List<Episode>>(emptyList()) }
    var loading by remember(p.feed) { mutableStateOf(true) }
    var err by remember(p.feed) { mutableStateOf("") }
    LaunchedEffect(p.feed) {
        loading = true
        err = ""
        try {
            eps = PodcastApi.episodes(p.feed, p.art)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("podcasts", "Could not load ${p.title}: ${e.message}")
            err = "Could not load episodes: ${e.message}"
        }
        loading = false
    }
    remember { PodcastStore.load(ctx) }
    val subbed = PodcastStore.isSub(p.feed)
    var menuFor by remember { mutableStateOf<Episode?>(null) }
    menuFor?.let { ep -> PodcastEpisodeMenu(vm, p, ep) { menuFor = null } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { PodcastNav.close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = acc) }
            Text(p.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(p.art, 96.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(p.author, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (subbed) {
                    OutlinedButton(onClick = { PodcastStore.remove(ctx, p.feed) }) { Text("On Home") }
                } else {
                    Button(
                        onClick = { PodcastStore.add(ctx, p) },
                        colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
                    ) { Text("Add to home") }
                }
            }
        }
        if (loading) Text("Loading episodes...", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(eps) { e ->
                val on = vm.nowId == e.id
                val played = PodcastStore.isPlayed(e.id)
                Column(
                    Modifier.fillMaxWidth().combinedClickable(onLongClick = { menuFor = e }) {
                        val md = MediaMetadata.Builder().setTitle(e.title).setArtist(p.title).setAlbumTitle(p.title)
                            .setExtras(Bundle().apply { putString("feed", p.feed); putString("art", p.art); putString("author", p.author) })
                        if (e.art.isNotBlank()) md.setArtworkUri(Uri.parse(e.art))
                        val item = MediaItem.Builder().setMediaId(e.id).setUri(PodcastDownloads.uriFor(ctx, e)).setMediaMetadata(md.build()).build()
                        vm.playMediaItems(listOf(item), 0)
                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            e.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (on) acc else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (played) {
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Filled.Check, "Played", tint = acc, modifier = Modifier.size(20.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (played) {
                            Text(
                                "Played", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = acc,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(acc.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            listOf(e.date, fmt(e.ms), if (PodcastDownloads.has(ctx, e)) "Downloaded" else "").filter { it.isNotBlank() }.joinToString("  -  "),
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val prog = PodcastStore.progress[e.id]
                    if (prog != null && prog.second > 0L) {
                        LinearProgressIndicator(
                            progress = { (prog.first.toFloat() / prog.second).coerceIn(0f, 1f) },
                            color = acc,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp),
                        )
                    }
                    if (e.desc.isNotBlank()) {
                        var more by remember(e.id) { mutableStateOf(false) }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            e.desc, fontSize = 13.sp, lineHeight = 18.sp,
                            maxLines = if (more) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        )
                        if (e.desc.length > 140) {
                            Text(
                                if (more) "Show less" else "Read more", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = acc,
                                modifier = Modifier.clickable { more = !more }.padding(vertical = 4.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(start = 16.dp))
            }
        }
    }
}
