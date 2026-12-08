package me.sriharan.kino.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Folders and Match my files (wiki Reference-Playlist-and-Media §4.2, §5.3). */
class FolderMediaTest {
    private fun e(name: String, mime: String? = null, folder: Boolean = false) = FolderMedia.Entry(name, mime, folder, name)

    @Test
    fun media_by_extension_or_mime_type() {
        assertTrue(FolderMedia.isMedia("Film.MKV", null))
        assertTrue(FolderMedia.isMedia("song.opus", "application/octet-stream"))
        assertTrue(FolderMedia.isMedia("clip", "video/mp4"))
        assertTrue(FolderMedia.isMedia("clip", "audio/ogg"))
        assertFalse(FolderMedia.isMedia("notes.txt", "text/plain"))
        assertFalse(FolderMedia.isMedia("Film.srt", null))
        assertFalse(FolderMedia.isMedia("noextension", null))
    }

    @Test
    fun top_level_media_only_in_natural_order() {
        val picked = FolderMedia.pick(
            listOf(
                e("Show EP10.mkv"), e("Extras", "vnd.android.document/directory", folder = true), e("Show EP2.mkv"),
                e("readme.txt", "text/plain"), e("Show EP1.mkv"), e("cover.jpg", "image/jpeg"),
            ),
        )
        assertEquals(listOf("Show EP1.mkv", "Show EP2.mkv", "Show EP10.mkv"), picked.map { it.name })
    }

    @Test
    fun the_texts() {
        assertEquals("Matched 2 of 3 items.", FolderMedia.matched(2, 3))
        assertEquals("There are no files on the playlist to match yet.", FolderMedia.matched(0, 0))
        assertEquals("Reading Film.mkv…", FolderMedia.reading(1, 1, "Film.mkv"))
        assertEquals("Reading 2 of 5: Film.mkv", FolderMedia.reading(2, 5, "Film.mkv"))
        assertEquals("No media files in that folder.", FolderMedia.EMPTY_FOLDER)
    }
}
