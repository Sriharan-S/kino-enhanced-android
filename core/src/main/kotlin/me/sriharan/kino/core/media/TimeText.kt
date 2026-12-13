package me.sriharan.kino.core.media

import kotlin.math.ceil
import kotlin.math.max

/**
 * The seek row's times (wiki Reference-Player-Layout §5): hh:mm:ss, whole seconds rounded down, unknown as "--:--:--".
 * The left time can show the time remaining instead (Windows 0.6.0, C-12.15): "−hh:mm:ss" with a real minus (U+2212),
 * the length minus the position rounded up (so it ends at −00:00:00); with no known length it stays the time elapsed.
 */
object TimeText {
    const val MINUS = "−"

    fun clock(seconds: Double?): String {
        if (seconds == null || !seconds.isFinite()) return "--:--:--"
        val t = seconds.toLong().coerceAtLeast(0)
        return "%02d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60)
    }

    /** The left time: elapsed, or remaining when [remaining] and the length is known. */
    fun left(position: Double?, duration: Double?, remaining: Boolean): String {
        if (!remaining || duration == null || !duration.isFinite() || duration <= 0) return clock(position)
        val left = max(0.0, duration - (position?.takeIf { it.isFinite() } ?: 0.0))
        return MINUS + clock(ceil(left - 1e-6).coerceAtLeast(0.0))
    }

    /** Its accessible name: "Time elapsed" or "Time remaining". */
    fun leftName(remaining: Boolean): String = if (remaining) "Time remaining" else "Time elapsed"

    /** What a tap on it does, for TalkBack. */
    fun leftAction(remaining: Boolean): String = if (remaining) "Show the time elapsed" else "Show the time remaining"
}
