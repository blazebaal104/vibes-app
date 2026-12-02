package dev.brahmkshatriya.echo.vibes.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Phone: the Wrapped film in a WebView. The page is served from the app's assets under a real https
 * origin (appassets.androidplatform.net, never reaches the network) so the music video embeds
 * accept it; the page talks back through VibesBridge.act(name, arg).
 */
private const val ORIGIN = "https://appassets.androidplatform.net/"

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun WrappedWebView(payload: String, onAction: (String, String) -> Unit) {
    val context = LocalContext.current
    val act by rememberUpdatedState(onAction)
    val density = LocalDensity.current
    val safeTop = WindowInsets.statusBars.getTop(density) / density.density   // CSS px = dp in a WebView
    val lifecycle = remember(context) {
        var c: android.content.Context? = context
        while (c != null && c !is LifecycleOwner) c = (c as? android.content.ContextWrapper)?.baseContext
        (c as? LifecycleOwner)?.lifecycle
    }

    val served = remember { java.util.concurrent.atomic.AtomicInteger() }
    val web = remember {
        WebView(context).apply {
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
                    served.incrementAndGet()
                    if (url.host != "appassets.androidplatform.net") return null
                    val path = url.path.orEmpty().trimStart('/')
                    if (path == "wrapped/data.json") return WebResourceResponse("application/json", "utf-8", payload.byteInputStream())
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
                    val wv = runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull()
                    act("diag", "pagina caricata · file serviti ${served.get()} · WebView $wv · ${view.width}×${view.height}")
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                    if (request.isForMainFrame) act("error", "load ${request.url}: ${error.errorCode} ${error.description}")
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                    if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR)
                        act("error", "console: ${m.message()} @${m.sourceId().substringAfterLast('/')}:${m.lineNumber()}")
                    return true
                }
            }
            // the data travels as a file of the page (no script injection); the page is loaded once the
            // WebView has its real size, so the film never lays itself out on a 0×0 screen
            val url = ORIGIN + "wrapped/index.html?data=data.json&top=$safeTop"
            if (width > 0 && height > 0) loadUrl(url) else addOnLayoutChangeListener(object : android.view.View.OnLayoutChangeListener {
                override fun onLayoutChange(v: android.view.View, l: Int, t: Int, r: Int, b: Int, oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                    if (r - l > 0 && b - t > 0) { removeOnLayoutChangeListener(this); post { loadUrl(url) } }
                }
            })
        }
    }
    DisposableEffect(lifecycle) {
        // the soundtrack stops with the app in the background
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> { web.onPause(); web.evaluateJavascript("window.vibesPause&&window.vibesPause()", null) }
                Lifecycle.Event.ON_RESUME -> web.onResume()
                else -> {}
            }
        }
        lifecycle?.addObserver(obs)
        onDispose {
            lifecycle?.removeObserver(obs)
            web.stopLoading(); web.loadUrl("about:blank"); web.removeJavascriptInterface("VibesBridge"); web.destroy()
        }
    }
    AndroidView({ web }, Modifier.fillMaxSize())
}
