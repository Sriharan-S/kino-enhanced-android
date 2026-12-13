package me.sriharan.kino.core.media

/**
 * Which subtitle options apply right now (Windows 0.6.0, owner request 2026-12-13): the rest are disabled, not just
 * ignored, with a short reason. No subtitles shown: the look and timing are off (only the source applies). A picture
 * track (PGS, VobSub): its font, colour, outline and box can't change, but its size and position can (libmpv's
 * `sub-scale` and `sub-pos` apply to picture subtitles). YouTube in YouTube's player: the whole sheet is off.
 */
data class SubtitleOptions(
    val source: Boolean,
    val timing: Boolean,
    val text: Boolean,
    val size: Boolean,
    val position: Boolean,
    val reason: String?,
) {
    companion object {
        const val NONE_REASON = "Turn on subtitles to change their timing and look."
        const val PICTURE_REASON =
            "This subtitle track is made of pictures (as on Blu-ray and DVD), so its font, colour, outline and box can't change. Its size and position can."
        const val YOUTUBE_REASON = "YouTube videos show YouTube's own captions (Audio, Show YouTube's controls)."

        val ALL = SubtitleOptions(true, true, true, true, true, null)

        fun of(youTube: Boolean, showing: Boolean, picture: Boolean): SubtitleOptions = when {
            youTube -> SubtitleOptions(false, false, false, false, false, YOUTUBE_REASON)
            !showing -> SubtitleOptions(true, false, false, false, false, NONE_REASON)
            picture -> SubtitleOptions(true, true, false, true, true, PICTURE_REASON)
            else -> ALL
        }
    }
}
