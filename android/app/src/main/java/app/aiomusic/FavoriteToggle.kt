package app.aiomusic

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun FavoriteToggle(vm: MainVM, id: String) {
    val jelly = rememberJelly(vm)
    val scope = rememberCoroutineScope()
    var fav by remember(id) { mutableStateOf(false) }
    var ready by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, jelly, vm.offline) {
        val j = jelly
        if (j == null || vm.offline) return@LaunchedEffect
        try {
            fav = j.isFavorite(id)
            ready = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("favorite", "Could not read favourite state: ${e.message}")
        }
    }
    if (!vm.offline) {
        IconButton(enabled = ready, onClick = {
            val j = jelly
            if (j != null) {
                val want = !fav
                fav = want
                scope.launch {
                    try {
                        j.setFavorite(id, want)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        fav = !want
                        Logs.w("favorite", "Could not change favourite: ${e.message}")
                        vm.status = "Could not update favourite"
                    }
                }
            }
        }) {
            Icon(
                if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                if (fav) "Remove from favourites" else "Add to favourites",
                tint = acc,
            )
        }
    }
}
