package dev.brahmkshatriya.echo.vibes.music

import android.content.Context
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.backend.Supa
import dev.brahmkshatriya.echo.vibes.backend.str
import dev.brahmkshatriya.echo.vibes.backend.int
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlin.random.Random

/** A radio made from artists picked by the user. [variety] 0 = only them … 4 = mostly similar artists. */
@Serializable
data class ArtistRadio(val artists: List<RadioArtist>, val variety: Int = 2) {
    val title get() = artists.take(3).joinToString(", ") { it.name } + if (artists.size > 3) " e altri ${artists.size - 3}" else ""
}

@Serializable
data class RadioArtist(val id: Long, val name: String, val picture: String? = null)

class ArtistRadios(context: Context, private val deezer: DeezerPublic) {
    private val sp = context.getSharedPreferences("vibes_radios", Context.MODE_PRIVATE)

    fun recent(): List<ArtistRadio> =
        sp.getString("recent", null)?.let { runCatching { Supa.json.decodeFromString<List<ArtistRadio>>(it) }.getOrNull() }.orEmpty()

    private fun sameArtists(a: ArtistRadio, b: ArtistRadio) = a.artists.map { it.id }.toSet() == b.artists.map { it.id }.toSet()
    private fun write(l: List<ArtistRadio>) = sp.edit().putString("recent", Supa.json.encodeToString(l)).apply()
    fun remember(r: ArtistRadio) = write((listOf(r) + recent().filter { !sameArtists(it, r) }).take(10))
    fun forget(r: ArtistRadio) = write(recent().filter { !sameArtists(it, r) })

    suspend fun build(r: ArtistRadio, size: Int = 100): List<SongRef> = build(deezer, r, size)

    companion object {
        /** The songs of the radio, already mixed. Different every time. */
        suspend fun build(deezer: DeezerPublic, r: ArtistRadio, size: Int = 100): List<SongRef> = withContext(Dispatchers.IO) {
            coroutineScope {
                val gate = Semaphore(4) // Deezer answers at most 50 requests every 5 s
                suspend fun top(id: Long, n: Int) = gate.withPermit { runCatching { deezer.artistTop(id, n) }.getOrDefault(emptyList()) }
                val own = r.artists.map { a -> async { top(a.id, 100) } }.awaitAll()
                val chosen = r.artists.map { it.id }.toSet()
                val similar = if (r.variety == 0) emptyList() else {
                    val per = (6 + r.variety * 4) / r.artists.size.coerceIn(1, 3)
                    val ids = r.artists.map { a -> async { gate.withPermit { runCatching { deezer.related(a.id) }.getOrDefault(emptyList()) } } }.awaitAll()
                        .flatMap { l -> l.map { it.first }.filter { it !in chosen }.shuffled().take(per.coerceAtLeast(3)) }.distinct().take(24)
                    ids.map { id -> async { top(id, 12) } }.awaitAll()
                }
                mix(own, similar, SHARE[r.variety.coerceIn(0, 4)], size) { it.artistId to it.title.substringBefore(" (").trim().lowercase() }
                    .map { it.toSongRef() }
            }
        }

        /** How many songs out of 1 come from similar artists, per variety step. */
        val SHARE = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f)

        /**
         * Mixes the artists' songs: every chosen artist gets the same space, [share] of the songs come
         * from [similar], and the same artist never plays twice in a row when there is a choice.
         * [id] = artist and title without "(Remix)" etc.: the same song on two releases counts once.
         */
        fun <T> mix(own: List<List<T>>, similar: List<List<T>>, share: Float, size: Int, rnd: Random = Random.Default, id: (T) -> Pair<Long, String>): List<T> {
            val a = own.map { it.distinctBy(id).shuffled(rnd).toMutableList() }.filter { it.isNotEmpty() }
            val b = similar.map { it.distinctBy(id).shuffled(rnd).toMutableList() }.filter { it.isNotEmpty() }
            val out = ArrayList<T>(size)
            val seen = HashSet<Pair<Long, String>>()
            val played = HashMap<Any, Int>()
            var fromSimilar = 0
            while (out.size < size) {
                val last = out.lastOrNull()?.let { id(it).first }
                val wantSimilar = b.any { it.isNotEmpty() } && (fromSimilar + 1) <= (out.size + 1) * share + rnd.nextFloat() * 0.5f
                fun pick(pool: List<MutableList<T>>): T? {
                    // the list heard least so far; not the artist that just played, if another one is left
                    val open = pool.filter { it.isNotEmpty() }
                    val from = open.filter { id(it.first()).first != last }.ifEmpty { open }
                        .shuffled(rnd).minByOrNull { played[System.identityHashCode(it)] ?: 0 } ?: return null
                    played[System.identityHashCode(from)] = (played[System.identityHashCode(from)] ?: 0) + 1
                    return from.removeAt(0)
                }
                val sim = if (wantSimilar) pick(b) else null
                val t = sim ?: pick(a) ?: (if (share > 0f) pick(b) else null) ?: break
                if (!seen.add(id(t))) continue
                if (sim != null) fromSimilar++
                out += t
            }
            return out
        }
    }
}

/** The moods a song can have. [fill] = Deezer playlist used while the community has tagged few songs. */
enum class Mood(val id: String, val label: String, val emoji: String, val colors: Pair<Long, Long>, val fill: String) {
    ALLEGRO("allegro", "Allegro", "😄", 0xFFF59B23 to 0xFFFF5F6D, "happy hits"),
    TRISTE("triste", "Triste", "😢", 0xFF1E3264 to 0xFF477D95, "sad songs"),
    RILASSATO("rilassato", "Rilassato", "😌", 0xFF27856A to 0xFF148A08, "chill hits"),
    ENERGICO("energico", "Energico", "⚡", 0xFFE91429 to 0xFFF59B23, "energy workout"),
    ROMANTICO("romantico", "Romantico", "❤️", 0xFFDC148C to 0xFFE8115B, "love songs"),
    MALINCONICO("malinconico", "Malinconico", "🌧️", 0xFF503750 to 0xFF1E3264, "melancholy"),
    ARRABBIATO("arrabbiato", "Arrabbiato", "😤", 0xFF7A1C1C to 0xFF1C1C1C, "angry rock metal"),
    CONCENTRATO("concentrato", "Concentrato", "🧠", 0xFF0B4062 to 0xFF0D73EC, "focus instrumental"),
    FESTA("festa", "Festa", "🎉", 0xFF7B2FF7 to 0xFFFF2E97, "party hits"),
    NOTTURNO("notturno", "Notturno", "🌙", 0xFF1A1446 to 0xFF3A0CA3, "late night"),
    ;
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } }
}

/**
 * "Che mood ti dà?": everyone tags songs, and the mood radio plays what the community (and you)
 * tagged. The server never tells who tagged a song: other people's tags come only as totals.
 */
class SongMoods(private val supa: Supa, private val deezer: DeezerPublic) {
    data class Count(val songs: Int, val mine: Int)
    data class Radio(val songs: List<SongRef>, val tagged: Int)

    /** The Deezer song a tag is saved on (songs from other sources are matched); null = not on Deezer. */
    private suspend fun deezerSong(s: SongRef): SongRef? {
        if (s.ext == MusicEngine.DEEZER && s.id.isNotEmpty() && s.id.all(Char::isDigit)) return s
        if (VibesUploads.isUpload(s.id)) return null // a published song may be visible to followers only
        val id = deezer.matchStrict(s.title, s.artist) ?: return null
        return s.copy(ext = MusicEngine.DEEZER, id = id.toString())
    }

    suspend fun mine(s: SongRef): Set<Mood> {
        val me = supa.userId ?: return emptySet()
        val d = deezerSong(s) ?: return emptySet()
        return supa.select("vibes_song_moods", "user_id=eq.$me&song_key=eq.${d.key}&select=mood")
            .mapNotNull { Mood.of((it as? JsonObject)?.str("mood")) }.toSet()
    }

    suspend fun set(s: SongRef, mood: Mood, on: Boolean) {
        val me = supa.userId ?: error("Accedi per scegliere il mood")
        val d = deezerSong(s) ?: error("Questo brano non è su Deezer: non posso salvarne il mood")
        if (on) supa.insertIgnore("vibes_song_moods", buildJsonObject {
            put("user_id", me); put("song_key", d.key); put("mood", mood.id)
            put("song", buildJsonObject {
                put("ext", d.ext); put("id", d.id); put("title", d.title.take(200)); put("artist", d.artist.take(200))
                d.cover?.takeIf { it.startsWith("https://") }?.let { put("cover", it.take(300)) }
                d.album?.let { put("album", it.take(200)) }; d.duration?.let { put("duration", it) }
            })
        }) else supa.delete("vibes_song_moods", "user_id=eq.$me&song_key=eq.${d.key}&mood=eq.${mood.id}")
    }

    suspend fun counts(): Map<Mood, Count> = (supa.rpc("vibes_mood_counts")?.jsonArray ?: emptyList()).mapNotNull {
        val o = it as? JsonObject ?: return@mapNotNull null
        (Mood.of(o.str("mood")) ?: return@mapNotNull null) to Count(o.int("songs") ?: 0, o.int("mine") ?: 0)
    }.toMap()

    /**
     * The radio of a mood: the community's songs and yours ([onlyMine] = just yours). While the tagged
     * songs are few, songs of a Deezer playlist with the same mood follow them, so it never stops
     * after two songs. [Radio.tagged] = how many were really chosen by people.
     */
    suspend fun radio(mood: Mood, onlyMine: Boolean): Radio {
        val rows = (if (onlyMine) supa.select("vibes_song_moods", "user_id=eq.${supa.userId}&mood=eq.${mood.id}&select=song&limit=500").shuffled()
            else supa.rpc("vibes_mood_radio", buildJsonObject { put("p_mood", mood.id); put("p_lim", 100) })?.jsonArray.orEmpty())
            .mapNotNull { it as? JsonObject }
        val tagged = rows.mapNotNull { r -> runCatching { Supa.json.decodeFromJsonElement<SongRef>(r["song"]!!) }.getOrNull() }
            .filter { it.ext == MusicEngine.DEEZER && it.id.all(Char::isDigit) }
        if (onlyMine || tagged.size >= ENOUGH) return Radio(tagged, tagged.size)
        val fill = runCatching { deezer.genrePlaylist(mood.fill)?.let { deezer.playlistTracks(it.id, 100) } }.getOrNull().orEmpty()
            .map { it.toSongRef() }.shuffled().take(ENOUGH * 2 - tagged.size)
        return Radio((tagged + fill).distinctBy { it.key }, tagged.size)
    }

    private companion object { const val ENOUGH = 25 }
}
