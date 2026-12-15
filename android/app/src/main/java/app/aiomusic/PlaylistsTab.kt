package app.aiomusic

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PlaylistsTabIcon() {
    Icon(Icons.AutoMirrored.Filled.QueueMusic, null)
}

@Composable
fun PlaylistsTabScreen(vm: MainVM) {
    LaunchedEffect(vm.offline) { vm.loadPlaylists() }
    Column(Modifier.fillMaxSize()) {
        Text("Playlists", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp))
        if (vm.playlists.isEmpty()) {
            Text(
                if (vm.offline) "Playlists need a connection. Turn off offline mode to see them." else "No playlists found",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        ScrollbarLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(vm.playlists, key = { it.id }) { p -> PlaylistTabRow(p) { vm.openPlaylist(p) } }
        }
    }
}

@Composable
private fun PlaylistTabRow(p: PlaylistLite, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MixCover(listOf(p.cover).filter { it.isNotBlank() }, 56.dp, 6.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (p.count > 0) "${p.count} tracks" else "Playlist",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
