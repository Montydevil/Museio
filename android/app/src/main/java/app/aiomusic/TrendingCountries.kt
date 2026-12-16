package app.aiomusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class CountryTrend(val code: String, val tracks: List<TrackLite>, val msg: String)

@Composable
fun TrendingCountries(vm: MainVM) {
    var adding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val all = remember { Charts.countries() }
    val shown = all.filter { it.first !in vm.countries && (query.isBlank() || it.second.contains(query.trim(), ignoreCase = true)) }
    val rowShape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth()) {
        vm.countries.forEach { code ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Charts.countryName(code), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.removeCountry(code) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            }
        }
        TextButton(onClick = { adding = !adding; query = "" }) {
            Text(
                if (adding) "Cancel" else if (vm.countries.isEmpty()) "Add a country" else "Add another country",
                color = acc,
            )
        }
        if (adding) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Country") },
                placeholder = { Text("Type to search") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier.fillMaxWidth().heightIn(max = 280.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF1B1B20).copy(alpha = 0.86f))
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
            ) {
                if (shown.isEmpty()) {
                    Text("No matching country", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(12.dp))
                }
                shown.forEach { (code, name) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            .clip(rowShape)
                            .background(Color.White.copy(alpha = 0.07f))
                            .clickable {
                                vm.addCountry(code)
                                adding = false
                                query = ""
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        ChartExportRow(vm)
    }
}
