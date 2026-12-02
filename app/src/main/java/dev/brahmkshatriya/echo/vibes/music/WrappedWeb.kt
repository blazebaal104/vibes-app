package dev.brahmkshatriya.echo.vibes.music

import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import java.net.URLEncoder
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Turns a [WrappedData] into the JSON the Wrapped film (assets/wrapped/index.html) plays: every song
 * gets a fresh 30 s preview (the soundtrack under each scene) and the top ones their music video.
 * The film decides which scenes to show from what is here, so every listener gets a different one.
 */
object WrappedWeb {
    private val zone get() = ZoneId.systemDefault()

    suspend fun payload(d: WrappedData): String = withContext(Dispatchers.Default) {
        // songs in order of importance: the cap keeps Deezer's rate limit happy
        val songs = LinkedHashMap<String, SongRef>()
        fun want(s: SongRef?) { if (s != null && songs.size < 80) songs.putIfAbsent(s.key, s) }
        want(d.first?.song); d.topSongs.take(12).forEach { want(it.song) }
        d.topArtists.take(6).forEach { a -> a.songs.forEach(::want); want(a.topSong) }
        d.genres.forEach { want(it.song) }; d.months.forEach { want(it.topSong) }
        want(d.topPlaylist?.song); want(d.album?.song)
        d.global?.circle?.forEach { c -> want(c.profile.top4.firstOrNull()) }
        d.hourSongs.forEach(::want); d.topSongs.drop(12).forEach { want(it.song) }

        val gate = Semaphore(5)
        val previews = coroutineScope {
            songs.values.map { s -> async { gate.withPermit { s.key to withTimeoutOrNull(12_000) { runCatching { VibesGraph.deezer.freshPreview(null, s) }.getOrNull() } } } }
                .awaitAll().mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
        }
        val videoFor = listOfNotNull(d.topSongs.getOrNull(0)?.song, d.topSongs.getOrNull(1)?.song, d.topSongs.getOrNull(2)?.song) +
            d.topArtists.firstOrNull()?.songs.orEmpty()
        val videos = coroutineScope {
            videoFor.distinctBy { it.key }.map { s -> async { s.key to withTimeoutOrNull(10_000) { runCatching { youtubeId(s) }.getOrNull() } } }
                .awaitAll().mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
        }
        json(d, previews, videos).toString()
    }

    private fun song(s: SongRef?, previews: Map<String, String>, videos: Map<String, String>): JsonElement = if (s == null) JsonNull else buildJsonObject {
        put("t", s.title); put("a", s.artist); put("c", s.cover?.takeIf { it.startsWith("http") })
        put("p", previews[s.key]); put("v", videos[s.key])
    }

    private fun json(d: WrappedData, previews: Map<String, String>, videos: Map<String, String>): JsonObject {
        fun S(s: SongRef?) = song(s, previews, videos)
        fun min(ms: Long) = ms / 60_000
        fun dayMs(day: LocalDate?) = day?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        val totalMs = d.minutes * 60_000
        val top = d.topSongs
        val topArtist = d.topArtists.firstOrNull()
        val loyal = topArtist != null && totalMs > 0 && topArtist.ms.toDouble() / totalMs >= 0.3
        val explorer = d.distinctArtists >= 150 || (d.distinctArtists >= 40 && d.distinctArtists.toDouble() / d.distinctSongs.coerceAtLeast(1) >= 0.35)
        val loop = top.firstOrNull()?.let { it.bestDayPlays >= 6 || it.plays.toDouble() / d.plays.coerceAtLeast(1) >= 0.05 } == true
        val m0 = YearMonth.from(java.time.Instant.ofEpochMilli(d.from).atZone(zone))
        val today = YearMonth.now(zone)
        val monthMs = LongArray(12); val monthSong = arrayOfNulls<SongRef>(12); val monthBest = LongArray(12)
        d.months.forEach { m ->
            val i = (m0.until(m.month, java.time.temporal.ChronoUnit.MONTHS)).toInt().coerceIn(0, 11)
            monthMs[i] += m.ms
            if (m.ms > monthBest[i]) { monthBest[i] = m.ms; monthSong[i] = m.topSong }
        }
        return buildJsonObject {
            put("name", d.me?.displayName?.ifBlank { null } ?: d.me?.username ?: "")
            put("year", d.year); put("preview", d.preview); put("to", d.to)
            put("nextDrop", WrappedSchedule.dropDate(d.edition + 1).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)))
            put("minutes", d.minutes); put("plays", d.plays); put("songsCount", d.distinctSongs); put("artistsCount", d.distinctArtists)
            put("activeDays", d.activeDays); put("streak", d.longestStreak)
            put("weekday", d.busiestWeekday?.let { it.value % 7 })
            putJsonArray("hours") { d.hours.forEach { add(JsonPrimitive(min(it))) } }
            putJsonArray("hourSongs") { d.hourSongs.forEach { add(S(it)) } }
            d.first?.let { f -> putJsonObject("first") { put("s", S(f.song)); put("at", d.firstAt); put("plays", f.plays) } }
            putJsonArray("topSongs") {
                top.forEach { t -> add(buildJsonObject { put("s", S(t.song)); put("plays", t.plays); put("min", min(t.ms)); put("firstAt", t.firstAt); put("bestDay", dayMs(t.bestDay)); put("bestDayPlays", t.bestDayPlays) }) }
            }
            putJsonArray("topArtists") {
                d.topArtists.forEach { a ->
                    add(buildJsonObject {
                        put("n", a.name); put("min", min(a.ms)); put("plays", a.plays); put("img", a.picture)
                        put("s", S(a.songs.getOrNull(0) ?: a.topSong)); put("s2", S(a.songs.getOrNull(1))); put("s3", S(a.songs.getOrNull(2)))
                    })
                }
            }
            putJsonArray("allArtists") {
                (d.allArtists.ifEmpty { d.topArtists.map { it.name to it.ms } }).forEach { (n, ms) -> add(buildJsonObject { put("n", n); put("min", min(ms)) }) }
            }
            putJsonArray("genres") { d.genres.forEach { g -> add(buildJsonObject { put("n", g.name); put("min", min(g.ms)); put("s", S(g.song)) }) } }
            d.topPlaylist?.let { p ->
                putJsonObject("playlist") {
                    put("n", p.name); put("cover", p.cover); put("min", min(p.ms)); put("plays", p.plays)
                    putJsonArray("covers") { (p.covers.ifEmpty { listOfNotNull(p.cover) }).forEach { add(JsonPrimitive(it)) } }
                    put("s", S(p.song))
                }
            }
            d.album?.let { a ->
                putJsonObject("album") {
                    put("t", a.title); put("a", a.artist); put("cover", a.cover); put("min", min(a.ms)); put("s", S(a.song))
                    putJsonArray("tracks") { a.tracks.forEach { (t, ms) -> add(buildJsonObject { put("t", t); put("min", min(ms)) }) } }
                }
            }
            putJsonArray("months") {
                for (i in 0 until 12) {
                    val ym = m0.plusMonths(i.toLong())
                    add(buildJsonObject { put("m", "%04d-%02d".format(ym.year, ym.monthValue)); put("min", min(monthMs[i])); put("s", S(monthSong[i])); put("future", d.preview && ym.isAfter(today)) })
                }
            }
            val g = d.global
            if (g != null) {
                putJsonObject("global") {
                    put("listeners", g.listeners); put("totalMinutes", g.totalMinutes); put("minutesRank", g.myMinutesRank); put("firstRank", g.firstListenerRank); put("users", g.users)
                    topArtist?.let { a -> g.artistRanks[a.name]?.let { (r, fans) -> putJsonObject("fanRank") { put("r", r); put("fans", fans) } } }
                }
                putJsonArray("circle") {
                    g.circle.filter { it.pct > 0 || it.shared.isNotEmpty() }.forEach { c ->
                        add(buildJsonObject {
                            put("id", c.profile.id); put("name", c.profile.displayName.ifBlank { c.profile.username }); put("img", c.profile.avatarUrl)
                            put("col", c.profile.avatarColor); put("emoji", c.profile.avatarEmoji); put("pct", c.pct)
                            putJsonArray("shared") { c.shared.forEach { add(JsonPrimitive(it)) } }; put("s", S(c.profile.top4.firstOrNull()))
                        })
                    }
                }
            }
            putJsonObject("profile") { put("loyal", loyal); put("explorer", explorer); put("loop", loop) }
        }
    }

    private val videoId = Regex(""""videoId":"([\w-]{11})"""")
    private val videoIdEscaped = Regex("""\\x22videoId\\x22:\\x22([\w-]{11})\\x22""")

    /** The official video of a song: first YouTube result for "title artist official video". */
    suspend fun youtubeId(s: SongRef): String? = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode("${s.title} ${s.artist.split(", ").first()} official video", "UTF-8")
        val req = Request.Builder().url("https://www.youtube.com/results?search_query=$q&hl=it")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36")
            .header("Accept-Language", "it-IT,it;q=0.9")
            .header("Cookie", "SOCS=CAI; CONSENT=YES+1") // skips the EU consent page
            .build()
        VibesGraph.supa.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val html = r.body.string()
            videoId.find(html)?.groupValues?.get(1) ?: videoIdEscaped.find(html)?.groupValues?.get(1)
        }
    }
}
