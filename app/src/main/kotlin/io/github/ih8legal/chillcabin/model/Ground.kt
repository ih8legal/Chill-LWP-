package io.github.ih8legal.chillcabin.model

import kotlin.math.abs

/**
 * Finds firm ground in plain view for the nativity, on hills whose shapes are only known at run time:
 * the app shuffles its hill pictures and stretches them to random heights every time it builds a scene.
 */
object Ground {
    /** A place to stand: [hill] = index into the hills, [column] and [y] (down is positive) of the foot. */
    data class Place(val hill: Int, val column: Int, val y: Float)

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
     * How far the tallest trees of landscape layer [layer] rise above its ridge, for a screen [worldH]
     * high: they are up to 0.2 * layer * 0.365 * 0.4 of the screen tall and stand 30 % below the ridge
     * (dk0.b0). The ridge is lined with them, so that whole band counts as covered.
     */
    fun treeTop(layer: Int, worldH: Float): Float = 0.7f * 0.2f * layer * 0.365f * 0.4f * worldH

    /**
     * The best place for something [width] wide. [hills] are the ridges from the farthest to the
     * nearest, as heights per column (columns [step] apart, the same screen x in every hill), and
     * [trees] how far each hill's trees rise above it.
     *
     * The farthest hill wins that has a place no nearer hill or tree can cover; on it the flattest
     * place, a little nearer to [restColumn] when places are equally flat. If no hill has one, the
     * place that is covered least. The nearest hill is never used: that is the foreground.
     *
     * On the farthest hill the foot is on the ridge, at the LOWEST ground under the thing, so no corner
     * hangs in the air. On a nearer hill it stands among trees taller than itself, so it comes down the
     * slope to where those are rooted; on the ridge it would seem to hang in their tops.
     */
    fun place(hills: List<FloatArray>, trees: FloatArray, step: Float, width: Float, restColumn: Float): Place? {
        val n = hills.minOfOrNull { it.size } ?: return null
        if (hills.size < 2 || !(step > 0f)) return null
        val half = maxOf(1, Math.ceil((width / 2f / step).toDouble()).toInt())
        var fallback: Place? = null
        var most = -Float.MAX_VALUE
        for (h in 0 until hills.size - 1) {
            var best: Place? = null
            var bestCost = Float.MAX_VALUE
            for (c in half until n - half) {
                val low = lowest(hills[h], c, half); val high = highest(hills[h], c, half)
                if (low.isNaN()) continue
                val foot = if (h == 0) low else low + trees[h] * ROOTS
                var clear = Float.MAX_VALUE
                for (j in h + 1 until hills.size) {
                    val front = highest(hills[j], c, half)
                    if (!front.isNaN()) clear = minOf(clear, front - trees[j] - foot)
                }
                if (clear > most) { most = clear; fallback = Place(h, c, foot) }
                if (clear < 0f) continue
                val cost = low - high + PULL * abs(c - restColumn) * step
                if (cost < bestCost) { bestCost = cost; best = Place(h, c, foot) }
            }
            if (best != null) return best
        }
        return fallback
    }

    /** The largest / smallest height within [half] columns of [c]; NaN when the hill has a gap there. */
    private fun lowest(y: FloatArray, c: Int, half: Int): Float {
        var v = -Float.MAX_VALUE
        for (k in c - half..c + half) { if (y[k].isNaN()) return Float.NaN; v = maxOf(v, y[k]) }
        return v
    }

    private fun highest(y: FloatArray, c: Int, half: Int): Float {
        var v = Float.MAX_VALUE
        for (k in c - half..c + half) { if (y[k].isNaN()) return Float.NaN; v = minOf(v, y[k]) }
        return v
    }

    private const val PULL = 0.04f

    /** Trees reach 70 % of their height above the ridge ([treeTop]) and stand the other 30 % below it. */
    private const val ROOTS = 0.3f / 0.7f
}
