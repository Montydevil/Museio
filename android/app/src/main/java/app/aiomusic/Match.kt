package app.aiomusic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

class AlbumSession(val album: AlbumFull) {
    var streams: List<StreamOpt>? = null
    var files: List<RemoteFile> = emptyList()
    var map: List<Int> = emptyList()
    val tried = mutableSetOf<Int>()
}

object Match {
    private val punct = Regex("""[^\p{L}\p{N}]+""")
    private val quotes = Regex("['’`]")
    private val ext = Regex("""\.(flac|mp3|m4a|aac|ogg|opus|wav)$""", RegexOption.IGNORE_CASE)
    private val artistSplit = Regex(""",|&| feat\.?| ft\.?| x """, RegexOption.IGNORE_CASE)
    private val digits = Regex("[0-9]{1,3}")

    fun nrm(s: String): String = s.lowercase().replace(quotes, "").replace("&", " and ").replace(punct, " ").trim()

    fun mainArtist(a: String): String = nrm(a.split(artistSplit).first())

    private fun fileCore(name: String, albumArtist: String): String {
        var s = " " + nrm(name.replace(ext, "")) + " "
        val a = mainArtist(albumArtist)
        if (a.isNotEmpty()) s = s.replace(" $a ", " ")
        return s.trim()
    }

    fun matches(fname: String, title: String, albumArtist: String): Boolean {
        val nt = nrm(title)
        if (nt.isEmpty()) return false
        val tok = fileCore(fname, albumArtist).split(" ")
        return (0..2).any { k -> tok.take(k).all { digits.matches(it) } && tok.drop(k).joinToString(" ") == nt }
    }
}

object Resolver {
    private fun buildMap(s: AlbumSession) {
        val used = mutableSetOf<Int>()
        s.map = s.album.tracks.map { t ->
            val i = s.files.indices.firstOrNull { k -> k !in used && Match.matches(s.files[k].name, t.title, s.album.artist) } ?: -1
            if (i >= 0) used.add(i)
            i
        }
    }

    private suspend fun applyJob(api: Api, s: AlbumSession, first: JobView, onStatus: (String) -> Unit) {
        var jb = first
        repeat(40) {
            s.files = jb.files.sortedWith(compareBy<RemoteFile> { it.trackNumber ?: 999 }.thenBy { it.name.lowercase() })
            buildMap(s)
            if (jb.finished) return
            onStatus("${jb.status.ifBlank { "Working" }} ${(jb.progress * 100).toInt()}%")
            delay(3000)
            jb = api.job(jb.jobUrl)
        }
    }

    suspend fun ensureSource(api: Api, s: AlbumSession, n: Int, onStatus: (String) -> Unit): Boolean {
        if (s.map.getOrElse(n) { -1 } >= 0) return true
        val streams = s.streams ?: api.streams(s.album.id).also { s.streams = it }
        val a = Match.mainArtist(s.album.artist)
        val cand = streams.indices.filter { i ->
            i !in s.tried && (a.isEmpty() || " ${Match.nrm(streams[i].description)} ".contains(" $a "))
        }.take(5)
        for (i in cand) {
            s.tried.add(i)
            try {
                onStatus("Trying ${streams[i].description}")
                applyJob(api, s, api.job(streams[i].resolveUrl), onStatus)
                if (s.map.getOrElse(n) { -1 } >= 0) return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onStatus("Skipping source: ${e.message}")
            }
        }
        return false
    }
}
