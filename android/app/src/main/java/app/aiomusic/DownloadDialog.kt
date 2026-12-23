package app.aiomusic

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class DlItem(val id: String, val ms: Long)

class DownloadPlan(val items: List<DlItem>, val run: suspend (Jelly, DlFormat, Int) -> Unit)

object DownloadControl {
    var job: Job? = null
}

fun planForAlbum(vm: MainVM, a: AlbumFull): DownloadPlan =
    DownloadPlan(a.tracks.map { DlItem(it.id, it.lengthMs ?: 0L) }) { j, f, k -> vm.dl.download(j, a, a.tracks, f, k) }

fun planForTracks(vm: MainVM, tracks: List<TrackLite>): DownloadPlan =
    DownloadPlan(tracks.distinctBy { it.id }.map { DlItem(it.id, it.lengthMs ?: 0L) }) { j, f, k -> vm.dl.downloadTracks(j, tracks, f, k) }

@Composable
fun DownloadAction(vm: MainVM, title: String, ids: List<String>? = null, load: suspend () -> DownloadPlan) {
    if (Platform.tv) return
    if (vm.offline) return
    var open by remember { mutableStateOf(false) }
    val have = vm.dl.files.size
    val done = remember(ids, have) { ids != null && ids.isNotEmpty() && ids.all { vm.dl.files.containsKey(it) } }
    IconButton(onClick = { open = true }) {
        DownloadedMark(
            sizeDp = 24.dp,
            tint = if (done) acc else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
    }
    if (open) DownloadDialog(vm, title, load) { open = false }
}

@Composable
private fun FormatRow(label: String, size: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled) { onClick() }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = acc))
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(size, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun DownloadDialog(vm: MainVM, title: String, load: suspend () -> DownloadPlan, onClose: () -> Unit) {
    val jelly = rememberJelly(vm)
    val dl = vm.dl
    val running = dl.busy
    var plan by remember { mutableStateOf<DownloadPlan?>(null) }
    var pendingCount by remember { mutableStateOf(0) }
    var pendingMs by remember { mutableStateOf(0L) }
    var flac by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf("") }
    var choice by remember { mutableStateOf<DlFormat?>(null) }
    var sawRunning by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (dl.busy) return@LaunchedEffect
        try {
            val p = load()
            val pending = p.items.filter { !dl.isDownloaded(it.id) }
            pendingCount = pending.size
            pendingMs = pending.sumOf { it.ms }
            plan = p
            flac = DownloadSizes.flacBytes(vm, pending.map { it.id })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("downloads", "Could not prepare the download: ${e.message}")
            error = e.message ?: "Could not prepare the download"
        }
    }
    LaunchedEffect(running) {
        if (running) sawRunning = true else if (sawRunning) onClose()
    }

    val ready = plan != null && error.isEmpty()
    val nothingToDo = ready && pendingCount == 0
    val canStart = ready && !nothingToDo && !running && choice != null && jelly != null
    val opusSize = DownloadSizes.opusBytes(pendingMs, vm.kbps)
    val flacText = when {
        !ready -> "Calculating..."
        flac == null -> "Calculating..."
        flac == 0L -> "Size unknown"
        else -> "~${fmtSize(flac ?: 0L)}"
    }
    val opusText = if (!ready) "Calculating..." else "~${fmtSize(opusSize)}"

    AlertDialog(
        onDismissRequest = { if (!running) onClose() },
        title = { Text("Download $title", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                if (running) {
                    Text("Downloading ${dl.batchDone} of ${dl.batchTotal} tracks", fontSize = 15.sp)
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = if (dl.batchTotal > 0) dl.batchDone.toFloat() / dl.batchTotal else 0f,
                        color = acc,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (error.isNotEmpty()) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                } else if (nothingToDo) {
                    Text("Everything here is already downloaded.")
                } else {
                    Text(
                        if (ready) "$pendingCount track(s) to download. Choose a format." else "Getting track details...",
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    FormatRow("FLAC (original quality)", flacText, choice == DlFormat.FLAC, ready) { choice = DlFormat.FLAC }
                    FormatRow("Opus ${vm.kbps} kbps", opusText, choice == DlFormat.OPUS, ready) { choice = DlFormat.OPUS }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val p = plan
                    val f = choice
                    val j = jelly
                    if (p != null && f != null && j != null) {
                        DownloadControl.job = vm.viewModelScope.launch {
                            try {
                                p.run(j, f, vm.kbps)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                vm.status = e.message ?: "Download failed"
                            }
                        }
                        onClose()
                        onClose()
                    }
                },
                enabled = canStart,
                colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
            ) { Text(if (running) "Downloading..." else "Download") }
        },
        dismissButton = {
            TextButton(onClick = {
                if (running) DownloadControl.job?.cancel()
                onClose()
            }) { Text(if (running) "Cancel download" else "Cancel") }
        },
    )
}
