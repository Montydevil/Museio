package app.aiomusic

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

object SeeAllNav {
    var kind by mutableStateOf<String?>(null)
}

private suspend fun safeTracks(block: suspend () -> List<TrackLite>): List<TrackLite> =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Logs.w("seeall", "Could not load tracks: ${e.message}")
        emptyList()
    }

@Composable
private fun WideIconButton(icon: ImageVector, desc: String, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(start = 4.dp)
            .height(56.dp)
            .width(72.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = tint)
    }
}

@Composable
fun SeeAllScreen(vm: MainVM, jelly: Jelly?) {
    val kind = SeeAllNav.kind ?: "playlists"
    val ctx = LocalContext.current
    val uid = vm.store.userId
    val scope = rememberCoroutineScope()
    var q by remember(kind) { mutableStateOf("") }
    var shuffling by remember { mutableStateOf(false) }
    var editing by remember(kind) { mutableStateOf(false) }
    var toHide by remember { mutableStateOf<PlaylistLite?>(null) }
    var artists by remember { mutableStateOf<List<ArtistLite>>(emptyList()) }
    var favs by remember { mutableStateOf<List<AlbumLite>>(emptyList()) }
    var loading by remember(kind) { mutableStateOf(kind != "playlists") }
    LaunchedEffect(kind, jelly, vm.offline) {
        when (kind) {
            "playlists" -> vm.loadPlaylists()
            "artists" -> {
                loading = true
                try {
                    artists = ArtistApi.favoriteArtists(vm)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logs.w("seeall", "Could not load artists: ${e.message}")
                    artists = TopCache.list
                } finally {
                    loading = false
                }
            }
            else -> {
                loading = true
                try {
                    favs = jelly?.favoriteAlbums().orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logs.w("seeall", "Could not load favourites: ${e.message}")
                } finally {
                    loading = false
                }
            }
        }
    }
    val needle = q.trim()
    val hidden = HiddenPlaylists.ids(ctx, uid)
    val pls = vm.playlists.filter { it.id !in hidden && (needle.isEmpty() || it.name.contains(needle, ignoreCase = true)) }
    val hiddenList = vm.playlists.filter { it.id in hidden }
    val arts = artists.filter { needle.isEmpty() || it.name.contains(needle, ignoreCase = true) }
    val albs = favs.filter { needle.isEmpty() || it.title.contains(needle, ignoreCase = true) || it.artist.contains(needle, ignoreCase = true) }
    val title = when (kind) {
        "playlists" -> "Playlists"
        "artists" -> "Favourite Artists"
        else -> "Favourite Albums"
    }
    val count = when (kind) {
        "playlists" -> pls.size
        "artists" -> arts.size
        else -> albs.size
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { SeeAllNav.kind = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = acc) }
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q, onValueChange = { q = it },
                placeholder = { Text("Search $title") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Filled.Close, "Clear") }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { }),
                modifier = Modifier.weight(1f),
            )
            if (kind == "playlists") {
                WideIconButton(
                    if (editing) Icons.Filled.Close else Icons.Filled.Delete,
                    if (editing) "Done" else "Hide playlists",
                    acc,
                ) { editing = !editing }
            }
        }
        if (kind == "playlists" && editing) {
            Text(
                "Tap a playlist to hide it.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                shuffling = true
                vm.status = ""
                scope.launch {
                    try {
                        val gate = Semaphore(4)
                        val found: List<TrackLite> = when (kind) {
                            "playlists" -> coroutineScope {
                                pls.shuffled().take(30).map { p ->
                                    async { gate.withPermit { safeTracks { jelly?.cachedPlaylist(p.id) ?: jelly?.refreshPlaylist(p.id) ?: emptyList() } } }
                                }.awaitAll()
                            }.flatten()
                            "artists" -> coroutineScope {
                                arts.shuffled().take(25).map { a ->
                                    async { gate.withPermit { safeTracks { ArtistApi.allTracks(vm, jelly, a) } } }
                                }.awaitAll()
                            }.flatten()
                            else -> coroutineScope {
                                albs.shuffled().take(40).map { a ->
                                    async {
                                        gate.withPermit {
                                            safeTracks {
                                                jelly?.tracksQuery("ParentId=" + a.id + "&SortBy=ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending").orEmpty()
                                            }
                                        }
                                    }
                                }.awaitAll()
                            }.flatten()
                        }
                        val list = found.distinctBy { it.id }.shuffled().take(500)
                        if (list.isEmpty()) vm.status = "No tracks found to shuffle" else vm.playList(list, 0, true)
                    } finally {
                        shuffling = false
                    }
                }
            },
            enabled = !shuffling && count > 0,
            colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(48.dp),
        ) {
            Icon(Icons.Filled.Shuffle, null)
            Spacer(Modifier.width(8.dp))
            Text(if (shuffling) "Loading tracks..." else "Shuffle all", fontWeight = FontWeight.SemiBold)
        }
        if (vm.status.isNotEmpty()) {
            Text(vm.status, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (count == 0) {
            Text(
                if (loading) "Loading..." else if (needle.isNotEmpty()) "No results" else "Nothing here yet",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        ScrollbarLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            when (kind) {
                "playlists" -> items(pls, key = { it.id }) { p ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            SearchPlaylistRow(p) { if (editing) toHide = p else vm.openPlaylist(p) }
                        }
                        if (editing) {
                            WideIconButton(Icons.Filled.Delete, "Hide ${p.name}", MaterialTheme.colorScheme.error) { toHide = p }
                        }
                    }
                }
                "artists" -> items(arts, key = { it.id.ifEmpty { it.name } }) { a -> SearchArtistRow(a) { openArtistPage(scope, vm, jelly, a) } }
                else -> items(albs, key = { it.id }) { a -> AlbumRow(a) { vm.openAlbum(a) } }
            }
            if (kind == "playlists" && editing && hiddenList.isNotEmpty()) {
                item {
                    Text(
                        "Hidden playlists",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(16.dp, 20.dp, 16.dp, 4.dp),
                    )
                }
                items(hiddenList, key = { "hidden_" + it.id }) { p ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, modifier = Modifier.weight(1f))
                        TextButton(onClick = { HiddenPlaylists.unhide(ctx, uid, p.id) }) { Text("Show", color = acc) }
                    }
                }
            }
        }
    }
    toHide?.let { p ->
        AlertDialog(
            onDismissRequest = { toHide = null },
            title = { Text("Hide this playlist?") },
            text = {
                Text("${p.name} will be hidden from your playlists in Museio. It stays on your Jellyfin server and none of its songs are deleted. You can show it again from the hidden list on this screen.")
            },
            confirmButton = {
                TextButton(onClick = {
                    HiddenPlaylists.hide(ctx, uid, p.id)
                    toHide = null
                }) { Text("Hide", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { toHide = null }) { Text("Cancel") } },
        )
    }
}
