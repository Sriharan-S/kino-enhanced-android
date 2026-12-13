package me.sriharan.kino.core.media

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * YouTube's picture height (docs §15.6, wiki Reference-Subtitles-View-and-Storage §3.5): the screen's setting
 * `youtubeQuality` (feature `youtube.quality`; 144 … 4320 or "auto", default 1080) and each viewer's own choice, kept on
 * the device (`screen`, `auto` or a height).
 */
object YouTubeQuality {
    /** The heights a screen may set, lowest first. */
    val STEPS = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)
    const val DEFAULT = 1080

    /** The device preference's values. */
    const val PREF_SCREEN = "screen"
    const val PREF_AUTO = "auto"

    /** The screen's setting, or null for "auto". Absent (an older theatre) or unreadable: 1080. */
    fun screenCap(value: JsonElement?): Int? {
        val p = value as? JsonPrimitive ?: return DEFAULT
        if (p.isString) return if (p.contentOrNull == "auto") null else p.contentOrNull?.toIntOrNull()?.takeIf { it in STEPS } ?: DEFAULT
        return p.intOrNull?.takeIf { it in STEPS } ?: DEFAULT
    }

    /** The settings page's value as text ("auto" or "1080"); null when the theatre doesn't have the setting. */
    fun settingsValue(value: JsonElement?): String? = value?.let { screenCap(it)?.toString() ?: "auto" }

    /** What `settings.update` carries for a settings value: the number, or the string "auto". */
    fun wireValue(v: String): Any = v.toIntOrNull() ?: "auto"

    /** The settings page's choices, as (value, label): Auto, then 144p … 4320p (8K). */
    val SETTINGS_CHOICES: List<Pair<String, String>> = listOf("auto" to "Auto") + STEPS.map { it.toString() to label(it) }

    /** `1080p`, `2160p (4K)`, `4320p (8K)`. */
    fun label(height: Int): String = when (height) {
        2160 -> "2160p (4K)"
        4320 -> "4320p (8K)"
        else -> "${height}p"
    }

    /** A display's height rounded up to the next step (the largest step if it is taller). */
    fun roundUp(displayHeight: Int): Int = STEPS.firstOrNull { it >= displayHeight } ?: STEPS.last()

    /** The viewer's choice, as kept on the device. */
    sealed interface Choice {
        data object Screen : Choice
        data object Auto : Choice
        data class Height(val height: Int) : Choice

        val pref: String
            get() = when (this) {
                Screen -> PREF_SCREEN
                Auto -> PREF_AUTO
                is Height -> height.toString()
            }

        companion object {
            fun of(pref: String?): Choice = when {
                pref == PREF_AUTO -> Auto
                pref?.toIntOrNull()?.let { it > 0 } == true -> Height(pref.toInt())
                else -> Screen
            }
        }
    }

    /** The height to play at most: the viewer's own choice, else the screen's; "auto" is the display's height. */
    fun cap(screen: Int?, choice: Choice, displayHeight: Int): Int = when (choice) {
        is Choice.Height -> choice.height
        Choice.Auto -> roundUp(displayHeight)
        Choice.Screen -> screen ?: roundUp(displayHeight)
    }

    /** The Picture sheet's drop-down: Screen default ({n}p or Auto), Auto (this device decides), each height highest first. */
    fun pickerChoices(screen: Int?, heights: List<Int>): List<Pair<Choice, String>> =
        listOf(
            Choice.Screen to "Screen default (${screen?.let { "${it}p" } ?: "Auto"})",
            Choice.Auto to "Auto (this device decides)",
        ) + heights.distinct().sortedDescending().map { Choice.Height(it) to label(it) }

    /**
     * The status line and the bar's tooltip: "Quality: 1080p (screen default)", "Quality: 720p (your choice)",
     * "Quality: 720p (the highest this video has)", "Quality: Auto (1440p)". [playing] is the height playing (null
     * before it is known: the cap is named).
     */
    fun status(screen: Int?, choice: Choice, cap: Int, playing: Int?, highest: Int?): String {
        val h = playing ?: cap
        if (highest != null && highest < cap && h >= highest) return "Quality: ${label(h)} (the highest this video has)"
        val auto = choice == Choice.Auto || (choice == Choice.Screen && screen == null)
        return when {
            auto -> "Quality: Auto (${label(h)})"
            choice is Choice.Height -> "Quality: ${label(h)} (your choice)"
            else -> "Quality: ${label(h)} (screen default)"
        }
    }
}
