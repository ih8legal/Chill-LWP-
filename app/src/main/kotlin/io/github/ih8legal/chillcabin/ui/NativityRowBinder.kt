package io.github.ih8legal.chillcabin.ui

import android.content.SharedPreferences
import io.github.ih8legal.chillcabin.prefs.Defaults
import io.github.ih8legal.chillcabin.prefs.Keys

/** View-free logic behind the Nativity Star row. */
class NativityRowBinder(private val prefs: SharedPreferences) {
    fun initialChecked(): Boolean = prefs.getBoolean(Keys.NATIVITY_ENABLED, Defaults.NATIVITY_ENABLED)

    fun onChecked(v: Boolean) { prefs.edit().putBoolean(Keys.NATIVITY_ENABLED, v).apply() }
}
