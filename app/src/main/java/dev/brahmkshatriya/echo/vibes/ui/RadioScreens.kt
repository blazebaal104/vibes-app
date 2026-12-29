package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.music.ArtistRadio
import dev.brahmkshatriya.echo.vibes.music.DeezerAuth
import dev.brahmkshatriya.echo.vibes.music.Mood
import dev.brahmkshatriya.echo.vibes.music.RadioArtist
import dev.brahmkshatriya.echo.vibes.music.SongMoods
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The two ways to start a radio, side by side (Library, and Home on the PC). */
@Composable
fun RadioTiles(modifier: Modifier = Modifier) {
    val nav = LocalApp.current.nav
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RadioTile("📻", "Crea una radio", "Dai tuoi artisti", Color(0xFF0D73EC), Color(0xFF7B2FF7), Modifier.weight(1f)) { nav.open(Route.ArtistRadio) }
        RadioTile("🎭", "Scegli il tuo mood", "Radio della community", Color(0xFFFF5F6D), Color(0xFFF59B23), Modifier.weight(1f)) { nav.open(Route.MoodRadio) }
    }
}

@Composable
private fun RadioTile(emoji: String, title: String, sub: String, a: Color, b: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(a, b))).bouncy(onClick).padding(14.dp)) {
        Text(emoji, fontSize = 24.sp)
        Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(sub, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RadioTopBar(title: String) {
    val nav = LocalApp.current.nav
    Row(Modifier.statusBarsPadding().padding(4.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Indietro") }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
    }
}

// =====================================================================================  artist radio

private const val MAX_ARTISTS = 10
private val varietyLabels = listOf("Solo loro", "Poca", "Media", "Tanta", "Massima")
private val varietyHints = listOf(
    "Solo brani degli artisti che hai scelto", "Quasi solo loro, con qualche artista simile", "Un po' loro e un po' artisti simili",
    "Più artisti simili che scelti", "Soprattutto artisti nuovi, vicini ai tuoi")

/** Pick artists, choose how much variety, and it plays: like YouTube Music's "create a radio". */
@Composable
fun ArtistRadioScreen() {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val radios = VibesGraph.artistRadios
    val chosen = remember { mutableStateListOf<RadioArtist>() }
    var variety by remember { mutableFloatStateOf(2f) }
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<RadioArtist>?>(null) }
    var suggested by remember { mutableStateOf<List<RadioArtist>>(emptyList()) }
    var recent by remember { mutableStateOf(radios.recent()) }
    var loading by remember { mutableStateOf(false) }
    val followed by app.library.artists.collectAsState()

    LaunchedEffect(followed.size) {
        val mine = followed.map { RadioArtist(it.id, it.name, it.picture) }
        suggested = mine
        if (mine.size < 12) suggested = (mine + runCatching { VibesGraph.deezer.chartArtists(24) }.getOrDefault(emptyList())
            .map { RadioArtist(it.id, it.name, it.picture) }).distinctBy { it.id }
    }
    LaunchedEffect(q) {
        results = null
        if (q.isBlank()) return@LaunchedEffect
        delay(300)
        results = runCatching { VibesGraph.deezer.searchArtists(q, 15) }.getOrDefault(emptyList()).map { RadioArtist(it.id, it.name, it.picture) }
    }

    fun toggle(a: RadioArtist) {
        if (chosen.any { it.id == a.id }) chosen.removeAll { it.id == a.id }
        else if (chosen.size >= MAX_ARTISTS) app.nav.toast("Al massimo $MAX_ARTISTS artisti")
        else { chosen += a; q = "" }
    }
    fun start(r: ArtistRadio) {
        if (loading) return
        loading = true
        scope.launch {
            val songs = runCatching { radios.build(r) }.getOrDefault(emptyList())
            loading = false
            if (songs.isEmpty()) { app.nav.toast("Non trovo brani: controlla la connessione"); return@launch }
            radios.remember(r); recent = radios.recent()
            app.engine.playAll(songs)
            if (DeezerAuth.loggedIn != false) app.nav.toast("📻 Radio: ${r.title}") // else: "Collega Deezer" is on screen
        }
    }

    GradientBackground(tint = Color(0xFF3B2A9E)) {
        LazyColumn(Modifier.imePadding(), contentPadding = ScreenPadding) {
            item {
                RadioTopBar("Crea una radio")
                Text("Scegli uno o più artisti: ti faccio una radio con i loro brani, in ordine sempre diverso.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
            }
            if (chosen.isNotEmpty()) item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(chosen, key = { it.id }) { a -> ArtistBubble(a, true) { toggle(a) } }
                }
                SliderRow("Varietà", varietyLabels[variety.toInt()], variety, 0f..4f, steps = 3, subtitle = varietyHints[variety.toInt()], onChange = { variety = kotlin.math.round(it) })
                BigButton("Avvia la radio", { start(ArtistRadio(chosen.toList(), variety.toInt())) }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), loading = loading)
            }
            item { SearchField(q, { q = it }, "Cerca un artista", Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (q.isNotBlank()) {
                val r = results
                if (r == null) item { Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                else if (r.isEmpty()) item { EmptyState("🔎", "Nessun artista trovato", "Prova a scrivere il nome in un altro modo.") }
                else artistGrid(r, chosen, ::toggle)
            } else {
                if (recent.isNotEmpty()) {
                    item { SectionTitle("Le tue radio") }
                    items(recent, key = { r -> "r" + r.artists.joinToString { it.id.toString() } }) { r ->
                        Row(Modifier.fillMaxWidth().bouncy({ start(r) }).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(r.artists.firstOrNull()?.picture, Modifier.size(52.dp), CircleShape)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(r.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Varietà: ${varietyLabels[r.variety.coerceIn(0, 4)].lowercase()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.PlayArrow, "Avvia")
                            IconButton(onClick = { radios.forget(r); recent = radios.recent() }) { Icon(Icons.Rounded.Close, "Togli", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                if (suggested.isNotEmpty()) item { SectionTitle(if (followed.isNotEmpty()) "Artisti per te" else "Artisti popolari") }
                artistGrid(suggested, chosen, ::toggle)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.artistGrid(list: List<RadioArtist>, chosen: List<RadioArtist>, onClick: (RadioArtist) -> Unit) {
    items(list.chunked(4)) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            row.forEach { a ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { ArtistBubble(a, chosen.any { it.id == a.id }) { onClick(a) } }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun ArtistBubble(a: RadioArtist, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(76.dp).bouncy(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Cover(a.picture, Modifier.size(70.dp).then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier), CircleShape)
            if (selected) Icon(Icons.Rounded.CheckCircle, "Scelto", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp).clip(CircleShape).background(Color.White))
        }
        Text(a.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    }
}

// =====================================================================================  mood

@Composable
fun MoodRadioScreen() {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var counts by remember { mutableStateOf<Map<Mood, SongMoods.Count>>(emptyMap()) }
    var onlyMine by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf<Mood?>(null) }
    // reopened after tagging a song: the numbers are fresh
    LaunchedEffect(app.nav.moodFor == null) { runCatching { VibesGraph.moods.counts() }.onSuccess { counts = it } }

    fun start(m: Mood) {
        if (loading != null) return
        loading = m
        scope.launch {
            val r = runCatching { VibesGraph.moods.radio(m, onlyMine) }
            loading = null
            val radio = r.getOrElse { app.nav.toast("Non riesco a caricare la radio: controlla la connessione"); return@launch }
            when {
                radio.songs.isEmpty() && onlyMine -> app.nav.toast("Non hai ancora scelto brani con il mood ${m.label}")
                radio.songs.isEmpty() -> app.nav.toast("Ancora nessun brano per questo mood")
                else -> { app.engine.playAll(radio.songs); if (DeezerAuth.loggedIn != false) app.nav.toast("${m.emoji} Radio ${m.label}") }
            }
        }
    }

    GradientBackground(tint = Color(0xFF8A2F4F)) {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                RadioTopBar("Scegli il tuo mood")
                Text("Parte una radio con i brani a cui la community, e tu, avete dato quel mood. Per aggiungerne uno: ⋮ su un brano, poi \"Che mood ti dà?\".",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Community e miei", !onlyMine, { onlyMine = false }); Pill("Solo miei", onlyMine, { onlyMine = true })
                }
            }
            items(Mood.entries.chunked(2)) { row ->
                Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { m ->
                        val n = counts[m]?.let { if (onlyMine) it.mine else it.songs } ?: 0
                        Row(Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(Color(m.colors.first), Color(m.colors.second)))).bouncy({ start(m) }).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(m.label, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (n == 1) "1 brano" else "$n brani", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
                            }
                            if (loading == m) CircularProgressIndicator(Modifier.size(26.dp), color = Color.White, strokeWidth = 2.5.dp) else Text(m.emoji, fontSize = 28.sp)
                        }
                    }
                }
            }
            if (!onlyMine) item {
                Text("Finché un mood ha pochi brani, la radio continua con una playlist di Deezer dello stesso mood.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
        }
    }
}

/** "Che mood ti dà?": tap one or more; saved at once. */
@Composable
fun MoodSheet(song: SongRef, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var mine by remember { mutableStateOf<Set<Mood>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(song.key) { runCatching { VibesGraph.moods.mine(song) }.onSuccess { mine = it }.onFailure { failed = true } }
    VibesSheet(onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(song.cover, Modifier.size(52.dp))
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Che mood ti dà?", style = MaterialTheme.typography.titleLarge)
                    Text("${song.title} · ${song.artist}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(14.dp))
            val sel = mine
            if (failed) Text("Non riesco a caricare i mood: controlla la connessione.", color = MaterialTheme.colorScheme.error)
            else if (sel == null) Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else Mood.entries.chunked(2).forEach { row ->
                Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { m ->
                        val on = m in sel
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .background(if (on) Color(m.colors.first) else LocalVibes.current.cardHigh)
                            .bouncy({
                                mine = if (on) sel - m else sel + m
                                scope.launch {
                                    runCatching { VibesGraph.moods.set(song, m, !on) }.onFailure {
                                        // back to what the server has
                                        mine = mine?.let { cur -> if (on) cur + m else cur - m }
                                        app.nav.toast(it.message ?: "Mood non salvato")
                                    }
                                }
                            }).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(m.emoji, fontSize = 20.sp)
                            Text(m.label, style = MaterialTheme.typography.titleSmall, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).weight(1f))
                            if (on) Icon(Icons.Rounded.CheckCircle, "Scelto", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            Text("Gli altri vedono solo quante persone hanno scelto un mood, non chi.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 10.dp))
            BigButton("Fatto", onDismiss, Modifier.fillMaxWidth())
        }
    }
}
