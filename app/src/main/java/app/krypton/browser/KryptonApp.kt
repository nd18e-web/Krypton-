package app.krypton.browser

import android.app.Application
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import java.io.File

class KryptonApp : Application() {

    var ublock: WebExtension? = null

    val runtime: GeckoRuntime by lazy {
        val config = File(filesDir, "gecko-config.yaml").apply {
            writeText(
                """
                |prefs:
                |  privacy.resistFingerprinting: true
                |  dom.ipc.processCount: 1
                |  dom.ipc.processPrelaunch.enabled: false
                |  browser.cache.memory.capacity: 16384
                |  browser.sessionhistory.max_total_viewers: 0
                |""".trimMargin()
            )
        }
        val blocking = ContentBlocking.Settings.Builder()
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .build()
        val settings = GeckoRuntimeSettings.Builder()
            .configFilePath(config.absolutePath)
            .contentBlocking(blocking)
            .allowInsecureConnections(GeckoRuntimeSettings.HTTPS_ONLY)
            .trustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_ONLY)
            .trustedRecursiveResolverUri("https://dns.quad9.net/dns-query")
            .build()
        GeckoRuntime.create(this, settings)
    }
}
