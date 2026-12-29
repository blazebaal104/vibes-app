package dev.brahmkshatriya.echo.vibes.music

import android.content.Context
import dev.brahmkshatriya.echo.vibes.backend.Supa
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A named curve: 10 gains in dB, one per band of [Eq.FREQS]. */
@Serializable
data class EqPreset(val name: String, val gains: List<Float>)

@Serializable
data class EqSettings(
    val enabled: Boolean = false,
    /** Name of the chosen preset; null = moved by hand. */
    val preset: String? = "Piatto",
    val gains: List<Float> = List(Eq.BANDS) { 0f },
    val custom: List<EqPreset> = emptyList(),
)

/**
 * The Vibes equalizer: 10 bands, same code on phone and PC. The curve lives here; each audio chain
 * (main player, crossfade tail, PC engine) runs it through its own [EqDsp], because the filters keep
 * memory of the audio that went through them. Kept per device on purpose (not synced): a curve made
 * for headphones is wrong on the PC speakers.
 */
object Eq {
    val FREQS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    const val BANDS = 10
    const val MAX_DB = 12f
    private const val Q = 1.41

    val presets = listOf(
        EqPreset("Piatto", List(BANDS) { 0f }),
        EqPreset("Hip-hop", listOf(5f, 4.5f, 2.5f, 1.5f, -1f, -0.5f, 1f, 0.5f, 2f, 2.5f)),
        EqPreset("Trap", listOf(6.5f, 5.5f, 3f, 0f, -1.5f, -1f, 0.5f, 2f, 3f, 3f)),
        EqPreset("Pop", listOf(-1f, 0f, 1f, 2f, 3f, 3f, 2f, 1f, 0.5f, 0f)),
        EqPreset("Indie", listOf(1f, 1.5f, 1f, 0.5f, 0f, 1f, 2f, 2.5f, 2f, 1.5f)),
        EqPreset("Rock", listOf(4f, 3f, 1.5f, 0f, -1f, -0.5f, 1f, 2.5f, 3.5f, 3.5f)),
        EqPreset("Classica", listOf(3f, 2.5f, 1.5f, 1f, -0.5f, -0.5f, 0f, 1.5f, 2.5f, 3f)),
        EqPreset("Jazz", listOf(3f, 2f, 1f, 1.5f, -1f, -1f, 0f, 1f, 2f, 3f)),
        EqPreset("Elettronica", listOf(5f, 4f, 1.5f, 0f, -1.5f, 1f, 0.5f, 1.5f, 3.5f, 4f)),
        EqPreset("R&B", listOf(3f, 5f, 4f, 1f, -1.5f, -1f, 1.5f, 2f, 2f, 2.5f)),
        EqPreset("Bassi forti", listOf(7f, 6f, 4.5f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)),
        EqPreset("Voce", listOf(-2.5f, -2f, -1f, 1f, 3f, 3.5f, 3f, 2f, 0.5f, -1f)),
    )

    /** What the audio threads read: null = equalizer off, the sound is not touched at all. */
    @Volatile var curve: EqCurve? = null
        private set

    private val _state = MutableStateFlow(EqSettings())
    val state = _state.asStateFlow()
    private var sp: android.content.SharedPreferences? = null

    @Synchronized
    fun init(context: Context) {
        if (sp != null) return
        val p = context.applicationContext.getSharedPreferences("vibes_eq", Context.MODE_PRIVATE)
        sp = p
        val saved = p.getString("s", null)?.let { runCatching { Supa.json.decodeFromString(EqSettings.serializer(), it) }.getOrNull() }
        if (saved != null && saved.gains.size == BANDS) use(saved)
    }

    private fun use(s: EqSettings) {
        _state.value = s
        curve = if (s.enabled && s.gains.any { abs(it) >= 0.05f }) EqCurve(s.gains.toFloatArray()) else null
    }

    /** [save] = false while a finger is still dragging (heard at once, written once at the end). */
    @Synchronized
    fun update(save: Boolean = true, block: (EqSettings) -> EqSettings) {
        use(block(_state.value))
        if (save) sp?.edit()?.putString("s", Supa.json.encodeToString(EqSettings.serializer(), _state.value))?.apply()
    }

    fun pick(p: EqPreset) = update { it.copy(enabled = true, preset = p.name, gains = p.gains) }

    fun setBand(i: Int, db: Float, save: Boolean) = update(save) {
        it.copy(enabled = true, preset = null, gains = it.gains.mapIndexed { k, g -> if (k == i) db.coerceIn(-MAX_DB, MAX_DB) else g })
    }

    fun isBuiltIn(name: String) = presets.any { it.name.equals(name.trim(), true) }

    fun saveCustom(name: String) = update { s ->
        val p = EqPreset(name.trim(), s.gains)
        s.copy(preset = p.name, custom = s.custom.filter { !it.name.equals(p.name, true) } + p)
    }

    fun deleteCustom(name: String) = update { s ->
        s.copy(preset = s.preset.takeIf { it != name }, custom = s.custom.filter { it.name != name })
    }

    /** Peaking filter of one band: b0 b1 b2 a1 a2 (normalised). */
    internal fun coefficients(freq: Float, gainDb: Float, rate: Int): DoubleArray {
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2 * PI * freq / rate
        val alpha = sin(w) / (2 * Q)
        val a0 = 1 + alpha / a
        return doubleArrayOf((1 + alpha * a) / a0, -2 * cos(w) / a0, (1 - alpha * a) / a0, -2 * cos(w) / a0, (1 - alpha / a) / a0)
    }

    /** Gain in dB of a whole set of bands at [freq] (what the graph draws). */
    fun responseDb(gains: FloatArray, freq: Float, rate: Int = 44100): Float {
        val w = 2 * PI * freq / rate
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        var db = 0.0
        for (i in gains.indices) {
            if (abs(gains[i]) < 0.05f || FREQS[i] >= rate * 0.45f) continue
            val c = coefficients(FREQS[i], gains[i], rate)
            val nr = c[0] + c[1] * c1 + c[2] * c2; val ni = -(c[1] * s1 + c[2] * s2)
            val dr = 1 + c[3] * c1 + c[4] * c2; val di = -(c[3] * s1 + c[4] * s2)
            db += 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
        }
        return db.toFloat()
    }
}

/** An immutable curve; [headroom] lowers the whole song by its highest peak, so boosts never clip. */
class EqCurve(val gains: FloatArray) {
    val headroom: Float = run {
        var peak = 0f
        var f = 20f
        while (f < 20_000f) { peak = maxOf(peak, Eq.responseDb(gains, f)); f *= 1.06f }
        10f.pow(-peak / 20f)
    }
}

/** The filters of ONE audio chain. Only its audio thread may touch it. */
class EqDsp {
    private var curve: EqCurve? = null
    private var rate = 0
    private var channels = 0
    private var coefs: Array<DoubleArray> = emptyArray()
    // per band and channel, transposed direct form II: 2 numbers of memory. All the bands always have
    // their slot, so dragging one band keeps the memory of the others (no click).
    private var z = DoubleArray(0)
    private var bands = IntArray(0)

    /** Call before a block of audio. False = equalizer off: skip [process]. */
    fun prepare(sampleRate: Int, channelCount: Int): Boolean {
        val c = Eq.curve
        if (c == null) { if (curve != null) { curve = null; z.fill(0.0) }; return false }
        if (sampleRate <= 0 || channelCount <= 0) return false
        if (c !== curve || sampleRate != rate || channelCount != channels) {
            if (sampleRate != rate || channelCount != channels) z = DoubleArray(Eq.BANDS * channelCount * 2)
            val on = c.gains.indices.filter { abs(c.gains[it]) >= 0.05f && Eq.FREQS[it] < sampleRate * 0.45f }
            for (b in 0 until Eq.BANDS) if (b !in on) for (k in 0 until channelCount * 2) z[b * channelCount * 2 + k] = 0.0
            coefs = Array(on.size) { Eq.coefficients(Eq.FREQS[on[it]], c.gains[on[it]], sampleRate) }
            bands = on.toIntArray()
            curve = c; rate = sampleRate; channels = channelCount
        }
        return true
    }

    fun process(sample: Float, channel: Int): Float {
        val c = curve ?: return sample
        var x = (sample * c.headroom).toDouble()
        for (i in bands.indices) {
            val k = coefs[i]
            val s = (bands[i] * channels + channel) * 2
            val y = k[0] * x + z[s]
            z[s] = k[1] * x - k[3] * y + z[s + 1]
            z[s + 1] = k[2] * x - k[4] * y
            x = y
        }
        return x.toFloat()
    }

    fun reset() = z.fill(0.0)
}

/** The live spectrum of the equalizer page. The audio thread copies samples only while the page is open. */
object EqSpectrum {
    const val SIZE = 2048
    @Volatile var active = false
    private val ring = FloatArray(SIZE)
    @Volatile private var at = 0
    @Volatile private var lastWrite = 0L

    fun push(sample: Float) { val i = at; ring[i] = sample; at = (i + 1) and (SIZE - 1) }
    fun pushed() { lastWrite = System.currentTimeMillis() }

    /** Loudness 0..1 of [n] columns from 25 Hz to 18 kHz; all zero when nothing is playing. */
    fun read(n: Int, rate: Int = 44100): FloatArray {
        val out = FloatArray(n)
        if (System.currentTimeMillis() - lastWrite > 400) return out
        val re = DoubleArray(SIZE); val im = DoubleArray(SIZE)
        val start = at
        for (i in 0 until SIZE) re[i] = ring[(start + i) and (SIZE - 1)] * (0.5 - 0.5 * cos(2 * PI * i / (SIZE - 1)))
        fft(re, im)
        for (c in 0 until n) {
            val lo = (freqAt(c.toFloat() / n) * SIZE / rate).toInt().coerceIn(1, SIZE / 2 - 1)
            val hi = (freqAt((c + 1f) / n) * SIZE / rate).toInt().coerceIn(lo, SIZE / 2 - 1)
            var m = 0.0
            for (k in lo..hi) m = maxOf(m, sqrt(re[k] * re[k] + im[k] * im[k]) / (SIZE / 4))
            // music gets quieter towards the top: +3 dB per octave above 1 kHz so the highs are visible
            val tilt = 3 * (kotlin.math.ln(freqAt((c + 0.5f) / n) / 1000.0) / kotlin.math.ln(2.0))
            out[c] = ((20 * log10(m + 1e-9) + tilt + 66) / 60).toFloat().coerceIn(0f, 1f)
        }
        return out
    }

    /** Position 0..1 on the (logarithmic) frequency axis <-> Hz. */
    fun freqAt(x: Float): Float = 25f * (18_000f / 25f).pow(x)
    fun posOf(hz: Float): Float = (kotlin.math.ln(hz / 25f) / kotlin.math.ln(18_000f / 25f))

    /** In-place radix-2 FFT (size = power of two). */
    internal fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val a = i + k; val b = a + len / 2
                    val tr = re[b] * cr - im[b] * ci; val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                    val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t
                }
                i += len
            }
            len = len shl 1
        }
    }
}
