package me.sriharan.kino.core.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.core.protocol.ServerMessage
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** How a connection ended. [status] is the WebSocket close code, if the theatre sent one. */
data class ConnectionClosed(val status: Int?, val reason: String) {
    /** 4001 = rejected (reason is the error code), 4000 = replaced by a newer connection. Don't reconnect. */
    val isFinal: Boolean get() = status == 4000 || status == 4001
}

/**
 * One WebSocket to a screen. Calls [onMessage] with decoded messages on a background thread (OkHttp's reader thread,
 * one message at a time). Not reusable.
 */
class ScreenConnection(http: OkHttpClient? = null) {
    private val client: OkHttpClient = (http ?: defaultHttp).newBuilder()
        .pingInterval(30.seconds.toJavaDuration())
        .callTimeout(Duration.ZERO.toJavaDuration())
        .build()

    private val started = AtomicBoolean(false)
    private val open = AtomicBoolean(false)
    private val closedRaised = AtomicBoolean(false)
    private val ended = CompletableDeferred<Unit>()

    @Volatile
    private var ws: WebSocket? = null

    /** Each decoded message. A handler that throws is logged; the connection stays up. */
    @Volatile
    var onMessage: ((ServerMessage) -> Unit)? = null

    /** Raised once, when an open connection ends (by the theatre, the network, or [close]). */
    @Volatile
    var onClosed: ((ConnectionClosed) -> Unit)? = null

    val isOpen: Boolean get() = open.get()

    /**
     * Opens the WebSocket at [url] (`ws://` or `wss://`). Throws [TheatreException] with the HTTP status if the theatre
     * refused the upgrade (e.g. 404); other failures throw as OkHttp reports them. Cancelling abandons the attempt.
     */
    suspend fun connect(url: String) {
        check(started.compareAndSet(false, true)) { "a ScreenConnection is not reusable" }
        suspendCancellableCoroutine { cont ->
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (!cont.isActive) { // the caller gave up: this connection never counts as open
                        webSocket.cancel()
                        return
                    }
                    open.set(true)
                    cont.resume(Unit)
                }

                override fun onMessage(webSocket: WebSocket, text: String) = receive(text)

                // The Windows client decodes every frame as UTF-8 text, binary ones included.
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) = receive(bytes.utf8())

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null) // complete the close handshake
                    finish(ConnectionClosed(if (code == NO_STATUS) null else code, reason))
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) =
                    finish(ConnectionClosed(if (code == NO_STATUS) null else code, reason))

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!open.get()) {
                        ended.complete(Unit)
                        if (!cont.isActive) return
                        val status = response?.code ?: 0
                        cont.resumeWithException(if (status != 0) TheatreException(status, t.message ?: "") else t)
                        return
                    }
                    finish(ConnectionClosed(null, t.message ?: t.javaClass.simpleName))
                }
            }
            val socket = client.newWebSocket(Request.Builder().url(url).build(), listener)
            ws = socket
            cont.invokeOnCancellation { socket.cancel() }
        }
    }

    /**
     * Sends `{"type", "data"}`; `data` defaults to `{}`. Does nothing unless open. Thread-safe (OkHttp queues it).
     * [keepNulls]: `data`'s own null fields are sent, as the Windows client does for a dictionary (`roles.update`'s
     * `"colour": null`, which clears it, where a missing colour leaves it unchanged); nested objects still leave theirs out.
     */
    fun send(type: String, data: JsonElement? = null, keepNulls: Boolean = false) {
        if (!isOpen) return
        if (type !in UNLOGGED) Diag.add("send", "$type ${Diag.short(data, 200)}")
        ws?.send(encode(type, data, keepNulls))
    }

    /** Sends a @Serializable payload (nulls left out), as [send]. */
    inline fun <reified T> sendPayload(type: String, data: T) = send(type, ProtocolInfo.json.encodeToJsonElement(data))

    private fun receive(text: String) {
        val msg = try {
            ServerMessage.parse(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SerializationException) {
            Diag.add("net", "ignored a malformed message (${e.javaClass.simpleName})")
            return // e.g. no "type", or a field of the wrong kind: skip it, keep the connection
        } catch (e: IllegalArgumentException) {
            Diag.add("net", "ignored a malformed message (${e.javaClass.simpleName})")
            return
        } catch (e: IllegalStateException) {
            Diag.add("net", "ignored a malformed message (${e.javaClass.simpleName})")
            return
        }
        // A bug in a handler must not end the connection without onClosed (the session would look connected).
        try {
            onMessage?.invoke(msg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Diag.add("net", "handling ${msg.javaClass.simpleName} failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun finish(info: ConnectionClosed) {
        open.set(false)
        // onClosed first, then [ended]: close() waits on [ended], so when it returns the close has been reported
        // (completing first let close() return while OkHttp's thread was still about to call onClosed).
        try {
            if (closedRaised.compareAndSet(false, true)) onClosed?.invoke(info)
        } finally {
            ended.complete(Unit)
        }
    }

    /** Test hook: drops the connection the way a network failure would (no close handshake). */
    internal fun abort() {
        ws?.cancel()
    }

    /** Closes politely ("bye", up to 2 s), then drops the socket. Waits up to 2 s more for [onClosed]. */
    suspend fun close() {
        val socket = ws
        try {
            if (socket != null && isOpen) {
                socket.close(1000, "bye")
                withTimeoutOrNull(2.seconds) { ended.await() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { /* best effort */ }
        if (socket != null && !ended.isCompleted) {
            if (open.get()) finish(ConnectionClosed(null, "disconnected"))
            socket.cancel()
        }
        if (socket != null) withTimeoutOrNull(2.seconds) { ended.await() }
    }

    companion object {
        /** Close code OkHttp reports when the close frame carried none (RFC 6455 §7.4.1). */
        private const val NO_STATUS = 1005

        /** Too frequent, or private: not logged. */
        private val UNLOGGED = setOf("ping", "chat.send", "chat.gif")

        /**
         * The frame text for one message: `{"type", "data"}`, `data` `{}` when null, nulls inside objects left out
         * (except `data`'s own with [keepNulls], see [send]).
         */
        fun encode(type: String, data: JsonElement?, keepNulls: Boolean = false): String {
            val body = when {
                data == null -> JsonObject(emptyMap())
                keepNulls && data is JsonObject -> JsonObject(data.mapValues { (_, v) -> if (v is JsonNull) v else withoutNulls(v) })
                else -> withoutNulls(data)
            }
            return JsonObject(mapOf("type" to JsonPrimitive(type), "data" to body)).toString()
        }

        /** As System.Text.Json's WhenWritingNull for the anonymous objects the Windows client sends. */
        private fun withoutNulls(e: JsonElement): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.filterValues { it !is JsonNull }.mapValues { withoutNulls(it.value) })
            is JsonArray -> JsonArray(e.map(::withoutNulls))
            else -> e
        }
    }
}
