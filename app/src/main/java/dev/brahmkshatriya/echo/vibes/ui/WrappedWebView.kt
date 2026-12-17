package dev.brahmkshatriya.echo.vibes.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Base64
import android.view.HapticFeedbackConstants
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.brahmkshatriya.echo.vibes.music.WrappedWeb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/*
 * Phone: the Wrapped film plays in a WebView in a window of its own (WrappedActivity), not inside
 * the Compose UI: there, on some phones, the page ran (its canvas was drawn) but nothing reached the
 * screen. The page is served from the app's assets under a real https origin
 * (appassets.androidplatform.net, never reaches the network) so the music video embeds accept it;
 * the page talks back through VibesBridge.act(name, arg).
 */
private const val ORIGIN = "https://appassets.androidplatform.net/"

@Composable
fun WrappedWebView(payload: String, onAction: (String, String) -> Unit) {
    val context = LocalContext.current
    val act by rememberUpdatedState(onAction)
    DisposableEffect(payload) {
        WrappedActivity.payload = payload
        WrappedActivity.onAction = { n, a -> act(n, a) }
        context.startActivity(Intent(context, WrappedActivity::class.java).apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        onDispose {
            // the app closed the Wrapped (or it failed): its window goes too, without calling back
            WrappedActivity.onAction = null
            WrappedActivity.current?.finish()
        }
    }
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black))
}

class WrappedActivity : ComponentActivity() {
    companion object {
        @Volatile var payload: String? = null
        @Volatile var onAction: ((String, String) -> Unit)? = null
        @Volatile var current: WrappedActivity? = null
    }

    private var web: WebView? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val p = payload
        if (p == null) { finish(); return }   // process restarted: nothing to play
        current = this
        window.decorView.setBackgroundColor(Color.BLACK)
        val w = filmView(this, p) { n, a -> handle(n, a) }
        web = w
        setContentView(w)
    }

    private fun handle(name: String, arg: String) {
        when (name) {
            "close" -> finish()
            "share" -> runCatching {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, arg), "Condividi il tuo Wrapped"))
            }
            // the film wants this music video inside itself: resolve a direct stream (no YouTube
            // iframe/chrome) and hand it back; "" tells the page to fall back to cover + preview
            "video" -> scope.launch {
                val url = runCatching { WrappedWeb.resolveVideoStream(arg) }.getOrNull().orEmpty()
                web?.evaluateJavascript(
                    "window.vibesVideo&&window.vibesVideo(${JSONObject.quote(arg)},${JSONObject.quote(url)})", null,
                )
            }
            "haptic" -> haptic(arg)
            "shareImage" -> shareImage(arg)
            "chat", "friends" -> { onAction?.invoke(name, arg); finish() }
            else -> onAction?.invoke(name, arg)
        }
    }

    /** tap = a tick under the finger, reveal = a soft double pulse, shatter = a short rattle. */
    private fun haptic(kind: String) {
        runCatching {
            // a tap is ordinary touch feedback (respects the system setting); the two big
            // moments get their own vibration patterns below
            if (kind == "tap") {
                web?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                return
            }
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(VibratorManager::class.java))?.defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
            } ?: return
            if (!vibrator.hasVibrator()) return
            val (timings, amplitudes) = when (kind) {
                "reveal" -> longArrayOf(0, 18, 70, 28) to intArrayOf(0, 90, 0, 160)
                "shatter" -> longArrayOf(0, 25, 35, 25, 35, 45) to intArrayOf(0, 200, 0, 160, 0, 255)
                else -> longArrayOf(0, 12) to intArrayOf(0, 70)
            }
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
        }
    }

    /** The signature card, rendered by the film as a PNG data url: share it as a real image. */
    private fun shareImage(dataUrl: String) {
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val b64 = dataUrl.substringAfter("base64,", dataUrl).trim()
                    require(b64.length in 100..16_000_000) { "shareImage: bad size" }
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    require(bytes.size > 100 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) { "shareImage: not a png" }
                    val dir = File(cacheDir, "wrapped_share").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }   // only the latest card is kept
                    val file = File(dir, "vibes-wrapped.png")
                    file.writeBytes(bytes)
                    FileProvider.getUriForFile(this@WrappedActivity, "$packageName.provider", file)
                }.getOrNull()
            } ?: return@launch
            runCatching {
                val send = Intent(Intent.ACTION_SEND).setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(send, "Condividi il tuo Wrapped"))
            }
        }
    }

    override fun onPause() {
        super.onPause()
        web?.run { evaluateJavascript("window.vibesPause&&window.vibesPause()", null); onPause() }
    }

    override fun onResume() { super.onResume(); web?.onResume() }

    override fun onDestroy() {
        scope.cancel()
        web?.run { stopLoading(); loadUrl("about:blank"); removeJavascriptInterface("VibesBridge"); destroy() }
        web = null
        if (current === this) current = null
        if (isFinishing) onAction?.invoke("closed", "")
        super.onDestroy()
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
private fun filmView(context: Context, payload: String, act: (String, String) -> Unit): WebView {
    val served = AtomicInteger()
    return WebView(context).apply {
        setBackgroundColor(Color.BLACK)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
        overScrollMode = WebView.OVER_SCROLL_NEVER
        addJavascriptInterface(object {
            @JavascriptInterface fun act(name: String, arg: String) { post { act(name, arg) } }
        }, "VibesBridge")
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (url.host != "appassets.androidplatform.net") return null
                served.incrementAndGet()
                val path = url.path.orEmpty().trimStart('/')
                if (path == "wrapped/data.json") return WebResourceResponse("application/json", "utf-8", payload.byteInputStream())
                if (path == "wrapped/video") {
                    // local range proxy for the music video (see WrappedWeb.resolveVideoStream)
                    val id = url.getQueryParameter("id").orEmpty()
                    val range = request.requestHeaders["Range"] ?: request.requestHeaders["range"]
                    val start = range?.substringAfter("bytes=", "")?.substringBefore('-')?.toLongOrNull() ?: 0L
                    val chunk = runCatching { WrappedWeb.videoChunk(id, start) }.getOrNull()
                        ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), null)
                    return WebResourceResponse("video/mp4", null, 206, "Partial Content", mapOf(
                        "Content-Range" to "bytes ${chunk.start}-${chunk.end}/${chunk.cap}",
                        "Accept-Ranges" to "bytes",
                        "Content-Length" to chunk.bytes.size.toString(),
                    ), chunk.bytes.inputStream())
                }
                if (!path.startsWith("wrapped/") || ".." in path) return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), null)
                val mime = when (path.substringAfterLast('.')) {
                    "html" -> "text/html"; "js" -> "text/javascript"; "json" -> "application/json"; "css" -> "text/css"
                    "ttf" -> "font/ttf"; "png" -> "image/png"; "jpg" -> "image/jpeg"; else -> "application/octet-stream"
                }
                return runCatching { WebResourceResponse(mime, "utf-8", context.assets.open(path)) }.getOrNull()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.host != "appassets.androidplatform.net"   // nothing navigates the film away

            override fun onPageFinished(view: WebView, url: String) {
                if (url.startsWith("about:")) return
                val wv = runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull()
                act("diag", "pagina caricata · file serviti ${served.get()} · WebView $wv · ${view.width}×${view.height}")
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) act("error", "load ${request.url}: ${error.errorCode} ${error.description}")
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR)
                    act("error", "console: ${m.message()} @${m.sourceId().substringAfterLast('/')}:${m.lineNumber()}")
                return true
            }
        }
        // loaded once the window has its real size (and the status bar height is known)
        addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                if (r - l <= 0 || b - t <= 0) return
                removeOnLayoutChangeListener(this)
                val insets = ViewCompat.getRootWindowInsets(v)
                val top = insets?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
                val bottom = insets?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
                val safeTop = top / resources.displayMetrics.density
                val safeBottom = bottom / resources.displayMetrics.density
                post { loadUrl(ORIGIN + "wrapped/index.html?data=data.json&top=$safeTop&bottom=$safeBottom") }
            }
        })
    }
}
