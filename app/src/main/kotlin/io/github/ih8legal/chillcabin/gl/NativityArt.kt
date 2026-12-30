package io.github.ih8legal.chillcabin.gl

/**
 * The nativity silhouette as plain path data, so the device (android.graphics) and the offline
 * preview (tools/preview/nativity_preview.py, which reads this file) draw the same shapes.
 *
 * Units: 1 = the stable's width; x = 0 is its middle, y = 0 the ground, y grows DOWN.
 * Commands: `M x y`, `L x y`, `C x1 y1 x2 y2 x y`, `Z`, and `O cx cy rx ry` for an ellipse.
 */
object NativityArt {
    /** The texture covers x in [-HALF, HALF] and y in [TOP, TOP + 2 * HALF]. */
    const val HALF = 0.54f
    const val TOP = -0.80f

    /** Texture channels: the dark silhouette, the lit inside of the stable, the child. */
    enum class Channel { SILHOUETTE, INSIDE, CHILD }

    /** [stroke] is the line width, or 0 for a filled shape. */
    class Shape(val channel: Channel, val stroke: Float, val d: String)

    val SHAPES = listOf(
        // inside of the stable
        Shape(Channel.INSIDE, 0f, "M -.36 0 L -.36 -.42 L 0 -.63 L .36 -.42 L .36 0 Z"),
        // roof, posts, beam, king post, braces, ground
        Shape(Channel.SILHOUETTE, .052f, "M -.49 -.38 L 0 -.665 L .49 -.38"),
        Shape(Channel.SILHOUETTE, .036f, "M -.37 0 L -.37 -.44 M .37 0 L .37 -.44"),
        Shape(Channel.SILHOUETTE, .026f, "M -.38 -.435 L .38 -.435 M 0 -.435 L 0 -.64"),
        Shape(Channel.SILHOUETTE, .018f, "M -.37 -.33 L -.27 -.43 M .37 -.33 L .27 -.43"),
        Shape(Channel.SILHOUETTE, 0f, "M -.50 .03 C -.4 -.014 .4 -.014 .50 .03 Z"),
        // manger
        Shape(Channel.SILHOUETTE, 0f, "M -.095 -.108 L .095 -.108 L .065 -.055 L -.065 -.055 Z"),
        Shape(Channel.SILHOUETTE, .016f, "M -.06 0 L .03 -.07 M .06 0 L -.03 -.07"),
        // Mary, kneeling, veiled, hands together
        Shape(
            Channel.SILHOUETTE, 0f,
            "M -.300 0 C -.305 -.06 -.285 -.12 -.258 -.165 C -.250 -.185 -.245 -.200 -.240 -.222 " +
                "C -.232 -.262 -.170 -.266 -.158 -.226 C -.154 -.205 -.160 -.190 -.170 -.180 " +
                "C -.158 -.150 -.158 -.115 -.160 -.080 C -.145 -.050 -.128 -.025 -.124 0 Z",
        ),
        Shape(Channel.SILHOUETTE, .024f, "M -.190 -.135 L -.142 -.135 L -.128 -.165"),
        // Joseph, standing, head bowed, with his staff
        Shape(
            Channel.SILHOUETTE, 0f,
            "M .130 0 C .140 -.10 .135 -.18 .150 -.245 C .155 -.265 .165 -.272 .172 -.276 " +
                "C .140 -.290 .140 -.345 .178 -.350 C .222 -.350 .226 -.300 .208 -.276 " +
                "C .240 -.262 .250 -.235 .252 -.20 C .256 -.12 .262 -.06 .270 0 Z",
        ),
        Shape(Channel.SILHOUETTE, .026f, "M .165 -.225 L .112 -.195"),
        Shape(Channel.SILHOUETTE, .018f, "M .100 0 L .110 -.36 C .112 -.395 .075 -.395 .078 -.365"),
        // Jesus in the manger
        Shape(Channel.CHILD, 0f, "O -.035 -.128 .021 .021 O .03 -.118 .055 .018"),
    )

    /** One parsed path command: [op] is M, L, C, Z or O with its numbers. */
    class Cmd(val op: Char, val v: FloatArray)

    private fun count(op: Char) = when (op) { 'M', 'L' -> 2; 'C' -> 6; 'O' -> 4; 'Z' -> 0; else -> -1 }

    fun parse(d: String): List<Cmd> {
        val tok = d.trim().split(Regex("\\s+"))
        val out = ArrayList<Cmd>()
        var i = 0
        while (i < tok.size) {
            val op = tok[i].singleOrNull() ?: throw IllegalArgumentException("not a command: ${tok[i]}")
            val n = count(op)
            require(n >= 0) { "unknown command $op" }
            require(i + n < tok.size) { "$op needs $n numbers" }
            out += Cmd(op, FloatArray(n) { k -> tok[i + 1 + k].toFloat() })
            i += n + 1
        }
        return out
    }
}
