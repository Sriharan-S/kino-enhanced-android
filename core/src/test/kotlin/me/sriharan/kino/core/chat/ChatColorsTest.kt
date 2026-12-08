package me.sriharan.kino.core.chat

import org.junit.Test
import org.junit.Assert.assertEquals

class ChatColorsTest {
    @Test
    fun the_hash_is_fnv1a_32_as_on_the_web_and_windows() {
        assertEquals(0x1A47E90Bu, ChatColors.hash("abc"))
        assertEquals(3, ChatColors.index("abc"))
        assertEquals(0xEF22A651u, ChatColors.hash("0f9e8d7c6b5a"))
        assertEquals(1, ChatColors.index("0f9e8d7c6b5a"))
        assertEquals(0xFFFFB1C8, ChatColors.colour("0f9e8d7c6b5a"))
    }

    @Test
    fun no_viewer_id_is_the_first_colour() {
        assertEquals(0, ChatColors.index(null))
        assertEquals(0, ChatColors.index(""))
    }

    @Test
    fun the_initial_is_the_first_letter_or_digit_upper_cased() {
        assertEquals("B", ChatColors.initial("bob"))
        assertEquals("É", ChatColors.initial("élan"))
        assertEquals("7", ChatColors.initial("  7even"))
        assertEquals("?", ChatColors.initial("🎬"))
        assertEquals("?", ChatColors.initial(""))
        assertEquals("?", ChatColors.initial(null))
    }
}
