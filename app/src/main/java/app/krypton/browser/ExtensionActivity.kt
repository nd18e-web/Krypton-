package app.krypton.browser

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension

class ExtensionActivity : LocalizedActivity() {

    private val sessions = mutableListOf<GeckoSession>()
    private val prompts = Prompts(this)
    private lateinit var view: GeckoView
    private val data by lazy { BrowsingData(this, (application as KryptonApp).runtime.storageController) }

    private val recorder = object : GeckoSession.NavigationDelegate {
        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
            data.record(request.uri)
            return null
        }
    }

    private val closer = object : GeckoSession.ContentDelegate {
        override fun onCloseRequest(session: GeckoSession) {
            if (session === sessions.lastOrNull()) pop()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = GeckoView(this).apply { fitsSystemWindows = true }
        setContentView(view)
        val uri = intent.dataString ?: return finish()
        val app = application as KryptonApp
        app.ublock?.setTabDelegate(object : WebExtension.TabDelegate {
            override fun onNewTab(
                source: WebExtension,
                createDetails: WebExtension.CreateTabDetails
            ): GeckoResult<GeckoSession> = GeckoResult.fromValue(push(GeckoSession()))

            override fun onOpenOptionsPage(source: WebExtension) {
                source.metaData.optionsPageUrl?.let { sessions.lastOrNull()?.loadUri(it) }
            }
        })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = pop()
        })
        val first = GeckoSession()
        first.open(app.runtime)
        push(first).loadUri(uri)
    }

    private fun push(session: GeckoSession): GeckoSession {
        session.promptDelegate = prompts
        session.contentDelegate = closer
        session.navigationDelegate = recorder
        sessions.add(session)
        show(session)
        return session
    }

    private fun pop() {
        if (sessions.size <= 1) {
            finish()
            return
        }
        view.releaseSession()
        sessions.removeAt(sessions.lastIndex).close()
        show(sessions.last())
    }

    private fun show(session: GeckoSession) {
        view.releaseSession()
        view.setSession(session)
    }

    override fun onDestroy() {
        (application as KryptonApp).ublock?.setTabDelegate(null)
        sessions.forEach { it.close() }
        super.onDestroy()
    }
}
