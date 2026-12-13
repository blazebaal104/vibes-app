package dev.brahmkshatriya.echo.vibes.music

import android.content.Context
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.games.ClipPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The song of a story (editor and viewer). Full track when the listener can stream it, so the part
 * the author picked (anywhere in the song) is what you hear; otherwise the 30 s Deezer preview.
 *
 * The full song loops the chosen window ([loopMs] from the start point), like Instagram.
 */
class StoryAudio(context: Context, private val engine: MusicEngine) {
    private val clip = ClipPlayer(context)
    private val full = FullSongPlayer(context)
    private val scope = MainScope()
    private var loopJob: kotlinx.coroutines.Job? = null
    private var loadedKey: String? = null

    /** The full song is playing (song time = [position]); false = preview or nothing. */
    var usingFull = false; private set
    /** Length of the full track in ms (0 = unknown / preview only). */
    var durationMs = 0L; private set
    private var start = 0L
    private var loopMs = 30_000L
    private var volume = 1f
    private var paused = false
    /** Something was started (and not stopped since): resume() has something to resume. */
    private var active = false

    /**
     * Prepares the full song of [song] (Deezer id [dz]) if possible. True = full song ready.
     * Safe to call again for the same song (no reload).
     */
    suspend fun loadFull(song: SongRef, dz: Long?): Boolean {
        val ref = StorySong.deezerRef(song, dz) ?: return false
        if (!StorySong.canStream()) return false
        if (loadedKey == ref.key) return ready()
        val res = runCatching { withContext(Dispatchers.IO) { StorySong.resolve(engine, ref) } }.getOrNull() ?: return false
        full.load(res.first, ref.id)
        loadedKey = ref.key
        durationMs = res.second.takeIf { it > 0 } ?: song.duration ?: 0L
        // wait until it can actually play (a refused stream shows up here)
        val ok = withTimeoutOrNull(12_000) {
            while (!full.ready && !full.failed) delay(50)
            !full.failed
        } ?: false
        if (!ok) loadedKey = null
        return ok
    }

    private fun ready() = full.ready && !full.failed

    /** Full song from [startMs], looping [loopMs]. */
    fun playFull(startMs: Long, volume: Float, loopMs: Long = 30_000L) {
        clip.stop()
        usingFull = true
        active = true; paused = false
        start = startMs; this.loopMs = loopMs.coerceAtLeast(5_000); this.volume = volume
        full.playFrom(startMs, volume)
        loopJob?.cancel()
        loopJob = scope.launch {
            while (isActive) {
                delay(100)
                if (paused) continue
                val p = full.position()
                val end = start + this@StoryAudio.loopMs
                if (p >= end || (durationMs > 0 && p >= durationMs - 300)) full.seekTo(start)
                if (full.failed) { usingFull = false; break }
            }
        }
    }

    /** 30 s preview from [startMs] (old stories, or listeners without Deezer). */
    fun playPreview(url: String, startMs: Long, volume: Float) {
        stopFull()
        usingFull = false
        active = true; paused = false
        clip.load(url)
        clip.playFrom(startMs.coerceIn(0, 28_000), volume)
    }

    /** Song time (ms) of what is playing: the real position of the full song. */
    fun position(): Long = if (usingFull) full.position() else clip.position()

    fun pause() { paused = true; full.stop(); clip.stop() }
    fun resume() { paused = false; if (!active) return; if (usingFull) full.resume() else clip.resume() }
    fun setVolume(v: Float) { volume = v; full.setVolume(v); clip.setVolume(v) }
    /** Stops everything (new story). */
    fun stop() { stopFull(); clip.stop(); usingFull = false; active = false }
    private fun stopFull() { loopJob?.cancel(); full.stop() }

    fun release() { scope.cancel(); full.release(); clip.release() }
}
