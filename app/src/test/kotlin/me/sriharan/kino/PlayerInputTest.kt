package me.sriharan.kino

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.screen.MediaActions
import me.sriharan.kino.ui.screen.MediaUiState
import me.sriharan.kino.ui.screen.ScreenActions
import me.sriharan.kino.ui.screen.ScreenUi
import me.sriharan.kino.ui.screen.ScreenUiState
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Taps on the video and keyboard shortcuts in a screen (wiki Reference-Player-Layout §12, §13). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@OptIn(ExperimentalTestApi::class)
class PlayerInputTest {
    @get:Rule
    val compose = createComposeRule()

    private var toggles = 0
    private var fullscreens = 0
    private val seeks = mutableListOf<Double>()
    private val absolute = mutableListOf<Double>()
    private val skips = mutableListOf<Boolean>()
    private val volumes = mutableListOf<Int>()
    private var mutes = 0

    private val item = Item("i1", "local", "The Show S01E01.mkv", 1425.0)
    private fun state(canToggle: Boolean = true, canSeek: Boolean = true) = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM", item = item, playlist = listOf(item),
        mapping = emptyMap(), viewers = emptyList(), selfId = null, chat = emptyList(), position = 100.0, duration = 1425.0,
        playing = true, zone = SyncZone.InSync, pingMs = 40.0, reconnecting = false, canToggle = canToggle, canSeek = canSeek,
        canAdd = false, canChat = false, error = null, media = MediaUiState(available = true, volume = 80.0),
    )

    private fun show(s: ScreenUiState = state()) {
        val actions = ScreenActions(
            leave = {}, togglePlay = { toggles++ }, seekTo = { absolute += it }, seekBy = { seeks += it }, openFiles = {},
            pickFor = {}, playItem = {}, sendChat = {}, dismissNotice = {}, toggleFullscreen = { fullscreens++ },
            skip = { skips += it },
            media = MediaActions(nudgeVolume = { volumes += it }, toggleMute = { mutes++ }),
        )
        compose.setContent { KinoTheme(dark = true) { ScreenUi(s, actions) {} } }
        compose.waitForIdle()
    }

    /** Owner 2026-12-12 (C-12.14), as Windows 0.5.0 and the web: a tap never plays or pauses. */
    @Test
    fun a_tap_on_the_video_does_not_play_or_pause() {
        show()
        compose.onNodeWithTag("video").performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(0, toggles)
        assertEquals(0, fullscreens)
    }

    @Test
    fun a_double_tap_toggles_fullscreen_and_doesnt_play() {
        show()
        compose.onNodeWithTag("video").performTouchInput { doubleClick(center) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(0, toggles)
        assertEquals(1, fullscreens)
    }

    @Test
    fun without_permission_a_tap_does_nothing() {
        show(state(canToggle = false))
        compose.onNodeWithTag("video").performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(0, toggles)
    }

    @Test
    fun the_keys_do_what_the_buttons_do() {
        show()
        compose.onRoot().performKeyInput {
            pressKey(Key.Spacebar)
            pressKey(Key.K)
            pressKey(Key.DirectionRight)
            pressKey(Key.J)
            pressKey(Key.MoveHome)
            pressKey(Key.DirectionUp)
            pressKey(Key.M)
            pressKey(Key.F)
            pressKey(Key.N)
            pressKey(Key.P)
        }
        compose.waitForIdle()
        assertEquals(2, toggles)
        assertEquals(listOf(5.0, -10.0), seeks)
        assertEquals(listOf(0.0), absolute)
        assertEquals(listOf(1), volumes) // ↑: one 5% step (stops at 100% until the boost is allowed)
        assertEquals(1, mutes)
        assertEquals(1, fullscreens)
        assertEquals(listOf(true, false), skips)
    }

    @Test
    fun seeks_need_playback_seek() {
        show(state(canSeek = false))
        compose.onRoot().performKeyInput {
            pressKey(Key.DirectionLeft)
            pressKey(Key.MoveHome)
        }
        compose.waitForIdle()
        assertEquals(emptyList<Double>(), seeks)
        assertEquals(emptyList<Double>(), absolute)
    }

    /** C-12.8, YouTube's thirds: a double tap on the left third seeks 10 s back, on the right third 10 s forward. */
    @Test
    fun a_double_tap_on_a_side_third_seeks_ten_seconds() {
        show()
        compose.onNodeWithTag("video").performTouchInput { doubleClick(Offset(width * 0.1f, centerY)) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("video").performTouchInput { doubleClick(Offset(width * 0.9f, centerY)) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(listOf(-10.0, 10.0), seeks)
        assertEquals(0, fullscreens)
        assertEquals(0, toggles)
    }

    @Test
    fun without_playback_seek_a_side_double_tap_is_fullscreen() {
        show(state(canSeek = false))
        compose.onNodeWithTag("video").performTouchInput { doubleClick(Offset(width * 0.1f, centerY)) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(emptyList<Double>(), seeks)
        assertEquals(1, fullscreens)
    }
}
