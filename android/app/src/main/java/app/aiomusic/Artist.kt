package app.aiomusic

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val ARTIST_TIMEOUT_MS = 25_000L

data class ArtistPage(
    val info: ArtistLite,
    val top: List<TrackLite>,
    val albums: List<AlbumLite>,
    val loading: Boolean = false,
)

object ArtistNav {
    var page by mutableStateOf<ArtistPage?>(null)
}

object TopCache {
    var at: Long = 0L
    var offline: Boolean = false
    var list: List<ArtistLite> = emptyList()
}

object ArtistApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun img(vm: MainVM, id: String): String =
        "${vm.store.server}/Items/$id/Images/Primary?maxHeight=640&quality=90&api_key=${vm.store.token}"

    private suspend fun getItems(vm: MainVM, path: String): List<JSONObject> = withContext(Dispatchers.IO) {
        val s = vm.store
        val req = Request.Builder()
            .url(s.server + path)
            .header("Authorization", authValue(s.deviceId, s.token))
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
            val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("Items") ?: return@use emptyList<JSONObject>()
            (0 until arr.length()).map { arr.getJSONObject(it) }
        }
    }

    private suspend fun <T> safe(tag: String, block: suspend () -> List<T>): List<T> =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logs.w("artist", "$tag failed: ${e.javaClass.simpleName}: ${e.message}")
            emptyList()
        }

    private suspend fun albums(vm: MainVM, artistId: String): List<AlbumLite> =
        getItems(
            vm,
            "/Items?userId=${vm.store.userId}&IncludeItemTypes=MusicAlbum&Recursive=true&ArtistIds=${enc(artistId)}" +
                "&SortBy=ProductionYear,SortName&SortOrder=Descending,Ascending&ImageTypeLimit=1&EnableImageTypes=Primary",
        ).map { o ->
            val id = o.getString("Id")
            val artist = o.optString("AlbumArtist").ifBlank { o.optJSONArray("Artists")?.optString(0).orEmpty() }
            val y = o.optInt("ProductionYear", 0)
            AlbumLite(id, o.optString("Name"), artist, if (y > 0) y.toString() else "", img(vm, id))
        }

    private fun matches(t: TrackLite, name: String): Boolean = t.artist.contains(name, ignoreCase = true)

    suspend fun topArtists(vm: MainVM): List<ArtistLite> {
        if (vm.offline) return localTop(vm)
        val items = getItems(
            vm,
            "/Items?userId=${vm.store.userId}&IncludeItemTypes=Audio&Recursive=true&SortBy=PlayCount&SortOrder=Descending" +
                "&Filters=IsPlayed&Limit=300&EnableUserData=true",
        )
        val counts = LinkedHashMap<String, Pair<String, Int>>()
        for (o in items) {
            val pc = o.optJSONObject("UserData")?.optInt("PlayCount", 0) ?: 0
            if (pc <= 0) continue
            val ai = o.optJSONArray("ArtistItems") ?: continue
            for (i in 0 until ai.length()) {
                val a = ai.getJSONObject(i)
                val id = a.optString("Id")
                if (id.isBlank()) continue
                val cur = counts[id]
                counts[id] = Pair(a.optString("Name"), (cur?.second ?: 0) + pc)
            }
        }
        return counts.entries.sortedByDescending { it.value.second }.take(12)
            .map { ArtistLite(it.key, it.value.first, img(vm, it.key)) }
    }

    private fun localTop(vm: MainVM): List<ArtistLite> {
        val heard = Taste.load(vm.getApplication<Application>()).values
        val tracks = SearchEngine.localTracks(vm)
        val sums = heard.filter { it.plays > 0 && it.artist.isNotBlank() }
            .groupBy { it.artist }
            .mapValues { e -> e.value.sumOf { it.plays } }
        return sums.entries
            .filter { e -> tracks.any { it.artist == e.key } }
            .sortedByDescending { it.value }
            .take(12)
            .map { e -> ArtistLite("", e.key, tracks.firstOrNull { it.artist == e.key }?.cover.orEmpty()) }
    }

    suspend fun open(vm: MainVM, j: Jelly?, a: ArtistLite): ArtistPage {
        if (vm.offline || a.id.isEmpty()) {
            val plays = Taste.load(vm.getApplication<Application>())
            val tracks = SearchEngine.localTracks(vm).filter { matches(it, a.name) }
            val top = tracks.sortedByDescending { plays[it.id]?.plays ?: 0 }.take(10)
            val albums = vm.dl.albums.map { it.info }.filter { it.artist.contains(a.name, ignoreCase = true) }
            return ArtistPage(a, top, albums)
        }
        Logs.v("artist", "Opening " + a.name)
        return withContext(NonCancellable) {
            val page = coroutineScope {
                val albums = async {
                    withTimeoutOrNull(ARTIST_TIMEOUT_MS) { safe("albums") { albums(vm, a.id) } }
                        ?: run {
                            Logs.w("artist", "Albums for ${a.name} timed out")
                            emptyList<AlbumLite>()
                        }
                }
                val top = withTimeoutOrNull(ARTIST_TIMEOUT_MS) {
                    safe("top songs") {
                        j?.tracksQuery("ArtistIds=${enc(a.id)}&SortBy=PlayCount,SortName&SortOrder=Descending,Ascending&Limit=10").orEmpty()
                    }
                } ?: run {
                    Logs.w("artist", "Top songs for ${a.name} timed out")
                    emptyList<TrackLite>()
                }
                Logs.v("artist", "Top songs ready for " + a.name + ": " + top.size)
                if (ArtistNav.page?.info?.name == a.name) ArtistNav.page = ArtistPage(a, top, emptyList(), true)
                val list = albums.await()
                Logs.v("artist", "Opened " + a.name + ": " + top.size + " songs, " + list.size + " albums")
                ArtistPage(a, top, list)
            }
            if (ArtistNav.page?.info?.name == a.name) ArtistNav.page = page
            page
        }
    }

    suspend fun allTracks(vm: MainVM, j: Jelly?, a: ArtistLite): List<TrackLite> {
        if (vm.offline || a.id.isEmpty()) return SearchEngine.localTracks(vm).filter { matches(it, a.name) }
        return j?.tracksPaged("ArtistIds=${enc(a.id)}&SortBy=SortName&SortOrder=Ascending").orEmpty()
    }
}
