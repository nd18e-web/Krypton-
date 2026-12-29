package app.krypton.browser

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.graphics.BitmapFactory
import kotlin.concurrent.thread
import android.graphics.ImageDecoder
import android.os.Build
import android.widget.ImageView
import android.widget.Toast
import android.widget.ProgressBar
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.mozilla.geckoview.WebResponse
import java.io.File
import androidx.activity.OnBackPressedCallback
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequestError

class MainActivity : LocalizedActivity() {

    private val session = GeckoSession()
    private val permissions = SitePermissions(this)
    private val prompts = Prompts(this)
    private lateinit var address: EditText
    private lateinit var homeAddress: EditText
    private lateinit var home: View
    private lateinit var browser: View
    private lateinit var trust: Button
    private lateinit var toolbar: View
    private lateinit var loading: ProgressBar
    private lateinit var wallpaper: ImageView
    private var wallpaperVersion = 0L
    private lateinit var data: BrowsingData
    private var domain: String? = null
    private var canGoBack = false
    private var ready = false
    private var starting = false
    private var pending: String? = null
    private var currentUrl = ""
    private var replaceHistory = false
    private var fullScreen = false
    private val executor by lazy { GeckoWebExecutor((application as KryptonApp).runtime) }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                fullScreen -> session.exitFullScreen()
                canGoBack -> session.goBack()
                else -> showHome()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Settings(this).onboarded) {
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
        trust = findViewById(R.id.trust)
        toolbar = findViewById(R.id.toolbar)
        loading = findViewById(R.id.loading)
        wallpaper = findViewById(R.id.wallpaper)
        File(cacheDir, "update.apk").delete()
        onBackPressedDispatcher.addCallback(this, back)

        val runtime = (application as KryptonApp).runtime
        data = BrowsingData(this, runtime.storageController)
        session.permissionDelegate = permissions
        session.promptDelegate = prompts
        session.navigationDelegate = navigation
        session.progressDelegate = progress
        session.contentDelegate = content
        session.open(runtime)
        runtime.webExtensionController.setTabActive(session, true)
        listOf(R.id.menu, R.id.home_menu).forEach { id ->
            findViewById<View>(id).setOnClickListener {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
        findViewById<View>(R.id.shield).setOnClickListener {
            val base = (application as KryptonApp).ublock?.metaData?.baseUrl ?: return@setOnClickListener
            startActivity(
                Intent(this, ExtensionActivity::class.java).setData(Uri.parse("${base}popup-fenix.html"))
            )
        }
        findViewById<GeckoView>(R.id.gecko).setSession(session)

        listOf(address, homeAddress).forEach { field ->
            field.setOnFocusChangeListener { _, focused ->
                if (focused && ready) preconnect()
                if (!focused && field === address) address.setText(currentUrl)
            }
            field.setOnEditorActionListener { view, actionId, _ ->
                if (actionId != EditorInfo.IME_ACTION_GO) return@setOnEditorActionListener false
                load(view.text.toString())
                true
            }
        }
        trust.setOnClickListener {
            domain?.let {
                data.toggleTrusted(it)
                updateTrust()
            }
        }
        findViewById<Button>(R.id.exit).setOnClickListener { finishAndRemoveTask() }

        pending = intent.dataString
        startUp()
    }

    private fun startUp() {
        if (starting) return
        starting = true
        val runtime = (application as KryptonApp).runtime
        data.clear()
            .then {
                runtime.webExtensionController
                    .ensureBuiltIn("resource://android/assets/ublock/", "uBlock0@raymondhill.net")
            }
            .accept(
                {
                    (application as KryptonApp).ublock = it
                    starting = false
                    ready = true
                    if (!isDestroyed) pending?.let(::load)
                },
                {
                    starting = false
                    Log.e("Krypton", "Startup failed", it)
                    notify(R.string.error_load)
                }
            )
    }

    override fun onResume() {
        super.onResume()
        if (!::data.isInitialized) return
        val strings = localized()
        address.hint = strings.getString(R.string.address_hint)
        homeAddress.hint = address.hint
        updateTrust()
        window.decorView.setBackgroundColor(Settings(this).homeColor)
        if (home.visibility == View.VISIBLE) loadWallpaper()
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

    private fun decode(file: File) = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / resources.displayMetrics.heightPixels))
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / resources.displayMetrics.heightPixels)
        }
        BitmapFactory.decodeFile(file.path, options)
    }

    private val content = object : GeckoSession.ContentDelegate {
        override fun onCrash(session: GeckoSession) = restore()

        override fun onKill(session: GeckoSession) = restore()

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) = setFullScreen(fullScreen)

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            if (!Settings(this@MainActivity).downloads) {
                response.body?.close()
                notify(R.string.downloads_disabled)
                return
            }
            save(response) { notify(if (it) R.string.download_done else R.string.download_failed) }
        }
    }

    private fun preconnect() {
        executor.speculativeConnect(Settings(this).searchEngine.urlFor(""))
    }

    private fun restore() {
        val runtime = (application as KryptonApp).runtime
        if (!session.isOpen) session.open(runtime)
        runtime.webExtensionController.setTabActive(session, true)
        setFullScreen(false)
        replaceHistory = false
        if (browser.visibility == View.VISIBLE && currentUrl.isNotEmpty()) session.loadUri(currentUrl)
    }

    private fun setFullScreen(enabled: Boolean) {
        fullScreen = enabled
        toolbar.visibility = if (enabled) View.GONE else View.VISIBLE
        loading.visibility = if (enabled) View.GONE else View.INVISIBLE
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            val bars = WindowInsetsCompat.Type.systemBars()
            if (enabled) hide(bars) else show(bars)
        }
    }

    private fun openExternally(uri: Uri) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { notify(R.string.error_load) }
    }

    private fun notify(message: Int) =
        Toast.makeText(this, localized().getString(message), Toast.LENGTH_SHORT).show()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let(::load)
    }

    override fun onDestroy() {
        session.close()
        if (isFinishing && ::data.isInitialized) data.clear()
        super.onDestroy()
    }

    private fun load(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        showBrowser()
        if (!ready) {
            pending = text
            startUp()
            return
        }
        pending = null
        val url = when {
            text.startsWith("http://", true) || text.startsWith("https://", true) -> text
            '.' in text && ' ' !in text -> "https://$text"
            else -> Settings(this).searchEngine.urlFor(text)
        }
        val flags = if (replaceHistory) GeckoSession.LOAD_FLAGS_REPLACE_HISTORY else GeckoSession.LOAD_FLAGS_NONE
        replaceHistory = false
        session.load(GeckoSession.Loader().uri(url).flags(flags))
    }

    private fun showHome() {
        session.stop()
        if (currentUrl.isNotEmpty()) {
            session.load(
                GeckoSession.Loader().uri("about:blank").flags(GeckoSession.LOAD_FLAGS_REPLACE_HISTORY)
            )
            replaceHistory = true
            currentUrl = ""
            domain = null
            address.text.clear()
            updateTrust()
        }
        pending = null
        browser.visibility = View.INVISIBLE
        homeAddress.text.clear()
        fadeIn(home)
        wallpaper.visibility = View.VISIBLE
        loadWallpaper()
        back.isEnabled = false
    }

    private fun showBrowser() {
        getSystemService(InputMethodManager::class.java)
            .hideSoftInputFromWindow(window.decorView.windowToken, 0)
        currentFocus?.clearFocus()
        if (browser.visibility != View.VISIBLE) {
            home.visibility = View.GONE
            wallpaper.visibility = View.GONE
            wallpaper.setImageDrawable(null)
            wallpaperVersion = 0L
            fadeIn(browser)
        }
        back.isEnabled = true
    }

    private fun fadeIn(view: View) {
        view.alpha = 0f
        view.visibility = View.VISIBLE
        view.animate().alpha(1f).setDuration(160).start()
    }

    private fun updateTrust() {
        trust.isEnabled = domain != null
        trust.text = if (domain?.let(data::isTrusted) == true) "★" else "☆"
    }

    private val progress = object : GeckoSession.ProgressDelegate {
        override fun onProgressChange(session: GeckoSession, progress: Int) {
            loading.progress = progress
            if (!fullScreen) loading.visibility = if (progress in 1..99) View.VISIBLE else View.INVISIBLE
        }

        override fun onPageStart(session: GeckoSession, url: String) {
            if (url.startsWith("data:") || url == "about:blank") return
            data.record(url)
            currentUrl = url
            if (!address.hasFocus()) address.setText(url)
            domain = data.domainOf(url)
            updateTrust()
        }
    }

    private val navigation = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean
        ) {
            if (url == null || url.startsWith("data:") || url == "about:blank") return
            currentUrl = url
            if (!address.hasFocus()) address.setText(url)
            domain = data.domainOf(url)
            updateTrust()
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            this@MainActivity.canGoBack = canGoBack
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            if (uri != "about:blank") session.loadUri(uri)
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
            data.record(request.uri)
            return null
        }

        override fun onLoadError(
            session: GeckoSession,
            uri: String?,
            error: WebRequestError
        ): GeckoResult<String>? {
            val message = if (error.code == WebRequestError.ERROR_HTTPS_ONLY) {
                R.string.error_https_only
            } else {
                R.string.error_load
            }
            val html = "<meta charset=utf-8><meta name=viewport content='width=device-width'>" +
                "<h2>${localized().getString(message)}</h2>"
            return GeckoResult.fromValue("data:text/html;charset=utf-8,${Uri.encode(html)}")
        }
    }
}
