package org.focusguard.engine

import org.focusguard.ffi.breathingAt

/** Where the breathing exercise stands. [fill] goes from 0 (empty) to 1 (full). */
data class Breath(val inhaling: Boolean, val fill: Float, val leftMs: Long)

/** The rhythm of the breathing exercise, computed by the Rust core. */
object Breathing {
    fun at(elapsedMs: Long): Breath {
        val moment = breathingAt(elapsedMs.coerceAtLeast(0).toULong())
        return Breath(moment.inhaling, moment.fill.toInt() / 1000f, moment.leftMs.toLong())
    }
}
