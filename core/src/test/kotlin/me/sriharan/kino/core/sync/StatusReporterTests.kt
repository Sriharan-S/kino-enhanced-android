package me.sriharan.kino.core.sync

import me.sriharan.kino.core.protocol.ServerMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Ported from the Windows client's StatusReporterTests.cs.

class StatusReporterTests {
    /** The C# tests' `ref double t`: simulated time in ms, shared across feeds. */
    private class Clock(var t: Double = 0.0)

    /** Feeds one zone every 250 ms for [seconds]; returns what would be sent. */
    private fun run(r: StatusReporter, zone: SyncZone, seconds: Double, clock: Clock, mismatch: Boolean = false): List<String> {
        val sent = mutableListOf<String>()
        val end = clock.t + seconds * 1000
        while (clock.t < end) {
            r.update(zone, mismatch, clock.t)?.let { sent.add(it) }
            clock.t += 250
        }
        return sent
    }

    @Test
    fun `a small drift eased back is still in sync but a big one or a seek is catching up`() {
        val r = StatusReporter()
        var t = 0.0
        fun feed(zone: SyncZone, drift: Double, seconds: Double): List<String> {
            val sent = mutableListOf<String>()
            val end = t + seconds * 1000
            while (t < end) {
                r.update(zone, false, t, drift)?.let { sent.add(it) }
                t += 250
            }
            return sent
        }
        assertEquals(emptyList<String>(), feed(SyncZone.Correcting, 0.14, 5.0))
        assertEquals(listOf("catching"), feed(SyncZone.Correcting, 0.8, 3.0))
        assertEquals(listOf("sync"), feed(SyncZone.InSync, 0.0, 3.0))
        assertEquals(listOf("catching"), feed(SyncZone.Seeking, 0.1, 3.0))
    }

    @Test
    fun `short buffering is not reported but two seconds is`() {
        val r = StatusReporter()
        val c = Clock()
        assertEquals(emptyList<String>(), run(r, SyncZone.Buffering, 1.5, c))
        assertEquals(emptyList<String>(), run(r, SyncZone.InSync, 3.0, c)) // recovered before 2 s: nothing to report
        assertEquals(listOf("buffering"), run(r, SyncZone.Buffering, 3.0, c))
        assertEquals(listOf("sync"), run(r, SyncZone.InSync, 3.0, c))
    }

    @Test
    fun `brief flaps are debounced and transients keep the last status`() {
        val r = StatusReporter()
        val c = Clock()
        assertEquals(emptyList<String>(), run(r, SyncZone.Correcting, 0.5, c)) // under the 1 s debounce
        assertEquals(emptyList<String>(), run(r, SyncZone.InSync, 2.0, c))
        assertEquals(listOf("catching"), run(r, SyncZone.Correcting, 2.0, c))
        assertEquals(emptyList<String>(), run(r, SyncZone.Settling, 3.0, c))  // settling keeps "catching"
        assertEquals(listOf("sync"), run(r, SyncZone.InSync, 2.0, c))
    }

    @Test
    fun `waiting no file and mismatch are reported`() {
        val r = StatusReporter()
        val c = Clock()
        assertEquals(listOf("mismatch"), run(r, SyncZone.InSync, 2.0, c, mismatch = true))
        assertEquals(listOf("waiting"), run(r, SyncZone.Waiting, 2.0, c, mismatch = true)) // waiting wins over mismatch
        assertEquals(listOf("nofile"), run(r, SyncZone.NoFile, 2.0, c))
    }

    @Test
    fun `ready and hold messages parse`() {
        val readyMsg = ServerMessage.parse(
            """{"type":"ready","data":{"id":3,"by":"Alice","deadline":5,"answers":{"a1b2c3d4e5f6":true},"done":false}}""")
        assertTrue(readyMsg is ServerMessage.ReadyMsg)
        val ready = (readyMsg as ServerMessage.ReadyMsg).data!!
        assertEquals(true, ready.answers["a1b2c3d4e5f6"])

        val holdNull = ServerMessage.parse("""{"type":"hold","data":null}""")
        assertTrue(holdNull is ServerMessage.HoldMsg)
        assertNull((holdNull as ServerMessage.HoldMsg).data)

        val hold = ServerMessage.parse("""{"type":"hold","data":["Bob"]}""")
        assertTrue(hold is ServerMessage.HoldMsg)
        assertEquals(listOf("Bob"), (hold as ServerMessage.HoldMsg).data!!)
    }
}
