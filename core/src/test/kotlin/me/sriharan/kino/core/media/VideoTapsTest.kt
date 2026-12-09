package me.sriharan.kino.core.media

import me.sriharan.kino.core.media.VideoTaps.DoubleTap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** C-12.8: a double tap on the left or right third seeks 10 s (with playback.seek); the middle is fullscreen. */
class VideoTapsTest {
    private fun tap(x: Float, canSeek: Boolean = true, hasItem: Boolean = true) = VideoTaps.doubleTap(x, 900f, canSeek, hasItem)

    @Test
    fun thirds() {
        assertEquals(DoubleTap.SEEK_BACK, tap(0f))
        assertEquals(DoubleTap.SEEK_BACK, tap(299.9f))
        assertEquals(DoubleTap.FULLSCREEN, tap(300f))
        assertEquals(DoubleTap.FULLSCREEN, tap(450f))
        assertEquals(DoubleTap.FULLSCREEN, tap(599.9f))
        assertEquals(DoubleTap.SEEK_FORWARD, tap(600f))
        assertEquals(DoubleTap.SEEK_FORWARD, tap(900f))
    }

    @Test
    fun without_seek_or_an_item_every_double_tap_is_fullscreen() {
        assertEquals(DoubleTap.FULLSCREEN, tap(10f, canSeek = false))
        assertEquals(DoubleTap.FULLSCREEN, tap(890f, canSeek = false))
        assertEquals(DoubleTap.FULLSCREEN, tap(10f, hasItem = false))
        assertEquals(DoubleTap.FULLSCREEN, VideoTaps.doubleTap(10f, 0f, canSeek = true, hasItem = true))
    }

    @Test
    fun seeks_are_ten_seconds() {
        assertEquals(-10.0, VideoTaps.seekOf(DoubleTap.SEEK_BACK)!!, 0.0)
        assertEquals(10.0, VideoTaps.seekOf(DoubleTap.SEEK_FORWARD)!!, 0.0)
        assertNull(VideoTaps.seekOf(DoubleTap.FULLSCREEN))
    }
}
