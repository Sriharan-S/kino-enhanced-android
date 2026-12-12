package me.sriharan.kino.core.media

/** Links added by hand (wiki Reference-Playlist-and-Media §4.4, §13): what may be added and the name it gets. */
object LinkItems {
    private val httpLink = Regex("""^https?://\S+$""", RegexOption.IGNORE_CASE)

    /** A YouTube link or id, or an http(s) link with no spaces (the web's rule). */
    fun isAddable(text: String): Boolean {
        val t = text.trim()
        return YouTube.videoId(t) != null || httpLink.matches(t)
    }

    /**
     * The name a link gets before (or without) asking its server: the last non-empty path segment, URL-decoded, else the
     * host name, cleaned and at most 200 characters ([LinkName.forUrl]; the server's file name comes first when known).
     */
    fun name(url: String): String = LinkName.forUrl(url)
}
