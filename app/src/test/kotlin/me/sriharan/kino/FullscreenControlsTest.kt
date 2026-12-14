package me.sriharan.kino

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.github.takahirom.roborazzi.captureRoboImage
import me.sriharan.kino.core.media.ChapterRow
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.screen.Busy
import me.sriharan.kino.ui.screen.MediaActions
import me.sriharan.kino.ui.screen.MediaUiState
import me.sriharan.kino.ui.screen.ScreenActions
import me.sriharan.kino.ui.screen.ScreenUi
import me.sriharan.kino.ui.screen.ScreenUiState
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The compact fullscreen controls (owner request 2026-12-13: they took most of a landscape phone's screen): one slim
 * seek row and one row of buttons, at most 22% of the screen's height on a small and a large phone, with 48 dp touch
 * targets that don't add height. Screenshots in app/build/screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class FullscreenControlsTest {
    @get:Rule
    val compose = createComposeRule()

    private val item = Item("i1", "local", "Spider-Man 2 (2004).mkv", 7620.0)
    private val chapters = listOf(
        ChapterRow(0, 0.0, "00:00:00", "Opening titles"),
        ChapterRow(1, 754.0, "00:12:34", "The train"),
        ChapterRow(2, 3600.0, "01:00:00", "Doc Ock"),
    )
    private val state = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM", item = item, playlist = listOf(item),
        mapping = emptyMap(), viewers = listOf(ViewerInfo("v1", "Asha", "windows", isHost = true, rtt = 42.0)), selfId = "v1",
        chat = emptyList(), position = 1754.0, duration = 7620.0, playing = false, zone = SyncZone.InSync, pingMs = 42.0,
        reconnecting = false, canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null, fullscreen = true,
        media = MediaUiState(available = true, loaded = true, chapters = chapters, chapterNow = 1, canSeek = true),
    )

    private val seeks = mutableListOf<Double>()
    private var remainingTaps = 0

    private fun show(s: ScreenUiState = state) {
        val actions = ScreenActions(
            leave = {}, togglePlay = {}, seekTo = { seeks += it }, seekBy = {}, openFiles = {}, pickFor = {}, playItem = {},
            sendChat = {}, dismissNotice = {}, media = MediaActions(toggleRemaining = { remainingTaps++ }),
        )
        compose.setContent { KinoTheme(dark = true) { ScreenUi(s, actions, 1) {} } }
        compose.waitForIdle()
    }

    /** The bottom bar's share of the screen's height, printed for the release notes. */
    private fun share(name: String): Float {
        show()
        val bar = compose.onNodeWithTag("fullscreen-controls").getBoundsInRoot()
        val root = compose.onRoot().getBoundsInRoot()
        val height = (bar.bottom - bar.top).value
        val part = height / (root.bottom - root.top).value
        println("fullscreen controls $name: ${"%.1f".format(height)} dp of ${(root.bottom - root.top).value} dp = ${"%.1f".format(part * 100)}%")
        compose.onRoot().captureRoboImage("build/screenshots/fullscreen-controls-$name-dark.png")
        return part
    }

    /** A small phone in landscape (360 dp tall, e.g. 720 × 1280 at 320 dpi). */
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun aSmallPhoneKeepsMostOfThePicture() = assertTrue(share("small") <= 0.22f)

    /** A large phone in landscape (412 dp tall, e.g. 1080 × 2400). */
    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun aLargePhoneKeepsMostOfThePicture() = assertTrue(share("large") <= 0.22f)

    /** The seek bar is 24 dp tall on screen but takes touches 12 dp above and below it; the seek goes when the finger lifts. */
    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun theSlimSeekBarKeepsAFullTouchTarget() {
        show()
        val bar = compose.onNodeWithContentDescription("Position").getBoundsInRoot()
        assertEquals(48f, (bar.bottom - bar.top).value, 0.6f) // its touch area
        compose.onRoot().performTouchInput {
            // 10 dp above the bar's middle, at its centre: still the seek bar.
            val y = ((bar.top + bar.bottom) / 2).toPx() - 10.dp.toPx()
            val x = ((bar.left + bar.right) / 2).toPx()
            click(Offset(x, y))
        }
        compose.waitForIdle()
        assertEquals(1, seeks.size)
        assertEquals(3810.0, seeks[0], 7620.0 * 0.02)
    }

    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun aDragSeeksOnceWhenTheFingerLifts() {
        show()
        compose.onNodeWithContentDescription("Position").performTouchInput { swipe(Offset(width * 0.1f, centerY), Offset(width * 0.75f, centerY)) }
        compose.waitForIdle()
        assertEquals(1, seeks.size)
    }

    /** A tap on the left time switches it between elapsed and remaining (C-12.15). */
    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun theTimeSwitchesToRemaining() {
        show()
        compose.onNodeWithContentDescription("Time elapsed").performClick()
        assertEquals(1, remainingTaps)
    }

    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun theTimeRemainingCountsDown() {
        show(state.copy(media = state.media.copy(showRemaining = true)))
        compose.onNodeWithText("−01:37:46").assertExists()
        compose.onNodeWithContentDescription("Time remaining").assertExists()
    }

    /** The Chapters button names the chapter playing (C-12.16). */
    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun theChaptersButtonNamesTheChapter() {
        show()
        compose.onNodeWithContentDescription("Chapters, now: The train").assertExists()
    }

    /** The spinner and, after 2 s, "Buffering…" (Windows 0.6.1). */
    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun bufferingShowsASpinnerThenWords() {
        compose.mainClock.autoAdvance = false
        show(state.copy(busy = Busy.Buffering, playing = true))
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithContentDescription("Buffering…").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(2200)
        compose.onNodeWithText("Buffering…").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/fullscreen-buffering-dark.png")
    }

    /** A volume change shows over the video (C-16.9). */
    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun theVolumeIndicatorShows() {
        show(state.copy(media = state.media.copy(volumeIndicator = "Volume 150% (boost)", volume = 150.0)))
        compose.onNodeWithText("Volume 150% (boost)").assertExists()
    }

    private val Int.dp get() = androidx.compose.ui.unit.Dp(this.toFloat())
}
