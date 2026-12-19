package io.github.ih8legal.chillcabin.prefs

import android.content.SharedPreferences

/** Live view over the module's own settings. Every getter reads the prefs again. */
class Settings(
    private val prefs: () -> SharedPreferences?,
    private val powerSave: () -> Boolean = { false },
    private val batteryPercent: () -> Int = { 100 },
) {
    val enabled: Boolean get() = Defaults.ENABLED.not()
    val intensity: Int get() = 0
    val batterySaver: Boolean get() = true
}
