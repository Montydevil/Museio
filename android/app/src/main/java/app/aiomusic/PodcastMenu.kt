package app.aiomusic

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private val PodGrey = Color(0xFFB3B3B3)
private val PodDim = Color(0xFF777777)

object PodcastDownloads {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val active = mutableStateMapOf<String, Boolean>()
    val version = mutableIntStateOf(0)

    private fun target(ctx: Context, e: Episode): File {
        val dir = File(ctx.filesDir, "podcasts")
        dir.mkdirs()
        val hash = MessageDigest.getInstance("SHA-1").digest(e.id.toByteArray()).joinToString("") { "%02x".format(it) }
        val ext = (Uri.parse(e.audio).lastPathSegment ?: "").substringAfterLast('.', "")
        val safe = if (ext.length in 2..4 && ext.all { it.isLetterOrDigit() }) ext.lowercase() else "mp3"
        return File(dir, "$hash.$safe")
    }

    fun fileFor(ctx: Context, e: Episode): File? {
        if (version.intValue < 0) return null
        val f = target(ctx, e)
        return if (f.exists() && f.length() > 0L) f else null
    }

    fun has(ctx: Context, e: Episode): Boolean = fileFor(ctx, e) != null

    fun uriFor(ctx: Context, e: Episode): String {
        val f = fileFor(ctx, e)
        return if (f != null) Uri.fromFile(f).toString() else e.audio
    }

    fun remove(ctx: Context, e: Episode) {
        target(ctx, e).delete()
        version.intValue = version.intValue + 1
    }

    suspend fun download(ctx: Context, e: Episode): Boolean = withContext(Dispatchers.IO) {
        val out = target(ctx, e)
        val part = File(out.parentFile, out.name + ".part")
        try {
            val url = if (e.audio.startsWith("http://")) "https://" + e.audio.removePrefix("http://") else e.audio
            http.newCall(Request.Builder().url(url).header("User-Agent", "Museio").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val body = r.body ?: throw IOException("Empty response")
                part.outputStream().use { o -> body.byteStream().use { it.copyTo(o) } }
            }
            if (!part.renameTo(out)) throw IOException("Could not save the file")
            true
        } catch (x: CancellationException) {
            part.delete()
            throw x
        } catch (x: Exception) {
            Logs.w("podcasts", "Download failed: ${x.message}")
            part.delete()
            false
        }
    }
}

private fun podcastItem(ctx: Context, p: Podcast, e: Episode): MediaItem {
    val md = MediaMetadata.Builder().setTitle(e.title).setArtist(p.title).setAlbumTitle(p.title)
        .setExtras(Bundle().apply { putString("feed", p.feed); putString("art", p.art); putString("author", p.author) })
    if (e.art.isNotBlank()) md.setArtworkUri(Uri.parse(e.art))
    return MediaItem.Builder().setMediaId(e.id).setUri(PodcastDownloads.uriFor(ctx, e)).setMediaMetadata(md.build()).build()
}

@Composable
private fun PodMenuRow(icon: ImageVector, label: String, enabled: Boolean = true, sub: String = "", onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onClick() }.padding(horizontal = 28.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (enabled) PodGrey else PodDim, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = if (enabled) Color.White else PodDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, fontSize = 13.sp, color = PodDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastEpisodeMenu(vm: MainVM, p: Podcast, e: Episode, onClose: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val downloaded = PodcastDownloads.has(ctx, e)
    val busy = PodcastDownloads.active[e.id] == true
    val played = PodcastStore.isPlayed(e.id)

    fun toast(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show()

    ModalBottomSheet(
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        onDismissRequest = onClose,
        containerColor = Color(0xFF1F1F1F),
        contentColor = Color.White,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            if (!played) {
                PodMenuRow(Icons.Filled.Check, "Mark as finished") {
                    PodcastStore.load(ctx)
                    PodcastStore.markPlayed(ctx, e.id)
                    toast("Marked as finished")
                    onClose()
                }
            }
            if (played || PodcastStore.progress[e.id] != null) {
                PodMenuRow(Icons.Filled.Replay, "Start from beginning") {
                    PodcastStore.load(ctx)
                    PodcastStore.clearProgress(ctx, e.id)
                    vm.playMediaItems(listOf(podcastItem(ctx, p, e)), 0)
                    onClose()
                }
            }
            PodMenuRow(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to Queue") {
                val ok = vm.addQueueItem(podcastItem(ctx, p, e))
                toast(if (ok) "Added to queue" else "Could not add to the queue")
                onClose()
            }
            if (downloaded) {
                PodMenuRow(Icons.Filled.Delete, "Remove download") {
                    PodcastDownloads.remove(ctx, e)
                    toast("Download removed")
                    onClose()
                }
            } else {
                val sub = if (busy) "Downloading..." else if (vm.offline) "Turn off offline mode" else ""
                PodMenuRow(Icons.Filled.Download, "Download Episode", !busy && !vm.offline, sub) {
                    onClose()
                    PodcastDownloads.active[e.id] = true
                    toast("Downloading episode")
                    vm.viewModelScope.launch {
                        try {
                            val ok = PodcastDownloads.download(ctx, e)
                            if (ok) PodcastDownloads.version.intValue = PodcastDownloads.version.intValue + 1
                            toast(if (ok) "Episode downloaded" else "Could not download the episode")
                        } finally {
                            PodcastDownloads.active.remove(e.id)
                        }
                    }
                }
            }
        }
    }
}
