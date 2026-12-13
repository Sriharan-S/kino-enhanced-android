package me.sriharan.kino

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.robolectric.RuntimeEnvironment
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.chat.EmojiCatalog
import me.sriharan.kino.core.chat.Reactions
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.sync.Playback
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.data.ChatPrefs
import me.sriharan.kino.ui.screen.ChatActions
import me.sriharan.kino.ui.screen.ChatModel
import me.sriharan.kino.ui.screen.ChatUiState
import me.sriharan.kino.ui.screen.EmojiPickerState
import me.sriharan.kino.ui.screen.ScreenActions
import me.sriharan.kino.ui.screen.ScreenUi
import me.sriharan.kino.ui.screen.ScreenUiState
import me.sriharan.kino.ui.theme.KinoTheme
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Any emoji as a reaction (wiki Reference-Chat-and-Notices §6, feature `react.emoji`): the quick bar with More
 * reactions, the emoji picker (categories, a search, no match, a skin tone), and the chat model: a pick is sent,
 * counted and moves into the quick bar; the pickers close when the chat goes out of view.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ReactionsTest {
    @get:Rule
    val compose = createComposeRule()

    private val ep1 = Item("i1", "local", "The Show S01E01.mkv", 1425.0)
    private val sample = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM",
        item = ep1, playlist = listOf(ep1), mapping = emptyMap(), viewers = emptyList(), selfId = "v2", chat = emptyList(),
        position = 754.0, duration = 1425.2, playing = true, zone = SyncZone.InSync, pingMs = 61.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null,
    )

    private fun show(c: ChatUiState, chat: ChatActions = ChatActions()) {
        val actions = ScreenActions(
            leave = {}, togglePlay = {}, seekTo = {}, seekBy = {}, openFiles = {}, pickFor = {}, playItem = {}, sendChat = {},
            dismissNotice = {}, chat = chat,
        )
        compose.setContent { KinoTheme(dark = true) { ScreenUi(sample.copy(chatUi = c), actions, 2) {} } }
        compose.waitForIdle()
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/screenshots/$name.png")

    private val catalog by lazy { EmojiCatalog.builtIn }

    // ---- Screens ------------------------------------------------------------------------------

    @Test fun quickBarWithMore() {
        var opened = 0
        show(ChatUiState(anyEmoji = true, quickBar = listOf("🦄", "🍕", "👍", "❤️", "😂", "😮", "😢", "🔥")), ChatActions(openEmoji = { opened++ }))
        compose.onNodeWithContentDescription("React 🦄").assertExists()
        shot("reactions-quick-bar-dark")
        compose.onNodeWithContentDescription("More reactions").performClick()
        assertEquals(1, opened)
    }

    @Test fun noMoreWithoutTheFeature() {
        show(ChatUiState(anyEmoji = false))
        compose.onNodeWithContentDescription("More reactions").assertDoesNotExist()
        compose.onNodeWithContentDescription("React 👍").assertExists()
    }

    @Test fun pickerCategories() {
        show(ChatUiState(anyEmoji = true, emoji = EmojiPickerState(catalog)))
        compose.onNodeWithContentDescription("Smileys & Emotion").assertExists()
        compose.onNodeWithContentDescription("Flags").assertExists()
        shot("reactions-picker-dark")
    }

    @Test fun pickerSearchWithATone() {
        val picked = mutableListOf<String>()
        show(ChatUiState(anyEmoji = true, emoji = EmojiPickerState(catalog, query = "thumbs", tone = 3)), ChatActions(pickEmoji = { picked += it }))
        shot("reactions-picker-search-tone-dark")
        compose.onNodeWithContentDescription("thumbs up").performClick()
        assertEquals(listOf("👍🏽"), picked)
    }

    @Test fun pickerNoMatch() {
        show(ChatUiState(anyEmoji = true, emoji = EmojiPickerState(catalog, query = "zzqqx")))
        compose.onNodeWithText("No emoji called “zzqqx”.").assertExists()
        shot("reactions-picker-no-match-dark")
    }

    @Test fun pickerLoading() {
        show(ChatUiState(anyEmoji = true, emoji = EmojiPickerState(null)))
        compose.onNodeWithText("Loading…").assertExists()
    }

    // ---- The chat model -------------------------------------------------------------------------

    private object Still : Playback {
        override val position: Double? = null
        override val mediaDuration: Double? = null
        override val isPaused = true
        override val isBuffering = false
        override fun setPaused(paused: Boolean) = Unit
        override fun seek(seconds: Double) = Unit
        override fun setSpeed(speed: Double) = Unit
    }

    @Test fun aPickIsSentCountedAndJoinsTheBar() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val sent = mutableListOf<String>()
        val features = MutableStateFlow(listOf(Reactions.FEATURE))
        val s = ScreenSession(Still)
        val model = ChatModel(
            s, ChatPrefs(context, "emoji-test"), OkHttpClient(), scope, giphyKey = null,
            readEmoji = { catalog }, features = features, sendReaction = { sent += it },
        )
        val runner = scope.launch { model.run() }
        assertEquals(Reactions.LEGACY, model.state.value.quickBar)
        model.actions.openEmoji()
        assertNotNull(model.state.value.emoji?.catalog)
        model.actions.pickEmoji("🦄")
        model.actions.pickEmoji("🦄")
        assertEquals(listOf("🦄", "🦄"), sent)
        assertNull(model.state.value.emoji) // closed
        assertEquals("🦄", model.state.value.quickBar.first())
        assertEquals(8, model.state.value.quickBar.size)
        // A quick-bar click counts but doesn't reorder the bar until the next pick.
        repeat(3) { model.actions.react("🔥") }
        assertEquals("🦄", model.state.value.quickBar.first())
        // Kept for the profile: a new screen starts with it.
        assertEquals(3, ChatPrefs(context, "emoji-test").reactionUses["🔥"]?.count)
        // The pickers close when the chat goes out of view (the panel or tab closing).
        model.actions.openEmoji()
        model.actions.inView(false)
        assertNull(model.state.value.emoji)
        model.actions.openGifs()
        assertNotNull(model.state.value.gifs)
        model.actions.inView(false)
        assertNull(model.state.value.gifs)
        // A theatre without react.emoji: only the legacy eight count, and no picker.
        features.value = emptyList()
        assertEquals("🔥", model.state.value.quickBar.first())
        model.actions.openEmoji()
        assertNull(model.state.value.emoji)
        runner.cancel()
        s.close()
        scope.cancel()
        Unit
    }

}
