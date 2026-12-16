package app.aiomusic

import kotlinx.coroutines.CancellationException
import java.util.Random

object Recommender {
    private const val SIZE = 50
    private const val DAY_MS = 86_400_000L

    private fun weight(h: Heard, now: Long): Double {
        val days = if (h.last > 0) (now - h.last) / DAY_MS.toDouble() else 60.0
        return (h.plays - 0.7 * h.skips) * Math.exp(-days / 30.0)
    }

    private fun jitter(id: String, day: Long): Double = Random(day * 31 + id.hashCode()).nextDouble() * 0.3

    suspend fun byIds(j: Jelly, ids: List<String>): List<TrackLite> {
        if (ids.isEmpty()) return emptyList()
        val found = j.tracksQuery("Ids=${ids.joinToString(",")}").associateBy { it.id }
        return ids.mapNotNull { found[it] }
    }

    private fun select(buckets: List<Pair<List<Pair<TrackLite, Double>>, Int>>, day: Long): List<TrackLite> {
        val chosen = LinkedHashMap<String, TrackLite>()
        val perArtist = HashMap<String, Int>()
        fun add(t: TrackLite): Boolean {
            if (chosen.containsKey(t.id)) return false
            val a = t.artist.substringBefore(", ").lowercase()
            if ((perArtist[a] ?: 0) >= 3) return false
            perArtist[a] = (perArtist[a] ?: 0) + 1
            chosen[t.id] = t
            return true
        }
        for ((list, quota) in buckets) {
            var n = 0
            for ((t, _) in list.sortedByDescending { it.second }) {
                if (n >= quota) break
                if (add(t)) n++
            }
        }
        if (chosen.size < SIZE) {
            for ((t, _) in buckets.flatMap { it.first }.sortedByDescending { it.second }) {
                if (chosen.size >= SIZE) break
                add(t)
            }
        }
        return chosen.values.toList().shuffled(Random(day))
    }

    suspend fun online(j: Jelly, heard: Collection<Heard>, day: Long): List<TrackLite> {
        val now = System.currentTimeMillis()
        val top = heard.map { it to weight(it, now) }.filter { it.second > 0.0 }.sortedByDescending { it.second }.take(30)
        val artistScore = HashMap<String, Double>()
        val genreScore = HashMap<String, Double>()
        if (top.isNotEmpty()) {
            val wById = top.associate { it.first.id to it.second }
            val found = try {
                byIds(j, top.map { it.first.id })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            for (t in found) {
                val w = wById[t.id] ?: 0.0
                t.artistIds.forEach { id -> artistScore.merge(id, w) { a, b -> a + b } }
                t.genres.forEach { g -> genreScore.merge(g, w) { a, b -> a + b } }
            }
        }
        val favs: List<TrackLite> = try {
            j.tracksQuery("Filters=IsFavorite&SortBy=Random&Limit=50")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        for (t in favs) {
            t.artistIds.forEach { id -> artistScore.merge(id, 1.5) { a, b -> a + b } }
            t.genres.forEach { g -> genreScore.merge(g, 1.5) { a, b -> a + b } }
        }
        val topArtists = artistScore.entries.sortedByDescending { it.value }.take(5).map { it.key }
        val topGenres = genreScore.entries.sortedByDescending { it.value }.take(3).map { it.key }

        suspend fun q(p: String): List<TrackLite> = try {
            j.tracksQuery(p)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }

        val fam: List<TrackLite> = if (topArtists.isEmpty()) emptyList() else q("ArtistIds=${topArtists.joinToString(",")}&SortBy=Random&Limit=120")
        val adj: List<TrackLite> = if (topGenres.isEmpty()) emptyList() else q("Genres=${enc(topGenres.joinToString("|"))}&SortBy=Random&Limit=120")
        val disc: List<TrackLite> = q("SortBy=Random&Limit=100")
        val seen = heard.associateBy { it.id }

        fun score(t: TrackLite, discover: Boolean): Double {
            var s = jitter(t.id, day)
            val h = seen[t.id]
            if (h == null) {
                s += 0.3
            } else {
                s -= 0.5 * h.skips
                if (h.last > 0 && now - h.last < DAY_MS) s -= 3.0
            }
            if (!discover) {
                s += t.artistIds.maxOfOrNull { artistScore[it] ?: 0.0 } ?: 0.0
                s += 0.4 * t.genres.sumOf { genreScore[it] ?: 0.0 }
            }
            return s
        }

        val famAll = (fam + favs).distinctBy { it.id }
        return select(
            listOf(
                famAll.map { it to score(it, false) } to 20,
                adj.map { it to score(it, false) } to 20,
                disc.map { it to score(it, true) } to 10,
            ),
            day,
        )
    }

    fun offline(local: List<TrackLite>, heard: Collection<Heard>, day: Long): List<TrackLite> {
        val now = System.currentTimeMillis()
        val nameScore = HashMap<String, Double>()
        for (h in heard) {
            val w = weight(h, now)
            if (w <= 0.0) continue
            h.artist.split(", ").forEach { n -> nameScore.merge(n.lowercase(), w) { a, b -> a + b } }
        }
        val seen = heard.associateBy { it.id }
        val fam = ArrayList<Pair<TrackLite, Double>>()
        val disc = ArrayList<Pair<TrackLite, Double>>()
        for (t in local) {
            var s = jitter(t.id, day)
            val h = seen[t.id]
            if (h == null) {
                s += 0.3
            } else {
                s -= 0.5 * h.skips
                if (h.last > 0 && now - h.last < DAY_MS) s -= 3.0
            }
            val art = t.artist.split(", ").maxOf { nameScore[it.lowercase()] ?: 0.0 }
            if (art > 0.0) fam.add(t to (s + art)) else disc.add(t to s)
        }
        return select(listOf(fam to 30, disc to 20), day)
    }
}
