package me.sriharan.kino

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What other apps hand Kino (C-13.6): invites, Open with, Share one or several, shared text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReceivedTest {
    private val video = Uri.parse("content://media/external/video/media/12")
    private val subs = Uri.parse("content://com.android.externalstorage.documents/document/primary%3AFilm.en.srt")

    @Test
    fun invites_open_with_and_shares() {
        assertEquals(Received.Invite("kino://join/aurora/7K3QXM"), Received.from(Intent(Intent.ACTION_VIEW, Uri.parse("kino://join/aurora/7K3QXM"))))
        assertEquals(Received.Files(listOf(video), opened = true), Received.from(Intent(Intent.ACTION_VIEW).setDataAndType(video, "video/mp4")))

        val one = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, video)
        assertEquals(Received.Files(listOf(video)), Received.from(one))

        val several = Intent(Intent.ACTION_SEND_MULTIPLE).setType("video/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(video, subs))
        assertEquals(Received.Files(listOf(video, subs)), Received.from(several))

        val text = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Big Buck Bunny https://youtu.be/aqz-KE-bpKQ")
        assertEquals(Received.Text("Big Buck Bunny https://youtu.be/aqz-KE-bpKQ"), Received.from(text))
    }

    @Test
    fun a_share_only_in_clip_data() {
        val clip = Intent(Intent.ACTION_SEND).setType("video/mp4").apply { clipData = ClipData.newRawUri("", video) }
        assertEquals(Received.Files(listOf(video)), Received.from(clip))
    }

    @Test
    fun nothing_to_use() {
        assertNull(Received.from(null))
        assertNull(Received.from(Intent(Intent.ACTION_MAIN)))
        assertNull(Received.from(Intent(Intent.ACTION_SEND_MULTIPLE).setType("video/*")))
    }
}
