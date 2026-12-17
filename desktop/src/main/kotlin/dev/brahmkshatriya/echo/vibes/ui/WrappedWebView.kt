package dev.brahmkshatriya.echo.vibes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.vibes.music.WrappedWeb
import kotlinx.coroutines.runBlocking
import java.io.BufferedOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Base64
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * PC: the desktop app has no WebView, so the Wrapped film plays in its own browser window (Edge's
 * app mode on Windows: no tabs, no address bar). A tiny server on 127.0.0.1 hands it the page, the
 * user's data and takes back what the film asks for (share, save, open a chat…). It lives as long
 * as the Wrapped is open in the app, and answers only this computer.
 */
private class WrappedServer(private val payload: String, private val onAct: (String, String) -> Unit) {
    private val socket = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
    val url = "http://127.0.0.1:${socket.localPort}/wrapped/index.html?data=/data.json"
    @Volatile private var open = true

    init {
        thread(name = "wrapped-server", isDaemon = true) {
            while (open) {
                val c = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { c.use(::serve) } }
            }
        }
    }

    private fun serve(c: Socket) {
        c.soTimeout = 20_000
        val raw = c.getInputStream()
        val input = raw.bufferedReader(Charsets.ISO_8859_1)
        val line = input.readLine() ?: return
        var contentLength = 0
        var rangeStart = 0L
        while (true) {
            val h = input.readLine() ?: break
            if (h.isEmpty()) break
            if (h.startsWith("Content-Length:", ignoreCase = true))
                contentLength = h.substringAfter(':').trim().toIntOrNull()?.coerceIn(0, 16_000_000) ?: 0
            if (h.startsWith("Range:", ignoreCase = true))
                rangeStart = h.substringAfter("bytes=", "").substringBefore('-').trim().toLongOrNull() ?: 0L
        }
        // a POST body (the signature card's PNG data url is far too big for a query string)
        val bodyText = if (contentLength > 0) {
            val buf = CharArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val n = input.read(buf, read, contentLength - read)
                if (n < 0) break
                read += n
            }
            String(buf, 0, read)
        } else ""
        val target = line.split(' ').getOrNull(1) ?: "/"
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { '=' in it }
            .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val out = BufferedOutputStream(c.getOutputStream())
        fun reply(code: Int, type: String, body: ByteArray) {
            out.write(("HTTP/1.1 $code OK\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
            out.write(body); out.flush()
        }
        // the film's music video, resolved to a direct stream like on the phone; there is no
        // native->page push channel in a browser window, so the url comes back as the reply body
        // (the page's desktop shim reads it and calls window.vibesVideo itself). "" = no video.
        fun video(id: String) {
            val url = runCatching { runBlocking { WrappedWeb.resolveVideoStream(id) } }.getOrNull().orEmpty()
            reply(200, "text/plain; charset=utf-8", url.toByteArray())
        }
        when {
            path == "/data.json" -> reply(200, "application/json; charset=utf-8", payload.toByteArray())
            path == "/wrapped/video" -> {
                // local range proxy for the music video (see WrappedWeb.resolveVideoStream)
                val chunk = runCatching { WrappedWeb.videoChunk(query["id"].orEmpty(), rangeStart) }.getOrNull()
                if (chunk == null) reply(404, "text/plain", "not found".toByteArray())
                else {
                    out.write(("HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp4\r\n" +
                        "Content-Range: bytes ${chunk.start}-${chunk.end}/${chunk.cap}\r\n" +
                        "Accept-Ranges: bytes\r\nContent-Length: ${chunk.bytes.size}\r\n" +
                        "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
                    out.write(chunk.bytes); out.flush()
                }
            }
            path == "/video" -> video(query["id"].orEmpty())
            path == "/act" -> {
                val n = query["n"].orEmpty(); val a = query["a"].orEmpty()
                when (n) {
                    "video" -> video(a)
                    "haptic" -> reply(200, "text/plain", "ok".toByteArray())   // a PC does not buzz
                    "shareImage" -> { saveCard(bodyText.ifBlank { a }); reply(200, "text/plain", "ok".toByteArray()) }
                    else -> { SwingUtilities.invokeLater { onAct(n, a) }; reply(200, "text/plain", "ok".toByteArray()) }
                }
            }
            path.startsWith("/wrapped/") && ".." !in path -> {
                val bytes = javaClass.classLoader.getResourceAsStream(path.removePrefix("/"))?.use { it.readBytes() }
                if (bytes == null) reply(404, "text/plain", "not found".toByteArray())
                else reply(200, when (path.substringAfterLast('.')) {
                    "html" -> "text/html; charset=utf-8"; "json" -> "application/json"; "ttf" -> "font/ttf"; "js" -> "text/javascript"; else -> "application/octet-stream"
                }, bytes)
            }
            else -> reply(404, "text/plain", "not found".toByteArray())
        }
    }

    /** The signature card as a PNG in Pictures (opened, so it can be shared from there). */
    private fun saveCard(dataUrl: String) {
        runCatching {
            val b64 = dataUrl.substringAfter("base64,", dataUrl).trim()
            require(b64.length in 100..16_000_000)
            val bytes = Base64.getDecoder().decode(b64)
            require(bytes.size > 100 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte())
            val pictures = File(System.getProperty("user.home"), "Pictures").takeIf { it.isDirectory }
                ?: File(System.getProperty("user.home"))
            val file = File(pictures, "Vibes Wrapped.png")
            file.writeBytes(bytes)
            runCatching { java.awt.Desktop.getDesktop().open(file) }
        }
    }

    fun close() { open = false; runCatching { socket.close() } }
}

/** Opens the film in a window of its own: Edge app mode where it exists, else the default browser. */
private fun openWindow(url: String) {
    val edge = listOf(System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"), System.getenv("LOCALAPPDATA"))
        .filterNotNull().map { File(it, "Microsoft/Edge/Application/msedge.exe") }.firstOrNull { it.exists() }
    val launched = edge != null && runCatching {
        ProcessBuilder(edge.path, "--app=$url", "--window-size=500,920", "--autoplay-policy=no-user-gesture-required", "--no-first-run").start(); true
    }.getOrDefault(false)
    if (!launched) runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
}

@Composable
fun WrappedWebView(payload: String, onAction: (String, String) -> Unit) {
    val act by rememberUpdatedState(onAction)
    val server = remember(payload) { WrappedServer(payload) { n, a -> act(n, a) } }
    DisposableEffect(server) {
        openWindow(server.url)
        onDispose { server.close() }
    }
    Column(Modifier.fillMaxSize().background(Color.Black).padding(40.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Il tuo Wrapped è in onda", color = Color.White, fontWeight = FontWeight.Black, fontSize = 30.sp)
        Text("Si è aperto in una finestra tutta sua: alza il volume.", color = Color.White.copy(alpha = 0.72f), fontSize = 16.sp,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
        BigButton("Riaprilo", { openWindow(server.url) }, Modifier.padding(top = 28.dp).width(220.dp), container = Color.White, content = Color.Black)
        BigButton("Chiudi", { act("close", "") }, Modifier.padding(top = 10.dp).width(220.dp), container = Color.White.copy(alpha = 0.14f), content = Color.White)
    }
}
