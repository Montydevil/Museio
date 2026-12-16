package app.aiomusic

import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val linkHttp = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()

fun splitArtists(s: String): List<String> =
    s.split(",", " & ").map { it.trim() }.filter { it.isNotEmpty() }

private suspend fun lookupArtist(vm: MainVM, name: String): ArtistLite? = withContext(Dispatchers.IO) {
    val s = vm.store
    val url = s.server + "/Artists?userId=" + enc(s.userId) + "&SearchTerm=" + enc(name) + "&Limit=10&ImageTypeLimit=1&EnableImageTypes=Primary"
    val req = Request.Builder().url(url).header("Authorization", authValue(s.deviceId, s.token)).build()
    linkHttp.newCall(req).execute().use { r ->
        if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
        val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("Items") ?: return@use null
        var pick: JSONObject? = null
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("Name").equals(name, ignoreCase = true)) {
                pick = o
                break
            }
        }
        pick?.let {
            val id = it.optString("Id")
            ArtistLite(id, it.optString("Name"), s.server + "/Items/" + id + "/Images/Primary?maxHeight=640&quality=90&api_key=" + s.token)
        }
    }
}

fun openArtistByName(vm: MainVM, jelly: Jelly?, name: String) {
    vm.album = null
    vm.playlist = null
    vm.showNow = false
    SeeAllNav.kind = null
    PodcastNav.reset()
    if (vm.offline || jelly == null) {
        openArtistPage(vm.viewModelScope, vm, jelly, ArtistLite("", name, ""))
        return
    }
    vm.viewModelScope.launch {
        val found = try {
            lookupArtist(vm, name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("artist", "Could not look up $name: ${e.message}")
            null
        }
        openArtistPage(vm.viewModelScope, vm, jelly, found ?: ArtistLite("", name, ""))
    }
}

@Composable
fun ArtistLinks(vm: MainVM, names: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val jelly = rememberJelly(vm)
    val parts = remember(names) { splitArtists(names) }
    val text = remember(parts) {
        buildAnnotatedString {
            parts.forEachIndexed { i, n ->
                if (i > 0) append(", ")
                pushStringAnnotation("artist", n)
                append(n)
                pop()
            }
        }
    }
    if (!enabled || parts.isEmpty()) {
        Text(names, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
    } else {
        ClickableText(
            text,
            modifier = modifier,
            style = style.copy(color = color),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            onClick = { off ->
                val n = text.getStringAnnotations("artist", off, off).firstOrNull()?.item
                if (n != null) openArtistByName(vm, jelly, n)
            },
        )
    }
}
