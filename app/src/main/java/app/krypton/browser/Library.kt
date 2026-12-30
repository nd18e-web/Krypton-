package app.krypton.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Entry(val title: String, val url: String)

class EntryList private constructor(context: Context, name: String, private val limit: Int) {

    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun all(): List<Entry> = runCatching {
        val json = JSONArray(prefs.getString(KEY, null) ?: "[]")
        (0 until json.length()).map {
            val item = json.getJSONObject(it)
            Entry(item.optString("title"), item.getString("url"))
        }
    }.getOrDefault(emptyList())

    fun contains(url: String) = all().any { it.url == url }

    fun add(entry: Entry) = write(listOf(entry) + all().filter { it.url != entry.url })

    fun remove(url: String) = write(all().filter { it.url != url })

    fun rename(url: String, title: String) {
        val entries = all()
        if (entries.none { it.url == url && it.title != title }) return
        write(entries.map { if (it.url == url) Entry(title, url) else it })
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun write(entries: List<Entry>) {
        val json = JSONArray()
        entries.take(limit).forEach { json.put(JSONObject().put("title", it.title).put("url", it.url)) }
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    companion object {
        private const val KEY = "entries"
        fun bookmarks(context: Context) = EntryList(context, "bookmarks", 2000)
        fun history(context: Context) = EntryList(context, "history", 500)
    }
}
