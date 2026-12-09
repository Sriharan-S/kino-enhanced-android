package me.sriharan.kino

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import me.sriharan.kino.core.protocol.CoHostInfo
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ReadyCheck
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.core.protocol.ScreenInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.screen.OverridesContent
import me.sriharan.kino.ui.screen.PeopleActions
import me.sriharan.kino.ui.screen.PlaylistItemSheet
import me.sriharan.kino.ui.screen.RoleEdit
import me.sriharan.kino.ui.screen.RolesContent
import me.sriharan.kino.ui.screen.ScreenActions
import me.sriharan.kino.ui.screen.ScreenUi
import me.sriharan.kino.ui.screen.ScreenUiState
import me.sriharan.kino.ui.screen.SettingsContent
import me.sriharan.kino.ui.screen.ViewerActionsSheet
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The people pages with sample data (as [ScreenshotTest]): viewers, the per-viewer sheet, roles, settings, banners. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PeopleScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val all = Permissions.catalogue.map { it.key }
    private val roles = listOf(
        Role("cohost", "Co-host", "#e8a33d", 900, all, builtin = true),
        Role("viewer", "Viewer", null, 0, listOf("chat.send", "chat.gif", "chat.react"), builtin = true),
        Role("r1", "Moderator", "#3dae5b", 50, listOf("viewers.mute", "viewers.kick", "roles.assign")),
        Role("r2", "DJ", "#3d8be8", 20, listOf("playlist.add", "playlist.reorder")),
        Role("r3", "Regular", null, 5, emptyList()),
    )
    private val host = ViewerInfo("v1", "Asha", "windows", isHost = true, rtt = 42.0, permissions = all)
    private val viewers = listOf(
        host,
        ViewerInfo("v3", "Lee", "web", rtt = 130.0, status = "catching", coHost = 1, permissions = all),
        ViewerInfo("v4", "Kim", "android", rtt = 61.0, roles = listOf("r1", "r2"), permissions = listOf("viewers.mute", "viewers.kick", "roles.assign", "playlist.add")),
        ViewerInfo("v5", "Ben", "linux", rtt = 300.0, status = "buffering", muted = true, roles = listOf("r2"), allow = listOf("playback.seek"), deny = listOf("chat.gif")),
        ViewerInfo("v6", "Zoe", "web", connected = false),
        ViewerInfo("v7", "Max", null, rtt = null, status = "nofile"),
    )
    private val screen = ScreenInfo("7K3QXM", "Movie night", "public", 10, bufferingPolicy = "wait")
    private val ep1 = Item("i1", "local", "The Show S01E01.mkv", 1425.0)
    private val ep2 = Item("i2", "local", "The Show S01E02.mkv", 1398.0)
    private val ep3 = Item("i3", "url", "Trailer", 151.0, "https://example.com/trailer.mp4")

    private val asHost = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM",
        item = ep1, playlist = listOf(ep1, ep2, ep3), mapping = emptyMap(),
        viewers = viewers, selfId = "v1", chat = emptyList(),
        position = 754.0, duration = 1425.0, playing = true, zone = SyncZone.InSync, pingMs = 42.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null,
        roles = roles, coHosts = listOf(CoHostInfo("v3", "Lee"), CoHostInfo("v9", "Ravi")), screen = screen,
    )

    /** Kim: a Moderator (rank 50) who may mute, kick and assign roles below her. */
    private val asModerator = asHost.copy(selfId = "v4")

    /** Ben: a plain viewer, no permission to change anything. */
    private val asViewer = asHost.copy(selfId = "v5")

    private val actions = ScreenActions({}, {}, {}, {}, {}, {}, {}, {}, {})

    private fun shot(name: String, dark: Boolean = true, content: @Composable () -> Unit) {
        compose.setContent { KinoTheme(dark = dark) { content() } }
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun viewersAsHost() = shot("people-viewers-host-dark") { ScreenUi(asHost, actions, 0) {} }

    /** C-10.3: each viewer's platform as an icon before the name, named for TalkBack as the web does. */
    @Test fun deviceIcons() {
        compose.setContent { KinoTheme(dark = true) { ScreenUi(asHost, actions, 0) {} } }
        for (name in listOf("Windows", "Web browser", "Android", "Linux")) {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(name)).fetchSemanticsNodes().let { org.junit.Assert.assertTrue(name, it.isNotEmpty()) }
        }
        compose.onRoot().captureRoboImage("build/screenshots/people-device-icons-dark.png")
    }

    @Test fun viewersAsHostLight() = shot("people-viewers-host-light", dark = false) { ScreenUi(asHost, actions, 0) {} }

    @Test fun viewersAsViewer() = shot("people-viewers-viewer-dark") { ScreenUi(asViewer, actions, 0) {} }

    @Test fun sheetHostOnViewer() = shot("people-sheet-host-dark") {
        ViewerActionsSheet(asHost, viewers[3], away = false, onDismiss = {}) {}
    }

    @Test fun sheetHostOnCoHost() = shot("people-sheet-cohost-dark") {
        ViewerActionsSheet(asHost.copy(coHosts = listOf(CoHostInfo("v9", "Ravi"), CoHostInfo("v3", "Lee"))), viewers[1], away = false, onDismiss = {}) {}
    }

    @Test fun sheetModerator() = shot("people-sheet-moderator-dark") {
        ViewerActionsSheet(asModerator, viewers[3], away = false, onDismiss = {}) {}
    }

    @Test fun sheetNothing() = shot("people-sheet-none-dark") {
        ViewerActionsSheet(asViewer, viewers[0], away = false, onDismiss = {}) {}
    }

    @Test fun rolesList() = shot("people-roles-dark") { RolesContent(asHost, PeopleActions(), {}, null) {} }

    @Test fun rolesListModerator() = shot("people-roles-moderator-dark") { RolesContent(asModerator.copy(viewers = viewers.map { if (it.id == "v4") it.copy(permissions = it.permissions + "roles.manage") else it }), PeopleActions(), {}, null) {} }

    @Config(qualifiers = "w411dp-h1600dp-xxhdpi")
    @Test fun roleEditor() = shot("people-role-editor-dark") { RolesContent(asHost, PeopleActions(), {}, RoleEdit("r2")) {} }

    @Test fun roleEditorNew() = shot("people-role-new-dark") { RolesContent(asHost, PeopleActions(), {}, RoleEdit(null)) {} }

    @Test fun roleEditorCoHost() = shot("people-role-cohost-dark") { RolesContent(asHost, PeopleActions(), {}, RoleEdit("cohost")) {} }

    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    @Test fun overrides() = shot("people-overrides-dark") { OverridesContent(asHost, "v5", PeopleActions(), {}) }

    @Config(qualifiers = "w411dp-h1200dp-xxhdpi")
    @Test fun settingsHost() = shot("people-settings-host-dark") {
        SettingsContent(asHost.copy(screen = screen.copy(visibility = "private", hidden = true)), PeopleActions(), {})
    }

    @Test fun settingsReadOnly() = shot("people-settings-viewer-dark") { SettingsContent(asViewer, PeopleActions(), {}) }

    @Test fun readyAndHold() = shot("people-banners-dark") {
        ScreenUi(
            asHost.copy(
                ready = ReadyCheck(3, "Asha", 30_000.0, mapOf("v1" to true, "v4" to true, "v5" to false)),
                hold = listOf("Ben"), theatreNowMs = 12_400.0, playing = false,
            ),
            actions, 0,
        ) {}
    }

    @Test fun readyAsViewer() = shot("people-ready-viewer-dark") {
        ScreenUi(asViewer.copy(ready = ReadyCheck(3, "Asha", 30_000.0, mapOf("v1" to true)), theatreNowMs = 4_000.0, canToggle = false), actions, 0) {}
    }

    @Test fun playlistRows() = shot("people-playlist-dark") { ScreenUi(asHost.copy(actionError = "You can only do that to viewers ranked below you."), actions, 1) {} }

    @Test fun playlistSheet() = shot("people-playlist-sheet-dark") { PlaylistItemSheet(asHost, ep2, actions) {} }
}
