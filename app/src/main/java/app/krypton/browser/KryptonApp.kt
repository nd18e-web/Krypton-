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
                |  network.prefetch-next: false
                |  network.dns.disablePrefetch: true
                |  network.predictor.enabled: false
                |  network.captive-portal-service.enabled: false
                |  network.connectivity-service.enabled: false
                |  beacon.enabled: false
                |  media.peerconnection.ice.default_address_only: true
                |  media.peerconnection.ice.no_host: true
                |  network.http.referer.XOriginTrimmingPolicy: 2
                |""".trimMargin()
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
        val settings = GeckoRuntimeSettings.Builder()
            .configFilePath(config.absolutePath)
            .contentBlocking(blocking)
            .globalPrivacyControlEnabled(true)
            .allowInsecureConnections(GeckoRuntimeSettings.HTTPS_ONLY)
            .trustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_ONLY)
            .trustedRecursiveResolverUri("https://dns.quad9.net/dns-query")
            .build()
        GeckoRuntime.create(this, settings)
    }
}
