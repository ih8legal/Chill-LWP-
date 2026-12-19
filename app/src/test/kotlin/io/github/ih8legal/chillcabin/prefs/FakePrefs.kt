package io.github.ih8legal.chillcabin.prefs

import android.content.SharedPreferences

/** In-memory SharedPreferences with listener notification on edit. */
class FakePrefs : SharedPreferences {
    private val map = LinkedHashMap<String, Any?>()
    private val listeners = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()
    val listenerCount get() = listeners.size

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(map)
    override fun getString(k: String, d: String?) = map[k] as String? ?: d
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(k: String, d: MutableSet<String>?) = map[k] as MutableSet<String>? ?: d
    override fun getInt(k: String, d: Int) = map[k] as Int? ?: d
    override fun getLong(k: String, d: Long) = map[k] as Long? ?: d
    override fun getFloat(k: String, d: Float) = map[k] as Float? ?: d
    override fun getBoolean(k: String, d: Boolean) = map[k] as Boolean? ?: d
    override fun contains(k: String) = map.containsKey(k)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) { listeners.add(l) }
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) { listeners.remove(l) }

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private val removed = LinkedHashSet<String>()
        private var clear = false
        override fun putString(k: String, v: String?) = apply { pending[k] = v }
        override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v }
        override fun putInt(k: String, v: Int) = apply { pending[k] = v }
        override fun putLong(k: String, v: Long) = apply { pending[k] = v }
        override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
        override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
        override fun remove(k: String) = apply { removed.add(k); pending.remove(k) }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean {
            val changed = LinkedHashSet<String>()
            if (clear) { changed.addAll(map.keys); map.clear() }
            for (k in removed) if (map.remove(k) != null) changed.add(k)
            for ((k, v) in pending) { if (v == null) map.remove(k) else map[k] = v; changed.add(k) }
            for (k in changed) for (l in listeners.toList()) l.onSharedPreferenceChanged(this@FakePrefs, k)
            return true
        }
        override fun apply() { commit() }
    }
}
