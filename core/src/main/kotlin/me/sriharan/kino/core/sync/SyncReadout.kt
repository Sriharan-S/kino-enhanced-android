package me.sriharan.kino.core.sync

import java.util.Locale
import kotlin.math.abs

/**
 * The sync details over the video (Windows' sync overlay, wiki Reference-Player-Layout §14.3): a title
 * `{Host|Viewer} · {zone in words}` and a line `drift +0.000 s · 1.0000× · rtt 42 ms`.
 */
object SyncReadout {
    /** The zone in words. A correcting drift under the catching threshold still reads "In sync". */
    fun zoneText(zone: SyncZone, drift: Double): String = when (zone) {
        SyncZone.InSync -> "In sync"
        SyncZone.Correcting -> if (abs(drift) < StatusReporter.CATCHING_DRIFT) "In sync" else "Catching up"
        SyncZone.Seeking -> "Jumping"
        SyncZone.Buffering -> "Buffering"
        SyncZone.Host -> "Leading"
        SyncZone.Paused -> "Paused"
        SyncZone.Starting -> "Starting"
        SyncZone.Settling -> "Settling"
        SyncZone.Waiting -> "Waiting for others"
        SyncZone.NoFile -> "No file"
        SyncZone.Idle -> "Idle"
    }

    fun title(isHost: Boolean, zone: SyncZone, drift: Double): String = "${if (isHost) "Host" else "Viewer"} · ${zoneText(zone, drift)}"

    fun line(drift: Double, rate: Double, rttMs: Double?): String {
        val d = String.format(Locale.ROOT, "%+.3f", if (drift.isFinite()) drift else 0.0).replace("-0.000", "+0.000")
        val r = String.format(Locale.ROOT, "%.4f", rate)
        val rtt = if (rttMs == null || !rttMs.isFinite()) "–" else String.format(Locale.ROOT, "%.0f ms", rttMs)
        return "drift $d s · $r× · rtt $rtt"
    }
}
