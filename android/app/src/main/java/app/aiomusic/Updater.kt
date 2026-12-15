package app.aiomusic

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class UpdateInfo(val version: String, val apkUrl: String, val notes: String, val sizeBytes: Long = 0L)

object Updater {
    private const val REPO = "Montydevil/aiomusic"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun installed(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"

    private fun parts(v: String): List<Int> =
        v.trim().trimStart('v', 'V').split('.', '-').map { it.toIntOrNull() ?: 0 }

    fun newer(remote: String, local: String): Boolean {
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Museio")
            .build()
        client.newCall(req).execute().use { r ->
            if (r.code == 404) throw IOException("No release found. The repository must be public and have a release.")
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val o = JSONObject(r.body?.string().orEmpty())
            val tag = o.optString("tag_name")
            val assets = o.optJSONArray("assets")
            var url = ""
            var size = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        url = a.optString("browser_download_url")
                        size = a.optLong("size")
                        break
                    }
                }
            }
            if (tag.isEmpty() || url.isEmpty()) null else UpdateInfo(tag.trimStart('v', 'V'), url, o.optString("body"), size)
        }
    }

    suspend fun download(ctx: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "museio-${info.version}.apk")
        val part = File(dir, "museio.part")
        try {
            client.newCall(Request.Builder().url(info.apkUrl).header("User-Agent", "Museio").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val body = r.body ?: throw IOException("Empty response")
                val total = body.contentLength()
                var done = 0L
                var last = 0L
                body.byteStream().use { input ->
                    part.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            ensureActive()
                            val now = System.currentTimeMillis()
                            if (total > 0 && now - last > 200) {
                                last = now
                                onProgress(done.toFloat() / total)
                            }
                        }
                    }
                }
            }
            if (out.exists()) out.delete()
            if (!part.renameTo(out)) throw IOException("Could not save the update")
            Logs.i("update", "Downloaded update ${info.version}, ${out.length()} bytes")
            out
        } catch (e: Throwable) {
            part.delete()
            throw e
        }
    }

    fun install(ctx: Context, apk: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            Logs.w("update", "Install permission needed for Museio")
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", apk)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        Logs.i("update", "Opened the Android installer")
        return true
    }

    fun removeInstalled(ctx: Context) {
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
}
