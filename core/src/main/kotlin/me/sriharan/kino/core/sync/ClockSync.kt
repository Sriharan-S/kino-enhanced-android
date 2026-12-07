package me.sriharan.kino.core.sync

import kotlin.math.abs

/**
 * NTP-style clock offset estimation against the theatre (wiki docs §14.3).
 * theatreNow ≈ localNow + [offset], where localNow is a monotonic clock.
 */
class ClockSync(private val localNow: () -> Double = { monotonicMs() }) {
    private data class Sample(val rtt: Double, val offset: Double)

    private val samples = mutableListOf<Sample>()
    private val gate = Any()

    @Volatile
    var offset: Double = 0.0
        private set

    @Volatile
    var rttMs: Double = Double.NaN
        private set

    @Volatile
    var isSynced: Boolean = false
        private set

    val localNowMs: Double get() = localNow()
    val theatreNowMs: Double get() = localNow() + offset

    /** Records one ping/pong exchange: [t0]/[t1] are local send/receive times, [ts] is theatre time. */
    fun addSample(t0: Double, ts: Double, t1: Double) {
        val rtt = t1 - t0
        if (rtt < 0 || rtt > 10_000) return
        synchronized(gate) { samples.add(Sample(rtt, ts - (t0 + t1) / 2.0)) }
    }

    /** The RTT the collected samples would commit (median of the best 3), or NaN with none. */
    val pendingRttMs: Double
        get() = synchronized(gate) { median(samples.sortedBy { it.rtt }.take(3).map { it.rtt }) }

    /** Test hook: as if the last commit had measured this RTT. */
    internal fun setCommittedRttForTest(ms: Double) {
        rttMs = ms
    }

    /** Drops the collected samples without committing them. */
    fun discardSamples() {
        synchronized(gate) { samples.clear() }
    }

    /** Applies the collected samples: best 3 by RTT, median offset; blended unless the jump is large. */
    fun commit(): Boolean {
        val offset: Double
        val rtt: Double
        synchronized(gate) {
            if (samples.isEmpty()) return false
            val best = samples.sortedBy { it.rtt }.take(3)
            offset = median(best.map { it.offset })
            rtt = median(best.map { it.rtt })
            samples.clear()
        }

        this.offset = if (!isSynced || abs(offset - this.offset) > SyncSettings.OFFSET_REPLACE_THRESHOLD_MS) offset
        else SyncSettings.OFFSET_BLEND_OLD * this.offset + (1 - SyncSettings.OFFSET_BLEND_OLD) * offset
        rttMs = rtt
        isSynced = true
        return true
    }

    companion object {
        @JvmStatic
        fun monotonicMs(): Double = System.nanoTime() / 1_000_000.0

        /**
         * C-11.4: the round's RTT is over 1.5 × the committed RTT and at least 20 ms more (below that it is noise). Its
         * offsets would carry the new path's delay, so a full burst measures the new path instead.
         */
        @JvmStatic
        fun rttJumped(roundRttMs: Double, committedRttMs: Double): Boolean =
            committedRttMs > 0 && roundRttMs > SyncSettings.RTT_JUMP_FACTOR * committedRttMs &&
                roundRttMs - committedRttMs >= SyncSettings.RTT_JUMP_MIN_MS

        internal fun median(values: Iterable<Double>): Double {
            val a = values.sorted()
            if (a.isEmpty()) return Double.NaN
            return if (a.size % 2 == 1) a[a.size / 2] else (a[a.size / 2 - 1] + a[a.size / 2]) / 2.0
        }
    }
}
