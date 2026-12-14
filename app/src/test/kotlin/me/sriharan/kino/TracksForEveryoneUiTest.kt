package me.sriharan.kino

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import me.sriharan.kino.core.media.MediaTrack
import me.sriharan.kino.core.media.SubChoice
import me.sriharan.kino.core.media.SubOption
import me.sriharan.kino.core.media.TrackChoice
import me.sriharan.kino.core.media.TrackDesc
import me.sriharan.kino.core.media.TrackPart
import me.sriharan.kino.core.media.TrackRule
import me.sriharan.kino.core.media.TracksForEveryone
import me.sriharan.kino.ui.screen.MediaActions
import me.sriharan.kino.ui.screen.MediaSheet
import me.sriharan.kino.ui.screen.MediaSheetContent
import me.sriharan.kino.ui.screen.MediaUiState
import me.sriharan.kino.ui.screen.TracksUiState
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Tracks for everyone in the Audio and Subtitles sheets (C-12.17, C-12.19; docs §13.8): what a viewer sees with a
 * default and a lock, what a holder of `tracks.control` sees and sets, and that locked tracks can't be picked.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1500dp-xxhdpi")
class TracksForEveryoneUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val jpn = TrackDesc(1, "jpn", "Japanese", "aac", 2)
    private val eng = TrackDesc(2, "eng", "English", "ac3", 6)
    private val com = TrackDesc(3, "eng", "Commentary", "aac", 2)
    private val full = TrackDesc(1, "eng", "Full", "subrip", forced = false)
    private val signs = TrackDesc(2, "eng", "Signs & Songs", "ass", forced = true)
    private val audio = listOf(jpn, eng, com)
    private val subs = listOf(full, signs)
    private fun t(d: TrackDesc) = TrackChoice.Track(d)

    private val audioRule = TrackRule(t(eng), listOf(t(eng), t(com)), 7, "Asha")
    private val subRule = TrackRule(t(full), listOf(t(full), t(signs), TrackChoice.Off), 8, "Asha")

    private fun tracks(holder: Boolean, feature: Boolean = true) = TracksUiState(
        audio = TracksForEveryone.view(TrackPart.Audio, audioRule, audio, holder),
        subtitle = TracksForEveryone.view(TrackPart.Subtitle, subRule, subs, holder),
        canSet = holder && feature,
        audioTracks = audio.map { it.index to it },
        subTracks = subs.map { it.index to it },
        audioRule = audioRule,
        subRule = subRule,
    )

    private fun media(holder: Boolean) = MediaUiState(
        available = true, loaded = true,
        audioTracks = listOf(
            MediaTrack(1, "audio", "Japanese · JPN · aac · 2 ch", selected = false),
            MediaTrack(2, "audio", "English · ENG · ac3 · 6 ch", selected = true),
            MediaTrack(3, "audio", "Commentary · ENG · aac · 2 ch", selected = false),
        ),
        subOptions = listOf(
            SubOption(SubChoice.Off, "Off"),
            SubOption(SubChoice.Embedded(1), "In the file: Full · ENG · subrip"),
            SubOption(SubChoice.Embedded(2), "In the file: Signs & Songs · ENG · ass"),
            SubOption(SubChoice.Shared("s1"), "Shared by Cleo: film.en.srt"),
        ),
        subShown = SubChoice.Embedded(1),
        tracksForEveryone = tracks(holder),
    )

    private var picked = mutableListOf<Int>()
    private var sets = mutableListOf<Triple<TrackPart, TrackChoice?, List<TrackChoice>?>>()

    private fun show(sheet: MediaSheet, m: MediaUiState) {
        val actions = MediaActions(selectAudio = { picked += it }, setTracks = { p, d, a -> sets += Triple(p, d, a) })
        compose.setContent {
            KinoTheme(dark = true) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) { androidx.compose.foundation.layout.Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 24.dp)) { MediaSheetContent(sheet, m, actions) } }
            }
        }
        compose.waitForIdle()
    }

    @Test fun aViewerSeesTheDefaultAndCantPickOutsideTheLock() {
        show(MediaSheet.Audio, media(holder = false))
        compose.onNodeWithText("For everyone: English · ENG · ac3 · 6 ch (chosen by Asha)").assertExists()
        compose.onNodeWithText("Viewers may choose: English · ENG · ac3 · 6 ch, Commentary · ENG · aac · 2 ch").assertExists()
        compose.onNodeWithText("Other tracks: locked by Asha").assertExists()
        compose.onNodeWithText("Japanese · JPN · aac · 2 ch").assertIsNotEnabled()
        compose.onNodeWithText("Japanese · JPN · aac · 2 ch").performClick()
        compose.onNodeWithText("Commentary · ENG · aac · 2 ch").performClick()
        assertEquals(listOf(3), picked)
        compose.onNodeWithText("For everyone").assertDoesNotExist() // no setter part without the permission
        compose.onRoot().captureRoboImage("build/screenshots/sheet-audio-for-everyone-viewer-dark.png")
    }

    @Test fun aSubtitleLockRulesOutFiles() {
        show(MediaSheet.Subtitles, media(holder = false))
        compose.onNodeWithText("Shared by Cleo: film.en.srt").assertIsNotEnabled()
        compose.onNodeWithText("Off").assertIsEnabled()
        compose.onNodeWithText("Load a file…").assertIsNotEnabled()
        compose.onRoot().captureRoboImage("build/screenshots/sheet-subtitles-for-everyone-viewer-dark.png")
    }

    @Test fun aHolderIsntHeldAndSetsIt() {
        show(MediaSheet.Audio, media(holder = true))
        compose.onNodeWithText("Locked for viewers").assertExists()
        // The list row (first), then the same track in the setter part's default and lock.
        compose.onAllNodesWithText("Japanese · JPN · aac · 2 ch")[0].assertIsEnabled()
        assertEquals(3, compose.onAllNodesWithText("Japanese · JPN · aac · 2 ch").fetchSemanticsNodes().size)
        compose.onRoot().captureRoboImage("build/screenshots/sheet-audio-for-everyone-holder-dark.png")
        // The part starts as set (English the default, English and Commentary allowed), so Apply is ready.
        compose.onNodeWithText("The default must be one of the tracks viewers may choose.").assertDoesNotExist()
        compose.onNodeWithText("Apply to everyone").performScrollTo().assertIsEnabled()
        // Japanese as the default isn't among the ticked tracks: Apply waits.
        compose.onAllNodesWithText("Japanese · JPN · aac · 2 ch")[1].performScrollTo().performClick()
        compose.onNodeWithText("The default must be one of the tracks viewers may choose.").assertExists()
        compose.onNodeWithText("Apply to everyone").assertIsNotEnabled()
        compose.onNodeWithText("Let everyone choose").performScrollTo().performClick()
        assertEquals(Triple(TrackPart.Audio, null, null), sets.single())
    }

    @Test fun applyingSendsTheDefaultAndTheLock() {
        show(MediaSheet.Subtitles, media(holder = true))
        compose.onNodeWithText("Apply to everyone").performScrollTo().performClick()
        assertEquals(Triple(TrackPart.Subtitle, t(full), listOf(t(full), t(signs), TrackChoice.Off)), sets.single())
        compose.onRoot().captureRoboImage("build/screenshots/sheet-subtitles-for-everyone-holder-dark.png")
    }

    @Test fun withoutTheFeatureThereIsNoSetterPart() {
        show(MediaSheet.Audio, media(holder = true).copy(tracksForEveryone = tracks(holder = true, feature = false)))
        compose.onNodeWithText("Apply to everyone").assertDoesNotExist()
    }
}
