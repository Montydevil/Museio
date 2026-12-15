import re
import sys

P = 'android/app/src/main/java/app/aiomusic/Ui.kt'
u = open(P, encoding='utf-8').read()

if 'No matching country' in u:
    print('Already applied')
    open('/tmp/note.txt', 'w').write('')
    sys.exit(0)

NEW = r'''@Composable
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

'''

pat = re.compile(r'@OptIn\(ExperimentalMaterial3Api::class\)\n@Composable\nfun CountryDropdown\(.*?\n\}\n\n(?=@Composable\nfun SettingsScreen)', re.S)
m = pat.search(u)
if not m:
    print('NOT FOUND: CountryDropdown')
    sys.exit(1)
u = u[:m.start()] + NEW + u[m.end():]

anchor = 'import androidx.compose.ui.draw.clip\n'
if u.count(anchor) != 1:
    print('NOT FOUND: import anchor')
    sys.exit(1)
extra = ''
for imp in ['androidx.compose.ui.focus.onFocusChanged', 'androidx.compose.ui.platform.LocalFocusManager']:
    if 'import ' + imp + '\n' not in u:
        extra += 'import ' + imp + '\n'
u = u.replace(anchor, anchor + extra)

open(P, 'w', encoding='utf-8', newline='\n').write(u)
open('/tmp/note.txt', 'w').write('country field typeable with glass list')
