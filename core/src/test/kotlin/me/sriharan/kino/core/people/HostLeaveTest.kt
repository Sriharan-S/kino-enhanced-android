package me.sriharan.kino.core.people

import me.sriharan.kino.core.protocol.CoHostInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The host leaving (Windows 0.6.1 `HostLeaveTests`, ported). */
class HostLeaveTest {
    private val me = ViewerInfo("h", "Host", isHost = true)
    private val cleo = ViewerInfo("c", "Cleo", coHost = 2)
    private val sam = ViewerInfo("s", "Sam")

    @Test fun theFirstCoHostPresentTakesOver() {
        val coHosts = listOf(CoHostInfo("away", "Ana"), CoHostInfo("c", "Cleo"))
        assertEquals("Cleo", HostLeave.takesOver(coHosts, listOf(me, cleo, sam), "h")?.name)
        assertEquals("Cleo will take over while you're away.", HostLeave.textFor(coHosts, listOf(me, cleo, sam), "h"))
    }

    @Test fun withoutACoHostItClosesLater() {
        assertNull(HostLeave.takesOver(emptyList(), listOf(me, sam), "h"))
        assertEquals("It closes in 15 minutes if you don't come back.", HostLeave.textFor(emptyList(), listOf(me, sam), "h"))
        assertEquals("It closes in 5 minutes if no one comes back.", HostLeave.textFor(listOf(CoHostInfo("h", "Host")), listOf(me), "h"))
    }
}
