package dev.brahmkshatriya.echo.vibes.ui

import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import dev.brahmkshatriya.echo.vibes.backend.Message
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.music.*
import kotlinx.coroutines.*

/** Only referenced by the isolated workflow checkout. No credentials or real user data. */
internal object Fixture {
    private lateinit var nav: Navigator
    fun attach(value: Navigator) {
        if (!::nav.isInitialized || nav !== value) {
            nav = value
            active = "home"
            pending = "home"
            start = SystemClock.elapsedRealtimeNanos()
        }
    }
    private var start = 0L
    private var pending = "home"
    private val lists = mutableMapOf<String, LazyListState>()
    private var active = "home"
    private const val server = "http://127.0.0.1:8765"
    val songs by lazy {
        (1..600).map { SongRef("deezer", "$it", "Brano $it", "Artista $it",
            cover = "$server/cover.png?id=$it", duration = 180000L) }
    }
    val shelves by lazy {
        List(20) { i -> MusicEngine.UiShelf("Sezione $i",
            tracks = songs.drop(i * 16).take(16).map { it.toTrack() }) }
    }
    val playlist by lazy { VibesPlaylist(id = "perf", name = "600 brani", songs = songs) }
    val result by lazy { VibesSearch.Result(null, songs, emptyList(), emptyList(), emptyList()) }
    val messages by lazy { (1L..600L).map { Message(it, "friend", "me", body = "Messaggio di prova $it") } }
    val album by lazy {
        DeezerPublic.AlbumInfo("Album", null, List(20) {
            DeezerPublic.GameTrack(it.toLong(), "Brano $it", "Artista", 1L, null, "", 1)
        }, id = 1L)
    }

    fun open(key: Int, scope: CoroutineScope) {
        if (key == 10) {
            val state = lists.getValue(active)
            Log.i("VibesPerf", "POS $active ${state.firstVisibleItemIndex} ${state.firstVisibleItemScrollOffset}")
            return
        }
        start = SystemClock.elapsedRealtimeNanos()
        val destination = if (key in 6..8) key - 3 else key
        active = listOf("library", "search", "chat", "artist", "album", "player", "", "", "", "home")[destination]
        pending = active + if (key in 6..8) "-http" else ""
        scope.launch {
            if (key in 6..8) withContext(Dispatchers.IO) {
                java.net.URL("$server/content").readText().also { check(it == "ok") }
            }
            when (destination) {
                0 -> nav.open(Route.Playlist("perf"))
                1 -> nav.open(Route.Search)
                2 -> nav.open(Route.Chat("friend"))
                3 -> nav.open(Route.DzArtist(1L))
                4 -> nav.open(Route.DzAlbum(1L))
                5 -> nav.playerOpen = true
                9 -> nav.open(Route.Home)
            }
        }
    }

    @Composable
    fun Ready(name: String, state: LazyListState? = null) {
        val view = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(name, state) {
            if (state != null) lists[name] = state
            onDispose { if (state != null) lists.remove(name, state) }
        }
        LaunchedEffect(name) {
            withFrameNanos { }
            view.post {
                if (pending.substringBefore('-') == name) {
                    val ms = (SystemClock.elapsedRealtimeNanos() - start) / 1e6
                    Log.i("VibesPerf", "READY $pending $ms")
                    pending = ""
                }
            }
        }
    }
}
