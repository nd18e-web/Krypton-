package app.krypton.browser

import android.os.Bundle
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class ExtensionActivity : LocalizedActivity() {

    private val session = GeckoSession()
    private val prompts = Prompts(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = GeckoView(this).apply { fitsSystemWindows = true }
        setContentView(view)
        session.promptDelegate = prompts
        session.open((application as KryptonApp).runtime)
        view.setSession(session)
        session.loadUri(intent.dataString ?: return finish())
    }

    override fun onDestroy() {
        session.close()
        super.onDestroy()
    }
}
