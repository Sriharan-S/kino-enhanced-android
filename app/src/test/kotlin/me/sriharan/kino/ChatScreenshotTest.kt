package me.sriharan.kino

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import coil3.ImageLoader
import coil3.test.FakeImage
import coil3.test.FakeImageLoaderEngine
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import me.sriharan.kino.core.chat.ChatRules
import me.sriharan.kino.core.chat.GifResult
import me.sriharan.kino.core.media.LocalFile
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.Gif
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.protocol.Reaction
import me.sriharan.kino.core.protocol.ViewerInfo
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.ui.screen.ChatActions
import me.sriharan.kino.ui.screen.ChatPop
import me.sriharan.kino.ui.screen.ChatUiState
import me.sriharan.kino.ui.screen.FloatingReaction
import me.sriharan.kino.ui.screen.GifPickerState
import me.sriharan.kino.ui.screen.LocalGifLoader
import me.sriharan.kino.ui.screen.LocalKeyboardShown
import me.sriharan.kino.ui.screen.ScreenActions
import me.sriharan.kino.ui.screen.ScreenUi
import me.sriharan.kino.ui.screen.ScreenUiState
import me.sriharan.kino.ui.theme.KinoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import me.sriharan.kino.core.NoticeStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The chat (wiki Reference-Chat-and-Notices) rendered on the JVM, as [ScreenshotTest]: the Chat tab in its states, the
 * GIF picker, pop-ups and reactions over the video in portrait and fullscreen, and a message's mute/hide menu. GIFs come
 * from a fake image loader in flat colours, so nothing touches the network.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ChatScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val t0 = 1_765_220_400_000.0 // a fixed evening, so the times don't change between runs
    private val ep1 = Item("i1", "local", "The Show S01E01.mkv", 1425.0)
    private val gif = Gif("https://media2.giphy.com/media/abc/200.gif", 356, 200, "Popcorn GIF")

    private val messages = listOf(
        ChatMessage(1, t0, "system", text = "Sam joined"),
        ChatMessage(2, t0 + 20_000, "text", "v1", "Asha", "Starting in a minute"),
        ChatMessage(3, t0 + 40_000, "text", "v1", "Asha", "Grab your snacks"),
        ChatMessage(4, t0 + 60_000, "gif", "v3", "Lee", gif = gif),
        ChatMessage(5, t0 + 70_000, "text", "v2", "Sam", "Ready when you are"),
        ChatMessage(6, t0 + 90_000, "system", text = "Now playing: The Show S01E01.mkv"),
        ChatMessage(7, t0 + 400_000, "text", "v3", "Lee", "That opening was so good.\nWho picked this?"),
    )

    private val sample = ScreenUiState(
        screenName = "Movie night", theatreName = "Aurora", code = "7K3QXM",
        item = ep1, playlist = listOf(ep1), mapping = mapOf("i1" to LocalFile("content://a", 1425.2, "The Show S01E01.mkv")),
        viewers = listOf(
            ViewerInfo("v1", "Asha", "windows", isHost = true, rtt = 42.0),
            ViewerInfo("v2", "Sam", "android", rtt = 61.0),
            ViewerInfo("v3", "Lee", "web", rtt = 130.0, coHost = 1),
        ),
        selfId = "v2", chat = messages,
        position = 754.0, duration = 1425.2, playing = true, zone = SyncZone.InSync, pingMs = 61.0, reconnecting = false,
        canToggle = true, canSeek = true, canAdd = true, canChat = true, error = null,
    )

    private fun actions(chat: ChatActions = ChatActions(), toggleFullscreen: () -> Unit = {}) = ScreenActions(
        leave = {}, togglePlay = {}, seekTo = {}, seekBy = {}, openFiles = {}, pickFor = {}, playItem = {}, sendChat = {},
        dismissNotice = {}, toggleFullscreen = toggleFullscreen, chat = chat,
    )

    /** GIFs drawn as one flat colour, from a fake loader. */
    @Composable
    private fun FakeGifs(content: @Composable () -> Unit) {
        val context = LocalContext.current
        val engine = FakeImageLoaderEngine.Builder()
            .default(FakeImage(width = 356, height = 200, color = 0xFF5B7DB1.toInt()))
            .build()
        val loader = ImageLoader.Builder(context).components { add(engine) }.build()
        CompositionLocalProvider(LocalGifLoader provides loader, content = content)
    }

    private fun setScreen(state: ScreenUiState, tab: Int, dark: Boolean = true, actions: ScreenActions = actions(), keyboard: Boolean? = null) {
        compose.setContent {
            CompositionLocalProvider(LocalKeyboardShown provides keyboard) { KinoTheme(dark = dark) { FakeGifs { ScreenUi(state, actions, tab) {} } } }
        }
    }

    private fun shot(name: String, state: ScreenUiState, tab: Int = 2, dark: Boolean = true) {
        setScreen(state, tab, dark)
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    private fun chat(c: ChatUiState) = sample.copy(chatUi = c)

    @Test fun chatTab() = shot("chat-dark", sample)

    @Test fun chatTabLight() = shot("chat-light", sample, dark = false)

    @Test fun chatEmpty() = shot("chat-empty-dark", sample.copy(chat = emptyList()))

    @Test fun chatMuted() = shot("chat-muted-dark", chat(ChatUiState(muted = true)))

    @Test fun chatNotAllowed() = shot("chat-not-allowed-dark", chat(ChatUiState(canSend = false, canGif = false, canReact = false)))

    /** Lee hidden here: their two messages go, and the line offers to show them. */
    @Test fun chatHidden() = shot("chat-hidden-dark", chat(ChatUiState(quiet = mapOf("v3" to ChatRules.HIDE))))

    /** The viewers list's badges for people muted or hidden here. */
    @Test fun viewersQuiet() = shot("chat-viewers-quiet-dark", chat(ChatUiState(quiet = mapOf("v1" to ChatRules.MUTE, "v3" to ChatRules.HIDE))), tab = 0)

    @Test fun chatNoticeAndCounter() {
        setScreen(chat(ChatUiState(notice = "Slow down a little.")), tab = 2)
        compose.onNode(hasSetTextAction()).performTextInput("a".repeat(460))
        compose.onRoot().captureRoboImage("build/screenshots/chat-notice-counter-dark.png")
    }

    private val results = (1..6).map {
        GifResult("https://media.giphy.com/media/p$it/100w.gif", Gif("https://media.giphy.com/media/g$it/200.gif", 356, 200, "GIF $it"))
    }

    @Test fun gifPicker() = shot("chat-gif-picker-dark", chat(ChatUiState(gifs = GifPickerState(query = "popcorn", results = results))))

    /** A build without a GIPHY key: no GIF button; the message box keeps its place. */
    @Test fun noGifSearch() = shot("chat-no-gif-search-dark", chat(ChatUiState(gifSearch = false)))

    /** GIPHY refused the build's key: a failed search, not a form. */
    @Test fun gifUnavailable() = shot(
        "chat-gif-unavailable-dark",
        chat(ChatUiState(gifs = GifPickerState(message = "GIF search isn't available right now. You can paste a GIF link into the message box instead."))),
    )

    // ---- Over the video ----------------------------------------------------------------------

    private val overVideo = ChatUiState(
        unread = 3,
        pops = listOf(
            ChatPop(1, ChatMessage(10, t0, "text", "v1", "Asha", "Pause for a sec, the pizza is here! Back in two minutes, don't spoil it")),
            ChatPop(2, ChatMessage(11, t0, "gif", "v3", "Lee", gif = gif)),
            ChatPop(3, ChatMessage(12, t0, "text", "v3", "Lee", "ok")),
        ),
        reactions = listOf(
            FloatingReaction(20, Reaction("v1", "Asha", "😂"), 0.05f),
            FloatingReaction(21, Reaction("v3", "Lee", "🔥"), 0.5f),
            FloatingReaction(22, Reaction("v1", "Asha", "❤️"), 0.95f),
        ),
    )

    /** Reactions mid-rise (1 s in): the test clock is held so the frame-timed animation stops there. */
    private fun overlayShot(name: String, state: ScreenUiState, tab: Int) {
        compose.mainClock.autoAdvance = false
        setScreen(state, tab)
        compose.mainClock.advanceTimeBy(1000)
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun popupsPortrait() = overlayShot("chat-popups-dark", chat(overVideo), tab = 1)

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun popupsFullscreen() = overlayShot("chat-popups-fullscreen-dark", chat(overVideo).copy(fullscreen = true), tab = 2)

    /**
     * The attention glow on the video's edge at its first peak (0.4 s, the newest sender's colour), then gone after 2 s;
     * the bubbles have no outline (owner correction 2026-12-12, §7.3).
     */
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun popupsFullscreenGlow() {
        compose.mainClock.autoAdvance = false
        setScreen(chat(overVideo.copy(reactions = emptyList())).copy(fullscreen = true, playing = false), tab = 2)
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithTag("attention-glow").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-popups-fullscreen-glow-dark.png")
        compose.mainClock.advanceTimeBy(2000)
        compose.onNodeWithTag("attention-glow").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/chat-popups-fullscreen-after-glow-dark.png")
    }

    /** Windowed, never a glow. */
    @Test fun noGlowOutsideFullscreen() {
        compose.mainClock.autoAdvance = false
        setScreen(chat(overVideo.copy(reactions = emptyList())), tab = 1)
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithTag("attention-glow").assertDoesNotExist()
    }

    /** Bottom right, right-aligned, 16 dp from the video's right edge, newest at the bottom (owner request 2026-12-12). */
    @Test fun popupsSitAtTheBottomRight() {
        compose.mainClock.autoAdvance = false
        setScreen(chat(overVideo.copy(reactions = emptyList())), tab = 1)
        compose.mainClock.advanceTimeBy(100)
        val video = compose.onNodeWithTag("video").getBoundsInRoot()
        val newest = compose.onNodeWithContentDescription("Lee: ok").getBoundsInRoot()
        val oldest = compose.onNodeWithContentDescription("Asha: Pause for a sec, the pizza is here! Back in two minutes, don't spoil it").getBoundsInRoot()
        assertEquals(16f, (video.right - newest.right).value, 0.6f)
        assertEquals(16f, (video.bottom - newest.bottom).value, 0.6f)
        assertEquals(newest.right.value, oldest.right.value, 0.6f) // right-aligned
        assertTrue(oldest.bottom <= newest.top) // newest at the bottom
    }

    /** In fullscreen the notices stack above the pop-ups in the same corner and never overlap them. */
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun fullscreenNoticesGoBesideTallPopups() {
        compose.mainClock.autoAdvance = false
        val notices = listOf(NoticeStack.Notice(1, "Added 3; 1 already on the playlist.", sticky = false, shownAt = 0))
        setScreen(chat(overVideo.copy(reactions = emptyList(), pops = overVideo.pops.drop(1))).copy(fullscreen = true, playing = false, notices = notices), tab = 2)
        compose.mainClock.advanceTimeBy(400)
        val notice = compose.onNodeWithText("Added 3; 1 already on the playlist.").getBoundsInRoot()
        val topPop = compose.onNodeWithContentDescription("Lee sent a GIF").getBoundsInRoot()
        // The GIF leaves no room above in this low video: the notice goes left of the pop-ups, clear of them.
        assertTrue("$notice clear of $topPop", notice.bottom <= topPop.top || notice.right <= topPop.left)
        compose.onRoot().captureRoboImage("build/screenshots/chat-popups-fullscreen-notices-dark.png")
    }

    /** With text pop-ups only there is room: the notice sits above them, in the same corner. */
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun fullscreenNoticesStackAboveTextPopups() {
        compose.mainClock.autoAdvance = false
        val notices = listOf(NoticeStack.Notice(1, "Added 3; 1 already on the playlist.", sticky = false, shownAt = 0))
        setScreen(chat(overVideo.copy(reactions = emptyList(), pops = overVideo.pops.drop(2))).copy(fullscreen = true, playing = false, notices = notices), tab = 2)
        compose.mainClock.advanceTimeBy(400)
        val notice = compose.onNodeWithText("Added 3; 1 already on the playlist.").getBoundsInRoot()
        val pop = compose.onNodeWithContentDescription("Lee: ok").getBoundsInRoot()
        assertTrue("$notice above $pop", notice.bottom <= pop.top)
        compose.onRoot().captureRoboImage("build/screenshots/chat-popups-fullscreen-notices-above-dark.png")
    }

    // ---- Behaviour ------------------------------------------------------------------------------

    /** Tall enough that both messages stay on screen under the controls and the reaction bar. */
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    @Test fun longPressOpensTheMuteAndHideMenu() {
        val set = mutableListOf<Pair<String, String?>>()
        setScreen(chat(ChatUiState(quiet = mapOf("v1" to ChatRules.MUTE))), tab = 2, actions = actions(ChatActions(setQuiet = { id, q -> set += id to q })))
        compose.onNodeWithText("Grab your snacks").performTouchInput { longClick() }
        compose.waitForIdle()
        captureScreenRoboImage("build/screenshots/chat-message-menu-dark.png")
        compose.onNodeWithText("Hide their chat (only for you)").performClick()
        compose.onNodeWithText("Starting in a minute").performTouchInput { longClick() }
        compose.onNodeWithText("Mute chat pop-ups (only for you)").performClick() // already muted: undoes it
        assertEquals(listOf("v1" to ChatRules.HIDE, "v1" to null), set)
    }

    @Test fun tappingAPopupOpensTheChatAndALongPressMutes() {
        val calls = mutableListOf<String>()
        val chatActions = ChatActions(
            inView = { calls += "inView $it" },
            openChat = { calls += "openChat" },
            setQuiet = { id, q -> calls += "quiet $id $q" },
        )
        compose.mainClock.autoAdvance = false
        setScreen(chat(overVideo), tab = 1, actions = actions(chatActions))
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Asha: Pause for a sec, the pizza is here! Back in two minutes, don't spoil it").performTouchInput { longClick() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Mute pop-ups from Asha").performClick()
        compose.onNodeWithContentDescription("Lee: ok").performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals(listOf("inView false", "quiet v1 mute", "openChat", "inView true"), calls)
        compose.onNodeWithText("Ready when you are").assertExists() // the Chat tab is showing
    }

    /** A GIF pop-up is labelled by who sent it. */
    @Test fun aGifPopupSaysWhoSentIt() {
        compose.mainClock.autoAdvance = false
        setScreen(chat(overVideo), tab = 1)
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Lee sent a GIF").assertExists()
    }

    // ---- Typing, and the chat in fullscreen (owner report 2026-12-08) ----------------------------

    /**
     * The keyboard up on the Chat tab: the top line, controls and tabs make way, so the video, the newest messages and the
     * input fit above it. The display here is only as tall as what's left above a phone keyboard.
     */
    @Config(qualifiers = "w411dp-h520dp-xxhdpi")
    @Test fun typingKeepsTheVideoAndTheInput() {
        setScreen(sample, tab = 2, keyboard = true)
        compose.onNode(hasSetTextAction()).assertExists()
        compose.onNodeWithContentDescription("Viewers, 3").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/chat-typing-dark.png")
    }

    /** Without the keyboard the tabs stay. */
    @Config(qualifiers = "w411dp-h520dp-xxhdpi")
    @Test fun notTypingKeepsTheTabs() {
        setScreen(sample, tab = 2, keyboard = false)
        compose.onNodeWithContentDescription("Viewers, 3").assertExists()
    }

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun fullscreenChatPanel() {
        val calls = mutableListOf<String>()
        setScreen(chat(ChatUiState(unread = 2)).copy(fullscreen = true, playing = false), tab = 1, actions = actions(ChatActions(inView = { calls += "inView $it" })))
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Chat, 2 unread").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Ready when you are").assertExists()
        compose.onNodeWithContentDescription("Close the side panel").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-fullscreen-panel-dark.png")
        compose.onNodeWithContentDescription("Close the side panel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Ready when you are").assertDoesNotExist()
        assertEquals(listOf("inView false", "inView true", "inView false"), calls)
    }

    /**
     * Fullscreen's bottom bar: Viewers, Playlist and Chat left of picture and fullscreen (owner request 2026-12-09).
     * One opens the side panel on it, another switches it, the open one closes it; the chat counts as in view only on Chat.
     */
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun fullscreenPanelTabs() {
        val calls = mutableListOf<String>()
        setScreen(chat(ChatUiState(unread = 2)).copy(fullscreen = true, playing = false), tab = 2, actions = actions(ChatActions(inView = { calls += "inView $it" })))
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Viewers, 3").performClick()
        compose.waitForIdle()
        assertEquals(true, compose.onAllNodesWithText("Asha").fetchSemanticsNodes().isNotEmpty())
        compose.onRoot().captureRoboImage("build/screenshots/fullscreen-panel-viewers-dark.png")
        compose.onNodeWithContentDescription("Playlist, 1").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Asha").fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Chat, 2 unread").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Ready when you are").assertExists()
        compose.onNodeWithContentDescription("Close the side panel").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close the side panel").assertDoesNotExist()
        assertEquals(listOf("inView false", "inView true", "inView false"), calls)
    }

    /** The panel open on a narrow landscape phone: the controls beside it still fit (compact buttons). */
    @Config(qualifiers = "w740dp-h360dp-land-xxhdpi")
    @Test fun fullscreenPanelOnASmallPhone() {
        setScreen(sample.copy(fullscreen = true, playing = false), tab = 0)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Viewers, 3").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Exit fullscreen").assertIsDisplayed()
        compose.onNodeWithContentDescription("Picture").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/screenshots/fullscreen-panel-small-dark.png")
    }

    /** In fullscreen a pop-up opens the panel, and fullscreen stays. */
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun aPopupInFullscreenOpensThePanel() {
        var toggled = false
        setScreen(chat(overVideo).copy(fullscreen = true, playing = false), tab = 1, actions = actions(toggleFullscreen = { toggled = true }))
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Lee: ok").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close the side panel").assertExists()
        assertEquals(false, toggled)
    }
}
