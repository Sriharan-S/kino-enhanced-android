package me.sriharan.kino.core.media

import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.protocol.SubMeta
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream

/** Ported from Windows' SubtitleTests, plus the Android sheet's choice rules. */
class SubtitleTests {
    @Test
    fun style_maps_to_libmpv_properties() {
        val props = SubtitleStyle(size = 50.0, colour = "#FFE34D", outline = 2.0).mpvProperties(offsetMs = -250.0).toMap()
        assertEquals("-0.25", props["sub-delay"])
        assertEquals("50", props["sub-font-size"])
        assertEquals("#FFE34D", props["sub-color"])
        assertEquals("#000000", props["sub-border-color"])
        assertEquals("2", props["sub-border-size"])
        assertEquals("outline-and-shadow", props["sub-border-style"])
        assertEquals("#00000000", props["sub-back-color"])
        assertEquals("100", props["sub-pos"])
        assertNull(props["sub-font"]) // libmpv's own font on Android

        val boxed = SubtitleStyle(background = true, backgroundOpacity = 0.5, outline = 1.0).mpvProperties(0.0).toMap()
        assertEquals("background-box", boxed["sub-border-style"])
        assertEquals("#80000000", boxed["sub-back-color"])
        assertEquals("#80000000", boxed["sub-border-color"])
        assertEquals("2", boxed["sub-border-size"]) // at least 2 with the box
        assertEquals("0", boxed["sub-delay"])
        assertEquals("1.5", SubtitleStyle().mpvProperties(1500.0).toMap()["sub-delay"])
    }

    @Test
    fun style_is_clamped() {
        val s = SubtitleStyle(size = 500.0, outline = -3.0, position = 140.0, backgroundOpacity = 2.0, colour = "red").clamped()
        assertEquals(90.0, s.size, 0.0)
        assertEquals(0.0, s.outline, 0.0)
        assertEquals(100.0, s.position, 0.0)
        assertEquals(1.0, s.backgroundOpacity, 0.0)
        assertEquals("#FFFFFF", s.colour)
        assertEquals(20.0, SubtitleStyle(size = 5.0).clamped().size, 0.0)
        assertEquals("#FFE34D", SubtitleStyle(colour = "#ffe34d").clamped().colour)
        assertEquals(46.0, SubtitleStyle(size = Double.NaN).clamped().size, 0.0)
    }

    @Test
    fun gzip_round_trips() {
        val data = "1\n00:00:01,000 --> 00:00:02,000\nHello\n\n".repeat(200).toByteArray()
        val gz = TheatreApi.gzip(data)
        assertTrue(gz.size < data.size / 5)
        assertArrayEquals(data, GZIPInputStream(gz.inputStream()).use { it.readBytes() })
    }

    @Test
    fun track_labels_join_the_parts_that_exist() {
        assertEquals("Commentary · ENG · aac · 2 ch", MediaTrack.label(2, "Commentary", "eng", "aac", 2))
        assertEquals("JPN · ac3 · 6 ch", MediaTrack.label(1, null, "jpn", "ac3", 6))
        assertEquals("subrip", MediaTrack.label(3, "", null, "subrip", null))
        assertEquals("Track 4", MediaTrack.label(4, null, null, null, null))
    }

    private val subs = listOf(
        SubMeta("s1", "i1", "Film.en.srt", "srt", 900, "aaaaaaaaaaaa", "Asha"),
        SubMeta("s2", "i2", "Other.srt", "srt", 900, "bbbbbbbbbbbb", "Lee"),
    )
    private val tracks = listOf(
        MediaTrack(1, "audio", "ENG · aac", selected = true),
        MediaTrack(1, "sub", "English · ENG · subrip", selected = true),
        MediaTrack(2, "sub", "French · FRE · ass", selected = false),
        MediaTrack(3, "sub", "Film.srt", selected = false, external = true),
    )

    @Test
    fun the_list_has_off_embedded_shared_for_this_item_and_your_file() {
        val own = SubChoice.Own("mine.vtt", "/cache/mine.vtt")
        val labels = SubtitleChoices.options(tracks, subs, "i1", own).map { it.label }
        assertEquals(
            listOf("Off", "In the file: English · ENG · subrip", "In the file: French · FRE · ass", "Shared by Asha: Film.en.srt", "Your file: mine.vtt"),
            labels,
        )
        assertEquals(listOf("Off"), SubtitleChoices.options(emptyList(), subs, null, null).map { it.label })
    }

    @Test
    fun with_no_choice_the_list_shows_what_libmpv_picked() {
        assertEquals(SubChoice.Embedded(1), SubtitleChoices.shown(null, tracks))
        assertEquals(SubChoice.Off, SubtitleChoices.shown(null, tracks.filter { !it.selected || it.type != "sub" }))
        assertEquals(SubChoice.Off, SubtitleChoices.shown(SubChoice.Off, tracks))
    }

    @Test
    fun a_removed_shared_file_falls_back_to_off() {
        val choices = mapOf("i1" to SubChoice.Shared("s1"), "i2" to SubChoice.Shared("s9"), "i3" to SubChoice.Embedded(2))
        val after = SubtitleChoices.dropRemoved(choices, subs)
        assertEquals(SubChoice.Shared("s1"), after["i1"])
        assertEquals(SubChoice.Off, after["i2"])
        assertEquals(SubChoice.Embedded(2), after["i3"])
    }

    @Test
    fun the_timing_offset_is_kept_per_subtitle_file() {
        assertEquals("file:Film.en.srt", SubtitleChoices.offsetKey(SubChoice.Shared("s1"), subs, "Film.mkv|7200"))
        assertEquals("file:Film.en.srt", SubtitleChoices.offsetKey(SubChoice.Own("Film.en.srt", "/x"), subs, "Film.mkv|7200"))
        assertEquals("track:Film.mkv|7200#2", SubtitleChoices.offsetKey(SubChoice.Embedded(2), subs, "Film.mkv|7200"))
        assertNull(SubtitleChoices.offsetKey(SubChoice.Off, subs, "Film.mkv|7200"))
        assertNull(SubtitleChoices.offsetKey(SubChoice.Shared("gone"), subs, "Film.mkv|7200"))
    }

    @Test
    fun the_sharer_or_anyone_with_the_permission_may_stop_sharing() {
        assertEquals("s1", SubtitleChoices.unshareable(SubChoice.Shared("s1"), subs, "aaaaaaaaaaaa", canShare = false)?.id)
        assertEquals("s1", SubtitleChoices.unshareable(SubChoice.Shared("s1"), subs, "cccccccccccc", canShare = true)?.id)
        assertNull(SubtitleChoices.unshareable(SubChoice.Shared("s1"), subs, "cccccccccccc", canShare = false))
        assertNull(SubtitleChoices.unshareable(SubChoice.Off, subs, "aaaaaaaaaaaa", canShare = true))
    }
}
