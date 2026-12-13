package dev.brahmkshatriya.echo.vibes.music

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.vibes.desktop.audio.HeadCachedSource
import dev.brahmkshatriya.echo.vibes.desktop.audio.HttpSource
import dev.brahmkshatriya.echo.vibes.desktop.audio.ProviderSource
import kotlinx.coroutines.runBlocking

/**
 * Desktop version of the Android FullSongPlayer (same API): the whole song as a plain sound, startable
 * anywhere. Deezer bytes come from the extension (decrypted on the fly), MP3 seeks by byte offset.
 */
class FullSongPlayer(context: Context) {
    private val player = ExoPlayer.Builder(context).build()

    /** Prepares [src] (from [StorySong.resolve]). */
    fun load(src: Streamable.Source, id: String) {
        val item = MediaItem.Builder().setMediaId("story:$id").setDesktopSource {
            when (src) {
                is Streamable.Source.Raw -> {
                    val p = src.streamProvider!!
                    val (first, len) = p.provide(0, -1)
                    HeadCachedSource(ProviderSource(len) { off -> runBlocking { p.provide(off, -1).first } }, first)
                }
                is Streamable.Source.Http -> HttpSource(src.request.url, src.request.headers)
            }
        }.build()
        player.setMediaItem(item)
        player.prepare()
    }

    fun playFrom(startMs: Long, volume: Float) {
        player.volume = volume
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.seekTo(startMs)
        player.play()
    }

    fun seekTo(ms: Long) = player.seekTo(ms)
    fun position(): Long = player.currentPosition
    val isPlaying: Boolean get() = player.isPlaying
    val failed: Boolean get() = player.playerError != null
    val ready: Boolean get() = player.playbackState == Player.STATE_READY
    fun resume() = player.play()
    fun stop() = player.pause()
    fun setVolume(v: Float) { player.volume = v }
    fun release() = player.release()
}
