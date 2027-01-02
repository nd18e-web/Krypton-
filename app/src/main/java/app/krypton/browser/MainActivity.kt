package app.krypton.browser

import android.app.AlertDialog
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

class MainActivity : LocalizedActivity(), TabSwitcher.Actions {

    internal val tabs = mutableListOf<Tab>()
    internal lateinit var current: Tab
    internal var attached: Tab? = null
    internal val closed = ArrayDeque<Entry>()
    internal val app get() = application as KryptonApp
    internal val runtime get() = app.runtime
    internal var downloadDialog: AlertDialog? = null
    internal var menu: PopupMenu? = null
    internal val permissions = SitePermissions(this)
    internal val prompts = Prompts(this)
    internal val content = contentEvents()
    internal val progress = progressEvents()
    internal val navigation = navigationEvents()
    internal val library = registerForActivityResult(StartActivityForResult()) { result ->
        result.data?.dataString?.let(::load)
    }
    internal lateinit var gecko: GeckoView
    internal lateinit var address: EditText
    internal lateinit var homeAddress: EditText
    internal lateinit var home: View
    internal lateinit var browser: View
    internal lateinit var toolbar: View
    internal lateinit var loading: ProgressBar
    internal lateinit var wallpaper: ImageView
    internal lateinit var findBar: FindBar
    internal lateinit var switcher: TabSwitcher
    internal var wallpaperVersion = 0L
    internal lateinit var data: BrowsingData
    internal lateinit var store: TabStore
    internal var ready = false
    internal var starting = false
    internal var fullScreen = false
    internal var wiping = false
    internal var searchRequested = false
    internal val created = SystemClock.elapsedRealtime()
    internal val allowedHosts = mutableSetOf<String>()

    internal val back = object : OnBackPressedCallback(false) {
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
        if (settings.phishing) app.scope.launch(Dispatchers.IO) { Phishing.load(applicationContext) }
        select(current)
        startUp()
        checkOrbot()
    }

    internal fun startUp() {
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
        val context = applicationContext
        app.scope.launch {
            if (Settings(context).phishing) withContext(Dispatchers.IO) { Phishing.load(context) }
            starting = false
            ready = true
            trace("ready", created)
            if (!isDestroyed && current.pending) select(current)
            background()
        }
    }

    private fun background() {
        val context = applicationContext
        val settings = Settings(context)
        val check = settings.autoUpdate && BuildConfig.REPOSITORY.isNotEmpty() &&
            System.currentTimeMillis() - settings.lastUpdateCheck > UPDATE_INTERVAL
        app.scope.launch {
            if (settings.phishing) withContext(Dispatchers.IO) { Phishing.refresh(context) }
            if (!check) return@launch
            val result = withContext(Dispatchers.IO) { runCatching { Updater.newerRelease(context) } }
            if (result.isSuccess) settings.lastUpdateCheck = System.currentTimeMillis()
            if (result.getOrNull() != null) offerUpdate()
        }
    }

    private fun checkOrbot() {
        if (!Settings(this).tor) return
        sendBroadcast(
            Intent("org.torproject.android.intent.action.START")
                .setPackage(Orbot.PACKAGE)
                .putExtra("org.torproject.android.intent.extra.PACKAGE_NAME", packageName)
        )
        lifecycleScope.launch {
            delay(3000)
            if (!withContext(Dispatchers.IO) { Orbot.running() }) askForOrbot()
        }
    }

    private fun failed(error: Throwable?) {
        starting = false
        Log.e("Krypton", "Startup failed", error)
        notify(R.string.error_load)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::current.isInitialized && level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) trim(1)
    }

    override fun secure() = super.secure() || tabs.any { it.isPrivate }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && searchRequested) home.post { focusSearch() }
    }

    override fun onUnlocked() {
        if (searchRequested) home.post { focusSearch() }
    }

    override fun select(tab: Tab) = select(tab, true)

    override fun close(tab: Tab) = closeTab(tab)

    override fun open(isPrivate: Boolean) {
        select(newTab(isPrivate))
    }

    override fun reopen() = reopenTab()

    override fun closeAll() = closeAllTabs()

    override fun onStart() {
        super.onStart()
        val context = applicationContext
        if (::current.isInitialized && Settings(context).phishing) {
            app.scope.launch(Dispatchers.IO) { Phishing.refresh(context) }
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

    internal companion object {
        const val PERF = "KryptonPerf"
        const val MAX_TABS = 50
        const val LIVE_TABS = 3
        const val CRASH_WINDOW = 30_000L
        const val UPDATE_INTERVAL = 24 * 60 * 60 * 1000L
        const val PRIVATE_COLOR = 0xFF3A2C5A.toInt()
    }
}
