package app.aiomusic

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import java.io.IOException

object Net {
    @Volatile
    var server = ""

    @Volatile
    var token = ""

    @Volatile
    var deviceId = ""

    @Volatile
    var pending: HttpUrl? = null

    private val KEY = Regex("([?&])api_key=[^&#]*(&|\$)")

    fun sync(server: String, token: String, deviceId: String) {
        this.server = server
        this.token = token
        this.deviceId = deviceId
    }

    fun load(ctx: Context) {
        Store(ctx)
    }

    private fun serverUrl(): HttpUrl? = server.toHttpUrlOrNull()

    private fun same(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host == b.host && a.port == b.port

    private fun dev() = deviceId.ifEmpty { "museio" }

    fun isServer(u: HttpUrl): Boolean {
        val s = serverUrl() ?: return false
        return same(u, s)
    }

    fun sameHost(u: HttpUrl): Boolean {
        val s = serverUrl() ?: return false
        return u.host.equals(s.host, ignoreCase = true)
    }

    fun toServer(u: HttpUrl): HttpUrl? {
        val s = serverUrl() ?: return null
        if (!u.host.equals(s.host, ignoreCase = true)) return null
        return u.newBuilder().scheme(s.scheme).port(s.port).build()
    }

    fun cleartextOk(u: HttpUrl): Boolean =
        listOfNotNull(serverUrl(), pending).any { it.scheme == "http" && same(u, it) }

    fun strip(s: String): String =
        KEY.replace(s) { m -> if (m.groupValues[2] == "&") m.groupValues[1] else "" }.trimEnd('?', '&')

    fun keyed(url: String): String {
        val u = url.toHttpUrlOrNull() ?: return url
        if (token.isEmpty() || !isServer(u) || url.contains("api_key=")) return url
        return url + (if (url.contains('?')) "&" else "?") + "api_key=" + token
    }

    val auth = Interceptor { chain ->
        var req = chain.request()
        val key = req.url.queryParameter("api_key")
        if (isServer(req.url)) {
            if (!key.isNullOrEmpty()) {
                val clean = req.url.newBuilder().removeAllQueryParameters("api_key").build()
                val b = req.newBuilder().url(clean)
                if (req.header("Authorization") == null) b.header("Authorization", authValue(dev(), key))
                req = b.build()
            } else if (req.header("Authorization") == null && token.isNotEmpty()) {
                req = req.newBuilder().header("Authorization", authValue(dev(), token)).build()
            }
        }
        chain.proceed(req)
    }

    val guard = Interceptor { chain ->
        val url = chain.request().url
        if (!url.isHttps && !cleartextOk(url)) throw IOException("Blocked an unencrypted connection to ${url.host}")
        chain.proceed(chain.request())
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun resolve(spec: DataSpec): DataSpec {
        val scheme = spec.uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return spec
        val url = spec.uri.toString().toHttpUrlOrNull() ?: throw IOException("Invalid address")
        if (!url.isHttps && !cleartextOk(url)) throw IOException("Blocked an unencrypted connection to ${url.host}")
        if (!isServer(url)) return spec
        val key = url.queryParameter("api_key")
        var out = spec
        if (!key.isNullOrEmpty()) {
            out = out.withUri(Uri.parse(url.newBuilder().removeAllQueryParameters("api_key").build().toString()))
        }
        val tok = if (!key.isNullOrEmpty()) key else token
        if (tok.isNotEmpty()) out = out.withAdditionalHeaders(mapOf("Authorization" to authValue(dev(), tok)))
        return out
    }
}
