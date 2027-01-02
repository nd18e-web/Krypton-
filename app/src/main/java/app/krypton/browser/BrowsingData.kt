package app.krypton.browser

import android.content.Context
import android.content.SharedPreferences
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.StorageController.ClearFlags

class BrowsingData(context: Context, private val storage: StorageController) {

    private val sites = Sites(context.getSharedPreferences("browsing_data", Context.MODE_PRIVATE))

    fun domainOf(url: String): String? =
        url.toHttpUrlOrNull()?.let { it.topPrivateDomain() ?: it.host }

    fun record(url: String) {
        domainOf(url)?.let(sites::visit)
    }

    fun isTrusted(domain: String) = domain in sites.trusted()

    fun trusted() = sites.trusted().sorted()

    fun toggleTrusted(domain: String) = sites.toggleTrusted(domain)

    fun clear(): GeckoResult<Void> {
        val trusted = sites.trusted()
        val data = ClearFlags.COOKIES or ClearFlags.DOM_STORAGES or
            ClearFlags.AUTH_SESSIONS or ClearFlags.PERMISSIONS
        val cleared = sites.startClear()
        val results = if (trusted.isEmpty()) {
            listOf(storage.clearData(data or ClearFlags.ALL_CACHES))
        } else {
            cleared.map { storage.clearDataFromBaseDomain(it, data) } +
                storage.clearData(ClearFlags.ALL_CACHES)
        }
        return GeckoResult.allOf(results).then {
            sites.finishClear(cleared)
            GeckoResult.fromValue<Void>(null)
        }
    }
}

class Sites(private val prefs: SharedPreferences) {

    fun visit(domain: String) {
        val visited = prefs.getStringSet(VISITED, emptySet()).orEmpty()
        if (domain !in visited) write(VISITED, visited + domain)
    }

    fun trusted() = read(TRUSTED)

    fun toggleTrusted(domain: String) {
        val trusted = read(TRUSTED)
        write(TRUSTED, if (domain in trusted) trusted - domain else trusted + domain)
    }

    fun startClear(): Set<String> {
        val visited = read(VISITED) + read(PENDING)
        val cleared = visited - read(TRUSTED)
        write(PENDING, cleared)
        write(VISITED, visited - cleared)
        return cleared
    }

    fun finishClear(domains: Set<String>) = write(PENDING, read(PENDING) - domains)

    private fun read(key: String): Set<String> = prefs.getStringSet(key, emptySet()).orEmpty().toSet()

    private fun write(key: String, value: Set<String>) {
        prefs.edit().putStringSet(key, value).apply()
    }

    private companion object {
        const val VISITED = "visited"
        const val PENDING = "pending"
        const val TRUSTED = "trusted"
    }
}
