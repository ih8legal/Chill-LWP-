package io.github.ih8legal.chillcabin.ui

import android.content.SharedPreferences
import io.github.ih8legal.chillcabin.prefs.Defaults
import io.github.ih8legal.chillcabin.prefs.Keys

/** View-free logic behind the Nativity Star rows. The two test sliders are TEMPORARY. */
class NativityRowBinder(private val prefs: SharedPreferences) {
    fun initialChecked(): Boolean = prefs.getBoolean(Keys.NATIVITY_ENABLED, Defaults.NATIVITY_ENABLED)

    fun onChecked(v: Boolean) { prefs.edit().putBoolean(Keys.NATIVITY_ENABLED, v).apply() }

    /** 0 = follow the calendar, 1..31 = pretend it is that day of December. */
    fun initialDay(): Int = prefs.getInt(Keys.NATIVITY_TEST_DAY, 0).coerceIn(0, 31)

    fun onDay(v: Int) { prefs.edit().putInt(Keys.NATIVITY_TEST_DAY, v.coerceIn(0, 31)).apply() }

    fun dayLabel(v: Int): String = if (v <= 0) "Test date: today" else "Test date: Dec $v"

    /** Stable width in tenths of a percent of the screen width. */
    fun initialSize(): Int =
        prefs.getInt(Keys.NATIVITY_TEST_SIZE, Defaults.NATIVITY_SIZE).coerceIn(Defaults.NATIVITY_SIZE_MIN, Defaults.NATIVITY_SIZE_MAX)

    fun onSize(v: Int) {
        prefs.edit().putInt(Keys.NATIVITY_TEST_SIZE, v.coerceIn(Defaults.NATIVITY_SIZE_MIN, Defaults.NATIVITY_SIZE_MAX)).apply()
    }

    fun sizeLabel(v: Int): String = "Test size: ${v / 10}.${v % 10}%"
}
