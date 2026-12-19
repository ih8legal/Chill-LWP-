package io.github.ih8legal.chillcabin.hooks

/** STUB (Task 8 RED). */
class FrameClock(val periodSec: Double = 20.0, val maxDtSec: Double = 0.25) {
    var dtSec: Float = -1f; private set
    var timeSec: Float = -1f; private set
    fun tick(nowNanos: Long, frozen: Boolean) {}
}
