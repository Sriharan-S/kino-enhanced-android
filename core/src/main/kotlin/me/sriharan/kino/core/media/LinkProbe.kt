package me.sriharan.kino.core.media

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What asking a link's server found out ([LinkProbe.probe]). */
enum class LinkKind {
    /** It answered with something that isn't a web page: most likely the video. */
    VIDEO,

    /** A web page, by its type or its first bytes, and the ranged GET agreed. */
    WEB_PAGE,

    /** It refused (4xx or 5xx). */
    REFUSED,

    /** No answer at all: name lookup, refused connection, TLS. */
    UNREACHABLE,

    /** Not asked (not a web link), too slow, or the answer says nothing. */
    UNKNOWN,
}

/**
 * The probe's answer: what the link is, the refusal's status and reason phrase, and the file name the server gave. For
 * Google Drive ([GoogleDrive]) also the start of a page it answered with ([page], when asked for) and where the GET ended
 * up after redirects ([finalUrl]).
 */
data class LinkAnswer(
    val kind: LinkKind,
    val status: Int? = null,
    val reason: String? = null,
    val fileName: String? = null,
    val page: String? = null,
    val finalUrl: String? = null,
)

/**
 * Asking a link's server about it (C-14.11; Windows' `LinkProbe`, the web's `probeLink`; wiki
 * Reference-Playlist-and-Media §13.1, §13.2), for two things: the file name to show when a link is added ([LinkName]),
 * and why a link libmpv couldn't play didn't play.
 *
 * HEAD first; when HEAD isn't a clear "here is a file" (not 2xx, no type, `text/html`, an empty body, or no answer), a
 * GET with `Range: bytes=0-1023` decides. Google Drive's download links answer HEAD with an empty HTML page but the GET
 * with the video (206, `application/octet-stream`, the name in `Content-Disposition`), so HEAD alone never makes a link
 * a web page and never refuses it. At most [SNIFF_BYTES] of the body are read, even from a server that ignores Range.
 * Both requests carry libmpv's user agent, so the server answers as it answers the player; redirects are followed.
 */
object LinkProbe {
    const val WEB_PAGE =
        "That link is a web page, not a video file. Use a direct link to the video itself (for example one ending in .mp4 or .webm)."

    const val NETWORK_ERROR = "The link couldn't be reached (network error). Check the connection and try again."

    /** What shows while a link is asked about when it is added. */
    const val CHECKING = "Checking the link…"

    /** libmpv's own default user agent (mpv's `user-agent` option), which Kino's player sends. */
    const val USER_AGENT = "libmpv"

    /**
     * A browser's user agent, for Google's hosts (Windows 0.6.1): Drive answers `libmpv` differently from a browser, so
     * the probe and the player ask "as a browser would" there.
     */
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Google's hosts get [BROWSER_USER_AGENT]; every other link libmpv's own. */
    fun userAgentFor(url: String?): String {
        val host = url?.trim()?.toHttpUrlOrNull()?.host?.lowercase() ?: return USER_AGENT
        val google = host == "drive.google.com" || host == "docs.google.com" || host == "drive.usercontent.google.com" ||
            host.endsWith(".googleusercontent.com")
        return if (google) BROWSER_USER_AGENT else USER_AGENT
    }

    /** How much of the body the GET reads at most, to tell a web page from a file. */
    const val SNIFF_BYTES = 1024

    /** The whole probe's limit when a link didn't play (Windows: 5 s). */
    const val TIMEOUT_MS = 5000L

    /** The limit when a link is added or played alone (Windows: 4 s): offline or slow, it is named from its path. */
    const val ADD_TIMEOUT_MS = 4000L

    /** The reason to show instead of the general text, or null when the answer says nothing more. */
    suspend fun explain(http: OkHttpClient, url: String, timeoutMs: Long = TIMEOUT_MS): String? = explain(probe(http, url, timeoutMs))

    /** The answer in words, or null when it looks like a video (or says nothing). */
    fun explain(answer: LinkAnswer): String? = when (answer.kind) {
        LinkKind.REFUSED -> answer.status?.let { refusal(it, answer.reason) }
        LinkKind.WEB_PAGE -> WEB_PAGE
        LinkKind.UNREACHABLE -> NETWORK_ERROR
        else -> null
    }

    private fun refusal(status: Int, reasonPhrase: String?): String {
        val what = if (status == 404 || status == 410) "the video isn't there any more" else "it may be private, expired, or blocked on your network"
        val reason = if (reasonPhrase.isNullOrBlank()) "" else " $reasonPhrase"
        return "The link answered $status$reason: $what."
    }

    /** Asks the server about [url] (at most [timeoutMs]). Never throws for the server's sake. */
    suspend fun probe(http: OkHttpClient, url: String, timeoutMs: Long = TIMEOUT_MS, pageBytes: Int = SNIFF_BYTES): LinkAnswer {
        val u = url.trim().toHttpUrlOrNull() ?: return LinkAnswer(LinkKind.UNKNOWN)
        val seen = Seen()
        val agent = userAgentFor(url)
        return try {
            withTimeoutOrNull(timeoutMs) { steps(http, u, seen, agent, pageBytes) } ?: LinkAnswer(LinkKind.UNKNOWN, fileName = seen.name) // slow: says nothing
        } catch (_: BodyBroke) {
            LinkAnswer(LinkKind.UNKNOWN, fileName = seen.name) // the body broke off: says nothing
        } catch (e: RuntimeException) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            LinkAnswer(LinkKind.UNKNOWN, fileName = seen.name) // OkHttp refused the request itself
        }
    }

    /** What HEAD said, kept for the answer when the GET says nothing. */
    private class Seen {
        var name: String? = null
        var headStatus: Int? = null
        var headReason: String? = null
    }

    private suspend fun steps(http: OkHttpClient, u: HttpUrl, seen: Seen, agent: String, pageBytes: Int): LinkAnswer {
        try {
            val head = http.ask(u, head = true, agent, pageBytes)
            seen.headStatus = head.code
            seen.headReason = head.reason
            seen.name = head.fileName
            if (clearlyAFile(head)) return LinkAnswer(LinkKind.VIDEO, fileName = seen.name)
        } catch (e: BodyBroke) {
            throw e
        } catch (_: IOException) {
            // Some servers drop HEAD: the GET decides.
        }
        val get = try {
            http.ask(u, head = false, agent, pageBytes)
        } catch (e: BodyBroke) {
            throw e
        } catch (_: IOException) {
            // The GET got no answer. A refused HEAD still says why; anything else never refuses the link.
            val hs = seen.headStatus
            if (hs != null && hs >= 400) return LinkAnswer(LinkKind.REFUSED, hs, seen.headReason, seen.name)
            return LinkAnswer(if (hs == null) LinkKind.UNREACHABLE else LinkKind.UNKNOWN, fileName = seen.name)
        }
        seen.name = get.fileName ?: seen.name
        val html = isHtmlType(get.type) || looksLikeHtml(get.start)
        // A page's words, when asked for more than the sniff (Google Drive says why it refuses in them).
        val page = if (pageBytes > SNIFF_BYTES && (html || get.code >= 400)) get.start.decodeToString() else null
        if (get.code >= 400) return LinkAnswer(LinkKind.REFUSED, get.code, get.reason, seen.name, page, get.finalUrl)
        if (get.code >= 300) return LinkAnswer(LinkKind.UNKNOWN, fileName = seen.name, finalUrl = get.finalUrl) // a redirect not followed
        return LinkAnswer(if (html) LinkKind.WEB_PAGE else LinkKind.VIDEO, fileName = seen.name, page = page, finalUrl = get.finalUrl)
    }

    /** A HEAD that is enough on its own: 2xx, a type that isn't HTML, and not an empty body. */
    private fun clearlyAFile(head: Reply): Boolean =
        head.code in 200..299 && !head.type.isNullOrBlank() && !isHtmlType(head.type) && head.length != 0L

    private fun isHtmlType(type: String?): Boolean {
        val t = type?.substringBefore(';')?.trim() ?: return false
        return t.startsWith("text/html", ignoreCase = true) || t.equals("application/xhtml+xml", ignoreCase = true)
    }

    /** A body that starts (after a BOM and white space) with `<!doctype html`, `<html` or `<head`. */
    fun looksLikeHtml(start: ByteArray): Boolean {
        val text = start.decodeToString().trimStart('﻿', ' ', '\t', '\r', '\n')
        return text.startsWith("<!doctype html", ignoreCase = true) ||
            text.startsWith("<html", ignoreCase = true) ||
            text.startsWith("<head", ignoreCase = true)
    }

    /** One answer: its status, reason phrase, type, length, file name and (for a 2xx GET) the body's first bytes. */
    private class Reply(val code: Int, val reason: String, val type: String?, val length: Long?, val fileName: String?, val start: ByteArray, val finalUrl: String)

    /** The body broke off after the headers. */
    private class BodyBroke(cause: IOException) : IOException(cause)

    private suspend fun OkHttpClient.ask(u: HttpUrl, head: Boolean, agent: String, pageBytes: Int): Reply = suspendCancellableCoroutine { cont ->
        val request = Request.Builder().url(u).header("User-Agent", agent).apply {
            if (head) head() else header("Range", "bytes=0-${SNIFF_BYTES - 1}")
        }.build()
        val call = newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val reply = try {
                    response.use { r ->
                        val html = isHtmlType(r.header("Content-Type"))
                        // A file: its first bytes. A page (or a refusal) when the caller wants its words: more of it.
                        val start = when {
                            head -> ByteArray(0)
                            r.code in 200..299 && !html -> readStart(r, SNIFF_BYTES)
                            pageBytes > SNIFF_BYTES -> readStart(r, pageBytes)
                            r.code in 200..299 -> readStart(r, SNIFF_BYTES)
                            else -> ByteArray(0)
                        }
                        // Never the rest: closing an unread body could read on for a while to keep the connection.
                        if (!head) call.cancel()
                        Reply(
                            r.code, r.message.ifBlank { reasonPhrase(r.code) }, r.header("Content-Type"),
                            r.header("Content-Length")?.trim()?.toLongOrNull(),
                            LinkName.fromContentDisposition(r.headers("Content-Disposition").joinToString(", ").ifEmpty { null }),
                            start,
                            r.request.url.toString(),
                        )
                    }
                } catch (e: IOException) {
                    cont.resumeWithException(BodyBroke(e))
                    return
                }
                cont.resume(reply)
            }
        })
    }

    /** Up to [max] bytes of the body, then stops (the rest is never downloaded). */
    private fun readStart(r: Response, max: Int): ByteArray {
        val source = r.body.source()
        val buffer = Buffer()
        while (buffer.size < max) {
            if (source.read(buffer, max - buffer.size) == -1L) break
        }
        return buffer.readByteArray()
    }

    /** HTTP/2 has no reason phrases: the usual ones, as .NET fills them in, for the refusal text. */
    private fun reasonPhrase(code: Int): String = when (code) {
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        408 -> "Request Timeout"
        410 -> "Gone"
        429 -> "Too Many Requests"
        451 -> "Unavailable For Legal Reasons"
        500 -> "Internal Server Error"
        502 -> "Bad Gateway"
        503 -> "Service Unavailable"
        504 -> "Gateway Timeout"
        else -> ""
    }
}
