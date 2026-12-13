package dev.brahmkshatriya.echo.vibes.music

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.playback.source.RawDataSource

/**
 * Plays a whole song as a plain sound (own ExoPlayer: no media session, no notification, the user's
 * queue is untouched) and can start anywhere in it. Used by stories. The desktop app has its own
 * version of this file with the same API.
 */
@OptIn(UnstableApi::class)
class FullSongPlayer(context: Context) {
    private val player = ExoPlayer.Builder(context.applicationContext).build()
    private val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)

    /** Prepares [src] (from [StorySong.resolve]). Main thread. */
    fun load(src: Streamable.Source, id: String) {
        val item = MediaItem.Builder().setMediaId(id).setUri("vibes-story://song/$id").build()
        val factory = when (src) {
            // Deezer: decrypted bytes from the extension, re-opened at any byte offset to seek
            is Streamable.Source.Raw -> ResolvingDataSource.Factory(RawDataSource.Factory()) { spec ->
                spec.buildUpon().setCustomData(src).build()
            }
            is Streamable.Source.Http -> ResolvingDataSource.Factory(
                DefaultHttpDataSource.Factory().setDefaultRequestProperties(src.request.headers)
            ) { spec -> spec.withUri(android.net.Uri.parse(src.request.url)) }
        }
        player.setMediaSource(ProgressiveMediaSource.Factory(factory, extractors).createMediaSource(item))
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
    /** True once it failed (stream refused, network): the caller falls back to the preview. */
    val failed: Boolean get() = player.playerError != null
    val ready: Boolean get() = player.playbackState == Player.STATE_READY
    fun resume() = player.play()
    fun stop() = player.pause()
    fun setVolume(v: Float) { player.volume = v }
    fun release() = player.release()
}
