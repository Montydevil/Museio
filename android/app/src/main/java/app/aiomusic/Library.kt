package app.aiomusic

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val FAV_ID = "mix:favs"

private fun favInfo(list: List<TrackLite>) =
    PlaylistLite(FAV_ID, "Your Favourites", list.firstOrNull()?.cover.orEmpty(), list.size)

private fun openFavourites(vm: MainVM, j: Jelly) {
    vm.status = ""
    vm.playlist = PlaylistFull(favInfo(emptyList()), emptyList())
    vm.playlistLoadingId = FAV_ID
    vm.viewModelScope.launch {
        try {
            val all = j.tracksPaged("Filters=IsFavorite&SortBy=SortName&SortOrder=Ascending") { head ->
                if (vm.playlist?.info?.id == FAV_ID) vm.playlist = PlaylistFull(favInfo(head), head)
            }
            if (vm.playlist?.info?.id == FAV_ID) vm.playlist = PlaylistFull(favInfo(all), all)
            Logs.i("favourites", "Favourite songs loaded: " + all.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("favourites", "Could not load favourite songs: " + e.message)
            vm.status = "Could not load your favourites"
        } finally {
            if (vm.playlistLoadingId == FAV_ID) vm.playlistLoadingId = null
        }
    }
}

@Composable
fun LibraryScreen(vm: MainVM) {
    val jelly = rememberJelly(vm)
    ScrollbarLazyColumn(Modifier.fillMaxSize()) {
        item { Text("Library", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)) }
        item {
            Row(
                Modifier.fillMaxWidth().clickable { vm.showSettings = true }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Settings, null, tint = acc)
                Spacer(Modifier.width(14.dp))
                Text("Settings", fontSize = 18.sp)
            }
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().clickable { vm.showDownloads = true }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Download, null, tint = acc)
                Spacer(Modifier.width(14.dp))
                Text("Downloads", fontSize = 18.sp)
            }
            HorizontalDivider()
            val j = jelly
            if (!vm.offline && j != null) {
                Row(
                    Modifier.fillMaxWidth().clickable { openFavourites(vm, j) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Favorite, null, tint = acc)
                    Spacer(Modifier.width(14.dp))
                    Text("Your Favourites", fontSize = 18.sp)
                }
                HorizontalDivider()
            }
        }
    }
}
