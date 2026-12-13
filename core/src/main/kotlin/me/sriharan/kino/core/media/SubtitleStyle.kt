package me.sriharan.kino.core.media

import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * How subtitles look on this device (Windows' SubtitleStyle, wiki Reference-Subtitles-View-and-Storage §1.6): global,
 * local only, applied to libmpv's `sub-*` properties. Android has no font choice: libmpv draws with its own font.
 */
@Serializable
data class SubtitleStyle(
    /** libmpv's `sub-font-size` (scaled to a 720-line video), 20–90. */
    val size: Double = 46.0,
    /** "#RRGGBB". */
    val colour: String = "#FFFFFF",
    val outlineColour: String = "#000000",
    /** Outline width, 0–8. */
    val outline: Double = 3.0,
    /** A box behind the text instead of an outline. */
    val background: Boolean = false,
    /** The box's opacity, 0–1. */
    val backgroundOpacity: Double = 0.6,
    /** 100 = the bottom of the picture, 0 = the top. */
    val position: Double = 100.0,
) {
    fun clamped(): SubtitleStyle = copy(
        size = size.finiteOr(46.0).coerceIn(MIN_SIZE, MAX_SIZE),
        colour = if (HEX.matches(colour)) colour.uppercase(Locale.ROOT) else "#FFFFFF",
        outlineColour = if (HEX.matches(outlineColour)) outlineColour.uppercase(Locale.ROOT) else "#000000",
        outline = outline.finiteOr(3.0).coerceIn(0.0, MAX_OUTLINE),
        backgroundOpacity = backgroundOpacity.finiteOr(0.6).coerceIn(0.0, 1.0),
        position = position.finiteOr(100.0).coerceIn(0.0, 100.0),
    )

    /**
     * The libmpv properties for this style plus the timing offset (ms, positive = later), as Windows sets them. For a
     * [picture] track (PGS, VobSub) the size goes to `sub-scale` (relative to the default size), which libmpv applies to
     * picture subtitles too; text tracks keep `sub-scale` at 1 (Windows 0.6.0).
     */
    fun mpvProperties(offsetMs: Double, picture: Boolean = false): List<Pair<String, String>> {
        val s = clamped()
        val alpha = String.format(Locale.ROOT, "%02X", (s.backgroundOpacity * 255).roundToInt())
        return listOf(
            "sub-delay" to num(offsetMs / 1000.0),
            "sub-font-size" to num(s.size),
            "sub-color" to s.colour,
            "sub-border-color" to if (s.background) "#${alpha}000000" else s.outlineColour,
            "sub-border-size" to num(if (s.background) max(2.0, s.outline) else s.outline),
            "sub-back-color" to if (s.background) "#${alpha}000000" else "#00000000",
            "sub-border-style" to if (s.background) "background-box" else "outline-and-shadow",
            "sub-pos" to num(s.position),
            "sub-scale" to if (picture) num(s.size / DEFAULT_SIZE) else "1",
        )
    }

    companion object {
        const val DEFAULT_SIZE = 46.0
        const val MIN_SIZE = 20.0
        const val MAX_SIZE = 90.0
        const val MAX_OUTLINE = 8.0

        /** Windows' colours, with their labels. */
        val COLOURS: List<Pair<String, String>> = listOf(
            "White" to "#FFFFFF", "Yellow" to "#FFE34D", "Cyan" to "#7FE8FF", "Green" to "#8CF08C", "Pink" to "#FF9EDB",
        )

        /** libmpv codec names of picture subtitles, which no style changes but size and position (Windows' list). */
        fun isPictureCodec(codec: String?): Boolean =
            codec in setOf("hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle", "xsub", "dvb_teletext")

        private val HEX = Regex("^#[0-9A-Fa-f]{6}$")

        /** Invariant culture, at most 3 decimals ("0.###"). */
        fun num(v: Double): String {
            val s = String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')
            return if (s == "-0") "0" else s
        }
    }
}

internal fun Double.finiteOr(fallback: Double) = if (isFinite()) this else fallback
