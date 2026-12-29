package dev.brahmkshatriya.echo.vibes

import dev.brahmkshatriya.echo.vibes.music.Eq
import dev.brahmkshatriya.echo.vibes.music.EqDsp
import dev.brahmkshatriya.echo.vibes.music.EqSpectrum
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class EqualizerTest {
    @After fun off() { Eq.update { it.copy(enabled = false, preset = "Piatto", gains = List(Eq.BANDS) { 0f }) } }

    private fun gainDb(freq: Float, rate: Int): Double {
        val dsp = EqDsp()
        assertTrue(dsp.prepare(rate, 2))
        var a = 0.0; var b = 0.0
        for (i in 0 until rate) {
            val x = (0.25 * sin(2 * PI * freq * i / rate)).toFloat()
            val y = dsp.process(x, 0); dsp.process(-x, 1)
            if (i > rate / 2) { a += x * x; b += y * y }
        }
        return 20 * log10(sqrt(b / a))
    }

    @Test fun `flat or switched off leaves the sound alone`() {
        Eq.pick(Eq.presets.first { it.name == "Piatto" })
        assertFalse(EqDsp().prepare(44100, 2))
        Eq.pick(Eq.presets.first { it.name == "Rock" }); Eq.update { it.copy(enabled = false) }
        assertFalse(EqDsp().prepare(44100, 2))
    }

    @Test fun `every preset sounds like its drawn curve and never clips`() {
        for (rate in listOf(44100, 48000)) for (p in Eq.presets.drop(1)) {
            Eq.pick(p)
            val head = 20 * log10(Eq.curve!!.headroom.toDouble())
            for (f in listOf(62f, 440f, 1000f, 5000f)) {
                val got = gainDb(f, rate)
                assertEquals("${p.name} $f Hz @$rate", Eq.responseDb(p.gains.toFloatArray(), f, rate) + head, got, 0.15)
                assertTrue("${p.name} $f Hz: $got dB", got <= 0.15)
            }
        }
    }

    @Test fun `extreme curve stays stable`() {
        Eq.update { it.copy(enabled = true, gains = List(Eq.BANDS) { i -> if (i % 2 == 0) 12f else -12f }) }
        val dsp = EqDsp(); dsp.prepare(44100, 2)
        val r = java.util.Random(1)
        repeat(200_000) { val y = dsp.process(r.nextFloat() * 2 - 1, it and 1); assertTrue(y.isFinite() && abs(y) < 4) }
    }

    @Test fun `spectrum finds the note that plays`() {
        for (hz in listOf(100f, 1000f, 8000f)) {
            for (i in 0 until EqSpectrum.SIZE) EqSpectrum.push((0.5 * sin(2 * PI * hz * i / 44100)).toFloat())
            EqSpectrum.pushed()
            val bars = EqSpectrum.read(48)
            val top = bars.indices.maxByOrNull { bars[it] }!!
            assertTrue("$hz Hz -> column $top", abs(top - EqSpectrum.posOf(hz) * 48) <= 3)
        }
    }
}
