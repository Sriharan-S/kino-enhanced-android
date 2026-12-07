package me.sriharan.kino.core.sync

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Smooth playback-rate controller (wiki docs §14.8).
 * Proportional, capped at ±maxDeviation, slew-limited, and braking early (√(2·S·|d|)) so it never overshoots.
 * Hysteresis: correction starts at enterCorrection and runs until |drift| < exitCorrection.
 */
class RateController(private val settings: SyncSettings) {
    /** Current deviation from 1.0× (e.g. +0.03 = 1.03×). */
    var deviation: Double = 0.0
        private set

    var correcting: Boolean = false
        private set

    val rate: Double get() = 1.0 + deviation

    /**
     * @param drift Seconds; positive = ahead of the expected position.
     * @param dt Seconds since the previous update.
     */
    fun update(drift: Double, dt: Double): Double {
        val abs = abs(drift)
        if (!correcting && abs >= settings.enterCorrection) correcting = true
        else if (correcting && abs < settings.exitCorrection) correcting = false

        var want = 0.0
        if (correcting) {
            val magnitude = min(settings.gain * abs, min(settings.maxDeviation, sqrt(2 * settings.slewPerSecond * abs)))
            want = -sign(drift) * magnitude // ahead → slow down, behind → speed up
        }

        val maxStep = settings.slewPerSecond * dt
        deviation += (want - deviation).coerceIn(-maxStep, maxStep)
        if (abs(deviation) < 1e-9) deviation = 0.0
        return rate
    }

    fun reset() {
        deviation = 0.0
        correcting = false
    }
}
