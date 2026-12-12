package me.sriharan.kino.core.media

import kotlinx.coroutines.runBlocking
import me.sriharan.kino.core.net.Stub
import me.sriharan.kino.core.net.Stub.delay
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Collections

/** Asking a link's server (wiki Reference-Playlist-and-Media §13.1, C-14.11): Windows' `LinkProbeTests`, ported. */
class LinkProbeTest {
    private val driveName = "Spider-Man 2 (2004) 1080p 10bit BluRay 60FPS x265 HEVC [Org Hindi DVD DD 5.1 + English DD 5.1] ESub - ViiR.mkv"
    private val driveLink = "https://drive.usercontent.google.com/download?id=abc&export=download&confirm=t"

    private fun Interceptor.Chain.answer(
        status: Int, type: String? = "video/mp4", body: String = "x", disposition: String? = null, reason: String = "",
        length: Long? = null,
    ): Response {
        val bytes = body.toByteArray(Charsets.ISO_8859_1)
        val b = Response.Builder().request(request()).protocol(Protocol.HTTP_1_1).code(status).message(reason)
            .body(bytes.toResponseBody(null))
        if (type != null) b.header("Content-Type", type)
        b.header("Content-Length", (length ?: bytes.size.toLong()).toString())
        if (disposition != null) b.header("Content-Disposition", disposition)
        return b.build()
    }

    private val Interceptor.Chain.isHead get() = request().method == "HEAD"

    /** Google Drive's download link as measured: HEAD is an empty HTML page, a ranged GET is the video. */
    private fun Interceptor.Chain.drive(): Response = if (isHead) answer(200, "text/html", body = "", reason = "OK")
    else answer(206, "application/octet-stream", body = "\u001aEß£", disposition = "attachment; filename=\"$driveName\"")

    private fun probe(url: String, timeoutMs: Long = LinkProbe.TIMEOUT_MS, respond: (Interceptor.Chain) -> Response) =
        runBlocking { LinkProbe.probe(Stub.client(respond), url, timeoutMs) }

    private fun explain(url: String, respond: (Interceptor.Chain) -> Response) =
        runBlocking { LinkProbe.explain(Stub.client(respond), url) }

    @Test
    fun a_drive_link_is_a_video_named_by_the_server() {
        val seen = Collections.synchronizedList(mutableListOf<Pair<String, String?>>())
        val answer = probe(driveLink) { c ->
            seen += c.request().method to c.request().header("Range")
            c.drive()
        }
        assertEquals(LinkKind.VIDEO, answer.kind)
        assertEquals(driveName, answer.fileName)
        assertEquals(listOf("HEAD" to null, "GET" to "bytes=0-1023"), seen.toList())
        assertNull(LinkProbe.explain(answer)) // nothing to say against it
        assertEquals(driveName, LinkName.forUrl(driveLink, answer.fileName))
    }

    /** The same over real HTTP (a local server), so OkHttp's own handling of HEAD and Range is part of it. */
    @Test
    fun a_drive_like_server_over_http() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).setHeader("Content-Type", "text/html").setHeader("Content-Length", "0").build())
            server.enqueue(
                MockResponse.Builder().status("HTTP/1.1 206 Partial Content").setHeader("Content-Type", "application/octet-stream")
                    .setHeader("Content-Disposition", "attachment; filename=\"$driveName\"")
                    .setHeader("Content-Range", "bytes 0-1023/3853904449").body(Buffer().write(ByteArray(1024) { 0x1A })).build(),
            )
            server.start()
            val answer = runBlocking { LinkProbe.probe(OkHttpClient(), server.url("/download?id=abc&export=download").toString()) }
            assertEquals(LinkKind.VIDEO, answer.kind)
            assertEquals(driveName, answer.fileName)
            val head = server.takeRequest()
            val get = server.takeRequest()
            assertEquals("HEAD", head.method)
            assertEquals("GET", get.method)
            assertEquals("bytes=0-1023", get.headers["Range"])
            assertEquals(LinkProbe.USER_AGENT, get.headers["User-Agent"])
        }
    }

    @Test
    fun a_plain_video_server_needs_only_head() {
        var requests = 0
        val answer = probe("https://cdn.test/film.mp4") { c -> requests++; c.answer(200) }
        assertEquals(LinkKind.VIDEO, answer.kind)
        assertNull(answer.fileName)
        assertEquals(1, requests)
    }

    @Test
    fun a_web_page_is_a_web_page_only_when_the_get_agrees() {
        val answer = probe("https://site.test/watch") { c -> c.answer(200, "text/html; charset=utf-8", "<!DOCTYPE html><html>") }
        assertEquals(LinkKind.WEB_PAGE, answer.kind)
        assertEquals(LinkProbe.WEB_PAGE, explain("https://site.test/watch") { c -> c.answer(200, "text/html") })
    }

    @Test
    fun an_html_body_without_a_type_is_a_web_page() {
        assertEquals(LinkKind.WEB_PAGE, probe("https://site.test/page") { c -> c.answer(200, null, "\n  <html><head>") }.kind)
    }

    @Test
    fun no_type_and_a_binary_body_is_a_video() {
        assertEquals(LinkKind.VIDEO, probe("https://cdn.test/film") { c -> c.answer(200, null, "\u0000\u0000\u0000 ftypisom") }.kind)
    }

    @Test
    fun a_refusal_is_named_with_its_status() {
        assertEquals(
            "The link answered 403 Forbidden: it may be private, expired, or blocked on your network.",
            explain("https://cdn.test/film.mp4") { c -> c.answer(403, reason = "Forbidden") },
        )
        // HTTP/2 has no reason phrase: the usual one.
        assertEquals(
            "The link answered 403 Forbidden: it may be private, expired, or blocked on your network.",
            explain("https://cdn.test/film.mp4") { c -> c.answer(403) },
        )
        assertEquals(
            "The link answered 418: it may be private, expired, or blocked on your network.",
            explain("https://cdn.test/film.mp4") { c -> c.answer(418) },
        )
    }

    @Test
    fun a_missing_video_says_it_isnt_there() {
        assertEquals(
            "The link answered 404 Not Found: the video isn't there any more.",
            explain("https://cdn.test/film.mp4") { c -> c.answer(404, reason = "Not Found") },
        )
    }

    @Test
    fun a_head_refused_but_a_get_served_is_a_video() {
        // Links signed for GET only (cloud storage) refuse HEAD.
        val answer = probe("https://bucket.test/film.webm?sig=1") { c -> if (c.isHead) c.answer(403) else c.answer(206, "video/webm") }
        assertEquals(LinkKind.VIDEO, answer.kind)
    }

    @Test
    fun without_head_the_ranged_get_decides() {
        val seen = Collections.synchronizedList(mutableListOf<Pair<String, String?>>())
        val reason = explain("https://cdn.test/film.mp4") { c ->
            seen += c.request().method to c.request().header("Range")
            if (c.isHead) c.answer(405) else c.answer(410, reason = "Gone")
        }
        assertEquals(listOf("HEAD" to null, "GET" to "bytes=0-1023"), seen.toList())
        assertEquals("The link answered 410 Gone: the video isn't there any more.", reason)
    }

    @Test
    fun a_head_that_breaks_off_leaves_it_to_the_get() {
        val answer = probe("https://cdn.test/film.mp4") { c -> if (c.isHead) throw IOException("connection reset") else c.answer(206, "video/mp4") }
        assertEquals(LinkKind.VIDEO, answer.kind)
    }

    @Test
    fun a_web_looking_head_with_a_get_that_fails_is_never_refused() {
        val answer = probe(driveLink) { c -> if (c.isHead) c.answer(200, "text/html", "") else throw IOException("reset") }
        assertEquals(LinkKind.UNKNOWN, answer.kind)
        assertNull(LinkProbe.explain(answer))
    }

    @Test
    fun a_refused_head_and_a_get_that_fails_is_the_heads_refusal() {
        val answer = probe("https://cdn.test/film.mp4") { c -> if (c.isHead) c.answer(404, reason = "Not Found") else throw IOException("reset") }
        assertEquals(LinkKind.REFUSED, answer.kind)
        assertEquals(404, answer.status)
    }

    @Test
    fun no_answer_is_a_network_error() {
        val answer = probe("https://nowhere.test/film.mp4") { throw IOException("Unable to resolve host") }
        assertEquals(LinkKind.UNREACHABLE, answer.kind)
        assertEquals(LinkProbe.NETWORK_ERROR, LinkProbe.explain(answer))
    }

    @Test
    fun a_server_that_ignores_range_is_not_downloaded() {
        val body = EndlessSource()
        val answer = probe("https://old.test/film.avi") { c ->
            if (c.isHead) c.answer(200, null, "")
            else Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(EndlessBody(body.buffer())).build()
        }
        assertEquals(LinkKind.VIDEO, answer.kind)
        assertTrue("read ${body.bytesRead}", body.bytesRead in 1..(64 * 1024)) // a few KB at most (okio reads in segments), never the file
    }

    @Test
    fun a_slow_server_keeps_the_general_text() {
        val answer = probe("https://slow.test/film.mp4", timeoutMs = 100) { c -> c.delay(3000); c.answer(200) }
        assertEquals(LinkKind.UNKNOWN, answer.kind)
        assertNull(LinkProbe.explain(answer))
    }

    @Test
    fun only_web_links_are_asked_about() {
        assertNull(explain("content://media/external/video/1") { error("never asked") })
        assertNull(explain("not a link") { error("never asked") })
    }

    @Test
    fun the_probe_asks_as_libmpv_does() {
        var agent: String? = null
        probe("https://cdn.test/film.mp4") { c -> agent = c.request().header("User-Agent"); c.answer(200) }
        assertEquals(LinkProbe.USER_AGENT, agent)
    }

    @Test
    fun a_head_with_an_empty_body_is_not_enough() {
        // 200 video/mp4 with Content-Length 0: the GET decides.
        var requests = 0
        val answer = probe("https://cdn.test/film.mp4") { c -> requests++; if (c.isHead) c.answer(200, "video/mp4", "", length = 0) else c.answer(206) }
        assertEquals(LinkKind.VIDEO, answer.kind)
        assertEquals(2, requests)
    }

    @Test
    fun html_is_told_from_its_first_bytes() {
        val cases = listOf(
            "<!doctype html>" to true,
            "﻿  <HTML lang=en>" to true,
            "<head><title>" to true,
            "\u001aEß£" to false,
            "" to false,
            "<?xml version=\"1.0\"?><MPD>" to false,
        )
        for ((start, html) in cases) assertEquals(start, html, LinkProbe.looksLikeHtml(start.toByteArray(Charsets.UTF_8)))
    }

    /** A body that never ends, counting what was read. */
    private class EndlessSource : Source {
        @Volatile var bytesRead = 0L
        override fun read(sink: Buffer, byteCount: Long): Long {
            val n = minOf(byteCount, 8192L)
            sink.write(ByteArray(n.toInt()) { 0x47 })
            bytesRead += n
            return n
        }
        override fun timeout() = Timeout.NONE
        override fun close() = Unit
    }

    private class EndlessBody(private val source: BufferedSource) : ResponseBody() {
        override fun contentType(): MediaType? = null
        override fun contentLength() = -1L
        override fun source() = source
    }
}
