package app.aiomusic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HomeBanner(server: String, modifier: Modifier = Modifier) {
    val host = server.removePrefix("https://").removePrefix("http://").trimEnd('/')
    Row(
        modifier.fillMaxWidth()
            .height(HomeHeaderHeight)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoLogo(44.dp, MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.width(12.dp))
        Column {
            Text("Museio", fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (host.isNotEmpty()) {
                Text(
                    host, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
