import re
import sys

D = 'android/app/src/main/java/app/aiomusic/'


def rd(n):
    return open(D + n, encoding='utf-8').read()


def wr(n, s):
    open(D + n, 'w', encoding='utf-8', newline='\n').write(s)


def sub(s, old, new, label):
    if s.count(old) != 1:
        print('NOT FOUND: ' + label)
        sys.exit(1)
    return s.replace(old, new)


up = rd('Updater.kt')
vm = rd('MainVM.kt')
ui = rd('Ui.kt')

if 'fun cleanNotes' in up:
    print('Already applied')
    open('/tmp/note.txt', 'w').write('')
    sys.exit(0)

up = sub(up, 'data class UpdateInfo(val version: String, val apkUrl: String, val notes: String)', 'data class UpdateInfo(val version: String, val apkUrl: String, val notes: String, val sizeBytes: Long = 0L)', 'info')
up = sub(up, '            var url = ""\n', '            var url = ""\n            var size = 0L\n', 'url')
up = sub(up, '                        url = a.optString("browser_download_url")\n', '                        url = a.optString("browser_download_url")\n                        size = a.optLong("size")\n', 'asset')
up = sub(up, '''UpdateInfo(tag.trimStart('v', 'V'), url, o.optString("body"))''', '''UpdateInfo(tag.trimStart('v', 'V'), url, o.optString("body"), size)''', 'ctor')

OLD_CLEAN = '''    fun cleanup(ctx: Context) {
        try {
            File(ctx.cacheDir, "updates").listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }
'''

NEW_CLEAN = r'''    fun removeInstalled(ctx: Context) {
        try {
            val now = installed(ctx)
            File(ctx.cacheDir, "updates").listFiles()?.forEach { f ->
                val v = f.name.removePrefix("museio-").removeSuffix(".apk")
                if (f.name.endsWith(".apk") && !newer(v, now)) {
                    f.delete()
                    Logs.i("update", "Removed the installed update file ${f.name}")
                }
            }
        } catch (_: Exception) {
        }
    }

    fun cleanup(ctx: Context) {
        try {
            File(ctx.cacheDir, "updates/museio.part").delete()
        } catch (_: Exception) {
        }
        removeInstalled(ctx)
    }

    fun cleanNotes(raw: String): String =
        raw.lines().joinToString("\n") { it.trimStart('#', '>', ' ').replace("**", "") }.trim()
'''

up = sub(up, OLD_CLEAN, NEW_CLEAN, 'cleanup')

vm = sub(vm, '    fun checkUpdate(manual: Boolean) {\n        if (offline) {', '    fun checkUpdate(manual: Boolean) {\n        Updater.removeInstalled(getApplication<Application>())\n        if (offline) {', 'checkUpdate')

if 'icons.filled.Info' not in ui:
    ui = sub(ui, 'import androidx.compose.material.icons.filled.Home\n', 'import androidx.compose.material.icons.filled.Home\nimport androidx.compose.material.icons.filled.Info\n', 'import')

BANNER = r'''@Composable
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

'''

pat = re.compile(r'@Composable\nfun UpdateBanner\(.*?\n\}\n\n(?=@Composable\nfun AppRoot)', re.S)
m = pat.search(ui)
if not m:
    print('NOT FOUND: banner')
    sys.exit(1)
ui = ui[:m.start()] + BANNER + ui[m.end():]

wr('Updater.kt', up)
wr('MainVM.kt', vm)
wr('Ui.kt', ui)
open('/tmp/note.txt', 'w').write('port update banner with release notes and cleanup')
