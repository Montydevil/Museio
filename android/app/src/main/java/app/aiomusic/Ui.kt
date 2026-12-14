package app.aiomusic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

val Accent = Color(0xFFFA2D48)
private val Placeholder = Color(0xFF8E8E93)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(
            primary = Accent, background = Color.Black, surface = Color(0xFF1C1C1E),
            onBackground = Color.White, onSurface = Color.White,
            surfaceVariant = Color(0xFF2C2C2E), onSurfaceVariant = Color(0xFF9A9AA0),
        )
    } else {
        lightColorScheme(
            primary = Accent, background = Color.White, surface = Color.White,
            onBackground = Color.Black, onSurface = Color.Black,
            surfaceVariant = Color(0xFFF2F2F7), onSurfaceVariant = Color(0xFF6D6D72),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

fun fmt(ms: Long?): String {
    if (ms == null || ms <= 0) return ""
    val s = ms / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

fun fmtSize(b: Long): String = when {
    b >= 1_000_000_000L -> String.format(java.util.Locale.US, "%.1f GB", b / 1e9)
    b >= 1_000_000L -> String.format(java.util.Locale.US, "%.0f MB", b / 1e6)
    else -> "${b / 1000} KB"
}

@Composable
fun UpdateBanner(vm: MainVM, modifier: Modifier) {
    val u = vm.update
    if (u == null || vm.updateDismissed) return
    Surface(
        modifier.statusBarsPadding().padding(12.dp).fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("Update available: ${u.version}", fontWeight = FontWeight.SemiBold)
            Text("You have ${vm.appVersion}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (vm.updating) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = vm.updateProgress, color = Accent, modifier = Modifier.fillMaxWidth())
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { vm.updateDismissed = true }) { Text("Later") }
                    Button(
                        onClick = { vm.installUpdate() },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
                    ) { Text("Update") }
                }
            }
            if (vm.updateMsg.isNotEmpty()) {
                Text(vm.updateMsg, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun AppRoot(vm: MainVM) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) vm.checkUpdate(false)
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            !vm.signedIn -> LoginScreen(vm)
            vm.showLogs -> LogsScreen(vm)
            vm.showDownloads -> DownloadsScreen(vm)
            vm.showSettings -> SettingsScreen(vm)
            else -> MainScaffold(vm)
        }
        UpdateBanner(vm, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
fun LoginScreen(vm: MainVM) {
    var server by remember { mutableStateOf(vm.store.server) }
    var user by remember { mutableStateOf(vm.store.userName) }
    var pass by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Spacer(Modifier.height(32.dp))
        Text("Museio", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text("Sign in to your Jellyfin server", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = server, onValueChange = { server = it },
            label = { Text("Jellyfin server") },
            placeholder = { Text("http://192.168.1.10:8096") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = user, onValueChange = { user = it },
            label = { Text("Username") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = pass, onValueChange = { pass = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.signIn(server, user, pass) }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { vm.signIn(server, user, pass) },
            enabled = !vm.busy && server.isNotBlank() && user.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(50.dp),
        ) { Text(if (vm.busy) "Signing in..." else "Sign in", fontWeight = FontWeight.SemiBold) }
        if (vm.error.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(vm.error, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun QualityRow(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = Accent))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontSize = 17.sp)
            Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun NavRow(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp)
            Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountryDropdown(vm: MainVM) {
    val all = remember { Charts.countries() }
    val current = if (vm.country.isEmpty()) "" else Charts.countryName(vm.country)
    var expanded by remember { mutableStateOf(false) }
    var query by remember(vm.country) { mutableStateOf(current) }
    val shown = if (!expanded || query == current) all else all.filter { it.second.contains(query, ignoreCase = true) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it; expanded = true },
            label = { Text("Country") },
            placeholder = { Text("Select a country") },
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false; query = current }) {
            shown.forEach { (code, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        query = name
                        expanded = false
                        vm.setCountry(code)
                    },
                )
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: MainVM) {
    BackHandler { vm.showSettings = false }
    var hist by remember { mutableStateOf(vm.historyCount()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.showSettings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Accent) }
            Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        Text("Account", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("${vm.userName} on ${vm.store.server}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { vm.signOut() }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(20.dp))
        Text("Offline", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Offline mode", fontSize = 17.sp)
                Text(
                    "Uses no network. Only downloaded music is shown and played.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = vm.offline, onCheckedChange = { vm.switchOffline(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = Accent),
            )
        }
        val dlSize = remember(vm.dl.albums) { fmtSize(vm.dl.sizeBytes()) }
        NavRow("Downloads", "${vm.dl.albums.size} album(s), $dlSize") { vm.showDownloads = true }
        Spacer(Modifier.height(20.dp))
        Text("Trending", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Pick a country to see its chart on Listen Now. Museio asks the chart provider for only that country and sends nothing else. Your country and listening history stay on this device.",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        CountryDropdown(vm)
        if (vm.country.isNotEmpty()) {
            TextButton(onClick = { vm.setCountry("") }) { Text("Remove country", color = MaterialTheme.colorScheme.error) }
        }
        NavRow("Clear listening history", "$hist track(s) remembered on this device") {
            vm.clearHistory()
            hist = 0
        }
        Spacer(Modifier.height(20.dp))
        Text("Streaming quality", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        QualityRow("Lossless (FLAC)", "Original quality. This is the default.", !vm.opus) { vm.setOpus(false) }
        QualityRow("Opus (transcoded)", "Uses less data. Your server converts each track as you play it.", vm.opus) { vm.setOpus(true) }
        if (vm.opus) {
            Spacer(Modifier.height(8.dp))
            Text("Opus bitrate", fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(96, 128, 192, 256).forEach { k ->
                    val sel = vm.kbps == k
                    Button(
                        onClick = { vm.setKbps(k) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (sel) Accent else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("$k") }
                }
            }
            Text("kbps", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Text("Streaming changes apply to the next album or track you start.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Text("Updates", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        NavRow(
            "Check for updates",
            "Version ${vm.appVersion}" + (if (vm.updateMsg.isNotEmpty()) ". ${vm.updateMsg}" else ""),
        ) { vm.checkUpdate(true) }
        if (vm.update != null) {
            Button(
                onClick = { vm.installUpdate() },
                enabled = !vm.updating,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
            ) { Text(if (vm.updating) "Downloading..." else "Install ${vm.update?.version}") }
        }
        Spacer(Modifier.height(20.dp))
        Text("Diagnostics", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        NavRow("Logs", "Alpha build. View, copy and clear logs.") { vm.showLogs = true }
    }
}

@Composable
fun LogsScreen(vm: MainVM) {
    BackHandler { vm.showLogs = false }
    val clip = LocalClipboardManager.current
    val list = Logs.lines.toList().asReversed()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.showLogs = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Accent) }
            Text("Logs", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "Alpha build. ${list.size} entries this session.",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Verbose logging", fontSize = 17.sp)
                Text(
                    "Adds request URLs, timings and player details. Passwords and keys are never logged.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = Logs.verbose, onCheckedChange = { vm.toggleVerbose(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = Accent),
            )
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { clip.setText(AnnotatedString(Logs.text())) }) { Text("Copy") }
            OutlinedButton(onClick = { Logs.clear() }) { Text("Clear") }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            items(list) { l ->
                val c = when (l.level) {
                    "ERROR" -> MaterialTheme.colorScheme.error
                    "WARN" -> Color(0xFFFFB300)
                    "DEBUG" -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Text(
                    "${l.time}  ${l.tag}: ${l.msg}",
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = c,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
fun DownloadsScreen(vm: MainVM) {
    BackHandler { vm.showDownloads = false }
    val size = remember(vm.dl.albums) { fmtSize(vm.dl.sizeBytes()) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.showDownloads = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Accent) }
            Text("Downloads", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "${vm.dl.albums.size} album(s), $size",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
        )
        if (vm.dl.albums.isEmpty()) {
            Text(
                "Nothing downloaded yet. Open an album and tap Download.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(vm.dl.albums) { d ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        vm.showDownloads = false
                        vm.showSettings = false
                        vm.openAlbum(d.info)
                    }.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = d.info.cover, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Placeholder),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.info.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${d.info.artist} - ${d.tracks.size} track(s)",
                            maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { vm.removeAlbumDownload(d.info.id) }) {
                        Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
fun MainScaffold(vm: MainVM) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = vm.showNow) { vm.showNow = false }
    BackHandler(enabled = !vm.showNow && vm.album != null) { vm.album = null }
    BackHandler(enabled = !vm.showNow && vm.album == null && vm.playlist != null) { vm.playlist = null }
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column {
                    if (vm.hasNow) MiniPlayer(vm)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        val colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Accent, selectedTextColor = Accent, indicatorColor = Color.Transparent,
                        )
                        NavigationBarItem(tab == 0, { tab = 0; vm.album = null; vm.playlist = null }, { Icon(Icons.Filled.Home, null) }, label = { Text("Listen Now") }, colors = colors)
                        NavigationBarItem(tab == 1, { tab = 1; vm.album = null; vm.playlist = null }, { Icon(Icons.Filled.Search, null) }, label = { Text("Search") }, colors = colors)
                        NavigationBarItem(tab == 2, { tab = 2; vm.album = null; vm.playlist = null }, { Icon(Icons.Filled.LibraryMusic, null) }, label = { Text("Library") }, colors = colors)
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                val a = vm.album
                val pl = vm.playlist
                if (a != null) {
                    AlbumScreen(vm, a)
                } else if (pl != null) {
                    PlaylistScreen(vm, pl)
                } else when (tab) {
                    0 -> HomeScreen(vm)
                    1 -> SearchScreen(vm)
                    else -> LibraryScreen(vm)
                }
            }
        }
        AnimatedVisibility(
            visible = vm.showNow,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) { NowPlaying(vm) }
    }
}

@Composable
fun AlbumCard(a: AlbumLite, onClick: () -> Unit) {
    Column(Modifier.width(160.dp).clickable { onClick() }) {
        AsyncImage(
            model = a.cover, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(160.dp).clip(RoundedCornerShape(8.dp)).background(Placeholder),
        )
        Spacer(Modifier.height(6.dp))
        Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
        Text(a.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun TrackCard(t: TrackLite, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clickable { onClick() }) {
        AsyncImage(
            model = t.cover, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(140.dp).clip(RoundedCornerShape(8.dp)).background(Placeholder),
        )
        Spacer(Modifier.height(6.dp))
        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
        Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PlaylistCard(p: PlaylistLite, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clickable { onClick() }) {
        AsyncImage(
            model = p.cover, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(140.dp).clip(RoundedCornerShape(8.dp)).background(Placeholder),
        )
        Spacer(Modifier.height(6.dp))
        Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
        Text("${p.count} tracks", maxLines = 1, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AlbumRow(a: AlbumLite, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = a.cover, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Placeholder),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(a.artist, a.year).filter { it.isNotBlank() }.joinToString(" - "),
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SectionHeader(title: String, trailing: String? = null, onTrailing: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp, 8.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (trailing != null) {
            TextButton(onClick = onTrailing) { Text(trailing, color = Accent) }
        }
    }
}

private fun LazyListScope.trackSection(
    title: String,
    tracks: List<TrackLite>,
    emptyText: String,
    trailing: String? = null,
    onTrailing: () -> Unit = {},
    onPlay: (Int) -> Unit,
) {
    item {
        Column(Modifier.fillMaxWidth()) {
            SectionHeader(title, trailing, onTrailing)
            if (tracks.isEmpty()) {
                if (emptyText.isNotEmpty()) {
                    Text(
                        emptyText, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            } else {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(tracks) { i, t -> TrackCard(t) { onPlay(i) } }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(vm: MainVM) {
    val sections = if (vm.offline) {
        listOf("Downloaded" to vm.dl.albums.map { it.info }).filter { it.second.isNotEmpty() }
    } else {
        listOf("Recently Added" to vm.recent, "Discover" to vm.discover).filter { it.second.isNotEmpty() }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Text("Listen Now", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)) }
        if (vm.offline) {
            item { Text("Offline mode. Showing downloads only.", color = Accent, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
        if (vm.status.isNotEmpty()) {
            item { Text(vm.status, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }
        trackSection(
            title = "Recommended for You",
            tracks = vm.recommended,
            emptyText = if (vm.recoLoading) "Building your mix..." else "Play some music and your mix will appear here.",
            trailing = "Refresh",
            onTrailing = { vm.loadRecommended(true) },
            onPlay = { vm.playList(vm.recommended, it) },
        )
        trackSection(
            title = "Trending - Global",
            tracks = vm.trendGlobal,
            emptyText = if (vm.trendLoading && vm.trendGlobalMsg.isEmpty()) "Loading..." else vm.trendGlobalMsg,
            onPlay = { vm.playList(vm.trendGlobal, it) },
        )
        if (vm.country.isNotEmpty()) {
            trackSection(
                title = "Trending - ${Charts.countryName(vm.country)}",
                tracks = vm.trendLocal,
                emptyText = if (vm.trendLoading && vm.trendLocalMsg.isEmpty()) "Loading..." else vm.trendLocalMsg,
                onPlay = { vm.playList(vm.trendLocal, it) },
            )
        }
        if (vm.playlists.isNotEmpty()) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    SectionHeader("Playlists")
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(vm.playlists) { p -> PlaylistCard(p) { vm.openPlaylist(p) } }
                    }
                }
            }
        }
        if (sections.isEmpty()) {
            item {
                Text(
                    if (vm.offline) "Nothing downloaded yet. Turn off offline mode, open an album and tap Download."
                    else if (vm.loadingHome) "Loading..."
                    else "No albums found. Check that your Jellyfin music library has finished scanning.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
                )
                if (vm.error.isNotEmpty()) Text(vm.error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
        }
        items(sections) { (title, list) ->
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 8.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(list) { AlbumCard(it) { vm.openAlbum(it) } }
            }
        }
    }
}

@Composable
fun SearchScreen(vm: MainVM) {
    var q by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Text("Search", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp))
        OutlinedTextField(
            value = q, onValueChange = { q = it },
            placeholder = { Text(if (vm.offline) "Search downloads" else "Albums, artists") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.search(q) }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (vm.searching) Text("Searching...", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (vm.error.isNotEmpty()) Text(vm.error, modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        LazyColumn(Modifier.fillMaxSize()) {
            items(vm.results) { AlbumRow(it) { vm.openAlbum(it) } }
        }
    }
}

@Composable
fun LibraryScreen(vm: MainVM) {
    LaunchedEffect(vm.offline) { if (!vm.offline && vm.library.isEmpty()) vm.loadLibrary() }
    val list = if (vm.offline) vm.dl.albums.map { it.info } else vm.library
    LazyColumn(Modifier.fillMaxSize()) {
        item { Text("Library", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)) }
        item {
            Row(
                Modifier.fillMaxWidth().clickable { vm.showSettings = true }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Settings, null, tint = Accent)
                Spacer(Modifier.width(14.dp))
                Text("Settings", fontSize = 18.sp)
            }
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().clickable { vm.showDownloads = true }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Download, null, tint = Accent)
                Spacer(Modifier.width(14.dp))
                Text("Downloads", fontSize = 18.sp)
            }
            HorizontalDivider()
            Text(
                if (vm.offline) "Downloaded albums" else "Albums",
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp),
            )
        }
        items(list) { AlbumRow(it) { vm.openAlbum(it) } }
        item {
            if (!vm.offline && !vm.libraryDone) {
                TextButton(onClick = { vm.loadLibrary() }, modifier = Modifier.padding(8.dp)) {
                    Text(if (vm.loadingLibrary) "Loading..." else "Load more", color = Accent)
                }
            }
        }
    }
}

@Composable
fun PillButton(label: String, icon: ImageVector, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = Accent),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.width(150.dp).height(46.dp),
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(6.dp))
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun WideButton(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = Accent),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.width(312.dp).height(46.dp),
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(6.dp))
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun PlaylistScreen(vm: MainVM, p: PlaylistFull) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth()) {
                    IconButton(onClick = { vm.playlist = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Accent) }
                }
                AsyncImage(
                    model = p.info.cover, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(220.dp).shadow(12.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(Placeholder),
                )
                Spacer(Modifier.height(16.dp))
                Text(p.info.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text("${p.tracks.size} tracks", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Play", Icons.Filled.PlayArrow) { vm.playList(p.tracks, 0) }
                    PillButton("Shuffle", Icons.Filled.Shuffle) {
                        if (p.tracks.isNotEmpty()) vm.playList(p.tracks, p.tracks.indices.random(), true)
                    }
                }
                if (vm.status.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(vm.status, fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (p.tracks.isEmpty()) {
            item { Text("This playlist is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
        }
        itemsIndexed(p.tracks) { i, t ->
            val on = vm.nowId == t.id
            Row(Modifier.fillMaxWidth().clickable { vm.playList(p.tracks, i) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", modifier = Modifier.width(32.dp), color = if (on) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) Accent else MaterialTheme.colorScheme.onSurface)
                    Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(fmt(t.lengthMs), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            HorizontalDivider(Modifier.padding(start = 48.dp))
        }
    }
}

@Composable
fun AlbumScreen(vm: MainVM, a: AlbumFull) {
    val info = a.info
    val have = a.tracks.count { vm.dl.files.containsKey(it.id) }
    val working = a.tracks.any { vm.dl.progress.containsKey(it.id) }
    val all = a.tracks.isNotEmpty() && have == a.tracks.size
    var q by remember { mutableStateOf("") }
    var applied by remember { mutableStateOf("") }
    LaunchedEffect(q) {
        delay(300)
        applied = q.trim()
    }
    val shown = a.tracks.withIndex().filter {
        applied.isEmpty() || it.value.title.contains(applied, ignoreCase = true) || it.value.artist.contains(applied, ignoreCase = true)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth()) {
                    IconButton(onClick = { vm.album = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Accent) }
                }
                AsyncImage(
                    model = info.cover, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(260.dp).shadow(12.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(Placeholder),
                )
                Spacer(Modifier.height(16.dp))
                Text(info.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(info.artist, fontSize = 20.sp, color = Accent, textAlign = TextAlign.Center)
                if (info.year.isNotBlank()) Text(info.year, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Play", Icons.Filled.PlayArrow) { vm.playAlbum(false) }
                    PillButton("Shuffle", Icons.Filled.Shuffle) { vm.playAlbum(true) }
                }
                Spacer(Modifier.height(10.dp))
                if (working) {
                    WideButton("Downloading...", Icons.Filled.Download, false) { }
                } else if (all || (vm.offline && have > 0)) {
                    WideButton("Remove download", Icons.Filled.Delete, true) { vm.removeAlbumDownload(info.id) }
                } else if (!vm.offline) {
                    WideButton(if (have > 0) "Download remaining" else "Download", Icons.Filled.Download, true) { vm.downloadAlbum() }
                }
                if (vm.status.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(vm.status, fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (a.tracks.size > 1) {
            item {
                OutlinedTextField(
                    value = q, onValueChange = { q = it },
                    placeholder = { Text("Search in album") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        if (shown.isEmpty()) {
            item { Text("No tracks match.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
        }
        items(shown) { iv ->
            val i = iv.index
            val t = iv.value
            val on = vm.nowId == t.id
            val prog = vm.dl.progress[t.id]
            val has = vm.dl.files.containsKey(t.id)
            Row(Modifier.fillMaxWidth().clickable { vm.play(i) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${t.number}", modifier = Modifier.width(32.dp), color = if (on) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) Accent else MaterialTheme.colorScheme.onSurface)
                Text(fmt(t.lengthMs), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    if (prog != null) {
                        CircularProgressIndicator(progress = prog, modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Accent)
                    } else if (has) {
                        Icon(Icons.Filled.DownloadDone, null, tint = Accent, modifier = Modifier.size(20.dp))
                    } else if (!vm.offline) {
                        IconButton(onClick = { vm.downloadTrack(t) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Filled.Download, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(start = 48.dp))
        }
    }
}

@Composable
fun MiniPlayer(vm: MainVM) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().clickable { vm.showNow = true }) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = vm.nowArt, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(Placeholder),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(vm.nowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(vm.nowArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { vm.toggle() }) { Icon(if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, null) }
            IconButton(onClick = { vm.next() }) { Icon(Icons.Filled.SkipNext, null) }
        }
    }
}

@Composable
fun LyricsPane(vm: MainVM, modifier: Modifier) {
    val lines = vm.lyrics
    val synced = lines.any { it.startMs >= 0 }
    val idx = if (synced) lines.indexOfLast { it.startMs >= 0 && it.startMs <= vm.position } else -1
    val state = rememberLazyListState()
    LaunchedEffect(idx) {
        if (idx >= 0) state.animateScrollToItem((idx - 2).coerceAtLeast(0))
    }
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (lines.isEmpty()) {
            Text(
                if (vm.lyricsLoading) "Loading lyrics..." else "No lyrics for this track",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(16.dp)) {
                itemsIndexed(lines) { i, l ->
                    Text(
                        l.text.ifBlank { "..." },
                        fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        color = if (!synced || i == idx) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun NowAction(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable { onClick() }.padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (active) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, fontSize = 12.sp, color = if (active) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(vm: MainVM) {
    LaunchedEffect(Unit) { vm.refreshQueue() }
    val state = rememberLazyListState()
    LaunchedEffect(vm.queue.size) {
        if (vm.queue.isNotEmpty()) state.scrollToItem(vm.queueIndex.coerceIn(0, vm.queue.size - 1))
    }
    ModalBottomSheet(onDismissRequest = { vm.showQueue = false }) {
        Text("Queue", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        if (vm.queue.isEmpty()) {
            Text("Nothing in the queue", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), state = state) {
            itemsIndexed(vm.queue) { i, q ->
                val on = i == vm.queueIndex
                Row(
                    Modifier.fillMaxWidth().clickable { vm.jumpTo(i) }.padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = q.art, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(Placeholder),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) Accent else MaterialTheme.colorScheme.onSurface)
                        Text(q.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun NowPlaying(vm: MainVM) {
    LaunchedEffect(Unit) {
        while (true) {
            vm.tick()
            delay(500)
        }
    }
    LaunchedEffect(vm.nowId) { vm.loadLyrics() }
    var showLyrics by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = maxOf(vm.duration, 1L).toFloat()
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth()) {
            IconButton(onClick = { vm.showNow = false }) {
                Icon(Icons.Filled.KeyboardArrowDown, null, modifier = Modifier.size(32.dp))
            }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (showLyrics) {
                LyricsPane(vm, Modifier.fillMaxSize())
            } else {
                AsyncImage(
                    model = vm.nowArt, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().shadow(16.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(Placeholder),
                )
            }
            IconButton(
                onClick = { vm.toggleFavorite() },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp).clip(CircleShape).background(Color(0x66000000)),
            ) {
                Icon(
                    if (vm.nowFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    "Favourite",
                    tint = if (vm.nowFav) Accent else Color.White,
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(vm.nowTitle, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(vm.nowArtist, fontSize = 18.sp, color = Accent, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (vm.nowAlbum.isNotEmpty()) {
            Text(vm.nowAlbum, fontSize = 15.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(12.dp))
        Slider(
            value = (drag ?: vm.position.toFloat()).coerceIn(0f, dur),
            onValueChange = { drag = it },
            onValueChangeFinished = {
                drag?.let { vm.seek(it.toLong()) }
                drag = null
            },
            valueRange = 0f..dur,
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmt(drag?.toLong() ?: vm.position), fontSize = 12.sp, color = dim)
            Text(fmt(vm.duration), fontSize = 12.sp, color = dim)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.toggleShuffle() }) {
                Icon(Icons.Filled.Shuffle, "Shuffle", tint = if (vm.shuffleOn) Accent else dim)
            }
            IconButton(onClick = { vm.prev() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipPrevious, "Previous", modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = { vm.toggle() }, modifier = Modifier.size(80.dp)) {
                Icon(if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause", modifier = Modifier.size(60.dp))
            }
            IconButton(onClick = { vm.next() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipNext, "Next", modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = { vm.cycleRepeat() }) {
                Icon(
                    if (vm.repeatState == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    "Repeat",
                    tint = if (vm.repeatState != Player.REPEAT_MODE_OFF) Accent else dim,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            NowAction(Icons.Filled.Speaker, "Output", false) { vm.openOutput() }
            NowAction(Icons.AutoMirrored.Filled.QueueMusic, "Queue", vm.showQueue) { vm.showQueue = true }
            NowAction(Icons.Filled.MusicNote, "Lyrics", showLyrics) { showLyrics = !showLyrics }
        }
        Spacer(Modifier.height(16.dp))
    }
    if (vm.showQueue) QueueSheet(vm)
}
