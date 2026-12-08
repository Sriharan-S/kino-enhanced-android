package me.sriharan.kino.core.chat

import kotlinx.coroutines.runBlocking
import me.sriharan.kino.core.net.HttpStatusException
import me.sriharan.kino.core.net.Stub
import me.sriharan.kino.core.net.Stub.json
import me.sriharan.kino.core.protocol.ChatMessage
import me.sriharan.kino.core.protocol.Gif
import me.sriharan.kino.core.protocol.ServerMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Port of the Windows client's ChatTests and GifSearchParseTests, plus the cleaning and pop-up rules. */
class ChatTest {
    private val giphyResponse = """
        { "data": [
            { "title": "Popcorn GIF", "images": {
                "fixed_height": { "url": "https://media2.giphy.com/media/abc/200.gif", "width": "356", "height": "200" },
                "fixed_width_small": { "url": "https://media2.giphy.com/media/abc/100w.gif", "width": "100", "height": "56" } } },
            { "title": "", "images": { "original": { "url": "https://media.giphy.com/media/def/giphy.gif", "width": "480", "height": "270" },
                                         "fixed_width": { "url": "https://media.giphy.com/media/def/200w.gif" } } },
            { "title": "broken", "images": {} }
          ], "pagination": { "count": 3 } }
    """.trimIndent()

    @Test
    fun giphy_results_give_a_preview_and_the_gif_to_send() = runBlocking {
        val http = Stub.client { chain ->
            val q = chain.request().url.encodedQuery ?: ""
            assertTrue(q, "api_key=KEY" in q)
            assertTrue(q, "q=popcorn%20time" in q)
            assertTrue(q, "limit=24" in q && "rating=pg-13" in q && "lang=en" in q)
            assertEquals("/v1/gifs/search", chain.request().url.encodedPath)
            chain.json(giphyResponse)
        }
        val results = GiphyClient("KEY", http).search("popcorn time")

        assertEquals(2, results.size) // the one without images is skipped
        assertEquals("https://media2.giphy.com/media/abc/100w.gif", results[0].previewUrl)
        assertEquals(Gif("https://media2.giphy.com/media/abc/200.gif", 356, 200, "Popcorn GIF"), results[0].gif)
        assertNull(results[1].gif.title)
        assertEquals("https://media.giphy.com/media/def/200w.gif", results[1].previewUrl)
        assertTrue(results.all { ChatRules.isGifLink(it.gif.url) })
    }

    @Test
    fun an_empty_query_asks_for_trending() = runBlocking {
        val http = Stub.client { chain ->
            assertEquals("/v1/gifs/trending", chain.request().url.encodedPath)
            assertNull(chain.request().url.queryParameter("q"))
            chain.json("""{"data":[]}""")
        }
        assertEquals(emptyList<GifResult>(), GiphyClient("KEY", http).find("   "))
    }

    @Test
    fun a_rejected_key_and_other_failures_are_told_apart() = runBlocking {
        val e401 = runCatching { GiphyClient("BAD", Stub.client { it.json("{}", 401) }).trending() }.exceptionOrNull()
        assertTrue(e401 is GiphyKeyRejectedException)
        val e403 = runCatching { GiphyClient("BAD", Stub.client { it.json("{}", 403) }).trending() }.exceptionOrNull()
        assertTrue(e403 is GiphyKeyRejectedException)
        val e500 = runCatching { GiphyClient("KEY", Stub.client { it.json("{}", 500) }).trending() }.exceptionOrNull()
        assertEquals(500, (e500 as HttpStatusException).status)
        val down = runCatching { GiphyClient("KEY", Stub.client { throw IOException("down") }).trending() }.exceptionOrNull()
        assertTrue(down is IOException)
    }

    @Test
    fun gif_links_match_the_theatre_allow_list() {
        val cases = mapOf(
            "https://media.giphy.com/media/abc/giphy.gif" to true,
            "https://media4.giphy.com/media/abc/giphy.gif" to true,
            "https://i.giphy.com/abc.gif" to true,
            "https://media.tenor.com/x/tenor.gif" to true,
            "https://c.tenor.com/x/tenor.gif" to true,
            "https://static.klipy.com/x.gif" to true,
            "  https://media.giphy.com/media/abc/giphy.gif  " to true,
            "https://media.giphy.com:443/media/abc/giphy.gif" to true, // the default port, as a WHATWG URL reads it
            "http://media.giphy.com/media/abc/giphy.gif" to false,
            "https://media.giphy.com.evil.example/x.gif" to false,
            "https://media10.giphy.com/x.gif" to false,
            "https://giphy.com/gifs/abc" to false, // the web page, not the media
            "https://media.giphy.com:8443/x.gif" to false,
            "https://user:pw@media.giphy.com/x.gif" to false,
            "https://user@media.giphy.com/x.gif" to false,
            "media.giphy.com/x.gif" to false,
            "look https://media.giphy.com/x.gif" to false,
            "" to false,
        )
        for ((url, ok) in cases) assertEquals(url, ok, ChatRules.isGifLink(url))
    }

    @Test
    fun chat_and_reaction_messages_parse() {
        val chat = (ServerMessage.parse(
            """{"type":"chat","data":{"id":7,"at":1,"kind":"gif","from":"0f9e8d7c6b5a","name":"Bob","text":null,"gif":{"url":"https://media.giphy.com/x.gif","width":480,"height":270,"title":null}}}""",
        ) as ServerMessage.ChatMsg).data
        assertEquals("gif", chat.kind)
        assertEquals(480, chat.gif!!.width)
        val react = (ServerMessage.parse("""{"type":"react","data":{"from":"a","name":"A","emoji":"🎉"}}""") as ServerMessage.ReactMsg).data
        assertEquals("🎉", react.emoji)
    }

    @Test
    fun results_keep_only_allowed_hosts_and_titles_fit_the_theatre() {
        fun gif(title: String?, url: String) = GiphyClient.Datum(
            title,
            GiphyClient.Images(GiphyClient.Rendition(url, "480", "270"), null, GiphyClient.Rendition(url, "200", "150"), null),
        )
        val parsed = GiphyClient.parse(GiphyClient.Response(listOf(
            gif("x".repeat(150), "https://media1.giphy.com/media/a/giphy.gif"),
            gif("elsewhere", "https://example.com/a.gif"),
            gif("   ", "https://i.giphy.com/b.gif"),
        )))
        assertEquals(2, parsed.size)
        assertEquals(GiphyClient.MAX_TITLE_LENGTH, parsed[0].gif.title!!.length)
        assertNull(parsed[1].gif.title)
        assertEquals("abc", GiphyClient.cleanTitle("${" ".repeat(3)}abc "))
        assertEquals("a".repeat(99), GiphyClient.cleanTitle("a".repeat(99) + " " + "b".repeat(10))) // cut, then trimmed again
    }

    @Test
    fun sizes_that_are_not_positive_numbers_are_unknown() {
        val parsed = GiphyClient.parse("""{"data":[{"images":{"fixed_height":{"url":"https://media.giphy.com/a.gif","width":"0","height":"x"},"fixed_width":{"url":"https://media.giphy.com/p.gif"}}}]}""")
        assertEquals(Gif("https://media.giphy.com/a.gif", null, null, null), parsed.single().gif)
    }

    // ---- Cleaning and the rules around it --------------------------------------------------------

    @Test
    fun text_is_cleaned_as_the_theatre_does() {
        assertEquals("a\nb", ChatRules.clean("a\r\nb"))
        assertEquals("a\nb", ChatRules.clean("a\rb"))
        assertEquals("ab", ChatRules.clean("a\tb"))
        assertEquals("ab", ChatRules.clean("a\u0000\u0007\u001F\u007Fb"))
        assertEquals("a\n\nb", ChatRules.clean("a\n\n\n\n\nb"))
        assertEquals("a\n\nb", ChatRules.clean("a\r\n\r\n\r\nb"))
        assertEquals("hi", ChatRules.clean("  \n hi \n "))
        assertEquals("", ChatRules.clean(" \t\r\n "))
        assertEquals("🎉 ok", ChatRules.clean("🎉 ok"))
    }

    @Test
    fun a_pasted_link_is_a_gif_with_nothing_else() =
        assertEquals(Gif("https://media.tenor.com/x.gif", null, null, null), ChatRules.gifFromLink("  https://media.tenor.com/x.gif "))

    @Test
    fun gif_boxes_keep_the_shape() {
        assertEquals(180.0 to 101.0, ChatRules.fitGif(356, 200, 180.0, 130.0))
        assertEquals(180.0 to 130.0, ChatRules.fitGif(null, 200, 180.0, 130.0))
        assertEquals(180.0 to 130.0, ChatRules.fitGif(0, 0, 180.0, 130.0))
        assertEquals(87.0 to 130.0, ChatRules.fitGif(200, 300, 180.0, 130.0))
        assertEquals(100.0 to 50.0, ChatRules.fitGif(100, 50, 220.0, 180.0, enlarge = false)) // never enlarged in the chat
        assertEquals(220.0 to 124.0, ChatRules.fitGif(480, 270, 220.0, 180.0, enlarge = false))
    }

    @Test
    fun hidden_line_counts_messages() {
        assertNull(ChatRules.hiddenLine(0))
        assertEquals("1 message from people you hid.", ChatRules.hiddenLine(1))
        assertEquals("3 messages from people you hid.", ChatRules.hiddenLine(3))
        assertEquals("7", ChatRules.unreadText(7))
        assertEquals("99", ChatRules.unreadText(99))
        assertEquals("99+", ChatRules.unreadText(100))
    }

    @Test
    fun reactions_fade_in_hold_and_fade_out_over_three_seconds() {
        assertEquals(0f, ChatRules.reactionOpacity(0f), 1e-4f)
        assertEquals(0.5f, ChatRules.reactionOpacity(0.15f), 1e-4f)
        assertEquals(1f, ChatRules.reactionOpacity(0.3f), 1e-4f)
        assertEquals(1f, ChatRules.reactionOpacity(2.4f), 1e-4f)
        assertEquals(0.5f, ChatRules.reactionOpacity(2.7f), 1e-4f)
        assertEquals(0f, ChatRules.reactionOpacity(3f), 1e-4f)
        assertEquals(0f, ChatRules.reactionRise(0f), 1e-4f)
        assertEquals(30f, ChatRules.reactionRise(1.5f), 1e-4f) // ease-out: three quarters of the way at half time
        assertEquals(40f, ChatRules.reactionRise(3f), 1e-4f)
        assertEquals(40f, ChatRules.reactionRise(9f), 1e-4f)
        assertEquals(0f, ChatRules.reactionRise(1.5f, animations = false), 1e-4f)
    }

    private fun text(id: Long, from: String?, at: Double = 0.0) = ChatMessage(id, at, "text", from, from?.uppercase(), "hi")
    private fun system(id: Long) = ChatMessage(id, 0.0, "system", text = "Sam joined")

    @Test
    fun messages_from_the_same_sender_within_two_minutes_continue() {
        assertFalse(ChatRules.isContinuation(null, text(1, "a")))
        assertTrue(ChatRules.isContinuation(text(1, "a", 0.0), text(2, "a", 119_999.0)))
        assertFalse(ChatRules.isContinuation(text(1, "a", 0.0), text(2, "a", 120_000.0)))
        assertFalse(ChatRules.isContinuation(text(1, "a"), text(2, "b")))
        assertFalse(ChatRules.isContinuation(system(1), text(2, null)))
        assertFalse(ChatRules.isContinuation(text(1, "a"), system(2)))
    }

    @Test
    fun only_someone_elses_unquieted_messages_pop_up_while_the_chat_is_out_of_view() {
        assertTrue(ChatRules.pops(text(1, "bob"), "me", null, chatInView = false))
        assertFalse(ChatRules.pops(text(1, "bob"), "me", null, chatInView = true))
        assertFalse(ChatRules.pops(text(1, "me"), "me", null, chatInView = false))
        assertFalse(ChatRules.pops(system(1), "me", null, chatInView = false))
        assertFalse(ChatRules.pops(text(1, "bob"), "me", ChatRules.MUTE, chatInView = false))
        assertFalse(ChatRules.pops(text(1, "bob"), "me", ChatRules.HIDE, chatInView = false))
    }

    @Test
    fun unread_counts_others_messages_even_when_muted_but_not_hidden() {
        assertTrue(ChatRules.countsUnread(text(1, "bob"), "me", null, chatInView = false))
        assertTrue(ChatRules.countsUnread(text(1, "bob"), "me", ChatRules.MUTE, chatInView = false))
        assertFalse(ChatRules.countsUnread(text(1, "bob"), "me", ChatRules.HIDE, chatInView = false))
        assertFalse(ChatRules.countsUnread(text(1, "bob"), "me", null, chatInView = true))
        assertFalse(ChatRules.countsUnread(text(1, "me"), "me", null, chatInView = false))
        assertFalse(ChatRules.countsUnread(system(1), "me", null, chatInView = false))
    }

    // ---- Mute and hide, only here (Windows ViewAndPrefsTests) -------------------------------------

    @Test
    fun chat_quiet_is_per_screen_and_round_trips() {
        val p = ChatQuiet()
        p.set("s1", "bob", "mute")
        p.set("s1", "eve", "hide")
        assertTrue(p.silenced("s1", "bob"))
        assertFalse(p.hidden("s1", "bob"))
        assertTrue(p.silenced("s1", "eve") && p.hidden("s1", "eve"))
        assertNull(p.quietOf("s2", "eve"))
        assertNull(p.quietOf("s1", null))

        assertEquals("hide", ChatQuiet.fromJson(p.toJson()).quietOf("s1", "eve"))
        assertEquals(mapOf("bob" to "mute", "eve" to "hide"), ChatQuiet.fromJson(p.toJson()).forScreen("s1"))

        p.set("s1", "bob", null)
        p.set("s1", "eve", null)
        assertEquals(0, p.screenCount)
        assertEquals(0, ChatQuiet.fromJson(p.toJson()).screenCount)
        assertThrows(IllegalArgumentException::class.java) { p.set("s1", "x", "block") }
    }

    @Test
    fun chat_quiet_keeps_the_most_recent_screens_and_shows_hidden_again() {
        val p = ChatQuiet()
        val minute = 60_000L
        val day = 24 * 60 * minute
        for (i in 0 until ChatQuiet.MAX_SCREENS) p.set("s$i", "bob", "mute", i * minute)
        p.set("s0", "bob", "hide", day) // s0 used again: now the newest
        p.set("new1", "bob", "mute", 2 * day)
        p.set("new2", "bob", "mute", 3 * day)
        assertEquals(ChatQuiet.MAX_SCREENS, p.screenCount)
        assertEquals("hide", p.quietOf("s0", "bob"))
        assertEquals("mute", p.quietOf("new1", "bob"))
        assertEquals("mute", p.quietOf("new2", "bob"))
        assertNull(p.quietOf("s1", "bob")) // the two oldest went
        assertNull(p.quietOf("s2", "bob"))

        p.set("s0", "eve", "mute", 4 * day)
        p.showAllHidden("s0")
        assertNull(p.quietOf("s0", "bob"))
        assertEquals("mute", p.quietOf("s0", "eve"))

        // Eviction survives a save: the change times are kept.
        val again = ChatQuiet.fromJson(p.toJson())
        again.set("new3", "bob", "mute", 5 * day)
        assertNull(again.quietOf("s3", "bob"))
        assertEquals("mute", again.quietOf("s0", "eve"))
    }

    @Test
    fun a_broken_or_hand_edited_store_is_read_safely() {
        assertEquals(0, ChatQuiet.fromJson(null).screenCount)
        assertEquals(0, ChatQuiet.fromJson("not json").screenCount)
        val p = ChatQuiet.fromJson("""{"chatQuiet":{"broken":null,"s1":{"bob":"block","eve":"hide"}},"chatQuietUsed":{}}""")
        assertNull(p.quietOf("broken", "bob"))
        assertNull(p.quietOf("s1", "bob"))
        assertTrue(p.hidden("s1", "eve"))
        p.set("broken", "bob", "hide")
        assertTrue(p.hidden("broken", "bob"))
    }
}
