package app.krypton.browser

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val BUFFER = 64 * 1024

private fun Map<String, String>.header(name: String) =
    entries.firstOrNull { it.key.equals(name, true) }?.value

internal fun contentType(headers: Map<String, String>) = headers.header("Content-Type")?.substringBefore(';')?.trim()
    ?.takeUnless { it.equals("application/octet-stream", true) }

internal fun contentLength(headers: Map<String, String>) = headers.header("Content-Length")?.toLongOrNull()
    ?.takeIf { headers.header("Content-Encoding") == null } ?: -1L

fun downloadName(response: WebResponse): String = URLUtil.guessFileName(
    response.uri, response.headers.header("Content-Disposition"), contentType(response.headers)
)

class Download(val name: String, val mime: String, val total: Long) {
    @Volatile var done = 0L
    @Volatile var cancelled = false
    @Volatile var listed = true
}

class SavedDownload(val name: String, val uri: String, val mime: String, val size: Long)

object DownloadCenter {

    val active = CopyOnWriteArrayList<Download>()

    fun start(context: Context, response: WebResponse, isPrivate: Boolean, onDone: (Boolean?) -> Unit) {
        val app = context.applicationContext
        val name = downloadName(response)
        val mime = contentType(response.headers)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val download = Download(name, mime, contentLength(response.headers))
        active.add(download)
        app.startForegroundService(Intent(app, DownloadService::class.java))
        (app as KryptonApp).scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { response.body!!.use { write(app, it, download) } }
            }
            active.remove(download)
            if (active.isEmpty()) DownloadService.instance?.stopSelf()
            result.onSuccess { uri ->
                if (!isPrivate && download.listed) add(app, SavedDownload(name, uri.toString(), mime, download.done))
            }
            onDone(if (download.cancelled) null else result.isSuccess)
        }
    }

    fun saved(context: Context): List<SavedDownload> = decode(prefs(context).getString("files", null))

    internal fun decode(text: String?): List<SavedDownload> = runCatching {
        val json = JSONArray(text ?: "[]")
        (0 until json.length()).map {
            val item = json.getJSONObject(it)
            SavedDownload(item.getString("name"), item.getString("uri"), item.getString("mime"), item.optLong("size"))
        }
    }.getOrDefault(emptyList())

    fun forget(context: Context, uri: String) = store(context, saved(context).filter { it.uri != uri })

    fun clear(context: Context) = store(context, emptyList())

    fun unlist() = active.forEach { it.listed = false }

    private fun add(context: Context, file: SavedDownload) =
        store(context, (listOf(file) + saved(context)).take(200))

    private fun prefs(context: Context) = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    private fun store(context: Context, files: List<SavedDownload>) {
        prefs(context).edit().putString("files", encode(files)).apply()
    }

    internal fun encode(files: List<SavedDownload>): String {
        val json = JSONArray()
        files.forEach {
            json.put(JSONObject().put("name", it.name).put("uri", it.uri).put("mime", it.mime).put("size", it.size))
        }
        return json.toString()
    }

    internal fun copy(input: InputStream, output: OutputStream, download: Download) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            check(!download.cancelled)
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
            download.done += count
        }
        check(download.done >= download.total)
    }

    private fun write(context: Context, input: InputStream, download: Download): Uri {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, download.name)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            try {
                resolver.openOutputStream(uri)!!.use { copy(input, it, download) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri
        }
        val folder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        var file = File(folder, download.name)
        var number = 1
        while (!file.createNewFile()) file = File(folder, "${number++}-${download.name}")
        try {
            file.outputStream().use { copy(input, it, download) }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }
}
