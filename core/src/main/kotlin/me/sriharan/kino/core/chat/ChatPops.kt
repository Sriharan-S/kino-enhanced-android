package me.sriharan.kino.core.chat

/**
 * Chat pop-ups over the video (owner request 2026-12-12, the same on every client; wiki Reference-Chat-and-Notices
 * §7.3–7.6; Windows' `ChatPops`): bottom right, newest at the bottom, right-aligned, 16 dp from the right and the bottom
 * (plus the fullscreen bottom bar while it shows). In fullscreen each new bubble gets a 2 dp outline in the sender's
 * colour and an outer ring, 3 dp wide, in that colour at 45 % opacity, that pulses and then fades, leaving the outline.
 * Notices in fullscreen sit in the same corner, above the pop-ups.
 */
object ChatPops {
    /** Distance from the video's right and bottom edges (dp). */
    const val MARGIN = 16

    /** Gap between the pop-ups and the notices above them (dp). */
    const val GAP = 8

    /** The outline's width in fullscreen (dp). */
    const val OUTLINE_WIDTH = 2

    /** The ring's width, just outside the outline (dp). */
    const val RING_WIDTH = 3

    /** The ring's opacity in the sender's colour. */
    const val RING_ALPHA = 0.45f

    /** How long the ring pulses (or, with animations off, simply shows). */
    const val PULSE_MS = 1600L

    /** How long the ring takes to fade out after the pulse. */
    const val FADE_MS = 400L

    /** One point of the ring's opacity over time. [step]: jump there (no animation) rather than ease. */
    data class Frame(val atMs: Long, val opacity: Float, val step: Boolean = false)

    /**
     * The ring's opacity over its life. With animations: 0 → 1 → 0.35, twice, over 1.6 s, then a fade to 0 over 0.4 s.
     * Without (Android's "Remove animations", animator duration scale 0): no pulse, shown at full opacity for 1.6 s,
     * then hidden at once.
     */
    fun ringFrames(animations: Boolean): List<Frame> {
        if (!animations) return listOf(Frame(0, 1f, step = true), Frame(PULSE_MS, 0f, step = true))
        val q = PULSE_MS / 4 // 0.4 s per rise or fall
        return listOf(
            Frame(0, 0f),
            Frame(q, 1f),
            Frame(2 * q, 0.35f),
            Frame(3 * q, 1f),
            Frame(PULSE_MS, 0.35f),
            Frame(PULSE_MS + FADE_MS, 0f),
        )
    }

    /** How long the ring lasts, after which it is gone for good. */
    fun ringLifeMs(animations: Boolean): Long = ringFrames(animations).last().atMs

    /** The ring's opacity [ms] after the bubble first showed: linear between frames, held at a step frame. */
    fun ringOpacity(ms: Long, animations: Boolean): Float {
        val frames = ringFrames(animations)
        if (ms <= 0) return frames.first().opacity
        for (i in 1 until frames.size) {
            val a = frames[i - 1]
            val b = frames[i]
            if (ms < b.atMs) {
                if (b.step) return a.opacity
                val t = (ms - a.atMs).toFloat() / (b.atMs - a.atMs)
                return a.opacity + (b.opacity - a.opacity) * t
            }
        }
        return frames.last().opacity
    }

    /** The ring's colour: the sender's ARGB [colour] at [RING_ALPHA]. */
    fun ringColour(colour: Long): Long = (colour and 0xFFFFFF) or (Math.round(RING_ALPHA * 255).toLong() shl 24)

    /** The narrowest the notices may be when they go beside the pop-ups (dp). */
    const val MIN_NOTICES_WIDTH = 200f

    /** Where the notices sit in the bottom-right corner (dp from the right and from the bottom, past the fullscreen bar). */
    data class NoticesPlace(val end: Float, val bottom: Float)

    /**
     * Where the notices go while pop-ups show ([popsWidth] × [popsHeight] dp; 0 when none) in a video area [areaWidth] dp
     * wide with [freeHeight] dp between the top bar and the bottom bar: above the pop-ups, [GAP] apart, in the
     * same corner; when that would reach past [freeHeight] (a GIF in the low landscape video), left of them instead (the
     * Windows rule), if at least [MIN_NOTICES_WIDTH] is left there; otherwise above anyway. So the two never overlap.
     */
    fun noticesPlace(areaWidth: Float, freeHeight: Float, popsWidth: Float, popsHeight: Float, noticesHeight: Float): NoticesPlace {
        val corner = NoticesPlace(MARGIN.toFloat(), MARGIN.toFloat())
        if (popsHeight <= 0f || popsWidth <= 0f) return corner
        val above = NoticesPlace(MARGIN.toFloat(), MARGIN + popsHeight + GAP)
        if (above.bottom + noticesHeight <= freeHeight) return above
        val besideEnd = MARGIN + popsWidth + GAP
        return if (areaWidth - besideEnd - MARGIN >= MIN_NOTICES_WIDTH) NoticesPlace(besideEnd, MARGIN.toFloat()) else above
    }
}
