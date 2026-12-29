package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.material.icons.rounded.Download

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.vibes.backend.SharedPlaylist
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.music.MusicEngine
import kotlinx.coroutines.launch

/** The Vibes website: shared links open there (and from there in the app, or the download page). */
const val VIBES_SITE = "https://blazebaal104.github.io/vibes-site/"

private fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")

/**
 * A link to a song that opens VIBES, not Deezer: a page on the Vibes site with cover, title and a
 * preview, an "Apri in Vibes" button (straight into the app if installed) and the download otherwise.
 */
fun songLink(song: SongRef): String? = when {
    dev.brahmkshatriya.echo.vibes.music.VibesUploads.isUpload(song.id) ->
        VIBES_SITE + "s.html?u=" + enc(song.id.removePrefix(dev.brahmkshatriya.echo.vibes.music.VibesUploads.PREFIX)) +
            "&t=" + enc(song.title) + "&a=" + enc(song.artist) + (song.cover?.let { "&c=" + enc(it) } ?: "")
    song.ext == MusicEngine.DEEZER && song.id.isNotEmpty() && song.id.all(Char::isDigit) ->
        VIBES_SITE + "s.html?d=" + song.id + "&t=" + enc(song.title) + "&a=" + enc(song.artist)
    else -> null
}

fun playlistLink(id: String, name: String) = VIBES_SITE + "s.html?p=" + enc(id) + "&t=" + enc(name)
fun inviteLink(code: String) = VIBES_SITE + "s.html?i=" + enc(code)

fun externalText(song: SongRef): String {
    val web = songLink(song)?.let { "\n$it" } ?: ""
    return "🎧 Ascolta \"${song.title}\" di ${song.artist} su Vibes$web"
}

fun shareToApps(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
    context.startActivity(Intent.createChooser(send, "Condividi con…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText("Vibes", text))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(item: ShareItem, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val friends by app.social.friends.collectAsState()
    val selected = remember { mutableStateListOf<String>() }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    val title: String; val subtitle: String; val cover: String?
    when (item) {
        is ShareItem.Song -> { title = item.song.title; subtitle = item.song.artist; cover = item.song.cover }
        is ShareItem.Playlist -> { title = item.playlist.name; subtitle = "Playlist · ${item.playlist.songs.size} brani"; cover = item.playlist.songs.firstOrNull()?.cover }
    }

    VibesSheet(onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(cover, Modifier.size(56.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            Text("Invia a un amico", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 10.dp))
            if (friends.isEmpty()) Text(
                "Non hai ancora amici su Vibes. Aggiungili dalla scheda Amici con il tuo codice invito.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) else LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(friends, key = { it.id }) { f ->
                    val sel = f.id in selected
                    val s by animateFloatAsState(if (sel) 0.9f else 1f, label = "sel")
                    Column(
                        Modifier.width(68.dp).bouncy({ if (sel) selected.remove(f.id) else selected.add(f.id) }),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box {
                            Avatar(f, 60.dp, Modifier.scale(s).then(
                                if (sel) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier))
                            if (sel) Box(
                                Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp)) }
                        }
                        Text(f.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (selected.isNotEmpty()) Column(Modifier.padding(16.dp)) {
                VibesField(note, { note = it.take(300) }, "Aggiungi un messaggio (facoltativo)")
                Spacer(Modifier.height(10.dp))
                BigButton(
                    "Invia" + if (selected.size > 1) " a ${selected.size} amici" else "",
                    loading = sending, modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        sending = true
                        scope.launch {
                            val result = runCatching {
                                when (item) {
                                    is ShareItem.Song -> selected.forEach { app.social.sendSong(it, item.song, note) }
                                    is ShareItem.Playlist -> {
                                        // shared with friends = a playlist you edit together from now on
                                        val collab = dev.brahmkshatriya.echo.vibes.VibesGraph.collab
                                        val cid = collab.ensure(item.playlist)
                                        val snap = app.social.publishPlaylist(SharedPlaylist(name = item.playlist.name, tracks = item.playlist.songs))
                                        selected.forEach {
                                            // the invite to edit it together must never block sending it
                                            runCatching { collab.invite(cid, it) }
                                            app.social.sendPlaylist(it, snap, note, cid)
                                        }
                                    }
                                }
                            }
                            sending = false
                            result.onSuccess { app.nav.toast("Inviato ✓"); onDismiss() }
                                .onFailure { app.nav.toast(it.message ?: "Invio non riuscito") }
                        }
                    }
                )
            }

            Text("Altre opzioni", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 4.dp))
            when (item) {
                is ShareItem.Song -> {
                    ShareOption(Icons.Rounded.SkipNext, "Riproduci dopo") {
                        onDismiss(); app.engine.enqueue(listOf(item.song), next = true)?.let { app.nav.toast(it) }
                    }
                    ShareOption(Icons.AutoMirrored.Rounded.QueueMusic, "Aggiungi alla coda") {
                        onDismiss(); app.engine.enqueue(listOf(item.song), next = false)?.let { app.nav.toast(it) }
                    }
                    if (!dev.brahmkshatriya.echo.vibes.music.VibesUploads.isUpload(item.song.id))
                        ShareOption(Icons.Rounded.Mood, "Che mood ti dà?") { onDismiss(); app.nav.moodFor = item.song }
                    ShareOption(Icons.Rounded.AddCircle, "Aggiungi alla tua storia") { onDismiss(); app.nav.open(Route.NewStory(item.song)) }
                    ShareOption(Icons.Rounded.PlaylistAdd, "Aggiungi a playlist") { onDismiss(); app.nav.addToPlaylist = item.song }
                    val offline = dev.brahmkshatriya.echo.vibes.music.VibesOffline
                    val downloaded = offline.entries.collectAsState().value.containsKey(item.song.key)
                    ShareOption(Icons.Rounded.Download, if (downloaded) "Rimuovi dai download" else "Scarica per ascoltarlo offline") {
                        onDismiss()
                        if (downloaded) { offline.remove(listOf(item.song)); app.nav.toast("Download rimosso") }
                        else { offline.download(listOf(item.song)); app.nav.toast("Scarico \"${item.song.title}\"") }
                    }
                    ShareOption(Icons.Rounded.Share, "Condividi su altre app") { shareToApps(context, externalText(item.song)) }
                    ShareOption(Icons.Rounded.ContentCopy, "Copia link") {
                        copyText(context, externalText(item.song)); app.nav.toast("Link copiato")
                    }
                }
                is ShareItem.Playlist -> {
                    if (item.playlist.songs.isNotEmpty()) {
                        ShareOption(Icons.Rounded.SkipNext, "Riproduci dopo il brano attuale") {
                            onDismiss(); app.engine.enqueue(item.playlist.songs, next = true)?.let { app.nav.toast(it) }
                        }
                        ShareOption(Icons.AutoMirrored.Rounded.QueueMusic, "Aggiungi alla coda") {
                            onDismiss(); app.engine.enqueue(item.playlist.songs, next = false)?.let { app.nav.toast(it) }
                        }
                    }
                    ShareOption(Icons.Rounded.Share, "Condividi su altre app") {
                        scope.launch {
                            runCatching { app.social.publishPlaylist(SharedPlaylist(name = item.playlist.name, tracks = item.playlist.songs)) }
                                .onSuccess {
                                    shareToApps(context, "🎶 Ti ho condiviso la playlist \"${it.name}\" su Vibes:\n${playlistLink(it.id, it.name)}")
                                }.onFailure { app.nav.toast(it.message ?: "Errore") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareOption(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().bouncy(onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(LocalVibes.current.cardHigh), contentAlignment = Alignment.Center) { Icon(icon, null) }
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}
