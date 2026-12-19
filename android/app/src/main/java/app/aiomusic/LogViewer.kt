package app.aiomusic

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogViewer(vm: MainVM) {
    BackHandler { vm.showLogs = false }
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var minutes by remember { mutableStateOf(2) }
    var autoTopic by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var pending by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            now = System.currentTimeMillis()
        }
    }
    val tag = if (autoTopic) Logs.AUTO else null
    val shown = Logs.lines.filter { it.ts >= now - minutes * 60_000L && (tag == null || it.tag == tag) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(pending.toByteArray()) }
                Toast.makeText(ctx, "Log saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Logs.w("logs", "Could not save the log: ${e.message}")
                Toast.makeText(ctx, "Could not save the log", Toast.LENGTH_LONG).show()
            }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(shown.size, minutes, autoTopic) {
        if (shown.isNotEmpty()) listState.scrollToItem(shown.lastIndex)
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.showLogs = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = acc) }
            Text("Logs", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !autoTopic, onClick = { autoTopic = false }, label = { Text("All logs") })
            FilterChip(selected = autoTopic, onClick = { autoTopic = true }, label = { Text("Android Auto") })
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = minutes == 2, onClick = { minutes = 2 }, label = { Text("Last 2 minutes") })
            FilterChip(selected = minutes == 20, onClick = { minutes = 20 }, label = { Text("Last 20 minutes") })
        }
        Text(
            if (autoTopic) {
                "${shown.size} Android Auto lines. These are Museio's side only: connections, browsing, playback and button commands. Copy and Download use the range selected above."
            } else {
                "${shown.size} lines. Copy and Download use the range selected above. The last 20 minutes are kept."
            },
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(Logs.text(minutes, tag)))
                    Toast.makeText(ctx, "Copied the last $minutes minutes", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
            ) { Text(if (autoTopic) "Copy Android Auto logs" else "Copy") }
            OutlinedButton(onClick = {
                pending = Logs.text(minutes, tag)
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                save.launch("museio-${if (autoTopic) "auto-" else ""}log-${minutes}min-$stamp.txt")
            }) { Text("Download") }
            TextButton(onClick = { Logs.clear() }) { Text("Clear", color = MaterialTheme.colorScheme.error) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (autoTopic) "Android Auto verbose logging" else "Verbose logging", Modifier.weight(1f))
            if (autoTopic) {
                Switch(
                    checked = Logs.autoVerbose, onCheckedChange = { Logs.changeAutoVerbose(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = acc),
                )
            } else {
                Switch(
                    checked = Logs.verbose, onCheckedChange = { vm.toggleVerbose(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = acc),
                )
            }
        }
        if (shown.isEmpty()) {
            Text(
                if (autoTopic) "No Android Auto lines in this range. Turn on Android Auto verbose logging, then use the car." else "No log lines in this range",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            items(shown) { l ->
                val c = when (l.level) {
                    "ERROR" -> MaterialTheme.colorScheme.error
                    "WARN" -> Color(0xFFE0A030)
                    "DEBUG" -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Text(
                    "${l.time} ${l.level} ${l.tag}: ${l.msg}",
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, color = c,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}
