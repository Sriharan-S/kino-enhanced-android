package me.sriharan.kino.core.media

/**
 * What the sync engine reads from the YouTube IFrame player, from the page's reports (wiki Reference-Playlist-and-Media
 * §14.3): the position between the 200 ms reports, whether it counts as paused or buffering, and when the requested video
 * is ready. Thread-safe; the WebView feeds it on the main thread and the engine reads it on its own.
 *
 * @param now a monotonic clock in milliseconds.
 */
class YouTubeClock(private val now: () -> Double) {
    private val gate = Any()
    private var state = UNSTARTED
    private var reportedTime: Double? = null
    private var reportedAt = 0.0
    private var duration: Double? = null
    private var requested: String? = null
    private var readyId: String? = null

    /** Kino asked the player to play (so UNSTARTED means an ad or a click-to-play wall: buffering). */
    @Volatile
    var wantPlay: Boolean = false

    /** A new video was asked for: nothing is known about it until the player reports. */
    fun load(videoId: String) = synchronized(gate) {
        requested = videoId
        readyId = null
        state = UNSTARTED
        reportedTime = null
        duration = null
        wantPlay = false
    }

    /** The player was stopped or rebuilt: forget the video. */
    fun reset() = synchronized(gate) {
        requested = null
        readyId = null
        state = UNSTARTED
        reportedTime = null
        duration = null
        wantPlay = false
    }

    /** The page's `time` report: current time, duration and state. */
    fun report(t: Double, d: Double, s: Int) = synchronized(gate) {
        if (t.isFinite()) {
            reportedTime = t
            reportedAt = now()
        }
        duration = d.takeIf { it.isFinite() && it > 0 }
        onStateLocked(s)
    }

    /** The page's `state` report (onStateChange). */
    fun onState(s: Int) = synchronized(gate) { onStateLocked(s) }

    private fun onStateLocked(s: Int) {
        if (s != state && state == PLAYING) {
            // Freeze the extrapolated time where playing stopped, so a pause doesn't jump back to the last report.
            reportedTime = positionLocked()
            reportedAt = now()
        }
        state = s
        if (s == CUED || s == PLAYING || s == PAUSED) readyId = requested
    }

    /** Kino seeked: the local time is [t] at once (§14.3). */
    fun seeked(t: Double) = synchronized(gate) {
        reportedTime = t
        reportedAt = now()
    }

    /** The requested video once the player has cued, played or paused it. */
    val loadedId: String? get() = synchronized(gate) { readyId }

    val playerState: Int get() = synchronized(gate) { state }

    val mediaDuration: Double? get() = synchronized(gate) { duration }

    /** Last report, plus the time since while PLAYING, capped at the duration; null before any report. */
    val position: Double? get() = synchronized(gate) { positionLocked() }

    private fun positionLocked(): Double? {
        val t = reportedTime ?: return null
        if (state == UNSTARTED && duration == null) return null
        val p = if (state == PLAYING) t + (now() - reportedAt) / 1000.0 else t
        return duration?.let { minOf(p, it) } ?: p
    }

    val isPaused: Boolean
        get() = synchronized(gate) { state == PAUSED || state == CUED || state == ENDED || (state == UNSTARTED && !wantPlay) }

    val isBuffering: Boolean
        get() = synchronized(gate) { state == BUFFERING || (state == UNSTARTED && wantPlay) }

    companion object {
        // YT.PlayerState
        const val UNSTARTED = -1
        const val ENDED = 0
        const val PLAYING = 1
        const val PAUSED = 2
        const val BUFFERING = 3
        const val CUED = 5
    }
}
