package me.sriharan.kino

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.net.TheatreProbe
import me.sriharan.kino.core.protocol.LobbyScreen
import me.sriharan.kino.core.protocol.TheatreInfo
import me.sriharan.kino.core.updates.Updater
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyScreen
import me.sriharan.kino.ui.lobby.LobbyUiState
import me.sriharan.kino.ui.lobby.UpdateActions
import me.sriharan.kino.update.UpdateDialog
import me.sriharan.kino.update.UpdateNotice
import me.sriharan.kino.update.UpdateUiState
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The in-app updater (wiki Reference-Lobby-and-Screens §17): the dialog's stages, the lobby card and footer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
class UpdateScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val aurora = TheatreEntry("aurora", "Aurora", "https://kino-aurora.example")
    private val info = TheatreInfo("x", "x", 1, 1, "ok", 0.0)
    private val lobby = LobbyUiState(
        theatres = listOf(aurora),
        probes = mapOf("aurora" to TheatreProbe(aurora, info, 48.0, null)),
        lobbies = listOf(TheatreLobby(aurora, listOf(LobbyScreen("7K3QXM", "Movie night", "public", 3, 10, "Asha")), 40.0, null)),
        name = "Sam",
    )
    private val actions = LobbyActions({}, {}, {}, {}, {}, {}, {}, {}, {})
    private val page = "https://kino.sriharan.me/download#android"
    private val notes = Updater.plainNotes(
        """
        ## 0.2.0 (2026-12-20)

        ### Added
        - **Updates** install from the app: `Check for updates` in the lobby, then **Update now**.
        - Chat GIFs play in the [chat](https://example.test) and in pop-ups over the video.

        ### Fixed
        - Reconnecting after the phone sleeps keeps your place in the queue.
          - Including when the theatre changed meanwhile.
        """.trimIndent(),
    )
    private val available = UpdateNotice(UpdateNotice.Kind.INFO, "Kino 0.2.0 is available", "You have 0.1.0.", UpdateNotice.Action.Offer)

    private fun state(dialog: UpdateDialog? = null, notice: UpdateNotice? = available) =
        UpdateUiState(current = "0.1.0", available = "0.2.0", notice = notice, dialog = dialog)

    private fun dialogShot(name: String, dialog: UpdateDialog, dark: Boolean = true) {
        compose.setContent { KinoTheme(dark = dark) { LobbyScreen(lobby, actions, state(dialog), UpdateActions()) } }
        compose.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name.png")
    }

    @Test fun offer() = dialogShot("update-offer-dark", UpdateDialog.Offer("0.2.0", "0.1.0", notes, page, manual = false))

    @Test fun offerLight() = dialogShot("update-offer-light", UpdateDialog.Offer("0.2.0", "0.1.0", notes, page, manual = false), dark = false)

    /** From the card or "Check for updates": no "Skip this version". */
    @Test fun offerManual() = dialogShot("update-offer-manual-dark", UpdateDialog.Offer("0.2.0", "0.1.0", notes, page, manual = true))

    @Test fun offerNoFile() = dialogShot(
        "update-offer-no-file-dark",
        UpdateDialog.Offer("0.2.0", "0.1.0", "", page, manual = true, cantUpdate = "This release has no file for this device; download it from Kino's download page."),
    )

    /** What's new after an update: the notes in Kino. */
    @Test fun notes() = dialogShot("update-notes-dark", UpdateDialog.Notes("0.2.0", notes))

    @Test fun permission() = dialogShot("update-permission-dark", UpdateDialog.Permission("0.2.0"))

    @Test fun downloadingStarted() = dialogShot("update-downloading-start-dark", UpdateDialog.Downloading("0.2.0"))

    @Test fun downloading() = dialogShot("update-downloading-dark", UpdateDialog.Downloading("0.2.0", 0.42f))

    @Test fun installing() = dialogShot("update-installing-dark", UpdateDialog.Installing("0.2.0"))

    @Test fun failed() = dialogShot(
        "update-failed-dark",
        UpdateDialog.Failed("0.2.0", "Couldn't download the update: the server answered 403 (blocked; a firewall or proxy on this network may not allow GitHub downloads).", page),
    )

    /** The whole lobby on a tall screen: the card at the top, the version and "Check for updates" at the end. */
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun lobbyWithUpdate() {
        compose.setContent { KinoTheme(dark = true) { LobbyScreen(lobby, actions, state(), UpdateActions()) } }
        compose.onRoot().captureRoboImage("build/screenshots/update-lobby-available-dark.png")
    }

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun lobbyUpdated() {
        val updated = UpdateNotice(UpdateNotice.Kind.SUCCESS, "Kino updated to 0.2.0", "You had 0.1.0.", UpdateNotice.Action.WhatsNew)
        compose.setContent {
            KinoTheme(dark = false) { LobbyScreen(lobby, actions, UpdateUiState(current = "0.2.0", notice = updated), UpdateActions()) }
        }
        compose.onRoot().captureRoboImage("build/screenshots/update-lobby-updated-light.png")
    }

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun lobbyChecking() {
        val failed = UpdateNotice(UpdateNotice.Kind.WARNING, "Couldn't check for updates", "Check your connection and try again.")
        compose.setContent {
            KinoTheme(dark = true) { LobbyScreen(lobby, actions, UpdateUiState(current = "0.1.0", checking = true, notice = failed), UpdateActions()) }
        }
        compose.onRoot().captureRoboImage("build/screenshots/update-lobby-checking-dark.png")
    }

    /** A theatre refused this version (C-19.5): why, and the card's Update (or Get Kino while no release is known). */
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun lobbyUpdateRequired() {
        val required = UpdateNotice(UpdateNotice.Kind.REQUIRED, "Update Kino to join", "That theatre needs a newer version than 0.1.0. Kino 0.2.0 is ready to install.", UpdateNotice.Action.Offer)
        compose.setContent {
            KinoTheme(dark = true) {
                LobbyScreen(lobby.copy(message = "This version of Kino is too old for that theatre. Please update."), actions, UpdateUiState(current = "0.1.0", available = "0.2.0", notice = required), UpdateActions())
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/update-lobby-required-dark.png")
    }
}
