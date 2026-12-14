package app.aiomusic

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

class Store(ctx: Context) {
    private val p = EncryptedSharedPreferences.create(
        ctx,
        "aiomusic_secure",
        MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    var manifestBase: String
        get() = p.getString("manifest", "") ?: ""
        set(v) { p.edit().putString("manifest", v).apply() }

    var server: String
        get() = p.getString("server", "") ?: ""
        set(v) { p.edit().putString("server", v).apply() }

    fun recents(): List<AlbumLite> {
        val a = JSONArray(p.getString("recents", "[]") ?: "[]")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            AlbumLite(o.optString("id"), o.optString("title"), o.optString("artist"), o.optString("year"), o.optString("cover"))
        }
    }

    fun saveRecents(list: List<AlbumLite>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist).put("year", it.year).put("cover", it.cover))
        }
        p.edit().putString("recents", a.toString()).apply()
    }

    fun clear() { p.edit().clear().apply() }
}
