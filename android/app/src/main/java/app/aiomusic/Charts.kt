package app.aiomusic

import android.text.Html
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ChartEntry(val title: String, val artist: String)

object Charts {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).header("User-Agent", "Museio").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
            return JSONObject(r.body?.string().orEmpty())
        }
    }

    private fun getHtml(url: String): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
            return r.body?.string().orEmpty()
        }
    }

    private val billboardTitle = Regex("""<h3[^>]*id="title-of-a-story"[^>]*>(.*?)</h3>""", RegexOption.DOT_MATCHES_ALL)
    private val billboardArtist = Regex("""<span[^>]*class="[^"]*a-no-trucate[^"]*"[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
    private val htmlTags = Regex("""<[^>]+>""")
    private val spaces = Regex("""\s+""")

    private fun htmlText(s: String): String =
        Html.fromHtml(htmlTags.replace(s, " "), Html.FROM_HTML_MODE_LEGACY).toString().replace(spaces, " ").trim()

    fun deezerGlobal(): List<ChartEntry> {
        val a = getJson("https://api.deezer.com/chart/0/tracks?limit=100").getJSONArray("data")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            ChartEntry(o.optString("title"), o.optJSONObject("artist")?.optString("name").orEmpty())
        }
    }

    fun billboardGlobal(): List<ChartEntry> {
        val html = getHtml("https://www.billboard.com/charts/billboard-global-200/")
        return html.split("o-chart-results-list-row-container").drop(1).mapNotNull { chunk ->
            val t = billboardTitle.find(chunk)?.groupValues?.get(1)?.let { htmlText(it) }.orEmpty()
            val a = billboardArtist.find(chunk)?.groupValues?.get(1)?.let { htmlText(it) }.orEmpty()
            if (t.isBlank()) null else ChartEntry(t, a)
        }
    }

    private fun listenBrainzGlobal(): List<ChartEntry> {
        val a = getJson("https://api.listenbrainz.org/1/stats/sitewide/recordings?range=week&count=100")
            .getJSONObject("payload").getJSONArray("recordings")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            ChartEntry(o.optString("track_name"), o.optString("artist_name"))
        }
    }

    suspend fun global(): List<ChartEntry> = withContext(Dispatchers.IO) {
        var list = try {
            deezerGlobal().filter { it.title.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("charts", "Primary global chart failed: ${e.message}")
            emptyList()
        }
        if (list.size < 10) {
            Logs.w("charts", "Primary global chart returned ${list.size} entries, trying Billboard Global 200")
            list = try {
                billboardGlobal().filter { it.title.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("charts", "Billboard Global 200 failed: ${e.message}")
                emptyList()
            }
            if (list.isNotEmpty()) Logs.i("charts", "Billboard Global 200 parsed: ${list.size} entries")
        }
        if (list.size < 10) {
            Logs.w("charts", "Billboard chart returned ${list.size} entries, using ListenBrainz")
            list = listenBrainzGlobal().filter { it.title.isNotBlank() }
        }
        Logs.i("charts", "Global chart loaded: ${list.size} entries")
        list
    }

    suspend fun country(code: String): List<ChartEntry> = withContext(Dispatchers.IO) {
        require(code.length == 2 && code.all { it.isLetter() }) { "Invalid country" }
        val a = getJson("https://rss.marketingtools.apple.com/api/v2/${code.lowercase()}/music/most-played/100/songs.json")
            .getJSONObject("feed").getJSONArray("results")
        val list = (0 until a.length()).map {
            val o = a.getJSONObject(it)
            ChartEntry(o.optString("name"), o.optString("artistName"))
        }.filter { it.title.isNotBlank() }
        Logs.i("charts", "Country chart loaded: ${list.size} entries")
        list
    }

    fun countries(): List<Pair<String, String>> =
        Locale.getISOCountries()
            .map { it to Locale("", it).getDisplayCountry(Locale.ENGLISH) }
            .filter { it.second.isNotBlank() && it.second != it.first }
            .sortedBy { it.second }

    fun countryName(code: String): String = Locale("", code).getDisplayCountry(Locale.ENGLISH)

    fun norm(s: String): String = s.lowercase()
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("\\s-\\s.*"), " ")
        .replace(Regex("\\b(feat|ft|featuring)\\b.*"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]"), "")

    private fun cleanTitle(s: String): String = s
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("\\s-\\s.*"), "")
        .trim()

    fun same(e: ChartEntry, t: TrackLite): Boolean {
        val a = norm(e.title)
        if (a.isEmpty() || a != norm(t.title)) return false
        val x = norm(e.artist)
        val y = norm(t.artist)
        return x.isEmpty() || y.isEmpty() || x.contains(y) || y.contains(x)
    }

    fun matchLocal(entries: List<ChartEntry>, local: List<TrackLite>): List<TrackLite> =
        entries.mapNotNull { e -> local.firstOrNull { same(e, it) } }.distinctBy { it.id }

    private suspend fun search(j: Jelly, e: ChartEntry, term: String, limit: Int): TrackLite? = try {
    j.tracksQuery("SearchTerm=" + enc(term) + "&Limit=" + limit).firstOrNull { same(e, it) }
} catch (x: CancellationException) {
    throw x
} catch (x: Exception) {
    null
}

suspend fun matchOne(j: Jelly, e: ChartEntry): TrackLite? {
    val title = cleanTitle(e.title)
    val artist = e.artist.split(",", "&", ";", "/").firstOrNull().orEmpty().trim()
    if (artist.isNotBlank()) {
        val hit = search(j, e, title + " " + artist, 25)
        if (hit != null) return hit
    }
    return search(j, e, title, 50)
}

suspend fun matchLibrary(j: Jelly, entries: List<ChartEntry>): List<TrackLite> = coroutineScope {
    val sem = Semaphore(6)
    entries.take(100).map { e ->
        async { sem.withPermit { matchOne(j, e) } }
    }.awaitAll().filterNotNull().distinctBy { it.id }
}
}
