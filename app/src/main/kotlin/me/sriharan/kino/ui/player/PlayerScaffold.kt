package me.sriharan.kino.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import me.sriharan.kino.ui.adaptive.PlayerLayout
import me.sriharan.kino.ui.adaptive.PlayerMode
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The player's one adaptive layout (wiki Reference-Android-Design §2, §9.3). Five slots, always in the same place in
 * the composition, so the video's SurfaceView is never re-created when the window rotates, folds, or the pane or side
 * sheet opens; only where each slot is measured and placed changes with [mode]:
 *
 * - **Stacked**: top bar, the video (its shape, ≤ 45% of the height), controls, extras (notices), the pane (the rest).
 * - **Tabletop**: top bar and video above the hinge ([hingeTopPx]), controls, extras and pane below it.
 * - **Immersive**: the video full-bleed (narrowed by an open side sheet, [sidePanelOpen]); top bar and controls over it;
 *   the pane is the side sheet at the end. Extras aren't shown (notices are over the video).
 * - **Supporting**: a left column (top bar, the video filling it, controls, extras above [bottomInsetPx]) and the pane
 *   on the right ([paneShown]).
 */
@Composable
fun PlayerScaffold(
    mode: PlayerMode,
    modifier: Modifier = Modifier,
    videoAspect: Double? = null,
    sidePanelOpen: Boolean = false,
    paneShown: Boolean = true,
    hingeTopPx: Int? = null,
    bottomInsetPx: Int = 0,
    video: @Composable () -> Unit,
    topBar: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    extras: @Composable () -> Unit,
    pane: @Composable () -> Unit,
) {
    Layout(contents = listOf(video, topBar, controls, extras, pane), modifier = modifier) { slots, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        // The bars and extras are measured once, at the width the mode gives them, as tall as they want (no intrinsics:
        // the controls use BoxWithConstraints); the video and the pane then get exact rectangles.
        val wrapped = HashMap<Int, List<Placeable>>()
        val g = PlayerGeometry.of(this, mode, w, h, videoAspect, sidePanelOpen, paneShown, hingeTopPx, bottomInsetPx) { slot, width ->
            val ps = wrapped.getOrPut(slot) { slots[slot].map { it.measure(Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = h)) } }
            ps.maxOfOrNull { it.height } ?: 0
        }
        fun List<Measurable>.fixed(r: IntRect): List<Placeable> = map { it.measure(Constraints.fixed(max(r.width, 0), max(r.height, 0))) }
        val video0 = slots[0].fixed(g.video)
        val pane0 = slots[4].fixed(g.pane)
        layout(w, h) {
            video0.forEach { it.place(g.video.left, g.video.top) }
            wrapped[PlayerGeometry.TOP]?.forEach { it.place(g.topBar.left, g.topBar.top) }
            wrapped[PlayerGeometry.CONTROLS]?.forEach { it.place(g.controls.left, g.controls.top) }
            if (g.extras.height > 0) wrapped[PlayerGeometry.EXTRAS]?.forEach { it.place(g.extras.left, g.extras.top) }
            pane0.forEach { it.place(g.pane.left, g.pane.top) }
        }
    }
}

/**
 * Where each slot goes (pure, so PlayerLayoutTest can check it): rectangles in px; an empty rectangle hides a slot.
 * [heightOf] measures a slot at a width and says how tall it is.
 */
data class PlayerGeometry(val video: IntRect, val topBar: IntRect, val controls: IntRect, val extras: IntRect, val pane: IntRect) {
    companion object {
        const val TOP = 1
        const val CONTROLS = 2
        const val EXTRAS = 3
        private val NONE = IntRect(0, 0, 0, 0)

        fun of(
            density: Density,
            mode: PlayerMode,
            w: Int,
            h: Int,
            videoAspect: Double?,
            sidePanelOpen: Boolean,
            paneShown: Boolean,
            hingeTopPx: Int?,
            bottomInsetPx: Int,
            heightOf: (slot: Int, width: Int) -> Int,
        ): PlayerGeometry = with(density) {
            when (mode) {
                PlayerMode.Immersive -> {
                    val panel = if (sidePanelOpen) PlayerLayout.sidePanelWidth(w.toDp().value).dp.roundToPx() else 0
                    val vw = w - panel
                    val top = heightOf(TOP, vw)
                    val ctl = heightOf(CONTROLS, vw)
                    PlayerGeometry(
                        video = IntRect(0, 0, vw, h),
                        topBar = IntRect(0, 0, vw, top),
                        controls = IntRect(0, h - ctl, vw, h),
                        extras = NONE,
                        pane = if (panel > 0) IntRect(vw, 0, w, h) else NONE,
                    )
                }
                PlayerMode.Supporting -> {
                    val pw = if (paneShown) PlayerLayout.paneWidth(w.toDp().value).dp.roundToPx() else 0
                    val lw = w - pw
                    val top = heightOf(TOP, lw)
                    val ctl = heightOf(CONTROLS, lw)
                    val ext = heightOf(EXTRAS, lw)
                    val bottom = h - bottomInsetPx
                    val videoBottom = max(top, bottom - ctl - ext)
                    PlayerGeometry(
                        video = IntRect(0, top, lw, videoBottom),
                        topBar = IntRect(0, 0, lw, top),
                        controls = IntRect(0, videoBottom, lw, videoBottom + ctl),
                        extras = IntRect(0, videoBottom + ctl, lw, videoBottom + ctl + ext),
                        pane = if (pw > 0) IntRect(lw, 0, w, h) else NONE,
                    )
                }
                PlayerMode.Stacked, PlayerMode.Tabletop -> {
                    val top = heightOf(TOP, w)
                    val videoH = if (mode == PlayerMode.Tabletop && hingeTopPx != null) {
                        max(0, hingeTopPx - top)
                    } else {
                        PlayerLayout.stackedVideoHeight(w.toDp().value, h.toDp().value, videoAspect).dp.roundToPx()
                    }
                    val vBottom = top + videoH
                    // Below the hinge in tabletop, right under the video otherwise.
                    val ctlTop = if (mode == PlayerMode.Tabletop && hingeTopPx != null) max(vBottom, hingeTopPx) else vBottom
                    val ctl = heightOf(CONTROLS, w)
                    val ext = heightOf(EXTRAS, w)
                    val paneTop = (ctlTop + ctl + ext).coerceAtMost(h)
                    PlayerGeometry(
                        video = IntRect(0, top, w, vBottom),
                        topBar = IntRect(0, 0, w, top),
                        controls = IntRect(0, ctlTop, w, ctlTop + ctl),
                        extras = IntRect(0, ctlTop + ctl, w, ctlTop + ctl + ext),
                        pane = IntRect(0, paneTop, w, h),
                    )
                }
            }
        }
    }
}

/** Rounds a dp value in px for callers outside a density scope. */
fun Float.dpToPx(density: Density): Int = (this * density.density).roundToInt()
