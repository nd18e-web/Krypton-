package app.krypton.browser

import android.app.Application
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class KryptonApp : Application() {

    var ublock: WebExtension? = null

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun applyDns() {
        val settings = Settings(this)
        val url = settings.dns.url
        url?.let { runtime.settings.setTrustedRecursiveResolverUri(it) }
        runtime.settings.setTrustedRecursiveResolverMode(dnsMode(settings))
    }

    private fun dnsMode(settings: Settings) =
        if (settings.tor || settings.dns.url == null) GeckoRuntimeSettings.TRR_MODE_DISABLED
        else GeckoRuntimeSettings.TRR_MODE_ONLY

    private fun networkPrefs(settings: Settings): String {
        val tor = settings.tor
        val proxy = if (tor) {
            """
            |  network.proxy.type: 1
            |  network.proxy.socks: "${Orbot.HOST}"
            |  network.proxy.socks_port: ${Orbot.PORT}
            |  network.proxy.socks_version: 5
            |  network.proxy.socks_remote_dns: true
            |  network.proxy.socks5_remote_dns: true
            |  network.proxy.no_proxies_on: ""
            |""".trimMargin()
        } else {
            "  network.proxy.type: 5\n"
        }
        return proxy + """
            |  network.proxy.failover_direct: ${!tor}
            |  network.proxy.allow_bypass: ${!tor}
            |  network.http.http3.enable: ${!tor}
            |  network.dns.blockDotOnion: ${!tor}
            |  media.peerconnection.enabled: ${!tor && !settings.blockWebRtc}
            |""".trimMargin()
    }

    val runtime: GeckoRuntime by lazy {
        val preferences = Settings(this)
        val config = File(filesDir, "gecko-config.yaml").apply {
            writeText(
                """
                |prefs:
                |  privacy.resistFingerprinting: true
                |  network.prefetch-next: false
                |  network.dns.disablePrefetch: true
                |  network.predictor.enabled: false
                |  network.captive-portal-service.enabled: false
                |  network.connectivity-service.enabled: false
                |  beacon.enabled: false
                |  media.peerconnection.ice.default_address_only: true
                |  media.peerconnection.ice.no_host: true
                |  network.http.referer.XOriginTrimmingPolicy: 2
                |  browser.sessionhistory.max_total_viewers: 1
                |  browser.cache.memory.capacity: 32768
                |""".trimMargin() + networkPrefs(preferences)
            )
        }
        val blocking = ContentBlocking.Settings.Builder()
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .antiTracking(ContentBlocking.AntiTracking.STRICT)
            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
            .strictSocialTrackingProtection(true)
            .safeBrowsing(ContentBlocking.SafeBrowsing.NONE)
            .queryParameterStrippingEnabled(true)
            .queryParameterStrippingStripList(
                "fbclid", "gclid", "dclid", "msclkid", "yclid", "twclid", "igshid", "mc_eid", "_hsenc"
            )
            .build()
        val builder = GeckoRuntimeSettings.Builder()
            .configFilePath(config.absolutePath)
            .contentBlocking(blocking)
            .globalPrivacyControlEnabled(true)
            .allowInsecureConnections(GeckoRuntimeSettings.HTTPS_ONLY)
            .trustedRecursiveResolverMode(dnsMode(preferences))
        preferences.dns.url?.let { builder.trustedRecursiveResolverUri(it) }
        GeckoRuntime.create(this, builder.build())
    }
}
