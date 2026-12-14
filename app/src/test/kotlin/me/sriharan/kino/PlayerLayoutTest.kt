package me.sriharan.kino

import androidx.compose.ui.unit.Density
import me.sriharan.kino.ui.adaptive.BackStep
import me.sriharan.kino.ui.adaptive.PlayerLayout
import me.sriharan.kino.ui.adaptive.PlayerMode
import me.sriharan.kino.ui.adaptive.WidthClass
import me.sriharan.kino.ui.adaptive.WindowClass
import me.sriharan.kino.ui.app.AppDestination
import me.sriharan.kino.ui.player.PlayerGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The redesign's layout rules (wiki Reference-Android-Design §1, §2, §4): window classes, the player's mode per window,
 * the stacked video's height, where every slot goes, what Back does and where the app is.
 */
class PlayerLayoutTest {
    private val phone = WindowClass(411f, 891f)
    private val smallPhone = WindowClass(360f, 640f)
    private val phoneLandscape = WindowClass(915f, 412f, smallestWidthDp = 412f)
    private val smallLandscape = WindowClass(640f, 360f, smallestWidthDp = 360f)
    private val foldablePortrait = WindowClass(673f, 841f)
    private val tabletPortrait = WindowClass(800f, 1280f)
    private val tabletLandscape = WindowClass(1280f, 800f)
    private val tabletop = WindowClass(841f, 673f, tabletop = true, hingeTopDp = 330f)

    @Test fun windowClasses() {
        assertEquals(WidthClass.Compact, phone.width)
        assertEquals(WidthClass.Medium, smallLandscape.width)
        assertEquals(WidthClass.Expanded, phoneLandscape.width)
        assertEquals(WidthClass.Medium, tabletPortrait.width)
        assertTrue(smallLandscape.compactHeight && phoneLandscape.compactHeight)
        assertTrue(phone.isPhone && phoneLandscape.isPhone)
        assertFalse(tabletPortrait.isPhone || tabletLandscape.isPhone)
        // Bottom sheets only on a compact window held upright.
        assertFalse(phone.sideSheets || smallPhone.sideSheets)
        assertTrue(smallLandscape.sideSheets && tabletPortrait.sideSheets && tabletLandscape.sideSheets)
    }

    @Test fun playerModes() {
        assertEquals(PlayerMode.Stacked, PlayerLayout.mode(phone, fullscreen = false))
        assertEquals(PlayerMode.Stacked, PlayerLayout.mode(smallPhone, fullscreen = false))
        assertEquals(PlayerMode.Immersive, PlayerLayout.mode(phoneLandscape, fullscreen = false)) // turned without the button
        assertEquals(PlayerMode.Immersive, PlayerLayout.mode(smallLandscape, fullscreen = true))
        assertEquals(PlayerMode.Stacked, PlayerLayout.mode(foldablePortrait, fullscreen = false))
        assertEquals(PlayerMode.Stacked, PlayerLayout.mode(tabletPortrait, fullscreen = false))
        assertEquals(PlayerMode.Supporting, PlayerLayout.mode(tabletLandscape, fullscreen = false))
        assertEquals(PlayerMode.Immersive, PlayerLayout.mode(tabletLandscape, fullscreen = true))
        assertEquals(PlayerMode.Tabletop, PlayerLayout.mode(tabletop, fullscreen = false))
    }

    @Test fun stackedVideoKeepsItsShapeAndLeavesRoom() {
        assertEquals(411f * 9f / 16f, PlayerLayout.stackedVideoHeight(411f, 891f, null), 0.5f)
        // A 2.2:1 film is shorter, a wider one is held to 21:9; a portrait video is held to 4:3; never more than 45% of the height.
        assertEquals(411f / 2.2f, PlayerLayout.stackedVideoHeight(411f, 891f, 2.2), 0.5f)
        assertEquals(411f * 9f / 21f, PlayerLayout.stackedVideoHeight(411f, 891f, 2.76), 0.5f) // held to 21:9
        assertEquals(411f * 3f / 4f, PlayerLayout.stackedVideoHeight(411f, 891f, 9.0 / 16.0), 0.5f)
        assertEquals(1280f * 0.45f, PlayerLayout.stackedVideoHeight(800f, 1280f, 4.0 / 3.0), 0.5f)
    }

    @Test fun panesAndSideSheets() {
        assertEquals(360f, PlayerLayout.paneWidth(1000f))
        assertEquals(400f, PlayerLayout.paneWidth(1280f))
        assertEquals(256f, PlayerLayout.sidePanelWidth(640f)) // 40% of a small landscape phone
        assertEquals(360f, PlayerLayout.sidePanelWidth(915f))
    }

    private val density = Density(1f)
    private fun geometry(mode: PlayerMode, w: Int, h: Int, panel: Boolean = false, pane: Boolean = true, hinge: Int? = null) =
        PlayerGeometry.of(density, mode, w, h, null, panel, pane, hinge, bottomInsetPx = 0) { slot, _ ->
            when (slot) {
                PlayerGeometry.TOP -> 64
                PlayerGeometry.CONTROLS -> 80
                else -> 0
            }
        }

    @Test fun stackedGeometry() {
        val g = geometry(PlayerMode.Stacked, 411, 891)
        assertEquals(64, g.video.top)
        assertEquals(411, g.video.width)
        assertEquals(231, g.video.height) // 16:9
        assertEquals(g.video.bottom, g.controls.top)
        assertEquals(g.controls.bottom, g.pane.top)
        assertEquals(891, g.pane.bottom)
    }

    @Test fun immersiveGeometryPutsTheSideSheetBesideTheVideo() {
        val closed = geometry(PlayerMode.Immersive, 915, 412)
        assertEquals(915, closed.video.width)
        assertEquals(412, closed.video.height)
        assertEquals(412 - 80, closed.controls.top)
        assertEquals(0, closed.pane.width)
        val open = geometry(PlayerMode.Immersive, 915, 412, panel = true)
        assertEquals(915 - 360, open.video.width)
        assertEquals(915 - 360, open.pane.left)
        assertEquals(915 - 360, open.controls.width) // the bars stay over the video
    }

    @Test fun supportingGeometry() {
        val g = geometry(PlayerMode.Supporting, 1280, 800)
        assertEquals(1280 - 400, g.video.width)
        assertEquals(800 - 64 - 80, g.video.height)
        assertEquals(1280 - 400, g.pane.left)
        val hidden = geometry(PlayerMode.Supporting, 1280, 800, pane = false)
        assertEquals(1280, hidden.video.width)
        assertEquals(0, hidden.pane.width)
    }

    @Test fun tabletopPutsTheControlsBelowTheHinge() {
        val g = geometry(PlayerMode.Tabletop, 841, 673, hinge = 330)
        assertEquals(330, g.video.bottom)
        assertEquals(330, g.controls.top)
        assertEquals(410, g.pane.top)
    }

    @Test fun backOrder() {
        assertEquals(BackStep.ClosePanel, PlayerLayout.back(panelOpen = true, fullscreen = true, alone = false))
        assertEquals(BackStep.ExitFullscreen, PlayerLayout.back(panelOpen = false, fullscreen = true, alone = false))
        assertEquals(BackStep.ExitFullscreen, PlayerLayout.back(panelOpen = false, fullscreen = true, alone = true))
        assertEquals(BackStep.ShowLobby, PlayerLayout.back(panelOpen = false, fullscreen = false, alone = true))
        assertEquals(BackStep.Leave, PlayerLayout.back(panelOpen = false, fullscreen = false, alone = false))
    }

    @Test fun whereTheAppIs() {
        assertEquals(AppDestination.Lobby, AppDestination.of(inScreen = false, aloneShown = false))
        assertEquals(AppDestination.Player, AppDestination.of(inScreen = true, aloneShown = false))
        assertEquals(AppDestination.Player, AppDestination.of(inScreen = false, aloneShown = true))
    }
}
