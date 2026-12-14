package me.sriharan.kino.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Kino's Android tokens (wiki Reference-Android-Design §7): a 4 dp spacing grid, Material's shape scale, the motion
 * timings and the colours used over video. Screens use these names, not raw numbers.
 */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    /** The window's side margin: 16 dp on a phone, 24 dp from medium width. */
    val marginCompact = 16.dp
    val marginWide = 24.dp
}

object Sizes {
    /** The smallest touch target (Material, C-23.3.3). */
    val touch = 48.dp
    val rowOneLine = 56.dp
    val rowTwoLines = 72.dp
    val topBar = 64.dp

    /** The supporting pane beside the player (§2.4) and the lobby's start pane (§3.2). */
    val paneWidth = 360.dp
    val paneWidthLarge = 400.dp
    val startPaneMedium = 320.dp

    /** Side sheets (§5): Panel and Page. */
    val sideSheet = 360.dp
    val sideSheetPage = 440.dp

    /** A Form's dialog on wide windows (§5). */
    val formDialog = 560.dp

    /** The lobby's list never gets wider than this. */
    val listMax = 720.dp
}

/** Material 3's shape scale (4 / 8 / 12 / 16 / 28). */
val KinoShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

object Motion {
    /** Material's standard easing curves. */
    val standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val decelerate = CubicBezierEasing(0f, 0f, 0f, 1f)
    val accelerate = CubicBezierEasing(0.3f, 0f, 1f, 1f)
    const val PANEL_IN_MS = 200
    const val PANEL_OUT_MS = 150
    const val BARS_IN_MS = 100
    const val BARS_OUT_MS = 200
    const val FADE_MS = 150
}

/** Over the video the colours don't follow the theme: flat black scrims (no gradients) and white content. */
object OnVideo {
    /** The fullscreen bars' scrim: black at 60%, as on Windows and the web. */
    val scrim = Color(0x99000000)

    /** What the video says (pick your copy, can't play): a darker veil. */
    val veil = Color(0xB8050610)
    val pill = Color(0x8C000000)
    val content = Color.White
    val contentSoft = Color(0xFFE6E1E9)
}
