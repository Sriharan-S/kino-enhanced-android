package me.sriharan.kino.core.media

import kotlin.math.abs

/**
 * **Make it a screen** (docs §13.9): a screen created while something plays alone starts with it, at the current
 * position, in the current play/pause state, and the player carries on without reloading. Where Android can't play a
 * YouTube link alone, a YouTube link received outside a screen waits here instead and the next screen starts with it.
 * The decisions are pure, so they are tested; ScreenController does them.
 */
object MakeScreen {
    /** What plays alone: a file (its name and the address it was opened from) or a link. */
    data class Alone(val title: String, val address: String, val isFile: Boolean, val duration: Double?)

    sealed interface Start {
        /**
         * What plays alone becomes the first item: as host, `load` (a file by its name and length, a link by its address,
         * name and length), then `seek` to where the player is then and `play` if [playing]; the player is adopted, never
         * reloaded.
         */
        data class Carry(val alone: Alone, val position: Double, val playing: Boolean) : Start

        /** A YouTube link received outside a screen: Open now for that video (its title is looked up as Add a link does). */
        data class YouTubeVideo(val watchUrl: String, val videoId: String) : Start
    }

    /**
     * What a new screen starts with. A waiting YouTube link (the latest thing opened with Kino) wins; else what plays
     * alone, at [position] (0 when unknown, never past [Alone.duration]), playing as the player is when it is in front
     * ([inFront]), or as it was before the lobby was shown over it ([wasPlaying]: Back to video would play it on);
     * else nothing (an empty screen, as before).
     */
    fun plan(pendingYouTube: String?, alone: Alone?, position: Double?, paused: Boolean, inFront: Boolean, wasPlaying: Boolean): Start? {
        pendingYouTube?.let { YouTube.videoId(it) }?.let { return Start.YouTubeVideo(YouTube.watchUrl(it), it) }
        alone ?: return null
        var at = position?.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        alone.duration?.takeIf { it.isFinite() && it > 0 }?.let { at = at.coerceAtMost(it) }
        return Start.Carry(alone, at, if (inFront) !paused else wasPlaying)
    }

    /**
     * The theatre's anchor is the one the hand-over asked for: the new item, at [position] (within [TOLERANCE_S]), playing
     * or paused as asked, and, when playing, its scheduled start reached ([anchorAt] ≤ [theatreNowMs]). Until then the
     * engine is held off the player (`PlaybackSwitch.held`) and the item doesn't count as loaded, so the engine never
     * pauses it or takes it back to 0; afterwards it corrects the small drift (the start's lead) by speed.
     */
    fun settled(
        anchorItemId: String?, anchorPlaying: Boolean, anchorPosition: Double, anchorAt: Double,
        itemId: String, position: Double, playing: Boolean, theatreNowMs: Double,
    ): Boolean =
        anchorItemId == itemId && anchorPlaying == playing && abs(anchorPosition - position) <= TOLERANCE_S &&
            (!playing || theatreNowMs >= anchorAt)

    /** How far the anchor's position may be from the one sent (the theatre rounds nothing; this allows for floats). */
    const val TOLERANCE_S = 0.25

    /** The new item must become current within this; otherwise the screen is left and it plays on alone. */
    const val ITEM_TIMEOUT_MS = 10_000L

    /** The anchor must settle within this; otherwise the engine takes over as it is. */
    const val ANCHOR_TIMEOUT_MS = 5_000L

    /**
     * The lobby's message when the screen was made but couldn't start with it (the theatre refused the item, or it never
     * became current): the screen is left and it plays on alone.
     */
    fun couldNotStart(title: String, reason: String?): String =
        "The screen couldn't start with $title${reason?.let { " ($it)" } ?: ""}, so it plays on here, alone."

    /** What the lobby and the player say a new screen starts with (Make it a screen's hint). */
    fun startsWith(title: String) = "A screen you create now starts with $title."
}
