package me.sriharan.kino.core.media

import java.net.URI

/** Playing alone, outside a screen (wiki Reference-Playlist-and-Media §15), as the web's `core/solo.ts`. */
object Solo {
    private val httpLink = Regex("""^https?://\S+$""", RegexOption.IGNORE_CASE)

    const val YOUTUBE_ALONE = "YouTube videos play only in a screen. Create one; it can be just you."

    /** A link to play alone, as the screen's link dialog keeps it; null when it isn't a full http(s) link. */
    fun link(text: String): String? {
        val t = text.trim()
        if (!httpLink.matches(t)) return null
        return try {
            val u = URI(t)
            if (u.host.isNullOrEmpty()) null else u.toString()
        } catch (_: Exception) {
            null
        }
    }

    /** The Play a link dialog's state for [text]: whether Play is enabled, and the error to show. */
    fun check(text: String): Pair<Boolean, String?> = when {
        YouTube.videoId(text) != null -> false to YOUTUBE_ALONE
        else -> (link(text) != null) to null
    }

    /** The toast after resuming alone (Android has no Home key: the toast's Start over restarts it). */
    fun resumedNotice(pos: Double) = "Resumed at ${ResumePositions.short(pos)}"

    /** The lobby row's title: the file name, or the whole link. */
    fun title(name: String) = name
}
