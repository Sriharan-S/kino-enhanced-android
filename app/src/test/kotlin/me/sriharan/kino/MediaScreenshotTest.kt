package me.sriharan.kino

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import me.sriharan.kino.core.media.FitMode
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.media.MediaTrack
import me.sriharan.kino.core.media.SubChoice
import me.sriharan.kino.core.media.SubOption
import me.sriharan.kino.core.media.SubtitleStyle
import me.sriharan.kino.core.media.ViewSettings
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.screen.MediaSheet
import me.sriharan.kino.ui.screen.MediaSheetContent
import me.sriharan.kino.ui.screen.MediaActions
import me.sriharan.kino.ui.screen.MediaUiState
import me.sriharan.kino.ui.screen.ScreenActions
import me.sriharan.kino.ui.screen.ScreenUi
import me.sriharan.kino.ui.screen.ScreenUiState
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Subtitles, Audio track and Picture and sound sheets and the sync details, rendered with sample data. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class MediaScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val media = MediaUiState(
        available = true,
        loaded = true,
        subOptions = listOf(
            SubOption(SubChoice.Off, "Off"),
            SubOption(SubChoice.Embedded(1), "In the file: English · ENG · subrip"),
            SubOption(SubChoice.Embedded(2), "In the file: Signs · ENG · ass"),
            SubOption(SubChoice.Shared("s1"), "Shared by Asha: The Show S01E01.en.srt"),
            SubOption(SubChoice.Own("mine.vtt", "/x/mine.vtt"), "Your file: mine.vtt"),
        ),
        subShown = SubChoice.Shared("s1"),
        canShareSubs = true,
        shareSubs = true,
        unshareName = "The Show S01E01.en.srt",
        subStatus = "Shared mine.vtt with everyone.",
        subOffsetMs = -1500.0,
        subOffsetEnabled = true,
        subStyle = SubtitleStyle(colour = "#FFE34D", background = true),
        audioTracks = listOf(
            MediaTrack(1, "audio", "Japanese · JPN · aac · 2 ch", selected = true),
            MediaTrack(2, "audio", "English · ENG · ac3 · 6 ch", selected = false),
            MediaTrack(3, "audio", "Commentary · ENG · aac · 2 ch", selected = false),
        ),
        view = ViewSettings(zoom = 1.5, panX = 0.2, aspect = "16:9", fit = FitMode.Fill),
        perFile = true,
        canReset = true,
        syncOffsetMs = 120.0,
        showSyncDetails = false,
        volume = 80.0,
        isHost = false,
        drift = 0.0123,
        rate = 1.004,
    )

    private fun sheet(name: String, sheet: MediaSheet, m: MediaUiState = media, dark: Boolean = true) {
        compose.setContent {
            KinoTheme(dark = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    MediaSheetContent(sheet, m, MediaActions())
                }
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    /** The whole sheet, on a tall screen so nothing is cut off. */
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun subtitlesSheet() = sheet("sheet-subtitles-dark", MediaSheet.Subtitles)

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun subtitlesSheetPlain() = sheet(
        "sheet-subtitles-off-light", MediaSheet.Subtitles,
        MediaUiState(available = true, loaded = true), dark = false,
    )

    /** A same-named subtitle file that came with the video (C-17.2): offered, not on. */
    @Test fun subtitlesSheetBeside() = sheet(
        "sheet-subtitles-beside-dark", MediaSheet.Subtitles,
        MediaUiState(
            available = true, loaded = true,
            subOptions = listOf(
                SubOption(SubChoice.Off, "Off"),
                SubOption(SubChoice.Beside("The Show S01E01.en.srt", "content://x"), "Next to the video: The Show S01E01.en.srt"),
            ),
        ),
    )

    @Test fun audioSheet() = sheet("sheet-audio-dark", MediaSheet.Audio)

    @Test fun audioSheetNone() = sheet("sheet-audio-none-dark", MediaSheet.Audio, media.copy(audioTracks = emptyList()))

    /** During a YouTube item the Audio track sheet has only YouTube's controls switch (§14.3). */
    @Test fun audioSheetYouTube() = sheet(
        "sheet-audio-youtube-dark", MediaSheet.Audio,
        MediaUiState(available = false, youTube = true, youTubeControls = true),
    )

    /** The volume boosted: the value and the zone in the caution colour (Windows 0.6.0). */
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    @Test fun audioSheetBoosted() = sheet("sheet-audio-boost-dark", MediaSheet.Audio, media.copy(volume = 150.0))

    /** Subtitles off: timing and look greyed out, with the reason. */
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun subtitlesSheetOff() = sheet(
        "sheet-subtitles-off-dark", MediaSheet.Subtitles,
        media.copy(subShown = SubChoice.Off, subApplies = me.sriharan.kino.core.media.SubtitleOptions.of(false, showing = false, picture = false)),
    )

    /** A picture subtitle track: colour, outline and box greyed out; size and position on. */
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun subtitlesSheetPicture() = sheet(
        "sheet-subtitles-picture-dark", MediaSheet.Subtitles,
        media.copy(subApplies = me.sriharan.kino.core.media.SubtitleOptions.of(false, showing = true, picture = true)),
    )

    /** The Chapters list: placeholders in the video's shape (the pictures come from the player). */
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    @Test fun chaptersSheet() = sheet(
        "sheet-chapters-dark", MediaSheet.Chapters,
        media.copy(
            chapters = me.sriharan.kino.core.media.Chapters.rows(listOf(0.0 to "Opening titles", 754.0 to "The train", 3600.0 to null)),
            chapterNow = 1, canSeek = true, videoAspect = 2.39,
        ),
    )

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun pictureSheet() = sheet("sheet-picture-dark", MediaSheet.Picture)

    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    @Test fun pictureSheetDefaultLight() = sheet(
        "sheet-picture-default-light", MediaSheet.Picture,
        MediaUiState(available = true, loaded = false), dark = false,
    )

    // ---- On the screen ---------------------------------------------------------------------------

    private val ep1 = Item("i1", "local", "The Show S01E01.mkv", 1425.0)
    private val screen = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM",
        item = ep1, playlist = listOf(ep1),
        mapping = mapOf("i1" to LocalFile("content://a", 1425.2, "The Show S01E01.mkv")),
        viewers = listOf(ViewerInfo("v1", "Asha", "windows", isHost = true, rtt = 42.0), ViewerInfo("v2", "Sam", "android", rtt = 61.0)),
        selfId = "v2", chat = emptyList(),
        position = 754.0, duration = 1425.2, playing = true, zone = SyncZone.InSync, pingMs = 61.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null,
        media = media.copy(showSyncDetails = true),
    )

    /** The controls row with the three buttons (subtitles on, picture changed) and the sync details over the video. */
    @Test fun screenWithSyncDetails() {
        compose.setContent { KinoTheme(dark = true) { ScreenUi(screen, ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {})) {} } }
        compose.onRoot().captureRoboImage("build/screenshots/screen-sync-details-dark.png")
    }

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun fullscreenWithSyncDetails() {
        compose.setContent {
            KinoTheme(dark = true) { ScreenUi(screen.copy(fullscreen = true, playing = false), ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {})) {} }
        }
        compose.onRoot().captureRoboImage("build/screenshots/screen-fullscreen-sync-details-dark.png")
    }

    private val yt = Item("i2", "youtube", "Big Buck Bunny 60fps 4K", 634.0, "https://www.youtube.com/watch?v=aqz-KE-bpKQ")
    private val ytScreen = screen.copy(
        item = yt, playlist = listOf(ep1, yt), position = 75.0, duration = 634.6,
        media = MediaUiState(available = false, youTube = true),
    )

    /** A YouTube item playing: no subtitles or picture, the Audio track button stays for YouTube's controls. */
    @Test fun youTubePlaying() {
        compose.setContent { KinoTheme(dark = true) { ScreenUi(ytScreen, ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {})) {} } }
        compose.onRoot().captureRoboImage("build/screenshots/screen-youtube-dark.png")
    }

    /** The owner doesn't allow other apps: "Can't play here" with Windows' text (§14.3). */
    @Test fun youTubeNotAllowed() {
        compose.setContent {
            KinoTheme(dark = true) {
                ScreenUi(
                    ytScreen.copy(error = "The owner of this YouTube video doesn't allow it to be played in other apps.", zone = SyncZone.NoFile),
                    ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {}),
                ) {}
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/screen-youtube-not-allowed-dark.png")
    }

    /** The Audio track bottom sheet open over the screen (the whole window, the sheet's own window included). */
    @OptIn(ExperimentalRoborazziApi::class)
    @Test fun audioSheetOverScreen() {
        compose.setContent {
            KinoTheme(dark = true) {
                ScreenUi(screen.copy(media = media), ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {}), initialSheet = MediaSheet.Audio) {}
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/screenshots/screen-audio-sheet-dark.png")
    }
}
