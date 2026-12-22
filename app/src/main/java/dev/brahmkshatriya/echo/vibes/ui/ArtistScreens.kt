package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.music.DeezerPublic
import dev.brahmkshatriya.echo.vibes.music.FollowedArtist

/** Artist from the Deezer extension → the Deezer public id (numeric id, or search by name). */
suspend fun resolveArtistId(a: Artist): Long? =
    a.id.substringAfterLast(':').toLongOrNull()?.takeIf { VibesGraph.deezer.artistInfo(it)?.name.equals(a.name, true) }
        ?: VibesGraph.deezer.searchArtists(a.name, 5).let { list -> (list.firstOrNull { it.name.equals(a.name, true) } ?: list.firstOrNull())?.id }

@Composable
fun ArtistFromEngine(a: Artist) {
    var id by remember { mutableStateOf<Long?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(a.id) { id = runCatching { resolveArtistId(a) }.getOrNull(); if (id == null) failed = true }
    val got = id
    when {
        got != null -> ArtistScreen(got, a.name)
        failed -> MediaScreen(a)
        else -> Box(Modifier.fillMaxWidth().padding(80.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
    }
}

private class ArtistPage(
    val info: DeezerPublic.ArtistInfo?, val top: List<SongRef>?,
    val albums: List<DeezerPublic.AlbumBrief>, val related: List<DeezerPublic.ArtistInfo>,
)

/** Artist pages already opened this session (kept small). */
private val artistPageCache = object : LinkedHashMap<Long, ArtistPage>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ArtistPage>?) = size > 20
}

@Composable
fun ArtistScreen(id: Long, name: String = "") {
    val app = LocalApp.current
    val nav = app.nav
    val followed by app.library.artists.collectAsState()
    val isFollowing = followed.any { it.id == id }
    // the page comes back instantly (and at the same scroll) when you return from an album
    val cached = remember(id) { artistPageCache[id] }
    var info by remember { mutableStateOf(cached?.info) }
    var top by remember { mutableStateOf(cached?.top) }
    var albums by remember { mutableStateOf(cached?.albums.orEmpty()) }
    var related by remember { mutableStateOf(cached?.related.orEmpty()) }
    val playing = nowPlayingKey()
    LaunchedEffect(id) {
        if (cached != null) return@LaunchedEffect
        info = runCatching { VibesGraph.deezer.artistInfo(id) }.getOrNull()
        top = runCatching { VibesGraph.deezer.artistTop(id, 50).map { it.toSongRef() } }.getOrDefault(emptyList())
        albums = runCatching { VibesGraph.deezer.artistAlbums(id, info?.name ?: name) }.getOrDefault(emptyList())
        related = runCatching {
            VibesGraph.deezer.related(id).take(12).mapNotNull { (rid, _) -> VibesGraph.deezer.artistInfo(rid) }
        }.getOrDefault(emptyList())
        artistPageCache[id] = ArtistPage(info, top, albums, related)
    }
    val title = info?.name ?: name
    val songs = top.orEmpty()
    GradientBackground {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                Box(Modifier.fillMaxWidth()) {
                    // PC: a taller banner with rounded corners that fades into the page (no hard band)
                    val pc = PlatformUI.isDesktop
                    val h = if (pc) 380.dp else 320.dp
                    val shape = if (pc) RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp) else RoundedCornerShape(0.dp)
                    Cover(info?.picture, Modifier.fillMaxWidth().height(h), shape)
                    Box(Modifier.fillMaxWidth().height(h).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.3f), Color.Transparent,
                        if (pc) Color.Black.copy(alpha = 0.55f) else MaterialTheme.colorScheme.background))))
                    IconButton(onClick = { nav.back() }, modifier = Modifier.statusBarsPadding().padding(4.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Indietro", tint = Color.White)
                    }
                    Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                        Text(title, style = MaterialTheme.typography.displaySmall, color = Color.White)
                        info?.let { Text("${fmtInt(it.fans)} fan", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f)) }
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).bouncy({ app.engine.playAll(songs) }),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.PlayArrow, "Riproduci", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(34.dp)) }
                    Spacer(Modifier.width(6.dp))
                    IconButton(onClick = { app.engine.playAll(songs, shuffle = true) }) { Icon(Icons.Rounded.Shuffle, "Casuale", modifier = Modifier.size(28.dp)) }
                    Spacer(Modifier.width(8.dp))
                    Pill(if (isFollowing) "Segui già ✓" else "Segui", !isFollowing, {
                        if (isFollowing) app.library.unfollowArtist(id)
                        else {
                            app.library.followArtist(FollowedArtist(id, title, info?.picture, albums.firstOrNull()?.date ?: ""))
                            nav.toast("Ti avviso quando $title pubblica qualcosa di nuovo 🔔")
                        }
                    })
                }
            }
            if (top == null) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() } }
            if (songs.isNotEmpty()) item { SectionTitle("Popolari") }
            itemsIndexed(songs.take(10), key = { i, s -> "t$i${s.key}" }) { i, s ->
                SongRow(s, index = i + 1, playing = playing == s.key, onClick = { app.engine.playAll(songs, i) },
                    onMore = { nav.share = ShareItem.Song(s) }, modifier = Modifier.enter(i))
            }
            if (albums.isNotEmpty()) {
                // the carousel stops at 10 projects; "Mostra tutto" opens them all in one vertical list
                val more = albums.size > DISCOGRAPHY_PREVIEW
                item {
                    SectionTitle("Discografia", action = if (more) "Mostra tutto" else null,
                        onAction = { nav.open(Route.DzDiscography(id, title)) })
                }
                item {
                    AlbumCarousel(albums.take(DISCOGRAPHY_PREVIEW),
                        onShowAll = if (more) ({ nav.open(Route.DzDiscography(id, title)) }) else null)
                }
            }
            if (related.isNotEmpty()) {
                item { SectionTitle("Artisti simili") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(related, key = { it.id }) { r ->
                            Column(Modifier.width(110.dp).bouncy({ nav.open(Route.DzArtist(r.id, r.name)) }), horizontalAlignment = Alignment.CenterHorizontally) {
                                Cover(r.picture, Modifier.size(110.dp), CircleShape)
                                Text(r.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
            // room under the last row: the mini player no longer covers the similar artists' names
            item { Spacer(Modifier.height(110.dp)) }
        }
    }
}

private const val DISCOGRAPHY_PREVIEW = 10

private fun albumSubtitle(al: DeezerPublic.AlbumBrief, showArtist: Boolean) =
    (if (showArtist) al.artist + " · " else "") + al.date.take(4) + " · " +
            when (al.type) { "single" -> "Singolo"; "ep" -> "EP"; "compile" -> "Raccolta"; else -> "Album" }

@Composable
fun AlbumCarousel(albums: List<DeezerPublic.AlbumBrief>, showArtist: Boolean = false, onShowAll: (() -> Unit)? = null) {
    val nav = LocalApp.current.nav
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(albums, key = { it.id }) { al ->
            Column(Modifier.width(140.dp).bouncy({ nav.open(Route.DzAlbum(al.id)) })) {
                Cover(al.cover, Modifier.size(140.dp))
                Text(al.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(albumSubtitle(al, showArtist), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        // last tile: open the whole discography
        if (onShowAll != null) item(key = "show-all") {
            Column(Modifier.width(140.dp).bouncy(onShowAll)) {
                Box(Modifier.size(140.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Mostra tutto", style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** The artist's whole discography, newest first, scrolling vertically. */
@Composable
fun DiscographyScreen(id: Long, name: String = "") {
    val app = LocalApp.current
    val nav = app.nav
    val cached = remember(id) { artistPageCache[id] }
    var albums by remember { mutableStateOf(cached?.albums) }
    LaunchedEffect(id) {
        if (albums == null) albums = runCatching { VibesGraph.deezer.artistAlbums(id, name) }.getOrDefault(emptyList())
    }
    val list = albums
    GradientBackground {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Indietro") }
                    Column(Modifier.weight(1f)) {
                        Text("Discografia", style = MaterialTheme.typography.headlineSmall)
                        if (name.isNotBlank()) Text(name + (list?.let { " · ${it.size} progetti" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (list == null) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() } }
            else if (list.isEmpty()) item { EmptyState("💿", "Nessun progetto", "") }
            itemsIndexed(list.orEmpty(), key = { _, al -> al.id }) { i, al ->
                Row(Modifier.fillMaxWidth().enter(i).bouncy({ nav.open(Route.DzAlbum(al.id)) }).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Cover(al.cover, Modifier.size(72.dp), RoundedCornerShape(6.dp))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(al.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(albumSubtitle(al, false), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            item { Spacer(Modifier.height(110.dp)) }
        }
    }
}

@Composable
fun DzAlbumScreen(id: Long) {
    val app = LocalApp.current
    val nav = app.nav
    var album by remember { mutableStateOf<DeezerPublic.AlbumInfo?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(id) { album = runCatching { VibesGraph.deezer.album(id) }.getOrNull(); if (album == null) failed = true }
    val playing = nowPlayingKey()
    val a = album
    val songs = a?.tracks.orEmpty().map { it.toSongRef().copy(album = a?.title) }
    LaunchedEffect(id, a != null) { if (a != null) app.library.touch("al:$id") }
    GradientBackground {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                CollectionHeader(
                    a?.title ?: "", (songs.firstOrNull()?.artist ?: "") + " · ${songs.size} brani",
                    art = { Cover(a?.cover, Modifier.size(220.dp), RoundedCornerShape(8.dp)) },
                    onPlay = { app.engine.playAll(songs) },
                    onShuffle = { app.engine.playAll(songs, shuffle = true) },
                    queue = songs,
                    actions = {
                        // an album is saved as itself (in the library, not editable), never copied into a playlist
                        val albums by app.library.albums.collectAsState()
                        val saved = albums.any { it.id == id }
                        if (a != null) IconButton(onClick = {
                            if (saved) { app.library.removeAlbum(id); nav.toast("Tolto dalla libreria") }
                            else {
                                app.library.saveAlbum(dev.brahmkshatriya.echo.vibes.music.SavedAlbum(id, a.title, a.artist.ifBlank { songs.firstOrNull()?.artist.orEmpty() }, a.cover, a.artistId))
                                nav.toast("Album salvato nella libreria")
                            }
                        }) { Icon(if (saved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, if (saved) "Togli dalla libreria" else "Salva nella libreria",
                            tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }
                        // the whole album offline in one tap (it lands in Scaricati)
                        if (songs.isNotEmpty()) DownloadAllButton(songs, a?.title ?: "Album")
                    }
                )
            }
            if (a == null && !failed) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() } }
            if (failed) item { EmptyState("💿", "Album non disponibile", "") }
            itemsIndexed(songs, key = { i, s -> "$i${s.key}" }) { i, s ->
                SongRow(s, index = i + 1, playing = playing == s.key, onClick = { app.engine.playAll(songs, i) },
                    onMore = { nav.share = ShareItem.Song(s) }, modifier = Modifier.enter(i))
            }
        }
    }
}

/** Home shelf: latest releases from the artists you follow. */
@Composable
fun FollowedReleasesShelf() {
    val app = LocalApp.current
    val followed by app.library.artists.collectAsState()
    var releases by remember { mutableStateOf<List<DeezerPublic.AlbumBrief>>(emptyList()) }
    LaunchedEffect(followed.size) {
        if (followed.isEmpty()) { releases = emptyList(); return@LaunchedEffect }
        val cutoff = java.time.LocalDate.now().minusDays(60).toString()
        releases = followed.take(15).flatMap { f ->
            runCatching { VibesGraph.deezer.artistAlbums(f.id, f.name).filter { it.date >= cutoff }.take(3) }.getOrDefault(emptyList())
        }.sortedByDescending { it.date }.take(15)
    }
    if (releases.isEmpty()) return
    Column {
        SectionTitle("Nuove uscite dai tuoi artisti")
        AlbumCarousel(releases, showArtist = true)
    }
}
