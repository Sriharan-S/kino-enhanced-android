package me.sriharan.kino

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.ui.screen.ScreenController
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Open with Kino and Make it a screen on a device (docs §13.9, wiki Reference-Android-Design §11): Android offers Kino
 * for a video; a video opened with Kino while it runs plays alone at once (the alone player shows); creating a screen
 * then starts it with that file, at its position, without loading it again. Make it a screen needs the local theatre
 * (`-e kinoTheatre <url>`, as CI passes); the rest runs anywhere with the network.
 */
class OpenWithDeviceTest {
    @get:Rule(order = 0)
    val timeout = DeviceTimeout()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val theatre: String? = InstrumentationRegistry.getArguments().getString("kinoTheatre")?.takeIf { it.isNotBlank() }

    @After
    fun close() {
        val c = controller()
        compose.runOnUiThread {
            c.leaveNow()
            c.closeAlone()
        }
    }

    private fun controller(): ScreenController {
        var c: ScreenController? = null
        compose.runOnUiThread { c = ViewModelProvider(compose.activity)[ScreenController::class.java] }
        return c!!
    }

    /** The small public test video, downloaded once into the app's cache (a `file:` address, as a file manager gives). */
    private fun clip(): File {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(ctx.cacheDir, "open-with/Big Buck Bunny.mp4")
        if (file.length() > 0) return file
        file.parentFile?.mkdirs()
        OkHttpClient().newCall(Request.Builder().url(MP4).header("User-Agent", "Mozilla/5.0 (Linux; Android 15) KinoDeviceTest").build()).execute().use { r ->
            check(r.isSuccessful) { "the test video didn't download: ${r.code}" }
            val bytes = r.body.bytes()
            // An MP4 has "ftyp" at byte 4; anything else (a web page from the host) isn't the video.
            check(bytes.size > 8 && String(bytes, 4, 4, Charsets.US_ASCII) == "ftyp") { "the download isn't an MP4 (${r.header("Content-Type")}, ${bytes.size} bytes)" }
            file.writeBytes(bytes)
        }
        return file
    }

    /** Open with delivers the intent to the running Kino (singleTask, onNewIntent); the test hands it over the same way. */
    private fun openWithKino(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        compose.runOnUiThread { compose.activity.receive(intent) }
        compose.waitForIdle()
    }

    private fun waitUntil(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            if (done()) return
            Thread.sleep(200)
        }
        val c = controller()
        val why = "solo=${c.solo.value} position=${c.player.positionFlow.value} paused=${c.player.pausedFlow.value} error=${c.player.errorFlow.value} " +
            "controller=${System.identityHashCode(c)} session=${c.session.value?.currentItem?.value?.name} notices=${c.notices.value.joinToString { it.text }} log: " +
            runCatching { AppLog.runTail(25).joinToString(" / ") }.getOrDefault("?")
        android.util.Log.e("KinoDeviceTest", "$what: not within $ms ms; $why")
        throw AssertionError("$what: not within $ms ms; $why")
    }

    /** Android lists Kino among the apps that open a video (the manifest's filters, §13.9 Registration). */
    @Test
    fun androidOffersKinoForVideos() {
        val pm = compose.activity.packageManager
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://media/external/video/media/1"), "video/mp4")
        assertTrue(pm.queryIntentActivities(view, 0).any { it.activityInfo.packageName == compose.activity.packageName })
        val link = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.com/film.mkv"), "video/x-matroska")
        assertTrue(pm.queryIntentActivities(link, 0).any { it.activityInfo.packageName == compose.activity.packageName })
    }

    /** A file opened with Kino plays alone at once: no question, the alone player with its title and Make it a screen. */
    @Test
    fun aFileOpenedWithKinoPlaysAloneAtOnce() {
        compose.waitForIdle()
        val file = clip()
        openWithKino(Uri.fromFile(file))
        val c = controller()
        waitUntil("it plays alone", 30_000) { c.solo.value?.shown == true && (c.player.positionFlow.value ?: 0.0) > 0.5 }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Playing alone")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Make it a screen") or hasContentDescription("More options")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("Big Buck Bunny.mp4", c.solo.value?.title)
    }

    /** Make it a screen: the screen starts with what played alone at its position, playing, and libmpv doesn't load it again. */
    @Test
    fun makeItAScreenCarriesOnWithoutReloading() {
        val url = theatre ?: return // needs the local theatre (CI)
        compose.waitForIdle()
        // A video link opened with Kino (a browser's link): it plays alone, then becomes the screen's first item.
        openWithKino(Uri.parse(MP4))
        val c = controller()
        waitUntil("the link plays alone", 30_000) { c.solo.value != null && (c.player.positionFlow.value ?: 0.0) > 1.0 }
        val loads = c.player.loadsFlow.value
        val before = c.player.positionFlow.value ?: 0.0
        runBlocking {
            withContext(Dispatchers.Main) {
                c.create(TheatreApi(url.toHttpUrl()), TheatreEntry("ci", "CI theatre", url), CreateScreenRequest("From alone", "public", null, hidden = true), "Phone")
            }
        }
        waitUntil("the screen starts with the link", 15_000) { c.session.value?.currentItem?.value?.kind == "url" }
        val s = c.session.value!!
        waitUntil("the screen plays it, where it was", 15_000) { s.engine.anchor?.isPlaying == true && (s.engine.anchor?.expectedAt(s.clock.theatreNowMs) ?: 0.0) >= before - 0.5 }
        assertEquals("loaded once: the same libmpv file carries on", loads, c.player.loadsFlow.value)
        assertTrue("not rewound", (c.player.positionFlow.value ?: 0.0) >= before - 0.5)
        assertTrue(c.solo.value == null)
    }

    private companion object {
        const val MP4 = "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4"
    }
}
