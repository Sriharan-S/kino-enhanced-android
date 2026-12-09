package me.sriharan.kino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** The saved diagnostics file (wiki Reference-Subtitles-View-and-Storage §8.2). */
class DiagReportTest {
    @Test
    fun file_name_as_windows() {
        val at = LocalDateTime.of(2026, 12, 8, 21, 4, 5)
        assertEquals("kino-diagnostics-7K3QXM-20261208-210405.txt", DiagReport.fileName("7K3QXM", at))
        assertEquals("kino-diagnostics-none-20261208-210405.txt", DiagReport.fileName(null, at))
    }

    @Test
    fun header_lines() {
        val h = DiagReport.header("0.2.0", "Android 14, API 34, Google Pixel 8", "140.0.7339.0", "7K3QXM", "Aurora", "a1b2c3d4e5", "viewer", 12.345, 48.0, -20.0)
        assertEquals("Kino for Android 0.2.0 (Android 14, API 34, Google Pixel 8)", h[0])
        assertEquals("Android System WebView 140.0.7339.0", h[1])
        assertEquals("screen 7K3QXM · theatre Aurora · me a1b2c3 (viewer)", h[2])
        assertEquals("clock offset 12.3 ms · rtt 48.0 ms · personal offset -20 ms", h[3])
        assertTrue(DiagReport.header("0.2.0", "x", null, null, null, null, "not in a screen", 0.0, Double.NaN, 0.0)[1].endsWith("not available"))
    }

    @Test
    fun roles_and_the_saved_line() {
        assertEquals("host", DiagReport.role(true, isHost = true, actingHost = false))
        assertEquals("acting host", DiagReport.role(true, isHost = false, actingHost = true))
        assertEquals("viewer", DiagReport.role(true, isHost = false, actingHost = false))
        assertEquals("not in a screen", DiagReport.role(false, isHost = false, actingHost = false))
        assertEquals("Saved 120 entries to kino-diagnostics-none-20261208-210405.txt.", DiagReport.saved(120, "kino-diagnostics-none-20261208-210405.txt"))
    }

    @Test
    fun the_log_carries_the_header_and_scrubs_names() {
        Diag.add("test", "recv " + Diag.short(kotlinx.serialization.json.buildJsonObject { put("name", kotlinx.serialization.json.JsonPrimitive("Asha")) }))
        val text = Diag.text(listOf("Kino for Android 0.2.0 (x)"))
        assertTrue(text.startsWith("# Kino for Android 0.2.0 (x)\n"))
        assertTrue(!text.contains("Asha"))
    }

    /** C-6.11: the code only for screen.invite holders, "screen" for anyone else (as Windows). */
    @Test
    fun the_code_only_for_invite_holders() {
        assertEquals("7K3QXM", DiagReport.codeFor(canInvite = true, code = "7K3QXM"))
        assertEquals("screen", DiagReport.codeFor(canInvite = false, code = "7K3QXM"))
        val at = LocalDateTime.of(2026, 12, 8, 21, 4, 5)
        assertEquals("kino-diagnostics-screen-20261208-210405.txt", DiagReport.fileName(DiagReport.codeFor(false, "7K3QXM"), at))
    }
}
