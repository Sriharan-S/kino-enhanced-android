package me.sriharan.kino.core.media

import me.sriharan.kino.core.media.Incoming.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingTest {
    @Test
    fun windows_drop_rules_in_order() {
        assertEquals(Action.None, Incoming.decide(0, inScreen = true, currentNeedsFile = true, canAdd = true))
        assertEquals(Action.None, Incoming.decide(0, inScreen = false, currentNeedsFile = false, canAdd = false))
        assertEquals(Action.PlayHere, Incoming.decide(3, inScreen = false, currentNeedsFile = false, canAdd = false))
        assertEquals(Action.UseAsCopy, Incoming.decide(1, inScreen = true, currentNeedsFile = true, canAdd = true))
        assertEquals(Action.Add, Incoming.decide(2, inScreen = true, currentNeedsFile = true, canAdd = true))
        assertEquals(Action.Add, Incoming.decide(1, inScreen = true, currentNeedsFile = false, canAdd = true))
        assertEquals(Action.Match, Incoming.decide(1, inScreen = true, currentNeedsFile = false, canAdd = false))
        assertEquals(Action.Match, Incoming.decide(4, inScreen = true, currentNeedsFile = true, canAdd = false))
    }

    @Test
    fun windows_texts_after_adding() {
        assertEquals("Added Film.mkv.", Incoming.added(1, 0, "Film.mkv"))
        assertEquals("Added 3 files.", Incoming.added(3, 0, "a"))
        assertEquals("Added 1 file; 2 already on the playlist.", Incoming.added(1, 2, "a"))
        assertEquals("Added 2 files; 1 already on the playlist.", Incoming.added(2, 1, "a"))
        assertEquals("Already on the playlist: matched as your copy.", Incoming.added(0, 1, "a"))
        assertEquals("Already on the playlist: matched as your copies.", Incoming.added(0, 3, "a"))
        assertEquals("Using film.mp4 as your copy of Film.mkv.", Incoming.usingAsCopy("film.mp4", "Film.mkv"))
    }

    @Test
    fun shared_text_is_an_invite_a_link_or_nothing() {
        val invite = Incoming.text("Join my screen \"Movie night\" in Kino: https://kino.sriharan.me/join#aurora/7K3QXM (code 7K3QXM).")
        assertEquals("aurora", (invite as Incoming.Text.Invite).link.theatreId)
        assertEquals("7K3QXM", invite.link.code)
        assertEquals(Incoming.Text.Invite::class, Incoming.text("kino://join/nova/M4P9TA")!!::class)

        assertEquals(Incoming.Text.Link("https://youtu.be/aqz-KE-bpKQ"), Incoming.text("Big Buck Bunny https://youtu.be/aqz-KE-bpKQ"))
        assertEquals(Incoming.Text.Link("https://example.com/a.mp4"), Incoming.text("see https://example.com/a.mp4."))
        assertEquals(Incoming.Text.Link("http://example.com/x?y=1#t"), Incoming.text("http://example.com/x?y=1#t"))

        assertNull(Incoming.text("just words"))
        assertNull(Incoming.text("   "))
        assertNull(Incoming.text(null))
    }
}
