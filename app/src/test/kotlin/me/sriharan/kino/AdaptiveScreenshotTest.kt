package me.sriharan.kino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.sriharan.kino.core.InviteLink
import me.sriharan.kino.core.media.ChapterRow
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.media.MediaTrack
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.net.TheatreProbe
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.LobbyScreen
import me.sriharan.kino.core.protocol.TheatreInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.adaptive.PanelTab
import me.sriharan.kino.ui.design.BottomSheetFrame
import me.sriharan.kino.ui.lobby.AloneUiState
import me.sriharan.kino.ui.lobby.CreateContent
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyUiState
import me.sriharan.kino.ui.lobby.StartsWith
import me.sriharan.kino.ui.screen.AloneInfo
import me.sriharan.kino.ui.screen.InviteContent
import me.sriharan.kino.ui.screen.MediaActions
import me.sriharan.kino.ui.screen.MediaSheet
import me.sriharan.kino.ui.screen.MediaSheetContent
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
 * The 0.6.0 redesign at every window the design covers (wiki Reference-Android-Design §11): a small and a large phone
 * upright (360 × 640, 411 × 891), both on their side (640 × 360, 915 × 412), a medium window (700 × 1000: a small tablet
 * or an unfolded foldable) and an expanded one (1280 × 800), dark and light. PNGs in app/build/screenshots/adaptive-*.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AdaptiveScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    // ---- Samples ------------------------------------------------------------------------------------

    private val aurora = TheatreEntry("aurora", "Aurora", "https://kino-aurora.example")
    private val nova = TheatreEntry("nova", "Nova", "https://kino-nova.example")
    private val info = TheatreInfo("x", "x", 1, 1, "ok", 0.0)
    private val lobby = LobbyUiState(
        theatres = listOf(aurora, nova),
        probes = mapOf("aurora" to TheatreProbe(aurora, info, 48.0, null), "nova" to TheatreProbe(nova, info, 112.0, null)),
        lobbies = listOf(
            TheatreLobby(
                aurora,
                listOf(
                    LobbyScreen("7K3QXM", "Movie night", "public", 3, 10, "Asha"),
                    LobbyScreen("Q2W8ZR", "Anime club", "private", 5, 8, "Ken"),
                    LobbyScreen("H7Y2PL", "Sunday matinee", "public", 2, 10, "Priya"),
                ),
                40.0, null,
            ),
            TheatreLobby(nova, listOf(LobbyScreen("M4P9TA", "Friday film", "public", 6, 6, "Lee")), 100.0, null),
        ),
        name = "Sam",
        lastScreenName = "Movie night",
    )
    private val lobbyActions = LobbyActions({}, {}, {}, {}, {}, {}, {}, {}, {})

    private val ep1 = Item("i1", "local", "The Show S01E01.mkv", 1425.0)
    private val ep2 = Item("i2", "local", "The Show S01E02.mkv", 1398.0)
    private val ep3 = Item("i3", "url", "Trailer", 151.0, "https://example.com/trailer.mp4")
    private val media = MediaUiState(
        available = true, loaded = true, canSeek = true, videoAspect = 16.0 / 9.0,
        audioTracks = listOf(MediaTrack(1, "audio", "English", selected = true, lang = "eng"), MediaTrack(2, "audio", "Commentary", selected = false, lang = "eng")),
        chapters = listOf(ChapterRow(0, 0.0, "00:00:00", "Cold open"), ChapterRow(1, 300.0, "00:05:00", "Titles")),
    )
    private val screen = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM",
        item = ep1, playlist = listOf(ep1, ep2, ep3),
        mapping = mapOf("i1" to LocalFile("content://a", 1425.2, "The Show S01E01.mkv"), "i2" to LocalFile("content://b", 1301.0, "show-2.mp4")),
        viewers = listOf(
            ViewerInfo("v1", "Asha", "windows", isHost = true, rtt = 42.0),
            ViewerInfo("v2", "Sam", "android", rtt = 61.0, permissions = listOf("playback.toggle", "screen.invite")),
            ViewerInfo("v3", "Lee", "web", rtt = 130.0, status = "catching", coHost = 1),
        ),
        selfId = "v2",
        chat = listOf(
            ChatMessage(1, 0.0, "system", text = "Sam joined"),
            ChatMessage(2, 0.0, "text", "v1", "Asha", "Starting in a minute"),
            ChatMessage(3, 0.0, "text", "v3", "Lee", "Ready when you are"),
        ),
        position = 754.0, duration = 1425.2, playing = false, zone = SyncZone.InSync, pingMs = 61.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null, canAddLink = true, media = media,
    )
    private val alone = screen.copy(
        item = Item("alone", "local", "Holiday 2026.mp4", 1425.2), playlist = emptyList(), viewers = emptyList(), chat = emptyList(),
        alone = AloneInfo("Holiday 2026.mp4"), media = media.copy(inScreen = false),
    )
    private val actions = ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {})

    /** A stand-in for a video frame: flat colours (no gradients), so the layout reads in the pictures. */
    @Composable
    private fun Frame() {
        Box(Modifier.fillMaxSize().background(Color(0xFF1F2A36))) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxSize(0.35f).background(Color(0xFF34495E)))
            Box(Modifier.align(Alignment.TopEnd).padding(24.dp).fillMaxSize(0.12f).background(Color(0xFFE8C468)))
        }
    }

    private fun lobbyShot(name: String, dark: Boolean = true, state: LobbyUiState = lobby, aloneState: AloneUiState = AloneUiState()) {
        compose.setContent { KinoTheme(dark = dark) { me.sriharan.kino.ui.lobby.LobbyScreen(state, lobbyActions, alone = aloneState) } }
        compose.onRoot().captureRoboImage("build/screenshots/adaptive-$name-${if (dark) "dark" else "light"}.png")
    }

    private fun playerShot(name: String, state: ScreenUiState, dark: Boolean = true, tab: PanelTab = PanelTab.Chat, sheet: MediaSheet? = null) {
        compose.setContent { KinoTheme(dark = dark) { ScreenUi(state, actions, tab.ordinal, sheet) { Frame() } } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/screenshots/adaptive-$name-${if (dark) "dark" else "light"}.png")
    }

    /** A bottom sheet over the player the way it opens on a phone held upright (Robolectric doesn't capture other windows). */
    private fun bottomSheetShot(name: String, dark: Boolean = true, content: @Composable () -> Unit) {
        compose.setContent {
            KinoTheme(dark = dark) {
                Box(Modifier.fillMaxSize()) {
                    ScreenUi(screen, actions, PanelTab.Chat.ordinal) { Frame() }
                    Box(Modifier.fillMaxSize().background(Color(0x52000000)))
                    BottomSheetFrame(Modifier.align(Alignment.BottomCenter)) { content() }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/adaptive-$name-${if (dark) "dark" else "light"}.png")
    }

    /** A form as a dialog on a wide window. */
    private fun dialogShot(name: String, dark: Boolean = true, content: @Composable () -> Unit) {
        compose.setContent {
            KinoTheme(dark = dark) {
                Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
                    Surface(Modifier.padding(24.dp).widthIn(max = 560.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Box(Modifier.padding(24.dp)) { content() }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/adaptive-$name-${if (dark) "dark" else "light"}.png")
    }

    // ---- A small phone upright (360 × 640) ----------------------------------------------------------

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun smallPhoneLobby() {
        lobbyShot("small-lobby")
        // C-23.7.1: Create a screen and the code field show without scrolling at 360 × 640.
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTagOrDescription("Screen code or invite link").let { assertTrue(it.bottom <= root.bottom) }
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun smallPhonePlayer() = playerShot("small-player", screen)

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun smallPhoneAlone() = playerShot("small-alone", alone)

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun smallPhoneAudioSheet() = bottomSheetShot("small-audio-sheet") { MediaSheetContent(MediaSheet.Audio, media, MediaActions()) }

    // ---- A large phone upright (411 × 891) ----------------------------------------------------------

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phoneLobby() = lobbyShot("phone-lobby")

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phoneLobbyLight() = lobbyShot("phone-lobby", dark = false)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phoneLobbyPlayingAlone() = lobbyShot("phone-lobby-alone", aloneState = AloneUiState("Holiday 2026.mp4", isFile = true, at = 754.0))

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phonePlayerChat() = playerShot("phone-player-chat", screen)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phonePlayerPlaylistLight() = playerShot("phone-player-playlist", screen, dark = false, tab = PanelTab.Playlist)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phonePlayerViewers() = playerShot("phone-player-viewers", screen, tab = PanelTab.Viewers)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phoneAlone() = playerShot("phone-alone", alone)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phoneAloneLight() = playerShot("phone-alone", alone, dark = false)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phoneMakeItAScreen() = bottomSheetShot("phone-make-it-a-screen") {
        CreateContent(lobby, {}, {}, StartsWith("Holiday 2026.mp4", 754.0), focus = false)
    }

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phoneInvite() = bottomSheetShot("phone-invite") { InviteContent(InviteLink("aurora", "7K3QXM"), isPrivate = true, {}, {}, {}) }

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun phoneSubtitlesSheetLight() = bottomSheetShot("phone-subtitles-sheet", dark = false) { MediaSheetContent(MediaSheet.Subtitles, media, MediaActions()) }

    // ---- Phones on their side (640 × 360, 915 × 412): immersive -------------------------------------

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun smallLandscapeLobby() = lobbyShot("small-landscape-lobby")

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun smallLandscapePlayer() = playerShot("small-landscape-player", screen.copy(fullscreen = true))

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun smallLandscapePictureSideSheet() = playerShot("small-landscape-picture-sheet", screen.copy(fullscreen = true), sheet = MediaSheet.Picture)

    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun landscapeLobby() = lobbyShot("landscape-lobby")

    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun landscapePlayer() = playerShot("landscape-player", screen.copy(fullscreen = true))

    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun landscapeAlone() = playerShot("landscape-alone", alone.copy(fullscreen = true))

    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    @Test fun landscapeAudioSideSheetLight() = playerShot("landscape-audio-sheet", screen.copy(fullscreen = true), dark = false, sheet = MediaSheet.Audio)

    // ---- Medium (700 × 1000) and expanded (1280 × 800) ----------------------------------------------

    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun mediumLobby() = lobbyShot("medium-lobby")

    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun mediumPlayer() = playerShot("medium-player", screen, tab = PanelTab.Playlist)

    @Config(qualifiers = "w700dp-h1000dp-xhdpi")
    @Test fun mediumInviteDialog() = dialogShot("medium-invite") { InviteContent(InviteLink("aurora", "7K3QXM"), isPrivate = false, {}, {}, {}) }

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun expandedLobby() = lobbyShot("expanded-lobby")

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun expandedLobbyLight() = lobbyShot("expanded-lobby", dark = false)

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun expandedPlayer() {
        playerShot("expanded-player", screen)
        // The supporting pane beside the video, 400 dp from 1200 dp wide.
        val video = compose.onNodeWithTag("video").fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertEquals(1280f - 400f, video.width / (root.width / 1280f), 2f)
    }

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun expandedPlayerLight() = playerShot("expanded-player", screen, dark = false, tab = PanelTab.Viewers)

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun expandedAlone() = playerShot("expanded-alone", alone)

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun expandedMakeItAScreenDialog() = dialogShot("expanded-make-it-a-screen") {
        CreateContent(lobby, {}, {}, StartsWith("Holiday 2026.mp4", 754.0), focus = false)
    }

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun expandedAudioSideSheet() = playerShot("expanded-audio-sheet", screen, sheet = MediaSheet.Audio)

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onNodeWithTagOrDescription(description: String) =
        onNode(androidx.compose.ui.test.hasContentDescription(description)).fetchSemanticsNode().boundsInRoot
}
