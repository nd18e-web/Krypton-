package app.krypton.browser

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.StorageController.ClearFlags

class BrowsingData(context: Context, private val storage: StorageController) {

    private val prefs = context.getSharedPreferences("browsing_data", Context.MODE_PRIVATE)

    fun domainOf(url: String): String? =
        url.toHttpUrlOrNull()?.let { it.topPrivateDomain() ?: it.host }

    fun record(url: String) {
        val domain = domainOf(url) ?: return
        val visited = prefs.getStringSet(VISITED, emptySet()).orEmpty()
        if (domain !in visited) write(VISITED, visited + domain)
    }

    fun isTrusted(domain: String) = domain in read(TRUSTED)

    fun trusted() = read(TRUSTED).sorted()

    fun toggleTrusted(domain: String) {
        val trusted = read(TRUSTED)
        write(TRUSTED, if (domain in trusted) trusted - domain else trusted + domain)
    }

    fun clear(): GeckoResult<Void> {
        val trusted = read(TRUSTED)
        val data = ClearFlags.COOKIES or ClearFlags.DOM_STORAGES or
            ClearFlags.AUTH_SESSIONS or ClearFlags.PERMISSIONS
        val visited = read(VISITED) + read(PENDING)
        val cleared = visited - trusted
        write(PENDING, cleared)
        write(VISITED, visited - cleared)
        val results = if (trusted.isEmpty()) {
            listOf(storage.clearData(data or ClearFlags.ALL_CACHES))
        } else {
            cleared.map { storage.clearDataFromBaseDomain(it, data) } +
                storage.clearData(ClearFlags.ALL_CACHES)
        }
        return GeckoResult.allOf(results).then {
            write(PENDING, read(PENDING) - cleared)
            GeckoResult.fromValue<Void>(null)
        }
    }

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
