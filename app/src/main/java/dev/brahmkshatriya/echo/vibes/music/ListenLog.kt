package dev.brahmkshatriya.echo.vibes.music

import android.content.Context
import dev.brahmkshatriya.echo.vibes.backend.RankedArtist
import dev.brahmkshatriya.echo.vibes.backend.RankedName
import dev.brahmkshatriya.echo.vibes.backend.RankedSong
import dev.brahmkshatriya.echo.vibes.backend.Records
import dev.brahmkshatriya.echo.vibes.backend.RediscoveredArtist
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.backend.Supa
import dev.brahmkshatriya.echo.vibes.backend.WeekSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One listening session of one song: when it started and how long it was really heard. */
@Serializable
data class Listen(
    val song: SongRef,
    val at: Long,
    val ms: Long,
    /** Playlist/album the song was played from, if any. */
    val ctx: String? = null,
    val ctxId: String? = null,
    val ctxCover: String? = null,
)

@Serializable
private data class LogFile(
    val listens: List<Listen> = emptyList(),
    /** Deezer album id -> genre name (cached lookups). */
    val genres: Map<String, String> = emptyMap(),
    /** artist name -> picture url (cached lookups). */
    val artistImages: Map<String, String> = emptyMap(),
)

/**
 * Vibes' listening history. Every song is logged with the real time it played (not just "started"),
 * so minutes, top songs, top artists and records are honest. Weekly stats are computed from this.
 */
class ListenLog(context: Context, private val deezer: DeezerPublic) {
    private companion object {
        const val REDISCOVER_MIN_MS = 10 * 60_000L
        /** Most songs of one week/month looked up for "Il tuo genere" (each is looked up once, then cached). */
        const val GENRE_SONGS_MAX = 150
        const val REDISCOVER_GAP_MS = 45 * 86_400_000L
    }
    private val file = File(context.filesDir, "vibes_listens.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Supa.json
    private val mutex = Mutex()

    /**
     * Changed from the player (add), the account sync (merge) and the stats lookups (picture and
     * genre caches) on different threads: every change goes through [edit], so one can't
     * overwrite another (a listen added while a sync merge or a genre lookup was saving was lost).
     */
    @Volatile
    private var data: LogFile = runCatching { json.decodeFromString(LogFile.serializer(), file.readText()) }.getOrDefault(LogFile())
    private val lock = Any()

    private fun edit(block: (LogFile) -> LogFile): LogFile {
        var changed = false
        val next = synchronized(lock) { val old = data; block(old).also { data = it; changed = it !== old } }
        if (changed) save()
        return next
    }
    private val _listens = MutableStateFlow(data.listens)
    val listens = _listens.asStateFlow()

    /**
     * A song counts as "listened" (plays, top songs, minutes) only after a THIRD of it has really
     * played. [length] is the song's real length from the player; if unknown, the song's own
     * duration, else 1 minute (a third of a typical 3-minute song). Returns whether it counted.
     */
    fun add(l: Listen, length: Long = 0L): Boolean {
        val dur = length.takeIf { it > 0 } ?: l.song.duration?.takeIf { it > 0 } ?: 180_000L
        if (l.ms < dur / 3) return false
        _listens.value = edit { it.copy(listens = (it.listens + l).takeLast(25_000)) }.listens
        // who made it, by ID (ready for the stats, asked once per song)
        if (ArtistIds.cached(l.song) == null) scope.launch { runCatching { ArtistIds.of(l.song) } }
        return true
    }

    /** Called after [clear], so the account's copy (other devices) is wiped too. */
    var onCleared: (() -> Unit)? = null

    fun clear() {
        edit { it.copy(listens = emptyList()) }; _listens.value = emptyList()
        onCleared?.invoke()
    }

    /** Everything heard on this device, oldest first (the account sync uploads it). */
    fun all(): List<Listen> = data.listens

    /**
     * Listens from the account's other devices (phone + PC): added if not already here, so
     * minutes, plays, tops and records are the account's total. Returns how many were new.
     */
    fun merge(remote: List<Listen>): Int {
        if (remote.isEmpty()) return 0
        var added = 0
        val next = edit { cur ->
            val have = cur.listens.mapTo(HashSet()) { it.at to it.song.key }
            val fresh = remote.filter { (it.at to it.song.key) !in have }.distinctBy { it.at to it.song.key }
            added = fresh.size
            if (fresh.isEmpty()) cur else cur.copy(listens = (cur.listens + fresh).sortedBy { it.at }.takeLast(25_000))
        }
        if (added > 0) _listens.value = next.listens
        return added
    }

    private val dirty = java.util.concurrent.atomic.AtomicBoolean(false)

    /** One writer, always the latest data; a burst of changes (genre lookups, a sync) = one write. */
    private fun save() {
        dirty.set(true)
        scope.launch {
            mutex.withLock {
                if (!dirty.getAndSet(false)) return@withLock
                runCatching {
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    tmp.writeText(json.encodeToString(LogFile.serializer(), data))
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                }
            }
        }
    }

    // ---------------------------------------------------------------- weeks

    private val zone get() = ZoneId.systemDefault()
    fun weekStart(at: Long): LocalDate =
        Instant.ofEpochMilli(at).atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    val thisWeek: LocalDate get() = weekStart(System.currentTimeMillis())

    /** All weeks with listening, newest first. */
    fun weeks(): List<LocalDate> = data.listens.map { weekStart(it.at) }.distinct().sortedDescending()
        .let { if (thisWeek in it) it else listOf(thisWeek) + it }

    private fun artistsOf(s: SongRef) = s.artist.split(", ").map { it.trim() }.filter { it.isNotBlank() }

    /** Summary of one week. Genres and artist pictures come from Deezer (cached). */
    suspend fun summary(week: LocalDate): WeekSummary = summarize(week, week.plusWeeks(1))

    /**
     * The same week without the genres (no Deezer genre lookups): for the list of past weeks and to
     * show the page at once, the genres are filled in a moment later by [summary].
     */
    suspend fun summaryQuick(week: LocalDate): WeekSummary = summarize(week, week.plusWeeks(1), withGenres = false)

    /** Summary of one calendar month (the mini Wrapped); weekStart is the 1st of the month. */
    suspend fun summary(month: YearMonth): WeekSummary = summarize(month.atDay(1), month.plusMonths(1).atDay(1))

    /** Finished months with listening, newest first: each one has its mini Wrapped. */
    fun finishedMonths(): List<YearMonth> {
        val now = YearMonth.now(zone)
        return data.listens.map { YearMonth.from(Instant.ofEpochMilli(it.at).atZone(zone)) }.distinct()
            .filter { it < now }.sortedDescending()
    }

    /** Everything heard from [start] (included) to [end] (excluded). */
    private suspend fun summarize(start: LocalDate, end: LocalDate, withGenres: Boolean = true): WeekSummary {
        val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = end.atStartOfDay(zone).toInstant().toEpochMilli()
        val list = data.listens.filter { it.at in from until to }
        val before = data.listens.filter { it.at < from }.flatMap { artistsOf(it.song) }.toSet()

        val bySong = list.groupBy { it.song.key }.map { (_, ls) ->
            RankedSong(ls.last().song, ls.size, (ls.sumOf { it.ms } / 60_000).toInt())
        }.sortedWith(compareByDescending<RankedSong> { it.plays }.thenByDescending { it.minutes })

        // Artists by ID, not by name: two artists with the same name are two artists, and the picture
        // is the one of the artist who really made the songs. First a cheap grouping by name picks the
        // candidates, then their songs are resolved to the artist id of each track (cached for good).
        val artistMs = mutableMapOf<String, Long>()
        list.forEach { l -> artistsOf(l.song).firstOrNull()?.let { artistMs[it] = (artistMs[it] ?: 0) + l.ms } }
        val candidates = artistMs.entries.sortedByDescending { it.value }.take(25).map { it.key }.toSet()
        val byId = LinkedHashMap<String, Pair<ArtistRef, Long>>()
        list.filter { artistsOf(it.song).firstOrNull() in candidates }.groupBy { it.song.key }.forEach { (_, ls) ->
            val song = ls.first().song
            val main = ArtistIds.cached(song)?.firstOrNull()
                ?: runCatching { ArtistIds.of(song).firstOrNull() }.getOrNull()
                ?: ArtistRef(name = artistsOf(song).firstOrNull() ?: return@forEach)
            val ms = ls.sumOf { it.ms }
            val cur = byId[main.key]
            byId[main.key] = (cur?.first?.takeIf { it.picture != null } ?: main) to ((cur?.second ?: 0L) + ms)
        }
        val artists = byId.values.sortedByDescending { it.second }.take(10).map { (a, ms) ->
            RankedArtist(a.name, a.picture ?: (if (a.id > 0) artistPicture(a.id) else null) ?: artistImage(a.name), (ms / 60_000).toInt(),
                id = a.id.takeIf { it > 0 }, userId = a.userId)
        }

        val playlists = list.filter { it.ctx != null }.groupBy { it.ctxId ?: it.ctx!! }.map { (_, ls) ->
            RankedName(ls.first().ctx!!, (ls.sumOf { it.ms } / 60_000).toInt(), ls.first().ctxCover, ls.first().ctxId)
        }.sortedByDescending { it.minutes }.take(5)

        // Genres: before, only the 25 most played songs counted, so a genre heard over many different
        // songs (an album, a long playlist) could vanish while one heard twice showed up. Now every
        // song with at least half a minute counts (lookups are cached, so it is slow only the first time).
        val genreMs = mutableMapOf<String, Long>()
        val genreSongs = list.groupBy { it.song.key }.entries
            .map { e -> e.value.first().song to e.value.sumOf { it.ms } }
            .filter { it.second >= 30_000 }
            .sortedByDescending { it.second }.take(if (withGenres) GENRE_SONGS_MAX else 0)
        genreSongs.forEach { (song, ms) -> genreOf(song)?.let { g -> genreMs[g] = (genreMs[g] ?: 0) + ms } }
        // the share is over ALL the minutes with a known genre (it was over the top 5 only, which
        // inflated the small ones)
        val genreTotalMin = (genreMs.values.sum() / 60_000).toInt()
        val genres = genreMs.entries.sortedByDescending { it.value }.take(6).map { RankedName(it.key, (it.value / 60_000).toInt()) }

        // Rediscovered artists: 10+ minutes in this period, and before their first listen here more
        // than 45 days had gone by since the last time you heard them (new artists don't count).
        val firstIn = mutableMapOf<String, Long>()
        list.forEach { l -> artistsOf(l.song).firstOrNull()?.let { a -> if (l.at < (firstIn[a] ?: Long.MAX_VALUE)) firstIn[a] = l.at } }
        val lastBefore = mutableMapOf<String, Long>()
        data.listens.forEach { l ->
            if (l.at < from) artistsOf(l.song).forEach { a -> if (a in artistMs && l.at > (lastBefore[a] ?: 0L)) lastBefore[a] = l.at }
        }
        val rediscovered = artistMs.entries
            .filter { (a, ms) ->
                val last = lastBefore[a]; val first = firstIn[a]
                ms >= REDISCOVER_MIN_MS && last != null && first != null && first - last >= REDISCOVER_GAP_MS
            }
            .sortedByDescending { it.value }.take(5)
            .map { (a, ms) ->
                val last = lastBefore.getValue(a)
                val known = byId.values.firstOrNull { it.first.name.equals(a, true) }?.first
                val pic = known?.picture ?: known?.id?.takeIf { it > 0 }?.let { artistPicture(it) } ?: artistImage(a)
                RediscoveredArtist(
                    RankedArtist(known?.name ?: a, pic, (ms / 60_000).toInt(), id = known?.id?.takeIf { it > 0 }, userId = known?.userId),
                    lastHeard = Instant.ofEpochMilli(last).atZone(zone).toLocalDate().toString(),
                    daysAway = ((firstIn.getValue(a) - last) / 86_400_000L).toInt(),
                )
            }

        val days = list.map { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }.distinct().size
        return WeekSummary(
            weekStart = start.toString(),
            minutes = (list.sumOf { it.ms } / 60_000).toInt(),
            plays = list.size,
            artists = artists,
            songs = bySong.take(10),
            playlists = playlists,
            genres = genres,
            genreMinutes = genreTotalMin,
            newArtists = artistMs.keys.count { it !in before },
            activeDays = days,
            rediscovered = rediscovered,
        )
    }

    /** All-time records: most plays of one song in a week, most minutes in a week, longest daily streak. */
    fun records(): Records {
        var best = Records()
        data.listens.groupBy { weekStart(it.at) }.forEach { (week, ls) ->
            val mins = (ls.sumOf { it.ms } / 60_000).toInt()
            if (mins > best.mostMinutes) best = best.copy(mostMinutes = mins, mostMinutesWeek = week.toString())
            ls.groupBy { it.song.key }.maxByOrNull { it.value.size }?.let { (_, s) ->
                if (s.size > best.mostPlays) best = best.copy(mostPlays = s.size, mostPlaysSong = s.last().song, mostPlaysWeek = week.toString())
            }
        }
        val days = data.listens.map { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }.distinct().sorted()
        var streak = 0; var longest = 0; var prev: LocalDate? = null
        days.forEach { d -> streak = if (prev != null && prev!!.plusDays(1) == d) streak + 1 else 1; longest = maxOf(longest, streak); prev = d }
        return best.copy(longestStreakDays = longest)
    }

    // ---------------------------------------------------------------- Deezer lookups (cached)

    private suspend fun artistPicture(id: Long): String? {
        data.artistImages["id:$id"]?.let { return it.ifBlank { null } }
        val img = runCatching { deezer.artistInfo(id)?.picture }.getOrNull()
        edit { it.copy(artistImages = it.artistImages + ("id:$id" to (img ?: ""))) }
        return img
    }

    /** Picture of an artist by name (cached; also used by Vibes Wrapped). */
    suspend fun artistImage(name: String): String? {
        data.artistImages[name]?.let { return it.ifBlank { null } }
        val img = runCatching {
            deezer.searchArtists(name, 3).firstOrNull { it.name.equals(name, true) }?.picture
                ?: deezer.searchArtists(name, 1).firstOrNull()?.picture
        }.getOrNull()
        edit { it.copy(artistImages = it.artistImages + (name to (img ?: ""))) }
        return img
    }

    /**
     * Sub-genres inside one of the week's genres (e.g. Rap/Hip Hop → trap, drill, jazz rap…).
     * Deezer only knows ~25 broad genres, so the finer style comes from the tags the MusicBrainz
     * community gives to the ARTISTS you listened to in that genre, weighted by your minutes.
     * Empty when the week is not on this device (a friend's stats) or nothing is tagged.
     */
    suspend fun subgenres(weekStart: String, genre: String): List<RankedName> {
        val week = runCatching { LocalDate.parse(weekStart) }.getOrNull() ?: return emptyList()
        val from = week.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = week.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val list = data.listens.filter { it.at in from until to }
        val artistMs = mutableMapOf<String, Long>()
        list.groupBy { it.song.key }.entries.sortedByDescending { e -> e.value.sumOf { it.ms } }.take(40).forEach { (_, ls) ->
            val song = ls.first().song
            if (genreOf(song) != genre) return@forEach
            val artist = (ArtistIds.cached(song)?.firstOrNull()?.name ?: artistsOf(song).firstOrNull()) ?: return@forEach
            artistMs[artist] = (artistMs[artist] ?: 0) + ls.sumOf { it.ms }
        }
        val tagMs = mutableMapOf<String, Long>()
        val g = genre.lowercase()
        for ((artist, ms) in artistMs.entries.sortedByDescending { it.value }.take(8)) {
            val tags = MusicBrainzTags.of(artist)
                .filter { t -> t !in MusicBrainzTags.GENERIC && !g.contains(t) && t.length > 2 }
                .take(3)
            tags.forEachIndexed { i, t -> tagMs[t] = (tagMs[t] ?: 0) + ms / (i + 1) }
        }
        return tagMs.entries.sortedByDescending { it.value }.take(6)
            .map { RankedName(it.key.replaceFirstChar { c -> c.uppercase() }, (it.value / 60_000).toInt()) }
    }

    /** Main genre of a song (cached; also used by Vibes Wrapped). */
    suspend fun genreOf(s: SongRef): String? {
        val trackId = if (s.ext == MusicEngine.DEEZER && s.id.isNotEmpty() && s.id.all(Char::isDigit)) s.id.toLongOrNull() else null
        // "g2:" and not "t:": the old cache remembered every refused Deezer request as "no genre" and
        // songs without a 30 s preview were looked up BY NAME (often a cover or karaoke version, with
        // another genre). Starting a fresh cache lets the stats heal by themselves.
        val cacheKey = "g2:" + (trackId?.toString() ?: (s.title + "|" + s.artist))
        data.genres[cacheKey]?.let { return it.ifBlank { null } }
        // the album id travels with the song (Deezer tracks): one lookup per ALBUM instead of two per
        // song, so a whole album or a long playlist doesn't hit Deezer's 50-requests-per-5-s limit
        val albumId = if (trackId != null && s.data != null)
            runCatching { s.toTrack().album?.id }.getOrNull()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toLongOrNull()
        else null
        albumId?.let { a -> data.genres["ga:$a"]?.let { g -> edit { it.copy(genres = it.genres + (cacheKey to g)) }; return g.ifBlank { null } } }
        val g: String? = runCatching {
            if (albumId != null) return@runCatching deezer.albumGenreOrUnknown(albumId)
            // a Deezer song: its own id, never a search by name
            val id = trackId ?: deezer.matchStrict(s.title, s.artist) ?: return@runCatching ""
            deezer.trackGenreOrUnknown(id)
        }.getOrNull()
        if (g != null && albumId != null) edit { it.copy(genres = it.genres + ("ga:$albumId" to g)) }
        // null = Deezer couldn't be asked now (network / quota): don't remember it, try next time
        if (g != null) edit { it.copy(genres = it.genres + (cacheKey to g)) }
        return g?.ifBlank { null }
    }
}


/** Style tags of an artist from MusicBrainz (free, keyless; max 1 request a second, cached). */
object MusicBrainzTags {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val gate = kotlinx.coroutines.sync.Mutex()
    @Volatile private var last = 0L

    /** Tags that say nothing about the style (places, languages, "seen live"…). */
    val GENERIC = setOf(
        "italian", "italy", "italiano", "american", "usa", "british", "uk", "english", "french", "german", "spanish",
        "canadian", "rapper", "singer", "singer-songwriter", "producer", "male vocalists", "female vocalists",
        "seen live", "favorites", "favourite", "musician", "composer", "band", "group", "duo", "21st century", "20th century",
    )

    suspend fun of(artist: String): List<String> {
        val key = artist.lowercase().trim()
        cache[key]?.let { return it }
        val tags = gate.withLock {
            cache[key]?.let { return@withLock it }
            val wait = 1_100 - (System.currentTimeMillis() - last)
            if (wait > 0) kotlinx.coroutines.delay(wait)
            last = System.currentTimeMillis()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { fetch(artist) }
        }
        cache[key] = tags
        return tags
    }

    private fun fetch(artist: String): List<String> = runCatching {
        val q = java.net.URLEncoder.encode("artist:\"$artist\"", "UTF-8")
        val c = java.net.URL("https://musicbrainz.org/ws/2/artist/?query=$q&limit=1&fmt=json").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 6_000; c.readTimeout = 8_000
        c.setRequestProperty("User-Agent", "Vibes/1.0 (https://github.com/blazebaal104/vibes-app)")
        c.setRequestProperty("Accept", "application/json")
        val body = try { if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
            ?: return@runCatching emptyList<String>()
        val o = kotlinx.serialization.json.Json.parseToJsonElement(body) as kotlinx.serialization.json.JsonObject
        val a = (o["artists"] as? kotlinx.serialization.json.JsonArray)?.firstOrNull() as? kotlinx.serialization.json.JsonObject
            ?: return@runCatching emptyList<String>()
        // only a confident match (the search returns *something* for any name)
        val score = (a["score"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0
        if (score < 90) return@runCatching emptyList<String>()
        (a["tags"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { t ->
            val tt = t as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val name = (tt["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.lowercase() ?: return@mapNotNull null
            val count = (tt["count"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0
            if (count <= 0) null else name to count
        }.sortedByDescending { it.second }.map { it.first }
    }.getOrDefault(emptyList())
}
