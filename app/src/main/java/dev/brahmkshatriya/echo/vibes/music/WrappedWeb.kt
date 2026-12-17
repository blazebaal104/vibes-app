package dev.brahmkshatriya.echo.vibes.music

import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.backend.Supa
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Turns a [WrappedData] into the JSON the Wrapped film (assets/wrapped/index.html) plays: every song
 * gets a fresh 30 s preview (the soundtrack under each scene) and the top ones their music video.
 * The film decides which scenes to show from what is here, so every listener gets a different one.
 *
 * Opening must be fast: previews, video ids and the headliners' video streams are fetched in
 * parallel (most important songs first) inside one ~4 s budget, and everything is cached on disk
 * (previews 4 h — Deezer links expire; video ids 30 days; stream urls until YouTube's own expiry),
 * so a warm opening does no network at all. Fetches that miss the budget keep running in the
 * background and only fill the cache for the next opening; the film never waits on them.
 *
 * Music videos play inside the film, without YouTube's iframe/chrome: the bridge asks
 * [resolveVideoStream] for a direct progressive stream url (InnerTube player API) and hands it to
 * the page's own <video>. There is no other YouTube stream infra in the app (the importer only
 * browses playlists), so this resolver is it; on any failure it returns null and the film falls
 * back to cover + preview.
 *
 * Shared with the desktop build: no Android APIs here.
 */
object WrappedWeb {
    private val zone get() = ZoneId.systemDefault()

    // ------------------------------------------------------------------ cache

    private data class Cached(val value: String, val exp: Long)

    private val previewCache = ConcurrentHashMap<String, Cached>()   // song key -> preview url
    private val videoIdCache = ConcurrentHashMap<String, Cached>()   // song key -> youtube id
    private val streamCache = ConcurrentHashMap<String, Cached>()    // youtube id -> stream url
    @Volatile private var cacheLoaded = false
    @Volatile private var lastPersist = 0L
    private val cacheLock = Any()

    private fun cacheFile(): File? = runCatching { File(VibesGraph.filesDir, "wrapped_cache.json") }.getOrNull()

    private fun loadCache() {
        if (cacheLoaded) return
        synchronized(cacheLock) {
            if (cacheLoaded) return
            cacheLoaded = true
            val f = cacheFile() ?: return
            runCatching {
                if (!f.exists()) return@runCatching
                val root = Supa.json.parseToJsonElement(f.readText()).jsonObject
                val now = System.currentTimeMillis()
                fun fill(name: String, into: ConcurrentHashMap<String, Cached>) {
                    (root[name] as? JsonObject)?.forEach { (k, v) ->
                        val a = v as? JsonArray ?: return@forEach
                        val value = a.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return@forEach
                        val exp = a.getOrNull(1)?.jsonPrimitive?.longOrNull ?: return@forEach
                        if (exp > now && value.isNotBlank()) into[k] = Cached(value, exp)
                    }
                }
                fill("p", previewCache); fill("v", videoIdCache); fill("s", streamCache)
            }
        }
    }

    /** Writes the cache (throttled; the payload's final call forces it). Late background fetches
     *  call this too, so what missed the budget is still there next opening. */
    private fun persistCache(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPersist < 1_500) return
        synchronized(cacheLock) {
            if (!force && System.currentTimeMillis() - lastPersist < 1_500) return
            lastPersist = System.currentTimeMillis()
            val f = cacheFile() ?: return
            runCatching {
                fun section(m: ConcurrentHashMap<String, Cached>) = buildJsonObject {
                    m.entries.filter { it.value.exp > now }.take(400).forEach { (k, c) ->
                        putJsonArray(k) { add(JsonPrimitive(c.value)); add(JsonPrimitive(c.exp)) }
                    }
                }
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(buildJsonObject {
                    put("p", section(previewCache)); put("v", section(videoIdCache)); put("s", section(streamCache))
                }.toString())
                if (!tmp.renameTo(f)) { f.writeText(tmp.readText()); tmp.delete() }
            }
        }
    }

    private fun ConcurrentHashMap<String, Cached>.fresh(key: String): String? =
        this[key]?.takeIf { it.exp > System.currentTimeMillis() }?.value

    /**
     * Absolute base of the phone's loopback video proxy ("http://127.0.0.1:<port>/", trailing
     * slash included), set by WrappedActivity for as long as it lives; null on desktop, where
     * its own server answers the relative ref. Android WebView does not reliably route <video>
     * media requests through shouldInterceptRequest (the grey play icon on build-155), so on
     * the phone the page must get a real http url it can fetch itself.
     */
    @Volatile var videoProxyBase: String? = null

    /** The ref the page loads for [id]: "vonly:" prefix kept, absolute on phone, relative on PC. */
    private fun videoRef(id: String, vonly: Boolean): String =
        (if (vonly) "vonly:" else "") + (videoProxyBase ?: "") + "video?id=" + id

    // ------------------------------------------------------------------ payload

    /** Background fetches live here, not in the caller's scope: cancelling a blocking OkHttp call
     *  does not interrupt it, so awaiting cancelled children would defeat the opening budget. */
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun payload(d: WrappedData): String = withContext(Dispatchers.Default) {
        loadCache()
        // songs in order of importance: the cap keeps Deezer's rate limit happy
        val songs = LinkedHashMap<String, SongRef>()
        fun want(s: SongRef?) { if (s != null && songs.size < 80) songs.putIfAbsent(s.key, s) }
        want(d.first?.song); d.topSongs.take(12).forEach { want(it.song) }
        d.topArtists.take(6).forEach { a -> a.songs.forEach(::want); want(a.topSong) }
        d.genres.forEach { want(it.song) }; d.months.forEach { want(it.topSong) }
        want(d.topPlaylist?.song); want(d.album?.song)
        d.global?.circle?.forEach { c -> want(c.profile.top4.firstOrNull()) }
        d.hourSongs.forEach(::want); d.topSongs.drop(12).forEach { want(it.song) }

        val videoFor = (listOfNotNull(d.topSongs.getOrNull(0)?.song, d.topSongs.getOrNull(1)?.song, d.topSongs.getOrNull(2)?.song) +
            d.topArtists.firstOrNull()?.songs.orEmpty()).distinctBy { it.key }
        // the two videos the film leads with: pre-resolve their streams if the ids are already known
        val headliners = listOfNotNull(d.topSongs.firstOrNull()?.song, d.topArtists.firstOrNull()?.songs?.firstOrNull())
            .distinctBy { it.key }

        val budgetMs = 4_000L
        val deadline = System.currentTimeMillis() + budgetMs
        val jobs = mutableListOf<kotlinx.coroutines.Job>()

        val gate = Semaphore(10)
        songs.values.forEach { s ->
            if (previewCache.fresh(s.key) != null) return@forEach
            jobs += bg.launch {
                gate.withPermit {
                    val url = withTimeoutOrNull(8_000) { runCatching { VibesGraph.deezer.freshPreview(null, s) }.getOrNull() }
                    if (!url.isNullOrBlank()) {
                        previewCache[s.key] = Cached(url, System.currentTimeMillis() + 4 * 3_600_000L)
                        persistCache()
                    }
                }
            }
        }
        videoFor.forEach { s ->
            if (videoIdCache.fresh(s.key) != null) return@forEach
            jobs += bg.launch {
                val id = withTimeoutOrNull(8_000) { runCatching { youtubeId(s) }.getOrNull() }
                if (!id.isNullOrBlank()) {
                    videoIdCache[s.key] = Cached(id, System.currentTimeMillis() + 30 * 86_400_000L)
                    persistCache()
                }
            }
        }
        headliners.forEach { s ->
            val id = videoIdCache.fresh(s.key) ?: return@forEach
            if (streamCache.fresh(id) == null) jobs += bg.launch { runCatching { resolveVideoStream(id) } }
        }

        // one budget for everything above; whatever is still running only fills the cache
        if (jobs.isNotEmpty()) withTimeoutOrNull(budgetMs) { jobs.joinAll() }

        // video ids that arrived during the budget: use whatever time is left for their streams
        val remaining = deadline - System.currentTimeMillis()
        val streamJobs = headliners.mapNotNull { videoIdCache.fresh(it.key) }.distinct()
            .filter { streamCache.fresh(it) == null }
            .map { id -> bg.launch { runCatching { resolveVideoStream(id) } } }
        if (streamJobs.isNotEmpty() && remaining > 300) withTimeoutOrNull(remaining) { streamJobs.joinAll() }

        persistCache(force = true)
        val previews = songs.keys.mapNotNull { k -> previewCache.fresh(k)?.let { k to it } }.toMap()
        val videos = videoFor.mapNotNull { s -> videoIdCache.fresh(s.key)?.let { s.key to it } }.toMap()
        // same ref resolveVideoStream hands out; on the phone the payload is built before
        // WrappedActivity (and its loopback proxy) exists, so these may still be relative
        // here — the activity absolutizes them against the proxy base before serving data.json
        val streams = videos.values.distinct().mapNotNull { id -> streamCache.fresh(id)?.takeIf { '|' in it }?.let { id to videoRef(id, it.startsWith("vonly:")) } }.toMap()
        json(d, previews, videos, streams).toString()
    }

    private fun song(s: SongRef?, previews: Map<String, String>, videos: Map<String, String>): JsonElement = if (s == null) JsonNull else buildJsonObject {
        put("t", s.title); put("a", s.artist); put("c", s.cover?.takeIf { it.startsWith("http") })
        put("p", previews[s.key]); put("v", videos[s.key])
    }

    private fun json(d: WrappedData, previews: Map<String, String>, videos: Map<String, String>, streams: Map<String, String>): JsonObject {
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
            // pre-resolved direct stream urls by youtube id (top song / headliner), when cheap;
            // anything missing is resolved on demand through the bridge's act('video', id)
            if (streams.isNotEmpty()) putJsonObject("videoStreams") { streams.forEach { (id, url) -> put(id, url) } }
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

    // ------------------------------------------------------------------ youtube id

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

    // ------------------------------------------------------------------ youtube stream

    private val idShape = Regex("""[\w-]{11}""")
    private val inFlight = ConcurrentHashMap<String, Deferred<String?>>()
    private val failedUntil = ConcurrentHashMap<String, Long>()   // short negative cache, memory only

    private val ytHttp: OkHttpClient by lazy {
        VibesGraph.supa.http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    /**
     * A direct playable stream url for [id] (progressive mp4 ≤720p with audio, no YouTube chrome),
     * or null when YouTube won't give one (login/bot wall, age gate, no muxed format…). Cached
     * until the url's own expiry; concurrent asks for the same video share one resolution.
     */
    /**
     * What the page gets is never the googlevideo url itself: those urls only answer bounded
     * Range requests inside roughly the first minute, while Chromium's <video> opens with an
     * open-ended Range and gets a 403 (the reason videos never played). The page gets a local
     * proxy reference instead — an absolute loopback url on the phone (see [videoProxyBase]),
     * a relative one on desktop — answered through [videoChunk], which fetches bounded
     * chunks upstream.
     */
    suspend fun resolveVideoStream(id: String): String? {
        val raw = resolveRaw(id) ?: return null
        return videoRef(id, raw.startsWith("vonly:"))
    }

    private suspend fun resolveRaw(id: String): String? {
        if (!idShape.matches(id)) return null
        loadCache()
        streamCache.fresh(id)?.takeIf { '|' in it }?.let { return it }
        if ((failedUntil[id] ?: 0) > System.currentTimeMillis()) return null
        val job = inFlight.computeIfAbsent(id) { bg.async { doResolve(id) } }
        return try {
            job.await()
        } finally {
            inFlight.remove(id, job)
        }
    }

    class VideoChunk(val bytes: ByteArray, val start: Long, val end: Long, val cap: Long)

    /** One bounded chunk of the (possibly truncated) video file, for the local range proxy.
     *  Blocking: call off the main thread. Null = cannot serve (caller answers 404/416). */
    fun videoChunk(id: String, startIn: Long): VideoChunk? {
        if (!idShape.matches(id)) return null
        repeat(2) { attempt ->
            val raw = runCatching { kotlinx.coroutines.runBlocking { resolveRaw(id) } }.getOrNull() ?: return null
            val url = raw.removePrefix("vonly:").substringBefore('|')
            val cap = raw.substringAfter('|', "").toLongOrNull()?.takeIf { it > 0 } ?: return null
            val start = startIn.coerceAtLeast(0)
            if (start >= cap) return null
            val end = minOf(start + 1_048_575L, cap - 1)
            val req = Request.Builder().url(url)
                .header("Range", "bytes=$start-$end")
                .header("User-Agent", "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)")
                .build()
            val resp = runCatching { ytHttp.newCall(req).execute() }.getOrNull()
            if (resp != null && resp.isSuccessful) {
                val bytes = resp.use { it.body.bytes() }
                if (bytes.isNotEmpty()) return VideoChunk(bytes, start, start + bytes.size - 1, cap)
            } else resp?.close()
            // upstream refused (IP-bound url aged out): evict and re-resolve once, never pass 403 on
            streamCache.remove(id); failedUntil.remove(id)
            if (attempt == 1) return null
        }
        return null
    }

    private suspend fun doResolve(id: String): String? {
        val url = withTimeoutOrNull(14_000) {
            var found: String? = null
            for (client in ytClients) {
                found = runCatching { playerStream(client, id) }.getOrNull()
                if (found != null) break
            }
            found
        }
        if (url == null) failedUntil[id] = System.currentTimeMillis() + 20_000   // short: the page retries, a transient bot-wall must not stick
        return url
    }

    private class YtClient(
        val name: String, val version: String, val headerId: String, val userAgent: String,
        val extra: Map<String, JsonElement> = emptyMap(), val thirdParty: Boolean = false,
    )

    // Clients that historically return direct (unciphered) progressive formats without a login.
    // YouTube tightens these over time, hence several, tried in order; all failing = no video.
    private val ytClients = listOf(
        YtClient(
            "ANDROID_VR", "1.65.10", "28",
            "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; Quest 3) gzip",
            mapOf(
                "deviceMake" to JsonPrimitive("Oculus"), "deviceModel" to JsonPrimitive("Quest 3"),
                "osName" to JsonPrimitive("Android"), "osVersion" to JsonPrimitive("12L"),
                "androidSdkVersion" to JsonPrimitive(32),
            ),
        ),
        YtClient(
            "IOS", "20.10.4", "5",
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            mapOf(
                "deviceMake" to JsonPrimitive("Apple"), "deviceModel" to JsonPrimitive("iPhone16,2"),
                "osName" to JsonPrimitive("iOS"), "osVersion" to JsonPrimitive("18.3.2.22D82"),
            ),
        ),
        YtClient(
            "ANDROID", "20.10.38", "3",
            "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
            mapOf(
                "osName" to JsonPrimitive("Android"), "osVersion" to JsonPrimitive("14"),
                "androidSdkVersion" to JsonPrimitive(34),
            ),
        ),
    )

    /** One InnerTube player call; the best muxed stream in it, cached with its expiry. */
    private fun playerStream(client: YtClient, id: String): String? {
        val offsetMin = zone.rules.getOffset(Instant.now()).totalSeconds / 60
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", client.name); put("clientVersion", client.version)
                    client.extra.forEach { (k, v) -> put(k, v) }
                    put("hl", "it"); put("gl", "IT"); put("utcOffsetMinutes", offsetMin)
                }
                if (client.thirdParty) putJsonObject("thirdParty") { put("embedUrl", "https://www.youtube.com/") }
            }
            put("videoId", id)
            putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") { put("html5Preference", "HTML5_PREF_WANTS") }
            }
            put("contentCheckOk", true); put("racyCheckOk", true)
        }.toString()
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", client.userAgent)
            .header("X-YouTube-Client-Name", client.headerId)
            .header("X-YouTube-Client-Version", client.version)
            .header("Origin", "https://www.youtube.com")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val root = ytHttp.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            runCatching { Supa.json.parseToJsonElement(r.body.string()).jsonObject }.getOrNull() ?: return null
        }
        val status = (root["playabilityStatus"] as? JsonObject)?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != "OK") return null   // LOGIN_REQUIRED / UNPLAYABLE / …: try the next client
        val streaming = root["streamingData"] as? JsonObject ?: return null
        val formats = (streaming["formats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        // iOS answers OK but adaptive-only (separate audio/video, plain urls): a video-only
        // stream still plays in the film's <video>, with the song preview as its audio.
        val adaptive = (streaming["adaptiveFormats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

        data class Cand(val url: String, val height: Int, val bitrate: Int, val mp4: Boolean, val clen: Long = 0, val avgBitrate: Int = 0)
        val cands = formats.mapNotNull { f ->
            // a plain url means unciphered; signatureCipher-only formats are unusable here
            val url = f["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val mime = f["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!mime.startsWith("video/")) return@mapNotNull null
            val height = f["height"]?.jsonPrimitive?.intOrNull
                ?: f["qualityLabel"]?.jsonPrimitive?.contentOrNull?.filter(Char::isDigit)?.toIntOrNull()
                ?: 0
            Cand(url, height, f["bitrate"]?.jsonPrimitive?.intOrNull ?: 0, mime.startsWith("video/mp4"), f["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0, f["averageBitrate"]?.jsonPrimitive?.intOrNull ?: 0)
        }
        val muxed = cands.filter { it.mp4 && it.height in 1..720 }.maxWithOrNull(compareBy({ it.height }, { it.bitrate }))
            ?: cands.filter { it.height in 1..720 }.maxWithOrNull(compareBy({ it.height }, { it.bitrate }))
            ?: cands.filter { it.mp4 }.minByOrNull { it.height }
        val pick: Cand
        val prefix: String
        if (muxed != null) { pick = muxed; prefix = "" } else {
            // avc1 mp4 only: the one codec every Android WebView decodes; ≤720p, prefer 480–720
            val vOnly = adaptive.mapNotNull { f ->
                val url = f["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
                val mime = f["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (!mime.startsWith("video/mp4") || !mime.contains("avc1")) return@mapNotNull null
                val height = f["height"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                Cand(url, height, f["bitrate"]?.jsonPrimitive?.intOrNull ?: 0, true, f["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0, f["averageBitrate"]?.jsonPrimitive?.intOrNull ?: 0)
            }.filter { it.height in 240..720 }
            pick = vOnly.filter { it.height >= 480 }.minWithOrNull(compareBy({ it.height }, { it.bitrate }))
                ?: vOnly.maxWithOrNull(compareBy({ it.height }, { it.bitrate }))
                ?: return null
            prefix = "vonly:"
        }

        val expiresIn = streaming["expiresInSeconds"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 10_800
        val ttlMs = ((expiresIn - 120).coerceIn(60, 5 * 3_600)).times(1000)
        // PO-token-less urls only serve bounded ranges inside ~the first minute. Probe deep
        // into the file: served = uncapped, refused = declare a truncated length (~45 s worth)
        // so the player buffers that, plays it and loops at EOF instead of dying on a 403.
        val clen = pick.clen
        var cap = if (clen > 0) clen else 2_621_440L
        if (clen > 1_048_576L) {
            val probeAt = minOf(clen - 65_536L, 8_388_608L)
            val probe = Request.Builder().url(pick.url)
                .header("Range", "bytes=$probeAt-${probeAt + 65_535L}")
                .header("User-Agent", client.userAgent).build()
            val served = runCatching { ytHttp.newCall(probe).execute().use { it.isSuccessful } }.getOrDefault(false)
            if (!served) cap = minOf(clen, if (pick.avgBitrate > 0) pick.avgBitrate * 45L / 8 else 2_621_440L)
        }
        val stored = prefix + pick.url + "|" + cap
        streamCache[id] = Cached(stored, System.currentTimeMillis() + ttlMs)
        persistCache()
        return stored
    }
}
