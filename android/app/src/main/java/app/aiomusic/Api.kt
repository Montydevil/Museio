package app.aiomusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AlbumLite(val id: String, val title: String, val artist: String, val year: String, val cover: String)
data class TrackInfo(val id: String, val number: Int, val disc: Int, val title: String, val artist: String, val lengthMs: Long?)
data class AlbumFull(val info: AlbumLite, val tracks: List<TrackInfo>)
data class Login(val server: String, val userId: String, val token: String, val userName: String)

data class TrackLite(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val cover: String,
    val lengthMs: Long?,
    val genres: List<String>,
    val artistIds: List<String>,
)

data class PlaylistLite(val id: String, val name: String, val cover: String, val count: Int)
data class PlaylistFull(val info: PlaylistLite, val tracks: List<TrackLite>)

class HttpError(val code: Int, msg: String) : IOException(msg)

private const val Q = '"'

const val QC_MARK = "\u0000qc:"

private val http = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .build()

fun redact(s: String): String = s.replace(Regex("api_key=[^&]+"), "api_key=***")

private suspend fun send(req: Request): JSONObject = withContext(Dispatchers.IO) {
    val t0 = System.currentTimeMillis()
    val what = "${req.method} ${redact(req.url.toString())}"
    try {
        http.newCall(req).execute().use { r ->
            val t = r.body?.string().orEmpty()
            Logs.v("http", "$what -> ${r.code} in ${System.currentTimeMillis() - t0} ms, ${t.length} chars")
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(t).optString("message") }.getOrNull()
                throw HttpError(r.code, if (!msg.isNullOrBlank()) msg else "HTTP ${r.code}")
            }
            if (t.isBlank()) JSONObject() else JSONObject(t)
        }
    } catch (e: HttpError) {
        Logs.w("http", "$what failed: HTTP ${e.code}")
        throw e
    } catch (e: IOException) {
        Logs.e("http", "$what failed: ${e.message}")
        throw e
    }
}

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

fun authValue(deviceId: String, token: String?): String {
    val t = if (token != null) "Token=$Q$token$Q, " else ""
    return "MediaBrowser ${t}Client=${Q}Museio$Q, Device=${Q}Android$Q, DeviceId=$Q$deviceId$Q, Version=${Q}0.5.0$Q"
}

fun normalizeServer(input: String): String {
    var s = input.trim().trimEnd('/')
    if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) s = "https://$s"
    return s
}

suspend fun jellyfinLogin(serverInput: String, user: String, pass: String, deviceId: String): Login {
    val server = normalizeServer(serverInput)
    val quick = pass.startsWith(QC_MARK)
    try {
        send(Request.Builder().url("$server/System/Info/Public").build())
    } catch (e: HttpError) {
        throw IOException("That does not look like a Jellyfin server (HTTP ${e.code})")
    }
    val json = if (quick) {
        JSONObject().put("Secret", pass.removePrefix(QC_MARK))
    } else {
        JSONObject().put("Username", user).put("Pw", pass)
    }
    val body = json.toString().toRequestBody("application/json".toMediaType())
    val path = if (quick) "/Users/AuthenticateWithQuickConnect" else "/Users/AuthenticateByName"
    val r = try {
        send(
            Request.Builder()
                .url("$server$path")
                .header("Authorization", authValue(deviceId, null))
                .post(body)
                .build(),
        )
    } catch (e: HttpError) {
        if (e.code == 401 || e.code == 400) {
            throw IOException(if (quick) "Quick Connect was not approved" else "Wrong username or password")
        }
        throw e
    }
    val u = r.getJSONObject("User")
    return Login(server, u.getString("Id"), r.getString("AccessToken"), u.optString("Name", user))
}

class Jelly(private val l: Login, private val deviceId: String) {
    private fun get(path: String) = Request.Builder()
        .url(l.server + path)
        .header("Authorization", authValue(deviceId, l.token))
        .build()

    private fun img(id: String) = "${l.server}/Items/$id/Images/Primary?maxHeight=640&quality=90&api_key=${l.token}"

    private suspend fun items(params: String): List<JSONObject> {
        val a = send(get("/Items?userId=${l.userId}&$params")).optJSONArray("Items") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun album(o: JSONObject): AlbumLite {
        val id = o.getString("Id")
        val artist = o.optString("AlbumArtist").ifBlank { o.optJSONArray("Artists")?.optString(0).orEmpty() }
        val y = o.optInt("ProductionYear", 0)
        return AlbumLite(id, o.optString("Name"), artist, if (y > 0) y.toString() else "", img(id))
    }

    private fun track(o: JSONObject): TrackLite {
        val id = o.getString("Id")
        val names = o.optJSONArray("Artists")
        val artist = if (names != null && names.length() > 0) {
            (0 until names.length()).joinToString(", ") { names.getString(it) }
        } else {
            o.optString("AlbumArtist")
        }
        val albumId = o.optString("AlbumId").ifBlank { id }
        val g = o.optJSONArray("Genres")
        val genres = if (g == null) emptyList() else (0 until g.length()).map { g.getString(it) }
        val ai = o.optJSONArray("ArtistItems")
        val artistIds = if (ai == null) emptyList() else (0 until ai.length()).map { ai.getJSONObject(it).optString("Id") }.filter { it.isNotBlank() }
        return TrackLite(
            id,
            o.optString("Name"),
            artist,
            o.optString("Album"),
            albumId,
            img(albumId),
            if (o.has("RunTimeTicks")) o.optLong("RunTimeTicks") / 10000 else null,
            genres,
            artistIds,
        )
    }

    private val albumQ = "IncludeItemTypes=MusicAlbum&Recursive=true&ImageTypeLimit=1&EnableImageTypes=Primary"

    suspend fun recent(): List<AlbumLite> = items("$albumQ&SortBy=DateCreated&SortOrder=Descending&Limit=30").map { album(it) }

    suspend fun random(): List<AlbumLite> = items("$albumQ&SortBy=Random&Limit=30").map { album(it) }

    suspend fun page(start: Int, limit: Int): List<AlbumLite> =
        items("$albumQ&SortBy=SortName&SortOrder=Ascending&StartIndex=$start&Limit=$limit").map { album(it) }

    suspend fun search(q: String): List<AlbumLite> = items("$albumQ&SearchTerm=${enc(q)}&Limit=50").map { album(it) }

    suspend fun tracksQuery(params: String): List<TrackLite> =
        items("IncludeItemTypes=Audio&Recursive=true&Fields=Genres&$params").map { track(it) }

    suspend fun playlists(): List<PlaylistLite> =
        items("IncludeItemTypes=Playlist&Recursive=true&SortBy=SortName&SortOrder=Ascending&Fields=ChildCount")
            .filter { o -> o.optString("MediaType").let { it.isEmpty() || it == "Audio" } }
            .map { PlaylistLite(it.getString("Id"), it.optString("Name"), img(it.getString("Id")), it.optInt("ChildCount", 0)) }

    suspend fun playlistTracks(id: String): List<TrackLite> {
        val a = send(get("/Playlists/$id/Items?userId=${l.userId}&Fields=Genres")).optJSONArray("Items") ?: return emptyList()
        return (0 until a.length()).map { track(a.getJSONObject(it)) }
    }

    suspend fun isFavorite(id: String): Boolean =
        send(get("/Users/${l.userId}/Items/$id")).optJSONObject("UserData")?.optBoolean("IsFavorite", false) ?: false

    suspend fun setFavorite(id: String, fav: Boolean) {
        val b = Request.Builder()
            .url("${l.server}/UserFavoriteItems/$id?userId=${l.userId}")
            .header("Authorization", authValue(deviceId, l.token))
        send(if (fav) b.post("{}".toRequestBody("application/json".toMediaType())).build() else b.delete().build())
    }

    suspend fun tracks(a: AlbumLite): AlbumFull {
        val list = items("ParentId=${a.id}&IncludeItemTypes=Audio&Recursive=true&SortBy=ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending")
        val t = list.mapIndexed { i, o ->
            val artists = o.optJSONArray("Artists")
            val artist = if (artists != null && artists.length() > 0) (0 until artists.length()).joinToString(", ") { artists.getString(it) } else a.artist
            TrackInfo(
                o.getString("Id"),
                o.optInt("IndexNumber", i + 1),
                o.optInt("ParentIndexNumber", 1),
                o.optString("Name"),
                artist,
                if (o.has("RunTimeTicks")) o.optLong("RunTimeTicks") / 10000 else null,
            )
        }
        return AlbumFull(a, t)
    }

    fun originalUrl(trackId: String): String = "${l.server}/Items/$trackId/Download?api_key=${l.token}"

    fun streamUrl(trackId: String, opus: Boolean, kbps: Int): String {
        val base = "${l.server}/Audio/$trackId/universal?UserId=${l.userId}&DeviceId=${enc(deviceId)}&api_key=${l.token}"
        return if (opus) {
            "$base&Container=opus&TranscodingContainer=opus&TranscodingProtocol=http&AudioCodec=opus&MaxStreamingBitrate=${kbps * 1000}"
        } else {
            "$base&Container=flac,mp3,ogg,opus,wav&TranscodingContainer=flac&TranscodingProtocol=http&AudioCodec=flac&MaxStreamingBitrate=999999999"
        }
    }
}
