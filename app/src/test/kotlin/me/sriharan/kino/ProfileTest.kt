package me.sriharan.kino

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.sriharan.kino.core.chat.ChatRules
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.data.ChatPrefs
import me.sriharan.kino.data.LocalPrefs
import me.sriharan.kino.data.ProfileStore
import me.sriharan.kino.data.UpdatePrefs
import me.sriharan.kino.ui.lobby.LobbyActions
import me.sriharan.kino.ui.lobby.LobbyScreen
import me.sriharan.kino.ui.lobby.LobbyUiState
import me.sriharan.kino.ui.lobby.ProfileRow
import me.sriharan.kino.ui.lobby.ProfileCard
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Profiles (C-3.9, wiki Reference-Lobby-and-Screens §1): what is kept per profile, and the lobby's profile dialog. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
class ProfileTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun the_default_profile_until_another_is_chosen() {
        val store = ProfileStore(context)
        assertEquals(Profiles.DEFAULT, store.current)
        assertEquals(listOf(Profiles.DEFAULT), store.all)
        assertTrue(store.use(" Phone-2 "))
        assertEquals("phone-2", store.current)
        assertFalse(store.use("not a name"))
        assertEquals("phone-2", store.current)
        assertTrue(store.use("default"))
        assertEquals(Profiles.DEFAULT, store.current)
        assertEquals(listOf(Profiles.DEFAULT, "phone-2"), store.all)
    }

    @Test
    fun names_screens_and_chat_choices_are_per_profile_but_updates_are_shared() {
        val a = LocalPrefs(context)
        val b = LocalPrefs(context, "2")
        a.displayName = "Sam"
        a.rememberScreen("screen-1")
        assertNull(b.displayName)
        assertFalse(b.isMember("screen-1"))
        b.displayName = "Sam's tablet"
        assertEquals("Sam", LocalPrefs(context).displayName)
        // The default profile keeps the file Kino used before profiles (no one becomes a new viewer by updating).
        assertEquals("Sam", context.getSharedPreferences("kino", 0).getString("displayName", null))
        assertEquals("Sam's tablet", context.getSharedPreferences("kino.2", 0).getString("displayName", null))

        ChatPrefs(context).apply { quiet.set("s", "v1", ChatRules.HIDE, 1L); saveQuiet() }
        assertTrue(ChatPrefs(context).quiet.hidden("s", "v1"))
        assertEquals(0, ChatPrefs(context, "2").quiet.screenCount)

        UpdatePrefs(context).skippedVersion = "0.9.0"
        assertEquals("0.9.0", context.getSharedPreferences("kino", 0).getString("skippedVersion", null))
    }

    private val lobby = LobbyUiState(name = "Sam", profile = "2", profiles = listOf(Profiles.DEFAULT, "2", "tablet"))
    private val actions = LobbyActions({}, {}, {}, {}, {}, {}, {}, {}, {})

    /** Another profile than the default is named next to "Kino", as Windows' window title. */
    @Test
    fun lobbyNamesTheProfile() {
        compose.setContent { KinoTheme(dark = true) { LobbyScreen(lobby, actions) } }
        compose.onNodeWithText("2").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/lobby-profile-dark.png")
    }

    @Test
    fun nameDialogShowsTheProfile() {
        compose.setContent { KinoTheme(dark = true) { Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) { Box(Modifier.padding(24.dp)) { ProfileRow("2") {} } } } }
        compose.onNodeWithText("Switch…").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/name-dialog-profile-dark.png")
    }

    @Test
    fun profileDialog() {
        var switched: String? = null
        compose.setContent { KinoTheme(dark = true) { ProfileCard("2", lobby.profiles, onSwitch = { switched = it }, onDismiss = {}) } }
        compose.onNodeWithText("Switch").assertIsNotEnabled() // the one in use
        compose.onRoot().captureRoboImage("build/screenshots/profile-dialog-dark.png")
        compose.onNodeWithText("Default").performClick()
        compose.onNodeWithText("Switch").performClick()
        assertEquals(Profiles.DEFAULT, switched)
    }

    @Test
    fun aBadNameCantBeUsed() {
        compose.setContent { KinoTheme(dark = true) { ProfileCard(Profiles.DEFAULT, listOf(Profiles.DEFAULT), onSwitch = {}, onDismiss = {}) } }
        compose.onNode(hasSetTextAction()).performTextInput("bad name")
        compose.onNodeWithText("Switch").assertIsNotEnabled()
        compose.onRoot().captureRoboImage("build/screenshots/profile-dialog-bad-name-dark.png")
    }

    @Test
    fun aNewProfileIsTyped() {
        var switched: String? = null
        compose.setContent { KinoTheme(dark = true) { ProfileCard(Profiles.DEFAULT, listOf(Profiles.DEFAULT), onSwitch = { switched = it }, onDismiss = {}) } }
        compose.onNode(hasSetTextAction()).performTextInput("Tablet")
        compose.onNodeWithText("Switch").performClick()
        assertEquals("tablet", switched)
    }
}
