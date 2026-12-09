package me.sriharan.kino.core.media

/**
 * What a double tap on the video does (C-12.8, YouTube's thirds; wiki Reference-Player-Layout §12): on the left third it
 * seeks 10 s back and on the right third 10 s forward, for everyone (with `playback.seek` and an item); in the middle
 * third, or without `playback.seek`, it toggles fullscreen as before. A single tap is unchanged (play or pause).
 */
object VideoTaps {
    enum class DoubleTap { SEEK_BACK, SEEK_FORWARD, FULLSCREEN }

    /** How far a side double tap seeks, as the ±10 s buttons. */
    const val SEEK_S = 10.0

    /** [x] is where the second tap landed, in the video area of [width] (any unit, the same for both). */
    fun doubleTap(x: Float, width: Float, canSeek: Boolean, hasItem: Boolean): DoubleTap {
        if (!canSeek || !hasItem || width <= 0f) return DoubleTap.FULLSCREEN
        return when {
            x < width / 3f -> DoubleTap.SEEK_BACK
            x >= width * 2f / 3f -> DoubleTap.SEEK_FORWARD
            else -> DoubleTap.FULLSCREEN
        }
    }

    /** The seek a double tap asks for (negative is back), or null for fullscreen. */
    fun seekOf(tap: DoubleTap): Double? = when (tap) {
        DoubleTap.SEEK_BACK -> -SEEK_S
        DoubleTap.SEEK_FORWARD -> SEEK_S
        DoubleTap.FULLSCREEN -> null
    }
}
