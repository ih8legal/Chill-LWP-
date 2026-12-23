package io.github.ih8legal.chillcabin.model

import kotlin.math.abs

/**
 * Finds firm ground for the nativity on a hill whose shape is only known at run time: the app
 * shuffles its hill pictures and stretches them to random heights every time it builds a scene.
 */
object Ground {
    /** Where to stand: [u] = fraction across the hill's tile, [y] = height in the app's units, down is positive. */
    data class Foot(val u: Float, val y: Float)

    /**
     * The ridge per column, as a fraction of the picture's height from its top, from an RGBA image of
     * [cols] x [rows] whose first row is the top. NaN for a column with no hill in it. The hill is
     * read from the RED byte: while a scene is drawn the app masks writes to alpha
     * (glColorMask(true, true, true, false), vb0.onDrawFrame), so alpha always reads back as 0.
     */
    fun ridge(rgba: ByteArray, cols: Int, rows: Int): FloatArray = FloatArray(cols) { c ->
        fun a(r: Int) = rgba[(r * cols + c) * 4].toInt() and 0xFF
        var r = 0
        while (r < rows && a(r) < 128) r++
        when (r) {
            rows -> Float.NaN
            0 -> 0f
            else -> {
                val before = a(r - 1); val here = a(r) // the edge lies between these two row centres
                (r - 0.5f + (127.5f - before) / (here - before)) / rows
            }
        }
    }

    /**
     * The flattest place for something [width] wide, within the span the ridge was measured on
     * ([u0]..[u1] of a tile [tileW] x [tileH] whose top is at [top]), a little nearer to [restU] when
     * places are equally flat. The foot is the LOWEST ground under it, so no corner hangs in the air.
     */
    fun foot(ridge: FloatArray, u0: Float, u1: Float, tileW: Float, tileH: Float, top: Float, width: Float, restU: Float): Foot? {
        val n = ridge.size
        val step = (u1 - u0) * tileW / n
        if (n < 3 || !(step > 0f) || !(tileH > 0f)) return null
        val half = maxOf(1, Math.ceil((width / 2f / step).toDouble()).toInt())
        var best: Foot? = null
        var bestCost = Float.MAX_VALUE
        for (c in half until n - half) {
            var high = Float.MAX_VALUE; var low = -Float.MAX_VALUE; var whole = true
            for (k in c - half..c + half) {
                val v = ridge[k]
                if (v.isNaN()) { whole = false; break }
                if (v < high) high = v
                if (v > low) low = v
            }
            if (!whole) continue
            val u = u0 + (c + 0.5f) / n * (u1 - u0)
            val cost = (low - high) * tileH + PULL * abs(u - restU) * tileW
            if (cost < bestCost) { bestCost = cost; best = Foot(u, top + low * tileH) }
        }
        return best
    }

    private const val PULL = 0.04f
}
