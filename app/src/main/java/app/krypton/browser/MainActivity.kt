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
import android.graphics.ImageDecoder
import android.os.Build
import android.widget.ImageView
import android.widget.Toast
import org.mozilla.geckoview.WebResponse
import java.io.File
import androidx.activity.OnBackPressedCallback
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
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
    private lateinit var data: BrowsingData
    private var domain: String? = null
    private var canGoBack = false
    private var ready = false
    private var pending: String? = null

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (canGoBack) session.goBack() else showHome()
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
        address = findViewById(R.id.address)
        homeAddress = findViewById(R.id.home_address)
        home = findViewById(R.id.home)
        browser = findViewById(R.id.browser)
        trust = findViewById(R.id.trust)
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
        data.clear()
            .then {
                runtime.webExtensionController
                    .ensureBuiltIn("resource://android/assets/ublock/", "uBlock0@raymondhill.net")
            }
            .accept(
                {
                    (application as KryptonApp).ublock = it
                    ready = true
                    pending?.let(::load)
                },
                {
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
        home.setBackgroundColor(0)
        window.decorView.setBackgroundColor(Settings(this).homeColor)
        if (home.visibility == View.VISIBLE) loadWallpaper()
    }

    private fun loadWallpaper() {
        val file = File(filesDir, "wallpaper")
        findViewById<ImageView>(R.id.wallpaper)
            .setImageBitmap(if (file.exists()) runCatching { decode(file) }.getOrNull() else null)
    }

    private fun decode(file: File) = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / resources.displayMetrics.heightPixels))
        }
    } else {
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 })
    }

    private val content = object : GeckoSession.ContentDelegate {
        override fun onCrash(session: GeckoSession) = restore()

        override fun onKill(session: GeckoSession) = restore()

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            if (!Settings(this@MainActivity).downloads) {
                response.body?.close()
                notify(R.string.downloads_disabled)
                return
            }
            save(response) { notify(if (it) R.string.download_done else R.string.download_failed) }
        }
    }

    private fun restore() {
        val runtime = (application as KryptonApp).runtime
        if (!session.isOpen) session.open(runtime)
        runtime.webExtensionController.setTabActive(session, true)
        val url = address.text.toString()
        if (browser.visibility == View.VISIBLE && url.isNotBlank()) session.loadUri(url)
    }

    private fun notify(message: Int) =
        Toast.makeText(this, localized().getString(message), Toast.LENGTH_SHORT).show()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let(::load)
    }

    override fun onDestroy() {
        if (isFinishing && ::data.isInitialized) data.clear()
        session.close()
        super.onDestroy()
    }

    private fun load(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        if (!ready) {
            pending = text
            return
        }
        pending = null
        showBrowser()
        val url = when {
            text.startsWith("http://", true) || text.startsWith("https://", true) -> text
            '.' in text && ' ' !in text -> "https://$text"
            else -> Settings(this).searchEngine.urlFor(text)
        }
        session.loadUri(url)
    }

    private fun showHome() {
        session.stop()
        browser.visibility = View.INVISIBLE
        homeAddress.text.clear()
        fadeIn(home)
        findViewById<View>(R.id.wallpaper).visibility = View.VISIBLE
        loadWallpaper()
        back.isEnabled = false
    }

    private fun showBrowser() {
        getSystemService(InputMethodManager::class.java)
            .hideSoftInputFromWindow(window.decorView.windowToken, 0)
        currentFocus?.clearFocus()
        if (browser.visibility != View.VISIBLE) {
            home.visibility = View.GONE
            findViewById<View>(R.id.wallpaper).visibility = View.GONE
            findViewById<ImageView>(R.id.wallpaper).setImageDrawable(null)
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
        override fun onPageStart(session: GeckoSession, url: String) {
            if (url.startsWith("data:") || url == "about:blank") return
            data.record(url)
            address.setText(url)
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
            if (!address.hasFocus()) address.setText(url)
            domain = data.domainOf(url)
            updateTrust()
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            this@MainActivity.canGoBack = canGoBack
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            session.loadUri(uri)
            return null
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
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
