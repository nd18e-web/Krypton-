package app.krypton.browser

import android.content.Context
import android.net.Uri

enum class SearchEngine(private val template: String) {
    BRAVE("https://search.brave.com/search?q="),
    DUCKDUCKGO("https://duckduckgo.com/?q=");

    fun urlFor(query: String) = template + Uri.encode(query)
}

enum class DnsProvider(val title: String, val url: String?) {
    QUAD9("Quad9", "https://dns.quad9.net/dns-query"),
    MULLVAD("Mullvad", "https://dns.mullvad.net/dns-query"),
    CLOUDFLARE("Cloudflare", "https://cloudflare-dns.com/dns-query"),
    ADGUARD("AdGuard", "https://dns.adguard-dns.com/dns-query"),
    SYSTEM("", null)
}

class Settings(context: Context) {

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(value) = prefs.edit().putBoolean("onboarded", value).apply()

    var camera: Boolean
        get() = prefs.getBoolean("camera", false)
        set(value) = prefs.edit().putBoolean("camera", value).apply()

    var microphone: Boolean
        get() = prefs.getBoolean("microphone", false)
        set(value) = prefs.edit().putBoolean("microphone", value).apply()

    var location: Boolean
        get() = prefs.getBoolean("location", false)
        set(value) = prefs.edit().putBoolean("location", value).apply()

    var downloads: Boolean
        get() = prefs.getBoolean("downloads", true)
        set(value) = prefs.edit().putBoolean("downloads", value).apply()

    var history: Boolean
        get() = prefs.getBoolean("history", false)
        set(value) = prefs.edit().putBoolean("history", value).apply()

    var restoreTabs: Boolean
        get() = prefs.getBoolean("restore_tabs", true)
        set(value) = prefs.edit().putBoolean("restore_tabs", value).apply()

    var tor: Boolean
        get() = prefs.getBoolean("tor", false)
        set(value) {
            prefs.edit().putBoolean("tor", value).commit()
        }

    var blockWebRtc: Boolean
        get() = prefs.getBoolean("block_webrtc", false)
        set(value) {
            prefs.edit().putBoolean("block_webrtc", value).commit()
        }

    var dns: DnsProvider
        get() = DnsProvider.entries.firstOrNull { it.name == prefs.getString("dns", null) } ?: DnsProvider.QUAD9
        set(value) = prefs.edit().putString("dns", value.name).apply()

    var lock: Boolean
        get() = prefs.getBoolean("lock", false)
        set(value) = prefs.edit().putBoolean("lock", value).apply()

    var phishing: Boolean
        get() = prefs.getBoolean("phishing", false)
        set(value) = prefs.edit().putBoolean("phishing", value).apply()

    var autoUpdate: Boolean
        get() = prefs.getBoolean("auto_update", true)
        set(value) = prefs.edit().putBoolean("auto_update", value).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("last_update_check", 0L)
        set(value) = prefs.edit().putLong("last_update_check", value).apply()

    var language: String
        get() = prefs.getString("language", "").orEmpty()
        set(value) = prefs.edit().putString("language", value).apply()

    var homeColor: Int
        get() = prefs.getInt("home_color", 0xFF121212.toInt())
        set(value) = prefs.edit().putInt("home_color", value).apply()

    var searchEngine: SearchEngine
        get() = SearchEngine.entries.firstOrNull { it.name == prefs.getString("search_engine", null) }
            ?: SearchEngine.BRAVE
        set(value) = prefs.edit().putString("search_engine", value.name).apply()
}
