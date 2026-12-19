package io.github.ih8legal.chillcabin.prefs

import android.content.SharedPreferences
import io.github.ih8legal.chillcabin.model.Season
import io.github.ih8legal.chillcabin.model.WeatherSnapshot
import java.time.LocalDateTime

object WeatherMath {
    fun parseTemp(s: String?): Float? = 99f
    fun seasonFromFraction(f: Float): Season = Season.SUMMER
    fun seasonFromDate(dayOfYear: Int, leap: Boolean, hemisphere: Int): Season = Season.SUMMER
    fun daylight(hour: Float, sunrise: Float, sunset: Float): Float = 0.5f
    fun twilight(hour: Float, sunrise: Float, sunset: Float): Float = 0.5f
}

class WeatherSource(
    private val prefs: SharedPreferences,
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
) {
    fun snapshot(): WeatherSnapshot =
        WeatherSnapshot(99f, Season.SUMMER, 0f, 0f, false, false, 0f, 0f, 0.5f, 0.5f)
    fun close() {}
}
