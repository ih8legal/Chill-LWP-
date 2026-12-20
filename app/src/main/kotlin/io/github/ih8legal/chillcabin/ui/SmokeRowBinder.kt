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

    // TEMPORARY style picker: the "Smoke style" row under the slider (same visibility rule).
    fun initialStyle(): Int = styleOf(prefs.getInt(Keys.SMOKE_STYLE, Defaults.SMOKE_STYLE))

    /** Tap: A -> B -> C -> A. Writes the pref and returns the new style. */
    fun cycleStyle(): Int {
        val next = (initialStyle() + 1) % STYLE_COUNT
        prefs.edit().putInt(Keys.SMOKE_STYLE, next).apply()
        return next
    }

    companion object {
        const val STYLE_COUNT = 3
        private val NAMES = arrayOf("A \u2014 current", "B \u2014 billowy", "C \u2014 wispy trail")

        fun styleOf(v: Int): Int = if (v in 0 until STYLE_COUNT) v else Defaults.SMOKE_STYLE

        fun styleName(style: Int): String = NAMES[styleOf(style)]

        fun styleLabel(style: Int): String = "Smoke style: " + styleName(style)
    }
}
