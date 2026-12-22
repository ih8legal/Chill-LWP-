package io.github.ih8legal.chillcabin.prefs

/** Pref keys. Module keys live in the app's default prefs; app keys are read-only (anchors.md section 5). */
object Keys {
    const val ENABLED = "cabinSmokeEnabled"
    const val INTENSITY = "cabinSmokeIntensity"
    // TEMPORARY style picker: Int 0/1/2 = A current / B billowy / C wispy trail
    const val SMOKE_STYLE = "cabinSmokeStyle"

    const val LIVE_WEATHER = "liveWeatherKey"            // Boolean, default false
    const val WEATHER_CODE = "weather_code_int_key"      // Int, weatherapi.com code, default 1003
    const val TEMPERATURE_TEXT = "temperatureKeyText"    // String, deg C, live mode only
    const val PRECIP_MM = "precip_mm"                    // String float mm/h, live
    const val PRECIP_MANUAL = "precipitationAmountKey"   // Int 0..30, x0.5 -> mm
    const val IS_SNOWING = "isSnowing"                   // Boolean
    const val WIND_KPH = "wind_kph"                      // String float, live
    const val WIND_DEGREE = "wind_degree"                // String float deg, live
    const val WIND_MANUAL = "windStrengthKey"            // Int -66..66, manual
    const val VISIBILITY = "visibility_normalized_key"   // Int 0..100, 100 = clear
    const val CURRENT_SEASON = "current_season"          // Int 0..3; never written by 1.2.7.6, so not read (season is computed)
    const val HEMISPHERE = "hemisphere"                  // Int, -1 = southern
    const val SUNRISE = "sunriseTimeFloatKey"            // Float hours
    const val SUNSET = "sunsetTimeFloatKey"              // Float hours
    const val SYSTEM_TIME = "systemTime"                 // Float hours, effective time of day
    const val LIVE_COLORS = "liveColors"                 // Boolean, true -> wall clock
    const val MANUAL_COLOR = "manualColorKey"            // Int minutes of day

    const val BATTERY_SAVER = "batterySaverKey"
    const val PHONE_BATTERY_SAVER = "phoneBatterySaverKey"
    const val AUTO_BATTERY_SAVER = "autoBatterySaverKey"
    const val AUTO_BATTERY_SEEK = "autoBatterySaverSeekKey" // Int percent, default 15
}

object Defaults {
    const val ENABLED = true
    const val INTENSITY = 60
    const val SMOKE_STYLE = 2 // TEMPORARY style picker: C (wispy trail)
}
