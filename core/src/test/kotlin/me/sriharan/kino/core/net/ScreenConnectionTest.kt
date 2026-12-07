package me.sriharan.kino.core.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sriharan.kino.core.protocol.ServerMessage
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

/** Not in the Windows tests (LiveTheatreTests covers it there, against a real theatre): a loopback WebSocket. */
class ScreenConnectionTest {
    private val server = MockWebServer()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private class Theatre : WebSocketListener() {
        val socket = CompletableDeferred<WebSocket>()
        val received = Channel<String>(Channel.UNLIMITED)
        val closedWith = CompletableDeferred<Pair<Int, String>>()

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket.complete(webSocket)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            received.trySend(text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            closedWith.complete(code to reason)
            webSocket.close(code, reason)
        }
    }

    private fun upgrade(theatre: Theatre) = server.enqueue(MockResponse.Builder().webSocketUpgrade(theatre).build())

    private val api get() = TheatreApi(server.url("/"))

    @Test
    fun receives_messages_skips_malformed_ones_and_reports_a_rejection() = runBlocking {
        val theatre = Theatre()
        upgrade(theatre)
        val conn = ScreenConnection()
        val messages = Channel<ServerMessage>(Channel.UNLIMITED)
        val closed = CompletableDeferred<ConnectionClosed>()
        conn.onMessage = { if (it is ServerMessage.ErrorMsg) error("a handler bug") else messages.trySend(it) }
        conn.onClosed = { closed.complete(it) }

        withTimeout(10.seconds) {
            conn.connect(api.webSocketUrl("ABC234"))
            assertTrue(conn.isOpen)
            assertEquals("/screens/ABC234/ws", server.takeRequest().url.encodedPath)
            val ws = theatre.socket.await()

            ws.send("not json")
            ws.send("""{"type":"error","data":{"code":"x","message":"y"}}""") // its handler throws: the connection stays
            ws.send("""{"type":"pong","data":{"t0":1,"ts":2}}""")
            assertTrue(messages.receive() is ServerMessage.PongMsg)

            conn.send("ping", buildJsonObject { put("t0", 1.5) })
            assertEquals("""{"type":"ping","data":{"t0":1.5}}""", theatre.received.receive())

            ws.close(4001, "wrong_password")
            val info = closed.await()
            assertEquals(4001, info.status)
            assertEquals("wrong_password", info.reason)
            assertTrue(info.isFinal)
            assertFalse(conn.isOpen)
        }
    }

    @Test
    fun refused_upgrade_throws_the_status() = runBlocking {
        server.enqueue(MockResponse.Builder().code(404).build())
        try {
            withTimeout(10.seconds) { ScreenConnection().connect(api.webSocketUrl("ZZZZZZ")) }
            fail("connected")
        } catch (e: TheatreException) {
            assertEquals(404, e.status)
        }
    }

    @Test
    fun close_says_bye_and_raises_closed_once() = runBlocking {
        val theatre = Theatre()
        upgrade(theatre)
        val conn = ScreenConnection()
        val count = AtomicInteger()
        conn.onClosed = { count.incrementAndGet() }

        withTimeout(10.seconds) {
            conn.connect(api.webSocketUrl("ABC234"))
            conn.close()
            assertEquals(1000 to "bye", theatre.closedWith.await())
        }
        assertFalse(conn.isOpen)
        assertEquals(1, count.get())
        conn.send("play") // closed: ignored
    }

    @Test
    fun a_dropped_connection_is_not_final() = runBlocking {
        val theatre = Theatre()
        upgrade(theatre)
        val conn = ScreenConnection()
        val closed = CompletableDeferred<ConnectionClosed>()
        conn.onClosed = { closed.complete(it) }

        withTimeout(10.seconds) {
            conn.connect(api.webSocketUrl("ABC234"))
            conn.abort()
            val info = closed.await()
            assertEquals(null, info.status)
            assertFalse(info.isFinal)
        }
    }
}
