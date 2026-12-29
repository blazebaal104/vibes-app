package dev.brahmkshatriya.echo.vibes

import dev.brahmkshatriya.echo.playback.QueueOrder
import dev.brahmkshatriya.echo.vibes.music.ArtistRadios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueAndRadioTest {
    /** Bug report: playlist B queued after a song of A, shuffle pressed on B's first song -> back to A. */
    @Test fun `queued playlist stays next when shuffle is pressed`() {
        val a = (1..79).map { "a$it" }; val b = (1..22).map { "b$it" }
        val queued = b.drop(1).toSet() // b1 is playing
        val off = QueueOrder.queuedFirst(a + b, "b1", queued) { it }
        assertEquals(b, off.take(22)); assertEquals(a, off.drop(22))
        val on = QueueOrder.queuedFirst((a + b).shuffled(Random(3)), "b1", queued) { it }
        assertEquals("b1", on.first()); assertEquals(b.toSet(), on.take(22).toSet()); assertEquals(101, on.size)
    }

    @Test fun `nothing queued changes nothing, and a shared song moves up once`() {
        val l = listOf("a", "b", "c")
        assertEquals(l, QueueOrder.queuedFirst(l, "b", emptySet()) { it })
        assertEquals(listOf("x", "s", "a", "s"), QueueOrder.queuedFirst(listOf("x", "s", "a", "s"), "x", setOf("s")) { it })
    }

    private data class T(val artist: Long, val n: Int)
    private fun list(artist: Long, n: Int) = (1..n).map { T(artist, it) }
    private fun mix(own: List<List<T>>, sim: List<List<T>>, share: Float) =
        ArtistRadios.mix(own, sim, share, 100, Random(7)) { it.artist to it.n.toString() }

    @Test fun `variety decides how many songs are from similar artists`() {
        val own = (1L..4L).map { list(it, 60) }; val sim = (10L..29L).map { list(it, 12) }
        var before = -1
        ArtistRadios.SHARE.forEach { share ->
            val out = mix(own, sim, share)
            val n = out.count { it.artist >= 10 }
            assertEquals(100, out.size); assertEquals(100, out.toSet().size)
            assertTrue("share $share: $n", n > before && kotlin.math.abs(n - share * 100) <= 4); before = n
            assertTrue("same artist twice in a row", out.zipWithNext().none { (x, y) -> x.artist == y.artist })
            val each = (1L..4L).map { id -> out.count { it.artist == id } }
            assertTrue("$each", each.max() - each.min() <= 3)
        }
    }

    @Test fun `one artist, or artists without songs, still ends`() {
        assertEquals(30, mix(listOf(list(1, 30)), emptyList(), 0f).size)
        assertTrue(mix(listOf(emptyList()), emptyList(), 0.4f).isEmpty())
        assertEquals(12, mix(listOf(emptyList()), listOf(list(9, 12)), 0.4f).size)
    }
}
