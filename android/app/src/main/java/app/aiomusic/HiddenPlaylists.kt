package app.aiomusic

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

object HiddenPlaylists {
    private var version by mutableIntStateOf(0)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("museio_hidden", Context.MODE_PRIVATE)

    private fun key(user: String) = "playlists_$user"

    fun ids(ctx: Context, user: String): Set<String> {
        if (version < 0) return emptySet()
        return prefs(ctx).getString(key(user), "").orEmpty().split(",").filter { it.isNotEmpty() }.toSet()
    }

    private fun write(ctx: Context, user: String, set: Set<String>) {
        prefs(ctx).edit().putString(key(user), set.joinToString(",")).apply()
        version++
    }

    fun hide(ctx: Context, user: String, id: String) {
        write(ctx, user, ids(ctx, user) + id)
        Logs.i("playlists", "Playlist hidden")
    }

    fun unhide(ctx: Context, user: String, id: String) {
        write(ctx, user, ids(ctx, user) - id)
        Logs.i("playlists", "Playlist shown again")
    }
}
