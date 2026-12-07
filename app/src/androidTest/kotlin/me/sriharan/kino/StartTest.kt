package me.sriharan.kino

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a device or emulator (CI): the app starts and shows its start page. */
@RunWith(AndroidJUnit4::class)
class StartTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun startPageShowsTheNameAndTagline() {
        compose.onNodeWithText("Kino").assertIsDisplayed()
        compose.onNodeWithText("Watch together, in sync.").assertIsDisplayed()
    }
}
