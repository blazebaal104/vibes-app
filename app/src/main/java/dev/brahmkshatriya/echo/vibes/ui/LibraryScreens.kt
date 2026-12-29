package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.vibes.backend.SharedPlaylist
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.backend.SongRef.Companion.url
import dev.brahmkshatriya.echo.vibes.music.MusicEngine
import dev.brahmkshatriya.echo.vibes.music.VibesPlaylist
import kotlinx.coroutines.launch

@Composable
fun PlaylistArt(p: VibesPlaylist, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(8.dp)) {
    val covers = p.songs.mapNotNull { it.cover }.distinct().take(4)
    val c = parseColor(p.color)
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.45f)))), contentAlignment = Alignment.Center) {
        if (p.cover != null) Cover(p.cover, Modifier.matchParentSize(), RoundedCornerShape(0.dp))
        else if (covers.size >= 4) Column(Modifier.matchParentSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Cover(covers[0], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
                Cover(covers[1], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Cover(covers[2], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
                Cover(covers[3], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
            }
        } else Text(p.emoji, fontSize = 34.sp)
    }
}

@Composable
fun LibraryScreen() {
    val app = LocalApp.current
    val nav = app.nav
    val me by app.social.me.collectAsState()
    val playlists by app.library.playlists.collectAsState()
    val liked by app.library.liked.collectAsState()
    val albums by app.library.albums.collectAsState()
    var creating by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(0) }
    val deezerLogged by app.engine.deezerLoggedIn.collectAsState(initial = false)
    var deezerPlaylists by remember { mutableStateOf<List<dev.brahmkshatriya.echo.common.models.Playlist>>(emptyList()) }
    LaunchedEffect(deezerLogged) {
        if (deezerLogged) deezerPlaylists = runCatching { app.engine.libraryPlaylists() }.getOrDefault(emptyList())
    }

    GradientBackground {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                Row(
                    Modifier.statusBarsPadding().fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(me, 36.dp, Modifier.bouncy({ nav.open(Route.Profile(null)) }))
                    Spacer(Modifier.width(12.dp))
                    Text("La tua libreria", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, "Crea playlist", modifier = Modifier.size(28.dp)) }
                }
            }
            item { TransferBanner(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) { nav.open(Route.Import) } }
            item { RadioTiles(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) }
            item {
                LazyRow(contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Pill("Tutto", filter == 0, { filter = 0 }) }
                    item { Pill("Playlist", filter == 1, { filter = 1 }) }
                    item { Pill("Da amici", filter == 2, { filter = 2 }) }
                    if (albums.isNotEmpty()) item { Pill("Album", filter == 4, { filter = 4 }) }
                    if (deezerPlaylists.isNotEmpty()) item { Pill("Deezer", filter == 3, { filter = 3 }) }
                }
            }
            if (filter != 2 && filter != 4) item {
                LibraryRow(
                    title = "Brani che ti piacciono", subtitle = "Playlist · ${liked.size} brani",
                    art = {
                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(6.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF4A1FB8), Color(0xFF8E8EE5)))),
                            contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Favorite, null, tint = Color.White) }
                    }
                ) { nav.open(Route.Liked) }
            }
            if (filter != 2 && filter != 4) item {
                val off by dev.brahmkshatriya.echo.vibes.music.VibesOffline.entries.collectAsState()
                LibraryRow(
                    title = "Scaricati", subtitle = "Offline · ${off.size} brani · ${formatBytes(off.values.sumOf { it.size })}",
                    art = {
                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(6.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF0E7A3A), OfflineGreen))),
                            contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, null, tint = Color.White) }
                    }
                ) { nav.open(Route.Downloads) }
            }
            if (filter != 2 && filter != 4) item {
                // songs published on Vibes that you saved (bookmark)
                val saved by VibesUploadSaves.ids.collectAsState()
                LaunchedEffect(Unit) { VibesUploadSaves.ensure() }
                if (saved.isNotEmpty()) LibraryRow(
                    title = "Salvati su Vibes", subtitle = "Dalla community · ${saved.size} brani",
                    art = {
                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(6.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFFFF8A2B), Color(0xFFC2187A)))),
                            contentAlignment = Alignment.Center) { Text("🎙️", fontSize = 26.sp) }
                    }
                ) { nav.open(Route.VibesRelease(SAVED_VIBES)) }
            }
            val shown = when (filter) {
                2 -> playlists.filter { it.from != null }
                3, 4 -> emptyList()
                else -> playlists
            }
            itemsIndexed(shown, key = { _, p -> p.id }) { i, p ->
                LibraryRow(
                    p.name, (if (p.from != null) "Da ${p.from} · " else "Playlist · ") + "${p.songs.size} brani",
                    art = { PlaylistArt(p, Modifier.size(64.dp), RoundedCornerShape(6.dp)) },
                    modifier = Modifier.enter(i)
                ) { nav.open(Route.Playlist(p.id)) }
            }
            // saved albums: the album as released, opened read-only
            if (filter == 0 || filter == 4) itemsIndexed(albums, key = { _, a -> "al" + a.id }) { i, a ->
                LibraryRow(
                    a.title, "Album · ${a.artist}",
                    art = { Cover(a.cover, Modifier.size(64.dp), RoundedCornerShape(6.dp)) },
                    modifier = Modifier.enter(i)
                ) { nav.open(Route.DzAlbum(a.id)) }
            }
            if (filter == 0 || filter == 3) {
                if (deezerPlaylists.isNotEmpty()) item { SectionTitle("Dal tuo account Deezer") }
                items(deezerPlaylists.size, key = { "dz" + deezerPlaylists[it].id }) { i ->
                    val p = deezerPlaylists[i]
                    LibraryRow(
                        p.title, "Playlist Deezer" + (p.trackCount?.let { " · $it brani" } ?: ""),
                        art = { Cover(p.cover.url(), Modifier.size(64.dp), RoundedCornerShape(6.dp)) },
                        modifier = Modifier.enter(i)
                    ) { nav.open(Route.Media(p)) }
                }
            }
            if (playlists.isEmpty() && filter != 3) item {
                EmptyState("📀", "Crea la tua prima playlist", "Metti insieme i brani che ami, oppure importale da Spotify o Deezer.") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Crea", { creating = true }, Modifier.width(130.dp))
                        BigButton("Importa", { nav.open(Route.Import) }, Modifier.width(130.dp),
                            container = LocalVibes.current.cardHigh, content = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
    if (creating) PlaylistDialog(null, { creating = false }) { name, emoji, color ->
        val p = app.library.createPlaylist(name, emoji, color)
        creating = false
        nav.open(Route.Playlist(p.id))
    }
}

@Composable
fun LibraryRow(title: String, subtitle: String, art: @Composable () -> Unit, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().bouncy(onClick).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        art()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

private val playlistEmojis = listOf("🎵", "🔥", "🌙", "☀️", "🚗", "💪", "💔", "🎉", "😴", "🌊", "🍂", "✨")

@Composable
fun PlaylistDialog(editing: VibesPlaylist?, onDismiss: () -> Unit, onDone: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var emoji by remember { mutableStateOf(editing?.emoji ?: "🎵") }
    var color by remember { mutableStateOf(editing?.color ?: avatarColors.random()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "Nuova playlist" else "Modifica playlist") },
        text = {
            Column {
                VibesField(name, { name = it.take(60) }, "Nome")
                Spacer(Modifier.height(14.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(playlistEmojis) { e ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .background(if (e == emoji) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else LocalVibes.current.card)
                                .clickable { emoji = e }, contentAlignment = Alignment.Center
                        ) { Text(e, fontSize = 20.sp) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(avatarColors) { c ->
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(parseColor(c))
                                .then(if (c == color) Modifier.background(Color.White.copy(alpha = 0.35f)) else Modifier)
                                .clickable { color = c }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(name, emoji, color) }) { Text(if (editing == null) "Crea" else "Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

/** Header shared by playlist / album / artist pages: big art, title, play + shuffle. */
@Composable
fun CollectionHeader(
    title: String, subtitle: String, art: @Composable () -> Unit,
    onPlay: () -> Unit, onShuffle: () -> Unit, actions: @Composable () -> Unit = {},
    /** Songs of the page: shows the "metti in coda" button (after the current song / at the end). */
    queue: List<SongRef>? = null,
) {
    val app = LocalApp.current
    val nav = app.nav
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        // PC: back is in the window's top bar
        if (!PlatformUI.isDesktop) IconButton(onClick = { nav.back() }, modifier = Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Indietro") }
        else Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { art() }
        Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        // play on the LEFT (where most people expect it), then shuffle, then the other actions
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).bouncy(onPlay),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.PlayArrow, "Riproduci", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(34.dp)) }
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = onShuffle) { Icon(Icons.Rounded.Shuffle, "Casuale", modifier = Modifier.size(28.dp)) }
            if (!queue.isNullOrEmpty()) Box {
                var open by remember { mutableStateOf(false) }
                IconButton(onClick = { open = true }) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Metti in coda", modifier = Modifier.size(28.dp))
                }
                androidx.compose.material3.DropdownMenu(open, { open = false }) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Riproduci dopo il brano attuale") },
                        leadingIcon = { Icon(Icons.Rounded.SkipNext, null) },
                        onClick = { open = false; app.engine.enqueue(queue, next = true)?.let { nav.toast(it) } })
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Aggiungi alla coda") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                        onClick = { open = false; app.engine.enqueue(queue, next = false)?.let { nav.toast(it) } })
                }
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
    }
}

@Composable
fun PlaylistScreen(id: String) {
    val app = LocalApp.current
    val nav = app.nav
    val playlists by app.library.playlists.collectAsState()
    val p = playlists.firstOrNull { it.id == id }
    val playing = nowPlayingKey()
    var editing by remember { mutableStateOf(false) }
    val coverContext = androidx.compose.ui.platform.LocalContext.current
    val coverScope = rememberCoroutineScope()
    val coverPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) coverScope.launch {
            runCatching {
                val jpeg = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { squareJpeg(coverContext, uri, 800) }
                // public URL so friends see it too when you share the playlist; local copy as fallback
                val url = runCatching { app.social.uploadPublicImage(jpeg, "cover_$id") }.getOrElse {
                    val f = java.io.File(coverContext.filesDir, "covers").apply { mkdirs() }.resolve("$id.jpg")
                    f.writeBytes(jpeg); android.net.Uri.fromFile(f).toString() + "?t=" + System.currentTimeMillis()
                }
                app.library.setPlaylistCover(id, url)
            }.onSuccess { nav.toast("Copertina aggiornata 🖼️") }.onFailure { nav.toast("Immagine non valida") }
        }
    }
    var deleting by remember { mutableStateOf(false) }
    if (p == null) { EmptyState("🫥", "Playlist eliminata", ""); return }

    GradientBackground(tint = parseColor(p.color)) {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                CollectionHeader(
                    p.name, "${p.songs.size} brani" + (if (p.collabId != null) " · 👥 condivisa" else "") + (p.from?.let { " · da $it" } ?: ""),
                    art = { PlaylistArt(p, Modifier.size(220.dp)) },
                    onPlay = { app.engine.playAll(p.songs, ctx = p) }, onShuffle = { app.engine.playAll(p.songs, shuffle = true, ctx = p) },
                    queue = p.songs,
                    actions = {
                        KaraokePrepButton(p.songs)
                        DownloadAllButton(p.songs, p.name)
                        IconButton(onClick = { nav.share = ShareItem.Playlist(p) }) { Icon(Icons.Rounded.Share, "Condividi") }
                        // Edit / cover / delete live in a "⋮" menu: as separate icons the row was wider
                        // than most phones and pushed "Elimina" off screen (bug from a friend: "non c'è
                        // più il pulsante per eliminare una playlist").
                        Box {
                            var more by remember { mutableStateOf(false) }
                            IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, "Altro") }
                            androidx.compose.material3.DropdownMenu(more, { more = false }) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Modifica") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                    onClick = { more = false; editing = true })
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Cambia copertina") }, leadingIcon = { Icon(Icons.Rounded.Image, null) },
                                    onClick = {
                                        more = false
                                        coverPicker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    })
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Elimina playlist", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = { more = false; deleting = true })
                            }
                        }
                    }
                )
            }
            if (p.songs.isEmpty()) item {
                EmptyState("➕", "Ancora vuota", "Cerca un brano e tocca ⋮ → Aggiungi a playlist.") {
                    BigButton("Cerca brani", { nav.selectTab(Route.Search) }, Modifier.width(200.dp))
                }
            }
            itemsIndexed(p.songs, key = { _, s -> s.key }) { i, s ->
                SongRow(
                    s, onClick = { app.engine.playAll(p.songs, i, ctx = p) }, playing = playing == s.key,
                    onMore = { nav.share = ShareItem.Song(s) }, modifier = Modifier.enter(i),
                    trailing = {
                        IconButton(onClick = { app.library.removeFromPlaylist(p.id, s.key) }) {
                            Icon(Icons.Rounded.Remove, "Rimuovi", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                )
            }
        }
    }
    if (editing) PlaylistDialog(p, { editing = false }) { n, e, c -> app.library.renamePlaylist(p.id, n, e, c); editing = false }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Eliminare ${p.name}?") },
        confirmButton = { TextButton(onClick = { deleting = false; nav.back(); app.library.deletePlaylist(p.id) }) { Text("Elimina") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Annulla") } }
    )
}

@Composable
fun LikedScreen() {
    val app = LocalApp.current
    val liked by app.library.liked.collectAsState()
    val playing = nowPlayingKey()
    GradientBackground(tint = Color(0xFF4A1FB8)) {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                CollectionHeader(
                    "Brani che ti piacciono", "${liked.size} brani",
                    art = {
                        Box(Modifier.size(220.dp).clip(RoundedCornerShape(8.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF4A1FB8), Color(0xFF8E8EE5)))),
                            contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Favorite, null, tint = Color.White, modifier = Modifier.size(80.dp)) }
                    },
                    onPlay = { app.engine.playAll(liked) }, onShuffle = { app.engine.playAll(liked, shuffle = true) },
                    queue = liked,
                    actions = { DownloadAllButton(liked, "Brani che ti piacciono") }
                )
            }
            if (liked.isEmpty()) item { EmptyState("💜", "Nessun brano", "Tocca il cuore nel player per salvare i brani qui.") }
            itemsIndexed(liked, key = { _, s -> s.key }) { i, s ->
                SongRow(s, onClick = { app.engine.playAll(liked, i) }, playing = playing == s.key,
                    onMore = { app.nav.share = ShareItem.Song(s) }, modifier = Modifier.enter(i))
            }
        }
    }
}

@Composable
fun MediaScreen(item: EchoMediaItem) {
    val app = LocalApp.current
    val nav = app.nav
    var full by remember { mutableStateOf(item) }
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var extId by remember { mutableStateOf(MusicEngine.DEEZER) }
    val playing = nowPlayingKey()
    LaunchedEffect(item.id) {
        runCatching { extId = app.engine.extensionId(); app.engine.open(item) }
            .onSuccess { (f, t) -> full = f; tracks = t }
            .onFailure { tracks = emptyList(); nav.toast(it.message ?: "Errore di caricamento") }
    }
    val round = item is Artist
    val scope = rememberCoroutineScope()
    val songs = tracks.orEmpty().map { SongRef.from(extId, it) }
    GradientBackground {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                CollectionHeader(
                    full.title,
                    when (full) {
                        is Artist -> "Artista"
                        is Album -> (full as Album).artists.joinToString(", ") { it.name }
                        else -> full.subtitle ?: "Playlist"
                    } + (tracks?.let { " · ${it.size} brani" } ?: ""),
                    art = {
                        Cover(full.cover.url(), Modifier.size(220.dp), if (round) CircleShape else RoundedCornerShape(8.dp))
                    },
                    onPlay = { tracks?.let { app.engine.play(extId, it, 0, full) } },
                    onShuffle = { tracks?.let { app.engine.play(extId, it.shuffled(), 0, full) } },
                    queue = songs,
                    actions = {
                        if (songs.isNotEmpty() && full !is Album) IconButton(onClick = {
                            scope.launch {
                                val all = (full as? dev.brahmkshatriya.echo.common.models.Playlist)?.let { pl ->
                                    runCatching { app.engine.allTracks(pl) }.getOrNull()?.map { SongRef.from(extId, it) }
                                } ?: songs
                                val p = app.library.createPlaylist(full.title, "🎵", avatarColors.random(), all, cover = full.cover.url())
                                nav.toast("Salvata in Vibes (${all.size} brani)"); nav.open(Route.Playlist(p.id))
                            }
                        }) { Icon(Icons.Rounded.Add, "Salva in Vibes") }
                    }
                )
            }
            if (tracks == null) item {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
            }
            itemsIndexed(songs, key = { i, s -> "$i${s.key}" }) { i, s ->
                SongRow(
                    s, index = if (item is Album) i + 1 else null, playing = playing == s.key,
                    onClick = { app.engine.play(extId, tracks!!, i, full) },
                    onMore = { nav.share = ShareItem.Song(s) }, modifier = Modifier.enter(i)
                )
            }
        }
    }
}

@Composable
fun SharedPlaylistScreen(id: String, collabId: String? = null) {
    val app = LocalApp.current
    val nav = app.nav
    val scope = rememberCoroutineScope()
    var p by remember { mutableStateOf<SharedPlaylist?>(null) }
    var collab by remember { mutableStateOf<dev.brahmkshatriya.echo.vibes.backend.CollabPlaylist?>(null) }
    var owner by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val playlists by app.library.playlists.collectAsState()
    val mine = collabId?.let { c -> playlists.firstOrNull { it.collabId == c } }
    LaunchedEffect(id, collabId) {
        // the live shared version first (what the group has now), the snapshot in the message as fallback
        collabId?.let { c -> collab = runCatching { dev.brahmkshatriya.echo.vibes.VibesGraph.collab.get(c) }.getOrNull() }
        runCatching { app.social.sharedPlaylist(id) }.onSuccess { sp ->
            p = sp; failed = sp == null && collab == null
            sp?.let { owner = runCatching { app.social.profile(it.ownerId)?.name }.getOrNull() }
        }.onFailure { failed = collab == null }
    }
    val c = collab
    val name = c?.name ?: p?.name
    val tracks = c?.songs ?: p?.tracks
    if (name == null || tracks == null) {
        if (failed) EmptyState("😕", "Playlist non trovata", "Il link potrebbe essere scaduto.")
        else Box(Modifier.fillMaxWidth().padding(80.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        return
    }
    val asLocal = VibesPlaylist(name = name, songs = tracks, emoji = c?.emoji ?: "🎵", color = c?.color ?: "#B84DFF", cover = c?.cover)
    GradientBackground {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                CollectionHeader(
                    name, "${tracks.size} brani" + (owner?.let { " · condivisa da $it" } ?: ""),
                    art = { PlaylistArt(asLocal, Modifier.size(220.dp)) },
                    onPlay = { app.engine.playAll(tracks) }, onShuffle = { app.engine.playAll(tracks, shuffle = true) },
                    queue = tracks,
                )
            }
            item {
                if (mine != null) BigButton("Apri nella tua libreria", { nav.open(Route.Playlist(mine.id)) }, Modifier.fillMaxWidth().padding(16.dp))
                else BigButton(if (c != null) "Salva playlist condivisa" else "Salva nella mia libreria", {
                    if (c != null) {
                        saving = true
                        scope.launch {
                            runCatching { dev.brahmkshatriya.echo.vibes.VibesGraph.collab.join(c.id, owner ?: "un amico") }
                                .onSuccess { nav.toast("Playlist condivisa salvata 🎉"); nav.open(Route.Playlist(it.id)) }
                                .onFailure { nav.toast(it.message ?: "Salvataggio non riuscito") }
                            saving = false
                        }
                    } else {
                        val saved = app.library.createPlaylist(name, "🎁", avatarColors.random(), tracks, from = owner ?: "un amico")
                        nav.toast("Playlist salvata 🎉"); nav.open(Route.Playlist(saved.id))
                    }
                }, Modifier.fillMaxWidth().padding(16.dp), loading = saving)
                if (c != null && mine == null) Text(
                    "È una playlist condivisa: quando tu o i tuoi amici aggiungete un brano o cambiate nome o copertina, si aggiorna per tutti.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp))
            }
            itemsIndexed(tracks, key = { i, s -> "$i${s.key}" }) { i, s ->
                SongRow(s, onClick = { app.engine.playAll(tracks, i) }, modifier = Modifier.enter(i))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(song: SongRef, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val playlists by app.library.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }
    VibesSheet(onDismiss) {
        // a list that scrolls: with many playlists every one must be reachable
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
          item {
            Text("Aggiungi a playlist", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))
            LibraryRow("Nuova playlist", "Crea e aggiungi",
                art = { Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(LocalVibes.current.cardHigh), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null) } }
            ) { creating = true }
            LibraryRow("Brani che ti piacciono", if (app.library.isLiked(song.key)) "Già salvato" else "Aggiungi ai preferiti",
                art = { Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF4A1FB8)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Favorite, null, tint = Color.White) } }
            ) { if (!app.library.isLiked(song.key)) app.library.toggleLike(song); app.nav.toast("Aggiunto ai preferiti"); onDismiss() }
          }
            items(playlists.size) { i -> val p = playlists[i]
                LibraryRow(p.name, "${p.songs.size} brani", art = { PlaylistArt(p, Modifier.size(56.dp), RoundedCornerShape(6.dp)) }) {
                    app.library.addToPlaylist(p.id, song); app.nav.toast("Aggiunto a ${p.name}"); onDismiss()
                }
            }
            item { Spacer(Modifier.navigationBarsPadding()) }
        }
    }
    if (creating) PlaylistDialog(null, { creating = false }) { n, e, c ->
        app.library.createPlaylist(n, e, c, listOf(song)); creating = false
        app.nav.toast("Playlist creata"); onDismiss()
    }
}



/** Services the importer understands, with their brand colours. */
private val transferServices = listOf(
    "Spotify" to Color(0xFF1ED760),
    "Deezer" to Color(0xFFA238FF),
    "YouTube Music" to Color(0xFFFF0033),
    "Apple Music" to Color(0xFFFA2D48),
)

/**
 * "Trasferisci playlist da …": the service name changes every 2 seconds (rolling in from below)
 * while a bright light sweeps across the card.
 */
@Composable
fun TransferBanner(modifier: Modifier = Modifier, onClick: () -> Unit) {
    var i by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2000); i = (i + 1) % transferServices.size } }
    val (name, color) = transferServices[i]
    val accent by androidx.compose.animation.animateColorAsState(color, androidx.compose.animation.core.tween(600), label = "tb")
    val sweep = liveFloat(
        -0.4f, 1.4f, androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(2000, easing = androidx.compose.animation.core.LinearEasing)), "sw")
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(accent.copy(alpha = 0.55f), LocalVibes.current.card)))
            .bouncy(onClick)
    ) {
        // the light bar crossing the card
        Box(Modifier.matchParentSize().drawWithContent {
            drawContent()
            val x = size.width * sweep
            drawRect(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.35f), Color.Transparent),
                    start = androidx.compose.ui.geometry.Offset(x - 140f, 0f), end = androidx.compose.ui.geometry.Offset(x + 140f, size.height)
                )
            )
        })
        Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("⇄", fontSize = 28.sp, color = Color.White)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Trasferisci playlist da", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
                androidx.compose.animation.AnimatedContent(name, transitionSpec = {
                    (androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn())
                        .togetherWith(androidx.compose.animation.slideOutVertically { -it } + androidx.compose.animation.fadeOut())
                }, label = "svc") { n ->
                    // one line always ("Apple Music" used to wrap): shrink the longer names a bit
                    Text(n, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, softWrap = false,
                        fontSize = if (n.length > 9) 21.sp else MaterialTheme.typography.headlineSmall.fontSize,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
                }
            }
            Text("›", fontSize = 34.sp, color = Color.White)
        }
    }
}


/** Every downloaded song: plays with no connection. */
@Composable
fun DownloadsScreen() {
    val app = LocalApp.current
    val entries by dev.brahmkshatriya.echo.vibes.music.VibesOffline.entries.collectAsState()
    val songs = entries.values.sortedByDescending { it.at }.map { it.song }
    val playing = nowPlayingKey()
    var clearing by remember { mutableStateOf(false) }
    GradientBackground(tint = Color(0xFF0E7A3A)) {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                CollectionHeader(
                    "Scaricati", "${songs.size} brani · ${formatBytes(entries.values.sumOf { it.size })} · ascoltabili senza internet",
                    art = {
                        Box(Modifier.size(220.dp).clip(RoundedCornerShape(8.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF0E7A3A), OfflineGreen))),
                            contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(80.dp)) }
                    },
                    onPlay = { app.engine.playAll(songs) }, onShuffle = { app.engine.playAll(songs, shuffle = true) },
                    queue = songs,
                    actions = { if (songs.isNotEmpty()) IconButton(onClick = { clearing = true }) { Icon(Icons.Rounded.Delete, "Elimina tutti") } }
                )
            }
            if (songs.isEmpty()) item {
                EmptyState("⬇️", "Nessun download", "Apri una playlist e tocca la freccia: i brani restano sul telefono e li ascolti anche offline.")
            }
            itemsIndexed(songs, key = { _, s -> s.key }) { i, s ->
                SongRow(s, onClick = { app.engine.playAll(songs, i) }, playing = playing == s.key,
                    onMore = { app.nav.share = ShareItem.Song(s) }, modifier = Modifier.enter(i),
                    trailing = {
                        IconButton(onClick = { dev.brahmkshatriya.echo.vibes.music.VibesOffline.remove(listOf(s)) }) {
                            Icon(Icons.Rounded.Remove, "Rimuovi download", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    })
            }
        }
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("Eliminare tutti i download?") },
        text = { Text("Liberi ${formatBytes(entries.values.sumOf { it.size })}. Le playlist restano, solo non più offline.") },
        confirmButton = { TextButton(onClick = { clearing = false; dev.brahmkshatriya.echo.vibes.music.VibesOffline.removeAll() }) { Text("Elimina") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Annulla") } }
    )
}
