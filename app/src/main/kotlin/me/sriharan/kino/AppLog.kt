package me.sriharan.kino

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import me.sriharan.kino.core.log.KinoLog
import me.sriharan.kino.core.log.LogFiles
import me.sriharan.kino.core.log.LogText
import java.io.File

/**
 * The run's log file on Android (0.5.0, Windows 0.6.1's log; wiki Reference-Subtitles-View-and-Storage §8.3): one file
 * per run in the app's private storage (`files/logs`, never backed up, gone with the app), the last ten runs and at most
 * 50 MB kept. Never shown in Kino: Save diagnostics adds its end, and the end of the previous run's log when that run
 * crashed. An uncaught exception is written (and flushed) before the process ends, then handed to the handler that was
 * there before (Android's crash dialog).
 */
object AppLog {
    /** How the previous run ended when it didn't end normally ("a crash", "not responding (ANR)", …), or null. */
    @Volatile var previousEnd: String? = null
        private set

    /** The previous run's last lines, when it didn't end normally. */
    @Volatile var previousTail: List<String> = emptyList()
        private set

    fun folder(context: Context) = File(context.filesDir, "logs")

    fun start(app: KinoApplication) {
        val folder = folder(app)
        val previous = LogFiles.logs(folder).firstOrNull()
        val file = KinoLog.start(folder, Process.myPid()) ?: return
        LogText.addSecret(BuildConfig.GIPHY_API_KEY)
        installCrashHandler()
        KinoLog.info(
            "start",
            "Kino for Android ${app.version} (${BuildConfig.BUILD_TYPE}) · pid ${Process.myPid()} · Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT} · " +
                "${Build.MANUFACTURER} ${Build.MODEL} · ${Build.SUPPORTED_ABIS.firstOrNull() ?: "?"} · ${Runtime.getRuntime().availableProcessors()} CPUs · " +
                "heap ${Runtime.getRuntime().maxMemory() / (1024 * 1024)} MB · log ${file.name}",
        )
        // Why the last run ended: Android says (11 and later); before, only a crash Kino wrote itself shows.
        val reason = lastExitReason(app)
        reason?.let { KinoLog.info("start", "the previous run ended: $it") }
        if (previous != null && previous.absolutePath != file.absolutePath) {
            val tail = LogFiles.tail(previous)
            val crashed = LogFiles.crashed(tail)
            val abnormal = reason?.let(::isAbnormal) ?: crashed
            if (abnormal || crashed) {
                previousEnd = reason ?: "a crash"
                previousTail = tail
                KinoLog.warn("start", "the previous run (${previous.name}) didn't end normally: its last ${tail.size} lines go with saved diagnostics")
            }
        }
    }

    private fun installCrashHandler() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { KinoLog.fatal("crash", "uncaught on thread ${thread.name}: ${LogText.exception(e)}") }
            if (before != null) before.uncaughtException(thread, e) else {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    private val abnormalWords = listOf("crash", "not responding", "failed to start", "native")

    private fun isAbnormal(reason: String) = abnormalWords.any { reason.contains(it) }

    /** The previous run's end as Android recorded it, in words, or null (Android 10 and older, or none recorded). */
    private fun lastExitReason(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val info = runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
                .getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull()
        }.getOrNull() ?: return null
        val words = when (info.reason) {
            ApplicationExitInfo.REASON_CRASH -> "a crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "a native crash (the player or a driver)"
            ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "closed by Android for memory"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the user"
            ApplicationExitInfo.REASON_USER_STOPPED -> "stopped by the user"
            ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
            ApplicationExitInfo.REASON_SIGNALED -> "ended by a signal"
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "a permission changed"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "a dependency stopped"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "too much battery or CPU"
            else -> "reason ${info.reason}"
        }
        return words
    }

    /** The end of this run's log, for Save diagnostics. */
    fun runTail(lines: Int): List<String> {
        KinoLog.flush(500)
        return KinoLog.file?.let { LogFiles.tail(it, lines) } ?: emptyList()
    }
}
