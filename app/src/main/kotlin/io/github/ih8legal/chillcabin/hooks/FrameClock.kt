package io.github.ih8legal.chillcabin.hooks

/**
 * Per-renderer animation clock. Time is accumulated in Double seconds and wrapped at [periodSec]
 * before it becomes a Float, so the shader never sees a large value. Under battery saver ([tick]
 * with frozen = true) dt is 0 and time holds still; it resumes from the same value, no jump.
 * A long gap (screen off, wallpaper hidden) counts as at most [maxDtSec].
 */
class FrameClock(val periodSec: Double = 20.0, val maxDtSec: Double = 0.25) {
    private var lastNanos = 0L
    private var started = false
    private var acc = 0.0

    var dtSec: Float = 0f
        private set
    var timeSec: Float = 0f
        private set

    fun tick(nowNanos: Long, frozen: Boolean) {
        var dt = 0.0
        if (started) {
            val d = nowNanos - lastNanos
            dt = if (d > 0) (d / 1e9).coerceAtMost(maxDtSec) else 0.0
        }
        started = true
        lastNanos = nowNanos
        if (frozen) dt = 0.0
        acc = (acc + dt) % periodSec
        dtSec = dt.toFloat()
        timeSec = acc.toFloat()
    }
}
