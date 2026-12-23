package io.github.ih8legal.chillcabin.prefs

/** Pref keys. Module keys live in the app's default prefs; app keys are read-only (anchors.md section 5). */
object Keys {
    const val ENABLED = "cabinSmokeEnabled"
    const val INTENSITY = "cabinSmokeIntensity"
    const val NATIVITY_ENABLED = "cabinNativityEnabled"
    const val NATIVITY_TEST_DAY = "cabinNativityTestDay"   // TEMPORARY: Int, 0 = real date, 1..31 = that day of December
    const val NATIVITY_TEST_SIZE = "cabinNativityTestSize" // TEMPORARY: Int, stable width in 0.1 % of the screen width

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
    const val MORNING_START = "morningStartFloat"        // Float hours, twilight colour windows; -1 = unset
    const val MORNING_END = "morningEndFloat"
    const val EVENING_START = "eveningStartFloat"
    const val EVENING_END = "eveningEndFloat"
    const val SYSTEM_TIME = "systemTime"                 // Float hours, effective time of day
    const val LIVE_COLORS = "liveColors"                 // Boolean, true -> wall clock
    const val MANUAL_COLOR = "manualColorKey"            // Int minutes of day

    const val EASTER_EGGS = "easterEggsEnabledKey"       // Boolean, default true; shows the app's own Christmas star

    const val BATTERY_SAVER = "batterySaverKey"
    const val PHONE_BATTERY_SAVER = "phoneBatterySaverKey"
    const val AUTO_BATTERY_SAVER = "autoBatterySaverKey"
    const val AUTO_BATTERY_SEEK = "autoBatterySaverSeekKey" // Int percent, default 15
}

object Defaults {
    const val ENABLED = true
    const val INTENSITY = 100
    const val NATIVITY_ENABLED = true
    const val NATIVITY_SIZE = 50
    const val NATIVITY_SIZE_MIN = 30
    const val NATIVITY_SIZE_MAX = 130
}
