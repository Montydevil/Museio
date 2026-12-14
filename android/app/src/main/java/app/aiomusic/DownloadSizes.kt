package app.aiomusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object DownloadSizes {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun flacBytes(vm: MainVM, ids: List<String>): Long = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext 0L
        val s = vm.store
        var sum = 0L
        for (chunk in ids.distinct().chunked(100)) {
            val req = Request.Builder()
                .url("${s.server}/Items?userId=${s.userId}&Ids=${chunk.joinToString(",")}&Fields=MediaSources")
                .header("Authorization", authValue(s.deviceId, s.token))
                .build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
                val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("Items")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val size = arr.getJSONObject(i).optJSONArray("MediaSources")?.optJSONObject(0)?.optLong("Size", 0L) ?: 0L
                        sum += size
                    }
                }
            }
        }
        sum
    }

    fun opusBytes(totalMs: Long, kbps: Int): Long = totalMs / 1000L * kbps * 1000L / 8L
}
