package me.sriharan.kino

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a device or emulator (CI): the app opens on the lobby. */
@RunWith(AndroidJUnit4::class)
class StartTest {
    @get:Rule(order = 0)
    val timeout = DeviceTimeout()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun opensOnTheLobby() {
        // The 0.6.0 lobby: one Start card with Create a screen, the code and Join, and Watch alone.
        compose.onNodeWithText("Watch together, in sync").assertIsDisplayed()
        compose.onNodeWithText("Create a screen").assertIsDisplayed()
        compose.onNodeWithText("Join").assertIsDisplayed()
        compose.onNodeWithText("Watch alone").assertIsDisplayed()
    }
}
