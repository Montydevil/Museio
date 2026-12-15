package app.aiomusic

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException

val HomeHeaderHeight = 72.dp

@Composable
fun MonoLogo(width: Dp, color: Color) {
    Canvas(Modifier.size(width, width * (532f / 620f))) {
        val s = size.width / 620f
        val bars = listOf(
            floatArrayOf(202.5f, 358.5f, 307f),
            floatArrayOf(335.5f, 246f, 532f),
            floatArrayOf(468.5f, 327.5f, 369f),
            floatArrayOf(601.5f, 246f, 532f),
            floatArrayOf(734.5f, 358.5f, 307f),
        )
        for (b in bars) {
            drawRoundRect(
                color = color,
                topLeft = Offset((b[0] - 202f) * s, (b[1] - 246f) * s),
                size = Size(87f * s, b[2] * s),
                cornerRadius = CornerRadius(43.5f * s, 43.5f * s),
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 16.sp, color = color)
    }
}

@Composable
private fun ServerInfoDialog(server: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val offline = remember { Store(ctx.applicationContext as android.app.Application).offline }
    var info by remember { mutableStateOf<ServerInfo?>(null) }
    var error by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(!offline) }
    LaunchedEffect(server) {
        if (offline) return@LaunchedEffect
        checking = true
        error = ""
        try {
            info = Connect.verify(server)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not connect"
        }
        checking = false
    }
    val unavailable = if (offline) "Unavailable in offline mode" else "Unavailable"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Server") },
        text = {
            Column {
                InfoLine("Server name", info?.name ?: if (checking) "Checking..." else unavailable)
                InfoLine("Server version", info?.version?.ifBlank { "Unknown" } ?: if (checking) "Checking..." else unavailable)
                InfoLine("Address", server)
                when {
                    offline -> InfoLine("Connection", "Not connected (offline mode)", MaterialTheme.colorScheme.onSurfaceVariant)
                    checking -> InfoLine("Connection", "Checking...")
                    info != null -> InfoLine("Connection", "Connected", Color(0xFF34C759))
                    else -> InfoLine("Connection", "Not connected: $error", MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun HomeHeader(state: LazyListState, server: String, modifier: Modifier = Modifier, vm: MainVM? = null) {
    val range = with(LocalDensity.current) { 90.dp.toPx() }
    val t by remember(state, range) {
        derivedStateOf {
            val raw = if (state.firstVisibleItemIndex > 0) range else state.firstVisibleItemScrollOffset.toFloat()
            (raw / range).coerceIn(0f, 1f)
        }
    }
    var showInfo by remember { mutableStateOf(false) }
    val host = server.removePrefix("https://").removePrefix("http://").trimEnd('/')
    Row(
        modifier.fillMaxWidth()
            .height(HomeHeaderHeight - 24.dp * t)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoLogo(44.dp - 20.dp * t, MaterialTheme.colorScheme.onBackground)
        if (t < 1f) {
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier.graphicsLayer { alpha = (1f - t * 1.5f).coerceIn(0f, 1f) }
                    .clickable(enabled = t < 0.6f) { showInfo = true },
            ) {
                Text("Museio", fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (host.isNotEmpty()) {
                    Text(
                        host, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (vm != null && vm.error.isNotEmpty() && !vm.offline && t < 0.8f) {
            Spacer(Modifier.width(10.dp))
            OutlinedButton(
                onClick = { vm.loadHome() },
                enabled = !vm.loadingHome,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = acc),
                modifier = Modifier.height(34.dp),
            ) {
                Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp), tint = acc)
                Spacer(Modifier.width(4.dp))
                Text(if (vm.loadingHome) "Connecting..." else "Reconnect", fontSize = 12.sp, color = acc)
            }
        }
    }
    if (showInfo) ServerInfoDialog(server) { showInfo = false }
}
