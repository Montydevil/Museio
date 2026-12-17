package app.aiomusic

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

class Store(ctx: Context) {
    private val p = EncryptedSharedPreferences.create(
        ctx,
        "aiomusic_secure",
        MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private fun s(k: String): String = p.getString(k, "") ?: ""

    val server: String get() = s("server")
    val userName: String get() = s("user")
    val userId: String get() = s("userId")
    val token: String get() = s("token")

    val deviceId: String
        get() {
            var d = s("device")
            if (d.isEmpty()) {
                d = UUID.randomUUID().toString()
                p.edit().putString("device", d).apply()
            }
            return d
        }

    init {
        Net.sync(server, token, deviceId)
    }

    var opus: Boolean
        get() = p.getBoolean("opus", false)
        set(v) { p.edit().putBoolean("opus", v).apply() }

    var kbps: Int
        get() = p.getInt("kbps", 128)
        set(v) { p.edit().putInt("kbps", v).apply() }

    var offline: Boolean
        get() = p.getBoolean("offline", false)
        set(v) { p.edit().putBoolean("offline", v).apply() }

    var verbose: Boolean
        get() = p.getBoolean("verbose", false)
        set(v) { p.edit().putBoolean("verbose", v).apply() }

    fun save(l: Login) {
        p.edit()
            .putString("server", l.server)
            .putString("userId", l.userId)
            .putString("token", l.token)
            .putString("user", l.userName)
            .apply()
        Net.sync(l.server, l.token, deviceId)
    }

    fun signOut() {
        val srv = server
        val tok = token
        val dev = deviceId
        if (srv.isNotEmpty() && tok.isNotEmpty()) {
            Thread {
                try {
                    val req = Request.Builder()
                        .url("$srv/Sessions/Logout")
                        .header("Authorization", authValue(dev, tok))
                        .post(ByteArray(0).toRequestBody())
                        .build()
                    OkHttpClient.Builder()
                        .addNetworkInterceptor(Net.guard)
                        .callTimeout(10, TimeUnit.SECONDS)
                        .build()
                        .newCall(req)
                        .execute()
                        .close()
                } catch (e: Exception) {
                    Logs.w("auth", "Could not log out on the server: ${e.message}")
                }
            }.start()
        }
        p.edit().remove("userId").remove("token").apply()
        Net.sync(srv, "", dev)
    }
}
