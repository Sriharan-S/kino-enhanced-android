package me.sriharan.kino

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.serialization.json.JsonPrimitive
import me.sriharan.kino.core.media.YouTubeQuality
import me.sriharan.kino.core.people.People
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ScreenInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.screen.MediaActions
import me.sriharan.kino.ui.screen.MediaSheet
import me.sriharan.kino.ui.screen.MediaSheetContent
import me.sriharan.kino.ui.screen.MediaUiState
import me.sriharan.kino.ui.screen.PeopleActions
import me.sriharan.kino.ui.screen.ScreenUiState
import me.sriharan.kino.ui.screen.SettingsContent
import me.sriharan.kino.ui.screen.YouTubeQualityUi
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native YouTube's quality (docs §15.6): the viewer's choice in Picture and the screen's setting. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi")
class YouTubeQualityTest {
    @get:Rule
    val compose = createComposeRule()

    private val native = MediaUiState(
        available = true, loaded = true, youTubeNative = true,
        youTubeQuality = YouTubeQualityUi(1080, YouTubeQuality.Choice.Screen, listOf(2160, 1440, 1080, 720, 360), "Quality: 1080p (screen default)"),
    )

    @Test
    fun the_picture_sheet_offers_the_videos_heights() {
        val chosen = mutableListOf<YouTubeQuality.Choice>()
        compose.setContent {
            KinoTheme(dark = true) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    MediaSheetContent(MediaSheet.Picture, native, MediaActions(setYouTubeQuality = { chosen += it }))
                }
            }
        }
        compose.onNodeWithText("Quality: 1080p (screen default)").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/sheet-picture-youtube-dark.png")
        compose.onNodeWithContentDescription("Quality: Screen default (1080p)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2160p (4K)").assertExists()
        compose.onNodeWithText("Auto (this device decides)").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/sheet-picture-youtube-menu-dark.png")
        compose.onNodeWithText("720p").performClick()
        assertEquals(listOf<YouTubeQuality.Choice>(YouTubeQuality.Choice.Height(720)), chosen)
    }

    @Test
    fun youtubes_own_controls_switch_only_in_the_fallback() {
        compose.setContent { KinoTheme(dark = true) { MediaSheetContent(MediaSheet.Audio, native, MediaActions()) } }
        compose.onAllNodesWithText("YouTube's own controls (quality, captions)").assertCountEquals(0)
    }

    private val all = Permissions.catalogue.map { it.key }
    private val host = ViewerInfo("v1", "Asha", "windows", isHost = true, rtt = 42.0, permissions = all)

    private fun state(screen: ScreenInfo) = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = screen.code,
        item = null, playlist = emptyList(), mapping = emptyMap(),
        viewers = listOf(host), selfId = "v1", chat = emptyList(),
        position = null, duration = null, playing = false, zone = SyncZone.InSync, pingMs = 42.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null, screen = screen,
    )

    @Test
    fun the_screen_setting_only_where_the_theatre_has_it_and_sent_when_changed() {
        val older = ScreenInfo("7K3QXM", "Movie night", "public", 10)
        var sent: People.SettingsChange? = null
        var screen by androidx.compose.runtime.mutableStateOf(older)
        compose.setContent { KinoTheme(dark = true) { SettingsContent(state(screen), PeopleActions(saveSettings = { sent = it }), {}) } }
        compose.onAllNodesWithText("YouTube quality").assertCountEquals(0)
        screen = older.copy(youtubeQuality = JsonPrimitive(1080))
        compose.waitForIdle()
        compose.onNodeWithText("YouTube quality").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-youtube-quality-dark.png")
        compose.onNodeWithText("1080p").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("4320p (8K)").assertExists()
        compose.onNodeWithText("Auto").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertEquals(People.SettingsChange(youtubeQuality = "auto"), sent)
    }
}
