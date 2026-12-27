package app.krypton.browser

import android.content.Context
import android.net.Uri

enum class SearchEngine(private val template: String) {
    BRAVE("https://search.brave.com/search?q="),
    DUCKDUCKGO("https://duckduckgo.com/?q=");

    fun urlFor(query: String) = template + Uri.encode(query)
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
