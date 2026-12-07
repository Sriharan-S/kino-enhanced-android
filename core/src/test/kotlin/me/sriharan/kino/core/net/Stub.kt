package me.sriharan.kino.core.net

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException

/**
 * Answers requests from a function instead of the network (the Windows tests' StubHandler); throwing an
 * [IOException] simulates a network failure.
 */
internal object Stub {
    fun client(respond: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain -> respond(chain) }.build()

    fun Interceptor.Chain.json(json: String, status: Int = 200): Response =
        Response.Builder()
            .request(request())
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message(if (status == 200) "OK" else "")
            .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    /** Task.Delay(time, ct): waits, but stops (throwing) as soon as the call is cancelled. */
    fun Interceptor.Chain.delay(ms: Long) {
        val end = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < end) {
            if (call().isCanceled()) throw IOException("Canceled")
            Thread.sleep(5)
        }
    }

    val Interceptor.Chain.host: String get() = request().url.host
}
