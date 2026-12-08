package me.sriharan.kino

import me.sriharan.kino.player.YouTubePlayer
import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeUserAgentTest {
    @Test
    fun the_webviews_marks_are_taken_out() {
        val webView = "Mozilla/5.0 (Linux; Android 15; Pixel 8; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/142.0.7444.0 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.7444.0 Mobile Safari/537.36",
            YouTubePlayer.browserUserAgent(webView),
        )
        val browser = "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.7444.0 Mobile Safari/537.36"
        assertEquals(browser, YouTubePlayer.browserUserAgent(browser))
    }
}
