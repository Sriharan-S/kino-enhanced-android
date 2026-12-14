package me.sriharan.kino

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import me.sriharan.kino.ui.screen.ScreenController
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Open with Kino when Kino isn't running (docs §13.9): Android starts Kino with the video, and it plays alone at once,
 * although the file loads before the player's surface exists (0.6.0: libmpv starts without a picture output and gets one
 * when the surface attaches).
 */
class OpenWithColdStartTest {
    @get:Rule
    val timeout = DeviceTimeout()

    @Test
    fun aVideoOpenedWithKinoFromColdPlays() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(ctx.cacheDir, "open-with/Cold start.mp4")
        if (file.length() == 0L) {
            file.parentFile?.mkdirs()
            OkHttpClient().newCall(Request.Builder().url(MP4).header("User-Agent", "Mozilla/5.0 (Linux; Android 15) KinoDeviceTest").build()).execute().use { r ->
                check(r.isSuccessful) { "the test video didn't download: ${r.code}" }
                file.writeBytes(r.body.bytes())
            }
        }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(file), "video/mp4").setClass(ctx, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            var c: ScreenController? = null
            scenario.onActivity { c = ViewModelProvider(it)[ScreenController::class.java] }
            val until = System.currentTimeMillis() + 30_000
            while (System.currentTimeMillis() < until) {
                if (c!!.solo.value?.shown == true && (c!!.player.positionFlow.value ?: 0.0) > 0.5) break
                Thread.sleep(200)
            }
            val why = "solo=${c!!.solo.value} position=${c!!.player.positionFlow.value} error=${c!!.player.errorFlow.value} log: " +
                runCatching { AppLog.runTail(15).joinToString(" / ") }.getOrDefault("?")
            if ((c!!.player.positionFlow.value ?: 0.0) <= 0.5) android.util.Log.e("KinoDeviceTest", "cold start: $why")
            assertTrue("a video opened with Kino from cold plays: $why", (c!!.player.positionFlow.value ?: 0.0) > 0.5)
            scenario.onActivity { c!!.closeAlone() }
        }
    }

    private companion object {
        const val MP4 = "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4"
    }
}
