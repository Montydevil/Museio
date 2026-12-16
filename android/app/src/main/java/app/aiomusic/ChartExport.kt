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
    private fun q(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

    private fun cleanTitle(s: String): String = s
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("\\s-\\s.*"), "")
        .trim()

    private suspend fun search(j: Jelly, e: ChartEntry, term: String, limit: Int): TrackLite? = try {
        j.tracksQuery("SearchTerm=" + enc(term) + "&Limit=" + limit).firstOrNull { Charts.same(e, it) }
    } catch (x: CancellationException) {
        throw x
    } catch (x: Exception) {
        null
    }

    private suspend fun matchOne(j: Jelly, e: ChartEntry): Boolean {
        val title = cleanTitle(e.title)
        val artist = e.artist.split(",", "&", ";", "/").firstOrNull().orEmpty().trim()
        if (artist.isNotBlank() && search(j, e, title + " " + artist, 25) != null) return true
        return search(j, e, title, 50) != null
    }

    private suspend fun safe(f: suspend () -> List<ChartEntry>): List<ChartEntry> = try {
        f().filter { it.title.isNotBlank() }.take(100)
    } catch (x: CancellationException) {
        throw x
    } catch (x: Exception) {
        Logs.w("export", "A chart could not be loaded: " + x.message)
        emptyList()
    }

    private fun dedupe(list: List<ChartEntry>): List<ChartEntry> {
        val out = ArrayList<ChartEntry>()
        for (e in list) {
            val t = Charts.norm(e.title)
            val a = Charts.norm(e.artist)
            val dup = out.any { o ->
                val oa = Charts.norm(o.artist)
                Charts.norm(o.title) == t && (a.isEmpty() || oa.isEmpty() || a.contains(oa) || oa.contains(a))
            }
            if (!dup) out.add(e)
        }
        return out
    }

    private suspend fun csv(j: Jelly, list: List<ChartEntry>): String = coroutineScope {
        val sem = Semaphore(6)
        val hits = list.map { e -> async { sem.withPermit { matchOne(j, e) } } }.awaitAll()
        val sb = StringBuilder("title,artist,server_match\n")
        list.forEachIndexed { i, e ->
            sb.append(q(e.title)).append(',').append(q(e.artist)).append(',')
            sb.append(if (hits[i]) "yes" else "no").append('\n')
        }
        sb.toString()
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
        var saved = 0
        val global = dedupe(dz + bb)
        if (write(ctx, tree, "museio-chart-global-" + stamp + ".csv", csv(j, global))) saved++
        for (c in countries) {
            val list = dedupe(safe { Charts.country(c) })
            if (write(ctx, tree, "museio-chart-" + c.lowercase() + "-" + stamp + ".csv", csv(j, list))) saved++
        }
        val total = 1 + countries.size
        Logs.i("export", "Chart CSVs saved: " + saved + " of " + total)
        "Saved " + saved + " of " + total + " CSV files"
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
                    Logs.w("export", "Chart export failed: " + e.message)
                    "Export failed: " + e.message
                }
                busy = false
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            }
        }
    }
    NavRow(
        "Export chart CSVs",
        if (busy) "Working, this can take a minute..." else "Title, artist and server match. One file for Global and one per country.",
    ) {
        if (!busy && !vm.offline && jelly != null) pick.launch(null)
    }
}
