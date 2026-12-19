package io.github.ih8legal.chillcabin.model

enum class Season { WINTER, SPRING, SUMMER, AUTUMN }

data class WeatherSnapshot(
    val tempC: Float?, val season: Season, val windKph: Float, val windFromDeg: Float,
    val raining: Boolean, val snowing: Boolean, val precipMm: Float,
    val fog: Float, val daylight: Float, val twilight: Float,
)

class SmokeParams(
    val amount: Float, val height: Float, val thickness: Float, val lean: Float,
    val turbulence: Float, val fogBlend: Float, val tint: FloatArray,
) {
    override fun equals(other: Any?): Boolean = other is SmokeParams &&
        amount == other.amount && height == other.height && thickness == other.thickness &&
        lean == other.lean && turbulence == other.turbulence && fogBlend == other.fogBlend &&
        tint.contentEquals(other.tint)

    override fun hashCode(): Int {
        var h = amount.hashCode()
        h = 31 * h + height.hashCode(); h = 31 * h + thickness.hashCode()
        h = 31 * h + lean.hashCode(); h = 31 * h + turbulence.hashCode()
        h = 31 * h + fogBlend.hashCode(); return 31 * h + tint.contentHashCode()
    }
}

object SmokeModel {
    fun baseAmount(tempC: Float?, season: Season, minuteOfDay: Int): Float = 0f

    fun params(w: WeatherSnapshot, minuteOfDay: Int, intensity: Int): SmokeParams =
        SmokeParams(0f, 0f, 0f, 0f, 0f, 0f, floatArrayOf(0f, 0f, 0f))
}

class Smoother(val seconds: Float) {
    fun step(target: SmokeParams, dtSec: Float): SmokeParams = target
}
