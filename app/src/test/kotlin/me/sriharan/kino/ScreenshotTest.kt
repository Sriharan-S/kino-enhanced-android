package me.sriharan.kino

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreLobby
import me.sriharan.kino.core.net.TheatreProbe
import me.sriharan.kino.core.protocol.LobbyScreen
import me.sriharan.kino.core.protocol.TheatreInfo
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.screen.ScreenActions
import me.sriharan.kino.ui.screen.ScreenUi
import me.sriharan.kino.ui.screen.ScreenUiState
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

    /** About Kino (C-20.7), the card the lobby's About opens; tall, so the credits show. */
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    @Test fun aboutCard() {
        compose.setContent {
            KinoTheme(dark = true) {
                androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color(0xFF0B0A0E)) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(24.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        me.sriharan.kino.ui.lobby.AboutCard("0.2.0") {}
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/about-dark.png")
    }

    /** Something plays alone: the row offers Back to video and Close (§15). */
    @Test fun lobbyPlayingAlone() {
        compose.setContent {
            KinoTheme(dark = true) {
                LobbyScreen(sample, actions, alone = me.sriharan.kino.ui.lobby.AloneUiState("The Show S01E01.mkv", isFile = true))
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/lobby-playing-alone-dark.png")
    }

    /** Play a link refuses YouTube: it plays only in a screen. */
    @Test fun playLinkYouTube() {
        compose.setContent {
            KinoTheme(dark = true) {
                androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color(0xFF0B0A0E)) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(24.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        me.sriharan.kino.ui.lobby.PlayLinkCard("https://youtu.be/aqz-KE-bpKQ", {}, {}, {})
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/play-link-youtube-dark.png")
    }

    /** Playing alone, just resumed: the toast with Start over. */
    @Test fun soloResumed() {
        compose.setContent {
            KinoTheme(dark = true) {
                val item = Item("alone", "local", "The Show S01E01.mkv", 1425.2)
                me.sriharan.kino.ui.screen.ScreenUi(
                    screenSample.copy(
                        item = item, playlist = emptyList(), viewers = emptyList(), position = 754.0, duration = 1425.2, playing = true,
                        alone = me.sriharan.kino.ui.screen.AloneInfo("The Show S01E01.mkv", resumedAt = 754.0),
                    ),
                    me.sriharan.kino.ui.screen.ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {}),
                ) {}
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/solo-resumed-dark.png")
    }

    /** In a screen, near the start of an item you watched before: the resume offer (§11). */
    @Test fun screenResumeOffer() = screenShot(
        "screen-resume-offer-dark",
        screenSample.copy(position = 3.0, resumeOffer = 725.0),
    )

    @Test fun lobbyLight() = shot("lobby-light", sample, dark = false)

    @Test fun lobbyLoading() = shot("lobby-loading-dark", LobbyUiState(), dark = true)

    /** The whole lobby, list included, on a very tall screen. */
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    @Test fun lobbyFull() = shot("lobby-full-dark", sample, dark = true)

    @Test fun lobbyMessage() = shot("lobby-message-dark", sample.copy(message = "No screen with code 7K3QXN."), dark = true)

    // ---- The screen ------------------------------------------------------------------------------

    private val ep1 = Item("i1", "local", "The Show S01E01.mkv", 1425.0)
    private val ep2 = Item("i2", "local", "The Show S01E02.mkv", 1398.0)
    private val ep3 = Item("i3", "url", "Trailer", 151.0, "https://example.com/trailer.mp4")
    private val screenSample = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM",
        item = ep1, playlist = listOf(ep1, ep2, ep3),
        mapping = mapOf("i1" to LocalFile("content://a", 1425.2, "The Show S01E01.mkv"), "i2" to LocalFile("content://b", 1301.0, "show-2.mp4")),
        viewers = listOf(
            ViewerInfo("v1", "Asha", "windows", isHost = true, rtt = 42.0),
            ViewerInfo("v2", "Sam", "android", rtt = 61.0, permissions = listOf("playback.toggle")),
            ViewerInfo("v3", "Lee", "web", rtt = 130.0, status = "catching", coHost = 1),
        ),
        selfId = "v2",
        chat = listOf(
            ChatMessage(1, 0.0, "system", text = "Sam joined"),
            ChatMessage(2, 0.0, "text", "v1", "Asha", "Starting in a minute"),
            ChatMessage(3, 0.0, "text", "v3", "Lee", "Ready when you are"),
        ),
        position = 754.0, duration = 1425.2, playing = true, zone = SyncZone.InSync, pingMs = 61.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null,
    )
    private val screenActions = ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {})

    private fun screenShot(name: String, state: ScreenUiState, tab: Int = 1, dark: Boolean = true) {
        compose.setContent { KinoTheme(dark = dark) { ScreenUi(state, screenActions, tab) {} } }
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun screenPlaylist() = screenShot("screen-playlist-dark", screenSample)

    /** A file that won't play names the codec (C-15.2): the video area says so until another copy is chosen. */
    @Test fun screenCantPlayCodec() = screenShot(
        "screen-cant-play-codec-dark",
        screenSample.copy(playing = false, zone = SyncZone.NoFile, error = me.sriharan.kino.core.media.PlaybackProblems.codecMessage("HEVC (H.265)", "vd")),
    )

    private val codecNotice = me.sriharan.kino.core.NoticeStack.Notice(1, me.sriharan.kino.core.media.PlaybackProblems.codecMessage("DTS", "ad"), sticky = true, shownAt = 0)
    private val timedNotices = listOf(
        me.sriharan.kino.core.NoticeStack.Notice(2, "You don't have permission: playback.seek.", sticky = false, shownAt = 0),
        me.sriharan.kino.core.NoticeStack.Notice(3, "Matched 2 of 3 items.", sticky = false, shownAt = 0),
    )

    /** A codec that failed while the rest plays (no sound): a notice that stays until dismissed (C-15.2, C-19.4). */
    @Test fun screenCodecNotice() = screenShot("screen-codec-notice-dark", screenSample.copy(notices = listOf(codecNotice)))

    /** The notice area (C-19.4): at most 3, oldest first; timed ones have no button, a sticky one has Dismiss. */
    @Test fun screenNotices() = screenShot(
        "screen-notices-dark",
        screenSample.copy(notices = listOf(codecNotice) + timedNotices, progress = "Reading 2 of 5: The Show S01E02.mkv"),
    )

    /** In fullscreen the notices lie over the video, bottom right, above the bar (C-19.4). */
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    @Test fun fullscreenNotices() = screenShot("screen-fullscreen-notices-dark", screenSample.copy(fullscreen = true, playing = false, notices = listOf(codecNotice) + timedNotices))

    @Test fun screenPlaylistLight() = screenShot("screen-playlist-light", screenSample, dark = false)

    @Test fun screenViewers() = screenShot("screen-viewers-dark", screenSample, tab = 0)

    @Test fun screenChat() = screenShot("screen-chat-dark", screenSample, tab = 2)

    @Test fun screenChooseCopy() = screenShot("screen-choose-copy-dark", screenSample.copy(mapping = emptyMap(), playing = false, zone = SyncZone.NoFile))

    @Test fun screenEmpty() = screenShot("screen-empty-dark", screenSample.copy(item = null, playlist = emptyList(), playing = false, position = null, duration = null))

    /** Fullscreen (landscape): the bars over the video on the flat scrim. */
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun screenFullscreen() = screenShot("screen-fullscreen-dark", screenSample.copy(fullscreen = true, playing = false))

    /** Nothing playing, with both add permissions: Open files… and Add a link… (§9.2, as the web). */
    @Test fun screenEmptyWithLinks() = screenShot(
        "screen-empty-links-dark",
        screenSample.copy(item = null, playlist = emptyList(), playing = false, position = null, duration = null, canAddLink = true),
    )

    /** A viewer who may not add still matches their own copies. */
    @Test fun screenPlaylistMatchOnly() = screenShot("screen-playlist-match-only-dark", screenSample.copy(canAdd = false, canAddLink = false))

    /** The Playlist tab with every add button (they wrap on a phone) and Your copies (§4.2, §4.4, §5.3). */
    @Test fun screenPlaylistWithLinks() = screenShot("screen-playlist-links-dark", screenSample.copy(canAddLink = true))

    /** The Add a link card (the dialog's body; a text field in a dialog window never lets Robolectric idle). */
    private fun linkDialog(name: String, text: String?, canAdd: Boolean = true) {
        compose.setContent {
            KinoTheme(dark = true) {
                androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color(0xFF0B0A0E)) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(24.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        me.sriharan.kino.ui.screen.AddLinkCard(text ?: "", {}, canAdd, { _, _ -> }, {})
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun addLinkDialog() = linkDialog("add-link-dialog-dark", null)

    /** A YouTube link is recognised: the note about YouTube's rules, and Add and Open now enabled. */
    @Test fun addLinkDialogYouTube() = linkDialog("add-link-dialog-youtube-dark", "https://youtu.be/aqz-KE-bpKQ")

    @Test fun addLinkDialogNoPermission() = linkDialog("add-link-dialog-no-permission-dark", null, canAdd = false)

    @Test fun inviteDialog() {
        compose.setContent {
            KinoTheme(dark = true) {
                me.sriharan.kino.ui.screen.InviteDialog(me.sriharan.kino.core.InviteLink("aurora", "7K3QXM"), isPrivate = true, onShare = {}, onCopy = {}, onDismiss = {})
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/invite-dialog-dark.png")
    }
}
