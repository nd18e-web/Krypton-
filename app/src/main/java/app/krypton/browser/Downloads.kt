package app.krypton.browser

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.URLUtil
import org.mozilla.geckoview.WebResponse
import java.io.File
import kotlin.concurrent.thread

fun Context.save(response: WebResponse, onDone: (Boolean) -> Unit) {
    val app = applicationContext
    fun header(name: String) = response.headers.entries.firstOrNull { it.key.equals(name, true) }?.value
    val type = header("Content-Type")?.substringBefore(';')?.trim()
        ?.takeUnless { it.equals("application/octet-stream", true) }
    val name = URLUtil.guessFileName(response.uri, header("Content-Disposition"), type)
    thread {
        val result = runCatching {
            response.body!!.use { input ->
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = app.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                    try {
                        resolver.openOutputStream(uri)!!.use { input.copyTo(it) }
                        values.clear()
                        values.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                } else {
                    val folder = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    var file = File(folder, name)
                    var copy = 1
                    while (file.exists()) file = File(folder, "${copy++}-$name")
                    try {
                        file.outputStream().use { input.copyTo(it) }
                    } catch (e: Exception) {
                        file.delete()
                        throw e
                    }
                }
            }
        }
        app.mainExecutorCompat { onDone(result.isSuccess) }
    }
}

private fun Context.mainExecutorCompat(block: () -> Unit) {
    android.os.Handler(mainLooper).post(block)
}
