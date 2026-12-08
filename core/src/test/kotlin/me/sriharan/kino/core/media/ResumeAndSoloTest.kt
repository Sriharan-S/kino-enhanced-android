package me.sriharan.kino.core.media

import me.sriharan.kino.core.protocol.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Resume positions (wiki Reference-Playlist-and-Media §11) and playing alone (§15), as the web's rules. */
class ResumeAndSoloTest {
    private val none = ResumePositions()

    @Test
    fun a_position_is_kept_to_a_tenth_of_a_second() {
        val r = none.save("a|100", 42.37, 1000.0, 1)
        assertEquals(42.4, r.positionFor("a|100")!!, 0.0)
    }

    @Test
    fun near_the_end_the_entry_goes() {
        val r = none.save("a", 500.0, 1000.0, 1).save("a", 990.0, 1000.0, 2)
        assertNull(r.positionFor("a"))
    }

    @Test
    fun under_ten_seconds_the_old_position_stays() {
        val r = none.save("a", 300.0, 1000.0, 1).save("a", 4.0, 1000.0, 2)
        assertEquals(300.0, r.positionFor("a")!!, 0.0)
        assertNull(none.save("b", 4.0, null, 1).positionFor("b"))
    }

    @Test
    fun not_finite_is_ignored() {
        assertEquals(none, none.save("a", Double.NaN, null, 1))
    }

    @Test
    fun at_most_500_the_oldest_going_first() {
        var r = none
        for (i in 0 until 501) r = r.save("k$i", 60.0, null, i.toLong())
        assertEquals(500, r.entries.size)
        assertNull(r.positionFor("k0"))
        assertEquals(60.0, r.positionFor("k500")!!, 0.0)
    }

    @Test
    fun alone_a_position_near_the_end_doesnt_apply() {
        val r = none.save("a", 980.0, null, 1)
        assertEquals(980.0, r.soloResume("a", null)!!, 0.0)
        assertNull(r.soloResume("a", 990.0))
    }

    @Test
    fun a_file_alone_has_the_same_key_as_its_item_in_a_screen() {
        val item = Item("i1", "local", "Film.mkv", 5400.4)
        assertEquals(PlayerPrefs.mediaKey(item), ResumePositions.keyForFile("Film.mkv", 5400.4))
        assertEquals("Film.mkv|", ResumePositions.keyForFile("Film.mkv", null))
    }

    @Test
    fun the_texts() {
        assertEquals("You were at 12:05 last time.", ResumePositions.offerText(725.0))
        assertEquals("Resume from 1:02:03", ResumePositions.offerButton(3723.0))
        assertEquals("Resumed at 0:42", Solo.resumedNotice(42.0))
    }

    @Test
    fun json_round_trip_and_bad_json() {
        val r = none.save("a", 60.0, null, 7)
        assertEquals(r, ResumePositions.fromJson(r.toJson()))
        assertEquals(none, ResumePositions.fromJson("{not json"))
    }

    @Test
    fun a_link_alone_must_be_a_full_http_link_and_not_youtube() {
        assertEquals("https://example.com/a.mp4", Solo.link(" https://example.com/a.mp4 "))
        assertNull(Solo.link("example.com/a.mp4"))
        assertNull(Solo.link("https://"))
        val (ok, error) = Solo.check("https://youtu.be/aqz-KE-bpKQ")
        assertFalse(ok)
        assertEquals("YouTube videos play only in a screen. Create one; it can be just you.", error)
        assertTrue(Solo.check("http://example.com/b.webm").first)
    }
}
