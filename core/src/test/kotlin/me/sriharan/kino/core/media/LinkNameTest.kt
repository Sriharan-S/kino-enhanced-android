package me.sriharan.kino.core.media

import me.sriharan.kino.core.ScreenSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Link names (wiki Reference-Playlist-and-Media §13.2): Windows' `LinkNameTests`, ported. */
class LinkNameTest {
    private val drive = "https://drive.usercontent.google.com/download?id=abc&export=download&confirm=t"

    @Test
    fun the_servers_file_name_comes_first() {
        assertEquals("Film (2004).mkv", LinkName.forUrl(drive, "Film (2004).mkv"))
        assertEquals("download", LinkName.forUrl(drive)) // without it, the path, as before
    }

    @Test
    fun then_the_last_path_segment_decoded_then_the_host() {
        assertEquals("My Film.mp4", LinkName.forUrl("https://cdn.test/videos/My%20Film.mp4?token=1"))
        assertEquals("cdn.test", LinkName.forUrl("https://cdn.test/"))
        assertEquals("cdn.test", LinkName.forUrl("https://cdn.test/%20%20/"))
        assertEquals("100% real.mp4", LinkName.forUrl("https://cdn.test/100%25%20real.mp4"))
        assertEquals("night.mp4", LinkName.forUrl("https://cdn.test/films/night.mp4/"))
        assertEquals("a+b.mp4", LinkName.forUrl("https://cdn.test/a+b.mp4"))
        assertEquals("Le Film été.mkv", LinkName.forUrl("https://cdn.test/Le%20Film%20%C3%A9t%C3%A9.mkv?token=abc"))
        assertEquals("50%off.mp4", LinkName.forUrl("https://cdn.test/50%off.mp4")) // not valid percent-encoding: as written
    }

    @Test
    fun a_blank_server_name_falls_back_to_the_path() {
        assertEquals("film.mp4", LinkName.forUrl("https://cdn.test/film.mp4", "  \t "))
    }

    @Test
    fun names_are_cleaned() {
        assertEquals("A film name", LinkName.clean("  A\tfilm\u0000\r\n   name \u0007"))
        assertNull(LinkName.clean(" \u0001\n "))
        assertNull(LinkName.clean(null))
        assertEquals("ab", LinkName.clean("a\u200Bb\uFEFF"))
    }

    @Test
    fun names_are_at_most_200_characters_and_never_cut_a_character_in_half() {
        assertEquals(200, LinkName.clean("a".repeat(500))!!.length)
        val cut = LinkName.clean("a".repeat(199) + "😀tail")!!
        assertTrue(cut.length <= 200)
        assertFalse(cut.last().isHighSurrogate())
        assertEquals(200, LinkName.forUrl("https://cdn.test/" + "b".repeat(400) + ".mp4").length)
    }

    @Test
    fun safe_is_never_empty() {
        assertEquals("Video file", LinkName.safe("   ", "Video file"))
        assertEquals("Video", LinkName.safe("", ""))
        assertEquals(260, LinkName.safe("c".repeat(400), "x", LinkName.THEATRE_MAX_LENGTH).length)
    }

    @Test
    fun a_link_given_as_text_that_doesnt_parse_still_gets_a_name() {
        assertEquals("not a link", LinkName.forUrl("not   a link"))
        assertEquals("Link", LinkName.forUrl("   "))
        assertEquals("film.mp4", LinkName.forUrl("https://cdn.test/film.mp4"))
        assertEquals("cdn.test", LinkName.forUrl("https://cdn.test"))
    }

    @Test
    fun content_disposition_file_names() {
        val cases = listOf(
            "attachment; filename=\"Film.mkv\"" to "Film.mkv",
            "attachment; filename=Film.mkv" to "Film.mkv",
            "attachment;filename=\"Say \\\"hi\\\".mp4\"" to "Say \"hi\".mp4",
            "attachment; filename=\"a;b.mp4\"; size=10" to "a;b.mp4",
            "attachment; filename*=UTF-8''%E2%82%AC%20rates.mp4" to "€ rates.mp4",
            "attachment; filename=\"fallback.mp4\"; filename*=UTF-8''%C3%A9t%C3%A9.mp4" to "été.mp4",
            "attachment; filename*=utf-8'en'caf%C3%A9.webm; filename=\"cafe.webm\"" to "café.webm",
            "attachment; filename*=ISO-8859-1''caf%E9.webm" to "café.webm",
            "attachment; filename*=UTF-8''%FF%FE.mp4; filename=\"good.mp4\"" to "good.mp4", // bad UTF-8: the plain one
            "attachment; filename=\"C:\\\\Users\\\\x\\\\film.mp4\"" to "film.mp4", // no folders
            "attachment; filename=\"../../etc/film.mp4\"" to "film.mp4",
            "inline" to null,
            "attachment; filename=\"\"" to null,
            "" to null,
            null to null,
        )
        for ((header, expected) in cases) assertEquals(header, expected, LinkName.fromContentDisposition(header))
    }

    @Test
    fun the_drive_header_as_measured() {
        val name = "Spider-Man 2 (2004) 1080p 10bit BluRay 60FPS x265 HEVC [Org Hindi DVD DD 5.1 + English DD 5.1] ESub - ViiR.mkv"
        assertEquals(name, LinkName.fromContentDisposition("attachment; filename=\"$name\""))
        assertEquals(name, LinkName.forUrl(drive, LinkName.fromContentDisposition("attachment; filename=\"$name\"")))
    }

    @Test
    fun a_raw_utf8_file_name_read_as_latin1_is_repaired() {
        val mojibake = String("Amélie.mkv".toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertEquals("Amélie.mkv", LinkName.fromContentDisposition("attachment; filename=\"$mojibake\""))
        assertEquals("Ãx.mkv", LinkName.fromContentDisposition("attachment; filename=\"Ãx.mkv\"")) // not UTF-8: kept
    }

    @Test
    fun every_new_item_has_a_name_the_theatre_takes() {
        assertEquals("cdn.test", ScreenSession.NewItem.link("https://cdn.test/", "  ").safe().name)
        assertEquals("film.mp4", ScreenSession.NewItem.link("https://cdn.test/film.mp4", "").safe().name)
        assertEquals(200, ScreenSession.NewItem.link("https://cdn.test/x", "n".repeat(2000)).safe().name.length)
        assertEquals("Video file", ScreenSession.NewItem.local("\u0000", 10.0).safe().name)
        assertEquals(260, ScreenSession.NewItem.local("f".repeat(300), 10.0).safe().name.length)
        assertEquals("YouTube video", ScreenSession.NewItem.youTube("dQw4w9WgXcQ", "").safe().name)
        assertEquals("A B", ScreenSession.NewItem.local("A  B", 10.0).safe().name)
        assertEquals("Video", ScreenSession.NewItem("other", " ", null).safe().name)
    }
}
