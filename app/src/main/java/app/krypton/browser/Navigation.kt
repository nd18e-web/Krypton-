package app.krypton.browser

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse

internal fun MainActivity.resolve(text: String) = addressFrom(text) ?: Settings(this).searchEngine.urlFor(text)

internal fun MainActivity.load(input: String) {
    val text = input.trim()
    if (text.isEmpty()) return
    hideKeyboard()
    val tab = current
    tab.home = false
    tab.url = resolve(text)
    tab.state = null
    tab.pending = !ready
    if (ready) {
        val open = tab.session.isOpen
        tab.timer = SystemClock.elapsedRealtime()
        attach(tab)
        tab.session.loadUri(tab.url)
        trace(if (open) "load, open session" else "load, new session", tab.timer)
    } else {
        startUp()
    }
    render()
    persist()
}

internal fun MainActivity.goHome() {
    findBar.close()
    detach()
    current.goHome()
    configure(current.session)
    render()
    persist()
}

internal fun MainActivity.prepareExternal(link: String) {
    if (!current.home || current.isPrivate) current = newTab()
    current.url = resolve(link)
    current.home = false
    current.pending = true
}

internal fun MainActivity.prepareSearch() {
    if (!current.home || current.isPrivate) current = newTab()
    searchRequested = true
}

internal fun MainActivity.trace(step: String, since: Long) {
    if (since > 0 && Log.isLoggable(MainActivity.PERF, Log.DEBUG)) Log.d(MainActivity.PERF, "$step: ${SystemClock.elapsedRealtime() - since} ms")
}

internal fun MainActivity.contentEvents() = object : GeckoSession.ContentDelegate {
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
        if (text.isNotEmpty() && !tab.isPrivate && Settings(this@contentEvents).history) {
            EntryList.history(this@contentEvents).rename(tab.url, text)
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
        if (!tab.opened) return
        remove(tab, false)
        tab.session.close()
    }

    override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
        val tab = tabOf(session)
        val empty = tab?.takeIf { it.opened && !it.loaded }
        empty?.let { remove(it, false) }
        offer(response, tab?.isPrivate == true) { empty?.session?.close() }
    }
}

internal fun MainActivity.progressEvents() = object : GeckoSession.ProgressDelegate {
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
        trace("page start", tab.timer)
        if (!tab.isPrivate) data.record(url)
    }

    override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
        tabOf(session)?.state = sessionState
    }

    override fun onPageStop(session: GeckoSession, success: Boolean) {
        val tab = tabOf(session) ?: return
        tab.progress = 100
        trace("page stop", tab.timer)
        tab.timer = 0L
        if (tab === current) showProgress()
        val keep = success && tab.loaded && !tab.failed && !tab.isPrivate && tab.url.startsWith("http")
        if (keep && Settings(this@progressEvents).history) {
            EntryList.history(this@progressEvents).add(Entry(tab.title, tab.url))
        }
        persist()
    }
}

internal fun MainActivity.navigationEvents() = object : GeckoSession.NavigationDelegate {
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
        if (tabs.size >= MainActivity.MAX_TABS) {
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
        if (Settings(this@navigationEvents).phishing && host !in allowedHosts && Phishing.blocks(request.uri)) {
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

internal fun MainActivity.update(tab: Tab, url: String) {
    tab.url = url
    tab.shown = url
    if (tab === current && !address.hasFocus()) address.setText(url)
}

internal fun MainActivity.errorPage(error: WebRequestError): String {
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

internal fun MainActivity.warnPhishing(session: GeckoSession, url: String, host: String) {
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
                if (tab.opened) close(tab) else if (tab === current) goHome()
            } else if (tab.shown.isNotEmpty()) {
                update(tab, tab.shown)
                persist()
            }
        }
        .show()
        .also(::guard)
}

internal fun MainActivity.openExternally(uri: Uri) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        .onFailure { notify(R.string.error_load) }
}
