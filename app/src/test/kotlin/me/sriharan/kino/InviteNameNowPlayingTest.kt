package me.sriharan.kino

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import me.sriharan.kino.core.lobby.LobbyQuery
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.net.TheatreProbe
import me.sriharan.kino.core.protocol.LobbyScreen
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ScreenInfo
import me.sriharan.kino.core.protocol.TheatreInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyScreen
import me.sriharan.kino.ui.lobby.LobbyUiState
import me.sriharan.kino.ui.screen.PeopleActions
import me.sriharan.kino.ui.screen.ScreenActions
import me.sriharan.kino.ui.screen.ScreenUi
import me.sriharan.kino.ui.screen.ScreenUiState
import me.sriharan.kino.ui.screen.SettingsContent
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The theatre's features of 2026-12-09 on Android: Change name… (C-3.2), the code only for `screen.invite` holders
 * (C-6.11) and what's playing in the lobby (C-4.8). Semantics checks, with screenshots in app/build/screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class InviteNameNowPlayingTest {
    @get:Rule
    val compose = createComposeRule()

    private val all = Permissions.catalogue.map { it.key }
    private val host = ViewerInfo("v1", "Asha", "windows", isHost = true, rtt = 42.0, permissions = all)
    private val viewer = ViewerInfo("v2", "Ben", "android", rtt = 60.0, permissions = listOf("chat.send", "chat.gif", "chat.react"))
    private val screen = ScreenInfo("7K3QXM", "Movie night", "public", 10)

    private fun state(selfId: String, canRename: Boolean = true, screen: ScreenInfo = this.screen) = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = screen.code,
        item = null, playlist = emptyList(), mapping = emptyMap(),
        viewers = listOf(host, viewer), selfId = selfId, chat = emptyList(),
        position = null, duration = null, playing = false, zone = SyncZone.InSync, pingMs = 42.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null, screen = screen, canRename = canRename,
    )

    private var invites = 0
    private fun actions() = ScreenActions(
        leave = {}, togglePlay = {}, seekTo = {}, seekBy = {}, openFiles = {}, pickFor = {}, playItem = {}, sendChat = {},
        dismissNotice = {}, invite = { invites++ },
    )

    private fun viewers(s: ScreenUiState) {
        compose.setContent { KinoTheme(dark = true) { ScreenUi(s, actions(), 0) {} } }
        compose.waitForIdle()
    }

    // ---- C-6.11: Invite… and the code only with screen.invite ---------------------------------------------------

    @Test
    fun the_host_has_invite() {
        viewers(state("v1"))
        compose.onNodeWithText("Invite…").performClick()
        assertEquals(1, invites)
    }

    @Test
    fun a_viewer_without_screen_invite_has_no_invite_and_no_code() {
        viewers(state("v2"))
        compose.onAllNodesWithText("Invite…").assertCountEquals(0)
        compose.onAllNodesWithText("7K3QXM", substring = true).assertCountEquals(0)
        compose.onRoot().captureRoboImage("build/screenshots/invite-viewer-no-invite-dark.png")
    }

    @Test
    fun settings_show_the_code_only_with_screen_invite() {
        compose.setContent { KinoTheme(dark = true) { SettingsContent(state("v2"), PeopleActions(), {}) } }
        compose.onAllNodesWithText("Screen code").assertCountEquals(0)
        compose.onAllNodesWithText("7K3QXM").assertCountEquals(0)
        compose.onAllNodesWithText("New code…").assertCountEquals(0)
        compose.onRoot().captureRoboImage("build/screenshots/invite-settings-viewer-dark.png")
    }

    /** The host may leave without closing the screen (Windows 0.6.1): Leave the screen… next to Close screen…. */
    @Test
    fun the_host_can_leave_without_closing_the_screen() {
        var left = 0
        compose.setContent { KinoTheme(dark = true) { SettingsContent(state("v1"), PeopleActions(), {}, leave = { left++ }) } }
        compose.onNodeWithText("Leave the screen…").performClick()
        assertEquals(1, left)
        compose.onNodeWithText("Close screen…").assertExists()
    }

    @Test
    fun only_the_host_sees_leave_the_screen_there() {
        compose.setContent { KinoTheme(dark = true) { SettingsContent(state("v2"), PeopleActions(), {}) } }
        compose.onAllNodesWithText("Leave the screen…").assertCountEquals(0)
    }

    @Test
    fun settings_show_the_code_to_the_host() {
        compose.setContent { KinoTheme(dark = true) { SettingsContent(state("v1"), PeopleActions(), {}) } }
        compose.onNodeWithText("7K3QXM").assertExists()
        compose.onNodeWithText("New code…").assertExists()
    }

    // ---- C-3.2: Change your name… from your own card, on theatres with name.set (Windows 0.6.0) ------------------

    @Test
    fun change_name_is_on_your_own_card_only() {
        viewers(state("v2"))
        compose.onAllNodesWithText("Change your name…").assertCountEquals(1) // Ben's card, not Asha's
        compose.onAllNodesWithText("Change name…").assertCountEquals(0) // the separate button is gone
        compose.onRoot().captureRoboImage("build/screenshots/name-change-button-dark.png")
        // It opens the lobby's name dialog (NameDialog; a text field in a dialog window never idles under Robolectric,
        // so the dialog itself is covered by the lobby's tests).
    }

    @Test
    fun no_change_name_on_a_theatre_without_name_set() {
        viewers(state("v2", canRename = false))
        compose.onAllNodesWithText("Change your name…").assertCountEquals(0)
    }

    // ---- C-4.8: the setting, and the lobby's line ---------------------------------------------------------------

    @Test
    fun the_now_playing_switch_only_where_the_theatre_has_it() {
        compose.setContent { KinoTheme(dark = true) { SettingsContent(state("v1"), PeopleActions(), {}) } }
        compose.onAllNodesWithText("Show what's playing in the lobby (public screens only)").assertCountEquals(0)
    }

    @Config(qualifiers = "w411dp-h1200dp-xxhdpi")
    @Test
    fun the_now_playing_switch_is_sent_only_when_changed() {
        var sent: me.sriharan.kino.core.people.People.SettingsChange? = null
        val offered = screen.copy(showNowPlaying = false)
        compose.setContent {
            KinoTheme(dark = true) { SettingsContent(state("v1", screen = offered), PeopleActions(saveSettings = { sent = it }), {}) }
        }
        compose.onNodeWithText("Show what's playing in the lobby (public screens only)").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/now-playing-setting-dark.png")
        compose.onNodeWithText("Show what's playing in the lobby (public screens only)").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertEquals(me.sriharan.kino.core.people.People.SettingsChange(showNowPlaying = true), sent)
    }

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test
    fun lobby_rows_say_what_is_playing() {
        val aurora = TheatreEntry("aurora", "Aurora", "https://kino-aurora.example")
        val lobby = LobbyUiState(
            theatres = listOf(aurora),
            probes = mapOf("aurora" to TheatreProbe(aurora, TheatreInfo("x", "x", 1, 1, "ok", 0.0), 48.0, null)),
            lobbies = listOf(
                TheatreLobby(
                    aurora,
                    listOf(
                        LobbyScreen("7K3QXM", "Movie night", "public", 3, 10, "Asha", nowPlaying = "The Show S01E01 – Pilot (Extended Director's Cut).mkv"),
                        LobbyScreen("Q2W8ZR", "Anime club", "private", 5, 8, "Ken"),
                    ),
                    40.0, null,
                ),
            ),
            name = "Sam",
        )
        val query = androidx.compose.runtime.mutableStateOf(LobbyQuery())
        compose.setContent { KinoTheme(dark = true) { LobbyScreen(lobby.copy(query = query.value), LobbyActions({}, {}, {}, {}, {}, {}, {}, {}, {})) } }
        compose.onNodeWithTag("now-playing", useUnmergedTree = true).assertExists()
            .assertTextEquals("Now playing: The Show S01E01 – Pilot (Extended Director's Cut).mkv")
        compose.onAllNodesWithText("Now playing:", substring = true).assertCountEquals(1)
        compose.onRoot().captureRoboImage("build/screenshots/lobby-now-playing-dark.png")

        // The search matches the title.
        query.value = LobbyQuery(search = "pilot")
        compose.waitForIdle()
        compose.onNodeWithText("Movie night").assertExists()
        compose.onAllNodesWithText("Anime club").assertCountEquals(0)
    }
}
