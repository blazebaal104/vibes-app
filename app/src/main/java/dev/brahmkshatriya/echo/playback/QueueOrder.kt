package dev.brahmkshatriya.echo.playback

/** Pure queue-order rules, apart from the player so they can be tested. */
object QueueOrder {
    /** [current] first, then the songs of [list] queued by hand, then the rest; each group keeps its order. */
    fun <T : Any> queuedFirst(list: List<T>, current: T?, queued: Set<String>, id: (T) -> String): List<T> {
        if (queued.isEmpty()) return list
        val currentId = current?.let(id)
        val head = list.indexOfFirst { id(it) == currentId }
        // a song that is both in the old playlist and in the queued one moves up once, not twice
        val moved = HashSet<String>()
        val (front, rest) = list.filterIndexed { i, _ -> i != head }.partition { id(it) in queued && moved.add(id(it)) }
        return listOfNotNull(list.getOrNull(head)) + front + rest
    }
}
