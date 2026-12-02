package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.music.WrappedBuilder
import dev.brahmkshatriya.echo.vibes.music.WrappedData
import dev.brahmkshatriya.echo.vibes.music.WrappedRequest
import dev.brahmkshatriya.echo.vibes.music.WrappedSchedule
import dev.brahmkshatriya.echo.vibes.music.WrappedWeb
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * VIBES WRAPPED — "Frequenze".
 *
 * The film itself is a canvas page (assets/wrapped/index.html): one continuous, always-moving piece
 * the user scrubs with a finger, with minigames, the user's own songs under every scene and the
 * music videos. Which scenes it plays depends on how the user listens (marathons, loops, explorers,
 * one-artist fans, a different obsession every month…), so no two Wrapped are the same.
 * Here: the data (built on the device, from the synced listening history and the server's
 * aggregates), the loading screen and what the film asks the app to do.
 * Phone: WebView. PC: a window of the browser, fed by a tiny local server.
 */

/** Opens / closes the Wrapped over everything (phone: AppRoot, PC: the shell). */
object WrappedState {
    var request by mutableStateOf<WrappedRequest?>(null)
    /** UI tests on PC (no listening history): a demo year instead of the account's data. */
    var demo: (suspend () -> WrappedData)? = null
    fun open(r: WrappedRequest) { request = r }
    fun close() { request = null }
}

@Composable
fun WrappedHost() {
    val r = WrappedState.request ?: return
    WrappedScreen(r) { WrappedState.close() }
}

private val White = Color.White
private val Soft = Color.White.copy(alpha = 0.72f)
private val dayYearFmt = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)

@Composable
fun WrappedScreen(req: WrappedRequest, onClose: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    var data by remember(req) { mutableStateOf<WrappedData?>(null) }
    var payload by remember(req) { mutableStateOf<String?>(null) }
    var failed by remember(req) { mutableStateOf(false) }
    var attempt by remember(req) { mutableStateOf(0) }
    // the film says "ready" on its first drawn frame; if it never does, the user gets a way out and we get the reason
    var filmReady by remember(req, attempt) { mutableStateOf(false) }
    val filmErrors = remember(req, attempt) { mutableListOf<String>() }
    var diag by remember(req) { mutableStateOf("") }
    var live by remember(req, attempt) { mutableStateOf("") }   // admin preview: what the film reports, on screen
    LaunchedEffect(req, attempt) {
        failed = false
        runCatching {
            val d = WrappedState.demo?.invoke() ?: WrappedBuilder.build(req)
            data = d
            if (!d.isEmpty) payload = WrappedWeb.payload(d)
        }.onFailure {
            dev.brahmkshatriya.echo.vibes.diag.ErrorReporter.report("wrapped", "build: ${it.message}", it)
            failed = true
        }
    }
    LaunchedEffect(payload, attempt) {
        if (payload == null) return@LaunchedEffect
        kotlinx.coroutines.delay(12_000)
        if (!filmReady) {
            diag = filmErrors.joinToString("\n").ifBlank { "la pagina non ha risposto" }
            dev.brahmkshatriya.echo.vibes.diag.ErrorReporter.report("wrapped", "il film non parte: " + diag.replace("\n", " || "))
            failed = true
        }
    }
    // the film brings its own soundtrack
    DisposableEffect(Unit) { runCatching { app.engine.pause() }; onDispose { } }
    androidx.activity.compose.BackHandler { onClose() }

    fun action(name: String, arg: String) {
        when (name) {
            "close" -> onClose()
            "ready" -> { filmReady = true; live = (live + "\nready").trim(); dev.brahmkshatriya.echo.vibes.diag.ErrorReporter.report("wrapped", "diag: ready") }
            "diag" -> {
                if (filmErrors.size < 10) filmErrors += arg
                live = (live + "\n" + arg).lines().takeLast(4).joinToString("\n").trim()
                dev.brahmkshatriya.echo.vibes.diag.ErrorReporter.report("wrapped", "diag: " + arg.take(900))
            }
            "error" -> {
                if (filmErrors.size < 10) filmErrors += arg
                dev.brahmkshatriya.echo.vibes.diag.ErrorReporter.report("wrapped", arg.take(900))
            }
            "share" -> runCatching { shareToApps(context, arg) }
            "save" -> data?.let { d ->
                runCatching {
                    VibesGraph.library.createPlaylist(
                        "Il mio ${d.year} su Vibes", "⚡", "#C2187A",
                        d.topSongs.take(30).map { it.song }, cover = d.topSongs.firstOrNull()?.song?.cover,
                    )
                }
            }
            "chat" -> { onClose(); if (arg.isNotBlank()) app.nav.openOn(Route.Friends, Route.Chat(arg)) }
            "friends" -> { onClose(); app.nav.open(Route.AddFriend) }
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            // nothing under the film gets touches
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
    ) {
        val d = data
        val p = payload
        when {
            failed -> Center {
                Text("Il segnale si è perso", color = White, fontWeight = FontWeight.Black, fontSize = 26.sp, textAlign = TextAlign.Center)
                Text("Non riesco a preparare il tuo Wrapped adesso. Controlla la connessione e riprova.", color = Soft, fontSize = 15.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
                if (diag.isNotBlank()) Text(diag, color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp))
                BigButton("Riprova", { payload = null; data = null; diag = ""; attempt++ }, Modifier.padding(top = 24.dp).width(200.dp), container = White, content = Color.Black)
                BigButton("Chiudi", onClose, Modifier.padding(top = 10.dp).width(200.dp), container = Color.White.copy(alpha = 0.14f), content = White)
            }
            d != null && d.isEmpty -> Center {
                Text("🤫", fontSize = 64.sp)
                Text("Ancora silenzio", color = White, fontWeight = FontWeight.Black, fontSize = 28.sp, modifier = Modifier.padding(top = 10.dp))
                Text("Nel periodo del Wrapped non risulta nessun ascolto su questo account. Fai partire qualche canzone: il tuo anno si scrive da solo.",
                    color = Soft, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
                BigButton("Chiudi", onClose, Modifier.padding(top = 24.dp).width(200.dp), container = White, content = Color.Black)
            }
            p != null -> {
                WrappedWebView(p, ::action)
                if (req.preview && live.isNotBlank()) Text(live, color = Color(0xFF7CFFB2), fontSize = 10.sp, lineHeight = 12.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 10.dp, bottom = 40.dp)
                        .background(Color.Black.copy(alpha = 0.6f)).padding(6.dp))
            }
            else -> Center {
                BreathingMark(Modifier.size(120.dp))
                Text("Sto sintonizzando il tuo anno…", color = Soft, fontSize = 15.sp, modifier = Modifier.padding(top = 28.dp))
            }
        }
    }
}

@Composable
private fun Center(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

/** The Vibes mark, its five bars moving like a meter while the year is being prepared. */
@Composable
private fun BreathingMark(modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "mark").animateFloat(0f, 1f,
        infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "t")
    Box(modifier.clip(RoundedCornerShape(28)).background(Brush.linearGradient(listOf(Color(0xFF862BE2), Color(0xFFC2187A), Color(0xFFF55C46)))),
        contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(0.62f, 0.46f, 0.3f, 0.46f, 0.62f).forEachIndexed { i, h ->
                val k = 0.55f + 0.45f * kotlin.math.abs(kotlin.math.sin((t * 2 + i * 0.18f) * Math.PI.toFloat()))
                Box(Modifier.size(width = 10.dp, height = (80 * h).dp).graphicsLayer {
                    scaleY = k; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                }.clip(RoundedCornerShape(5.dp)).background(Color.White))
            }
        }
    }
}

/** Users' entry: a card that opens the Wrapped (Stats). */
@Composable
fun WrappedEntryCard(modifier: Modifier = Modifier) {
    val n = WrappedSchedule.latestEdition()
    if (n == 0) return
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF862BE2), Color(0xFFC2187A), Color(0xFFF55C46))))
        .clickable { WrappedState.open(WrappedRequest(n, preview = false)) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BreathingMark(Modifier.size(56.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text("Il tuo Vibes Wrapped ${WrappedSchedule.yearOf(n)} è uscito", color = White, fontWeight = FontWeight.Black, fontSize = 17.sp)
            Text("Il tuo anno in musica, da guardare e da giocare.", color = Soft, fontSize = 13.sp)
        }
    }
}

/** When the next one comes out, for the admin row. */
fun wrappedCountdown(): String {
    val n = WrappedSchedule.nextEdition()
    val d = WrappedSchedule.dropDate(n)
    val days = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), d)
    return "Esce per tutti il ${d.format(dayYearFmt)} (tra $days giorni)"
}
