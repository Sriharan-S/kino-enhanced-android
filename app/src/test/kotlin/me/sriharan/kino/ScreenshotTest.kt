package me.sriharan.kino

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.net.TheatreProbe
import me.sriharan.kino.core.protocol.LobbyScreen
import me.sriharan.kino.core.protocol.TheatreInfo
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyScreen
import me.sriharan.kino.ui.lobby.LobbyUiState
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders screens on the JVM (Robolectric, native graphics) and writes them to app/build/screenshots, so the UI can be
 * looked at without a device. Sample data only; nothing touches the network.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val aurora = TheatreEntry("aurora", "Aurora", "https://kino-aurora.example")
    private val nova = TheatreEntry("nova", "Nova", "https://kino-nova.example")
    private val info = TheatreInfo("x", "x", 1, 1, "ok", 0.0)

    private val sample = LobbyUiState(
        theatres = listOf(aurora, nova),
        probes = mapOf(
            "aurora" to TheatreProbe(aurora, info, 48.0, null),
            "nova" to TheatreProbe(nova, info, 112.0, null),
        ),
        lobbies = listOf(
            TheatreLobby(
                aurora,
                listOf(
                    LobbyScreen("7K3QXM", "Movie night", "public", 3, 10, "Asha"),
                    LobbyScreen("Q2W8ZR", "Anime club", "private", 5, 8, "Ken"),
                ),
                40.0,
                null,
            ),
            TheatreLobby(nova, listOf(LobbyScreen("M4P9TA", "Friday film", "public", 6, 6, "Lee")), 100.0, null),
        ),
        name = "Sam",
    )

    private val actions = LobbyActions({}, {}, {}, {}, {}, {}, {}, {}, {})

    private fun shot(name: String, state: LobbyUiState, dark: Boolean) {
        compose.setContent { KinoTheme(dark = dark) { LobbyScreen(state, actions) } }
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun lobbyDark() = shot("lobby-dark", sample, dark = true)

    @Test fun lobbyLight() = shot("lobby-light", sample, dark = false)

    @Test fun lobbyLoading() = shot("lobby-loading-dark", LobbyUiState(), dark = true)

    /** The whole lobby, list included, on a very tall screen. */
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    @Test fun lobbyFull() = shot("lobby-full-dark", sample, dark = true)

    @Test fun lobbyMessage() = shot("lobby-message-dark", sample.copy(message = "No screen with code 7K3QXN."), dark = true)
}
