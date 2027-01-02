package app.krypton.browser

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.mozilla.geckoview.GeckoSession
import java.io.File
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun MainActivity.render() {
    val tab = current
    val strings = localized()
    if (tab.home) {
        if (home.visibility != View.VISIBLE || browser.visibility == View.VISIBLE) {
            browser.visibility = View.INVISIBLE
            homeAddress.text.clear()
            fadeIn(home)
            wallpaper.visibility = View.VISIBLE
            loadWallpaper()
        }
    } else if (browser.visibility != View.VISIBLE) {
        home.visibility = View.GONE
        wallpaper.visibility = View.GONE
        wallpaper.setImageDrawable(null)
        wallpaperVersion = 0L
        fadeIn(browser)
    }
    if (!address.hasFocus()) address.setText(tab.url)
    val hint = strings.getString(R.string.address_hint)
    val label = if (tab.isPrivate) "${strings.getString(R.string.private_tab)} · $hint" else hint
    address.hint = label
    homeAddress.hint = label
    val tint = if (tab.isPrivate) MainActivity.PRIVATE_COLOR else Color.TRANSPARENT
    toolbar.setBackgroundColor(tint)
    home.setBackgroundColor(tint)
    val count = if (tabs.size > 99) "99+" else tabs.size.toString()
    findViewById<TextView>(R.id.tabs_count).text = count
    findViewById<TextView>(R.id.home_tabs_count).text = count
    showProgress()
    applySecure()
    back.isEnabled = switcher.visible || !tab.home
}

internal fun MainActivity.showProgress() {
    loading.progress = current.progress
    if (!fullScreen) {
        loading.visibility = if (current.progress in 1..99) View.VISIBLE else View.INVISIBLE
    }
}

internal fun MainActivity.focusSearch() {
    if (!searchRequested || !hasWindowFocus() || !homeAddress.isShown) return
    searchRequested = false
    homeAddress.requestFocus()
    getSystemService(InputMethodManager::class.java).showSoftInput(homeAddress, 0)
}

internal fun MainActivity.showMenu(anchor: View) {
    val strings = localized()
    val popup = PopupMenu(this, anchor)
    fun item(title: Int, checked: Boolean? = null, action: () -> Unit) {
        val entry = popup.menu.add(strings.getString(title))
        if (checked != null) {
            entry.isCheckable = true
            entry.isChecked = checked
        }
        entry.setOnMenuItemClickListener {
            action()
            true
        }
    }
    val tab = current
    val url = tab.url
    val page = !tab.home && url.startsWith("http")
    if (!tab.home) {
        if (tab.canGoForward) item(R.string.forward) { tab.session.goForward() }
        if (tab.progress < 100) item(R.string.stop) { tab.session.stop() }
        else item(R.string.reload) { if (tab.pending) select(tab) else tab.session.reload() }
    }
    if (page) {
        item(R.string.share) { share(url) }
        item(R.string.find_in_page) { findBar.open() }
        item(R.string.desktop_site, tab.desktop) {
            tab.desktop = !tab.desktop
            if (tab.pending) select(tab) else tab.session.reload()
            persist()
        }
        val bookmarks = EntryList.bookmarks(this)
        if (bookmarks.contains(url)) {
            item(R.string.remove_bookmark) { bookmarks.remove(url) }
        } else {
            item(R.string.add_bookmark) { bookmarks.add(Entry(tab.title, url)) }
        }
        val domain = data.domainOf(url)
        if (domain != null && !tab.isPrivate) {
            item(R.string.keep_cookies, data.isTrusted(domain)) { data.toggleTrusted(domain) }
        }
    }
    item(R.string.new_tab) { open(false) }
    item(R.string.new_private_tab) { open(true) }
    item(R.string.bookmarks) { openLibrary(LibraryActivity.BOOKMARKS) }
    item(R.string.history) { openLibrary(LibraryActivity.HISTORY) }
    item(R.string.tab_downloads) { openLibrary(LibraryActivity.DOWNLOADS) }
    if (app.ublock != null) item(R.string.ublock_settings) { openBlocker() }
    item(R.string.settings) { startActivity(Intent(this, SettingsActivity::class.java)) }
    item(R.string.clear_now) { confirmClear() }
    item(R.string.exit_and_clear) { exit() }
    menu = popup
    popup.show()
}

internal fun MainActivity.showLinkMenu(tab: Tab, element: GeckoSession.ContentDelegate.ContextElement) {
    val link = element.linkUri?.takeIf { it.startsWith("http") }
    val image = element.srcUri?.takeIf {
        element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE && it.startsWith("http")
    }
    val strings = localized()
    val actions = mutableListOf<Pair<String, () -> Unit>>()
    fun add(title: Int, action: () -> Unit) {
        actions.add(strings.getString(title) to action)
    }
    if (link != null) {
        if (!tab.isPrivate) add(R.string.open_new_tab) { openLink(link, false, tab) }
        add(R.string.open_private_tab) { openLink(link, true, tab) }
        add(R.string.copy_link) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", link))
        }
        add(R.string.share) { share(link) }
        add(R.string.download_link) { fetch(link, tab.isPrivate) }
    }
    if (image != null) add(R.string.download_image) { fetch(image, tab.isPrivate) }
    if (actions.isEmpty() || isFinishing) return
    AlertDialog.Builder(this)
        .setTitle(link ?: image)
        .setItems(actions.map { it.first }.toTypedArray()) { _, index -> actions[index].second() }
        .show()
        .also(::guard)
}

internal fun MainActivity.confirmClear() {
    val strings = localized()
    AlertDialog.Builder(this)
        .setTitle(strings.getString(R.string.clear_now))
        .setMessage(strings.getString(R.string.clear_confirm))
        .setPositiveButton(android.R.string.ok) { _, _ -> clearNow() }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
        .also(::guard)
}

internal fun MainActivity.offerUpdate() {
    if (isFinishing || isDestroyed) return
    val strings = localized()
    AlertDialog.Builder(this)
        .setTitle(strings.getString(R.string.update_available))
        .setPositiveButton(strings.getString(R.string.update)) { _, _ ->
            startActivity(
                Intent(this, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.TAB, SettingsActivity.UPDATE_TAB)
            )
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
        .also(::guard)
}

internal fun MainActivity.askForOrbot() {
    if (isFinishing || isDestroyed) return
    val strings = localized()
    AlertDialog.Builder(this)
        .setMessage(strings.getString(R.string.orbot_not_running))
        .setPositiveButton(strings.getString(R.string.open_orbot)) { _, _ ->
            val launch = packageManager.getLaunchIntentForPackage(Orbot.PACKAGE)
            if (launch == null) notify(R.string.orbot_missing) else startActivity(launch)
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
        .also(::guard)
}

internal fun MainActivity.openLibrary(mode: String) {
    library.launch(Intent(this, LibraryActivity::class.java).putExtra(LibraryActivity.MODE, mode))
}

internal fun MainActivity.openBlocker() {
    val base = app.ublock?.metaData?.baseUrl ?: return
    startActivity(Intent(this, ExtensionActivity::class.java).setData(Uri.parse("${base}popup-fenix.html")))
}

internal fun MainActivity.exit() {
    wiping = true
    store.clear()
    closed.clear()
    finishAndRemoveTask()
}

internal fun MainActivity.share(url: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    startActivity(Intent.createChooser(send, localized().getString(R.string.share)))
}

internal fun MainActivity.setFullScreen(enabled: Boolean) {
    fullScreen = enabled
    if (enabled) findBar.close()
    toolbar.visibility = if (enabled) View.GONE else View.VISIBLE
    loading.visibility = if (enabled) View.GONE else View.INVISIBLE
    WindowCompat.getInsetsController(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val bars = WindowInsetsCompat.Type.systemBars()
        if (enabled) hide(bars) else show(bars)
    }
}

internal fun MainActivity.loadWallpaper() {
    val file = File(filesDir, "wallpaper")
    val version = file.lastModified()
    if (version == wallpaperVersion) return
    wallpaperVersion = version
    if (version == 0L) {
        wallpaper.setImageDrawable(null)
        return
    }
    lifecycleScope.launch {
        val bitmap = withContext(Dispatchers.IO) { runCatching { decode(file) }.getOrNull() }
        if (wallpaperVersion == version) wallpaper.setImageBitmap(bitmap)
    }
}

internal fun MainActivity.decode(file: File): Bitmap? {
    val screen = resources.displayMetrics
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val scale = minOf(
                1f,
                maxOf(
                    screen.widthPixels.toFloat() / info.size.width,
                    screen.heightPixels.toFloat() / info.size.height
                )
            )
            val width = ceil(info.size.width * scale).toInt()
            val height = ceil(info.size.height * scale).toInt()
            decoder.setTargetSize(width, height)
            val left = (width - minOf(width, screen.widthPixels)) / 2
            val top = (height - minOf(height, screen.heightPixels)) / 2
            decoder.setCrop(
                Rect(left, top, left + minOf(width, screen.widthPixels), top + minOf(height, screen.heightPixels))
            )
        }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= screen.widthPixels &&
        bounds.outHeight / (sample * 2) >= screen.heightPixels
    ) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    return BitmapFactory.decodeFile(file.path, options)
}

internal fun MainActivity.hideKeyboard() {
    getSystemService(InputMethodManager::class.java)
        .hideSoftInputFromWindow(window.decorView.windowToken, 0)
    currentFocus?.clearFocus()
}

internal fun MainActivity.fadeIn(view: View) {
    view.alpha = 0f
    view.visibility = View.VISIBLE
    view.animate().alpha(1f).setDuration(160).start()
}

internal fun MainActivity.notify(message: Int) =
    Toast.makeText(this, localized().getString(message), Toast.LENGTH_SHORT).show()
