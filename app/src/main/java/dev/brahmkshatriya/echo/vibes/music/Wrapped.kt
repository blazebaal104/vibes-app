package dev.brahmkshatriya.echo.vibes.music

import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.backend.Profile
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * When Vibes Wrapped comes out. Like Spotify, the same day for everybody: one year after the very
 * first song ever played on Vibes (the first row of vibes_listens: zamb_marco, 5 Nov 2026 at
 * 15:53:14 UTC). Written here once, so the date can never move if an old phone uploads older listens
 * later. Every edition covers the 12 months before its drop.
 */
object WrappedSchedule {
    const val FIRST_PLAY_MS = 1_793_893_994_932L

    /** After the drop, the banner stays on Home this long (the Wrapped stays in Stats forever). */
    private const val BANNER_DAYS = 45L

    private fun utc(ms: Long) = Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC)

    /** Drop instant of edition [n] (1 = the first, a year after the first play). */
    fun dropAt(n: Int): Long = utc(FIRST_PLAY_MS).plusYears(n.toLong()).toInstant().toEpochMilli()

    /** Start of the listening period of edition [n]. */
    fun startOf(n: Int): Long = dropAt(n - 1)

    /** The newest edition already out, 0 if none yet. */
    fun latestEdition(now: Long = System.currentTimeMillis()): Int {
        var n = 0
        while (dropAt(n + 1) <= now) n++
        return n
    }

    /** The next edition to come out. */
    fun nextEdition(now: Long = System.currentTimeMillis()) = latestEdition(now) + 1

    /** True while the latest drop is fresh: the big banner on Home. */
    fun bannerLive(now: Long = System.currentTimeMillis()): Boolean {
        val n = latestEdition(now)
        return n > 0 && now - dropAt(n) < BANNER_DAYS * 86_400_000L
    }

    /** "2027": the year the edition comes out (shown on the record). */
    fun yearOf(n: Int): Int = utc(dropAt(n)).year

    fun dropDate(n: Int): LocalDate = Instant.ofEpochMilli(dropAt(n)).atZone(ZoneId.systemDefault()).toLocalDate()
}

/** Which Wrapped to open: a published edition, or (admins) the next one with the data so far. */
data class WrappedRequest(val edition: Int, val preview: Boolean)

data class SongStat(
    val song: SongRef, val plays: Int, val ms: Long, val firstAt: Long,
    /** The day it was played most, and how many times. */
    val bestDay: LocalDate?, val bestDayPlays: Int,
)

data class ArtistStat(
    val name: String, val ms: Long, val plays: Int, val topSong: SongRef?, val picture: String? = null,
    /** Their three most played songs, best first. */
    val songs: List<SongRef> = listOfNotNull(topSong),
)

data class MonthStat(val month: YearMonth, val ms: Long, val topSong: SongRef?)

data class GenreStat(val name: String, val ms: Long, val song: SongRef?)

data class PlaylistStat(
    val name: String, val cover: String?, val ms: Long, val plays: Int,
    /** Covers of the songs played from it (most played first) and its most played song. */
    val covers: List<String> = emptyList(), val song: SongRef? = null,
)

/** The album of the year: its tracklist, with how long each track was played. */
data class AlbumStat(val title: String, val artist: String, val cover: String?, val ms: Long, val song: SongRef?, val tracks: List<Pair<String, Long>>)

/** A friend in the "circle": how close their year in music was to mine (0-100). */
data class CircleStat(val profile: Profile, val pct: Int, val shared: List<String>)

/** What only the server knows (it sees every listener): aggregates about me. */
data class WrappedGlobal(
    val listeners: Int,
    val totalMinutes: Long,
    val myMinutesRank: Int?,
    val firstListenerRank: Int?,
    val users: Int,
    /** artist name -> (my place among their fans on Vibes, how many fans). */
    val artistRanks: Map<String, Pair<Int, Int>>,
    val friend: Profile?,
    val friendShared: List<String>,
    val friendSharedArtists: Int,
    val friendSharedSongs: Int,
    val circle: List<CircleStat> = emptyList(),
)

data class WrappedData(
    val edition: Int,
    val year: Int,
    val preview: Boolean,
    val from: Long,
    val to: Long,
    val me: Profile?,
    val minutes: Long,
    val plays: Int,
    val distinctSongs: Int,
    val distinctArtists: Int,
    val activeDays: Int,
    val longestStreak: Int,
    val first: SongStat?,
    val firstAt: Long,
    val topSongs: List<SongStat>,
    val topArtists: List<ArtistStat>,
    /** Listening time per hour of the day (local time), 24 values. */
    val hours: List<Long>,
    /** Most played song per hour (for the clock), null where nothing. */
    val hourSongs: List<SongRef?>,
    val busiestWeekday: DayOfWeek?,
    val months: List<MonthStat>,
    val genres: List<GenreStat>,
    val topPlaylist: PlaylistStat?,
    val global: WrappedGlobal?,
    val album: AlbumStat? = null,
    /** Every artist with their time, most listened first (the constellation). */
    val allArtists: List<Pair<String, Long>> = emptyList(),
) {
    val isEmpty get() = plays == 0
}

/** Builds a Wrapped from the account's listening history (phone + PC, synced) and the server. */
object WrappedBuilder {
    private fun artistsOf(s: SongRef) = s.artist.split(", ").map { it.trim() }.filter { it.isNotBlank() }

    suspend fun build(req: WrappedRequest): WrappedData = withContext(Dispatchers.Default) {
        val zone = ZoneId.systemDefault()
        val from = WrappedSchedule.startOf(req.edition)
        val to = if (req.preview) System.currentTimeMillis() + 1 else WrappedSchedule.dropAt(req.edition)
        val all = VibesGraph.listens.all().filter { it.at in from until to }.sortedBy { it.at }
        fun day(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

        val bySong = all.groupBy { it.song.key }
        val songStats = bySong.map { (_, ls) ->
            val perDay = ls.groupBy { day(it.at) }.maxByOrNull { it.value.size }
            SongStat(ls.last().song, ls.size, ls.sumOf { it.ms }, ls.first().at, perDay?.key, perDay?.value?.size ?: 0)
        }.sortedWith(compareByDescending<SongStat> { it.plays }.thenByDescending { it.ms })

        // every credited artist gets the time (a feat. counts for both)
        val artistMs = HashMap<String, Long>(); val artistPlays = HashMap<String, Int>()
        val artistSongs = HashMap<String, HashMap<String, Long>>()
        val display = HashMap<String, String>()
        all.forEach { l ->
            artistsOf(l.song).forEach { a ->
                val k = a.lowercase()
                display.putIfAbsent(k, a)
                artistMs[k] = (artistMs[k] ?: 0L) + l.ms
                artistPlays[k] = (artistPlays[k] ?: 0) + 1
                artistSongs.getOrPut(k) { HashMap() }.let { m -> m[l.song.key] = (m[l.song.key] ?: 0L) + l.ms }
            }
        }
        val songByKey = bySong.mapValues { it.value.last().song }
        val topArtistsRaw = artistMs.entries.sortedByDescending { it.value }.take(12).map { (k, ms) ->
            val best = artistSongs[k].orEmpty().entries.sortedByDescending { it.value }.take(3).mapNotNull { songByKey[it.key] }
            ArtistStat(display[k] ?: k, ms, artistPlays[k] ?: 0, best.firstOrNull(), songs = best)
        }
        val allArtists = artistMs.entries.sortedByDescending { it.value }.take(60).map { (k, ms) -> (display[k] ?: k) to ms }

        val hours = LongArray(24)
        val hourSong = Array(24) { HashMap<String, Long>() }
        all.forEach { l ->
            val h = Instant.ofEpochMilli(l.at).atZone(zone).hour
            hours[h] += l.ms
            hourSong[h][l.song.key] = (hourSong[h][l.song.key] ?: 0L) + l.ms
        }
        val weekday = all.groupBy { day(it.at).dayOfWeek }.maxByOrNull { e -> e.value.sumOf { it.ms } }?.key

        val months = all.groupBy { YearMonth.from(day(it.at)) }.toSortedMap().map { (m, ls) ->
            MonthStat(m, ls.sumOf { it.ms }, ls.groupBy { it.song.key }.maxByOrNull { e -> e.value.sumOf { it.ms } }?.value?.last()?.song)
        }

        val days = all.map { day(it.at) }.distinct().sorted()
        var streak = 0; var longest = 0; var prev: LocalDate? = null
        days.forEach { d -> streak = if (prev?.plusDays(1) == d) streak + 1 else 1; longest = maxOf(longest, streak); prev = d }

        val playlist = all.filter { it.ctx != null }.groupBy { it.ctxId ?: it.ctx!! }.maxByOrNull { e -> e.value.sumOf { it.ms } }?.value?.let { ls ->
            val bySongHere = ls.groupBy { it.song.key }.values.sortedByDescending { g -> g.sumOf { it.ms } }
            PlaylistStat(ls.first().ctx!!, ls.firstNotNullOfOrNull { it.ctxCover }, ls.sumOf { it.ms }, ls.size,
                covers = bySongHere.mapNotNull { it.last().song.cover }.distinct().take(10), song = bySongHere.firstOrNull()?.last()?.song)
        }

        val firstListen = all.firstOrNull()
        val firstStat = firstListen?.let { f -> songStats.firstOrNull { it.song.key == f.song.key } }

        // network: genres of the most played songs, pictures of the top artists, the server's numbers
        val genres = runCatching { genresOf(songStats.sortedByDescending { it.ms }.take(24)) }.getOrDefault(emptyList())
        val topArtists = coroutineScope {
            topArtistsRaw.mapIndexed { i, a ->
                async { if (i < 6) a.copy(picture = runCatching { VibesGraph.listens.artistImage(a.name) }.getOrNull()) else a }
            }.awaitAll()
        }
        val global = runCatching { global(from, to, topArtists.take(5).map { it.name }) }.getOrNull()
        val album = runCatching { albumOf(all) }.getOrNull()

        WrappedData(
            edition = req.edition, year = WrappedSchedule.yearOf(req.edition), preview = req.preview, from = from, to = to,
            me = VibesGraph.social.me.value,
            minutes = all.sumOf { it.ms } / 60_000, plays = all.size, distinctSongs = bySong.size, distinctArtists = artistMs.size,
            activeDays = days.size, longestStreak = longest,
            first = firstStat, firstAt = firstListen?.at ?: 0L,
            topSongs = songStats.take(30), topArtists = topArtists,
            hours = hours.toList(), hourSongs = hourSong.map { m -> m.maxByOrNull { it.value }?.key?.let { songByKey[it] } },
            busiestWeekday = weekday, months = months, genres = genres, topPlaylist = playlist, global = global,
            album = album, allArtists = allArtists,
        )
    }

    private val brackets = Regex("""\s*[(\[].*?[)\]]""")
    private val dashTail = Regex("""\s+-\s+.*$""")
    private fun norm(t: String) = t.lowercase().replace(brackets, "").replace(dashTail, "").trim()

    /** The album listened to the most (at least three of its songs), with Deezer's full tracklist. */
    private suspend fun albumOf(all: List<Listen>): AlbumStat? {
        val groups = all.filter { !it.song.album.isNullOrBlank() }
            .groupBy { it.song.album!!.trim().lowercase() + "|" + (artistsOf(it.song).firstOrNull() ?: "").lowercase() }
            .filter { (_, ls) -> ls.map { it.song.key }.distinct().size >= 3 }
        val ls = groups.values.maxByOrNull { g -> g.sumOf { it.ms } } ?: return null
        val title = ls.first().song.album!!.trim()
        val artist = artistsOf(ls.first().song).firstOrNull() ?: ls.first().song.artist
        val mine = HashMap<String, Long>()
        ls.forEach { mine[norm(it.song.title)] = (mine[norm(it.song.title)] ?: 0L) + it.ms }
        val best = ls.groupBy { it.song.key }.maxByOrNull { e -> e.value.sumOf { it.ms } }?.value?.last()?.song
        val dz = VibesGraph.deezer
        val brief = runCatching {
            dz.searchAlbums("artist:\"$artist\" album:\"$title\"", 5).let { r -> r.firstOrNull { it.title.equals(title, true) } ?: r.firstOrNull() }
                ?: dz.searchAlbums("$title $artist", 5).firstOrNull { it.title.equals(title, true) }
        }.getOrNull()
        val info = brief?.let { runCatching { dz.album(it.id) }.getOrNull() }
        val tracks = info?.tracks?.map { it.title to (mine[norm(it.title)] ?: 0L) }?.takeIf { t -> t.count { it.second > 0 } >= 2 }
            ?: mine.entries.sortedByDescending { it.value }.map { e -> (ls.firstOrNull { norm(it.song.title) == e.key }?.song?.title ?: e.key) to e.value }
        return AlbumStat(info?.title ?: title, info?.artist?.ifBlank { null } ?: artist, info?.cover ?: brief?.cover ?: best?.cover,
            ls.sumOf { it.ms }, best, tracks.take(16))
    }

    private suspend fun genresOf(songs: List<SongStat>): List<GenreStat> = coroutineScope {
        val gate = Semaphore(4)
        val pairs = songs.map { s -> async { gate.withPermit { runCatching { VibesGraph.listens.genreOf(s.song) }.getOrNull()?.let { it to s } } } }.awaitAll()
        pairs.filterNotNull().groupBy { it.first }.map { (g, list) ->
            GenreStat(g, list.sumOf { it.second.ms }, list.maxByOrNull { it.second.ms }?.second?.song)
        }.sortedByDescending { it.ms }.take(5)
    }

    private suspend fun global(from: Long, to: Long, artists: List<String>): WrappedGlobal? {
        val res = VibesGraph.supa.rpc("vibes_wrapped_global", buildJsonObject {
            put("p_from", from); put("p_to", to)
            putJsonArray("p_artists") { artists.forEach { add(JsonPrimitive(it)) } }
        }) as? JsonObject ?: return null
        fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
        val ranks = (res["artists"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val rank = o.i("my_rank") ?: return@mapNotNull null
            name to (rank to (o.i("fans") ?: 0))
        }.toMap()
        val f = res["friend"] as? JsonObject
        val friend = f?.get("id")?.jsonPrimitive?.contentOrNull?.let { id -> runCatching { VibesGraph.social.profile(id) }.getOrNull() }
        // the server lowercases names: show them as they are written in my own history
        val myNames = artists.associateBy { it.lowercase() }
        val shared = (f?.get("names") as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }
            .map { n -> myNames[n] ?: n.split(' ').joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } } }
        val circle = coroutineScope {
            (res["circle"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.take(6).map { o ->
                async {
                    val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@async null
                    val p = runCatching { VibesGraph.social.profile(id) }.getOrNull() ?: return@async null
                    val names = (o["names"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }
                        .map { n -> myNames[n] ?: n.split(' ').joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } } }
                    CircleStat(p, (o.i("pct") ?: 0).coerceIn(0, 100), names)
                }
            }.awaitAll().filterNotNull()
        }
        return WrappedGlobal(
            listeners = res.i("listeners") ?: 0,
            totalMinutes = (res["total_minutes"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 0L,
            myMinutesRank = res.i("my_minutes_rank"),
            firstListenerRank = res.i("first_listener_rank"),
            users = res.i("users") ?: 0,
            artistRanks = ranks,
            friend = friend,
            friendShared = shared,
            friendSharedArtists = f?.i("shared_artists") ?: 0,
            friendSharedSongs = f?.i("shared_songs") ?: 0,
            circle = circle,
        )
    }
}
