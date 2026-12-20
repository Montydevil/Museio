package app.aiomusic

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileNotFoundException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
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

    private val publicClient by lazy {
        OkHttpClient.Builder()
            .dns(publicOnly)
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
        if (mode != "r") {
            Logs.w(Logs.AUTO, "Refused artwork: not a read-only request")
            throw FileNotFoundException("Read only")
        }
        val ctx = context ?: throw FileNotFoundException()
        val raw = uri.getQueryParameter("u")
        if (raw == null) {
            Logs.w(Logs.AUTO, "Refused artwork: the request has no image address")
            throw FileNotFoundException()
        }
        Net.load(ctx)
        val url = raw.toHttpUrlOrNull()
        if (url == null) {
            Logs.w(Logs.AUTO, "Refused artwork: the image address is not a valid web address")
            throw FileNotFoundException()
        }
        val onServer = Net.toServer(url)
        val imagePath = url.encodedPath.contains("/images/", ignoreCase = true)
        val serverImage = onServer != null && imagePath
        val podcastArt = !serverImage && url.isHttps && isKnownExternal(ctx, raw)
        if (!serverImage && !podcastArt) {
            Logs.w(Logs.AUTO, "Refused artwork: server configured=${Net.server.isNotEmpty()}, host matches server=${onServer != null}, image path=$imagePath, https=${url.isHttps}")
            throw FileNotFoundException()
        }
        Logs.va("Artwork requested: ${if (serverImage) "server image" else "podcast image from ${url.host}"}")
        val clean = Net.strip(raw)
        val target = if (serverImage) Net.strip(onServer.toString()) else clean
        val dir = File(ctx.cacheDir, "autoart")
        dir.mkdirs()
        val f = File(dir, sha(clean))
        if (locks.size > MAX_KNOWN) locks.clear()
        val lock = locks.getOrPut(f.name) { Any() }
        synchronized(lock) {
            if (!f.exists() || f.length() == 0L) {
                val files = dir.listFiles()
                if (files != null && files.size > 400) files.forEach { it.delete() }
                val t0 = System.currentTimeMillis()
                try {
                    fetch(target, f, serverImage)
                } catch (e: Exception) {
                    Logs.w(Logs.AUTO, "Artwork fetch failed: ${e.message}")
                    throw e
                }
                Logs.va("Artwork fetched in ${System.currentTimeMillis() - t0} ms")
            } else {
                Logs.va("Artwork served from cache")
            }
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun isKnownExternal(ctx: Context, raw: String): Boolean {
        val want = Net.strip(raw)
        if (known.contains(want)) return true
        PodcastStore.load(ctx)
        return PodcastStore.subs.any { it.art.isNotBlank() && Net.strip(it.art) == want }
    }

    private fun fetch(start: String, out: File, server: Boolean) {
        var url: HttpUrl = start.toHttpUrlOrNull() ?: throw FileNotFoundException("Bad address")
        var onServer = server
        var hops = 0
        while (true) {
            var next: HttpUrl? = null
            val c = if (onServer) client else publicClient
            c.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (r.isRedirect) {
                    val loc = r.header("Location")?.let { r.request.url.resolve(it) }
                        ?: throw FileNotFoundException("Bad redirect")
                    hops++
                    if (hops > MAX_HOPS) throw FileNotFoundException("Too many redirects")
                    if (!loc.isHttps && !(onServer && Net.isServer(loc))) {
                        throw FileNotFoundException("Redirected to an insecure address (${loc.scheme}://${loc.host})")
                    }
                    if (onServer && (Net.isServer(loc) || (Net.sameHost(loc) && loc.isHttps))) {
                        Logs.va("Artwork redirected (${r.code}) within the server")
                    } else {
                        onServer = false
                        Logs.va("Artwork redirected (${r.code}) to ${loc.host}, continuing without credentials")
                    }
                    next = loc
                } else {
                    save(r, out)
                }
            }
            url = next ?: return
        }
    }

    private fun save(r: Response, out: File) {
        if (!r.isSuccessful) throw FileNotFoundException("HTTP ${r.code} from ${r.request.url.host}")
        val body = r.body ?: throw FileNotFoundException("Empty response")
        val tmp = File(out.parentFile, out.name + "." + System.nanoTime() + ".tmp")
        var total = 0L
        try {
            body.byteStream().use { input ->
                tmp.outputStream().use { o ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) throw FileNotFoundException("Image too large")
                        o.write(buf, 0, n)
                    }
                }
            }
            if (total == 0L) throw FileNotFoundException("Empty image")
            if (!tmp.renameTo(out) && !(out.exists() && out.length() > 0L)) {
                throw FileNotFoundException("Could not store image")
            }
        } finally {
            tmp.delete()
        }
    }

    companion object {
        private const val MAX_BYTES = 8L * 1024 * 1024
        private const val MAX_HOPS = 3
        private const val MAX_KNOWN = 3000

        private val known: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        private val locks = ConcurrentHashMap<String, Any>()

        private val publicOnly = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val all = Dns.SYSTEM.lookup(hostname)
                if (all.any { blocked(it) }) throw UnknownHostException("Address not allowed")
                return all
            }
        }

        private fun blocked(a: InetAddress): Boolean {
            if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return true
            val b = a.address
            if (a is Inet6Address) return (b[0].toInt() and 0xfe) == 0xfc
            if (b.size == 4) {
                val b0 = b[0].toInt() and 0xff
                val b1 = b[1].toInt() and 0xff
                if (b0 == 100 && b1 in 64..127) return true
                if (b0 == 0) return true
            }
            return false
        }

        private fun sha(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        fun uri(ctx: Context, url: String): Uri? {
            if (url.isBlank()) return null
            val clean = Net.strip(url)
            if (clean.startsWith("https://")) {
                if (known.size > MAX_KNOWN) known.clear()
                known.add(clean)
            }
            return Uri.Builder()
                .scheme("content")
                .authority(ctx.packageName + ".art")
                .path("/img")
                .appendQueryParameter("u", clean)
                .build()
        }
    }
}
