package me.sriharan.kino.core.sync

import kotlin.math.abs

/**
 * Turns the sync engine's zone into the status other viewers see (spec §12): "sync", "catching", "buffering",
 * "mismatch", "waiting" or "nofile". Reports only changes, and debounces them, so the theatre sees state changes and not
 * a stream (spec §20). Buffering is only reported once it has lasted 2 s (spec §14.10).
 */
class StatusReporter {
    private var sent = "sync"
    private var candidate: String? = null
    private var candidateSince = 0.0
    private var bufferingSince = Double.NaN

    val current: String get() = sent

    /** Returns the status to send now, or null if nothing changed. */
    fun update(zone: SyncZone, mismatch: Boolean, nowMs: Double, drift: Double = Double.POSITIVE_INFINITY): String? {
        val buffering = zone == SyncZone.Buffering
        if (!buffering) bufferingSince = Double.NaN
        else if (bufferingSince.isNaN()) bufferingSince = nowMs
        val longBuffering = buffering && nowMs - bufferingSince >= BUFFERING_DELAY_MS

        val desired = when {
            longBuffering -> "buffering"
            zone == SyncZone.Waiting -> "waiting"
            zone == SyncZone.NoFile -> "nofile"
            mismatch -> "mismatch"
            zone == SyncZone.Seeking || (zone == SyncZone.Correcting && abs(drift) >= CATCHING_DRIFT) -> "catching"
            zone == SyncZone.Settling || zone == SyncZone.Starting || zone == SyncZone.Buffering ||
                zone == SyncZone.Idle -> sent // transient: keep
            else -> "sync"
        }

        if (desired == sent) {
            candidate = null
            return null
        }
        // Buffering already waited 2 s; anything else must hold for the debounce period.
        if (desired == "buffering" || (candidate == desired && nowMs - candidateSince >= DEBOUNCE_MS)) {
            sent = desired
            candidate = null
            return desired
        }
        if (candidate != desired) {
            candidate = desired
            candidateSince = nowMs
        }
        return null
    }

    companion object {
        const val BUFFERING_DELAY_MS = 2000.0
        const val DEBOUNCE_MS = 1000.0

        /** A drift smaller than this is eased back quietly and still counts as in sync (seconds). */
        const val CATCHING_DRIFT = 0.5
    }
}
