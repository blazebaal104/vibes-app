package dev.brahmkshatriya.echo.vibes
import dev.brahmkshatriya.echo.vibes.music.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
class LiveProbeTest {
    @Test fun probe(): Unit = runBlocking<Unit> {
        val d = DeezerPublic(okhttp3.OkHttpClient())
        val sb = StringBuilder()
        Mood.entries.forEach { m -> val p = d.genrePlaylist(m.fill); val t = p?.let { d.playlistTracks(it.id, 100) }.orEmpty(); sb.append("${m.id}=${p?.title}/${p?.owner}/${t.size}; ") }
        for (names in listOf(listOf("Future"), listOf("Future", "Sabotage", "Kendrick Lamar"))) {
            val a = names.map { d.searchArtists(it, 1).first() }.map { RadioArtist(it.id, it.name) }
            for (v in listOf(0, 2, 4)) { val t0 = System.currentTimeMillis(); val r = ArtistRadios.build(d, ArtistRadio(a, v))
                sb.append("${names.size}art v$v: ${r.size} songs, " + r.groupingBy { it.artist }.eachCount().entries.sortedByDescending { it.value }.take(7) + " ${System.currentTimeMillis() - t0}ms; ") }
        }
        java.io.File("../out/probe.txt").writeText(sb.toString())
    }
}
