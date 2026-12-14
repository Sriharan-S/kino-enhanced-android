package me.sriharan.kino.core.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** The run's log file (Windows 0.6.1's rules, Android 0.5.0): what never reaches it, its lines, and what is kept. */
class LogTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun linksKeepHostAndPathButNotTheirSecrets() {
        assertEquals(
            "https://drive.usercontent.google.com/download?id=abc&export=download&confirm=***&uuid=***",
            LogText.url("https://drive.usercontent.google.com/download?id=abc&export=download&confirm=t&uuid=123-456"),
        )
        assertEquals("https://cdn.example.com/f.mkv?sig=***&expires=9", LogText.url("https://user:pw@cdn.example.com/f.mkv?sig=SECRET&expires=9"))
        assertEquals("https://cdn.example.com/a/b.mp4", LogText.hostAndPath("https://cdn.example.com/a/b.mp4?token=x"))
        assertEquals("a file (.mkv)", LogText.url("content://com.android.providers/document/Film.mkv"))
        assertEquals("a file (.mkv)", LogText.url("/storage/emulated/0/Film.mkv"))
        assertEquals("cdn.example.com", LogText.host("https://cdn.example.com/x"))
    }

    @Test fun invitesTokensAndKeysNeverShow() {
        assertEquals("GET https://t.example/screens/***/subs", LogText.scrub("GET https://t.example/screens/7K3QXM/subs"))
        assertEquals("resolve https://t.example/resolve/***", LogText.scrub("resolve https://t.example/resolve/7K3QXM"))
        assertEquals("https://kino.sriharan.me/join#***", LogText.scrub("https://kino.sriharan.me/join#aurora/7K3QXM"))
        assertEquals("""{"code":"***","token":"***","x":1}""", LogText.scrub("""{"code":"7K3QXM","token":"abc","x":1}"""))
        assertEquals("Authorization: Bearer ***", LogText.scrub("Authorization: Bearer abcdefghijklmnop"))
        assertEquals("Set-Cookie: ***", LogText.scrub("Set-Cookie: NID=123; path=/"))
        LogText.addSecret("GIPHYKEY12345678")
        assertEquals("key *** in text", LogText.scrub("key GIPHYKEY12345678 in text"))
        assertEquals(
            "https://rr1.googlevideo.com/videoplayback?…",
            LogText.scrub("https://rr1.googlevideo.com/videoplayback?ip=1.2.3.4&sig=x"),
        )
    }

    @Test fun aLineHasTheTimeOffsetLevelAndArea() {
        val at = OffsetDateTime.of(2026, 12, 13, 15, 45, 42, 123_000_000, ZoneOffset.ofHoursMinutes(5, 30))
        assertEquals("2026-12-13T10:15:42.123Z +05:30 WARN  player   text", LogText.line(at, LogLevel.WARN, "player", "text"))
        assertEquals("2026-12-13T10:15:42.123Z +05:30 ERROR crash    a\n    b", LogText.line(at, LogLevel.ERROR, "crash", "a\nb"))
    }

    @Test fun namesInMenuWordsAreHidden() {
        assertEquals("Yes, make … the host", LogText.redact("Yes, make Alex the host", listOf("Alex", null)))
    }

    @Test fun keepsTheLastTenRunsAndFiftyMegabytes() {
        val dir = tmp.newFolder("logs")
        val files = (1..12).map { i -> File(dir, "kino-202612${10 + i}-101500-$i.log").apply { writeText("x") } }
        val current = File(dir, "kino-20261230-101500-99.log")
        LogFiles.prune(dir, keep = current)
        // Nine old ones and the new one make ten.
        assertEquals(files.takeLast(9).map { it.name }.toSet(), LogFiles.logs(dir).map { it.name }.toSet())
        File(dir, "kino-20261231-000000-1.log").writeBytes(ByteArray(40))
        LogFiles.prune(dir, keep = current, maxTotal = 41)
        assertTrue(File(dir, "kino-20261231-000000-1.log").exists())
        assertEquals(2, LogFiles.logs(dir).size) // the big one and the newest small one: 41 bytes
    }

    @Test fun aRunsFileIsWrittenAndACrashIsSeenNextTime() {
        val dir = tmp.newFolder("run")
        val f = KinoLog.start(dir, 4242, LocalDateTime.of(2026, 12, 13, 10, 15, 42))!!
        assertEquals("kino-20261213-101542-4242.log", f.name)
        KinoLog.info("player", "load https://x.example/screens/ABCDEF/v")
        KinoLog.fatal("crash", "uncaught on thread main: boom")
        KinoLog.stop()
        val tail = LogFiles.tail(f)
        assertEquals(2, tail.size)
        assertTrue(tail[0].endsWith("INFO  player   load https://x.example/screens/***/v"))
        assertTrue(LogFiles.crashed(tail))
        assertFalse(LogFiles.crashed(tail.take(1)))
    }

    @Test fun aFullFileKeepsOnlyErrors() {
        val f = tmp.newFile("big.log")
        val w = LogWriter(f, maxBytes = 200)
        repeat(5) { w.enqueue("INFO line $it " + "x".repeat(40), LogLevel.INFO, false) }
        w.enqueue("2026 ERROR something", LogLevel.ERROR, true)
        assertTrue(w.flush(2000))
        w.close(1000)
        val text = f.readText()
        assertTrue(text.contains("only errors are written from here on"))
        assertTrue(text.contains(" ERROR something"))
        assertFalse(text.contains("line 4"))
    }
}
