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
    // TEMPORARY style picker: 0 = A, 1 = B, 2 = C
    val smokeStyle: Int get() = int(Keys.SMOKE_STYLE, Defaults.SMOKE_STYLE).let { if (it in 0..2) it else Defaults.SMOKE_STYLE }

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
