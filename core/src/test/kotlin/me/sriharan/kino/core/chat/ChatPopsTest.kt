package me.sriharan.kino.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pop-ups' corner and the fullscreen ring (wiki Reference-Chat-and-Notices §7.3): Windows' `ChatPopsTests`. */
class ChatPopsTest {
    @Test
    fun the_ring_pulses_twice_over_1_6_s_then_fades() {
        val f = ChatPops.ringFrames(animations = true)
        assertEquals(listOf(0f, 1f, 0.35f, 1f, 0.35f, 0f), f.map { it.opacity })
        assertEquals(listOf(0L, 400L, 800L, 1200L, 1600L, 2000L), f.map { it.atMs })
        assertTrue(f.none { it.step })
        assertEquals(2000L, ChatPops.ringLifeMs(true))
    }

    @Test
    fun without_animations_the_ring_shows_for_1_6_s_and_goes_without_a_pulse() {
        val f = ChatPops.ringFrames(animations = false)
        assertEquals(listOf(0L to 1f, 1600L to 0f), f.map { it.atMs to it.opacity })
        assertTrue(f.all { it.step })
        assertEquals(1600L, ChatPops.ringLifeMs(false))
    }

    @Test
    fun the_rings_opacity_between_frames() {
        fun at(ms: Long) = ChatPops.ringOpacity(ms, animations = true)
        assertEquals(0f, at(0), 1e-4f)
        assertEquals(0.5f, at(200), 1e-4f)
        assertEquals(1f, at(400), 1e-4f)
        assertEquals(0.675f, at(600), 1e-4f)
        assertEquals(0.35f, at(800), 1e-4f)
        assertEquals(1f, at(1200), 1e-4f)
        assertEquals(0.35f, at(1600), 1e-4f)
        assertEquals(0.175f, at(1800), 1e-4f)
        assertEquals(0f, at(2000), 1e-4f)
        assertEquals(0f, at(60_000), 1e-4f)
    }

    @Test
    fun without_animations_the_ring_is_full_then_gone() {
        fun at(ms: Long) = ChatPops.ringOpacity(ms, animations = false)
        assertEquals(1f, at(0))
        assertEquals(1f, at(800))
        assertEquals(1f, at(1599))
        assertEquals(0f, at(1600))
        assertEquals(0f, at(5000))
    }

    @Test
    fun the_ring_is_the_senders_colour_at_45_percent() {
        assertEquals(0x73CFBDFFL, ChatPops.ringColour(0xFFCFBDFF))
        assertEquals(2, ChatPops.OUTLINE_WIDTH)
        assertEquals(3, ChatPops.RING_WIDTH)
    }

    @Test
    fun notices_sit_above_the_pop_ups_in_the_same_corner() {
        assertEquals(ChatPops.NoticesPlace(16f, 16f), ChatPops.noticesPlace(891f, 400f, 0f, 0f, 48f)) // no pop-ups: the corner
        assertEquals(ChatPops.NoticesPlace(16f, 16f + 120f + 8f), ChatPops.noticesPlace(891f, 400f, 300f, 120f, 48f))
    }

    @Test
    fun notices_that_would_not_fit_above_go_left_of_the_pop_ups() {
        // 891 wide, 220 free: 16 + 180 + 8 + 48 > 220, so beside: 16 + 300 + 8 from the right.
        assertEquals(ChatPops.NoticesPlace(324f, 16f), ChatPops.noticesPlace(891f, 220f, 300f, 180f, 48f))
    }

    @Test
    fun without_room_beside_them_notices_stay_above() {
        // 500 wide: 500 - 324 - 16 = 160 < 200.
        assertEquals(ChatPops.NoticesPlace(16f, 204f), ChatPops.noticesPlace(500f, 220f, 300f, 180f, 48f))
    }
}
