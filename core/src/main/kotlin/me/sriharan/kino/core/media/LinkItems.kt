package me.sriharan.kino.core.media

import java.net.URI
import java.net.URLDecoder

/** Links added by hand (wiki Reference-Playlist-and-Media §4.4, §13): what may be added and the name it gets. */
object LinkItems {
    private val httpLink = Regex("""^https?://\S+$""", RegexOption.IGNORE_CASE)

    /** A YouTube link or id, or an http(s) link with no spaces (the web's rule). */
    fun isAddable(text: String): Boolean {
        val t = text.trim()
        return YouTube.videoId(t) != null || httpLink.matches(t)
    }

    /** The last non-empty path segment, URL-decoded, cut to 200 characters; else the host name; else the link. */
    fun name(url: String): String {
        val u = try {
            URI(url.trim())
        } catch (_: Exception) {
            return url.trim().take(200)
        }
        val segment = (u.rawPath ?: "").split('/').lastOrNull { it.isNotEmpty() }
        if (segment != null) {
            val decoded = try {
                URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                segment
            }
            if (decoded.isNotBlank()) return decoded.take(200)
        }
        return u.host ?: url.trim().take(200)
    }
}
