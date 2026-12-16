package app.aiomusic

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Heard(val id: String, val title: String, val artist: String, val plays: Int, val skips: Int, val last: Long)

data class SavedChart(val at: Long, val entries: List<ChartEntry>)

object LocalPrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("museio_local", Context.MODE_PRIVATE)

    fun user(ctx: Context): String = p(ctx).getString("user", "") ?: ""

    fun setUser(ctx: Context, id: String) {
        p(ctx).edit().putString("user", id).apply()
    }

    fun country(ctx: Context): String = p(ctx).getString("country", "") ?: ""

    fun countries(ctx: Context): List<String> =
        country(ctx).split(',').map { it.trim().uppercase() }.filter { it.length == 2 }.distinct()

    fun setCountries(ctx: Context, codes: List<String>) {
        p(ctx).edit().putString("country", codes.joinToString(",")).apply()
    }

    fun setCountry(ctx: Context, code: String) {
        p(ctx).edit().putString("country", code).apply()
    }

    fun saveChart(ctx: Context, key: String, entries: List<ChartEntry>) {
        if (entries.isEmpty()) {
            Logs.w("charts", "Chart $key came back empty, not saving it")
            return
        }
        val arr = JSONArray()
        entries.forEach { arr.put(JSONObject().put("t", it.title).put("a", it.artist)) }
        val o = JSONObject().put("at", System.currentTimeMillis()).put("items", arr)
        p(ctx).edit().putString("chart_$key", o.toString()).apply()
    }

    fun chart(ctx: Context, key: String): SavedChart? {
        val s = p(ctx).getString("chart_$key", null) ?: return null
        return try {
            val o = JSONObject(s)
            val a = o.getJSONArray("items")
            SavedChart(
                o.getLong("at"),
                (0 until a.length()).map { ChartEntry(a.getJSONObject(it).optString("t"), a.getJSONObject(it).optString("a")) },
            )
        } catch (e: Exception) {
            null
        }
    }

    fun dropChart(ctx: Context, key: String) {
        p(ctx).edit().remove("chart_$key").remove("ids_$key").apply()
    }

    fun saveIds(ctx: Context, key: String, day: Long, ids: List<String>) {
        val o = JSONObject().put("day", day).put("ids", JSONArray(ids))
        p(ctx).edit().putString("ids_$key", o.toString()).apply()
    }

    fun ids(ctx: Context, key: String, day: Long): List<String>? {
        val s = p(ctx).getString("ids_$key", null) ?: return null
        return try {
            val o = JSONObject(s)
            if (o.getLong("day") != day) {
                null
            } else {
                val a = o.getJSONArray("ids")
                (0 until a.length()).map { a.getString(it) }
            }
        } catch (e: Exception) {
            null
        }
    }

    fun clearIds(ctx: Context, key: String) {
        p(ctx).edit().remove("ids_$key").apply()
    }
}

object Taste {
    private const val MAX = 400

    private fun sp(ctx: Context) = ctx.getSharedPreferences("museio_local", Context.MODE_PRIVATE)

    private fun key(ctx: Context) = "heard_" + LocalPrefs.user(ctx)

    @Synchronized
    fun load(ctx: Context): Map<String, Heard> {
        val s = sp(ctx).getString(key(ctx), "[]") ?: "[]"
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { a.getJSONObject(it) }.associate { o ->
                o.getString("i") to Heard(o.getString("i"), o.optString("t"), o.optString("a"), o.optInt("p"), o.optInt("s"), o.optLong("l"))
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    @Synchronized
    fun record(ctx: Context, id: String, title: String, artist: String, listened: Boolean) {
        if (id.isBlank()) return
        val m = load(ctx).toMutableMap()
        val old = m[id]
        val now = System.currentTimeMillis()
        m[id] = Heard(
            id,
            title,
            artist,
            (old?.plays ?: 0) + (if (listened) 1 else 0),
            (old?.skips ?: 0) + (if (listened) 0 else 1),
            if (listened) now else (old?.last ?: 0L),
        )
        val kept = m.values.sortedByDescending { it.last }.take(MAX)
        val arr = JSONArray()
        kept.forEach {
            arr.put(JSONObject().put("i", it.id).put("t", it.title).put("a", it.artist).put("p", it.plays).put("s", it.skips).put("l", it.last))
        }
        sp(ctx).edit().putString(key(ctx), arr.toString()).apply()
    }

    @Synchronized
    fun clear(ctx: Context) {
        sp(ctx).edit().remove(key(ctx)).apply()
    }
}
