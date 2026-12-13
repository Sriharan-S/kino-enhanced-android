package me.sriharan.kino.core.log

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** The log folder's files (Windows 0.6.1 `LogFiles`): names, what is kept, and a previous run's end. */
object LogFiles {
    const val KEEP_RUNS = 10
    const val MAX_TOTAL_BYTES = 50L * 1024 * 1024
    const val MAX_FILE_BYTES = 20L * 1024 * 1024

    /** Lines of a run that didn't end normally that saved diagnostics include. */
    const val TAIL_LINES = 40

    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)

    /** "kino-20261213-101542-4242.log" (local time, the process id). */
    fun nameFor(local: LocalDateTime, pid: Int): String = "kino-${stamp.format(local)}-$pid.log"

    /** The run logs in [folder], newest first (by name, which starts with the time). */
    fun logs(folder: File): List<File> =
        (folder.listFiles { f -> f.isFile && f.name.startsWith("kino-") && f.name.endsWith(".log") } ?: emptyArray())
            .sortedByDescending { it.name }

    /**
     * Deletes old runs: logs beyond the newest [keepRuns] (counting [keep], the new one), then the oldest until the
     * folder is within [maxTotal]. [keep] is never deleted. Best effort.
     */
    fun prune(folder: File, keep: File? = null, keepRuns: Int = KEEP_RUNS, maxTotal: Long = MAX_TOTAL_BYTES) {
        runCatching {
            val logs = logs(folder)
            val kept = { f: File -> keep != null && f.absolutePath == keep.absolutePath }
            val room = if (keep != null && logs.none(kept)) keepRuns - 1 else keepRuns
            logs.filterNot(kept).drop(maxOf(0, room)).forEach { it.delete() }
            var rest = logs(folder).sortedBy { it.name }
            var total = rest.sumOf { it.length() }
            for (f in rest) {
                if (total <= maxTotal) break
                if (kept(f)) continue
                total -= f.length()
                f.delete()
            }
        }
    }

    /** The last [n] lines of [file] (a stack's indented lines count too), or none. */
    fun tail(file: File, n: Int = TAIL_LINES): List<String> = runCatching {
        // Only the end is read: a log can be 20 MB.
        val len = file.length()
        val from = maxOf(0L, len - 64 * 1024)
        file.inputStream().use { input ->
            input.skip(from)
            val text = input.readBytes().toString(Charsets.UTF_8)
            val lines = text.split('\n').map { it.trimEnd('\r') }.filter { it.isNotEmpty() }
            (if (from > 0) lines.drop(1) else lines).takeLast(n)
        }
    }.getOrDefault(emptyList())

    /** A run whose log has a `FATAL` line (an uncaught exception was written) crashed. */
    fun crashed(tail: List<String>): Boolean = tail.any { it.contains(" FATAL ") }
}

/**
 * The run's log file (Windows 0.6.1, wiki Reference-Subtitles-View-and-Storage §8.2a, Android §8.3): one file per run,
 * written by a background thread from a queue (at most [QUEUE_LIMIT] lines; quiet lines are counted and dropped when
 * it is full, warnings never are), flushed at least once a second and at once for warnings, errors, crashes and the
 * `ui` lines. Never shown in Kino; saved diagnostics include its end. Every line goes through [LogText.scrub].
 */
object KinoLog {
    const val QUEUE_LIMIT = 20_000

    @Volatile private var writer: LogWriter? = null

    /** The file this run writes, or null before [start] (or when the folder couldn't be used). */
    val file: File? get() = writer?.file

    /** Starts the run's log in [folder]: prunes old runs and opens a new file. Returns the file, or null. */
    @Synchronized
    fun start(folder: File, pid: Int, now: LocalDateTime = LocalDateTime.now()): File? {
        writer?.let { return it.file }
        return runCatching {
            folder.mkdirs()
            var f = File(folder, LogFiles.nameFor(now, pid))
            var n = 2
            while (f.exists()) f = File(folder, LogFiles.nameFor(now, pid).removeSuffix(".log") + "-${n++}.log")
            LogFiles.prune(folder, keep = f)
            writer = LogWriter(f)
            f
        }.getOrNull()
    }

    fun debug(area: String, text: String) = write(LogLevel.DEBUG, area, text)
    fun info(area: String, text: String) = write(LogLevel.INFO, area, text)
    fun warn(area: String, text: String) = write(LogLevel.WARN, area, text)
    fun error(area: String, text: String) = write(LogLevel.ERROR, area, text)

    /** What the person did (a button, a sheet, a dialog): written at once, so a crash right after still has it. */
    fun ui(text: String) = write(LogLevel.INFO, "ui", text, atOnce = true)

    fun exception(area: String, e: Throwable, context: String? = null, level: LogLevel = LogLevel.ERROR) =
        write(level, area, (context?.let { "$it: " } ?: "") + LogText.exception(e))

    fun write(level: LogLevel, area: String, text: String, atOnce: Boolean = false) {
        val w = writer ?: return
        val line = runCatching { LogText.line(OffsetDateTime.now(), level, area, text) }.getOrNull() ?: return
        w.enqueue(line, level, atOnce || level >= LogLevel.WARN || area == "ui")
    }

    /** A crash: written and flushed before returning (at most [timeoutMs]); appended directly if the thread is stuck. */
    fun fatal(area: String, text: String, timeoutMs: Long = 1500) {
        val w = writer ?: return
        val line = LogText.line(OffsetDateTime.now(), LogLevel.FATAL, area, text)
        w.enqueue(line, LogLevel.FATAL, true)
        if (!w.flush(timeoutMs)) w.appendDirect(line)
    }

    fun flush(timeoutMs: Long = 1000): Boolean = writer?.flush(timeoutMs) ?: true

    /** Closes the file (tests; a real run ends with the process). */
    @Synchronized
    fun stop(timeoutMs: Long = 1000) {
        writer?.close(timeoutMs)
        writer = null
    }
}

/** The background writer behind [KinoLog] (one per run). */
class LogWriter(val file: File, private val maxBytes: Long = LogFiles.MAX_FILE_BYTES, private val queueLimit: Int = KinoLog.QUEUE_LIMIT) {
    private val queue = LinkedBlockingQueue<String>()
    private val queued = AtomicInteger()
    private val droppedUnnoted = AtomicLong()
    private val lock = Object()
    private val out: Writer = OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8)
    private var size = file.length()
    @Volatile private var urgent = false
    @Volatile private var closing = false
    @Volatile private var closed = false
    @Volatile private var capped = false
    private val wake = Object()
    private val thread = Thread(::run, "kino-log").apply {
        isDaemon = true
        priority = Thread.MIN_PRIORITY + 1
        start()
    }

    fun enqueue(line: String, level: LogLevel, atOnce: Boolean) {
        if (closed) return
        if (queued.incrementAndGet() > queueLimit && level < LogLevel.WARN) {
            queued.decrementAndGet()
            droppedUnnoted.incrementAndGet()
            return
        }
        queue.add(line)
        if (atOnce) {
            urgent = true
            synchronized(wake) { wake.notifyAll() }
        }
    }

    /** Waits until everything queued is on disk (at most [timeoutMs]); false if it took longer. */
    fun flush(timeoutMs: Long): Boolean {
        if (closed || Thread.currentThread() === thread) return true
        urgent = true
        synchronized(wake) { wake.notifyAll() }
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < until) {
            if (queued.get() == 0) return true
            Thread.sleep(5)
        }
        return queued.get() == 0
    }

    /** Appends a line without the writer thread (a crash where it didn't answer in time). */
    fun appendDirect(line: String) {
        runCatching { FileOutputStream(file, true).use { it.write((line + "\n").toByteArray()) } }
    }

    fun close(timeoutMs: Long) {
        closing = true
        synchronized(wake) { wake.notifyAll() }
        thread.join(timeoutMs)
    }

    private fun run() {
        try {
            while (true) {
                synchronized(wake) { if (!urgent && !closing) wake.wait(1000) } // at least once a second
                val wasClosing = closing
                urgent = false
                val n = drain()
                synchronized(lock) { out.flush() }
                queued.addAndGet(-n) // only once on disk, so flush() never returns early
                if (wasClosing && queue.isEmpty()) break
            }
        } catch (_: Exception) {
            // The disk refused (or the thread was stopped): nothing more is written.
        } finally {
            closed = true
            runCatching { synchronized(lock) { out.close() } }
        }
    }

    private fun drain(): Int = synchronized(lock) {
        var n = 0
        while (true) {
            val line = queue.poll() ?: break
            n++
            val error = line.contains(" FATAL ") || line.contains(" ERROR ")
            if (capped && !error) continue
            if (!capped && size + line.length > maxBytes) {
                capped = true
                writeLine(LogText.line(OffsetDateTime.now(), LogLevel.WARN, "log", "this file reached ${maxBytes / (1024 * 1024)} MB: only errors are written from here on"))
            }
            if (capped && size > maxBytes + 1024 * 1024) continue
            val dropped = droppedUnnoted.getAndSet(0)
            if (dropped > 0) writeLine(LogText.line(OffsetDateTime.now(), LogLevel.WARN, "log", "$dropped lines dropped (too many at once)"))
            writeLine(line)
        }
        n
    }

    private fun writeLine(line: String) {
        out.write(line)
        out.write("\n")
        size += line.length + 1
    }
}
