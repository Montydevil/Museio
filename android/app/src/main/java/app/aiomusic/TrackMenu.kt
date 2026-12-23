package app.aiomusic

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val menuHttp = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()

private val MenuGrey = Color(0xFFB3B3B3)
private val MenuDim = Color(0xFF777777)

private class NowDetails(val album: AlbumLite?, val artists: List<ArtistLite>)

private class MenuTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val cover: String,
)

private enum class MenuPage { MENU, PLAYLISTS, ARTISTS }

private fun img(vm: MainVM, id: String): String =
    "${vm.store.server}/Items/$id/Images/Primary?maxHeight=640&quality=90&api_key=${vm.store.token}"

private suspend fun call(vm: MainVM, method: String, path: String, body: String?): JSONObject = withContext(Dispatchers.IO) {
    val s = vm.store
    val b = Request.Builder().url(s.server + path).header("Authorization", authValue(s.deviceId, s.token))
    val req = if (method == "GET") b.get().build() else b.post((body ?: "{}").toRequestBody("application/json".toMediaType())).build()
    menuHttp.newCall(req).execute().use { r ->
        val t = r.body?.string().orEmpty()
        if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
        if (t.isBlank()) JSONObject() else JSONObject(t)
    }
}

private suspend fun details(vm: MainVM, t: MenuTrack): NowDetails {
    val s = vm.store
    val local = vm.dl.albums.firstOrNull { a -> a.tracks.any { it.id == t.id } }?.info
    val names = t.artist.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    val fallback = NowDetails(local, names.map { ArtistLite("", it, local?.cover.orEmpty()) })
    if (vm.offline) return fallback
    return try {
        val o = call(vm, "GET", "/Users/${s.userId}/Items/${enc(t.id)}", null)
        val aid = o.optString("AlbumId")
        val album = if (aid.isBlank()) local else AlbumLite(aid, o.optString("Album"), o.optString("AlbumArtist"), "", img(vm, aid))
        val ai: JSONArray? = o.optJSONArray("ArtistItems")
        val artists = if (ai == null || ai.length() == 0) {
            fallback.artists
        } else {
            (0 until ai.length()).map {
                val a = ai.getJSONObject(it)
                ArtistLite(a.optString("Id"), a.optString("Name"), img(vm, a.optString("Id")))
            }
        }
        NowDetails(album, artists)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Logs.w("menu", "Could not read track details: ${e.message}")
        fallback
    }
}

private fun queueItem(vm: MainVM, j: Jelly?, t: MenuTrack): MediaItem? {
    val local = vm.dl.fileFor(t.id)
    val uri: String = if (local != null) {
        Uri.fromFile(local).toString()
    } else {
        j?.streamUrl(t.id, vm.opus, vm.kbps) ?: return null
    }
    val md = MediaMetadata.Builder()
        .setTitle(t.title)
        .setArtist(t.artist)
        .setAlbumTitle(t.album)
    if (t.cover.isNotEmpty()) md.setArtworkUri(Uri.parse(t.cover))
    return MediaItem.Builder()
        .setMediaId(t.id)
        .setUri(uri)
        .setMediaMetadata(md.build())
        .build()
}

@Composable
fun TrackMenuButton(vm: MainVM) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Filled.MoreVert, "More options")
    }
    if (open) TrackMenuSheet(vm, null) { open = false }
}

@Composable
fun TrackRowMenu(vm: MainVM, t: TrackLite) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, enabled = !vm.dl.progress.containsKey(t.id), modifier = Modifier.size(48.dp)) {
        Icon(Icons.Filled.MoreVert, "More options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) TrackMenuSheet(vm, MenuTrack(t.id, t.title, t.artist, t.album, t.cover)) { open = false }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, enabled: Boolean = true, sub: String = "", onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onClick() }.padding(horizontal = 28.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (enabled) MenuGrey else MenuDim, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = if (enabled) Color.White else MenuDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, fontSize = 13.sp, color = MenuDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackMenuSheet(vm: MainVM, track: MenuTrack?, onClose: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val jelly = rememberJelly(vm)
    val mt = remember { track ?: MenuTrack(vm.nowId, vm.nowTitle, vm.nowArtist, vm.nowAlbum, vm.nowArt) }
    val trackId = mt.id
    if (vm.dl.progress.containsKey(mt.id)) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    var page by remember { mutableStateOf(MenuPage.MENU) }
    var info by remember { mutableStateOf<NowDetails?>(null) }
    var naming by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }

    fun toast(t: String) = Toast.makeText(app, t, Toast.LENGTH_SHORT).show()

    LaunchedEffect(Unit) { info = details(vm, mt) }
    LaunchedEffect(page) { if (page == MenuPage.PLAYLISTS && !vm.offline) vm.loadPlaylists() }

    fun goArtist(a: ArtistLite) {
        vm.album = null
        vm.playlist = null
        vm.showNow = false
        openArtistPage(vm.viewModelScope, vm, jelly, a)
        onClose()
    }

    fun addTo(p: PlaylistLite) {
        onClose()
        vm.viewModelScope.launch {
            try {
                call(vm, "POST", "/Playlists/${enc(p.id)}/Items?ids=${enc(trackId)}&userId=${enc(vm.store.userId)}", null)
                toast("Added to ${p.name}")
                vm.loadPlaylists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("menu", "Could not add to playlist: ${e.message}")
                toast("Could not add to ${p.name}")
            }
        }
    }

    fun create(name: String) {
        onClose()
        vm.viewModelScope.launch {
            try {
                val body = JSONObject()
                    .put("Name", name)
                    .put("Ids", JSONArray().put(trackId))
                    .put("UserId", vm.store.userId)
                    .put("MediaType", "Audio")
                    .toString()
                call(vm, "POST", "/Playlists", body)
                toast("Created $name")
                vm.loadPlaylists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("menu", "Could not create playlist: ${e.message}")
                toast("Could not create the playlist")
            }
        }
    }

    ModalBottomSheet(
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        onDismissRequest = onClose,
        containerColor = Color(0xFF1F1F1F),
        contentColor = Color.White,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            when (page) {
                MenuPage.MENU -> {
                    MenuRow(Icons.Filled.AddCircleOutline, "Add to playlist", !vm.offline, if (vm.offline) "Turn off offline mode" else "") {
                        page = MenuPage.PLAYLISTS
                    }
                    MenuRow(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to Queue") {
                        val ok = if (track == null) {
                            vm.addNowToQueue()
                        } else {
                            queueItem(vm, jelly, mt)?.let { vm.addQueueItem(it) } ?: false
                        }
                        toast(if (ok) "Added to queue" else "Could not add to the queue")
                        onClose()
                    }
                    MenuRow(Icons.AutoMirrored.Filled.QueueMusic, "Go to Queue") {
                        vm.showNow = true
                        vm.showQueue = true
                        onClose()
                    }
                    MenuRow(Icons.Filled.Album, "Go to album", info?.album != null) {
                        val a = info?.album
                        if (a != null) {
                            vm.playlist = null
                            ArtistNav.page = null
                            vm.showNow = false
                            vm.openAlbum(a)
                            onClose()
                        }
                    }
                    val artists = info?.artists.orEmpty()
                    MenuRow(Icons.Filled.Person, "Go to artists", artists.isNotEmpty()) {
                        if (artists.size == 1) goArtist(artists[0]) else page = MenuPage.ARTISTS
                        }
                        if (!Platform.tv && !vm.offline && !vm.dl.isDownloaded(trackId)) {
                            MenuRow(Icons.Filled.Download, "Download Track") { downloading = true }
                        }
                }
                MenuPage.PLAYLISTS -> {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { page = MenuPage.MENU }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                        Text("Add to playlist", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    }
                    MenuRow(Icons.Filled.AddCircleOutline, "New playlist") { naming = true }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        items(vm.playlists) { p ->
                            MenuRow(Icons.AutoMirrored.Filled.QueueMusic, p.name, true, "${p.count} tracks") { addTo(p) }
                        }
                    }
                }
                MenuPage.ARTISTS -> {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { page = MenuPage.MENU }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                        Text("Go to artist", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        items(info?.artists.orEmpty()) { a ->
                            MenuRow(Icons.Filled.Person, a.name) { goArtist(a) }
                        }
                    }
                }
            }
        }
    }

    if (downloading) {
        DownloadDialog(
            vm,
            mt.title.ifBlank { "track" },
            { planForTracks(vm, listOf(TrackLite(mt.id, mt.title, mt.artist, mt.album, info?.album?.id ?: mt.id, mt.cover, null, emptyList(), emptyList()))) },
        ) {
            downloading = false
            onClose()
        }
    }
    if (naming) {
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it },
                    placeholder = { Text(mt.title.ifBlank { "Playlist name" }) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = newName.trim()
                    if (n.isNotEmpty()) {
                        naming = false
                        create(n)
                    }
                }, enabled = newName.isNotBlank()) { Text("Create", color = acc) }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun trackMenuGesture(vm: MainVM, track: TrackLite, onClick: () -> Unit): Modifier {
    var open by remember(track.id) { mutableStateOf(false) }
    if (open) {
        TrackMenuSheet(vm, MenuTrack(track.id, track.title, track.artist, track.album, track.cover)) { open = false }
    }
    return Modifier.combinedClickable(onClick = onClick, onLongClickLabel = "More options", onLongClick = { if (!vm.dl.progress.containsKey(track.id)) open = true })
}
