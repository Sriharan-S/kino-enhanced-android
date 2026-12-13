package me.sriharan.kino.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The slim seek bar (owner request 2026-12-13, Android: the fullscreen controls took most of the screen). It draws a
 * 3 dp track with a 10 dp thumb that grows to 16 dp (and the track to 5 dp) while dragged, inside a box [visualHeight]
 * tall; the touch area is [touchHeight] tall (48 dp, Material's minimum) but only [visualHeight] counts for the layout:
 * the rest reaches above and below the bar without adding to the controls' height (Compose takes touches outside a
 * child's parent bounds). A tap jumps there, a drag follows the finger; the seek is sent when the finger lifts.
 * TalkBack reads it as a slider ("Position", the time) and can move it in 5% steps.
 */
@Composable
fun SeekBar(
    value: Double,
    max: Double,
    enabled: Boolean,
    onDrag: (Double) -> Unit,
    onDone: (Double) -> Unit,
    played: Color,
    rest: Color,
    modifier: Modifier = Modifier,
    visualHeight: Dp = SEEK_VISUAL_HEIGHT,
    touchHeight: Dp = 48.dp,
    describe: (Double) -> String = { clock(it) },
) {
    var dragging by remember { mutableStateOf(false) }
    val drag by rememberUpdatedState(onDrag)
    val done by rememberUpdatedState(onDone)
    val top = max.coerceAtLeast(1.0)
    val fraction = (value / top).coerceIn(0.0, 1.0).toFloat()
    val thumb by animateDpAsState(if (dragging) 16.dp else 10.dp, tween(100), label = "thumb")
    val track by animateDpAsState(if (dragging) 5.dp else 3.dp, tween(100), label = "track")
    val thumbColour = if (enabled) played else rest
    Box(
        modifier
            // Measured touchHeight tall, laid out visualHeight tall and centred: the extra is touch area only.
            .layout { measurable, constraints ->
                val touch = touchHeight.roundToPx()
                val visual = visualHeight.roundToPx()
                val p = measurable.measure(constraints.copy(minHeight = touch, maxHeight = touch))
                layout(p.width, visual) { p.place(0, (visual - touch) / 2) }
            }
            .semantics {
                contentDescription = "Position"
                stateDescription = describe(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat().coerceIn(0f, top.toFloat()), 0f..top.toFloat())
                if (!enabled) disabled()
                else setProgress { v ->
                    done(v.toDouble().coerceIn(0.0, top))
                    true
                }
            }
            .then(
                if (!enabled) Modifier else Modifier.pointerInput(top) {
                    // The thumb's half-width is kept in at each end, so 0 and the end can be reached exactly.
                    fun at(x: Float): Double {
                        val inset = 8.dp.toPx()
                        val w = (size.width - 2 * inset).coerceAtLeast(1f)
                        return ((x - inset) / w).coerceIn(0f, 1f) * top
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        dragging = true
                        var last = at(down.position.x)
                        drag(last)
                        down.consume()
                        horizontalDrag(down.id) { change ->
                            last = at(change.position.x)
                            drag(last)
                            change.consume()
                        }
                        dragging = false
                        done(last)
                    }
                },
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 8.dp.toPx()
            val w = size.width - 2 * inset
            val cy = size.height / 2
            val t = track.toPx()
            val x = inset + w * fraction
            drawRoundRect(rest, Offset(inset, cy - t / 2), Size(w, t), CornerRadius(t / 2))
            if (fraction > 0f) drawRoundRect(if (enabled) played else rest, Offset(inset, cy - t / 2), Size(w * fraction, t), CornerRadius(t / 2))
            if (enabled) drawCircle(thumbColour, thumb.toPx() / 2, Offset(x, cy))
        }
    }
}

/** The seek row's height on the screen (the bar and the times beside it). */
val SEEK_VISUAL_HEIGHT = 24.dp
