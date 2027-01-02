package app.krypton.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings

class Tab(val isPrivate: Boolean, var parent: Tab? = null) {
    var opened = parent != null
    var url = ""
    var title = ""
    var requested = ""
    var shown = ""
    var home = true
    var loaded = false
    var pending = false
    var failed = false
    var canGoBack = false
    var canGoForward = false
    var progress = 100
    var state: GeckoSession.SessionState? = null
    var used = 0L
    var crashed = 0L
    var timer = 0L

    var desktop = false
        set(value) {
            field = value
            session.settings.userAgentMode = userAgent()
            session.settings.viewportMode = viewport()
        }

    var session = newSession()
        private set

    fun goHome() {
        replaceSession()
        parent = null
        opened = false
        url = ""
        title = ""
        home = true
        pending = false
        state = null
    }

    fun unload() {
        replaceSession()
        pending = true
    }

    fun revive(keepState: Boolean) {
        if (!keepState) state = null
        replaceSession()
        pending = url.isNotEmpty()
    }

    private fun replaceSession() {
        session.close()
        session = newSession()
        loaded = false
        shown = ""
        canGoBack = false
        canGoForward = false
        progress = 100
    }

    private fun newSession() = GeckoSession(
        GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            .userAgentMode(userAgent())
            .viewportMode(viewport())
            .build()
    )

    private fun userAgent() = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
    else GeckoSessionSettings.USER_AGENT_MODE_MOBILE

    private fun viewport() = if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
    else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
}

class TabStore(context: Context) {

    private val prefs = context.getSharedPreferences("tabs", Context.MODE_PRIVATE)

    fun save(tabs: List<Tab>, current: Tab) {
        val kept = tabs.filter { !it.isPrivate && !it.home && it.url.startsWith("http") }
        val json = JSONArray()
        kept.forEach {
            json.put(JSONObject().put("url", it.url).put("title", it.title).put("desktop", it.desktop))
        }
        prefs.edit().putString("tabs", json.toString()).putInt("current", kept.indexOf(current)).apply()
    }

    fun load(): Pair<List<Tab>, Int> {
        val tabs = runCatching {
            val json = JSONArray(prefs.getString("tabs", null) ?: "[]")
            (0 until json.length()).map { index ->
                val item = json.getJSONObject(index)
                Tab(false).apply {
                    url = item.getString("url")
                    title = item.optString("title")
                    desktop = item.optBoolean("desktop")
                    home = false
                    pending = true
                }
            }
        }.getOrDefault(emptyList())
        return tabs to prefs.getInt("current", -1)
    }

    fun clear() {
        prefs.edit().clear().commit()
    }
}
