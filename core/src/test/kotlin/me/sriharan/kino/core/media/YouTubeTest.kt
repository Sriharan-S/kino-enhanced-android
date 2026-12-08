package me.sriharan.kino.core.media

import me.sriharan.kino.core.protocol.Anchor
import me.sriharan.kino.core.sync.PlaybackSwitch
import me.sriharan.kino.core.sync.SimHarness
import me.sriharan.kino.core.sync.SimPlayer
import me.sriharan.kino.core.sync.SyncSettings
import me.sriharan.kino.core.sync.assertInRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Windows' YouTubeTests, plus the IFrame player's clock (wiki Reference-Playlist-and-Media §14). */
class YouTubeTest {
    @Test
    fun recognises_the_same_links_as_the_theatre() {
        for (link in listOf(
            "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            "https://youtube.com/watch?feature=share&v=aqz-KE-bpKQ&t=30",
            "https://m.youtube.com/watch?v=aqz-KE-bpKQ",
            "https://music.youtube.com/watch?v=aqz-KE-bpKQ",
            "https://youtu.be/aqz-KE-bpKQ?t=12",
            "https://www.youtube.com/shorts/aqz-KE-bpKQ",
            "https://www.youtube.com/embed/aqz-KE-bpKQ",
            "https://www.youtube.com/live/aqz-KE-bpKQ",
            " aqz-KE-bpKQ ",
        )) assertEquals(link, "aqz-KE-bpKQ", YouTube.videoId(link))
    }

    @Test
    fun rejects_everything_else() {
        for (link in listOf(
            "https://evil.example/watch?v=aqz-KE-bpKQ",
            "http://www.youtube.com/watch?v=aqz-KE-bpKQ",
            "https://www.youtube.com/channel/UCabcdefghijk",
            "https://example.com/video.mp4",
            "https://www.youtube-nocookie.com/embed/aqz-KE-bpKQ",
            "https://www.youtube.com/watch?v=aqz-KE-bpKQx",
            "aqz-KE-bpK",
            "",
            null,
        )) assertNull(link, YouTube.videoId(link))
    }

    @Test
    fun the_stored_url_is_the_watch_page() =
        assertEquals("https://www.youtube.com/watch?v=aqz-KE-bpKQ", YouTube.watchUrl("aqz-KE-bpKQ"))

    @Test
    fun error_texts_are_windows() {
        assertEquals("The owner of this YouTube video doesn't allow it to be played in other apps.", YouTube.errorText(150))
        assertEquals(YouTube.errorText(150), YouTube.errorText(101))
        assertEquals("This YouTube video is private or no longer available.", YouTube.errorText(100))
        assertEquals("YouTube couldn't play this video (error 2).", YouTube.errorText(2))
        assertEquals("YouTube couldn't play this video (error 5).", YouTube.errorText(5))
    }

    @Test
    fun switch_routes_the_engine_to_the_active_player() {
        val mpv = SimPlayer().apply { pos = 10.0 }
        val yt = SimPlayer().apply { pos = 99.0 }
        val sw = PlaybackSwitch(mpv)
        assertEquals(10.0, sw.position!!, 0.0)
        sw.active = yt
        sw.seek(42.0)
        assertEquals(42.0, yt.pos, 0.0)
        assertEquals(10.0, mpv.pos, 0.0)
    }

    @Test
    fun youtube_settings_have_no_rate_correction() {
        val h = SimHarness(SyncSettings.YouTube)
        h.player.pos = 9.0
        h.player.paused = false // 1 s behind: under the hard seek, over the correction threshold
        h.engine.applyAnchor(Anchor("i1", "playing", 10.0, 1.0, h.theatreMs, 1))
        h.run(5.0)
        h.player.speedHistory.forEach { assertEquals(1.0, it, 0.0) } // speed never bends for YouTube
        assertEquals(0, h.player.seeks)
        h.run(5.0) // held past stuckSeekMs (6 s): one seek closes it
        assertEquals(1, h.player.seeks)
        h.player.speedHistory.forEach { assertEquals(1.0, it, 0.0) }

        h.player.seek(h.player.pos - 3) // now 4 s behind: past 1.5 s, so it seeks
        h.run(4.0)
        assertInRange(h.trueDrift, -1.0, 1.0)
    }

    // ---- The IFrame player's clock (§14.3) ----------------------------------------------------

    private var nowMs = 0.0
    private val clock = YouTubeClock { nowMs }

    @Test
    fun nothing_is_known_before_the_first_report() {
        clock.load("aqz-KE-bpKQ")
        assertNull(clock.position)
        assertNull(clock.mediaDuration)
        assertNull(clock.loadedId)
        assertTrue(clock.isPaused) // unstarted and not asked to play
        clock.wantPlay = true
        assertTrue(clock.isBuffering) // unstarted while asked to play: an ad or a click-to-play wall
        assertFalse(clock.isPaused)
    }

    @Test
    fun cued_playing_or_paused_means_the_requested_video_is_loaded() {
        clock.load("aqz-KE-bpKQ")
        clock.onState(YouTubeClock.BUFFERING)
        assertNull(clock.loadedId)
        clock.onState(YouTubeClock.CUED)
        assertEquals("aqz-KE-bpKQ", clock.loadedId)
        clock.load("other-video")
        assertNull(clock.loadedId) // a new request forgets the old one
        clock.report(0.0, 0.0, YouTubeClock.PAUSED)
        assertEquals("other-video", clock.loadedId)
    }

    @Test
    fun the_position_runs_on_between_reports_only_while_playing() {
        clock.load("aqz-KE-bpKQ")
        clock.report(10.0, 100.0, YouTubeClock.PLAYING)
        nowMs += 150
        assertEquals(10.15, clock.position!!, 1e-9)
        assertEquals(100.0, clock.mediaDuration!!, 0.0)
        clock.onState(YouTubeClock.PAUSED) // pausing keeps where it got to
        nowMs += 1000
        assertEquals(10.15, clock.position!!, 1e-9)
        assertTrue(clock.isPaused)
    }

    @Test
    fun the_position_is_capped_at_the_duration() {
        clock.load("aqz-KE-bpKQ")
        clock.report(99.9, 100.0, YouTubeClock.PLAYING)
        nowMs += 5000
        assertEquals(100.0, clock.position!!, 0.0)
    }

    @Test
    fun a_seek_moves_the_local_time_at_once() {
        clock.load("aqz-KE-bpKQ")
        clock.report(10.0, 100.0, YouTubeClock.PAUSED)
        clock.seeked(42.0)
        assertEquals(42.0, clock.position!!, 0.0)
    }

    @Test
    fun ended_and_cued_count_as_paused_and_buffering_as_buffering() {
        clock.load("aqz-KE-bpKQ")
        clock.report(0.0, 100.0, YouTubeClock.ENDED)
        assertTrue(clock.isPaused)
        clock.onState(YouTubeClock.BUFFERING)
        assertTrue(clock.isBuffering)
        assertFalse(clock.isPaused)
        clock.reset()
        assertNull(clock.position)
        assertNull(clock.loadedId)
    }
}
