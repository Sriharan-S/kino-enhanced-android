package me.sriharan.kino.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackProblemsTest {
    /** The picture's output not starting (no surface, no GPU context) is said as that, not blamed on the file or link. */
    @Test
    fun an_output_that_couldnt_start_isnt_the_files_fault() {
        for (isLink in listOf(false, true)) {
            val p = PlaybackProblems()
            assertNull(p.onLog("vo/gpu", "Failed initializing any suitable GPU context!"))
            assertNull(p.onLog("cplayer", "Error opening/initializing the selected video_out (--vo) device."))
            assertEquals(PlaybackProblems.OUTPUT_FAILED, p.endFile(isLink, PlaybackProblems.MPV_ERROR_NOTHING_TO_PLAY))
            p.reset()
            assertEquals(isLink, p.endFile(isLink, PlaybackProblems.MPV_ERROR_NOTHING_TO_PLAY) == PlaybackProblems.LINK_FAILED)
        }
    }

    @Test
    fun a_decoder_that_fails_names_the_codec_at_once() {
        val p = PlaybackProblems()
        assertEquals(
            "This file's sound uses the DTS codec, which Kino can't decode on this device. Try another copy of the file.",
            p.onLog("ad", "Failed to initialize a decoder for codec 'dts'."),
        )
        // The file then failing says the same.
        assertEquals(
            "This file's sound uses the DTS codec, which Kino can't decode on this device. Try another copy of the file.",
            p.endFile(isLink = false, error = PlaybackProblems.MPV_ERROR_NOTHING_TO_PLAY),
        )
    }

    @Test
    fun picture_sound_or_neither() {
        assertEquals(
            "This file's picture uses the HEVC (H.265) codec, which Kino can't decode on this device. Try another copy of the file.",
            PlaybackProblems().onLog("vd", "Failed to initialize a decoder for codec 'hevc'."),
        )
        assertEquals(
            "This file uses the cinepak codec, which Kino can't decode on this device. Try another copy of the file.",
            PlaybackProblems().onLog("cplayer", "Failed to initialize a decoder for codec 'cinepak'."),
        )
    }

    @Test
    fun a_hardware_decoder_that_falls_back_to_software_is_not_a_problem() {
        val p = PlaybackProblems()
        assertNull(p.onLog("vd", "Could not open codec."))
        assertNull(p.onLog("vd", "Falling back to software decoding."))
        assertEquals(
            "Kino doesn't recognise this file's format: it may not be a video, or it may be damaged. Try another copy of the file.",
            p.endFile(isLink = false, error = PlaybackProblems.MPV_ERROR_UNKNOWN_FORMAT),
        )
    }

    @Test
    fun a_codec_that_wont_open_counts_if_the_file_fails() {
        val p = PlaybackProblems()
        assertNull(p.onLog("vd", "Could not open codec."))
        assertEquals(PlaybackProblems.OPEN_FAILED, p.endFile(isLink = false, error = PlaybackProblems.MPV_ERROR_LOADING_FAILED))
    }

    @Test
    fun end_of_file_errors_without_a_codec() {
        val p = PlaybackProblems()
        assertEquals("This file has no picture or sound Kino can play. Try another copy of the file.", p.endFile(false, -16))
        assertEquals("This file couldn't be opened. Try another copy of it.", p.endFile(false, -13))
        assertEquals("This file couldn't be played (not supported). Try another copy of it.", p.endFile(false, -18))
        assertEquals("This file couldn't be played (error -99). Try another copy of it.", p.endFile(false, -99))
        assertEquals(PlaybackProblems.LINK_FAILED, p.endFile(isLink = true, error = -13))
    }

    @Test
    fun a_link_names_its_codec_too() {
        val p = PlaybackProblems()
        p.onLog("vd", "Failed to initialize a decoder for codec 'av1'.")
        assertEquals(
            "This file's picture uses the AV1 codec, which Kino can't decode on this device. Try another copy of the file.",
            p.endFile(isLink = true, error = -13),
        )
    }

    @Test
    fun each_load_starts_afresh() {
        val p = PlaybackProblems()
        p.onLog("ad", "Failed to initialize a decoder for codec 'truehd'.")
        p.reset()
        assertEquals("This file couldn't be opened. Try another copy of it.", p.endFile(false, -13))
    }

    @Test
    fun codec_names() {
        assertEquals("E-AC-3 (Dolby Digital Plus)", PlaybackProblems.codecName("eac3"))
        assertEquals("Dolby TrueHD", PlaybackProblems.codecName("truehd"))
        assertEquals("DTS", PlaybackProblems.codecName("dca"))
        assertEquals("something", PlaybackProblems.codecName("something"))
    }
}
