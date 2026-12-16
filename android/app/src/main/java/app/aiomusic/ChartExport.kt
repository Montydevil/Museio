package app.aiomusic

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ChartExport {
    private const val DEEZER = "deezer_global"
    private const val BILLBOARD = "billboard_global"
    private val QUOTE = '"'

    private class Row(val e: ChartEntry) {
        val ranks = LinkedHashMap<String, Int>()
        var hit: TrackLite? = null
    }

    private fun q(s: String): String = QUOTE + s.replace(QUOTE.toString(), "$QUOTE$QUOTE") + QUOTE

    private fun cleanTitle(s: String): String = s
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("\\s-\\s.*"), "")
        .trim()

    private suspend fun matchOne(j: Jelly, e: ChartEntry): TrackLite? = try {
        j.tracksQuery("SearchTerm=${enc(cleanTitle(e.title))}&Limit=15").firstOrNull { Charts.same(e, it) }
    } catch (x: CancellationException) {
        throw x
    } catch (x: Exception) {
        null
    }

    private suspend fun safe(f: suspend () -> List<ChartEntry>): List<ChartEntry> = try {
        f().filter { it.title.isNotBlank() }.take(100)
    } catch (x: CancellationException) {
        throw x
    } catch (x: Exception) {
        Logs.w("export", "A chart could not be loaded: ${x.message}")
        emptyList()
    }

    private fun sameEntry(a: ChartEntry, b: ChartEntry): Boolean {
        val t = Charts.norm(a.title)
        if (t.isEmpty() || t != Charts.norm(b.title)) return false
        val x = Charts.norm(a.artist)
        val y = Charts.norm(b.artist)
        return x.isEmpty() || y.isEmpty() || x.contains(y) || y.contains(x)
    }

    private fun build(base: List<Pair<String, List<ChartEntry>>>, extra: List<Pair<String, List<ChartEntry>>>): List<Row> {
        val rows = ArrayList<Row>()
        for ((name, list) in base) {
            list.forEachIndexed { i, e ->
                val r = rows.firstOrNull { sameEntry(it.e, e) } ?: Row(e).also { rows.add(it) }
                if (!r.ranks.containsKey(name)) r.ranks[name] = i + 1
            }
        }
        for ((name, list) in extra) {
            list.forEachIndexed { i, e ->
                val r = rows.firstOrNull { sameEntry(it.e, e) }
                if (r != null && !r.ranks.containsKey(name)) r.ranks[name] = i + 1
            }
        }
        return rows
    }

    private suspend fun lookup(j: Jelly, rows: List<Row>) = coroutineScope {
        val sem = Semaphore(6)
        rows.map { r -> async { sem.withPermit { r.hit = matchOne(j, r.e) } } }.awaitAll()
    }

    private fun csv(rows: List<Row>, cols: List<String>): String {
        val sb = StringBuilder()
        sb.append("title,artist,").append(cols.joinToString(",") { it + "_rank" }).append(",on_server,server_match\n")
        for (r in rows) {
            val h = r.hit
            sb.append(q(r.e.title)).append(',').append(q(r.e.artist)).append(',')
            sb.append(cols.joinToString(",") { r.ranks[it]?.toString().orEmpty() })
            sb.append(',').append(if (h != null) "yes" else "no").append(',')
            sb.append(if (h != null) q(h.title + " - " + h.artist) else "").append('\n')
        }
        return sb.toString()
    }

    private fun write(ctx: Context, tree: Uri, name: String, text: String): Boolean {
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val f = DocumentsContract.createDocument(ctx.contentResolver, dir, "text/csv", name) ?: return false
        ctx.contentResolver.openOutputStream(f)?.use { it.write(text.toByteArray()) } ?: return false
        return true
    }

    suspend fun run(ctx: Context, j: Jelly, countries: List<String>, tree: Uri): String = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dz = safe { Charts.deezerGlobal() }
        val bb = safe { Charts.billboardGlobal() }
        val apple = countries.map { c -> c to safe { Charts.country(c) } }
        var saved = 0

        val appleCols = apple.map { "apple_" + it.first.lowercase() }
        val globalRows = build(
            listOf(DEEZER to dz, BILLBOARD to bb),
            apple.mapIndexed { i, p -> appleCols[i] to p.second },
        )
        lookup(j, globalRows)
        if (write(ctx, tree, "museio-chart-global-$stamp.csv", csv(globalRows, listOf(DEEZER, BILLBOARD) + appleCols))) saved++

        for ((i, p) in apple.withIndex()) {
            val col = appleCols[i]
            val rows = build(listOf(col to p.second), listOf(DEEZER to dz, BILLBOARD to bb))
            lookup(j, rows)
            if (write(ctx, tree, "museio-chart-${p.first.lowercase()}-$stamp.csv", csv(rows, listOf(col, DEEZER, BILLBOARD)))) saved++
        }
        val total = 1 + apple.size
        val counts = "Deezer ${dz.size}, Billboard ${bb.size}" + apple.joinToString("") { ", ${it.first} ${it.second.size}" }
        Logs.i("export", "Chart CSVs saved: $saved of $total ($counts entries)")
        "Saved $saved of $total CSV files. Entries: $counts"
    }
}

@Composable
fun ChartExportRow(vm: MainVM) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val jelly = rememberJelly(vm)
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val j = jelly
        if (uri != null && j != null) {
            busy = true
            scope.launch {
                val msg = try {
                    ChartExport.run(ctx, j, vm.countries, uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logs.w("export", "Chart export failed: ${e.message}")
                    "Export failed: ${e.message}"
                }
                busy = false
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            }
        }
    }
    NavRow(
        "Export chart CSVs",
        if (busy) "Working, this can take a minute..." else "Compare Deezer, Billboard and Apple charts with your server. One file for Global and one per country.",
    ) {
        if (!busy && !vm.offline && jelly != null) pick.launch(null)
    }
}
