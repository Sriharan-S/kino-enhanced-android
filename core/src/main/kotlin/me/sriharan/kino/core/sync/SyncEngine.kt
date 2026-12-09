package me.sriharan.kino.core.sync

import me.sriharan.kino.core.protocol.Anchor
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.time.DurationUnit

/** What the sync engine needs from a media player. Implementations must be thread-safe. */
interface Playback {
    /** Current position in seconds, or null when nothing is loaded (NaN counts as null). */
    val position: Double?

    /** Length of the loaded file in seconds, or null if unknown. */
    val mediaDuration: Double?
    val isPaused: Boolean
    val isBuffering: Boolean
    fun setPaused(paused: Boolean)
    fun seek(seconds: Double)
    fun setSpeed(speed: Double)
}

/**
 * [Waiting]: this copy has ended before the screen's timeline (a shorter file); holds until the next anchor.
 * [NoFile]: the current item has no file loaded here yet (unmapped, or still loading).
 */
enum class SyncZone { Idle, Paused, Starting, Settling, InSync, Correcting, Seeking, Buffering, Host, Waiting, NoFile }

data class SyncStatus(val zone: SyncZone, val drift: Double, val rate: Double, val seekLatency: Double)

/**
 * Keeps a player aligned with the screen's anchor (wiki docs §14).
 * Call [tick] periodically (every ~250 ms). Anchors may arrive on any thread.
 *
 * @param schedule Runs an action after a delay in ms (the scheduled start); defaults to a shared daemon timer thread.
 */
class SyncEngine(
    private val player: Playback,
    private val theatreNowMs: () -> Double,
    private val localNowMs: () -> Double,
    settings: SyncSettings? = null,
    schedule: ((delayMs: Double, action: () -> Unit) -> Unit)? = null,
) {
    private val schedule: (Double, () -> Unit) -> Unit = schedule ?: ::scheduleOnTimer
    private var s: SyncSettings = settings ?: SyncSettings.Default
    private var rateCtl = RateController(s)
    private val gate = Any()

    private var anchorValue: Anchor? = null
    private val drifts = ArrayDeque<Double>()
    private var lastDisruption = Double.NEGATIVE_INFINITY
    private var lastHardSeek = Double.NEGATIVE_INFINITY
    private var lastPausedSeek = Double.NEGATIVE_INFINITY
    private var appliedSpeed = 1.0
    private var scheduledStartSeq = -1L
    private var calibrateAfterSeek = false
    private var checkJump = false // first playing step after a new anchor: obey a big jump at once
    private val seekLatencies = ArrayDeque<Double>()
    private var offSince: Double? = null // since when (local ms) the median drift has been at least enterCorrection

    /**
     * When false, anchors are stored but not acted on. A session keeps this off until its clock is synced, so an
     * anchor is never applied against an unsynced clock.
     */
    @Volatile
    var enabled: Boolean = true

    /** Zones and rate limits; switched per item (e.g. [SyncSettings.YouTube]). */
    var settings: SyncSettings
        get() = synchronized(gate) { s }
        set(value) {
            synchronized(gate) {
                if (value === s) return
                resetRate()
                s = value
                rateCtl = RateController(value)
                drifts.clear()
                offSince = null
            }
        }

    /**
     * When true, the engine only drives the player if [loadedItemId] is the anchor's item. Otherwise it would
     * apply the new item's timeline to the previous file while the new one loads.
     */
    @Volatile
    var requireLoadedItem: Boolean = false

    /** The playlist item whose file is loaded in the player (set by the app). */
    @Volatile
    var loadedItemId: String? = null

    /** Local-only nudge in ms (e.g. Bluetooth delay). Positive = play later. */
    @Volatile
    var personalOffsetMs: Double = 0.0

    /** Seconds a seek takes to resume playback on this player; learned from hard seeks. */
    @Volatile
    var seekLatency: Double = s.initialSeekLatency
        private set

    @Volatile
    var status: SyncStatus = SyncStatus(SyncZone.Idle, 0.0, 1.0, 0.0)
        private set

    val anchor: Anchor? get() = synchronized(gate) { anchorValue }

    /**
     * Applies a new anchor and acts on it immediately. Waiting for the next [tick] (250 ms) could miss
     * a scheduled start entirely, because the theatre's minimum lead is only 200 ms.
     */
    fun applyAnchor(anchor: Anchor) {
        synchronized(gate) {
            val prev = anchorValue
            if (prev != null && anchor.seq < prev.seq) return // stale
            if (prev != null && anchor.seq == prev.seq) {
                anchorValue = anchor
                return
            }

            anchorValue = anchor
            checkJump = true
            lastHardSeek = Double.NEGATIVE_INFINITY // the throttle stops seek loops, not deliberate host seeks
            disrupt(localNowMs())
            if (enabled) status = step(0.0)
        }
    }

    /**
     * [dtSeconds] is clamped to 0–1 s (a negative or non-finite one counts as 0), as the session already passes it
     * (shared sync vector engine/dt-range).
     */
    fun tick(dtSeconds: Double) {
        val dt = if (dtSeconds.isFinite()) dtSeconds.coerceIn(0.0, 1.0) else 0.0
        synchronized(gate) { if (enabled) status = step(dt) }
    }

    private fun step(dt: Double): SyncStatus {
        val a = anchorValue
        val posOrNull = player.position?.takeIf { it.isFinite() } // NaN counts as no position
        if (a == null) return SyncStatus(SyncZone.Idle, 0.0, appliedSpeed, seekLatency)
        if (requireLoadedItem && a.itemId != loadedItemId) {
            if (posOrNull != null && !player.isPaused) player.setPaused(true) // don't play the previous file
            resetRate()
            return SyncStatus(SyncZone.NoFile, 0.0, 1.0, seekLatency)
        }
        val pos = posOrNull ?: return SyncStatus(SyncZone.Idle, 0.0, appliedSpeed, seekLatency)

        val now = theatreNowMs()
        val local = localNowMs()
        val offset = personalOffsetMs / 1000.0

        if (player.isBuffering) {
            resetRate()
            disrupt(local)
            return SyncStatus(SyncZone.Buffering, 0.0, 1.0, seekLatency)
        }

        // ---- Paused: hold exactly at the anchor position (exact seeks are invisible while paused).
        if (!a.isPlaying) {
            if (!player.isPaused) player.setPaused(true)
            resetRate()
            if (abs(pos - a.position) > s.pausedSeekTolerance && local - lastPausedSeek > 500) {
                player.seek(a.position)
                lastPausedSeek = local
            }
            return SyncStatus(SyncZone.Paused, pos - a.position, 1.0, seekLatency)
        }

        // ---- Scheduled start pending: wait paused at the start position, then start on time.
        if (now < a.at) {
            if (!player.isPaused) player.setPaused(true)
            resetRate()
            if (abs(pos - (a.position + offset)) > s.pausedSeekTolerance && local - lastPausedSeek > 500) {
                player.seek(max(0.0, a.position + offset))
                lastPausedSeek = local
            }
            val wait = a.at - now
            if (scheduledStartSeq != a.seq && wait <= s.tick.toDouble(DurationUnit.MILLISECONDS) * 1.5) {
                scheduledStartSeq = a.seq
                val seq = a.seq
                schedule(wait) {
                    synchronized(gate) {
                        if (anchorValue?.seq == seq) {
                            player.setPaused(false)
                            disrupt(localNowMs())
                        }
                    }
                }
            }
            return SyncStatus(SyncZone.Starting, 0.0, 1.0, seekLatency)
        }

        val expected = a.expectedAt(now) + offset

        // ---- This copy is over but the screen's timeline isn't (shorter file): wait for the next anchor (§14.12).
        //      Before the host branch too: a host at its end must not re-anchor the screen backwards.
        val length = player.mediaDuration
        if (length != null && expected >= length - END_MARGIN) {
            if (pos < length - END_MARGIN * 2 && !player.isPaused) {
                // Not at the end yet (e.g. just joined late): jump to the end and hold there.
                player.seek(max(0.0, length - END_MARGIN))
            }
            if (!player.isPaused) player.setPaused(true)
            resetRate()
            return SyncStatus(SyncZone.Waiting, pos - expected, 1.0, seekLatency)
        }

        // ---- Should be playing but isn't (late join, missed scheduled start): jump in if needed and start.
        if (player.isPaused) {
            if (abs(pos - expected) > s.enterCorrection) {
                player.seek(max(0.0, expected + seekLatency))
                calibrateAfterSeek = true // learn this player's real seek latency from the join seek too
            }
            player.setPaused(false)
            disrupt(local)
            checkJump = false
            return SyncStatus(SyncZone.Starting, pos - expected, appliedSpeed, seekLatency)
        }

        // ---- First playing step after a new anchor that arrived too late for its scheduled start (lag spike,
        //      slow network). Obey a real jump right away (one that rate correction can't close smoothly).
        if (checkJump) {
            checkJump = false
            if (abs(pos - expected) > s.hardSeek) return hardSeek(expected, pos - expected, local)
        }

        if (local - lastDisruption < s.settle.toDouble(DurationUnit.MILLISECONDS))
            return SyncStatus(SyncZone.Settling, pos - expected, appliedSpeed, seekLatency)

        // ---- Measure drift (median filter).
        drifts.addLast(pos - expected)
        while (drifts.size > s.driftWindow) drifts.removeFirst()
        if (drifts.size < min(3, s.driftWindow)) return SyncStatus(SyncZone.Settling, pos - expected, appliedSpeed, seekLatency)
        val drift = ClockSync.median(drifts)

        if (calibrateAfterSeek) {
            // drift < 0 after a hard seek means we landed behind: seeks take longer than we assumed.
            calibrateAfterSeek = false
            seekLatencies.addLast((seekLatency - drift).coerceIn(0.0, 2.0))
            while (seekLatencies.size > 5) seekLatencies.removeFirst()
            seekLatency = seekLatencies.average()
        }

        // ---- Everyone, host included, follows the one shared timeline: a hard seek when far off, otherwise a gentle
        //      speed change. Nobody's player rewrites the timeline, so a glitch on one device (a reload at 0:00, a stall)
        //      stays on that device.
        if (abs(drift) > s.hardSeek) {
            if (local - lastHardSeek > s.minHardSeekInterval.toDouble(DurationUnit.MILLISECONDS))
                return hardSeek(expected, drift, local)

            // Throttled (repeated local jumps): wait at normal speed. Bending speed can't close a gap this
            // big in any reasonable time, and would leave a lingering slowdown after the next seek.
            resetRate()
            return SyncStatus(SyncZone.Seeking, drift, 1.0, seekLatency)
        }

        // ---- Speed can't close it (YouTube): a drift that stays over the correction threshold gets one seek.
        if (s.stuckSeekMs > 0 && abs(drift) >= s.enterCorrection) {
            val since = offSince ?: local.also { offSince = it }
            if (local - since >= s.stuckSeekMs && local - lastHardSeek > s.minHardSeekInterval.toDouble(DurationUnit.MILLISECONDS))
                return hardSeek(expected, drift, local)
        } else {
            offSince = null
        }

        val rate = rateCtl.update(drift, dt)
        if (abs(rate - appliedSpeed) >= s.minRateStep || (rate == 1.0 && appliedSpeed != 1.0)) {
            player.setSpeed(rate)
            appliedSpeed = rate
        }
        return SyncStatus(if (rateCtl.correcting) SyncZone.Correcting else SyncZone.InSync, drift, appliedSpeed, seekLatency)
    }

    private fun hardSeek(expected: Double, drift: Double, local: Double): SyncStatus {
        lastHardSeek = local
        resetRate()
        player.seek(max(0.0, expected + seekLatency))
        calibrateAfterSeek = true
        disrupt(local)
        return SyncStatus(SyncZone.Seeking, drift, 1.0, seekLatency)
    }

    private fun disrupt(local: Double) {
        lastDisruption = local
        drifts.clear()
        offSince = null
    }

    private fun resetRate() {
        rateCtl.reset()
        if (appliedSpeed != 1.0) {
            player.setSpeed(1.0)
            appliedSpeed = 1.0
        }
    }

    private companion object {
        /** How close to the end of a file counts as "at the end". */
        const val END_MARGIN = 0.25

        val timer: ScheduledExecutorService by lazy {
            Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "kino-sync-schedule").apply { isDaemon = true } }
        }

        fun scheduleOnTimer(delayMs: Double, action: () -> Unit) {
            timer.schedule({ action() }, (max(0.0, delayMs) * 1000).toLong(), TimeUnit.MICROSECONDS)
        }
    }
}
