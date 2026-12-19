package io.github.ih8legal.chillcabin.ui

import android.content.SharedPreferences
import io.github.ih8legal.chillcabin.prefs.Defaults
import io.github.ih8legal.chillcabin.prefs.Keys

/** View-free logic behind the Chimney Smoke row (Task 9). Writes go to the app's own prefs, read live by the hooks. */
class SmokeRowBinder(private val prefs: SharedPreferences) {
    fun initialChecked(): Boolean = prefs.getBoolean(Keys.ENABLED, Defaults.ENABLED)

    fun initialIntensity(): Int = prefs.getInt(Keys.INTENSITY, Defaults.INTENSITY).coerceIn(0, 100)

    fun onChecked(v: Boolean) {
        prefs.edit().putBoolean(Keys.ENABLED, v).apply()
    }

    fun onIntensity(v: Int) {
        prefs.edit().putInt(Keys.INTENSITY, v.coerceIn(0, 100)).apply()
    }

    /** The intensity slider only makes sense while the smoke is on. */
    fun sliderVisible(checked: Boolean): Boolean = checked
}
