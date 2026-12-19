package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.backend.WeekSummary
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

private val monthColors = listOf(
    0xFFB84DFF to 0xFF1A0B2E, 0xFFFF2E97 to 0xFF2A0716, 0xFF1DB954 to 0xFF05210F, 0xFFFF8A2B to 0xFF2B1203,
)

private fun YearMonth.label() = month.getDisplayName(TextStyle.FULL, Locale.ITALIAN)
private fun YearMonth.title() = label().replaceFirstChar { it.uppercase() } + " $year"

@Composable
private fun MonthCard(m: YearMonth, title: String, subtitle: String, modifier: Modifier) {
    val nav = LocalApp.current.nav
    val (a, b) = monthColors[m.monthValue % monthColors.size]
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Color(a), Color(b))))
        .bouncy({ nav.open(Route.MonthWrapped(m.toString())) }).padding(18.dp)) {
        Text(title, color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Text(subtitle, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Home, 1st to 7th of the month: the mini Wrapped of the month just finished (if there is music in it). */
@Composable
fun MonthWrappedHomeCard(modifier: Modifier = Modifier) {
    val listens by VibesGraph.listens.listens.collectAsState()
    val today = LocalDate.now()
    if (today.dayOfMonth > 7) return
    val last = YearMonth.from(today).minusMonths(1)
    val ready = remember(listens.size, last) { last in VibesGraph.listens.finishedMonths() }
    if (ready) MonthCard(last, "Il tuo ${last.label()} in musica", "Il mini Wrapped del mese è pronto: aprilo.", modifier.fillMaxWidth())
}

/** Stats: every finished month keeps its mini Wrapped. */
@Composable
fun MonthWrappedShelf(months: List<YearMonth>) {
    Column {
        SectionTitle("Mini Wrapped")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(months.size) { i -> MonthCard(months[i], months[i].title(), "Brani, minuti e artisti", Modifier.width(220.dp)) }
        }
    }
}

private fun times(n: Int) = "${fmtInt(n)} ${if (n == 1) "volta" else "volte"}"

private fun monthShareText(m: YearMonth, w: WeekSummary) = buildString {
    append("🎧 Il mio ${m.label()} su Vibes\n${fmtInt(w.minutes)} minuti di musica\n")
    w.songs.take(3).forEachIndexed { i, s -> append("${i + 1}. ${s.song.title} – ${s.song.artist} (${times(s.plays)})\n") }
    w.artists.firstOrNull()?.let { append("Artista del mese: ${it.name} (${fmtInt(it.minutes)} min)\n") }
}

/** The mini Wrapped: minutes, most played songs (how many times), artists with their minutes. */
@Composable
fun MonthWrappedScreen(month: String) {
    val nav = LocalApp.current.nav
    val context = LocalContext.current
    val m = remember(month) { runCatching { YearMonth.parse(month) }.getOrDefault(YearMonth.now().minusMonths(1)) }
    var data by remember(month) { mutableStateOf<WeekSummary?>(null) }
    var failed by remember(month) { mutableStateOf(false) }
    LaunchedEffect(month) {
        runCatching { VibesGraph.listens.summary(m) }.onSuccess { data = it }.onFailure { failed = true }
    }
    val w = data
    if (w == null || w.plays == 0) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(), contentAlignment = Alignment.Center) {
            if (w == null && !failed) CircularProgressIndicator()
            else EmptyState("🎧", "Niente da mostrare per ${m.label()}", "In questo mese non risultano ascolti.") {
                BigButton("Indietro", { nav.back() }, Modifier.width(200.dp))
            }
        }
        return
    }

    val slides = if (w.artists.isEmpty()) 2 else 3
    var page by remember { mutableIntStateOf(0) }
    val progress = remember(page) { Animatable(0f) }   // every slide starts its own bar
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(page, paused) {
        if (paused || page == slides - 1) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * 8000).toInt().coerceAtLeast(1), easing = LinearEasing))
        page++
    }
    val (a, b) = monthColors[(m.monthValue + page) % monthColors.size]
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(a), Color(b))))
        .pointerInput(slides) {
            detectTapGestures(
                onTap = { o -> if (o.x < size.width / 3) { if (page > 0) page-- } else if (page < slides - 1) page++ },
                onPress = { paused = true; tryAwaitRelease(); paused = false },
            )
        }) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(slides) { i ->
                    Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
                        val f = when { i < page || (i == page && page == slides - 1) -> 1f; i == page -> progress.value; else -> 0f }
                        Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Color.White))
                    }
                }
            }
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Mini Wrapped · ${m.title()}", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = { nav.back() }) { Icon(Icons.Rounded.Close, "Chiudi", tint = Color.White) }
            }
            AnimatedContent(page, transitionSpec = { (fadeIn(tween(400)) + scaleIn(initialScale = 0.94f)) togetherWith fadeOut(tween(200)) },
                label = "month", modifier = Modifier.weight(1f).fillMaxWidth()) { p ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        when (p) {
                            0 -> {
                                Heading("Il tuo ${m.label()} in musica")
                                Text(fmtInt(w.minutes), fontSize = 84.sp, lineHeight = 92.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1)
                                Text("minuti ascoltati", style = MaterialTheme.typography.titleLarge, color = Color.White)
                            }
                            1 -> {
                                Heading("I tuoi brani più ascoltati")
                                w.songs.take(5).forEachIndexed { i, s ->
                                    Ranked(i, s.song.cover, s.song.title, s.song.artist, times(s.plays), round = false)
                                }
                            }
                            else -> {
                                Heading("I tuoi artisti")
                                w.artists.take(5).forEachIndexed { i, ar ->
                                    Ranked(i, ar.image, ar.name, null, "${fmtInt(ar.minutes)} min", round = true)
                                }
                            }
                        }
                        if (p == slides - 1) BigButton("Condividi", { shareToApps(context, monthShareText(m, w)) },
                            Modifier.padding(top = 24.dp).width(220.dp), container = Color.White, content = Color.Black)
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall, color = Color.White,
    textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 18.dp))

@Composable
private fun Ranked(i: Int, image: String?, title: String, subtitle: String?, value: String, round: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).enter(i), verticalAlignment = Alignment.CenterVertically) {
        Text("${i + 1}", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.width(34.dp))
        Cover(image, Modifier.size(54.dp), if (round) CircleShape else RoundedCornerShape(8.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 10.dp))
    }
}
