package me.sriharan.kino

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Open with Kino (docs §13.9): what each way in becomes ([Received.from]) and which intents Android offers Kino, read
 * from the merged manifest (video and audio files by type or extension, content and file addresses, http(s) media links;
 * never a plain web page).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpenWithTest {
    private val content = Uri.parse("content://com.android.externalstorage.documents/document/primary%3AMovies%2FFilm.mkv")
    private val media = Uri.parse("content://media/external/video/media/12")
    private val file = Uri.parse("file:///storage/emulated/0/Movies/Film.2024.1080p.mkv")
    private val subs = Uri.parse("content://com.android.externalstorage.documents/document/primary%3AMovies%2FFilm.en.srt")

    @Test
    fun view_of_a_file_is_opened_with_kino() {
        assertEquals(Received.Files(listOf(media), opened = true), Received.from(Intent(Intent.ACTION_VIEW).setDataAndType(media, "video/mp4")))
        assertEquals(Received.Files(listOf(content), opened = true), Received.from(Intent(Intent.ACTION_VIEW).setDataAndType(content, "application/octet-stream")))
        assertEquals(Received.Files(listOf(file), opened = true), Received.from(Intent(Intent.ACTION_VIEW, file)))
        assertEquals(Received.Files(listOf(content), opened = true), Received.from(Intent(Intent.ACTION_VIEW).setDataAndType(content, "audio/flac")))
    }

    @Test
    fun view_of_a_media_link_is_a_link_and_an_invite_stays_an_invite() {
        val link = "https://example.com/videos/clip.mp4?token=1"
        assertEquals(Received.Text(link), Received.from(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(link), "video/mp4")))
        assertEquals(Received.Text("http://example.com/a.mp3"), Received.from(Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com/a.mp3"))))
        assertEquals(Received.Text("https://youtu.be/aqz-KE-bpKQ"), Received.from(Intent(Intent.ACTION_VIEW, Uri.parse("https://youtu.be/aqz-KE-bpKQ"))))

        assertEquals(Received.Invite("kino://join/aurora/7K3QXM"), Received.from(Intent(Intent.ACTION_VIEW, Uri.parse("kino://join/aurora/7K3QXM"))))
        assertEquals(Received.Invite("https://kino.sriharan.me/join#aurora/7K3QXM"), Received.from(Intent(Intent.ACTION_VIEW, Uri.parse("https://kino.sriharan.me/join#aurora/7K3QXM"))))
        // The invite page itself, whatever follows /join (the App Link filter's pathPrefix).
        assertEquals(Received.Invite("https://kino.sriharan.me/join"), Received.from(Intent(Intent.ACTION_VIEW, Uri.parse("https://kino.sriharan.me/join"))))
        // The web app's invite form on another host.
        assertEquals(Received.Invite("https://app.kino.sriharan.me/#aurora/7K3QXM"), Received.from(Intent(Intent.ACTION_VIEW, Uri.parse("https://app.kino.sriharan.me/#aurora/7K3QXM"))))

        assertNull(Received.from(Intent(Intent.ACTION_VIEW, Uri.parse("ftp://example.com/a.mkv"))))
        assertNull(Received.from(Intent(Intent.ACTION_VIEW)))
    }

    @Test
    fun shares_are_shares() {
        val one = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, media)
        assertEquals(Received.Files(listOf(media), opened = false), Received.from(one))
        val several = Intent(Intent.ACTION_SEND_MULTIPLE).setType("video/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(content, subs))
        assertEquals(Received.Files(listOf(content, subs), opened = false), Received.from(several))
        val text = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://example.com/a.mp4")
        assertEquals(Received.Text("https://example.com/a.mp4"), Received.from(text))
    }

    // ---- The manifest's filters ----------------------------------------------------------------

    private fun offered(intent: Intent): Boolean {
        val pm = RuntimeEnvironment.getApplication().packageManager
        return pm.queryIntentActivities(intent.addCategory(Intent.CATEGORY_DEFAULT), PackageManager.MATCH_ALL)
            .any { it.activityInfo.name == MainActivity::class.java.name }
    }

    private fun view(uri: String, type: String? = null) =
        Intent(Intent.ACTION_VIEW).apply { if (type != null) setDataAndType(Uri.parse(uri), type) else data = Uri.parse(uri) }

    @Test
    fun kino_is_offered_for_video_and_audio_files() {
        assertTrue(offered(view("content://media/external/video/media/12", "video/mp4")))
        assertTrue(offered(view("content://media/external/audio/media/3", "audio/mpeg")))
        assertTrue(offered(view("file:///storage/emulated/0/Movies/Film.mkv", "video/x-matroska")))
        // A generic type or none: by extension, with dots in the name, in either case.
        assertTrue(offered(view("content://com.android.externalstorage.documents/document/primary%3AFilm.mkv", "application/octet-stream")))
        assertTrue(offered(view("file:///storage/emulated/0/Movies/Film.2024.1080p.mkv")))
        assertTrue(offered(view("file:///storage/emulated/0/Music/Song.FLAC")))
    }

    @Test
    fun kino_is_offered_for_media_links_and_invites_but_not_web_pages() {
        assertTrue(offered(view("https://example.com/clip.mp4", "video/mp4")))
        assertTrue(offered(view("http://example.com/song.mp3", "audio/mpeg")))
        assertTrue(offered(view("kino://join/aurora/7K3QXM")))
        assertTrue(offered(view("https://kino.sriharan.me/join#aurora/7K3QXM")))

        assertTrue(!offered(view("https://example.com/page.html")))
        assertTrue(!offered(view("https://example.com/page.html", "text/html")))
        assertTrue(!offered(view("file:///storage/emulated/0/Documents/notes.txt")))
        assertTrue(!offered(view("content://com.android.externalstorage.documents/document/primary%3Anotes.pdf", "application/pdf")))
    }
}
