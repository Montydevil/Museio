package app.aiomusic

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val Accent = Color(0xFFFA2D48)
private val Placeholder = Color(0xFF8E8E93)

private object SearchQuery {
    var text: String = ""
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
fun rememberJelly(vm: MainVM): Jelly? = remember(vm.store.token, vm.store.server) {
    if (vm.store.token.isEmpty()) null
    else Jelly(Login(vm.store.server, vm.store.userId, vm.store.token, vm.store.userName), vm.store.deviceId)
}

fun openArtistPage(scope: CoroutineScope, vm: MainVM, jelly: Jelly?, a: ArtistLite) {
    ArtistNav.page = ArtistPage(a, emptyList(), emptyList(), true)
    scope.launch {
        try {
            ArtistNav.page = ArtistApi.open(vm, jelly, a)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("artist", "Could not open ${a.name}: ${e.message}")
            ArtistNav.page = ArtistPage(a, emptyList(), emptyList(), false)
        }
    }
}

@Composable
fun UpdateBanner(vm: MainVM, modifier: Modifier) {
    var showNotes by remember { mutableStateOf(false) }
    val u = vm.update
    if (u == null || vm.updateDismissed) return
    val shape = RoundedCornerShape(18.dp)
    val msg = vm.updateMsg
    val failed = msg.startsWith("Update failed")
    val sub = when {
        vm.updating -> "Downloading ${(vm.updateProgress * 100).toInt()}%"
        failed || msg.startsWith("Allow") || msg.startsWith("Opening") -> msg
        else -> "Update available"
    }
    val title = if (u.sizeBytes > 0) "${u.version} - ${fmtSize(u.sizeBytes)}" else u.version
    Surface(
        modifier.statusBarsPadding().padding(12.dp).fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 8.dp,
    ) {
        Box(Modifier.glass(shape, strength = 0.8f)) {
            if (vm.updating) {
                Box(Modifier.matchParentSize()) {
                    Box(
                        Modifier.fillMaxHeight()
                            .fillMaxWidth(vm.updateProgress.coerceIn(0f, 1f))
                            .background(acc.copy(alpha = 0.30f)),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Download, null, tint = acc, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { showNotes = true }) { Icon(Icons.Filled.Info, "Release notes") }
                Button(
                    onClick = { vm.installUpdate() },
                    enabled = !vm.updating,
                    colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) { Text(if (vm.updating) "..." else if (failed) "Retry" else "Update") }
                if (!vm.updating) {
                    IconButton(onClick = { vm.updateDismissed = true }) { Icon(Icons.Filled.Close, "Later") }
                }
            }
        }
    }
    if (showNotes) {
        AlertDialog(
            onDismissRequest = { showNotes = false },
            title = {
                Column {
                    Text("Release notes")
                    Text(u.version, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(if (u.notes.isBlank()) "No release notes provided." else Updater.cleanNotes(u.notes))
                }
            },
            confirmButton = { TextButton(onClick = { showNotes = false }) { Text("Close") } },
        )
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
            vm.showLogs -> LogViewer(vm)
            vm.showDownloads -> DownloadsScreen(vm)
            vm.showSettings -> SettingsScreen(vm)
            else -> MainScaffold(vm)
        }
        UpdateBanner(vm, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
fun MuseioLogo(width: Dp) {
    Canvas(Modifier.size(width, width * (532f / 620f))) {
        val s = size.width / 620f
        val brush = Brush.horizontalGradient(listOf(Color(0xFFAA5CC3), Color(0xFF00A4DC)), startX = 0f, endX = size.width)
        val bars = listOf(
            floatArrayOf(202.5f, 358.5f, 307f),
            floatArrayOf(335.5f, 246f, 532f),
            floatArrayOf(468.5f, 327.5f, 369f),
            floatArrayOf(601.5f, 246f, 532f),
            floatArrayOf(734.5f, 358.5f, 307f),
        )
        for (b in bars) {
            drawRoundRect(
                brush = brush,
                topLeft = Offset((b[0] - 202f) * s, (b[1] - 246f) * s),
                size = Size(87f * s, b[2] * s),
                cornerRadius = CornerRadius(43.5f * s, 43.5f * s),
            )
        }
    }
}

@Composable
fun LoginScreen(vm: MainVM) {
    var url by rememberSaveable { mutableStateOf(vm.store.server) }
    var server by remember { mutableStateOf<ServerInfo?>(null) }
    var checking by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf("") }
    var qc by remember { mutableStateOf<QcSession?>(null) }
    var qcMsg by remember { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf(vm.store.userName) }
    var pass by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val loginScroll = rememberScrollState()
    LaunchedEffect(showPw) {
        if (showPw) {
            delay(160)
            loginScroll.animateScrollTo(loginScroll.maxValue)
        }
    }

    fun verify() {
        if (checking) return
        checking = true
        urlError = ""
        vm.error = ""
        scope.launch {
            try {
                val info = Connect.verify(url)
                url = info.url
                server = info
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                urlError = e.message ?: "Could not connect"
            } finally {
                checking = false
            }
        }
    }

    LaunchedEffect(server) {
        val s = server
        qc = null
        qcMsg = ""
        if (s == null) return@LaunchedEffect
        try {
            if (!Connect.qcEnabled(s.url)) {
                qcMsg = "Quick Connect is turned off on this server."
                return@LaunchedEffect
            }
            while (true) {
                val sess = Connect.qcInitiate(s.url, vm.store.deviceId)
                qc = sess
                var tries = 0
                while (tries < 290) {
                    delay(2000)
                    tries++
                    val ok = try {
                        Connect.qcPoll(s.url, sess.secret, vm.store.deviceId)
                    } catch (e: HttpError) {
                        if (e.code in 400..404) break else throw e
                    }
                    if (ok) {
                        vm.signIn(s.url, "quickconnect", QC_MARK + sess.secret)
                        delay(600)
                        while (vm.busy) delay(300)
                        break
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("connect", "Quick Connect stopped: ${e.message}")
            qc = null
            qcMsg = "Quick Connect is not available right now."
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(loginScroll).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        MuseioLogo(130.dp)
        Spacer(Modifier.height(14.dp))
        Text("Museio", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text("Version ${vm.appVersion}", fontSize = 13.sp)
        Spacer(Modifier.height(32.dp))

        val s = server
        if (s == null) {
            OutlinedTextField(
                value = url, onValueChange = { url = it; urlError = "" },
                label = { Text("Jellyfin server") },
                placeholder = { Text("jellyfin.example.com") },
                supportingText = { Text("HTTPS is used unless you type http://") },
                singleLine = true,
                isError = urlError.isNotEmpty(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { verify() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { verify() },
                enabled = !checking && url.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Text(if (checking) "Checking server..." else "Continue", fontWeight = FontWeight.SemiBold) }
            if (urlError.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(urlError, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        } else {
            Text(s.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("${s.url}  -  Jellyfin ${s.version}", fontSize = 13.sp, textAlign = TextAlign.Center)
            TextButton(onClick = { server = null; showPw = false; vm.error = "" }) { Text("Change server", color = acc) }
            Spacer(Modifier.height(16.dp))

            Text("Quick Connect code", fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            val sess = qc
            if (sess != null) {
                Text(
                    sess.code, fontSize = 44.sp, fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace, letterSpacing = 8.sp, color = acc,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "On a device already signed in to Jellyfin, open Quick Connect and enter this code.",
                    fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            } else if (qcMsg.isNotEmpty()) {
                Text(qcMsg, textAlign = TextAlign.Center)
            } else {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = acc)
            }

            Spacer(Modifier.height(32.dp))
            Text("or use username and password to login", fontSize = 15.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(acc).clickable { showPw = !showPw },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (showPw) Icons.Filled.Close else Icons.Filled.Add, "Use username and password", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            if (showPw) {
                Spacer(Modifier.height(16.dp))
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
                    keyboardActions = KeyboardActions(onDone = { vm.signIn(s.url, user, pass) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { vm.signIn(s.url, user, pass) },
                    enabled = !vm.busy && user.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) { Text(if (vm.busy) "Signing in..." else "Sign in", fontWeight = FontWeight.SemiBold) }
            }
            if (vm.error.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(vm.error, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun QualityRow(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = acc))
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

@Composable
fun AppearanceSection() {
    val ctx = LocalContext.current
    Text("Appearance", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    QualityRow("Follow system", "Light or dark, matching your phone.", ThemeState.mode == "system") {
        ThemeState.set(ctx, "system", ThemeState.palette)
    }
    QualityRow("Light", "Always light.", ThemeState.mode == "light") {
        ThemeState.set(ctx, "light", ThemeState.palette)
    }
    QualityRow("Dark", "Always dark.", ThemeState.mode == "dark") {
        ThemeState.set(ctx, "dark", ThemeState.palette)
    }
    Spacer(Modifier.height(12.dp))
    Text("Colour theme", fontSize = 16.sp)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Palettes.filter { it.id != "dynamic" || Build.VERSION.SDK_INT >= 31 }.forEach { o ->
            val sel = ThemeState.palette == o.id
            Column(
                Modifier.clickable { ThemeState.set(ctx, ThemeState.mode, o.id) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(swatchBrush(ctx, o))
                        .border(
                            if (sel) 3.dp else 1.dp,
                            if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                            CircleShape,
                        ),
                )
                Spacer(Modifier.height(4.dp))
                Text(o.name, fontSize = 12.sp)
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 31) {
        Text(
            "Material You uses the colours from your wallpaper.",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun CountryDropdown(vm: MainVM) {
    val all = remember { Charts.countries() }
    val current = if (vm.country.isEmpty()) "" else Charts.countryName(vm.country)
    val focus = LocalFocusManager.current
    var open by remember { mutableStateOf(false) }
    var query by remember(vm.country) { mutableStateOf(current) }
    val shown = if (!open || query == current) all else all.filter { it.second.contains(query.trim(), ignoreCase = true) }
    val shape = RoundedCornerShape(20.dp)
    val rowShape = RoundedCornerShape(14.dp)
    Column {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it; open = true },
            label = { Text("Country") },
            placeholder = { Text("Type or pick a country") },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = { open = !open }) {
                    Icon(if (open) Icons.Filled.Close else Icons.Filled.Search, if (open) "Close list" else "Show countries")
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().onFocusChanged {
                if (it.isFocused) {
                    open = true
                } else {
                    open = false
                    query = current
                }
            },
        )
        if (open) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier.fillMaxWidth().heightIn(max = 280.dp)
                    .clip(shape)
                    .background(Color(0xFF1B1B20).copy(alpha = 0.86f))
                    .glass(shape)
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
            ) {
                if (shown.isEmpty()) {
                    Text("No matching country", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(12.dp))
                }
                shown.forEach { (code, name) ->
                    val on = code == vm.country
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            .clip(rowShape)
                            .background(if (on) acc.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.07f))
                            .then(if (on) Modifier.border(1.5.dp, acc, rowShape) else Modifier)
                            .clickable {
                                query = name
                                open = false
                                focus.clearFocus()
                                vm.setCountry(code)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            name, color = Color.White, fontSize = 16.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                    }
                }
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
            IconButton(onClick = { vm.showSettings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = acc) }
            Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        Text("Account", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("${vm.userName} on ${vm.store.server}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { vm.signOut() }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(20.dp))
        AppearanceSection()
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
                colors = SwitchDefaults.colors(checkedTrackColor = acc),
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
                            containerColor = if (sel) acc else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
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
                colors = ButtonDefaults.buttonColors(containerColor = acc, contentColor = MaterialTheme.colorScheme.onPrimary),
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
            IconButton(onClick = { vm.showLogs = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = acc) }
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
                colors = SwitchDefaults.colors(checkedTrackColor = acc),
            )
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { clip.setText(AnnotatedString(Logs.text())) }) { Text("Copy") }
            OutlinedButton(onClick = { Logs.clear() }) { Text("Clear") }
        }
        Spacer(Modifier.height(8.dp))
        ScrollbarLazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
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
            IconButton(onClick = { vm.showDownloads = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = acc) }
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
        ScrollbarLazyColumn(Modifier.fillMaxSize()) {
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
    val jelly = rememberJelly(vm)
    BackHandler(enabled = vm.showNow) { vm.showNow = false }
    BackHandler(enabled = !vm.showNow && vm.album != null) { vm.album = null }
    BackHandler(enabled = !vm.showNow && vm.album == null && vm.playlist != null) { vm.playlist = null }
    BackHandler(enabled = !vm.showNow && vm.album == null && vm.playlist == null && ArtistNav.page != null) { ArtistNav.page = null }
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column {
                    if (vm.hasNow) MiniPlayer(vm)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        val colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = acc, selectedTextColor = acc, indicatorColor = Color.Transparent,
                        )
                        NavigationBarItem(tab == 0, { tab = 0; vm.album = null; vm.playlist = null; ArtistNav.page = null }, { Icon(Icons.Filled.Home, null) }, label = { Text("Listen Now") }, colors = colors)
                        NavigationBarItem(tab == 1, { tab = 1; vm.album = null; vm.playlist = null; ArtistNav.page = null }, { Icon(Icons.Filled.Search, null) }, label = { Text("Search") }, colors = colors)
                        NavigationBarItem(tab == 2, { tab = 2; vm.album = null; vm.playlist = null; ArtistNav.page = null }, { Icon(Icons.Filled.LibraryMusic, null) }, label = { Text("Library") }, colors = colors)
                    NavigationBarItem(tab == 3, { tab = 3; vm.album = null; vm.playlist = null; ArtistNav.page = null }, { PlaylistsTabIcon() }, label = { Text("Playlists") }, colors = colors)
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                val a = vm.album
                val pl = vm.playlist
                val ap = ArtistNav.page
                if (a != null) {
                    AlbumScreen(vm, a)
                } else if (pl != null) {
                    PlaylistScreen(vm, pl)
                } else if (ap != null) {
                    ArtistScreen(vm, ap, jelly)
                } else when (tab) {
                    0 -> HomeScreen(vm)
                    1 -> SearchScreen(vm)
                    3 -> PlaylistsTabScreen(vm)
                    else -> LibraryScreen(vm)
                }
            }
        }
        PlayerHost(vm)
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
fun MixCover(covers: List<String>, size: Dp, radius: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(radius)).background(Placeholder), contentAlignment = Alignment.Center) {
        if (covers.size >= 4) {
            Column(Modifier.fillMaxSize()) {
                for (r in 0..1) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        for (c in 0..1) {
                            AsyncImage(
                                model = covers[r * 2 + c], contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                }
            }
        } else if (covers.isNotEmpty()) {
            AsyncImage(
                model = covers[0], contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Filled.MusicNote, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(size / 3))
        }
    }
}

@Composable
fun MixCard(name: String, count: Int, covers: List<String>, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clickable { onClick() }) {
        MixCover(covers, 140.dp, 8.dp)
        Spacer(Modifier.height(6.dp))
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
        Text(
            if (count > 0) "$count tracks" else "Playlist",
            maxLines = 1, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun ArtistAvatar(a: ArtistLite, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Placeholder), contentAlignment = Alignment.Center) {
        Text(a.name.take(1).uppercase(), fontSize = (size.value / 2.5f).sp, color = Color.White)
        if (a.cover.isNotEmpty()) {
            AsyncImage(
                model = a.cover, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun ArtistCard(a: ArtistLite, onClick: () -> Unit) {
    Column(Modifier.width(110.dp).clickable { onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        ArtistAvatar(a, 110.dp)
        Spacer(Modifier.height(6.dp))
        Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, textAlign = TextAlign.Center)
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
            TextButton(onClick = onTrailing) { Text(trailing, color = acc) }
        }
    }
}

private fun mix(id: String, name: String, tracks: List<TrackLite>): PlaylistFull =
    PlaylistFull(PlaylistLite(id, name, tracks.firstOrNull()?.cover.orEmpty(), tracks.size), tracks)

@Composable
fun HomeScreen(vm: MainVM) {
    val scope = rememberCoroutineScope()
    val jelly = rememberJelly(vm)
    var favs by remember { mutableStateOf<List<AlbumLite>>(emptyList()) }
    LaunchedEffect(jelly, vm.offline, vm.album) {
        val j = jelly
        if (j == null || vm.offline) return@LaunchedEffect
        try {
            favs = j.favoriteAlbums()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w("home", "Could not load favourite albums: ${e.message}")
        }
    }
    val sections = if (vm.offline) {
        listOf("Downloaded" to vm.dl.albums.map { it.info }).filter { it.second.isNotEmpty() }
    } else {
        listOf("Favourites" to favs).filter { it.second.isNotEmpty() }
    }
    val mixes = buildList {
        add(mix("mix:reco", "Recommended for You", vm.recommended))
        add(mix("mix:global", "Trending - Global", vm.trendGlobal))
        if (vm.country.isNotEmpty()) add(mix("mix:local", "Trending - ${Charts.countryName(vm.country)}", vm.trendLocal))
    }
    var top by remember { mutableStateOf(if (TopCache.offline == vm.offline) TopCache.list else emptyList()) }
    LaunchedEffect(vm.offline, vm.nowId) {
        val fresh = TopCache.offline == vm.offline && System.currentTimeMillis() - TopCache.at < 120_000L
        if (fresh) {
            top = TopCache.list
        } else {
            try {
                val l = ArtistApi.topArtists(vm)
                TopCache.list = l
                TopCache.at = System.currentTimeMillis()
                TopCache.offline = vm.offline
                top = l
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w("home", "Could not load top artists: ${e.message}")
            }
        }
    }
    val homeState = androidx.compose.foundation.lazy.rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
    HomeHeader(homeState, vm.store.server)
    ScrollbarLazyColumn(Modifier.weight(1f).fillMaxWidth(), state = homeState, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (vm.offline) {
            item { Text("Offline mode. Showing downloads only.", color = acc, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
        if (vm.status.isNotEmpty()) {
            item { Text(vm.status, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }
        item {
            Column(Modifier.fillMaxWidth()) {
                SectionHeader("Discover")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(mixes) { m ->
                        MixCard(m.info.name, m.tracks.size, m.tracks.map { it.cover }.distinct().take(4)) { vm.playlist = m }
                    }
                }
            }
        }
        if (vm.playlists.isNotEmpty()) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    SectionHeader("Playlists")
                    PlaylistsRow(vm) { p -> vm.openPlaylist(p) }
                }
            }
        }
        if (top.isNotEmpty()) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    SectionHeader("Top Artists")
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(top) { a -> ArtistCard(a) { openArtistPage(scope, vm, jelly, a) } }
                    }
                }
            }
        }
        if (sections.isEmpty()) {
            item {
                Text(
                    if (vm.offline) "Nothing downloaded yet. Turn off offline mode, open an album and tap Download."
                    else if (vm.loadingHome) "Loading..."
                    else "No favourite albums yet. Open an album and tap the heart.",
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
}

@Composable
fun ArtistScreen(vm: MainVM, p: ArtistPage, jelly: Jelly?) {
    val scope = rememberCoroutineScope()
    var shuffling by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val applied = rememberApplied(q)
    val topShown = p.top.withIndex().filter { matchesQuery(applied, it.value.title, it.value.album) }
    val albumsShown = p.albums.filter { matchesQuery(applied, it.title, it.year) }
    ScrollbarLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { ArtistNav.page = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = acc) }
                    Spacer(Modifier.weight(1f))
                    SearchToggle(searching) { searching = !searching; if (!searching) q = "" }
                    DownloadAction(vm, p.info.name) { planForTracks(vm, ArtistApi.allTracks(vm, jelly, p.info)) }
                }
                ArtistAvatar(p.info, 140.dp)
                Spacer(Modifier.height(12.dp))
                Text(p.info.name, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                WideButton(if (shuffling) "Loading tracks..." else "Shuffle all albums", Icons.Filled.Shuffle, !shuffling && !p.loading) {
                    shuffling = true
                    vm.status = ""
                    scope.launch {
                        try {
                            val t = ArtistApi.allTracks(vm, jelly, p.info)
                            if (t.isEmpty()) vm.status = "No tracks found for this artist" else vm.playList(t, t.indices.random(), true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Logs.w("artist", "Shuffle failed: ${e.message}")
                            vm.status = "Could not load this artist's tracks"
                        } finally {
                            shuffling = false
                        }
                    }
                }
                if (vm.status.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(vm.status, fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (searching) item { DetailSearchField(q, { q = it }, "Search songs and albums") }
    item { SectionHeader("Top songs") }
        if (p.loading) {
            item { Text("Loading...", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
        } else if (p.top.isEmpty()) {
            item { Text("No songs found", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
        }
        items(topShown) { iv ->
    val i = iv.index
    val t = iv.value
            val on = vm.nowId == t.id
            Row(Modifier.fillMaxWidth().clickable { vm.playList(p.top, i) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = t.cover, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(Placeholder),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) acc else MaterialTheme.colorScheme.onSurface)
                    Text(t.album, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(fmt(t.lengthMs), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(start = 16.dp))
        }
        if (albumsShown.isNotEmpty()) {
            item { SectionHeader("Albums") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(albumsShown) { a -> AlbumCard(a) { vm.openAlbum(a) } }
                }
            }
        }
    }
}

@Composable
fun SearchTrackRow(vm: MainVM, t: TrackLite, playing: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = t.cover, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(Placeholder),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing) acc else MaterialTheme.colorScheme.onSurface)
            Text(
                listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" - "),
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(fmt(t.lengthMs), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TrackRowMenu(vm, t)
    }
}

@Composable
fun SearchPlaylistRow(p: PlaylistLite, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        MixCover(listOf(p.cover), 56.dp, 6.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Playlist - ${p.count} tracks", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SearchArtistRow(a: ArtistLite, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ArtistAvatar(a, 56.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Artist", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SearchScreen(vm: MainVM) {
    var q by remember { mutableStateOf(SearchQuery.text) }
    val jelly = rememberJelly(vm)
    var res by remember {
        mutableStateOf(if (SearchCache.q == q.trim() && SearchCache.offline == vm.offline) SearchCache.results else null)
    }
    var busy by remember { mutableStateOf(false) }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(q, vm.offline) {
        val t = q.trim()
        if (t.isEmpty()) {
            res = null
            SearchCache.q = ""
            SearchCache.results = null
            return@LaunchedEffect
        }
        if (SearchCache.q == t && SearchCache.offline == vm.offline && SearchCache.results != null) {
            res = SearchCache.results
            return@LaunchedEffect
        }
        delay(300)
        busy = true
        try {
            val r = SearchEngine.search(vm, jelly, t)
            res = r
            SearchCache.q = t
            SearchCache.offline = vm.offline
            SearchCache.results = r
        } finally {
            busy = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text("Search", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp))
        OutlinedTextField(
            value = q, onValueChange = { q = it; SearchQuery.text = it },
            placeholder = { Text(if (vm.offline) "Search downloads" else "Songs, albums, playlists, artists") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (q.isNotEmpty()) IconButton(onClick = { q = ""; SearchQuery.text = "" }) { Icon(Icons.Filled.Close, "Clear") }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (busy) Text("Searching...", modifier = Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val r = res
        ScrollbarLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (r != null && r.isEmpty() && !busy) {
                item {
                    Text(
                        "No results for \"${q.trim()}\"",
                        modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (r != null) {
                for (kind in r.order()) {
                    when (kind) {
                        "tracks" -> {
                            val all = r.tracks.map { it.item }
                            val shown = if (expanded["tracks"] == true) all else all.take(8)
                            item(key = "h-tracks") { SectionHeader("Songs") }
                            itemsIndexed(shown, key = { _, t -> "t-" + t.id }) { i, t ->
                                SearchTrackRow(vm, t, vm.nowId == t.id) { vm.playList(all, i) }
                            }
                            if (all.size > 8) item(key = "m-tracks") {
                                TextButton(onClick = { expanded["tracks"] = expanded["tracks"] != true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(if (expanded["tracks"] == true) "Show less" else "Show all ${all.size}", color = acc)
                                }
                            }
                        }
                        "albums" -> {
                            val all = r.albums.map { it.item }
                            val shown = if (expanded["albums"] == true) all else all.take(6)
                            item(key = "h-albums") { SectionHeader("Albums") }
                            items(shown, key = { "a-" + it.id }) { a -> AlbumRow(a) { vm.openAlbum(a) } }
                            if (all.size > 6) item(key = "m-albums") {
                                TextButton(onClick = { expanded["albums"] = expanded["albums"] != true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(if (expanded["albums"] == true) "Show less" else "Show all ${all.size}", color = acc)
                                }
                            }
                        }
                        "playlists" -> {
                            val all = r.playlists.map { it.item }
                            val shown = if (expanded["playlists"] == true) all else all.take(6)
                            item(key = "h-playlists") { SectionHeader("Playlists") }
                            items(shown, key = { "p-" + it.id }) { p -> SearchPlaylistRow(p) { vm.openPlaylist(p) } }
                            if (all.size > 6) item(key = "m-playlists") {
                                TextButton(onClick = { expanded["playlists"] = expanded["playlists"] != true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(if (expanded["playlists"] == true) "Show less" else "Show all ${all.size}", color = acc)
                                }
                            }
                        }
                        else -> {
                            val all = r.artists.map { it.item }
                            val shown = if (expanded["artists"] == true) all else all.take(6)
                            item(key = "h-artists") { SectionHeader("Artists") }
                            items(shown, key = { "r-" + it.id.ifEmpty { it.name } }) { a -> SearchArtistRow(a) { openArtistPage(scope, vm, jelly, a) } }
                            if (all.size > 6) item(key = "m-artists") {
                                TextButton(onClick = { expanded["artists"] = expanded["artists"] != true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(if (expanded["artists"] == true) "Show less" else "Show all ${all.size}", color = acc)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(vm: MainVM) {
    LaunchedEffect(vm.offline) { if (!vm.offline && vm.library.isEmpty()) vm.loadLibrary() }
    val list = if (vm.offline) vm.dl.albums.map { it.info } else vm.library
    ScrollbarLazyColumn(Modifier.fillMaxSize()) {
        item { Text("Library", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)) }
        item {
            Row(
                Modifier.fillMaxWidth().clickable { vm.showSettings = true }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Settings, null, tint = acc)
                Spacer(Modifier.width(14.dp))
                Text("Settings", fontSize = 18.sp)
            }
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().clickable { vm.showDownloads = true }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Download, null, tint = acc)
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
                    Text(if (vm.loadingLibrary) "Loading..." else "Load more", color = acc)
                }
            }
        }
    }
}

@Composable
fun PillButton(label: String, icon: ImageVector, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = acc),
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
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = acc),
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
    val tracks = when (p.info.id) {
        "mix:reco" -> vm.recommended
        "mix:global" -> vm.trendGlobal
        "mix:local" -> vm.trendLocal
        else -> p.tracks
    }
    val note = when (p.info.id) {
        "mix:reco" -> if (vm.recoLoading) "Building your mix..." else "Play some music and your mix will fill up here."
        "mix:global" -> if (vm.trendLoading && vm.trendGlobalMsg.isEmpty()) "Loading..." else vm.trendGlobalMsg
        "mix:local" -> if (vm.trendLoading && vm.trendLocalMsg.isEmpty()) "Loading..." else vm.trendLocalMsg
        else -> ""
    }
    var searching by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val applied = rememberApplied(q)
    val shownTracks = tracks.withIndex().filter { matchesQuery(applied, it.value.title, it.value.artist) }
    val covers = if (p.info.id.startsWith("mix:")) tracks.map { it.cover }.distinct().take(4) else listOf(p.info.cover)
    ScrollbarLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.playlist = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = acc) }
                    Spacer(Modifier.weight(1f))
                    SearchToggle(searching) { searching = !searching; if (!searching) q = "" }
                    DownloadAction(vm, p.info.name) { planForTracks(vm, p.tracks) }
                }
                MixCover(covers, 220.dp, 10.dp)
                Spacer(Modifier.height(16.dp))
                Text(p.info.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                val countReady = when (p.info.id) {
                    "mix:reco" -> !vm.recoLoading
                    "mix:global", "mix:local" -> !vm.trendLoading
                    else -> vm.playlistLoadingId != p.info.id
                }
                Text(if (countReady) "${tracks.size} tracks" else "Loading...", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Play", Icons.Filled.PlayArrow) { vm.playList(tracks, 0) }
                    PillButton("Shuffle", Icons.Filled.Shuffle) {
                        if (tracks.isNotEmpty()) vm.playList(tracks, tracks.indices.random(), true)
                    }
                }
                if (p.info.id == "mix:reco") {
                    TextButton(onClick = { vm.loadRecommended(true) }) { Text("Refresh mix", color = acc) }
                }
                if (vm.status.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(vm.status, fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (tracks.isEmpty()) {
            item {
                Text(
                    note.ifEmpty { "This playlist is empty." },
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (searching) item { DetailSearchField(q, { q = it }, "Search in playlist") }
    items(shownTracks) { iv ->
    val i = iv.index
    val t = iv.value
            val on = vm.nowId == t.id
            Row(Modifier.fillMaxWidth().clickable { vm.playList(tracks, i) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) acc else MaterialTheme.colorScheme.onSurface)
                    Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(fmt(t.lengthMs), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            HorizontalDivider(Modifier.padding(start = 16.dp))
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
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        delay(300)
        applied = q.trim()
    }
    val shown = a.tracks.withIndex().filter {
        applied.isEmpty() || it.value.title.contains(applied, ignoreCase = true) || it.value.artist.contains(applied, ignoreCase = true)
    }
    ScrollbarLazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.album = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = acc) }
                    Spacer(Modifier.weight(1f))
                    SearchToggle(searching) { searching = !searching; if (!searching) q = "" }
                    FavoriteToggle(vm, info.id)
                    DownloadAction(vm, info.title) { planForAlbum(vm, a) }
                }
                AsyncImage(
                    model = info.cover, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(260.dp).shadow(12.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(Placeholder),
                )
                Spacer(Modifier.height(16.dp))
                Text(info.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(info.artist, fontSize = 20.sp, color = acc, textAlign = TextAlign.Center)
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
                }
                if (vm.status.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(vm.status, fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (searching) {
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
                Text(t.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) acc else MaterialTheme.colorScheme.onSurface)
                Text(fmt(t.lengthMs), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    if (prog != null) {
                        CircularProgressIndicator(progress = prog, modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = acc)
                    } else if (has) {
                        Icon(Icons.Filled.DownloadDone, null, tint = acc, modifier = Modifier.size(20.dp))
                    } else if (!vm.offline) {
                        IconButton(onClick = { vm.downloadTrack(t) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Filled.Download, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(start = 16.dp))
        }
    }
}
