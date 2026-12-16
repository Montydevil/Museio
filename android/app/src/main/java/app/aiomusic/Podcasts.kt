package app.aiomusic

import android.content.Context
import android.net.Uri
import android.util.Xml
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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

data class Episode(val id: String, val title: String, val audio: String, val date: String, val ms: Long?, val art: String)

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
    private var loaded = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("museio_podcasts", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val arr = JSONArray(prefs(ctx).getString("subs", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                subs.add(Podcast(o.getString("feed"), o.optString("title"), o.optString("author"), o.optString("art")))
            }
        } catch (e: Exception) {
            Logs.w("podcasts", "Could not read subscriptions: ${e.message}")
        }
    }

    private fun save(ctx: Context) {
        val arr = JSONArray()
        for (p in subs) {
            arr.put(JSONObject().put("feed", p.feed).put("title", p.title).put("author", p.author).put("art", p.art))
        }
        prefs(ctx).edit().putString("subs", arr.toString()).apply()
    }

    fun isSub(feed: String): Boolean = subs.any { it.feed == feed }

    fun add(ctx: Context, p: Podcast) {
        if (isSub(p.feed)) return
        subs.add(p)
        save(ctx)
    }

    fun remove(ctx: Context, feed: String) {
        subs.removeAll { it.feed == feed }
        save(ctx)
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
        }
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
                } else if (inItem && n == "title") {
                    title = p.nextText().trim()
                } else if (inItem && n == "guid") {
                    guid = p.nextText().trim()
                } else if (inItem && n == "pubDate") {
                    date = p.nextText().trim()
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
                    out.add(Episode("pod:" + guid.ifBlank { audio }, title.ifBlank { "Episode" }, secure(audio), fmtDate(date), parseDur(dur), art.ifBlank { chanArt }))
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
fun PodcastsRow() {
    val ctx = LocalContext.current
    remember { PodcastStore.load(ctx) }
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(PodcastStore.subs.toList(), key = { it.feed }) { p ->
            Column(Modifier.width(140.dp).clickable { PodcastNav.open(p, false) }) {
                Cover(p.art, 140.dp)
                Spacer(Modifier.height(6.dp))
                Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(p.author, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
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
            items(shown, key = { it.feed }) { p ->
                val subbed = PodcastStore.isSub(p.feed)
                Row(
                    Modifier.fillMaxWidth().clickable { PodcastNav.open(p, true) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(p.art, 56.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(p.author, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { if (subbed) PodcastStore.remove(ctx, p.feed) else PodcastStore.add(ctx, p) }) {
                        Icon(if (subbed) Icons.Filled.Check else Icons.Filled.Add, if (subbed) "Unsubscribe" else "Subscribe", tint = acc)
                    }
                }
            }
        }
    }
}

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
    val subbed = PodcastStore.isSub(p.feed)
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
                    OutlinedButton(onClick = { PodcastStore.remove(ctx, p.feed) }) { Text("Subscribed") }
                } else {
                    Button(
                        onClick = { PodcastStore.add(ctx, p) },
                        colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
                    ) { Text("Subscribe") }
                }
            }
        }
        if (loading) Text("Loading episodes...", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(eps) { e ->
                val on = vm.nowId == e.id
                Column(
                    Modifier.fillMaxWidth().clickable {
                        val md = MediaMetadata.Builder().setTitle(e.title).setArtist(p.title).setAlbumTitle(p.title)
                        if (e.art.isNotBlank()) md.setArtworkUri(Uri.parse(e.art))
                        val item = MediaItem.Builder().setMediaId(e.id).setUri(e.audio).setMediaMetadata(md.build()).build()
                        vm.playMediaItems(listOf(item), 0)
                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (on) acc else MaterialTheme.colorScheme.onSurface)
                    Text(
                        listOf(e.date, fmt(e.ms)).filter { it.isNotBlank() }.joinToString("  -  "),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(Modifier.padding(start = 16.dp))
            }
        }
    }
}
