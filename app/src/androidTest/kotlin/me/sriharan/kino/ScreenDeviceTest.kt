package me.sriharan.kino

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.identity.DeviceIdentity
import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreNetwork
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.core.sync.Playback
import me.sriharan.kino.ui.screen.ScreenController
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The screen on a device against a real theatre (roadmap C-0.2's device tests; CI starts a local theatre and passes its
 * address as the instrumentation argument `kinoTheatre`, http://10.0.2.2:8787 from the emulator). The app creates a
 * screen; a second viewer, a [ScreenSession] in this test, joins it; then the app's own UI is driven: the viewer count,
 * chat from the other viewer, Add a link…, and Play reaching the other viewer through the theatre.
 * Without the argument the test is skipped, not passed.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class ScreenDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val url: String? = InstrumentationRegistry.getArguments().getString("kinoTheatre")?.takeIf { it.isNotBlank() }
    private var guest: ScreenSession? = null

    @Before
    fun theatre() = assumeTrue("Pass -e kinoTheatre <url> (CI: a local theatre) to run the device screen test.", url != null)

    @After
    fun close() {
        runBlocking { guest?.close() }
        val controller = controller()
        compose.runOnUiThread { controller.leaveNow() }
    }

    /** The app's ScreenController (the lobby made it), looked up on the main thread. */
    private fun controller(): ScreenController {
        var c: ScreenController? = null
        compose.runOnUiThread { c = ViewModelProvider(compose.activity)[ScreenController::class.java] }
        return c!!
    }

    /** The other viewer's player: nothing loaded (it only follows the theatre's messages). */
    private class NoPlayer : Playback {
        override val position: Double? = null
        override val mediaDuration: Double? = null
        override val isPaused = true
        override val isBuffering = false
        override fun setPaused(paused: Boolean) = Unit
        override fun seek(seconds: Double) = Unit
        override fun setSpeed(speed: Double) = Unit
    }

    /** Runs one UI step; if it fails, the failure and the log say what the app showed. */
    private fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            val tree = runCatching { compose.onAllNodes(androidx.compose.ui.test.isRoot()).printToString(maxDepth = 40) }.getOrDefault("?")
            android.util.Log.e("KinoDeviceTest", "Step \"$name\" failed: $e\n$tree")
            throw AssertionError("Step \"$name\" failed: ${e.message}", e)
        }
    }

    /** Waits for [text]; on a timeout the failure says what the app showed instead (and logs it as KinoDeviceTest). */
    private fun waitForText(text: String, ms: Long = 15_000) {
        try {
            compose.waitUntil(ms) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            val notice = runCatching { controller().notices.value.joinToString(" | ") { it.text } }.getOrNull()
            val tree = runCatching { compose.onAllNodes(androidx.compose.ui.test.isRoot()).printToString(maxDepth = 40) }.getOrDefault("?")
            android.util.Log.e("KinoDeviceTest", "No \"$text\" after $ms ms. Notice: $notice\n$tree")
            throw AssertionError("No \"$text\" after $ms ms. Notice: $notice", e)
        }
    }

    /** Waits for a node named [text] (the redesign's tabs read "Viewers, 2"). */
    private fun waitForDescription(text: String, ms: Long = 15_000) {
        try {
            compose.waitUntil(ms) { compose.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            val tree = runCatching { compose.onAllNodes(androidx.compose.ui.test.isRoot()).printToString(maxDepth = 40) }.getOrDefault("?")
            android.util.Log.e("KinoDeviceTest", "No \"$text\" after $ms ms.\n$tree")
            throw AssertionError("No \"$text\" after $ms ms", e)
        }
    }

    @Test
    fun a_screen_with_another_viewer() {
        val app = compose.activity.application as KinoApplication
        val api = TheatreApi(url!!.toHttpUrl())
        val entry = TheatreEntry("ci", "CI theatre", url)
        compose.waitForIdle() // the lobby is composed, so its ScreenController exists
        val controller = controller()

        // The app creates a hidden screen, as Create a screen does.
        runBlocking {
            withContext(Dispatchers.Main) {
                controller.create(api, entry, CreateScreenRequest("Device test", "public", null, hidden = true), "Phone")
            }
        }
        waitForText("Device test")
        val code = controller.session.value!!.code.value

        // A second viewer joins through the theatre.
        val other = runBlocking {
            val (found, _) = TheatreNetwork(listOf(entry)).resolve(code)
            assertNotNull(found)
            val identity = DeviceIdentity.loadOrCreate(File(app.cacheDir, "device-test-guest"))
            ScreenSession.joinResolved(found!!.api, identity, NoPlayer(), found.screen, "Guest", null)
        }
        guest = other
        waitForDescription("Viewers, 2")

        // Their chat reaches the app's Chat tab.
        runBlocking { other.sendChat("Hello from the guest") }
        step("open the Chat tab") { compose.onNode(hasContentDescription("Chat") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick) }
        waitForText("Hello from the guest")

        // Add a link… from the Playlist tab: with nothing playing it plays at once, for both.
        step("open the Playlist tab") { compose.onNode(hasContentDescription("Playlist", substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick) }
        // The empty video and the Playlist tab both offer it; either opens the same dialog.
        step("open Add a link") { compose.onAllNodesWithText("Add a link…").onFirst().performSemanticsAction(SemanticsActions.OnClick) }
        step("type the link") { compose.onNodeWithTag("addLinkText").performTextInput("http://10.0.2.2:8787/clip.mp4") }
        step("press Add") { compose.onNodeWithTag("addLinkAdd").performSemanticsAction(SemanticsActions.OnClick) }
        waitForText("clip.mp4")
        runBlocking { withTimeout(15_000) { while (other.currentItem.value?.name != "clip.mp4") kotlinx.coroutines.delay(100) } }
        assertEquals("url", other.currentItem.value?.kind)

        // Play on the phone: the theatre's anchor reaches the other viewer as playing.
        step("press Play") { compose.onNode(hasContentDescription("Play")).performSemanticsAction(SemanticsActions.OnClick) }
        runBlocking { withTimeout(15_000) { while (other.engine.anchor?.isPlaying != true) kotlinx.coroutines.delay(100) } }
    }

    /** Waits up to [ms] for [done]; on a timeout the failure carries [why] and the log the app's Diag lines. */
    private fun waitFor(what: String, ms: Long, why: () -> String?, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            if (done()) return
            why()?.let { fail(what, it) }
            Thread.sleep(200)
        }
        fail(what, "timed out after $ms ms")
    }

    private fun fail(what: String, reason: String): Nothing {
        val diag = me.sriharan.kino.core.Diag.text(listOf("device test: $what"))
        android.util.Log.e("KinoDeviceTest", "$what: $reason\n$diag")
        throw AssertionError("$what: $reason")
    }

    /**
     * Online links play (owner report, 2026-12-08: links didn't play on a phone): a direct https MP4 through libmpv (it
     * needs the CA bundle), then a YouTube item through the WebView player page: the link loads and plays within 30 s;
     * the YouTube item gets ready (cued) within 30 s, then plays or says why it can't.
     */
    @Test
    fun online_links_play() {
        val api = TheatreApi(url!!.toHttpUrl())
        val entry = TheatreEntry("ci", "CI theatre", url)
        compose.waitForIdle()
        val controller = controller()
        runBlocking {
            withContext(Dispatchers.Main) {
                controller.create(api, entry, CreateScreenRequest("Links test", "public", null, hidden = true), "Phone")
            }
        }
        waitForText("Links test")
        val s = controller.session.value!!

        // A direct https link (libmpv).
        runBlocking { s.loadUrl(MP4, "Big_Buck_Bunny_360_10s_1MB.mp4", null) }
        waitFor("the https link loads", 30_000, { controller.player.errorFlow.value }) {
            val item = s.currentItem.value
            item?.kind == "url" && s.engine.loadedItemId == item.id
        }
        runBlocking { s.play() }
        waitFor("the https link plays", 30_000, { controller.player.errorFlow.value }) { (controller.player.positionFlow.value ?: 0.0) > 1.0 }

        // A YouTube item (0.5.0): played natively in libmpv (NewPipe Extractor), or in YouTube's player (the WebView on
        // kino.sriharan.me/yt) after the fallback. YouTube often refuses cloud machines (CI's emulator): then the item
        // plays, or says why it can't (the fallback's error), and holds nothing up, as the web's browser test.
        runBlocking { s.loadYouTube(me.sriharan.kino.core.media.YouTube.watchUrl(YT_ID), "Big Buck Bunny") }
        runBlocking { s.play() }
        val until = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < until) {
            val item = s.currentItem.value
            val native = item?.isYouTube == true && !controller.youTubeActive.value && s.engine.loadedItemId == item.id
            if (native && (controller.player.positionFlow.value ?: 0.0) > 1.0) {
                android.util.Log.i("KinoDeviceTest", "YouTube played natively")
                return
            }
            if (controller.youTubeActive.value && (controller.youtube.positionFlow.value ?: 0.0) > 1.0) return
            controller.youtube.errorFlow.value?.let {
                android.util.Log.w("KinoDeviceTest", "YouTube didn't play here, and said why: $it")
                return
            }
            Thread.sleep(200)
        }
        fail("the YouTube item plays or says why it can't", "neither within 60 s")
    }

    private companion object {
        /** A small, long-lived public test file over https. */
        const val MP4 = "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4"

        /** Big Buck Bunny on the Blender channel (embeddable; the web's browser test uses it too). */
        const val YT_ID = "aqz-KE-bpKQ"
    }
}
