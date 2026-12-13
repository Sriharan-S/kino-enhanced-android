package me.sriharan.kino.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Windows 0.6.0's volume, boost and subtitle-option rules, ported (VolumeRules, SubtitleOptions). */
class VolumeAndSubtitleOptionsTest {
    @Test fun sliderPastHundredAsksUntilAccepted() {
        assertEquals(VolumeChange(100.0, warn = true), VolumeRules.slider(150.0, boostAccepted = false))
        assertEquals(VolumeChange(150.0, warn = false), VolumeRules.slider(150.0, boostAccepted = true))
        assertEquals(VolumeChange(80.0, warn = false), VolumeRules.slider(80.0, boostAccepted = false))
        assertEquals(VolumeChange(200.0, warn = false), VolumeRules.slider(900.0, boostAccepted = true))
    }

    @Test fun boostAnywaySetsTheValueDraggedToOnTheGrid() {
        assertEquals(150.0, VolumeRules.boostTo(151.0), 0.0)
        assertEquals(105.0, VolumeRules.boostTo(101.0), 0.0)
        assertEquals(200.0, VolumeRules.boostTo(260.0), 0.0)
    }

    @Test fun keysStopAtHundredWithoutTheYes() {
        assertEquals(100.0, VolumeRules.nudge(100.0, 1, boostAccepted = false), 0.0)
        assertEquals(100.0, VolumeRules.nudge(97.0, 1, boostAccepted = false), 0.0)
        assertEquals(105.0, VolumeRules.nudge(100.0, 1, boostAccepted = true), 0.0)
        assertEquals(90.0, VolumeRules.nudge(93.0, -1, boostAccepted = false), 0.0)
        assertEquals(0.0, VolumeRules.nudge(2.0, -1, boostAccepted = false), 0.0)
    }

    @Test fun startsNeverBoosted() {
        assertEquals(100.0, VolumeRules.atStart(180.0), 0.0)
        assertEquals(60.0, VolumeRules.atStart(60.0), 0.0)
        assertEquals(100.0, VolumeRules.atStart(Double.NaN), 0.0)
    }

    @Test fun indicatorTexts() {
        assertEquals("Volume 85%", VolumeRules.indicator(85.0, muted = false))
        assertEquals("Volume 150% (boost)", VolumeRules.indicator(150.0, muted = false))
        assertEquals("Muted", VolumeRules.indicator(150.0, muted = true))
    }

    @Test fun subtitleOptionsFollowWhatIsShown() {
        assertEquals(SubtitleOptions.ALL, SubtitleOptions.of(youTube = false, showing = true, picture = false))
        val none = SubtitleOptions.of(youTube = false, showing = false, picture = false)
        assertTrue(none.source)
        assertFalse(none.timing || none.text || none.size || none.position)
        assertEquals(SubtitleOptions.NONE_REASON, none.reason)
        val picture = SubtitleOptions.of(youTube = false, showing = true, picture = true)
        assertTrue(picture.timing && picture.size && picture.position)
        assertFalse(picture.text)
        assertFalse(SubtitleOptions.of(youTube = true, showing = true, picture = false).source)
        assertNull(SubtitleOptions.ALL.reason)
    }

    @Test fun pictureSubtitlesScaleWithTheSize() {
        val props = SubtitleStyle(size = 69.0).mpvProperties(0.0, picture = true).toMap()
        assertEquals("1.5", props["sub-scale"])
        assertEquals("1", SubtitleStyle(size = 69.0).mpvProperties(0.0).toMap()["sub-scale"])
        assertTrue(SubtitleStyle.isPictureCodec("hdmv_pgs_subtitle"))
        assertFalse(SubtitleStyle.isPictureCodec("subrip"))
    }
}
