package app.krypton.browser

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.ceil

class MainActivity : LocalizedActivity(), TabSwitcher.Actions {

    private val tabs = mutableListOf<Tab>()
    private lateinit var current: Tab
    private var attached: Tab? = null
    private val closed = ArrayDeque<Entry>()
    private val app get() = application as KryptonApp
    private val runtime get() = app.runtime
    private var downloadDialog: AlertDialog? = null
    private var menu: PopupMenu? = null
    private val permissions = SitePermissions(this)
    private val prompts = Prompts(this)
    private val library = registerForActivityResult(StartActivityForResult()) { result ->
        result.data?.dataString?.let(::load)
    }
    private lateinit var gecko: GeckoView
    private lateinit var address: EditText
    private lateinit var homeAddress: EditText
    private lateinit var home: View
    private lateinit var browser: View
    private lateinit var toolbar: View
    private lateinit var loading: ProgressBar
    private lateinit var wallpaper: ImageView
    private lateinit var findBar: FindBar
    private lateinit var switcher: TabSwitcher
    private var wallpaperVersion = 0L
    private lateinit var data: BrowsingData
    private lateinit var store: TabStore
    private var ready = false
    private var starting = false
    private var fullScreen = false
    private var wiping = false
    private var searchRequested = false
    private val allowedHosts = mutableSetOf<String>()

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            val parent = current.parent
            when {
                switcher.visible -> {
                    switcher.hide()
                    render()
                }
                fullScreen -> current.session.exitFullScreen()
                findBar.visible -> findBar.close()
                current.canGoBack -> current.session.goBack()
                parent != null && parent in tabs -> close(current)
                else -> goHome()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = Settings(this)
        if (!settings.onboarded) {
            startActivity(Intent(this, OnboardingActivity::class.java).setData(intent.data))
            finish()
            return
        }
        setContentView(R.layout.activity_main)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        address = findViewById(R.id.address)
        homeAddress = findViewById(R.id.home_address)
        home = findViewById(R.id.home)
        browser = findViewById(R.id.browser)
        toolbar = findViewById(R.id.toolbar)
        loading = findViewById(R.id.loading)
        wallpaper = findViewById(R.id.wallpaper)
        gecko = findViewById(R.id.gecko)
        findBar = FindBar(findViewById(R.id.find_bar)) { current.session }
        switcher = TabSwitcher(this, findViewById(R.id.switcher), findViewById(R.id.switcher_list), this)
        File(cacheDir, "update.apk").delete()
        onBackPressedDispatcher.addCallback(this, back)
        data = BrowsingData(this, runtime.storageController)
        store = TabStore(this)

        address.setOnFocusChangeListener { _, focused ->
            if (!focused) address.setText(current.url)
        }
        listOf(address, homeAddress).forEach { field ->
            field.setOnEditorActionListener { view, actionId, _ ->
                if (actionId != EditorInfo.IME_ACTION_GO) return@setOnEditorActionListener false
                load(view.text.toString())
                true
            }
        }
        listOf(R.id.menu, R.id.home_menu).forEach { id ->
            findViewById<View>(id).setOnClickListener { showMenu(it) }
        }
        listOf(R.id.tabs, R.id.home_tabs).forEach { id ->
            findViewById<View>(id).setOnClickListener { showTabs() }
        }

        var selected: Tab? = null
        if (settings.restoreTabs) {
            val (saved, index) = store.load()
            saved.forEach(::register)
            selected = saved.getOrNull(index)
        } else {
            store.clear()
        }
        current = selected ?: newTab()
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            intent.dataString?.let(::prepareExternal)
            if (intent.action == SearchWidget.ACTION_SEARCH) prepareSearch()
        }
        if (settings.phishing) thread { Phishing.load(applicationContext) }
        select(current)
        startUp()
        checkOrbot()
    }

    private fun startUp() {
        if (starting || ready) return
        starting = true
        val extensions = runtime.webExtensionController
        data.clear()
            .then { extensions.ensureBuiltIn("resource://android/assets/ublock/", "uBlock0@raymondhill.net") }
            .accept(
                { extension ->
                    if (extension == null) {
                        failed(null)
                    } else {
                        extensions.setAllowedInPrivateBrowsing(extension, true).accept(
                            { started(it ?: extension) },
                            {
                                Log.e("Krypton", "Private browsing permission failed", it)
                                started(extension)
                            }
                        )
                    }
                },
                { failed(it) }
            )
    }

    private fun started(extension: WebExtension) {
        app.ublock = extension
        starting = false
        ready = true
        if (!isDestroyed && current.pending) select(current)
        background()
    }

    private fun background() {
        val context = applicationContext
        val settings = Settings(context)
        val check = settings.autoUpdate && BuildConfig.REPOSITORY.isNotEmpty() &&
            System.currentTimeMillis() - settings.lastUpdateCheck > UPDATE_INTERVAL
        thread {
            if (settings.phishing) Phishing.refresh(context)
            if (!check) return@thread
            val result = runCatching { Updater.newerRelease(context) }
            if (result.isSuccess) settings.lastUpdateCheck = System.currentTimeMillis()
            if (result.getOrNull() != null) runOnUiThread { offerUpdate() }
        }
    }

    private fun offerUpdate() {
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

    private fun checkOrbot() {
        if (!Settings(this).tor) return
        sendBroadcast(
            Intent("org.torproject.android.intent.action.START")
                .setPackage(Orbot.PACKAGE)
                .putExtra("org.torproject.android.intent.extra.PACKAGE_NAME", packageName)
        )
        thread {
            SystemClock.sleep(3000)
            if (!Orbot.running()) runOnUiThread { askForOrbot() }
        }
    }

    private fun askForOrbot() {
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

    private fun failed(error: Throwable?) {
        starting = false
        Log.e("Krypton", "Startup failed", error)
        notify(R.string.error_load)
    }

    private fun register(tab: Tab) {
        configure(tab.session)
        tabs.add(tab)
    }

    private fun newTab(isPrivate: Boolean = false, parent: Tab? = null) =
        Tab(isPrivate, parent).also(::register)

    private fun tabOf(session: GeckoSession) = tabs.firstOrNull { it.session === session }

    private fun configure(session: GeckoSession) {
        session.permissionDelegate = permissions
        session.promptDelegate = prompts
        session.navigationDelegate = navigation
        session.progressDelegate = progress
        session.contentDelegate = content
    }

    private fun select(tab: Tab, openSession: Boolean) {
        findBar.close()
        switcher.hide()
        hideKeyboard()
        current = tab
        homeAddress.setText("")
        if (attached !== tab) detach()
        if (!tab.home) {
            attach(tab, openSession)
            if (tab.pending && ready) {
                tab.pending = false
                val saved = tab.state
                if (saved != null) tab.session.restoreState(saved) else tab.session.loadUri(tab.url)
            } else if (tab.pending) {
                startUp()
            }
        }
        render()
        persist()
    }

    private fun attach(tab: Tab, openSession: Boolean = true) {
        if (attached === tab) return
        detach()
        if (openSession && !tab.session.isOpen) tab.session.open(runtime)
        gecko.setSession(tab.session)
        runtime.webExtensionController.setTabActive(tab.session, true)
        tabs.forEach { if (it.session.isOpen) it.session.setActive(it === tab || it === tab.parent) }
        attached = tab
        tab.used = SystemClock.elapsedRealtime()
        trim(LIVE_TABS)
    }

    private fun trim(keep: Int) {
        val busy = setOfNotNull(current, current.parent?.takeIf { it in tabs })
        tabs.filter { tab ->
            tab.session.isOpen && tab !in busy && tab.state != null &&
                tab.parent.let { it == null || it !in tabs } && tabs.none { it.parent === tab }
        }
            .sortedByDescending { it.used }
            .drop(maxOf(0, keep - busy.size))
            .forEach {
                it.unload()
                configure(it.session)
            }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::current.isInitialized && level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) trim(1)
    }

    private fun detach() {
        val tab = attached ?: return
        if (fullScreen) tab.session.exitFullScreen()
        setFullScreen(false)
        tab.used = SystemClock.elapsedRealtime()
        gecko.releaseSession()
        runtime.webExtensionController.setTabActive(tab.session, false)
        if (current.parent !== tab && tab.session.isOpen) tab.session.setActive(false)
        attached = null
    }

    private fun render() {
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
        val tint = if (tab.isPrivate) PRIVATE_COLOR else Color.TRANSPARENT
        toolbar.setBackgroundColor(tint)
        home.setBackgroundColor(tint)
        val count = if (tabs.size > 99) "99+" else tabs.size.toString()
        findViewById<TextView>(R.id.tabs_count).text = count
        findViewById<TextView>(R.id.home_tabs_count).text = count
        showProgress()
        applySecure()
        back.isEnabled = switcher.visible || !tab.home
    }

    override fun secure() = super.secure() || tabs.any { it.isPrivate }

    private fun showProgress() {
        loading.progress = current.progress
        if (!fullScreen) {
            loading.visibility = if (current.progress in 1..99) View.VISIBLE else View.INVISIBLE
        }
    }

    private fun persist() {
        if (!wiping && Settings(this).restoreTabs) store.save(tabs, current)
    }

    private fun prepareExternal(link: String) {
        if (!current.home || current.isPrivate) current = newTab()
        current.url = resolve(link)
        current.home = false
        current.pending = true
    }

    private fun prepareSearch() {
        if (!current.home || current.isPrivate) current = newTab()
        searchRequested = true
    }

    private fun focusSearch() {
        if (!searchRequested || !hasWindowFocus() || !homeAddress.isShown) return
        searchRequested = false
        homeAddress.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(homeAddress, 0)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && searchRequested) home.post { focusSearch() }
    }

    override fun onUnlocked() {
        if (searchRequested) home.post { focusSearch() }
    }

    private fun resolve(text: String) = addressFrom(text) ?: Settings(this).searchEngine.urlFor(text)

    private fun load(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        hideKeyboard()
        val tab = current
        tab.home = false
        tab.url = resolve(text)
        tab.state = null
        tab.pending = !ready
        if (ready) {
            attach(tab)
            tab.session.loadUri(tab.url)
        } else {
            startUp()
        }
        render()
        persist()
    }

    private fun goHome() {
        findBar.close()
        detach()
        current.goHome()
        configure(current.session)
        render()
        persist()
    }

    private fun showTabs() {
        findBar.close()
        hideKeyboard()
        switcher.show(tabs, current, closed.isNotEmpty())
        back.isEnabled = true
    }

    override fun select(tab: Tab) = select(tab, true)

    override fun close(tab: Tab) {
        val showing = switcher.visible
        remove(tab, true)
        tab.session.close()
        if (showing) showTabs()
    }

    override fun open(isPrivate: Boolean) {
        select(newTab(isPrivate))
    }

    override fun reopen() {
        val entry = closed.removeFirstOrNull() ?: return
        val tab = if (current.home && !current.isPrivate) current else newTab()
        tab.url = entry.url
        tab.title = entry.title
        tab.home = false
        tab.pending = true
        select(tab)
    }

    override fun closeAll() {
        tabs.toList().forEach {
            remember(it)
            if (attached === it) detach()
            tabs.remove(it)
            it.session.close()
        }
        select(newTab())
    }

    private fun confirmClear() {
        val strings = localized()
        AlertDialog.Builder(this)
            .setTitle(strings.getString(R.string.clear_now))
            .setMessage(strings.getString(R.string.clear_confirm))
            .setPositiveButton(android.R.string.ok) { _, _ -> clearNow() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
            .also(::guard)
    }

    private fun clearNow() {
        findBar.close()
        detach()
        tabs.forEach { it.session.close() }
        tabs.clear()
        closed.clear()
        allowedHosts.clear()
        store.clear()
        EntryList.history(this).clear()
        DownloadCenter.clear(this)
        DownloadCenter.unlist()
        current = newTab()
        select(current)
        data.clear().accept({ notify(R.string.cleared) }, { notify(R.string.clear_failed) })
    }

    private fun remember(tab: Tab) {
        if (tab.isPrivate || !tab.url.startsWith("http")) return
        closed.addFirst(Entry(tab.title, tab.url))
        while (closed.size > 10) closed.removeLast()
    }

    private fun remove(tab: Tab, keep: Boolean) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        if (keep) remember(tab)
        val wasCurrent = tab === current
        if (attached === tab) detach()
        tabs.removeAt(index)
        if (tabs.isEmpty()) newTab()
        if (wasCurrent) {
            select(tab.parent?.takeIf { it in tabs } ?: tabs[index.coerceAtMost(tabs.lastIndex)])
        } else {
            render()
            persist()
        }
    }

    private fun restore(dead: GeckoSession, keepState: Boolean) {
        val tab = tabOf(dead) ?: return
        if (attached === tab) {
            setFullScreen(false)
            gecko.releaseSession()
            attached = null
        }
        tab.revive(keepState)
        configure(tab.session)
        if (tab === current) select(tab)
    }

    private fun showMenu(anchor: View) {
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
            else item(R.string.reload) { tab.session.reload() }
        }
        if (page) {
            item(R.string.share) { share(url) }
            item(R.string.find_in_page) { findBar.open() }
            item(R.string.desktop_site, tab.desktop) {
                tab.desktop = !tab.desktop
                tab.session.reload()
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

    private fun openLibrary(mode: String) {
        library.launch(Intent(this, LibraryActivity::class.java).putExtra(LibraryActivity.MODE, mode))
    }

    private fun openBlocker() {
        val base = app.ublock?.metaData?.baseUrl ?: return
        startActivity(Intent(this, ExtensionActivity::class.java).setData(Uri.parse("${base}popup-fenix.html")))
    }

    private fun exit() {
        wiping = true
        store.clear()
        closed.clear()
        finishAndRemoveTask()
    }

    private fun share(url: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
        startActivity(Intent.createChooser(send, localized().getString(R.string.share)))
    }

    private fun showLinkMenu(tab: Tab, element: GeckoSession.ContentDelegate.ContextElement) {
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

    private fun openLink(link: String, isPrivate: Boolean, parent: Tab) {
        val tab = newTab(isPrivate, parent)
        tab.url = link
        tab.home = false
        tab.pending = true
        select(tab)
    }

    private fun fetch(uri: String, isPrivate: Boolean) {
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

    private fun offer(response: WebResponse, isPrivate: Boolean, finished: () -> Unit) {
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
                DownloadCenter.start(this, response, isPrivate) { success ->
                    if (success != null) {
                        notify(if (success) R.string.download_done else R.string.download_failed)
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

    private val content = object : GeckoSession.ContentDelegate {
        override fun onCrash(session: GeckoSession) = restore(session, false)

        override fun onKill(session: GeckoSession) = restore(session, true)

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            if (session === current.session) setFullScreen(fullScreen)
        }

        override fun onTitleChange(session: GeckoSession, title: String?) {
            val tab = tabOf(session) ?: return
            val text = title.orEmpty()
            if (tab.title == text) return
            tab.title = text
            if (text.isNotEmpty() && !tab.isPrivate && Settings(this@MainActivity).history) {
                EntryList.history(this@MainActivity).rename(tab.url, text)
            }
            persist()
        }

        override fun onContextMenu(
            session: GeckoSession,
            screenX: Int,
            screenY: Int,
            element: GeckoSession.ContentDelegate.ContextElement
        ) {
            val tab = tabOf(session) ?: return
            if (tab === current) showLinkMenu(tab, element)
        }

        override fun onCloseRequest(session: GeckoSession) {
            val tab = tabOf(session) ?: return
            if (tab.parent == null) return
            remove(tab, false)
            tab.session.close()
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            val tab = tabOf(session)
            val empty = tab?.takeIf { it.parent != null && !it.loaded }
            empty?.let { remove(it, false) }
            offer(response, tab?.isPrivate == true) { empty?.session?.close() }
        }
    }

    private val progress = object : GeckoSession.ProgressDelegate {
        override fun onProgressChange(session: GeckoSession, progress: Int) {
            val tab = tabOf(session) ?: return
            tab.progress = progress
            if (tab === current) showProgress()
        }

        override fun onPageStart(session: GeckoSession, url: String) {
            val tab = tabOf(session) ?: return
            tab.progress = 5
            if (url.startsWith("data:") || url == "about:blank") return
            tab.title = ""
            tab.failed = false
            tab.requested = url
            if (!tab.isPrivate) data.record(url)
        }

        override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
            tabOf(session)?.state = sessionState
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            val tab = tabOf(session) ?: return
            tab.progress = 100
            if (tab === current) showProgress()
            val keep = success && tab.loaded && !tab.failed && !tab.isPrivate && tab.url.startsWith("http")
            if (keep && Settings(this@MainActivity).history) {
                EntryList.history(this@MainActivity).add(Entry(tab.title, tab.url))
            }
            persist()
        }
    }

    private fun update(tab: Tab, url: String) {
        tab.url = url
        if (tab === current && !address.hasFocus()) address.setText(url)
    }

    private val navigation = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean
        ) {
            if (url == null || url.startsWith("data:") || url == "about:blank") return
            val tab = tabOf(session) ?: return
            if (tab === attached && !tab.loaded) runtime.webExtensionController.setTabActive(session, true)
            tab.loaded = true
            update(tab, url)
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            tabOf(session)?.canGoBack = canGoBack
        }

        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
            tabOf(session)?.canGoForward = canGoForward
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            val opener = tabOf(session) ?: return null
            if (tabs.size >= MAX_TABS) {
                if (uri != "about:blank") session.loadUri(uri)
                return null
            }
            if (!opener.isPrivate) data.record(uri)
            val popup = newTab(opener.isPrivate, opener)
            popup.home = false
            select(popup, openSession = false)
            return GeckoResult.fromValue(popup.session)
        }

        override fun onSubframeLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
            if (tabOf(session)?.isPrivate == false) data.record(request.uri)
            return null
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
            val uri = Uri.parse(request.uri)
            if (uri.scheme == "mailto" || uri.scheme == "tel") {
                if (request.hasUserGesture) openExternally(uri)
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }
            val host = uri.host.orEmpty()
            if (Settings(this@MainActivity).phishing && host !in allowedHosts && Phishing.blocks(request.uri)) {
                warnPhishing(session, request.uri, host)
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }
            if (tabOf(session)?.isPrivate == false) data.record(request.uri)
            return null
        }

        override fun onLoadError(
            session: GeckoSession,
            uri: String?,
            error: WebRequestError
        ): GeckoResult<String>? {
            tabOf(session)?.let { tab ->
                tab.failed = true
                if (uri != null && uri == tab.requested) update(tab, uri)
            }
            return GeckoResult.fromValue("data:text/html;charset=utf-8,${Uri.encode(errorPage(error))}")
        }
    }

    private fun errorPage(error: WebRequestError): String {
        val strings = localized()
        val insecure = error.code == WebRequestError.ERROR_HTTPS_ONLY
        val title = when {
            insecure -> R.string.error_https_only
            Settings(this).tor && error.category == WebRequestError.ERROR_CATEGORY_PROXY -> R.string.orbot_not_running
            else -> R.string.error_load
        }
        val actions = if (!insecure) "" else
            "<p>${strings.getString(R.string.http_warning)}</p>" +
                "<button onclick='history.back()'>${strings.getString(R.string.go_back)}</button>" +
                "<button onclick='document.reloadWithHttpsOnlyException()'>" +
                "${strings.getString(R.string.http_continue)}</button>"
        return "<meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>" +
            "<style>body{background:#121216;color:#eee;font-family:sans-serif;padding:24px}" +
            "button{display:block;width:100%;margin-top:12px;padding:14px;border:0;border-radius:12px;" +
            "background:#22222c;color:#eee;font-size:16px}</style>" +
            "<h2>${strings.getString(title)}</h2>$actions"
    }

    private fun warnPhishing(session: GeckoSession, url: String, host: String) {
        if (isFinishing) return
        val strings = localized()
        var proceed = false
        AlertDialog.Builder(this)
            .setTitle(strings.getString(R.string.phishing_title))
            .setMessage("$host\n\n${strings.getString(R.string.phishing_warning)}")
            .setPositiveButton(strings.getString(R.string.go_back), null)
            .setNegativeButton(strings.getString(R.string.open_anyway)) { _, _ -> proceed = true }
            .setOnDismissListener {
                val tab = tabOf(session) ?: return@setOnDismissListener
                if (proceed) {
                    allowedHosts.add(host)
                    session.loadUri(url)
                } else if (!tab.loaded) {
                    if (tab.parent != null) close(tab) else if (tab === current) goHome()
                }
            }
            .show()
            .also(::guard)
    }

    private fun setFullScreen(enabled: Boolean) {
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

    override fun onResume() {
        super.onResume()
        if (!::current.isInitialized) return
        window.decorView.setBackgroundColor(Settings(this).homeColor)
        render()
        if (current.home) loadWallpaper()
    }

    override fun onStop() {
        menu?.dismiss()
        if (::current.isInitialized) persist()
        super.onStop()
    }

    private fun loadWallpaper() {
        val file = File(filesDir, "wallpaper")
        val version = file.lastModified()
        if (version == wallpaperVersion) return
        wallpaperVersion = version
        if (version == 0L) {
            wallpaper.setImageDrawable(null)
            return
        }
        thread {
            val bitmap = runCatching { decode(file) }.getOrNull()
            runOnUiThread { if (wallpaperVersion == version) wallpaper.setImageBitmap(bitmap) }
        }
    }

    private fun decode(file: File): Bitmap? {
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

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)
            .hideSoftInputFromWindow(window.decorView.windowToken, 0)
        currentFocus?.clearFocus()
    }

    private fun fadeIn(view: View) {
        view.alpha = 0f
        view.visibility = View.VISIBLE
        view.animate().alpha(1f).setDuration(160).start()
    }

    private fun openExternally(uri: Uri) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { notify(R.string.error_load) }
    }

    private fun notify(message: Int) =
        Toast.makeText(this, localized().getString(message), Toast.LENGTH_SHORT).show()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!::current.isInitialized) return
        if (intent.action == SearchWidget.ACTION_SEARCH) {
            prepareSearch()
            select(current)
            home.post { focusSearch() }
            return
        }
        val link = intent.dataString ?: return
        prepareExternal(link)
        select(current)
        startUp()
    }

    override fun onDestroy() {
        downloadDialog?.dismiss()
        tabs.forEach { it.session.close() }
        if (isFinishing && ::data.isInitialized) data.clear()
        super.onDestroy()
    }

    private companion object {
        const val MAX_TABS = 50
        const val LIVE_TABS = 3
        const val UPDATE_INTERVAL = 24 * 60 * 60 * 1000L
        const val PRIVATE_COLOR = 0xFF3A2C5A.toInt()
    }
}
