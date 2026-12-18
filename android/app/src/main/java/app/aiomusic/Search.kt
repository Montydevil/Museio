package app.aiomusic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.Normalizer
import java.util.concurrent.TimeUnit

data class ArtistLite(val id: String, val name: String, val cover: String)
data class Ranked<T>(val item: T, val score: Int)

data class SearchResults(
    val tracks: List<Ranked<TrackLite>>,
    val albums: List<Ranked<AlbumLite>>,
    val playlists: List<Ranked<PlaylistLite>>,
    val artists: List<Ranked<ArtistLite>>,
) {
    fun isEmpty(): Boolean = tracks.isEmpty() && albums.isEmpty() && playlists.isEmpty() && artists.isEmpty()

    fun order(): List<String> = listOf(
        "tracks" to (tracks.firstOrNull()?.score ?: -1),
        "albums" to (albums.firstOrNull()?.score ?: -1),
        "playlists" to (playlists.firstOrNull()?.score ?: -1),
        "artists" to (artists.firstOrNull()?.score ?: -1),
    ).filter { it.second >= 0 }.sortedByDescending { it.second }.map { it.first }
}

object SearchCache {
    var q: String = ""
    var offline: Boolean = false
    var results: SearchResults? = null
}

object Rank {
    fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    private fun lev(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }

    fun score(query: String, text: String): Int {
        val q = norm(query)
        val t = norm(text)
        if (q.isEmpty() || t.isEmpty()) return 0
        if (t == q) return 100
        if (t.startsWith(q)) return 85
        val words = t.split(" ")
        if (words.contains(q)) return 75
        if (words.any { it.startsWith(q) }) return 65
        if (t.contains(q)) return 50
        val qt = q.split(" ")
        if (qt.size > 1 && qt.all { w -> words.any { it.startsWith(w) } }) return 45
        if (qt.size > 1 && qt.all { t.contains(it) }) return 35
        if (qt.size == 1 && q.length >= 4) {
            val allow = if (q.length >= 7) 2 else 1
            val d = words.filter { kotlin.math.abs(it.length - q.length) <= allow }.minOfOrNull { lev(q, it) }
            if (d != null && d <= allow) return 28 - 6 * d
        }
        if (qt.size > 1 && q.length >= 6 && lev(q, t) <= 2) return 24
        return 0
    }
}

object SearchEngine {
    private val client = OkHttpClient.Builder()
        .addInterceptor(Net.auth)
        .addNetworkInterceptor(Net.guard)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private suspend fun artists(server: String, userId: String, token: String, deviceId: String, q: String): List<ArtistLite> =
        withContext(Dispatchers.IO) {
            val url = "$server/Items?userId=$userId&IncludeItemTypes=MusicArtist&Recursive=true&SearchTerm=${enc(q)}&Limit=30&ImageTypeLimit=1&EnableImageTypes=Primary"
            val req = Request.Builder().url(url).header("Authorization", authValue(deviceId, token)).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
                val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("Items") ?: return@use emptyList<ArtistLite>()
                (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    val id = o.getString("Id")
                    ArtistLite(id, o.optString("Name"), "$server/Items/$id/Images/Primary?maxHeight=640&quality=90")
                }
            }
        }

    fun localTracks(vm: MainVM): List<TrackLite> =
        vm.dl.albums.mapNotNull { vm.dl.asFull(it.info.id) }.flatMap { f ->
            f.tracks.filter { vm.dl.files.containsKey(it.id) }.map { t ->
                TrackLite(t.id, t.title, t.artist, f.info.title, f.info.id, f.info.cover, t.lengthMs, emptyList(), emptyList())
            }
        }

    private suspend fun <T> safe(tag: String, block: suspend () -> List<T>): List<T> =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("search", "$tag search failed: ${e.message}")
            emptyList()
        }

    private fun <T> rank(list: List<T>, keep: Boolean, scoreOf: (T) -> Int, len: (T) -> Int): List<Ranked<T>> =
        list.map { Ranked(it, scoreOf(it)) }
            .filter { keep || it.score > 0 }
            .map { if (it.score == 0) Ranked(it.item, 5) else it }
            .sortedWith(compareByDescending<Ranked<T>> { it.score }.thenBy { len(it.item) })

    private fun build(
        q: String,
        tracks: List<TrackLite>,
        albums: List<AlbumLite>,
        playlists: List<PlaylistLite>,
        artists: List<ArtistLite>,
        keep: Boolean,
    ): SearchResults = SearchResults(
        rank(tracks.distinctBy { it.id }, keep, { maxOf(Rank.score(q, it.title), Rank.score(q, it.artist) * 6 / 10, Rank.score(q, it.album) / 2) }, { it.title.length }),
        rank(albums.distinctBy { it.id }, keep, { maxOf(Rank.score(q, it.title), Rank.score(q, it.artist) * 6 / 10) }, { it.title.length }),
        rank(playlists, false, { Rank.score(q, it.name) }, { it.name.length }),
        rank(artists.distinctBy { it.id.ifEmpty { it.name } }, keep, { Rank.score(q, it.name) }, { it.name.length }),
    )

    suspend fun search(vm: MainVM, j: Jelly?, q: String): SearchResults {
        if (vm.offline) {
            val albums = vm.dl.albums.map { it.info }
            val artists = albums.filter { it.artist.isNotBlank() }.distinctBy { it.artist }.map { ArtistLite("", it.artist, it.cover) }
            return build(q, localTracks(vm), albums, emptyList(), artists, false)
        }
        if (j == null) return build(q, emptyList(), emptyList(), emptyList(), emptyList(), false)
        val server = vm.store.server
        val userId = vm.store.userId
        val token = vm.store.token
        val deviceId = vm.store.deviceId
        return coroutineScope {
            val t = async { safe("track") { j.tracksQuery("SearchTerm=${enc(q)}&Limit=60") } }
            val a = async { safe("album") { j.search(q) } }
            val p = async { safe("playlist") { j.playlists() } }
            val r = async { safe("artist") { artists(server, userId, token, deviceId, q) } }
            val res = build(q, t.await(), a.await(), p.await(), r.await(), true)
            Logs.v("search", "'$q': ${res.tracks.size} tracks, ${res.albums.size} albums, ${res.playlists.size} playlists, ${res.artists.size} artists")
            res
        }
    }
}
