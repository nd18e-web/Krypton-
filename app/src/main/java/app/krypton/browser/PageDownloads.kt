package app.krypton.browser

import android.Manifest
import android.app.AlertDialog
import android.net.Uri
import android.os.Build
import android.widget.Toast
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse

internal fun MainActivity.fetch(uri: String, isPrivate: Boolean) {
    if (!Settings(this).downloads) {
        notify(R.string.downloads_disabled)
        return
    }
    if (!isPrivate) data.record(uri)
    val flags = if (isPrivate) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
    GeckoWebExecutor(runtime).fetch(WebRequest.Builder(uri).build(), flags).accept(
        { response ->
            if (response == null || response.statusCode >= 400) {
                response?.body?.close()
                notify(R.string.download_failed)
            } else {
                offer(response, isPrivate) {}
            }
        },
        { notify(R.string.download_failed) }
    )
}

internal fun MainActivity.offer(response: WebResponse, isPrivate: Boolean, finished: () -> Unit) {
    if (!Settings(this).downloads) {
        response.body?.close()
        notify(R.string.downloads_disabled)
        finished()
        return
    }
    if (downloadDialog != null || isFinishing) {
        response.body?.close()
        finished()
        return
    }
    val strings = localized()
    val context = applicationContext
    val host = Uri.parse(response.uri).host.orEmpty()
    var accepted = false
    downloadDialog = AlertDialog.Builder(this)
        .setTitle(strings.getString(R.string.download_question))
        .setMessage(listOf(downloadName(response), host).filter { it.isNotEmpty() }.joinToString("\n\n"))
        .setPositiveButton(strings.getString(R.string.download)) { _, _ ->
            accepted = true
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
            }
            notify(R.string.downloading)
            DownloadCenter.start(context, response, isPrivate) { success ->
                if (success != null) {
                    val message = if (success) R.string.download_done else R.string.download_failed
                    Toast.makeText(context, context.localized().getString(message), Toast.LENGTH_SHORT).show()
                }
                finished()
            }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .setOnDismissListener {
            downloadDialog = null
            if (!accepted) {
                response.body?.close()
                finished()
            }
        }
        .show()
        .also(::guard)
}
