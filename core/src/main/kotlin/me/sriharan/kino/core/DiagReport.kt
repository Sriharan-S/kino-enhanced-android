package me.sriharan.kino.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The saved diagnostics file (wiki Reference-Subtitles-View-and-Storage §8.2), as Windows': its name, its "# " header
 * lines and the line after saving. The log itself is [Diag].
 */
object DiagReport {
    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)

    const val TEXT = "A text log of what this phone received, sent and did in this screen (no chat, no file names). " +
        "It stays on this phone until you save it."

    /** `kino-diagnostics-{code or "none"}-{local yyyyMMdd-HHmmss}.txt` */
    fun fileName(code: String?, at: LocalDateTime): String = "kino-diagnostics-${code?.ifBlank { null } ?: "none"}-${stamp.format(at)}.txt"

    /**
     * The code for the file name and header: only for `screen.invite` holders (C-6.11, as Windows), else `screen`, so
     * a saved log never shows someone the code they may not share.
     */
    fun codeFor(canInvite: Boolean, code: String): String = if (canInvite) code else "screen"

    /** The role in the header: host, acting host, viewer, or not in a screen. */
    fun role(inScreen: Boolean, isHost: Boolean, actingHost: Boolean): String = when {
        !inScreen -> "not in a screen"
        isHost -> "host"
        actingHost -> "acting host"
        else -> "viewer"
    }

    fun header(
        version: String,
        device: String,
        webView: String?,
        code: String?,
        theatre: String?,
        selfId: String?,
        role: String,
        clockOffsetMs: Double,
        rttMs: Double,
        personalOffsetMs: Double,
    ): List<String> = listOf(
        "Kino for Android $version ($device)",
        "Android System WebView ${webView ?: "not available"}",
        "screen ${code ?: "none"} · theatre ${theatre ?: "none"} · me ${selfId?.take(6) ?: "none"} ($role)",
        String.format(Locale.ROOT, "clock offset %.1f ms · rtt %.1f ms · personal offset %.0f ms", clockOffsetMs, if (rttMs.isFinite()) rttMs else 0.0, personalOffsetMs),
    )

    fun saved(count: Int, fileName: String) = "Saved $count entries to $fileName."
}
