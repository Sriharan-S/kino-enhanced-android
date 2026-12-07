package me.sriharan.kino.core.net

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** The client used when none is given: one shared pool, 10 s per call (as the Windows client's HttpClient). */
internal val defaultHttp: OkHttpClient by lazy {
    OkHttpClient.Builder().callTimeout(10.seconds.toJavaDuration()).build()
}

/**
 * A non-success HTTP status where the Windows client's HttpClient throws HttpRequestException (GetFromJson, GetString).
 * The message follows .NET's.
 */
class HttpStatusException(val status: Int, reasonPhrase: String = "") : IOException(
    if (reasonPhrase.isEmpty()) "Response status code does not indicate success: $status."
    else "Response status code does not indicate success: $status ($reasonPhrase)."
)

/** A response read to the end, so nothing is left open when the caller is cancelled. */
internal class HttpResult(val code: Int, val reasonPhrase: String, val body: ByteArray) {
    val isSuccessful: Boolean get() = code in 200..299
    val text: String get() = body.decodeToString()

    /** Throws like HttpClient's EnsureSuccessStatusCode. */
    fun ensureSuccess(): HttpResult = if (isSuccessful) this else throw HttpStatusException(code, reasonPhrase)
}

/** Runs [request]; cancelling the coroutine cancels the call. Network failures throw [IOException]. */
internal suspend fun OkHttpClient.fetch(request: Request): HttpResult = suspendCancellableCoroutine { cont ->
    val call = newCall(request)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) {
            val result = try {
                response.use { HttpResult(it.code, it.message, it.body.bytes()) }
            } catch (e: IOException) {
                cont.resumeWithException(e)
                return
            }
            cont.resume(result)
        }
    })
}

/** .NET's Uri.EscapeDataString: every character but the RFC 3986 unreserved ones is percent-encoded (UTF-8). */
internal fun escapeDataString(s: String): String =
    URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20").replace("*", "%2A").replace("%7E", "~")
