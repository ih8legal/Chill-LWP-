package io.github.ih8legal.chillcabin.prefs

import android.content.SharedPreferences

/**
 * Live view over the module's own settings. Every getter reads the prefs again,
 * so a switch flipped while the wallpaper is visible takes effect on the next frame.
 * Effective battery saver follows anchors.md section 5.
 */
class Settings(
    private val prefs: () -> SharedPreferences?,
    private val powerSave: () -> Boolean = { false },
    private val batteryPercent: () -> Int = { 100 },
) {
    val enabled: Boolean get() = bool(Keys.ENABLED, Defaults.ENABLED)
    val intensity: Int get() = int(Keys.INTENSITY, Defaults.INTENSITY).coerceIn(0, 100)

    val nativityEnabled: Boolean get() = bool(Keys.NATIVITY_ENABLED, Defaults.NATIVITY_ENABLED)
    /** 0 = follow the calendar, 1..31 = that day of December (TEMPORARY test slider). */
    val nativityTestDay: Int get() = int(Keys.NATIVITY_TEST_DAY, 0).coerceIn(0, 31)
    /** Stable width as a fraction of the screen width. */
    val nativitySize: Float
        get() = int(Keys.NATIVITY_TEST_SIZE, Defaults.NATIVITY_SIZE)
            .coerceIn(Defaults.NATIVITY_SIZE_MIN, Defaults.NATIVITY_SIZE_MAX) / 1000f
    /** The app's own "easter eggs" setting. */
    val easterEggs: Boolean get() = bool(Keys.EASTER_EGGS, true)

    val batterySaver: Boolean
        get() {
            if (bool(Keys.BATTERY_SAVER, false)) return true
            if (bool(Keys.PHONE_BATTERY_SAVER, false) && runCatching(powerSave).getOrDefault(false)) return true
            if (bool(Keys.AUTO_BATTERY_SAVER, false)) {
                val pct = runCatching(batteryPercent).getOrDefault(100)
                if (pct <= int(Keys.AUTO_BATTERY_SEEK, 15)) return true
            }
            return false
        }

    private fun bool(k: String, d: Boolean) =
        try { prefs()?.getBoolean(k, d) ?: d } catch (_: ClassCastException) { d }

    private fun int(k: String, d: Int) =
        try { prefs()?.getInt(k, d) ?: d } catch (_: ClassCastException) { d }
}
