package app.aiomusic

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class ArtProvider : ContentProvider() {
    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(Net.guard)
            .addInterceptor(Net.auth)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/*"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        val ctx = context ?: throw FileNotFoundException()
        val raw = uri.getQueryParameter("u") ?: throw FileNotFoundException()
        Net.load(ctx)
        val url = raw.toHttpUrlOrNull() ?: throw FileNotFoundException()
        if (!Net.isServer(url) || !url.encodedPath.contains("/Images/")) {
            Logs.w(Logs.AUTO, "Refused an artwork request that is not a server image")
            throw FileNotFoundException()
        }
        val clean = Net.strip(raw)
        val dir = File(ctx.cacheDir, "autoart")
        dir.mkdirs()
        val f = File(dir, sha(clean))
        if (!f.exists() || f.length() == 0L) {
            val files = dir.listFiles()
            if (files != null && files.size > 400) files.forEach { it.delete() }
            val t0 = System.currentTimeMillis()
            try {
                fetch(clean, f)
            } catch (e: Exception) {
                Logs.w(Logs.AUTO, "Artwork fetch failed: ${e.message}")
                throw e
            }
            Logs.va("Artwork fetched in ${System.currentTimeMillis() - t0} ms")
        } else {
            Logs.va("Artwork served from cache")
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun fetch(url: String, out: File) {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw FileNotFoundException("HTTP ${r.code}")
            val body = r.body ?: throw FileNotFoundException("Empty response")
            val tmp = File(out.parentFile, out.name + ".tmp")
            var total = 0L
            body.byteStream().use { input ->
                tmp.outputStream().use { o ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) {
                            tmp.delete()
                            throw FileNotFoundException("Image too large")
                        }
                        o.write(buf, 0, n)
                    }
                }
            }
            if (!tmp.renameTo(out)) {
                tmp.delete()
                throw FileNotFoundException("Could not store image")
            }
        }
    }

    companion object {
        private const val MAX_BYTES = 8L * 1024 * 1024

        private fun sha(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        fun uri(ctx: Context, url: String): Uri? {
            if (url.isBlank()) return null
            return Uri.Builder()
                .scheme("content")
                .authority(ctx.packageName + ".art")
                .path("/img")
                .appendQueryParameter("u", Net.strip(url))
                .build()
        }
    }
}
