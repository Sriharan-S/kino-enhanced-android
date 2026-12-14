package me.sriharan.kino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeStackTest {
    private var t = 0L
    private val stack = NoticeStack { t }
    private val texts get() = stack.items.map { it.text }

    @Test
    fun a_timed_notice_stays_six_seconds() {
        stack.show("Matched 2 of 3 items.")
        assertEquals(6000L, stack.nextExpiry())
        t = 5999
        assertFalse(stack.expire())
        assertEquals(1, stack.items.size)
        t = 6000
        assertTrue(stack.expire())
        assertTrue(stack.items.isEmpty())
        assertNull(stack.nextExpiry())
    }

    @Test
    fun a_sticky_notice_stays_until_dismissed_or_the_item_changes() {
        val codec = stack.show("This file uses the DTS codec…", sticky = true)
        stack.show("Added 2 files.")
        t = 60_000
        stack.expire()
        assertEquals(listOf("This file uses the DTS codec…"), texts)
        stack.dismiss(codec.id)
        assertTrue(stack.items.isEmpty())

        stack.show("A codec in this file couldn't be opened.", sticky = true)
        stack.show("slow down a little")
        stack.clearSticky()
        assertEquals(listOf("slow down a little"), texts)
    }

    @Test
    fun at_most_three_the_oldest_goes() {
        for (n in 1..4) stack.show("n$n")
        assertEquals(listOf("n2", "n3", "n4"), texts)
    }

    @Test
    fun the_same_text_again_replaces_it_and_restarts_its_time() {
        stack.show("a")
        stack.show("b")
        t = 4000
        stack.show("a")
        assertEquals(listOf("b", "a"), texts)
        t = 6000
        stack.expire()
        assertEquals(listOf("a"), texts)
        t = 10_000
        stack.expire()
        assertTrue(stack.items.isEmpty())
    }

    @Test
    fun a_notice_can_carry_one_action_and_is_found_while_shown() {
        val plain = stack.show("Added Film.mkv.")
        assertNull(plain.action)
        val alone = stack.show("Film.mkv can't play for everyone: you can't add to this screen's playlist.", sticky = true, action = "Play alone instead")
        assertEquals("Play alone instead", stack.find(alone.id)?.action)
        t = 60_000
        stack.expire()
        assertEquals(alone, stack.find(alone.id)) // sticky: still there, with its action
        assertNull(stack.find(plain.id)) // timed out

        // The same text again is a new notice: the old id is gone.
        val again = stack.show(alone.text, sticky = true, action = "Play alone instead")
        assertNull(stack.find(alone.id))
        assertEquals(again, stack.find(again.id))
        stack.dismiss(again.id)
        assertNull(stack.find(again.id))

        // Another item clears it like any sticky notice.
        val third = stack.show("x", sticky = true, action = "Play alone instead")
        stack.clearSticky()
        assertNull(stack.find(third.id))
    }

    @Test
    fun clear_empties_it() {
        stack.show("a", sticky = true)
        stack.show("b")
        stack.clear()
        assertTrue(stack.items.isEmpty())
    }
}
