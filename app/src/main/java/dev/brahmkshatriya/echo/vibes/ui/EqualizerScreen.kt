package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.vibes.music.Eq
import dev.brahmkshatriya.echo.vibes.music.EqPreset
import dev.brahmkshatriya.echo.vibes.music.EqSpectrum
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

private const val COLUMNS = 48
private const val DB_RANGE = 14f // the graph goes a little past ±12 so the top points stay inside

private const val STEPS = 120

/** The points are one octave apart: 31 Hz in the middle of the first cell, 16 kHz in the last one's. */
private fun cellFreq(cells: Float) = (Eq.FREQS[0] * Math.pow(2.0, (cells - 0.5f).toDouble()).toFloat()).coerceIn(20f, 20_000f)

private fun hz(f: Float) = if (f >= 1000) "${(f / 1000).toInt()}k" else f.toInt().toString()
private fun db(v: Float) = (if (v >= 0.05f) "+" else "") + "%.1f".format(java.util.Locale.ITALY, if (abs(v) < 0.05f) 0f else v)

/** Settings → Equalizzatore: live spectrum, a curve you drag, presets by genre and your own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen() {
    val nav = LocalApp.current.nav
    val s by Eq.state.collectAsState()
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<EqPreset?>(null) }

    GradientBackground {
        LazyColumn(contentPadding = ScreenPadding) {
            item {
                Row(Modifier.statusBarsPadding().padding(4.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Indietro") }
                    Text("Equalizzatore", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                SwitchRow("Attiva", "Vale per tutta la musica, su questo dispositivo", s.enabled) { b -> Eq.update { it.copy(enabled = b) } }
            }
            item {
                EqGraph(s.gains, s.enabled, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(260.dp))
                Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    s.gains.forEachIndexed { i, g ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(hz(Eq.FREQS[i]), fontSize = 11.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                            Text(db(g), fontSize = 10.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text("Trascina i punti su e giù. Le barre dietro sono le frequenze del brano che stai ascoltando.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
            item {
                SectionTitle("Preset")
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Eq.presets.forEach { p -> Pill(p.name, s.preset == p.name, { Eq.pick(p) }) }
                }
            }
            item {
                SectionTitle("I tuoi preset")
                if (s.custom.isEmpty()) Text("Muovi i punti come piace a te, poi salva la curva con un nome.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                else FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.custom.forEach { p -> Pill(p.name, s.preset == p.name, { Eq.pick(p) }) }
                }
                Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                    TextButton(onClick = { saving = true }) { Text("Salva questa curva") }
                    s.custom.firstOrNull { it.name == s.preset }?.let { p ->
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = { deleting = p }) { Text("Elimina \"${p.name}\"", color = MaterialTheme.colorScheme.error, maxLines = 1) }
                    }
                }
            }
        }
    }

    if (saving) {
        var name by remember { mutableStateOf("") }
        val taken = Eq.isBuiltIn(name)
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text("Salva preset") },
            text = {
                Column {
                    VibesField(name, { name = it.take(24) }, "Nome (es. Le mie cuffie)")
                    if (taken) Text("Questo nome è già di un preset di Vibes.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank() && !taken, onClick = { Eq.saveCustom(name); saving = false }) { Text("Salva") } },
            dismissButton = { TextButton(onClick = { saving = false }) { Text("Annulla") } },
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Eliminare \"${p.name}\"?") },
            confirmButton = { TextButton(onClick = { Eq.deleteCustom(p.name); deleting = null }) { Text("Elimina") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annulla") } },
        )
    }
}

@Composable
private fun EqGraph(gains: List<Float>, enabled: Boolean, modifier: Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val line = MaterialTheme.colorScheme.onSurface
    val curveColor = if (enabled) primary else line.copy(alpha = 0.4f)
    var bars by remember { mutableStateOf(FloatArray(COLUMNS)) }
    DisposableEffect(Unit) { EqSpectrum.active = true; onDispose { EqSpectrum.active = false } }
    LaunchedEffect(Unit) {
        // falls slower than it rises, like a real analyser
        while (true) {
            val now = withContext(Dispatchers.Default) { EqSpectrum.read(COLUMNS) }
            val old = bars
            bars = FloatArray(COLUMNS) { maxOf(now[it], old[it] - 0.05f).coerceAtLeast(0f) }
            delay(40)
        }
    }
    var dragging by remember { mutableIntStateOf(-1) }
    // the drawn curve changes only with the bands, not at every frame of the spectrum
    val curve = remember(gains) {
        val g = gains.toFloatArray()
        FloatArray(STEPS + 1) { k -> Eq.responseDb(g, cellFreq(Eq.BANDS * k / STEPS.toFloat())) }
    }
    Canvas(
        modifier.glass(RoundedCornerShape(20.dp), fallback = LocalVibes.current.card).padding(8.dp)
            .pointerInput(Unit) {
                // up/down moves the nearest band; a mostly horizontal move is left alone and the page
                // can only be scrolled from outside the graph
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val cell = size.width / Eq.BANDS.toFloat()
                    val band = (down.position.x / cell).toInt().coerceIn(0, Eq.BANDS - 1)
                    var g = Eq.state.value.gains[band]
                    fun move(dy: Float) { g = (g - dy / size.height * 2 * DB_RANGE).coerceIn(-Eq.MAX_DB, Eq.MAX_DB); Eq.setBand(band, g, save = false) }
                    val start = awaitTouchSlopOrCancellation(down.id) { c, over -> if (abs(over.y) >= abs(over.x)) { c.consume(); move(over.y) } }
                    if (start != null) {
                        dragging = band
                        try { drag(start.id) { c -> move(c.position.y - c.previousPosition.y); c.consume() } }
                        finally { dragging = -1; Eq.update { it } }
                    }
                }
            }
    ) {
        val w = size.width; val h = size.height; val mid = h / 2
        val cell = w / Eq.BANDS
        fun y(db: Float) = mid - db / DB_RANGE * mid
        val bw = w / COLUMNS
        for (i in 0 until COLUMNS) {
            val f = cellFreq((i + 0.5f) * bw / cell)
            val src = (EqSpectrum.posOf(f) * COLUMNS).toInt()
            val level = if (src in bars.indices) bars[src] else 0f
            if (level > 0.01f) drawRoundRect(
                Brush.verticalGradient(listOf(primary.copy(alpha = 0.55f), primary.copy(alpha = 0.12f)), startY = h * (1 - level), endY = h),
                topLeft = Offset(i * bw + bw * 0.15f, h * (1 - level)), size = Size(bw * 0.7f, h * level), cornerRadius = CornerRadius(bw * 0.3f))
        }
        listOf(-12f, -6f, 0f, 6f, 12f).forEach { d ->
            drawLine(line.copy(alpha = if (d == 0f) 0.35f else 0.1f), Offset(0f, y(d)), Offset(w, y(d)), 1.dp.toPx())
        }
        val path = Path()
        for (k in 0..STEPS) {
            val x = w * k / STEPS
            val yy = y(curve[k].coerceIn(-DB_RANGE, DB_RANGE))
            if (k == 0) path.moveTo(x, yy) else path.lineTo(x, yy)
        }
        val fill = Path().apply { addPath(path); lineTo(w, mid); lineTo(0f, mid); close() }
        drawPath(fill, curveColor.copy(alpha = 0.14f))
        drawPath(path, curveColor, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        gains.forEachIndexed { i, v ->
            val c = Offset(cell * (i + 0.5f), y(v))
            drawLine(line.copy(alpha = 0.12f), Offset(c.x, 0f), Offset(c.x, h), 1.dp.toPx())
            drawCircle(curveColor, (if (dragging == i) 12.dp else 8.dp).toPx(), c)
            drawCircle(Color.White, (if (dragging == i) 5.dp else 3.5.dp).toPx(), c)
        }
    }
}
