package me.sriharan.kino

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import me.sriharan.kino.core.media.GoogleDrive
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.media.OwnLinks
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.net.TheatreProbe
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.LobbyScreen
import me.sriharan.kino.core.protocol.TheatreInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyUiState
import me.sriharan.kino.ui.lobby.LobbyViewModel
import me.sriharan.kino.ui.screen.AddLinkCard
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
import org.robolectric.annotation.GraphicsMode
import me.sriharan.kino.ui.lobby.LobbyScreen as LobbyPage

/**
 * Android 0.5.0's ports of Windows 0.6.0/0.6.1: Join buttons per lobby row with their spinner and the reason under a
 * row, the link dialog that stays open while it checks (and says why a Drive link can't be added), and your own link
 * for a link item (C-14.13).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class LobbyAndLinksTest {
    @get:Rule val compose = createComposeRule()

    private val aurora = TheatreEntry("aurora", "Aurora", "https://kino-aurora.example")
    private val info = TheatreInfo("x", "x", 1, 1, "ok", 0.0)
    private val lobby = LobbyUiState(
        theatres = listOf(aurora),
        probes = mapOf("aurora" to TheatreProbe(aurora, info, 48.0, null)),
        lobbies = listOf(
            TheatreLobby(
                aurora,
                listOf(LobbyScreen("7K3QXM", "Movie night", "public", 3, 10, "Asha"), LobbyScreen("Q2W8ZR", "Anime club", "public", 5, 8, "Ken")),
                40.0, null,
            ),
        ),
        name = "Sam",
    )

    private fun lobbyPage(state: LobbyUiState, joined: MutableList<String> = mutableListOf()) {
        val actions = LobbyActions({}, {}, {}, { joined += it.screen.name }, {}, {}, {}, {}, {})
        compose.setContent { KinoTheme(dark = true) { LobbyPage(state, actions) } }
        compose.waitForIdle()
    }

    /** Tall, so the lazy list composes the rows under the cards. */
    @Config(qualifiers = "w411dp-h2000dp-xxhdpi")
    @Test fun eachRowHasItsOwnJoinButton() {
        val joined = mutableListOf<String>()
        lobbyPage(lobby, joined)
        compose.onNodeWithContentDescription("Join Anime club").performClick()
        assertEquals(listOf("Anime club"), joined)
        compose.onNodeWithText("Movie night").performClick() // the row itself no longer joins
        assertEquals(listOf("Anime club"), joined)
    }

    @Config(qualifiers = "w411dp-h2000dp-xxhdpi")
    @Test fun aJoinShowsJoiningAndTheOthersWait() {
        lobbyPage(lobby.copy(working = "aurora/7K3QXM", rowErrors = mapOf("aurora/Q2W8ZR" to "“Anime club” has closed.")))
        compose.onNodeWithText("Joining…").assertExists()
        compose.onAllNodesWithTag("busy").assertCountEquals(1)
        compose.onNodeWithContentDescription("Join Anime club").assertIsNotEnabled()
        compose.onNodeWithText("“Anime club” has closed.").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/lobby-joining-dark.png")
    }

    @Test fun createShowsItsSpinner() {
        lobbyPage(lobby.copy(working = LobbyViewModel.CREATE))
        compose.onNodeWithText("Creating…").assertExists()
    }

    @Test fun theJoinCardShowsItsSpinner() {
        lobbyPage(lobby.copy(working = LobbyViewModel.JOIN_CARD))
        compose.onAllNodesWithText("Joining…").assertCountEquals(1)
    }

    @Test fun theLinkDialogChecksAndSaysWhyADriveLinkCantBeAdded() {
        compose.setContent {
            KinoTheme(dark = true) {
                AddLinkCard("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz/view", {}, true, { _, _ -> }, {}, busy = false, error = GoogleDrive.NOT_PUBLIC_TEXT)
            }
        }
        compose.onNodeWithText("Checking…").assertExists()
        compose.onNodeWithText(GoogleDrive.NOT_PUBLIC_TEXT).assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/add-link-checking-dark.png")
    }

    @Test fun yourOwnLinksDialog() {
        compose.setContent { KinoTheme(dark = true) { AddLinkCard("https://mirror.example/film.mkv", {}, true, { _, _ -> }, {}, ownFor = "Film.mkv") } }
        compose.onNodeWithText(OwnLinks.title("Film.mkv")).assertExists()
        compose.onNodeWithText(OwnLinks.BUTTON).assertExists()
        compose.onAllNodesWithText("Open now").assertCountEquals(0)
    }

    private val link = Item("i1", "url", "Film.mkv", 5400.0, url = "https://cdn.example/film.mkv")

    private fun screen(ownLinks: Map<String, String>, error: String? = null) = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM", item = link, playlist = listOf(link),
        mapping = emptyMap<String, LocalFile>(), viewers = listOf(ViewerInfo("v1", "Sam")), selfId = "v1", chat = emptyList(),
        position = 10.0, duration = 5400.0, playing = false, zone = SyncZone.InSync, pingMs = 40.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = false, canChat = true, error = error, ownLinks = ownLinks,
    )

    @Test fun aRowSaysYourLinkAndAFailedLinkOffersYourOwn() {
        val used = mutableListOf<String>()
        val actions = ScreenActions(
            leave = {}, togglePlay = {}, seekTo = {}, seekBy = {}, openFiles = {}, pickFor = {}, playItem = {}, sendChat = {}, dismissNotice = {},
            useOwnLink = { used += "own ${it.id}" }, useSharedLink = { used += "shared ${it.id}" },
        )
        compose.setContent { KinoTheme(dark = true) { ScreenUi(screen(mapOf("i1" to "mirror.mkv"), error = "This link didn't play here."), actions, initialTab = 1) {} } }
        compose.waitForIdle()
        compose.onNodeWithText("01:30:00 · ${OwnLinks.row("mirror.mkv")}").assertExists()
        compose.onNodeWithText(OwnLinks.USE_SHARED).performClick()
        assertEquals(listOf("shared i1"), used)
        compose.onRoot().captureRoboImage("build/screenshots/playlist-own-link-dark.png")
    }

    @Test fun aFailedSharedLinkOffersYourOwn() {
        val used = mutableListOf<String>()
        val actions = ScreenActions(
            leave = {}, togglePlay = {}, seekTo = {}, seekBy = {}, openFiles = {}, pickFor = {}, playItem = {}, sendChat = {}, dismissNotice = {},
            useOwnLink = { used += "own ${it.id}" },
        )
        compose.setContent { KinoTheme(dark = true) { ScreenUi(screen(emptyMap(), error = "This link didn't play here."), actions, initialTab = 1) {} } }
        compose.waitForIdle()
        compose.onNodeWithText(OwnLinks.USE).performClick()
        assertEquals(listOf("own i1"), used)
    }
}
