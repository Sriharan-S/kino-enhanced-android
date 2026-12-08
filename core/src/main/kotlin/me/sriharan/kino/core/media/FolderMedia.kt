package me.sriharan.kino.core.media

/**
 * Folders and "Match my files" (wiki Reference-Playlist-and-Media §4.2, §5.3): which of a folder's entries count, in
 * which order, and the texts afterwards.
 */
object FolderMedia {
    /** One entry of a folder's top level: its display name, MIME type (null if unknown) and whether it is a folder. */
    data class Entry<T>(val name: String, val mime: String?, val isFolder: Boolean, val ref: T)

    /** A file counts when its extension is a media one, or its MIME type is video or audio (the web's rule). */
    fun isMedia(name: String, mime: String?): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot >= 0 && name.substring(dot) in MediaMatch.mediaExtensions) return true
        return mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"))
    }

    /** The folder's media files, top level only (subfolders are skipped), in natural order (§4.5). */
    fun <T> pick(entries: List<Entry<T>>): List<Entry<T>> =
        entries.filter { !it.isFolder && isMedia(it.name, it.mime) }.sortedWith { a, b -> MediaMatch.naturalCompare(a.name, b.name) }

    /** The folder's subtitle files (top level), for "Next to the video" (C-17.2). */
    fun <T> subtitles(entries: List<Entry<T>>): List<Entry<T>> = entries.filter { !it.isFolder && BesideSubtitles.isSubtitle(it.name) }

    /** Only subtitle files were picked: they wait for their video (C-17.2). */
    const val SUBTITLES_KEPT = "Subtitle files are offered under Subtitles when their video plays."

    const val EMPTY_FOLDER = "No media files in that folder."
    const val NOTHING_TO_MATCH = "There are no files on the playlist to match yet."

    /** After matching without adding: how many local items have a file here (§5.3). */
    fun matched(matched: Int, local: Int): String = if (local == 0) NOTHING_TO_MATCH else "Matched $matched of $local items."

    /** While files are read (Windows' and the web's texts). */
    fun reading(i: Int, n: Int, name: String): String = if (n == 1) "Reading $name…" else "Reading $i of $n: $name"
}
