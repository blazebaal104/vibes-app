package android.app

import android.net.Uri

/** Downloads straight into the user's Downloads folder (no system download manager on Windows). */
class DownloadManager {
    class Request(val uri: Uri) {
        var title: CharSequence? = null
        var fileName: String? = null
        fun setTitle(t: CharSequence?) = apply { title = t }
        fun setDescription(t: CharSequence?) = this
        fun setMimeType(t: String?) = this
        fun addRequestHeader(k: String, v: String) = this
        fun setNotificationVisibility(v: Int) = this
        fun setAllowedOverMetered(b: Boolean) = this
        fun setDestinationInExternalPublicDir(dir: String, name: String) = apply { fileName = name }
        fun setDestinationInExternalFilesDir(c: android.content.Context, dir: String?, name: String) = apply { fileName = name }
        companion object { const val VISIBILITY_VISIBLE_NOTIFY_COMPLETED = 1; const val VISIBILITY_VISIBLE = 0 }
    }
    fun enqueue(r: Request): Long {
        val name = r.fileName ?: r.uri.lastPathSegment ?: "download"
        // The name can contain a sub-folder (e.g. "Vibes/x.mp3"): create it, otherwise the write fails.
        val dst = java.io.File(System.getProperty("user.home"), "Downloads").resolve(name)
        Thread {
            runCatching {
                dst.parentFile?.mkdirs()
                okhttp3.OkHttpClient().newCall(okhttp3.Request.Builder().url(r.uri.toString()).build()).execute().use { res ->
                    if (!res.isSuccessful) error("HTTP ${res.code}")
                    dst.outputStream().use { o -> res.body.byteStream().copyTo(o) }
                }
                android.widget.Toast.show("Scaricato in Download: $name")
            }.onFailure {
                runCatching { if (dst.exists() && dst.length() == 0L) dst.delete() }
                android.widget.Toast.show("Download non riuscito: ${it.message ?: "errore"}")
            }
        }.start()
        return System.currentTimeMillis()
    }
}

open class Activity : android.content.Context()
open class Service : android.content.Context()
class Notification
class PendingIntent { companion object { const val FLAG_IMMUTABLE = 1; const val FLAG_UPDATE_CURRENT = 2 } }
