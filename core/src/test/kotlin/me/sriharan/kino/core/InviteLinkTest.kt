package me.sriharan.kino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinkTest {
    @Test
    fun parses_app_web_and_short_forms() {
        for (text in listOf(
            "kino://join/aurora/7K3QXM",
            "kino://join/aurora/7K3QXM/",
            "https://kino.sriharan.me/join#aurora/7K3QXM",
            "https://app.kino.sriharan.me/#aurora/7K3QXM", // web app link
            "https://kino-directory.srie.workers.dev/join#aurora/7K3QXM", // old addresses still parse
            "https://kino-directory.srie.workers.dev/join/#aurora/7k3qxm",
            "https://kino-web.srie.workers.dev/#aurora/7K3QXM", // web app link
            "  aurora/7k3qxm  ",
        )) {
            val link = InviteLink.tryParse(text)
            assertNotNull(text, link)
            assertEquals(text, "aurora", link!!.theatreId)
            assertEquals(text, "7K3QXM", link.code)
        }
    }

    @Test
    fun normalises_look_alike_characters_like_the_theatre() {
        assertEquals("10A1B0", InviteLink.tryParse("kino://join/nova/IoaLbO")!!.code)
    }

    @Test
    fun rejects_anything_else() {
        for (text in listOf(
            "kino://join/aurora/7K3QX", // too short
            "kino://join/aurora/7K3QXMM", // too long
            "kino://join/aurora/7K3QXU", // U is not in Crockford base32
            "kino://join/9aurora/7K3QXM", // theatre ids start with a letter
            "kino://watch/aurora/7K3QXM",
            "http://evil.example/join#aurora/7K3QXM", // web form must be https
            "kino://join/aurora/7K3QXM?x=<script>",
            "C:\\Videos\\movie.mkv",
            "",
        )) assertNull(text, InviteLink.tryParse(text))
    }

    @Test
    fun builds_both_link_forms() {
        val link = InviteLink("aurora", "7K3QXM")
        assertEquals("kino://join/aurora/7K3QXM", link.appLink)
        assertEquals("https://kino.sriharan.me/join#aurora/7K3QXM", link.webLink)
        assertEquals(link, InviteLink.tryParse(link.webLink))
    }

    @Test
    fun typed_codes_ignore_spaces_dashes_and_case() {
        for ((typed, code) in listOf(
            " 7k3 qxm " to "7K3QXM",
            "7K3-QXM" to "7K3QXM",
            "s7k3qx" to "S7K3QX",
            "1oil23" to "101123",
        )) assertEquals(typed, code, InviteLink.normaliseCode(typed))
    }
}
