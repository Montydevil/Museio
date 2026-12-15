package app.aiomusic

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun TrackDlMark(vm: MainVM, id: String) {
    val prog = vm.dl.progress[id]
    if (prog != null) {
        val shown by animateFloatAsState(prog.coerceIn(0f, 1f), label = "dlProgress")
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = shown, modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = acc)
            DownloadedMark(sizeDp = 12.dp, tint = acc)
        }
    } else if (vm.dl.files.containsKey(id)) {
        DownloadedMark()
    }
}
