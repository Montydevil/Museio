package app.aiomusic

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
fun SeeAllScreen(vm: MainVM, jelly: Jelly?) {
    val kind = SeeAllNav.kind ?: "playlists"
    val scope = rememberCoroutineScope()
    var q by remember(kind) { mutableStateOf("") }
    var shuffling by remember { mutableStateOf(false) }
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
    val pls = vm.playlists.filter { needle.isEmpty() || it.name.contains(needle, ignoreCase = true) }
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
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
                "playlists" -> items(pls, key = { it.id }) { p -> SearchPlaylistRow(p) { vm.openPlaylist(p) } }
                "artists" -> items(arts, key = { it.id.ifEmpty { it.name } }) { a -> SearchArtistRow(a) { openArtistPage(scope, vm, jelly, a) } }
                else -> items(albs, key = { it.id }) { a -> AlbumRow(a) { vm.openAlbum(a) } }
            }
        }
    }
}
