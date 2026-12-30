package app.krypton.browser

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.text.format.Formatter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class LibraryActivity : LocalizedActivity() {

    private lateinit var root: LinearLayout
    private val handler by lazy { Handler(mainLooper) }
    private val mode by lazy { intent.getStringExtra(MODE) ?: BOOKMARKS }
    private val labels = LinkedHashMap<Download, TextView>()
    private val refresh = object : Runnable {
        override fun run() {
            if (DownloadCenter.active.toList() != labels.keys.toList()) {
                show()
            } else {
                labels.forEach { (download, label) -> label.text = progressOf(download) }
            }
            handler.postDelayed(this, 700)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
    }

    override fun onStart() {
        super.onStart()
        show()
        if (mode == DOWNLOADS) handler.post(refresh)
    }

    override fun onStop() {
        handler.removeCallbacks(refresh)
        super.onStop()
    }

    private fun show() {
        root.removeAllViews()
        labels.clear()
        val title = when (mode) {
            HISTORY -> R.string.history
            DOWNLOADS -> R.string.tab_downloads
            else -> R.string.bookmarks
        }
        root.addView(TextView(this).apply {
            text = "‹  ${getString(title)}"
            textSize = 26f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(12), dp(8), dp(16))
            setOnClickListener { finish() }
        })
        if (mode == DOWNLOADS) downloads() else entries()
    }

    private fun entries() {
        val list = if (mode == HISTORY) EntryList.history(this) else EntryList.bookmarks(this)
        if (mode == HISTORY && !Settings(this).history) {
            note(getString(R.string.history_off))
            return
        }
        val entries = list.all()
        if (entries.isEmpty()) note(getString(R.string.nothing_here))
        entries.forEach { entry ->
            val name = entry.title.ifEmpty { entry.url }
            val row = entryRow(name, entry.url, CARD, { openPage(entry.url) }) {
                list.remove(entry.url)
                show()
            }
            root.addView(row, spaced())
        }
        if (mode == HISTORY && entries.isNotEmpty()) {
            root.addView(wideButton(getString(R.string.clear_list)) {
                list.clear()
                show()
            }, spaced())
        }
    }

    private fun downloads() {
        val active = DownloadCenter.active.toList()
        active.forEach { download ->
            val row = entryRow(download.name, progressOf(download), CARD, {}) { download.cancelled = true }
            labels[download] = (row.getChildAt(0) as LinearLayout).getChildAt(1) as TextView
            root.addView(row, spaced())
        }
        val files = DownloadCenter.saved(this)
        if (files.isEmpty() && active.isEmpty()) note(getString(R.string.nothing_here))
        files.forEach { file ->
            val size = Formatter.formatShortFileSize(this, file.size)
            val row = entryRow(file.name, size, CARD, { openFile(file) }) {
                DownloadCenter.forget(this, file.uri)
                show()
            }
            root.addView(row, spaced())
        }
        if (files.isNotEmpty()) {
            root.addView(wideButton(getString(R.string.clear_list)) {
                DownloadCenter.clear(this)
                show()
            }, spaced())
        }
    }

    private fun progressOf(download: Download): String {
        val done = Formatter.formatShortFileSize(this, download.done)
        val progress = if (download.total > 0) {
            "$done / ${Formatter.formatShortFileSize(this, download.total)}"
        } else {
            done
        }
        return "${getString(R.string.downloading)} $progress"
    }

    private fun note(value: String) {
        root.addView(TextView(this).apply {
            text = value
            setPadding(dp(8), dp(8), dp(8), dp(16))
        })
    }

    private fun openPage(url: String) {
        setResult(RESULT_OK, Intent().setData(Uri.parse(url)))
        finish()
    }

    private fun openFile(file: SavedDownload) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(file.uri), file.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, getString(R.string.cant_open), Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val MODE = "mode"
        const val BOOKMARKS = "bookmarks"
        const val HISTORY = "history"
        const val DOWNLOADS = "downloads"
        private const val CARD = 0xFF22222C.toInt()
    }
}
