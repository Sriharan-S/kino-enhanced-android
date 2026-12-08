package me.sriharan.kino.core.sync

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Sync engine constants (wiki docs §14 and §22). All tunable. */
data class SyncSettings(
    // Clock sync
    val burstSamples: Int = 8,
    val burstInterval: Duration = 100.milliseconds,
    val resyncSamples: Int = 3,
    val resyncEvery: Duration = 2.minutes,

    // Drift measurement
    val tick: Duration = 250.milliseconds,
    val driftWindow: Int = 5,
    val settle: Duration = 1.seconds,

    // Zones
    val enterCorrection: Double = 0.25,
    val exitCorrection: Double = 0.08,
    val hardSeek: Double = 3.0,
    val pausedSeekTolerance: Double = 0.05,
    val minHardSeekInterval: Duration = 5.seconds,
    val initialSeekLatency: Double = 0.3,
    /**
     * When speed can't change ([maxDeviation] 0: YouTube), a drift of at least [enterCorrection] held this long is
     * closed with one seek (subject to [minHardSeekInterval]). Zero = off: rate correction closes it (Windows'
     * `StuckSeek`, wiki Reference-Sync §12).
     */
    val stuckSeekMs: Double = 0.0,

    // Rate controller
    /** ±5 %. */
    val maxDeviation: Double = 0.05,
    /** 0.5 % per second. */
    val slewPerSecond: Double = 0.005,
    /** Per second. */
    val gain: Double = 0.10,
    /** Don't spam the player with tiny changes. */
    val minRateStep: Double = 0.0005,
) {
    companion object {
        @JvmField
        val Default = SyncSettings()

        /**
         * YouTube items (spec §14.13): the IFrame API only offers coarse playback rates (0.25 steps), so there is no rate
         * correction. Up to 0.5 s is fine; beyond 1.5 s a seek fixes it, and so does a drift over 0.5 s that lasts 6 s
         * ([stuckSeekMs]). Its clock is coarser too, so the host re-anchors later.
         */
        @JvmField
        val YouTube = SyncSettings(
            enterCorrection = 0.5,
            exitCorrection = 0.5,
            hardSeek = 1.5,
            maxDeviation = 0.0,
            pausedSeekTolerance = 0.25,
            initialSeekLatency = 0.5,
            stuckSeekMs = 6000.0,
        )

        const val OFFSET_REPLACE_THRESHOLD_MS = 100.0
        const val OFFSET_BLEND_OLD = 0.8

        // RTT jump (C-11.4): a re-sync round whose RTT is this much above the committed one is set aside for a full burst.
        // Judged on the re-sync's own samples, so it costs no extra messages (§20).
        const val RTT_JUMP_FACTOR = 1.5
        const val RTT_JUMP_MIN_MS = 20.0

        val RTT_JUMP_COOLDOWN: Duration = 10.seconds
    }
}
