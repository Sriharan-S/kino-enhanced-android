package me.sriharan.kino.core.media

import kotlinx.serialization.json.JsonPrimitive
import me.sriharan.kino.core.media.YouTubeQuality.Choice
import me.sriharan.kino.core.media.YouTubeStreams.Audio
import me.sriharan.kino.core.media.YouTubeStreams.Caption
import me.sriharan.kino.core.media.YouTubeStreams.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Native YouTube (docs §15.6): the quality setting and choice, and which streams libmpv gets. */
class YouTubeNativeTest {
    // ---- Quality ----------------------------------------------------------------------------------

    @Test fun screenSettingReadsNumbersAndAuto() {
        assertEquals(720, YouTubeQuality.screenCap(JsonPrimitive(720)))
        assertNull(YouTubeQuality.screenCap(JsonPrimitive("auto")))
        assertEquals(1080, YouTubeQuality.screenCap(null)) // an older theatre
        assertEquals(1080, YouTubeQuality.screenCap(JsonPrimitive(1000))) // not a step
        assertEquals("auto", YouTubeQuality.settingsValue(JsonPrimitive("auto")))
        assertEquals("2160", YouTubeQuality.settingsValue(JsonPrimitive(2160)))
        assertNull(YouTubeQuality.settingsValue(null))
        assertEquals(720, YouTubeQuality.wireValue("720"))
        assertEquals("auto", YouTubeQuality.wireValue("auto"))
    }

    @Test fun labelsAndChoices() {
        assertEquals("2160p (4K)", YouTubeQuality.label(2160))
        assertEquals("4320p (8K)", YouTubeQuality.label(4320))
        assertEquals("720p", YouTubeQuality.label(720))
        assertEquals("Auto", YouTubeQuality.SETTINGS_CHOICES.first().second)
        assertEquals("4320p (8K)", YouTubeQuality.SETTINGS_CHOICES.last().second)
        assertEquals(
            listOf("Screen default (1080p)", "Auto (this device decides)", "2160p (4K)", "1080p", "360p"),
            YouTubeQuality.pickerChoices(1080, listOf(360, 2160, 1080, 1080)).map { it.second },
        )
        assertEquals("Screen default (Auto)", YouTubeQuality.pickerChoices(null, emptyList()).first().second)
    }

    @Test fun choiceIsKeptAsText() {
        assertEquals(Choice.Screen, Choice.of(null))
        assertEquals(Choice.Screen, Choice.of("screen"))
        assertEquals(Choice.Auto, Choice.of("auto"))
        assertEquals(Choice.Height(720), Choice.of("720"))
        assertEquals("720", Choice.Height(720).pref)
    }

    @Test fun capFollowsTheChoiceThenTheScreen() {
        assertEquals(1080, YouTubeQuality.cap(1080, Choice.Screen, displayHeight = 1440))
        assertEquals(720, YouTubeQuality.cap(1080, Choice.Height(720), displayHeight = 1440))
        assertEquals(1440, YouTubeQuality.cap(1080, Choice.Auto, displayHeight = 1440))
        assertEquals(1440, YouTubeQuality.cap(null, Choice.Screen, displayHeight = 1200)) // auto rounds up
        assertEquals(4320, YouTubeQuality.cap(null, Choice.Screen, displayHeight = 5000))
    }

    @Test fun statusTexts() {
        assertEquals("Quality: 1080p (screen default)", YouTubeQuality.status(1080, Choice.Screen, 1080, 1080, 2160))
        assertEquals("Quality: 720p (your choice)", YouTubeQuality.status(1080, Choice.Height(720), 720, 720, 2160))
        assertEquals("Quality: 720p (the highest this video has)", YouTubeQuality.status(1080, Choice.Screen, 1080, 720, 720))
        assertEquals("Quality: Auto (1440p)", YouTubeQuality.status(1080, Choice.Auto, 1440, 1440, 2160))
        assertEquals("Quality: Auto (1080p)", YouTubeQuality.status(null, Choice.Screen, 1080, null, null))
    }

    // ---- Streams ----------------------------------------------------------------------------------

    private val videos = listOf(
        Video("v2160", 2160, "vp9", 9000, 30, videoOnly = true),
        Video("v1080vp9", 1080, "vp9", 3000, 30, videoOnly = true),
        Video("v1080avc", 1080, "avc1.640028", 4000, 30, videoOnly = true),
        Video("v1080av1", 1080, "av01.0.08M.08", 2000, 30, videoOnly = true),
        Video("v720", 720, "avc1.4d401f", 2000, 30, videoOnly = true),
        Video("m360", 360, "avc1.42001E", 600, 30, videoOnly = false),
    )
    private val audios = listOf(
        Audio("a-en-opus", 130, "opus", "en.4", "English original", "en", original = true),
        Audio("a-en-aac", 130, "mp4a.40.2", "en.4", "English original", "en", original = true),
        Audio("a-es", 130, "opus", "es.3", "Spanish", "es"),
    )

    @Test fun tallestUnderTheCapWithH264First() {
        assertEquals("v1080avc", YouTubeStreams.pickVideo(videos, 1080)?.url)
        assertEquals("v720", YouTubeStreams.pickVideo(videos, 1000)?.url)
        assertEquals("v2160", YouTubeStreams.pickVideo(videos, 4320)?.url)
        assertEquals("m360", YouTubeStreams.pickVideo(videos, 144)?.url) // nothing that small: the smallest
    }

    @Test fun audioPerTrackOriginalFirst() {
        val picked = YouTubeStreams.pickAudio(listOf(audios[2]) + audios.take(2))
        assertEquals(listOf("a-en-aac", "a-es"), picked.map { it.url })
    }

    @Test fun captionsOwnFirstThenAutoInTheVideosLanguage() {
        val caps = listOf(
            Caption("auto-en", "en", "English (auto-generated)", auto = true),
            Caption("own-fr", "fr", "French", auto = false),
            Caption("own-en", "en-GB", "English (United Kingdom)", auto = false),
        )
        val picked = YouTubeStreams.pickCaptions(caps, "en")
        assertEquals(listOf("own-fr", "own-en", "auto-en"), picked.map { it.url })
        assertEquals("English (auto-generated)", picked.last().name)
    }

    @Test fun captionsAreAskedForAsWebVtt() {
        assertEquals("https://www.youtube.com/api/timedtext?v=x&lang=en&fmt=vtt", YouTubeStreams.asWebVtt("https://www.youtube.com/api/timedtext?v=x&lang=en&fmt=ttml"))
        assertEquals("https://h/t?fmt=vtt&lang=en", YouTubeStreams.asWebVtt("https://h/t?fmt=srv3&lang=en"))
        assertEquals("https://h/t?lang=en&fmt=vtt", YouTubeStreams.asWebVtt("https://h/t?lang=en"))
    }

    @Test fun selectionAddsSoundOnlyToAVideoOnlyPicture() {
        val dash = YouTubeStreams.select(videos, audios, emptyList(), 1080, "en")!!
        assertEquals("v1080avc", dash.video.url)
        assertEquals(listOf("a-en-aac", "a-es"), dash.audio.map { it.url })
        assertEquals(listOf(2160, 1080, 720, 360), dash.heights)
        val muxedOnly = YouTubeStreams.select(videos, emptyList(), emptyList(), 1080, null)!!
        assertEquals("m360", muxedOnly.video.url)
        assertEquals(emptyList<Audio>(), muxedOnly.audio)
        assertNull(YouTubeStreams.select(emptyList(), audios, emptyList(), 1080, null))
    }
}
