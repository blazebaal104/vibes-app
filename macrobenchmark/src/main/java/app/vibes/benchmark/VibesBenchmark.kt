package app.vibes.benchmark

import android.os.SystemClock
import android.util.Log
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val APP = "app.vibes.music"

@RunWith(AndroidJUnit4::class)
class VibesBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()
    private val ui = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before fun permissions() {
        for (permission in listOf("POST_NOTIFICATIONS", "READ_MEDIA_AUDIO"))
            shell("pm grant $APP android.permission.$permission")
    }

    private fun shell(command: String) = ui.executeShellCommand(command)
    private fun mark() { shell("logcat -c -b main") }

    private fun awaitLine(prefix: String): String {
        val deadline = SystemClock.elapsedRealtime() + 15000
        do {
            val result = shell("logcat -b main -d -v raw -s VibesPerf:I")
                .lineSequence().lastOrNull { it.startsWith("$prefix ") }
            if (result != null) return result
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Missing $prefix in ${ui.currentPackageName}")
    }

    private fun open(key: Int, name: String): String {
        mark()
        ui.pressKeyCode(131 + key)
        return awaitLine("READY $name")
    }

    private fun position(name: String): String {
        mark()
        ui.pressKeyCode(141)
        return awaitLine("POS $name")
    }

    @Test fun cold() = startup(StartupMode.COLD)
    @Test fun warm() = startup(StartupMode.WARM)

    private fun startup(mode: StartupMode) = rule.measureRepeated(
        packageName = APP, metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.None(), startupMode = mode, iterations = 5,
        setupBlock = { pressHome(); mark() }
    ) {
        startActivityAndWait()
        awaitLine("READY home")
        SystemClock.sleep(300)
    }

    @Test fun home() = scroll("home", -1)
    @Test fun library() = scroll("library", 0)
    @Test fun search() = scroll("search", 1)
    @Test fun chat() = scroll("chat", 2)

    private fun swipe(reverse: Boolean) {
        val x = ui.displayWidth / 2
        val low = ui.displayHeight * 3 / 4
        val high = ui.displayHeight / 4
        check(ui.swipe(x, if (reverse) high else low, x, if (reverse) low else high, 55))
        SystemClock.sleep(400)
    }

    private fun scroll(name: String, key: Int) {
        var before = ""
        rule.measureRepeated(
            packageName = APP, metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.None(), startupMode = StartupMode.COLD,
            iterations = 3,
            setupBlock = {
                pressHome()
                mark()
                startActivityAndWait()
                awaitLine("READY home")
                if (key >= 0) open(key, name)
                SystemClock.sleep(1600)
                before = position(name)
            }
        ) {
            repeat(4) { swipe(name == "chat") }
            check(before != position(name)) { "$name did not scroll" }
        }
    }

    @Test fun detailsAndMemory() {
        shell("am force-stop $APP")
        mark()
        shell("monkey -p $APP -c android.intent.category.LAUNCHER 1")
        awaitLine("READY home")
        val begin = SystemClock.elapsedRealtime()
        val results = mutableListOf<String>()
        repeat(3) {
            for (key in 3..8) {
                val name = listOf("artist", "album", "player")[key % 3] + if (key > 5) "-http" else ""
                results += open(key, name)
                SystemClock.sleep(500)
                ui.pressBack()
                SystemClock.sleep(800)
            }
        }
        open(0, "library")
        var count = 0
        while (SystemClock.elapsedRealtime() - begin < 120000) swipe((count++ / 12) % 2 == 1)
        SystemClock.sleep(5000)
        val pss = Regex("TOTAL PSS:\\s+(\\d+)").find(shell("dumpsys meminfo $APP"))!!.groupValues[1]
        Log.i("VibesResults", "PSS $pss")
        results.forEach { Log.i("VibesResults", it) }
        // Persist outside the main log buffer, which is cleared between startup iterations.
        shell("echo '$pss' > /data/local/tmp/vibes-pss")
        results.forEach { shell("echo '$it' >> /data/local/tmp/vibes-open") }
    }
}
