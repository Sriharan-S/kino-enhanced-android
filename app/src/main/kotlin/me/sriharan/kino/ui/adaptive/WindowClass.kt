package me.sriharan.kino.ui.adaptive

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

/** Material's width classes (wiki Reference-Android-Design §1). */
enum class WidthClass { Compact, Medium, Expanded }

/**
 * The window as the layouts see it (§1): its size in dp, whether the device is a phone (smallest width under 600 dp,
 * which decides only how fullscreen is entered), and a foldable's tabletop posture with the hinge's top edge.
 */
@Immutable
data class WindowClass(
    val widthDp: Float,
    val heightDp: Float,
    val smallestWidthDp: Float = minOf(widthDp, heightDp),
    val tabletop: Boolean = false,
    /** Tabletop: the hinge's top, in dp from the window's top. */
    val hingeTopDp: Float? = null,
) {
    val width: WidthClass
        get() = when {
            widthDp < COMPACT_MAX -> WidthClass.Compact
            widthDp < MEDIUM_MAX -> WidthClass.Medium
            else -> WidthClass.Expanded
        }

    /** Every phone in landscape. */
    val compactHeight: Boolean get() = heightDp < COMPACT_HEIGHT_MAX

    /** A phone rotates to go fullscreen; anything larger goes immersive as it is held (§2.5). */
    val isPhone: Boolean get() = smallestWidthDp < COMPACT_MAX

    /**
     * Sheets open from the side rather than the bottom (§5): anything but a compact window held upright. A bottom
     * sheet on a landscape phone would cover the whole picture.
     */
    val sideSheets: Boolean get() = width != WidthClass.Compact || compactHeight

    /** The window's side margin (§7). */
    val marginDp: Float get() = if (width == WidthClass.Compact) 16f else 24f

    companion object {
        const val COMPACT_MAX = 600f
        const val MEDIUM_MAX = 840f
        const val COMPACT_HEIGHT_MAX = 480f
        const val LARGE_MIN = 1200f

        val Phone = WindowClass(411f, 891f)
    }
}

/** The current window's class, provided once at the root ([ProvideWindowClass]). Tests may provide their own. */
val LocalWindowClass = staticCompositionLocalOf<WindowClass?> { null }

/** Reads the window from Material's adaptive info (size class, posture, hinges) unless a test provided one. */
@Composable
fun windowClass(): WindowClass {
    LocalWindowClass.current?.let { return it }
    val info = currentWindowAdaptiveInfo()
    val density = LocalDensity.current
    val size = LocalWindowInfo.current.containerSize
    val (w, h) = with(density) { size.width.toDp().value to size.height.toDp().value }
    val config = LocalConfiguration.current
    // Before the first layout the window may read 0; the configuration's size stands in.
    val width = if (w > 0f) w else config.screenWidthDp.toFloat()
    val height = if (h > 0f) h else config.screenHeightDp.toFloat()
    val hinge = info.windowPosture.hingeList.firstOrNull { !it.isVertical }
    return WindowClass(
        widthDp = width,
        heightDp = height,
        smallestWidthDp = config.smallestScreenWidthDp.toFloat().takeIf { it > 0f } ?: minOf(width, height),
        tabletop = info.windowPosture.isTabletop,
        hingeTopDp = hinge?.let { with(density) { it.bounds.top.toDp().value } },
    )
}
