package me.sriharan.kino.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Windows' ShortcutTests, and the relative-seek rules (wiki Reference-Player-Layout §13). */
class ShortcutsTest {
    private fun key(k: String, focus: ShortcutFocus = ShortcutFocus.Other, repeat: Boolean = false, fullscreen: Boolean = false) =
        Shortcuts.resolve(k, focus, repeat, fullscreen)

    @Test
    fun every_shortcut_in_the_spec_resolves() {
        val expected = mapOf(
            "Space" to Shortcut(ShortcutAction.TogglePlay), "K" to Shortcut(ShortcutAction.TogglePlay),
            "Left" to Shortcut(ShortcutAction.Seek, -5.0), "Right" to Shortcut(ShortcutAction.Seek, 5.0),
            "J" to Shortcut(ShortcutAction.Seek, -10.0), "L" to Shortcut(ShortcutAction.Seek, 10.0),
            "Up" to Shortcut(ShortcutAction.VolumeUp), "Down" to Shortcut(ShortcutAction.VolumeDown),
            "M" to Shortcut(ShortcutAction.ToggleMute), "F" to Shortcut(ShortcutAction.ToggleFullscreen),
            "F11" to Shortcut(ShortcutAction.ToggleFullscreen), "N" to Shortcut(ShortcutAction.Next),
            "P" to Shortcut(ShortcutAction.Previous), "Home" to Shortcut(ShortcutAction.Restart),
        )
        for ((k, v) in expected) assertEquals(k, v, key(k))
    }

    @Test
    fun escape_only_leaves_fullscreen() {
        assertNull(key("Escape"))
        assertEquals(ShortcutAction.ExitFullscreen, key("Escape", fullscreen = true)?.action)
    }

    @Test
    fun other_keys_go_to_the_focused_control() {
        assertNull(key("A"))
        assertNull(key("Enter"))
        assertNull(key("Tab"))
    }

    @Test
    fun text_entry_takes_every_key() {
        for (k in listOf("Space", "K", "Left", "M", "F", "Home")) assertNull(key(k, ShortcutFocus.Text))
    }

    @Test
    fun a_focused_button_keeps_space_and_enter_and_a_list_its_arrows() {
        assertNull(key("Space", ShortcutFocus.Button))
        assertEquals(ShortcutAction.Seek, key("Left", ShortcutFocus.Button)?.action)
        assertNull(key("Left", ShortcutFocus.OwnsArrows))
        assertNull(key("Home", ShortcutFocus.OwnsArrows))
        assertEquals(ShortcutAction.TogglePlay, key("K", ShortcutFocus.OwnsArrows)?.action)
    }

    @Test
    fun held_toggles_do_nothing_but_seeks_and_volume_repeat() {
        assertEquals(ShortcutAction.None, key("Space", repeat = true)?.action)
        assertEquals(ShortcutAction.None, key("F", repeat = true)?.action)
        assertEquals(ShortcutAction.Seek, key("Right", repeat = true)?.action)
        assertEquals(ShortcutAction.VolumeUp, key("Up", repeat = true)?.action)
    }

    private var now = 0L
    private val seek = RelativeSeek { now }

    @Test
    fun quick_seeks_build_on_the_last_target() {
        assertEquals(15.0, seek.target(10.0, 5.0), 0.0)
        now += 500
        assertEquals(20.0, seek.target(10.2, 5.0), 0.0) // the player hasn't caught up: builds on 15
        now += 2500
        assertEquals(45.0, seek.target(40.0, 5.0), 0.0) // later: from where it is
    }

    @Test
    fun seeks_stay_inside_the_item() {
        assertEquals(0.0, seek.target(3.0, -10.0), 0.0)
        now += 5000
        assertEquals(100.0, seek.target(98.0, 10.0, duration = 100.0), 0.0)
    }

    @Test
    fun home_makes_the_next_seek_build_on_zero() {
        seek.absolute(0.0)
        assertEquals(5.0, seek.target(612.0, 5.0), 0.0)
    }

    @Test
    fun a_held_arrow_repeats_at_most_every_250_ms() {
        assertTrue(seek.repeatAllowed())
        now += 100
        assertFalse(seek.repeatAllowed())
        now += 200
        assertTrue(seek.repeatAllowed())
    }
}
