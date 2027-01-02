package app.krypton.browser

import android.content.SharedPreferences

class Preferences : SharedPreferences, SharedPreferences.Editor {

    private val values = mutableMapOf<String, Any?>()

    override fun getAll() = values
    override fun getString(key: String, fallback: String?) = values[key] as String? ?: fallback
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, fallback: Set<String>?) = values[key] as Set<String>? ?: fallback
    override fun getInt(key: String, fallback: Int) = values[key] as Int? ?: fallback
    override fun getLong(key: String, fallback: Long) = values[key] as Long? ?: fallback
    override fun getFloat(key: String, fallback: Float) = values[key] as Float? ?: fallback
    override fun getBoolean(key: String, fallback: Boolean) = values[key] as Boolean? ?: fallback
    override fun contains(key: String) = key in values
    override fun edit() = this
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun putString(key: String, value: String?) = apply { values[key] = value }
    override fun putStringSet(key: String, value: Set<String>?) = apply { values[key] = value?.toSet() }
    override fun putInt(key: String, value: Int) = apply { values[key] = value }
    override fun putLong(key: String, value: Long) = apply { values[key] = value }
    override fun putFloat(key: String, value: Float) = apply { values[key] = value }
    override fun putBoolean(key: String, value: Boolean) = apply { values[key] = value }
    override fun remove(key: String) = apply { values.remove(key) }
    override fun clear() = apply { values.clear() }
    override fun commit() = true
    override fun apply() = Unit
}
