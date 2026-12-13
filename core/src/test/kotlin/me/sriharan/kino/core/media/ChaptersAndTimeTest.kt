package me.sriharan.kino.core.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** Windows 0.6.0/0.6.1's chapter rows and the time remaining (C-12.15, C-12.16), ported. */
class ChaptersAndTimeTest {
    @Test fun remainingCountsDownToZero() {
        assertEquals("00:01:40", TimeText.left(100.4, 3600.0, remaining = false))
        assertEquals("−00:58:20", TimeText.left(100.0, 3600.0, remaining = true))
        assertEquals("−00:58:21", TimeText.left(99.5, 3600.0, remaining = true)) // rounded up
        assertEquals("−00:00:00", TimeText.left(3700.0, 3600.0, remaining = true))
        assertEquals("00:01:40", TimeText.left(100.0, null, remaining = true)) // unknown length: elapsed
        assertEquals("--:--:--", TimeText.clock(null))
        assertEquals("Time remaining", TimeText.leftName(true))
    }

    @Test fun rowsAreSortedAndNamed() {
        val rows = Chapters.rows(listOf(300.0 to "  Middle ", 0.0 to null, Double.NaN to "x", 900.0 to ""))
        assertEquals(listOf("Chapter 1", "Middle", "Chapter 3"), rows.map { it.title })
        assertEquals("00:05:00", rows[1].timeText)
        assertEquals("Chapter 2, Middle, 00:05:00", rows[1].accessibleName)
        assertEquals(-1, Chapters.current(rows, null))
        assertEquals(1, Chapters.current(rows, 300.0))
        assertEquals(2, Chapters.current(rows, 5000.0))
        assertEquals("Middle", Chapters.buttonText(rows, 1))
        assertEquals("Chapters", Chapters.buttonText(rows, -1))
        assertEquals("Chapters, now: Middle", Chapters.buttonName(rows, 1))
    }

    @Test fun picturesKeepTheirShape() {
        assertEquals(90, Chapters.thumbHeight(160.0, 16.0 / 9))
        assertEquals(68, Chapters.thumbHeight(160.0, 2.35))
        assertEquals(120, Chapters.thumbHeight(160.0, 4.0 / 3))
        assertEquals(90, Chapters.thumbHeight(160.0, null))
        assertEquals(90, Chapters.thumbHeight(160.0, 9.0))
    }

    @Test fun picturesAreTakenInsideTheirChapter() {
        val rows = Chapters.rows(listOf(0.0 to "a", 2.0 to "b", 100.0 to "c"))
        assertEquals(1.0, Chapters.thumbTime(rows, 0, 200.0), 1e-9) // halfway to the next
        assertEquals(5.0, Chapters.thumbTime(rows, 1, 200.0), 1e-9)
        assertEquals(100.5, Chapters.thumbTime(rows, 2, 101.0), 1e-9) // before the end
    }
}
