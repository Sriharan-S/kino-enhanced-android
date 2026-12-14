package me.sriharan.kino.core.media

import me.sriharan.kino.core.media.MakeScreen.Alone
import me.sriharan.kino.core.media.MakeScreen.Start
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Make it a screen (docs §13.9): what a new screen starts with, and when the hand-over is done. */
class MakeScreenTest {
    private val film = Alone("Film.mkv", "content://media/external/video/media/12", isFile = true, duration = 5400.0)
    private val link = Alone("clip.mp4", "https://example.com/clip.mp4", isFile = false, duration = null)

    @Test
    fun what_plays_alone_starts_the_screen_where_it_is_playing_or_paused() {
        assertEquals(Start.Carry(film, 1234.5, playing = true), MakeScreen.plan(null, film, 1234.5, paused = false, inFront = true, wasPlaying = false))
        assertEquals(Start.Carry(film, 1234.5, playing = false), MakeScreen.plan(null, film, 1234.5, paused = true, inFront = true, wasPlaying = true))
        assertEquals(Start.Carry(link, 12.0, playing = true), MakeScreen.plan(null, link, 12.0, paused = false, inFront = true, wasPlaying = false))
    }

    @Test
    fun behind_the_lobby_it_starts_as_back_to_video_would_play_it() {
        // The lobby pauses it; a screen made from there plays it if it was playing before.
        assertEquals(Start.Carry(film, 60.0, playing = true), MakeScreen.plan(null, film, 60.0, paused = true, inFront = false, wasPlaying = true))
        assertEquals(Start.Carry(film, 60.0, playing = false), MakeScreen.plan(null, film, 60.0, paused = true, inFront = false, wasPlaying = false))
    }

    @Test
    fun an_unknown_or_odd_position_is_made_safe() {
        assertEquals(0.0, (MakeScreen.plan(null, film, null, false, true, false) as Start.Carry).position, 0.0)
        assertEquals(0.0, (MakeScreen.plan(null, film, Double.NaN, false, true, false) as Start.Carry).position, 0.0)
        assertEquals(0.0, (MakeScreen.plan(null, film, -3.0, false, true, false) as Start.Carry).position, 0.0)
        assertEquals(5400.0, (MakeScreen.plan(null, film, 5401.0, false, true, false) as Start.Carry).position, 0.0)
        assertEquals(99999.0, (MakeScreen.plan(null, link, 99999.0, false, true, false) as Start.Carry).position, 0.0)
    }

    @Test
    fun a_waiting_youtube_link_wins_and_nothing_starts_an_empty_screen() {
        val yt = MakeScreen.plan("https://youtu.be/aqz-KE-bpKQ", film, 10.0, false, true, false)
        assertEquals(Start.YouTubeVideo(YouTube.watchUrl("aqz-KE-bpKQ"), "aqz-KE-bpKQ"), yt)
        // Not a YouTube link after all: what plays alone, if anything.
        assertEquals(Start.Carry(film, 10.0, true), MakeScreen.plan("https://example.com/x.mp4", film, 10.0, false, true, false))
        assertNull(MakeScreen.plan(null, null, 10.0, false, true, false))
    }

    @Test
    fun settled_when_the_anchor_is_the_one_asked_for() {
        val now = 1_000_000.0
        // The empty screen's anchor and the new item's own (paused at 0) are not it.
        assertFalse(MakeScreen.settled(null, false, 0.0, now, "i1", 42.0, playing = true, theatreNowMs = now))
        assertFalse(MakeScreen.settled("i1", false, 0.0, now, "i1", 42.0, playing = true, theatreNowMs = now))
        // The seek (paused at 42) is it for a paused player, not yet for a playing one.
        assertTrue(MakeScreen.settled("i1", false, 42.0, now, "i1", 42.0, playing = false, theatreNowMs = now))
        assertFalse(MakeScreen.settled("i1", false, 42.0, now, "i1", 42.0, playing = true, theatreNowMs = now))
        // Playing from 42: once its scheduled start is reached.
        assertFalse(MakeScreen.settled("i1", true, 42.0, now + 300, "i1", 42.0, playing = true, theatreNowMs = now))
        assertTrue(MakeScreen.settled("i1", true, 42.0, now + 300, "i1", 42.0, playing = true, theatreNowMs = now + 300))
        assertTrue(MakeScreen.settled("i1", true, 42.2, now, "i1", 42.0, playing = true, theatreNowMs = now))
        assertFalse(MakeScreen.settled("i1", true, 43.0, now, "i1", 42.0, playing = true, theatreNowMs = now))
        assertFalse(MakeScreen.settled("i2", true, 42.0, now, "i1", 42.0, playing = true, theatreNowMs = now))
    }

    @Test
    fun texts() {
        assertEquals("The screen couldn't start with Film.mkv (you don't have permission), so it plays on here, alone.",
            MakeScreen.couldNotStart("Film.mkv", "you don't have permission"))
        assertEquals("The screen couldn't start with Film.mkv, so it plays on here, alone.", MakeScreen.couldNotStart("Film.mkv", null))
        assertEquals("A screen you create now starts with Film.mkv.", MakeScreen.startsWith("Film.mkv"))
    }
}
