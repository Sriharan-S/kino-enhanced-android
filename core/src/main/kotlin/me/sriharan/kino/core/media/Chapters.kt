package me.sriharan.kino.core.media

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One row of the Chapters list: its start, the time as shown, and its name. */
data class ChapterRow(val index: Int, val time: Double, val timeText: String, val title: String) {
    /** What TalkBack says for the row: "Chapter 3, Opening titles, 00:04:12". */
    val accessibleName: String get() = "Chapter ${index + 1}, $title, $timeText"
}

/**
 * The Chapters list (Windows 0.6.0/0.6.1 `ChapterList`, wiki Reference-Player-Layout §9a, C-12.16): only for items with
 * chapters. Each row has a picture 160 dp wide and as tall as its own shape, the start time and the name; the Chapters
 * button names the chapter playing.
 */
object Chapters {
    /** How far into a chapter its picture is taken: past a fade from black, not into the next chapter. */
    const val THUMB_OFFSET = 3.0

    /** The pictures' width (dp); each row is as tall as its picture. */
    const val THUMB_WIDTH = 160.0

    /** The rows in time order: unknown times left out, an untitled one is "Chapter n", times as on the seek bar. */
    fun rows(chapters: List<Pair<Double, String?>>): List<ChapterRow> =
        chapters.filter { it.first.isFinite() && it.first >= 0 }.sortedBy { it.first }.mapIndexed { i, (time, title) ->
            ChapterRow(i, time, TimeText.clock(time), title?.trim()?.takeIf { it.isNotEmpty() } ?: "Chapter ${i + 1}")
        }

    /** The chapter playing at [position] (the last one started), or -1 before the first. */
    fun current(rows: List<ChapterRow>, position: Double?): Int {
        val p = position ?: return -1
        var found = -1
        for (r in rows) if (r.time <= p + 0.001) found = r.index
        return found
    }

    /** A picture's height at [width] for its [aspect] (16:9 → 90, 2.35:1 → 68 at 160); 16:9 when unknown or unlikely. */
    fun thumbHeight(width: Double, aspect: Double?): Int {
        val a = aspect?.takeIf { it.isFinite() && it in 0.5..4.0 } ?: (16.0 / 9)
        return (width / a).roundToInt()
    }

    /** The Chapters button's label: the chapter playing, or "Chapters" before the first one. */
    fun buttonText(rows: List<ChapterRow>, current: Int): String = rows.getOrNull(current)?.title ?: "Chapters"

    /** Its accessible name: "Chapters, now: Opening titles", or "Chapters". */
    fun buttonName(rows: List<ChapterRow>, current: Int): String =
        rows.getOrNull(current)?.let { "Chapters, now: ${it.title}" } ?: "Chapters"

    /** Where a chapter's picture is taken: [THUMB_OFFSET] in, at most halfway to the next chapter, before the end. */
    fun thumbTime(rows: List<ChapterRow>, index: Int, duration: Double?): Double {
        val start = rows[index].time
        val d = duration?.takeIf { it.isFinite() && it > 0 }
        val next = rows.getOrNull(index + 1)?.time ?: d ?: (start + 2 * THUMB_OFFSET)
        var t = start + min(THUMB_OFFSET, max(0.0, next - start) / 2)
        if (d != null) t = min(t, max(0.0, d - 0.5))
        return max(0.0, t)
    }

    /** The list's title: "Chapters (n)", or with "you can't seek in this screen" when the rows can't be tapped. */
    fun title(count: Int, canSeek: Boolean): String = if (canSeek) "Chapters ($count)" else "Chapters ($count) · you can't seek in this screen"
}
