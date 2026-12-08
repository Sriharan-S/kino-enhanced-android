package me.sriharan.kino.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Add a link (wiki Reference-Playlist-and-Media §4.4): the web's rules. */
class LinkItemsTest {
    @Test
    fun youtube_links_ids_and_http_links_can_be_added() {
        assertTrue(LinkItems.isAddable("https://youtu.be/aqz-KE-bpKQ"))
        assertTrue(LinkItems.isAddable("aqz-KE-bpKQ"))
        assertTrue(LinkItems.isAddable("  https://example.com/films/night.mp4  "))
        assertTrue(LinkItems.isAddable("HTTP://example.com/a.webm"))
    }

    @Test
    fun anything_else_cannot() {
        assertFalse(LinkItems.isAddable(""))
        assertFalse(LinkItems.isAddable("example.com/a.mp4"))
        assertFalse(LinkItems.isAddable("ftp://example.com/a.mp4"))
        assertFalse(LinkItems.isAddable("https://example.com/my film.mp4"))
        assertFalse(LinkItems.isAddable("https://"))
    }

    @Test
    fun a_link_is_named_after_its_last_path_segment_decoded() {
        assertEquals("night.mp4", LinkItems.name("https://example.com/films/night.mp4"))
        assertEquals("night.mp4", LinkItems.name("https://example.com/films/night.mp4/"))
        assertEquals("Le Film été.mkv", LinkItems.name("https://example.com/Le%20Film%20%C3%A9t%C3%A9.mkv?token=abc"))
        assertEquals("a+b.mp4", LinkItems.name("https://example.com/a+b.mp4"))
    }

    @Test
    fun without_a_path_the_host_name() {
        assertEquals("example.com", LinkItems.name("https://example.com"))
        assertEquals("example.com", LinkItems.name("https://example.com/?v=1"))
    }

    @Test
    fun names_are_cut_to_200_characters() {
        assertEquals(200, LinkItems.name("https://example.com/" + "a".repeat(300)).length)
    }
}
