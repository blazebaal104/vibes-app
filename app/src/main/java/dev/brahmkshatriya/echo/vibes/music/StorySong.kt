package dev.brahmkshatriya.echo.vibes.music

import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.extensions.ExtensionUtils.getAs
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import kotlinx.coroutines.withTimeout

/**
 * Full song for stories (pick any part of the track, like Instagram), streamed through the user's
 * own Deezer account. Whoever has no Deezer linked keeps hearing the 30 s preview.
 */
object StorySong {
    /** The viewer can stream full songs (Deezer linked and not refusing). Never opens the link sheet. */
    fun canStream(): Boolean = DeezerAuth.loggedIn != false && !DeezerAuth.failing

    /** The song as a Deezer track (stories can use songs from any source, Deezer has the audio). */
    fun deezerRef(song: SongRef, dz: Long?): SongRef? = when {
        song.ext == MusicEngine.DEEZER && song.id.all(Char::isDigit) -> song
        dz != null -> SongRef(MusicEngine.DEEZER, dz.toString(), song.title, song.artist, song.cover, song.album, song.duration)
        else -> null
    }

    /**
     * Resolves the audio of the full track. 128 kbps first: small, starts fast and seeks anywhere
     * instantly (constant bitrate), which is all a story needs; higher qualities only as a fallback.
     * Returns the source and the track length in ms (0 = unknown).
     */
    suspend fun resolve(engine: MusicEngine, song: SongRef): Pair<Streamable.Source, Long>? = withTimeout(20_000) {
        val ext = engine.extension()
        val full = ext.getAs<TrackClient, Track> { loadTrack(song.toTrack(), false) }.getOrThrow()
        val order = listOf(3, 6, 9)
        val servers = full.servers.sortedBy { s -> order.indexOf(s.quality).let { if (it < 0) 99 else it } }
        for (server in servers) {
            val media = runCatching {
                ext.getAs<TrackClient, Streamable.Media> { loadStreamableMedia(server, false) }.getOrThrow()
            }.getOrNull() as? Streamable.Media.Server ?: continue
            for (src in media.sources) {
                when (src) {
                    is Streamable.Source.Raw -> if (src.streamProvider != null) return@withTimeout src to (full.duration ?: 0L)
                    is Streamable.Source.Http -> if (src.decryption == null) return@withTimeout src to (full.duration ?: 0L)
                }
            }
        }
        null
    }
}
