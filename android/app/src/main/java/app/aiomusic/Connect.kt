package app.aiomusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class ServerInfo(val url: String, val name: String, val version: String)
data class QcSession(val secret: String, val code: String)

class VerifyError(msg: String) : IOException(msg)

object Connect {
    private val client = OkHttpClient.Builder()
        .addNetworkInterceptor(Net.guard)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun friendly(input: String, url: String, e: IOException): String {
        val typed = input.trim().startsWith("http://", true) || input.trim().startsWith("https://", true)
        val hint = " If this server uses plain HTTP, type http:// before the address."
        return when {
            e is SSLException -> "Secure connection to $url failed.$hint"
            e is UnknownHostException -> "Could not find $url. Check the address."
            e is SocketTimeoutException -> "$url did not respond."
            !typed -> "Could not connect to $url.$hint"
            else -> "Could not connect to $url (${e.message})."
        }
    }

    suspend fun verify(input: String): ServerInfo = withContext(Dispatchers.IO) {
        if (input.isBlank()) throw VerifyError("Enter your server address")
        val url = normalizeServer(input)
        val req = try {
            Request.Builder().url("$url/System/Info/Public").build()
        } catch (e: IllegalArgumentException) {
            throw VerifyError("That is not a valid address")
        }
        Net.pending = url.toHttpUrlOrNull()
        try {
            client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw VerifyError("No Jellyfin server found at $url (HTTP ${r.code})")
                if (req.url.isHttps && !r.request.url.isHttps) {
                    throw VerifyError("The server tried to switch from HTTPS to plain HTTP, so it was not trusted")
                }
                val o = try {
                    JSONObject(text)
                } catch (e: Exception) {
                    throw VerifyError("The server at $url is not Jellyfin")
                }
                if (!o.optString("ProductName").contains("jellyfin", ignoreCase = true)) {
                    throw VerifyError("The server at $url is not Jellyfin")
                }
                val base = r.request.url.toString().removeSuffix("/System/Info/Public")
                Logs.i("connect", "Verified Jellyfin server ${o.optString("ServerName")} ${o.optString("Version")} at $base")
                ServerInfo(base, o.optString("ServerName").ifBlank { "Jellyfin" }, o.optString("Version"))
            }
        } catch (e: VerifyError) {
            Logs.w("connect", e.message ?: "Verify failed")
            throw e
        } catch (e: IOException) {
            Logs.w("connect", "Could not reach $url: ${e.message}")
            throw IOException(friendly(input, url, e))
        }
    }

    suspend fun qcEnabled(url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url("$url/QuickConnect/Enabled").build()).execute().use { r ->
                r.isSuccessful && r.body?.string().orEmpty().trim().equals("true", ignoreCase = true)
            }
        } catch (e: IOException) {
            false
        }
    }

    suspend fun qcInitiate(url: String, deviceId: String): QcSession = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$url/QuickConnect/Initiate")
            .header("Authorization", authValue(deviceId, null))
            .post("".toRequestBody())
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code, "Quick Connect is not available (HTTP ${r.code})")
            val o = JSONObject(r.body?.string().orEmpty())
            Logs.v("connect", "Quick Connect code issued")
            QcSession(o.getString("Secret"), o.getString("Code"))
        }
    }

    suspend fun qcPoll(url: String, secret: String, deviceId: String): Boolean = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$url/QuickConnect/Connect?secret=${enc(secret)}")
            .header("Authorization", authValue(deviceId, null))
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code, "Quick Connect check failed (HTTP ${r.code})")
            JSONObject(r.body?.string().orEmpty()).optBoolean("Authenticated", false)
        }
    }
}
