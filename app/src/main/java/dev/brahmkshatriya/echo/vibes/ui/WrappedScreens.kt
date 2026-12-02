package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.games.ClipPlayer
import dev.brahmkshatriya.echo.vibes.music.WrappedBuilder
import dev.brahmkshatriya.echo.vibes.music.WrappedData
import dev.brahmkshatriya.echo.vibes.music.WrappedRequest
import dev.brahmkshatriya.echo.vibes.music.WrappedSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * VIBES WRAPPED — "Il Vinile".
 *
 * Not a deck of stories that runs on a timer: the year is a record the user plays. One continuous
 * vertical scroll, every animation is tied to where the finger is (drag slowly and it unfolds
 * slowly, drag back and it rewinds), no tap-to-advance, no progress bars chasing you. The groove on
 * the right jumps to any track. Under it all, the previews of the user's own songs, cross-faded
 * chapter by chapter; the background is the user's own Vibes background tinted by the covers.
 */

/** Opens / closes the Wrapped over everything (phone: AppRoot, PC: the shell). */
object WrappedState {
    var request by mutableStateOf<WrappedRequest?>(null)
    /** UI tests on PC (no listening history): a demo record instead of the account's data. */
    var demo: (suspend () -> WrappedData)? = null
    fun open(r: WrappedRequest) { request = r }
    fun close() { request = null }
}

@Composable
fun WrappedHost() {
    val r = WrappedState.request ?: return
    WrappedScreen(r) { WrappedState.close() }
}

private enum class Ch(val label: String) {
    Intro("Lato A"), Ticket("Il biglietto"), Minutes("I minuti"), Clock("L'orologio"), Mixer("Il mixer"),
    Setlist("La scaletta"), Song("La canzone"), Festival("Il festival"), Headliner("L'headliner"),
    Equalizer("Il tuo anno"), Twin("Il gemello"), Sleeve("Il tuo disco"),
}

// ------------------------------------------------------------------------------------------ helpers

private val White = Color.White
private val Soft = Color.White.copy(alpha = 0.72f)
private fun Long.fmtN(): String = String.format(Locale.ITALY, "%,d", this)
private fun Int.fmtN(): String = toLong().fmtN()
private val dayFmt = DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)
private val dayYearFmt = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)
private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
private fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
private fun YearMonth.name() = month.getDisplayName(TextStyle.FULL, Locale.ITALIAN).replaceFirstChar { it.uppercase() }

@Composable
private fun Kicker(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), color = Soft, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
        textAlign = TextAlign.Center, modifier = modifier)

@Composable
private fun Headline(text: String, modifier: Modifier = Modifier, size: Int = 34) =
    Text(text, color = White, fontSize = size.sp, lineHeight = (size * 1.08).sp, fontWeight = FontWeight.Black,
        textAlign = TextAlign.Center, modifier = modifier)

@Composable
private fun Body(text: String, modifier: Modifier = Modifier, color: Color = Soft) =
    Text(text, color = color, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, modifier = modifier)

/** How "in view" a chapter is: 1 = centred, 0 = a full page away. Read inside graphicsLayer only. */
private fun enterOf(off: Float) = (1f - abs(off)).coerceIn(0f, 1f)

/** Fades and lifts in with the scroll (scrubbed by the finger, not by a timer). [delay] staggers. */
private fun Modifier.scrub(off: () -> Float, delay: Float = 0f, lift: Float = 60f): Modifier = graphicsLayer {
    val e = ((enterOf(off()) - delay) / (1f - delay).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
    alpha = e
    translationY = (1f - e) * lift * density * (if (off() < 0) 1f else -1f)
}

// ------------------------------------------------------------------------------------------ music

/** The previews of the user's own songs, cross-faded at every chapter. */
@Stable
private class WrappedMusic(private val clip: ClipPlayer, private val scope: CoroutineScope) {
    var muted by mutableStateOf(false)
    var now by mutableStateOf<SongRef?>(null)
    private var job: Job? = null
    private var vol = 0f
    private var level = 1f
    private val urls = HashMap<String, String?>()

    fun play(song: SongRef?) {
        if (song == null || song.key == now?.key) return
        now = song
        job?.cancel()
        job = scope.launch {
            val url = urls[song.key] ?: runCatching { VibesGraph.deezer.freshPreview(null, song) }.getOrNull().also { urls[song.key] = it }
            fade(0f)
            if (url == null) return@launch
            clip.load(url); clip.playFrom(0, 0f); vol = 0f
            fade(if (muted) 0f else level)
        }
    }

    private suspend fun fade(to: Float) {
        val from = vol
        for (i in 1..10) { vol = from + (to - from) * i / 10f; clip.setVolume(vol); delay(28) }
    }

    /** The mixer's fader of the soloed channel drives the real volume. */
    fun setLevel(l: Float) { level = l.coerceIn(0f, 1f); if (!muted) { vol = level; clip.setVolume(vol) } }
    fun resetLevel() = setLevel(1f)
    fun toggleMute() { muted = !muted; vol = if (muted) 0f else level; clip.setVolume(vol) }
}

// ------------------------------------------------------------------------------------------ screen

@Composable
fun WrappedScreen(req: WrappedRequest, onClose: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember(req) { mutableStateOf<WrappedData?>(null) }
    var failed by remember(req) { mutableStateOf(false) }
    LaunchedEffect(req) {
        runCatching { WrappedState.demo?.invoke() ?: WrappedBuilder.build(req) }.onSuccess { data = it }.onFailure { failed = true }
    }
    val clip = remember { ClipPlayer(context) }
    val music = remember { WrappedMusic(clip, scope) }
    DisposableEffect(Unit) { app.engine.pause(); onDispose { clip.release() } }
    androidx.activity.compose.BackHandler { onClose() }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            // nothing under the record gets touches
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
    ) {
        val d = data
        when {
            d == null && failed -> Center {
                Headline("Il disco si è inceppato", size = 26)
                Body("Non riesco a preparare il tuo Wrapped adesso. Riprova tra poco.", Modifier.padding(top = 10.dp))
                BigButton("Chiudi", onClose, Modifier.padding(top = 24.dp).width(200.dp), container = White, content = Color.Black)
            }
            d == null -> Center {
                SpinningRecord(Modifier.size(180.dp), label = null, spin = true)
                Body("Sto incidendo il tuo disco…", Modifier.padding(top = 26.dp))
            }
            d.isEmpty -> Center {
                Text("🤫", fontSize = 64.sp)
                Headline("Ancora silenzio", Modifier.padding(top = 10.dp), 28)
                Body("Nel periodo del Wrapped non risulta nessun ascolto su questo account. Fai partire qualche canzone: il disco si incide da solo.",
                    Modifier.padding(top = 10.dp))
                BigButton("Chiudi", onClose, Modifier.padding(top = 24.dp).width(200.dp), container = White, content = Color.Black)
            }
            else -> WrappedRecord(d, music, onClose)
        }
    }
}

@Composable
private fun Center(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

@Composable
private fun WrappedRecord(d: WrappedData, music: WrappedMusic, onClose: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val chapters = remember(d) {
        Ch.entries.filter { c ->
            when (c) {
                Ch.Ticket -> d.first != null
                Ch.Mixer -> d.genres.size >= 2
                Ch.Song, Ch.Setlist -> d.topSongs.isNotEmpty()
                Ch.Festival, Ch.Headliner -> d.topArtists.isNotEmpty()
                Ch.Equalizer -> d.months.isNotEmpty()
                Ch.Twin -> d.global != null
                else -> true
            }
        }
    }
    val pager = rememberPagerState { chapters.size }
    var dropped by remember { mutableStateOf(false) }
    val off = { page: Int -> (pager.currentPage - page) + pager.currentPageOffsetFraction }

    // music: each chapter has its song (interactive chapters change it themselves)
    val settled = chapters.getOrNull(pager.settledPage)
    LaunchedEffect(settled, dropped) {
        if (!dropped) return@LaunchedEffect
        music.resetLevel()
        music.play(when (settled) {
            Ch.Intro, Ch.Ticket -> d.first?.song
            Ch.Minutes -> d.topSongs.getOrNull(2)?.song ?: d.topSongs.firstOrNull()?.song
            Ch.Clock -> d.hours.indices.maxByOrNull { d.hours[it] }?.let { d.hourSongs[it] }
            Ch.Mixer -> d.genres.firstOrNull()?.song
            Ch.Setlist -> d.topSongs.getOrNull(1)?.song ?: d.topSongs.firstOrNull()?.song
            Ch.Song, Ch.Sleeve -> d.topSongs.firstOrNull()?.song
            Ch.Festival, Ch.Headliner -> d.topArtists.firstOrNull()?.topSong
            Ch.Equalizer -> d.months.maxByOrNull { it.ms }?.topSong
            Ch.Twin -> d.topSongs.getOrNull(3)?.song ?: d.topSongs.firstOrNull()?.song
            null -> null
        })
    }

    // the background follows the cover of what is on screen
    val tintUrl = when (settled) {
        Ch.Festival, Ch.Headliner -> d.topArtists.firstOrNull()?.picture
        else -> music.now?.cover
    }
    val accent = LocalVibes.current.accent
    var tintTarget by remember { mutableStateOf(accent) }
    LaunchedEffect(tintUrl) { CoverTint.of(tintUrl)?.let { tintTarget = it } }
    val tint by animateColorAsState(tintTarget, tween(1200), label = "tint")

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun go(i: Int) { scope.launch { pager.animateScrollToPage(i.coerceIn(0, chapters.size - 1)) } }

    Box(
        Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (ev.key) {
                Key.DirectionDown, Key.PageDown, Key.Spacebar -> { if (!dropped) dropped = true else go(pager.currentPage + 1); true }
                Key.DirectionUp, Key.PageUp -> { go(pager.currentPage - 1); true }
                Key.Escape -> { onClose(); true }
                else -> false
            }
        }
    ) {
        Backdrop(tint) { off(pager.currentPage) + pager.currentPage }
        VerticalPager(
            state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1,
            userScrollEnabled = dropped, key = { chapters[it].name },
        ) { page ->
            val o = { off(page) }
            val active = pager.settledPage == page
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 56.dp, bottom = 24.dp, end = 26.dp, start = 10.dp),
                contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 560.dp).fillMaxSize(), contentAlignment = Alignment.Center) {
                    when (chapters[page]) {
                        Ch.Intro -> IntroChapter(d, o, dropped) { dropped = true }
                        Ch.Ticket -> TicketChapter(d, o)
                        Ch.Minutes -> MinutesChapter(d, o, active)
                        Ch.Clock -> ClockChapter(d, o, active)
                        Ch.Mixer -> MixerChapter(d, o, active, music)
                        Ch.Setlist -> SetlistChapter(d, o, music)
                        Ch.Song -> SongChapter(d, o, active)
                        Ch.Festival -> FestivalChapter(d, o)
                        Ch.Headliner -> HeadlinerChapter(d, o, active)
                        Ch.Equalizer -> EqualizerChapter(d, o, active, music)
                        Ch.Twin -> TwinChapter(d, o) { id -> onClose(); app.nav.open(if (id != null) Route.Chat(id) else Route.AddFriend) }
                        Ch.Sleeve -> SleeveChapter(d, o) { go(0) }
                    }
                }
            }
        }

        // top bar
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Chiudi", tint = White) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("VIBES WRAPPED ${d.year}", color = White, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                if (d.preview) Text("anteprima admin · dati fino a oggi", color = Color(0xFFFFD43B), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { music.toggleMute() }) {
                Icon(if (music.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    if (music.muted) "Audio attivo" else "Silenzia", tint = White)
            }
        }

        // the groove: every track of the record, tap to jump
        AnimatedVisibility(dropped, Modifier.align(Alignment.CenterEnd), enter = fadeIn(), exit = fadeOut()) {
            Groove(chapters.size, { pager.currentPage + pager.currentPageOffsetFraction }) { go(it) }
        }

        // "now playing" pill: which of your songs is playing under this chapter
        val now = music.now
        AnimatedVisibility(dropped && now != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 6.dp),
            enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(now?.cover, Modifier.size(18.dp), CircleShape)
                Spacer(Modifier.width(6.dp))
                Text("${now?.title ?: ""} · ${now?.artist ?: ""}", color = Soft, fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp))
            }
        }
    }
}

/** The groove: a thin vertical line with one notch per track; the stylus shows where you are. */
@Composable
private fun Groove(count: Int, position: () -> Float, onJump: (Int) -> Unit) {
    val stepDp = 22.dp
    Box(Modifier.padding(end = 6.dp).width(22.dp).height(stepDp * count)) {
        Canvas(Modifier.fillMaxSize()) {
            val step = size.height / count
            drawLine(White.copy(alpha = 0.18f), Offset(size.width / 2, step / 2), Offset(size.width / 2, size.height - step / 2), 2.dp.toPx())
            for (i in 0 until count) drawCircle(White.copy(alpha = 0.45f), 2.5.dp.toPx(), Offset(size.width / 2, step / 2 + i * step))
            val y = step / 2 + position().coerceIn(0f, (count - 1).toFloat()) * step
            drawCircle(White, 5.dp.toPx(), Offset(size.width / 2, y))
        }
        Column(Modifier.fillMaxSize()) {
            repeat(count) { i ->
                Box(Modifier.fillMaxWidth().weight(1f).clickable(remember { MutableInteractionSource() }, indication = null) { onJump(i) })
            }
        }
    }
}

/** The user's own Vibes background (photo or theme colours), with slow light washing over it. */
@Composable
private fun Backdrop(tint: Color, scroll: () -> Float) {
    val v = LocalVibes.current
    val settings = LocalSettings.current
    val t = liveFloat(0f, 1f, infiniteRepeatable(tween(16_000, easing = LinearEasing)), "wrapped-bg")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(lerp(v.bgTop, Color.Black, 0.35f), Color.Black)))) {
        if (settings.background == "image") {
            val file = VibesGraph.prefs.backgroundFile
            val bmp = remember(file.lastModified()) { runCatching { android.graphics.BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull() }
            if (bmp != null) androidx.compose.foundation.Image(bmp, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(30.dp).graphicsLayer { alpha = 0.4f })
        }
        Canvas(Modifier.fillMaxSize()) {
            val s = scroll()
            val w = size.width; val h = size.height
            fun blob(c: Color, x: Float, y: Float, r: Float) =
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.55f), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
            val a = t * 2f * PI.toFloat()
            blob(tint, w * (0.25f + 0.12f * sin(a)), h * (0.22f + 0.08f * cos(a)) - s * h * 0.05f, w * 0.85f)
            blob(v.accent, w * (0.85f + 0.1f * cos(a * 1.3f)), h * (0.7f + 0.1f * sin(a)) - s * h * 0.03f, w * 0.75f)
            blob(lerp(tint, White, 0.25f), w * (0.5f + 0.2f * sin(a * 0.7f)), h * (1.05f - 0.06f * s % 1f), w * 0.6f)
            drawRect(Color.Black.copy(alpha = 0.25f))
        }
    }
}

/** A black record with grooves and a label; optionally a picture disc (cover printed on it). */
@Composable
private fun SpinningRecord(modifier: Modifier, label: Color? = Color(0xFFB84DFF), spin: Boolean, picture: String? = null,
                           extraRotation: () -> Float = { 0f }, labelContent: (@Composable () -> Unit)? = null) {
    val r = liveFloat(0f, 360f, infiniteRepeatable(tween(1800, easing = LinearEasing)), "rec", enabled = spin)
    Box(modifier.aspectRatio(1f).graphicsLayer { rotationZ = r + extraRotation() }, contentAlignment = Alignment.Center) {
        if (picture != null) Cover(picture, Modifier.fillMaxSize(), CircleShape)
        Canvas(Modifier.fillMaxSize()) {
            val rad = size.minDimension / 2
            if (picture == null) drawCircle(Color(0xFF111114), rad)
            var g = rad * 0.96f
            while (g > rad * 0.36f) { drawCircle(White.copy(alpha = if (picture == null) 0.06f else 0.10f), g, style = Stroke(1f)); g -= rad * 0.035f }
            // light reflection
            drawArc(Brush.sweepGradient(listOf(Color.Transparent, White.copy(alpha = 0.12f), Color.Transparent, White.copy(alpha = 0.08f), Color.Transparent)),
                0f, 360f, true)
            if (label != null && picture == null) drawCircle(label, rad * 0.34f)
            drawCircle(Color.Black, rad * 0.035f)
        }
        if (labelContent != null) Box(Modifier.fillMaxSize(0.62f), contentAlignment = Alignment.Center) { labelContent() }
    }
}

// ------------------------------------------------------------------------------------------ 1. intro

@Composable
private fun IntroChapter(d: WrappedData, off: () -> Float, dropped: Boolean, onDrop: () -> Unit) {
    val scope = rememberCoroutineScope()
    val arm = remember { Animatable(8f) }
    LaunchedEffect(dropped) { if (dropped && arm.value < 27f) arm.animateTo(28f, spring(dampingRatio = 0.55f)) }
    fun drop() { if (!dropped) { scope.launch { arm.animateTo(28f, spring(dampingRatio = 0.55f)) }; onDrop() } }
    val me = d.me
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker(if (dropped) "Lato A · ${d.year}" else "Il tuo anno su Vibes", Modifier.scrub(off))
        Headline(if (dropped) "Il tuo anno sta girando." else "Il tuo anno ha un suono.", Modifier.padding(top = 8.dp, bottom = 22.dp).scrub(off, 0.1f))
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false), contentAlignment = Alignment.Center) {
            val side = min(maxWidth.value * 0.86f, 380f).dp
            Box(Modifier.size(side).scrub(off, 0.15f)
                .pointerInput(dropped) {
                    if (!dropped) detectDragGestures(
                        onDragEnd = { scope.launch { if (arm.value > 21f) drop() else arm.animateTo(8f, spring()) } },
                    ) { change, drag -> change.consume(); scope.launch { arm.snapTo((arm.value - drag.x / 9f + drag.y / 14f).coerceIn(4f, 30f)) } }
                }
                .clickable(remember { MutableInteractionSource() }, indication = null) { drop() }) {
                // platter
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)).background(Color(0xFF1C1A22)).border(1.dp, White.copy(alpha = 0.08f), RoundedCornerShape(26.dp)))
                SpinningRecord(Modifier.fillMaxSize(0.86f).align(Alignment.Center), label = parseColor(me?.avatarColor ?: "#B84DFF"), spin = dropped) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(me, (side.value * 0.16f).dp)
                        Text("${d.year}", color = White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                    }
                }
                // tonearm (pivot top-right)
                Canvas(Modifier.fillMaxSize()) {
                    val pivot = Offset(size.width * 0.9f, size.height * 0.1f)
                    rotate(arm.value, pivot) {
                        val len = size.height * 0.62f
                        drawLine(Color(0xFFC9C9D1), pivot, Offset(pivot.x, pivot.y + len), 7.dp.toPx(), StrokeCap.Round)
                        drawRect(Color(0xFFE8E8EE), Offset(pivot.x - 9.dp.toPx(), pivot.y + len - 4.dp.toPx()), Size(18.dp.toPx(), 26.dp.toPx()))
                    }
                    drawCircle(Color(0xFF2E2C36), 18.dp.toPx(), pivot)
                    drawCircle(Color(0xFFC9C9D1), 9.dp.toPx(), pivot)
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        if (!dropped) {
            Body("Trascina il braccio sul disco (o toccalo) per metterlo sul piatto.", Modifier.scrub(off, 0.2f))
            BigButton("Metti la puntina", { drop() }, Modifier.padding(top = 16.dp).width(230.dp), container = White, content = Color.Black)
        } else {
            val g = d.global
            Body(if (g != null && g.listeners > 1) "Quest'anno ${g.listeners} persone hanno fatto girare Vibes. Questo è il disco di ${me?.name ?: "chi lo ascolta"}."
                 else "Questo è il disco di ${me?.name ?: "chi lo ascolta"}: ${d.plays.fmtN()} play, ${d.distinctSongs.fmtN()} canzoni.")
            val bounce = liveFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), "hint")
            Icon(Icons.Rounded.KeyboardArrowDown, "Scorri", tint = White, modifier = Modifier.padding(top = 14.dp).size(34.dp).offset(y = (bounce * 8).dp))
            Text("Scorri: vai alla velocità che vuoi", color = Soft, fontSize = 12.sp)
        }
    }
}

// ------------------------------------------------------------------------------------------ 2. ticket

@Composable
private fun TicketChapter(d: WrappedData, off: () -> Float) {
    val first = d.first ?: return
    val scope = rememberCoroutineScope()
    val tear = remember { Animatable(0f) }      // 0 = attached, 1 = gone
    val torn = tear.value > 0.98f
    val at = local(d.firstAt)
    val n = d.global?.firstListenerRank
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("Il biglietto d'ingresso", Modifier.scrub(off))
        Headline("Tutto è cominciato il ${at.format(dayFmt)}, alle ${at.format(timeFmt)}.", Modifier.padding(top = 8.dp, bottom = 26.dp).scrub(off, 0.08f), 30)
        BoxWithConstraints(Modifier.fillMaxWidth().scrub(off, 0.15f)) {
            val w = maxWidth
            Row(Modifier.fillMaxWidth().height(170.dp)) {
                // the ticket
                Row(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFFFE9C7), Color(0xFFFFC98A)))).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(110.dp)) {
                        Cover(first.song.cover, Modifier.fillMaxSize().graphicsLayer { alpha = 0.25f + 0.75f * tear.value })
                        if (!torn) Text("?", fontSize = 54.sp, fontWeight = FontWeight.Black, color = Color(0xFF5A2E00),
                            modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = 1f - tear.value })
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("VIBES · INGRESSO", color = Color(0xFF5A2E00), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text(if (n != null) "N° ${n.toString().padStart(4, '0')}" else "N° 0001", color = Color(0xFF2A1400), fontSize = 22.sp,
                            fontWeight = FontWeight.Black, fontFamily = fontFamily("mono"))
                        Text(if (torn) first.song.title else "Strappa per scoprire la prima canzone",
                            color = Color(0xFF2A1400), fontSize = if (torn) 17.sp else 13.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        if (torn) Text(first.song.artist, color = Color(0xFF5A2E00), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                // the stub: drag it away to tear it off
                Box(Modifier.width(78.dp).fillMaxHeight()
                    .graphicsLayer {
                        translationX = tear.value * w.toPx() * 0.6f
                        translationY = tear.value * tear.value * 260.dp.toPx()
                        rotationZ = tear.value * 38f
                        alpha = 1f - (tear.value - 0.7f).coerceAtLeast(0f) / 0.3f
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = { scope.launch { if (tear.value > 0.35f) tear.animateTo(1f, tween(500)) else tear.animateTo(0f, spring()) } },
                        ) { change, dx -> change.consume(); scope.launch { tear.snapTo((tear.value + dx / (w.toPx() * 0.6f)).coerceIn(0f, 1f)) } }
                    }
                    .clickable(remember { MutableInteractionSource() }, indication = null) { scope.launch { tear.animateTo(1f, tween(600)) } }
                    .clip(RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp))
                    .background(Color(0xFFFFC98A)),
                    contentAlignment = Alignment.Center) {
                    // perforation
                    Canvas(Modifier.fillMaxHeight().width(4.dp).align(Alignment.CenterStart)) {
                        var y = 4.dp.toPx(); while (y < size.height) { drawCircle(Color.Black.copy(alpha = 0.55f), 2.dp.toPx(), Offset(size.width / 2, y)); y += 11.dp.toPx() }
                    }
                    Text("STRAPPA →", color = Color(0xFF5A2E00), fontSize = 12.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.rotate(90f), maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(26.dp))
        AnimatedVisibility(torn, enter = fadeIn(tween(600))) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Body(if (first.plays > 1) "La prima canzone del tuo anno. Non era un caso: da lì l'hai ascoltata ancora ${(first.plays - 1).fmtN()} " +
                    (if (first.plays - 1 == 1) "volta." else "volte.") else "La prima canzone del tuo anno. Il resto è venuto dopo.")
                if (n != null) Body("E sei stato il ${n}° a entrare su Vibes: il biglietto è numerato.", Modifier.padding(top = 8.dp), White)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------ 3. minutes (guess game)

@Composable
private fun MinutesChapter(d: WrappedData, off: () -> Float, active: Boolean) {
    val real = d.minutes.coerceAtLeast(1)
    val top = max(2_000.0, real * 3.0)
    fun fromSlider(p: Float) = exp(ln(5.0) + (ln(top) - ln(5.0)) * p).roundToInt().toLong()
    fun toSlider(m: Long) = ((ln(m.coerceAtLeast(5).toDouble()) - ln(5.0)) / (ln(top) - ln(5.0))).toFloat().coerceIn(0f, 1f)
    var p by remember { mutableFloatStateOf(0.45f) }
    var revealed by remember { mutableStateOf(false) }
    val count = remember { Animatable(0f) }
    val guess = fromSlider(p)
    LaunchedEffect(revealed) {
        if (revealed) { count.snapTo(guess.toFloat()); count.animateTo(real.toFloat(), tween(1800, easing = FastOutSlowInEasing)) }
    }
    val shown = if (revealed) count.value.roundToInt().toLong() else guess
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker(if (revealed) "Il numero vero" else "Scommettiamo?", Modifier.scrub(off))
        Headline(if (revealed) "Ecco quanto hai ascoltato." else "Quanti minuti di musica hai ascoltato quest'anno?",
            Modifier.padding(top = 8.dp, bottom = 22.dp).scrub(off, 0.08f), 28)
        Text(shown.fmtN(), color = White, fontSize = 76.sp, fontWeight = FontWeight.Black, modifier = Modifier.scrub(off, 0.12f))
        Text("minuti", color = Soft, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(18.dp))
        if (!revealed) {
            Slider(p, { p = it }, Modifier.fillMaxWidth(), colors = SliderDefaults.colors(thumbColor = White, activeTrackColor = White,
                inactiveTrackColor = White.copy(alpha = 0.25f)))
            Body("Trascina per scommettere, poi svela.")
            BigButton("Svela", { revealed = true }, Modifier.padding(top = 16.dp).width(200.dp), container = White, content = Color.Black)
        } else {
            val done = !count.isRunning
            AnimatedVisibility(done, enter = fadeIn(tween(500))) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val diff = guess - real
                    val ratio = abs(diff).toDouble() / real
                    Text(when {
                        ratio <= 0.1 -> "🎯 Orecchio assoluto: c'eri quasi."
                        diff < 0 -> "Ne hai ascoltati ${(-diff).fmtN()} più di quanto pensassi."
                        else -> "Ti sei sopravvalutato di ${diff.fmtN()} minuti 😅"
                    }, color = White, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    val turns = (real * 100 / 3)
                    Body("A 33 giri al minuto, il tuo vinile ha fatto ${turns.fmtN()} giri.", Modifier.padding(top = 10.dp))
                    if (real >= 1440) Body("Sono ${(real / 1440).fmtN()} giorni interi di fila, senza mai togliere le cuffie.", Modifier.padding(top = 4.dp))
                    val g = d.global
                    if (g?.myMinutesRank != null && g.listeners > 1)
                        Body(if (g.myMinutesRank == 1) "Nessuno su Vibes ha ascoltato più di te. Primo su ${g.listeners}."
                             else "Su Vibes sei ${g.myMinutesRank}° su ${g.listeners} ascoltatori.", Modifier.padding(top = 10.dp), White)
                    Text("Riprova a scommettere", color = Soft, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp)
                        .clickable { revealed = false; p = toSlider(guess) })
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------ 4. clock

private fun persona(h: Int): Triple<String, String, String> = when (h) {
    in 0..4 -> Triple("🦇", "Pipistrello", "La tua musica comincia quando gli altri dormono.")
    in 5..10 -> Triple("🐓", "Gallo", "Le tue giornate partono con le cuffie già addosso.")
    in 11..16 -> Triple("🦎", "Lucertola", "Il tuo picco è in pieno giorno: musica al sole.")
    in 17..20 -> Triple("🕊️", "Gabbiano", "Il tramonto è la tua ora: è lì che alzi il volume.")
    else -> Triple("🦉", "Gufo", "La sera è il tuo palco.")
}

@Composable
private fun ClockChapter(d: WrappedData, off: () -> Float, active: Boolean) {
    val peak = d.hours.indices.maxByOrNull { d.hours[it] } ?: 0
    var sel by remember { mutableIntStateOf(peak) }
    val grow = remember { Animatable(0f) }
    LaunchedEffect(active) { if (active && grow.value < 1f) grow.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }
    val maxMs = (d.hours.maxOrNull() ?: 1L).coerceAtLeast(1L).toFloat()
    val (emoji, name, line) = persona(peak)
    val accent = LocalVibes.current.accent
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("Il tuo orologio", Modifier.scrub(off))
        Headline("$emoji Sei un $name", Modifier.padding(top = 8.dp).scrub(off, 0.08f), 32)
        Body(line, Modifier.padding(top = 6.dp, bottom = 18.dp).scrub(off, 0.1f))
        BoxWithConstraints(Modifier.fillMaxWidth().scrub(off, 0.15f), contentAlignment = Alignment.Center) {
            val side = min(maxWidth.value * 0.82f, 340f).dp
            Box(Modifier.size(side).pointerInput(Unit) {
                fun pick(o: Offset) {
                    val a = Math.toDegrees(atan2((o.y - size.height / 2f).toDouble(), (o.x - size.width / 2f).toDouble())) + 90.0
                    sel = (((a % 360 + 360) % 360) / 15.0).toInt().coerceIn(0, 23)
                }
                detectDragGestures(onDragStart = { pick(it) }) { change, _ -> change.consume(); pick(change.position) }
            }.pointerInput(Unit) { detectTapGestures { o ->
                val a = Math.toDegrees(atan2((o.y - size.height / 2f).toDouble(), (o.x - size.width / 2f).toDouble())) + 90.0
                sel = (((a % 360 + 360) % 360) / 15.0).toInt().coerceIn(0, 23)
            } }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2, size.height / 2)
                    val r0 = size.minDimension * 0.24f
                    val r1 = size.minDimension * 0.48f
                    drawCircle(White.copy(alpha = 0.06f), r1)
                    for (h in 0 until 24) {
                        val ang = Math.toRadians(h * 15.0 - 90.0 + 7.5)
                        val len = (r1 - r0) * (0.06f + 0.94f * d.hours[h] / maxMs) * grow.value
                        val dir = Offset(cos(ang).toFloat(), sin(ang).toFloat())
                        drawLine(if (h == sel) White else if (h == peak) accent else White.copy(alpha = 0.45f),
                            c + dir * r0, c + dir * (r0 + len), if (h == sel) 9.dp.toPx() else 6.dp.toPx(), StrokeCap.Round)
                    }
                    // the hand: a short notch inside the ring, it never crosses the time in the middle
                    val ang = Math.toRadians(sel * 15.0 - 90.0 + 7.5)
                    val dir = Offset(cos(ang).toFloat(), sin(ang).toFloat())
                    drawLine(White, c + dir * (r0 * 0.78f), c + dir * (r0 * 0.96f), 4.dp.toPx(), StrokeCap.Round)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(side * 0.42f)) {
                    Text("${sel.toString().padStart(2, '0')}:00", color = White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Text("${(d.hours[sel] / 60_000).fmtN()} min", color = Soft, fontSize = 12.sp)
                    d.hourSongs[sel]?.let { s -> Text(s.title, color = White, fontSize = 11.sp, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Body("Gira la lancetta col dito: a ogni ora, la canzone che ci suonava di più." +
            (d.busiestWeekday?.let { " Il tuo giorno? Il ${it.getDisplayName(TextStyle.FULL, Locale.ITALIAN)}." } ?: ""))
    }
}

// ------------------------------------------------------------------------------------------ 5. mixer (genres)

@Composable
private fun MixerChapter(d: WrappedData, off: () -> Float, active: Boolean, music: WrappedMusic) {
    val genres = d.genres.take(5)
    val maxMs = genres.maxOf { it.ms }.coerceAtLeast(1L).toFloat()
    val levels = remember(genres) { genres.map { mutableFloatStateOf(0f) } }
    var solo by remember { mutableIntStateOf(-1) }
    LaunchedEffect(active) {
        if (!active) { solo = -1; return@LaunchedEffect }
        genres.forEachIndexed { i, g -> launch { delay(i * 140L); Animatable(levels[i].floatValue).animateTo(g.ms / maxMs, tween(900)) { levels[i].floatValue = value } } }
    }
    val colors = listOf(Color(0xFFFF5C7A), Color(0xFFFFB020), Color(0xFF1ED760), Color(0xFF35D0F5), Color(0xFFB84DFF))
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("Il tuo suono, al mixer", Modifier.scrub(off))
        Headline("${genres.first().name} ha il volume più alto.", Modifier.padding(top = 8.dp, bottom = 20.dp).scrub(off, 0.08f), 28)
        Row(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF141318).copy(alpha = 0.85f))
            .border(1.dp, White.copy(alpha = 0.08f), RoundedCornerShape(20.dp)).padding(10.dp).scrub(off, 0.15f),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            genres.forEachIndexed { i, g ->
                val c = colors[i % colors.size]
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(6.dp)).background(if (solo == i) c else White.copy(alpha = 0.1f))
                        .clickable {
                            solo = if (solo == i) -1 else i
                            if (solo == i) { music.play(g.song); music.setLevel(levels[i].floatValue.coerceAtLeast(0.2f)) } else music.resetLevel()
                        }.padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text("SOLO", color = if (solo == i) Color.Black else White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    }
                    // fader track + knob (drag it: on the soloed channel it is the real volume)
                    BoxWithConstraints(Modifier.weight(1f).width(44.dp).pointerInput(i) {
                        detectVerticalDragGestures { change, dy ->
                            change.consume()
                            levels[i].floatValue = (levels[i].floatValue - dy / size.height).coerceIn(0f, 1f)
                            if (solo == i) music.setLevel(levels[i].floatValue)
                        }
                    }, contentAlignment = Alignment.BottomCenter) {
                        val h = maxHeight
                        Box(Modifier.width(4.dp).fillMaxHeight().clip(CircleShape).background(White.copy(alpha = 0.15f)).align(Alignment.Center))
                        Box(Modifier.width(4.dp).fillMaxHeight(levels[i].floatValue).clip(CircleShape).background(c).align(Alignment.BottomCenter))
                        Box(Modifier.offset(y = -(h - 22.dp) * levels[i].floatValue).size(width = 34.dp, height = 22.dp).clip(RoundedCornerShape(5.dp))
                            .background(Brush.verticalGradient(listOf(Color(0xFFE9E9EF), Color(0xFF9C9CA6)))))
                    }
                    Text(g.name, color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp).height(30.dp))
                    Text("${(g.ms / 60_000).fmtN()}'", color = Soft, fontSize = 10.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Body(if (solo >= 0) "SOLO: ${genres[solo].song?.title ?: genres[solo].name} — tira su e giù il fader, è il volume vero."
             else "Tocca SOLO su un canale per sentirlo da solo. I fader si muovono davvero.")
    }
}

// ------------------------------------------------------------------------------------------ 6. setlist (top songs)

@Composable
private fun SetlistChapter(d: WrappedData, off: () -> Float, music: WrappedMusic) {
    val top = d.topSongs.take(5)
    var full by remember { mutableStateOf(false) }
    val mono = fontFamily("mono")
    val ink = Color(0xFF1B1B22)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("La scaletta del tuo tour", Modifier.scrub(off))
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth(0.94f).scrub(off, 0.1f, 120f).graphicsLayer { rotationZ = -2f + off() * 6f }) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(Color(0xFFF6F1E4)).padding(horizontal = 18.dp, vertical = 20.dp)) {
                Text("SCALETTA", color = ink, fontFamily = mono, fontSize = 26.sp, fontWeight = FontWeight.Black)
                Text("${d.me?.name ?: "Vibes"} — Tour ${d.year}", color = ink.copy(alpha = 0.65f), fontFamily = mono, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                // opener first, the #1 saved for the encore (like a real setlist)
                val order = top.drop(1).reversed() + listOfNotNull(top.firstOrNull())
                order.forEachIndexed { i, s ->
                    val encore = s == top.first()
                    if (encore) Text("— BIS —", color = Color(0xFFD3264B), fontFamily = mono, fontSize = 14.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(top = 8.dp).scrub(off, 0.2f + i * 0.1f, 20f))
                    Row(Modifier.fillMaxWidth().clickable { music.play(s.song) }.padding(vertical = 6.dp).scrub(off, 0.2f + i * 0.1f, 20f),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (encore) "★" else "${top.indexOf(s) + 1}.", color = if (encore) Color(0xFFD3264B) else ink, fontFamily = mono,
                            fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.width(34.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.song.title, color = ink, fontFamily = mono, fontSize = if (encore) 19.sp else 16.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.song.artist, color = ink.copy(alpha = 0.6f), fontFamily = mono, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${s.plays}×", color = ink, fontFamily = mono, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            // tape
            Box(Modifier.align(Alignment.TopStart).offset((-10).dp, (-8).dp).size(70.dp, 22.dp).rotate(-28f).background(White.copy(alpha = 0.55f)))
            Box(Modifier.align(Alignment.TopEnd).offset(10.dp, (-8).dp).size(70.dp, 22.dp).rotate(24f).background(White.copy(alpha = 0.55f)))
        }
        Spacer(Modifier.height(18.dp))
        Body("Tocca una canzone per sentirla. ${d.distinctSongs.fmtN()} canzoni diverse quest'anno: queste sono quelle che non hai mai tolto dalla scaletta.")
        if (d.topSongs.size > 5) Text("Vedi la scaletta completa (${d.topSongs.size})", color = White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.padding(top = 12.dp).clip(CircleShape).background(White.copy(alpha = 0.14f)).clickable { full = true }
                .padding(horizontal = 16.dp, vertical = 9.dp))
    }
    if (full) VibesSheet({ full = false }) {
        Text("La tua top ${d.topSongs.size}", fontWeight = FontWeight.Black, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(Modifier.fillMaxWidth()) {
            itemsIndexed(d.topSongs) { i, s ->
                Row(Modifier.fillMaxWidth().clickable { music.play(s.song) }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", fontWeight = FontWeight.Black, modifier = Modifier.width(32.dp))
                    Cover(s.song.cover, Modifier.size(44.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(s.song.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.song.artist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${s.plays}×", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------ 7. song of the year

@Composable
private fun SongChapter(d: WrappedData, off: () -> Float, active: Boolean) {
    val s = d.topSongs.firstOrNull() ?: return
    var scratch by remember { mutableFloatStateOf(0f) }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("La canzone del tuo anno", Modifier.scrub(off))
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 22.dp).scrub(off, 0.1f), contentAlignment = Alignment.Center) {
            val side = min(maxWidth.value * 0.78f, 330f).dp
            SpinningRecord(Modifier.size(side).pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    // scratch: the record follows the finger around its centre
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val a0 = atan2(change.previousPosition.y - c.y, change.previousPosition.x - c.x)
                    val a1 = atan2(change.position.y - c.y, change.position.x - c.x)
                    var da = Math.toDegrees((a1 - a0).toDouble()).toFloat()
                    if (da > 180) da -= 360; if (da < -180) da += 360
                    scratch += da
                }
            }, label = null, spin = active, picture = s.song.cover, extraRotation = { scratch })
        }
        Headline(s.song.title, Modifier.scrub(off, 0.15f), 32)
        Text(s.song.artist, color = Soft, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.scrub(off, 0.18f))
        Spacer(Modifier.height(14.dp))
        Body("${s.plays.fmtN()} volte · ${(s.ms / 60_000).fmtN()} minuti. La prima volta: il ${local(s.firstAt).format(dayFmt)}.", Modifier.scrub(off, 0.22f), White)
        if (s.bestDayPlays >= 3 && s.bestDay != null)
            Body("Il ${s.bestDay.format(dayFmt)} l'hai fatta girare ${s.bestDayPlays} volte in un giorno. Tutto bene?", Modifier.padding(top = 6.dp).scrub(off, 0.26f))
        Text("Gira il disco col dito per scratchare", color = Soft, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
    }
}

// ------------------------------------------------------------------------------------------ 8. festival poster

@Composable
private fun FestivalChapter(d: WrappedData, off: () -> Float) {
    val a = d.topArtists
    val grotesk = fontFamily("grotesk")
    val from = local(d.from).format(dayFmt).uppercase()
    val to = local(minOf(d.to, System.currentTimeMillis())).format(dayFmt).uppercase()
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("Il festival che hai organizzato senza saperlo", Modifier.scrub(off))
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().scrub(off, 0.08f, 90f).clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF2B0B4F), Color(0xFFB0246B), Color(0xFFFF8A3D))))) {
            // sun
            Canvas(Modifier.matchParentSize()) {
                val c = Offset(size.width / 2, size.height * 0.92f)
                for (i in 0 until 18) {
                    val ang = PI + i * PI / 17
                    drawLine(White.copy(alpha = 0.08f), c, c + Offset((cos(ang) * size.width).toFloat(), (sin(ang) * size.width).toFloat()), 18f)
                }
                drawCircle(Color(0xFFFFD43B).copy(alpha = 0.35f), size.width * 0.2f, Offset(c.x, size.height * 1.02f))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("VIBES FEST ${d.year}", color = Color(0xFFFFD43B), fontFamily = grotesk, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("$from — $to · curato da ${d.me?.name ?: "te"}", color = White.copy(alpha = 0.8f), fontSize = 11.sp, letterSpacing = 1.sp)
                Spacer(Modifier.height(16.dp))
                a.firstOrNull()?.let { h ->
                    Text(h.name.uppercase(), color = White, fontFamily = grotesk, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                        fontSize = (when { h.name.length <= 8 -> 46; h.name.length <= 14 -> 36; else -> 26 }).sp, lineHeight = 46.sp,
                        modifier = Modifier.scrub(off, 0.2f, 30f))
                }
                if (a.size > 1) Text(a.drop(1).take(2).joinToString("  ·  ") { it.name.uppercase() }, color = White, fontFamily = grotesk,
                    fontWeight = FontWeight.Bold, fontSize = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp).scrub(off, 0.3f, 30f))
                if (a.size > 3) Text(a.drop(3).take(4).joinToString("  ·  ") { it.name.uppercase() }, color = White.copy(alpha = 0.9f), fontFamily = grotesk,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp).scrub(off, 0.4f, 30f))
                if (a.size > 7) Text(a.drop(7).joinToString("  ·  ") { it.name.uppercase() }, color = White.copy(alpha = 0.75f), fontFamily = grotesk,
                    fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp).scrub(off, 0.5f, 30f))
                Spacer(Modifier.height(22.dp))
                Text("INGRESSO: ${d.plays.fmtN()} PLAY · ${d.distinctArtists.fmtN()} ARTISTI SUL PALCO", color = Color(0xFF2B0B4F),
                    fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(16.dp))
        Body("Più minuti, carattere più grande: come sui veri manifesti.")
    }
}

// ------------------------------------------------------------------------------------------ 9. headliner

@Composable
private fun HeadlinerChapter(d: WrappedData, off: () -> Float, active: Boolean) {
    val h = d.topArtists.firstOrNull() ?: return
    val sweep = liveFloat(-1f, 1f, infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse), "spot", enabled = active)
    val rank = d.global?.artistRanks?.entries?.firstOrNull { it.key.equals(h.name, true) }?.value
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("Il tuo headliner", Modifier.scrub(off))
        BoxWithConstraints(Modifier.fillMaxWidth().height(320.dp).scrub(off, 0.08f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                listOf(-1f, 1f).forEach { side ->
                    val top = Offset(size.width / 2 + side * size.width * 0.45f, 0f)
                    val target = Offset(size.width / 2 + sweep * side * size.width * 0.12f, size.height * 0.62f)
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(top.x, top.y); lineTo(target.x - 70f, target.y + 40f); lineTo(target.x + 70f, target.y + 40f); close()
                    }
                    drawPath(path, Brush.verticalGradient(listOf(White.copy(alpha = 0.32f), Color.Transparent), top.y, target.y + 60f))
                }
            }
            Box(Modifier.size(210.dp).clip(CircleShape).border(3.dp, White.copy(alpha = 0.8f), CircleShape)) {
                Cover(h.picture, Modifier.fillMaxSize(), CircleShape)
            }
        }
        Headline(h.name, Modifier.scrub(off, 0.15f), 38)
        Spacer(Modifier.height(10.dp))
        Body("${(h.ms / 60_000).fmtN()} minuti insieme, ${h.plays.fmtN()} ascolti." + (h.topSong?.let { " Quella che hai consumato: ${it.title}." } ?: ""),
            Modifier.scrub(off, 0.2f), White)
        if (rank != null) Body(
            if (rank.first == 1 && rank.second > 1) "Su Vibes ${rank.second} persone ascoltano ${h.name}. Nessuna quanto te: sei il fan n°1."
            else if (rank.first == 1) "Su Vibes l'ascolti solo tu. Un fan n°1 in esclusiva."
            else "Su Vibes sei il ${rank.first}° fan di ${h.name}, su ${rank.second}.",
            Modifier.padding(top = 8.dp).scrub(off, 0.25f))
    }
}

// ------------------------------------------------------------------------------------------ 10. equalizer (months)

@Composable
private fun EqualizerChapter(d: WrappedData, off: () -> Float, active: Boolean, music: WrappedMusic) {
    // all the 12 months of the edition, also the silent ones (a flat bar says something too) and,
    // in the admin preview, the ones still to come (dimmed)
    val nowMonth = YearMonth.from(local(System.currentTimeMillis()))
    val months = remember(d) {
        val start = YearMonth.from(local(d.from))
        val byMonth = d.months.associateBy { it.month }
        (0 until 12).map { i -> start.plusMonths(i.toLong()) }
            .map { m -> byMonth[m] ?: dev.brahmkshatriya.echo.vibes.music.MonthStat(m, 0, null) }
    }
    val best = months.indices.maxByOrNull { months[it].ms } ?: 0
    var sel by remember { mutableIntStateOf(best) }
    val grow = remember { Animatable(0f) }
    LaunchedEffect(active) { if (active && grow.value < 1f) grow.animateTo(1f, tween(1200, easing = FastOutSlowInEasing)) }
    val maxMs = months.maxOf { it.ms }.coerceAtLeast(1L).toFloat()
    val accent = LocalVibes.current.accent
    val m = months[sel]
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("Il tuo anno all'equalizzatore", Modifier.scrub(off))
        Headline("${months[best].month.name()} è stato il tuo mese più forte.", Modifier.padding(top = 8.dp, bottom = 18.dp).scrub(off, 0.08f), 28)
        Row(Modifier.padding(bottom = 14.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(m.topSong?.cover, Modifier.size(64.dp))
            Column(Modifier.padding(start = 12.dp).widthIn(max = 260.dp)) {
                Text(m.month.name() + " " + m.month.year, color = White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                Text(m.topSong?.let { "${it.title} · ${it.artist}" } ?: "Silenzio", color = Soft, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (m.month.isAfter(nowMonth)) "Ancora da suonare" else "${(m.ms / 60_000).fmtN()} minuti", color = Soft, fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth().height(220.dp).scrub(off, 0.15f).pointerInput(months.size) {
            fun pick(x: Float) { sel = (x / size.width * months.size).toInt().coerceIn(0, months.size - 1); music.play(months[sel].topSong) }
            detectHorizontalDragGestures(onDragStart = { pick(it.x) }) { change, _ -> change.consume(); pick(change.position.x) }
        }.pointerInput(months.size) { detectTapGestures { o -> sel = (o.x / size.width * months.size).toInt().coerceIn(0, months.size - 1); music.play(months[sel].topSong) } },
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
            months.forEachIndexed { i, ms ->
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    val future = ms.month.isAfter(nowMonth)
                    val f = (0.04f + 0.96f * ms.ms / maxMs) * grow.value
                    Box(Modifier.fillMaxWidth().fillMaxHeight(f.coerceIn(0.02f, 1f)).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                        .background(when {
                            i == sel -> Brush.verticalGradient(listOf(White, accent))
                            future -> Brush.verticalGradient(listOf(White.copy(alpha = 0.12f), White.copy(alpha = 0.05f)))
                            else -> Brush.verticalGradient(listOf(White.copy(alpha = 0.55f), White.copy(alpha = 0.18f)))
                        }))
                    Text(ms.month.month.getDisplayName(TextStyle.NARROW, Locale.ITALIAN), color = if (i == sel) White else if (future) White.copy(alpha = 0.3f) else Soft, fontSize = 11.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Body("Passa il dito sulle barre: ogni mese suona la sua canzone." +
            (if (d.longestStreak >= 3) " La tua serie più lunga: ${d.longestStreak} giorni di fila con la musica." else ""))
    }
}

// ------------------------------------------------------------------------------------------ 11. twin

@Composable
private fun TwinChapter(d: WrappedData, off: () -> Float, onOpen: (String?) -> Unit) {
    val g = d.global ?: return
    val f = g.friend
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (f != null) {
            Kicker("Il tuo gemello di ascolti", Modifier.scrub(off))
            Headline("Non devi cercarlo lontano: è ${f.name}.", Modifier.padding(top = 8.dp, bottom = 20.dp).scrub(off, 0.08f), 30)
            BoxWithConstraints(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) {
                val s = min(maxWidth.value * 0.5f, 210f).dp
                // two circles that slide into each other as you scroll in
                listOf(-1f, 1f).forEachIndexed { i, side ->
                    Box(Modifier.size(s).graphicsLayer {
                        val e = enterOf(off())
                        translationX = side * s.toPx() * (0.95f - 0.6f * e)
                    }.clip(CircleShape).background((if (i == 0) parseColor(d.me?.avatarColor ?: "#B84DFF") else parseColor(f.avatarColor)).copy(alpha = 0.45f))
                        .border(2.dp, White.copy(alpha = 0.7f), CircleShape), contentAlignment = if (i == 0) Alignment.CenterStart else Alignment.CenterEnd) {
                        Avatar(if (i == 0) d.me else f, s * 0.3f, Modifier.padding(horizontal = 14.dp))
                    }
                }
                Column(Modifier.width(s * 0.55f).scrub(off, 0.35f, 10f), horizontalAlignment = Alignment.CenterHorizontally) {
                    g.friendShared.forEach { Text(it, color = White, fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            Body("Avete in comune ${g.friendSharedArtists} ${if (g.friendSharedArtists == 1) "artista" else "artisti"}" +
                (if (g.friendSharedSongs > 0) " e ${g.friendSharedSongs} ${if (g.friendSharedSongs == 1) "canzone" else "canzoni"}." else "."),
                Modifier.padding(top = 10.dp).scrub(off, 0.2f), White)
            BigButton("Scrivi a ${f.name}", { onOpen(f.id) }, Modifier.padding(top = 18.dp).widthIn(min = 220.dp), container = White, content = Color.Black)
        } else {
            Kicker("Vibes, tutti insieme", Modifier.scrub(off))
            Headline("${g.listeners} persone, ${g.totalMinutes.fmtN()} minuti di musica.", Modifier.padding(top = 8.dp, bottom = 14.dp).scrub(off, 0.08f), 30)
            g.firstListenerRank?.let { Body("Tu sei arrivato per ${it}° su ${g.users}. Senza i primi, Vibes non suonerebbe.", Modifier.scrub(off, 0.15f), White) }
            Body("Aggiungi un amico: il prossimo anno qui c'è il tuo gemello di ascolti.", Modifier.padding(top = 10.dp))
            BigButton("Aggiungi un amico", { onOpen(null) }, Modifier.padding(top = 18.dp).width(230.dp), container = White, content = Color.Black)
        }
    }
}

// ------------------------------------------------------------------------------------------ 12. the sleeve

@Composable
private fun SleeveChapter(d: WrappedData, off: () -> Float, onRestart: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val flip = remember { Animatable(0f) }
    var saved by remember { mutableStateOf(false) }
    fun turn() { scope.launch { flip.animateTo(if (flip.value < 90f) 180f else 0f, tween(700, easing = FastOutSlowInEasing)) } }
    val covers = (d.topSongs.mapNotNull { it.song.cover }.distinct() + d.topArtists.mapNotNull { it.picture }).distinct().take(4)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Kicker("Il tuo disco dell'anno", Modifier.scrub(off))
        Spacer(Modifier.height(14.dp))
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = min(maxWidth.value * 0.86f, 360f).dp
            Box(Modifier.size(side).scrub(off, 0.08f, 100f).graphicsLayer { rotationY = flip.value; cameraDistance = 14f * density }
                .pointerInput(Unit) { detectHorizontalDragGestures(onDragEnd = { turn() }) { c, _ -> c.consume() } }
                .clickable(remember { MutableInteractionSource() }, indication = null) { turn() }) {
                if (flip.value <= 90f) {
                    // front: the covers of your year + title sticker
                    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp))) {
                        val c = covers + List((4 - covers.size).coerceAtLeast(0)) { null }
                        Row(Modifier.weight(1f)) { Cover(c[0], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp)); Cover(c[1], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp)) }
                        Row(Modifier.weight(1f)) { Cover(c[2], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp)); Cover(c[3], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp)) }
                    }
                    Column(Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text((d.me?.name ?: "Vibes").uppercase(), color = White, fontWeight = FontWeight.Black, fontSize = 18.sp, maxLines = 1)
                        Text("${d.year} · LATO A + LATO B", color = Soft, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(10.dp).clip(CircleShape).background(Color(0xFFFFD43B)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text("VIBES", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    }
                } else Box(Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }.clip(RoundedCornerShape(4.dp)).background(Color(0xFFF6F1E4)).padding(14.dp)) {
                    // back: tracklist, durations = how long YOU listened
                    val mono = fontFamily("mono"); val ink = Color(0xFF1B1B22)
                    Column(Modifier.fillMaxSize()) {
                        Text("LATO A", color = ink, fontFamily = mono, fontWeight = FontWeight.Black, fontSize = 13.sp)
                        d.topSongs.take(5).forEachIndexed { i, s -> TrackLine(i + 1, s.song.title, s.ms, mono, ink) }
                        Spacer(Modifier.height(6.dp))
                        Text("LATO B", color = ink, fontFamily = mono, fontWeight = FontWeight.Black, fontSize = 13.sp)
                        d.topSongs.drop(5).take(5).forEachIndexed { i, s -> TrackLine(i + 6, s.song.title, s.ms, mono, ink) }
                        Spacer(Modifier.weight(1f))
                        Text("${d.minutes.fmtN()} min · ${d.distinctArtists.fmtN()} artisti · ${d.activeDays} giorni" +
                            (d.genres.firstOrNull()?.let { " · ${it.name}" } ?: ""), color = ink.copy(alpha = 0.7f), fontFamily = mono, fontSize = 10.sp)
                    }
                }
            }
        }
        Text("Tocca o trascina per girare il disco", color = Soft, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(16.dp))
        BigButton(if (saved) "Salvata in Libreria ✓" else "Salva come playlist", {
            if (!saved) {
                val songs = d.topSongs.map { it.song }
                app.library.createPlaylist("Il mio ${d.year} su Vibes", "💿", "#B84DFF", songs, cover = d.topSongs.firstOrNull()?.song?.cover)
                saved = true
                app.nav.toast("Playlist \"Il mio ${d.year} su Vibes\" in Libreria")
            }
        }, Modifier.width(250.dp), container = White, content = Color.Black)
        Text("Rimetti la puntina all'inizio", color = White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.padding(top = 14.dp).clickable { onRestart() })
    }
}

@Composable
private fun TrackLine(n: Int, title: String, ms: Long, font: androidx.compose.ui.text.font.FontFamily, ink: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text("$n. $title", color = ink, fontFamily = font, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        val m = ms / 60_000; val s = (ms / 1000) % 60
        Text("$m:${s.toString().padStart(2, '0')}", color = ink, fontFamily = font, fontSize = 12.sp)
    }
}

/** Admin / users entry: a small card that opens the Wrapped (Home, Stats). */
@Composable
fun WrappedEntryCard(modifier: Modifier = Modifier) {
    val n = WrappedSchedule.latestEdition()
    if (n == 0) return
    val accent = LocalVibes.current.accent
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(accent, Color(0xFF2B0B4F))))
        .clickable { WrappedState.open(WrappedRequest(n, preview = false)) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SpinningRecord(Modifier.size(56.dp), label = Color(0xFFFFD43B), spin = true)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text("Il tuo Vibes Wrapped ${WrappedSchedule.yearOf(n)} è uscito", color = White, fontWeight = FontWeight.Black, fontSize = 17.sp)
            Text("Metti il disco sul piatto: il tuo anno, da suonare con le tue mani.", color = Soft, fontSize = 13.sp)
        }
    }
}

/** Seconds left to the next drop, formatted for the admin row. */
fun wrappedCountdown(): String {
    val n = WrappedSchedule.nextEdition()
    val d = WrappedSchedule.dropDate(n)
    val days = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), d)
    return "Esce per tutti il ${d.format(dayYearFmt)} (tra $days giorni)"
}
