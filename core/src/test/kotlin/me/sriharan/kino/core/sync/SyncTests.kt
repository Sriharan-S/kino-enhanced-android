package me.sriharan.kino.core.sync

import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.protocol.Anchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sign

// Ported from the Windows client's SyncTests.cs: same scenarios, same bounds.

class RateControllerTests {
    private val s = SyncSettings.Default

    private data class Result(val time: Double, val maxRateDev: Double, val maxStep: Double, val overshoot: Double, val finalDrift: Double)

    /** Closed-loop simulation: drift changes by (rate − 1)·dt. */
    private fun simulate(drift0: Double): Result {
        val c = RateController(s)
        var d = drift0
        var t = 0.0
        var prev = 1.0
        var maxDev = 0.0
        var maxStep = 0.0
        var overshoot = 0.0
        val dt = 0.25
        var reached: Double? = null

        while (t < 300) {
            val rate = c.update(d, dt)
            maxDev = max(maxDev, abs(rate - 1))
            maxStep = max(maxStep, abs(rate - prev))
            prev = rate
            d += (rate - 1) * dt
            t += dt
            if (sign(d) != sign(drift0)) overshoot = max(overshoot, abs(d))
            if (reached == null && !c.correcting) reached = t
            if (reached != null && rate == 1.0) break
        }
        return Result(reached ?: Double.NaN, maxDev, maxStep, overshoot, d)
    }

    private fun convergesSmoothlyWithoutOvershoot(drift0: Double, maxSeconds: Double) {
        val r = simulate(drift0)
        assertTrue("took ${r.time}s", r.time <= maxSeconds)
        assertTrue("rate deviation ${r.maxRateDev}", r.maxRateDev <= s.maxDeviation + 1e-9)
        assertTrue("rate step ${r.maxStep}", r.maxStep <= s.slewPerSecond * 0.25 + 1e-9)
        assertTrue("overshoot ${r.overshoot}s", r.overshoot < 0.02)
        assertTrue("final drift ${r.finalDrift}", abs(r.finalDrift) < s.exitCorrection + 0.01)
    }

    @Test fun `converges smoothly without overshoot - 0,3 s within 25 s`() = convergesSmoothlyWithoutOvershoot(0.3, 25.0)
    @Test fun `converges smoothly without overshoot - minus 1 s within 40 s`() = convergesSmoothlyWithoutOvershoot(-1.0, 40.0)
    @Test fun `converges smoothly without overshoot - 3 s within 85 s`() = convergesSmoothlyWithoutOvershoot(3.0, 85.0)
    @Test fun `converges smoothly without overshoot - minus 3 s within 85 s`() = convergesSmoothlyWithoutOvershoot(-3.0, 85.0)

    @Test
    fun `ignores drift inside the green zone`() {
        val c = RateController(s)
        repeat(100) { assertEquals(1.0, c.update(0.2, 0.25), 0.0) }
    }

    @Test
    fun `hysteresis keeps correcting until exit threshold`() {
        val c = RateController(s)
        c.update(0.3, 0.25)
        assertTrue(c.correcting)
        c.update(0.15, 0.25) // below enter, above exit
        assertTrue(c.correcting)
        c.update(0.05, 0.25)
        assertFalse(c.correcting)
    }
}

class ClockSyncTests {
    @Test
    fun `estimates offset from lowest rtt samples`() {
        var local = 0.0
        val clock = ClockSync { local }
        val trueOffset = 5_000.0
        val rng = Random(42) // any sequence will do: the bounds hold for every draw in [20, 25) ms

        for (i in 0 until 8) {
            var up = 20 + rng.nextDouble() * 5
            val down = 20 + rng.nextDouble() * 5
            if (i % 3 == 0) up += 150 // congested, asymmetric samples should be discarded
            val t0 = local
            val ts = t0 + up + trueOffset
            val t1 = t0 + up + down
            clock.addSample(t0, ts, t1)
            local = t1 + 100
        }

        assertTrue(clock.commit())
        assertInRange(clock.offset, trueOffset - 3, trueOffset + 3)
        assertInRange(clock.rttMs, 40.0, 50.0)
    }

    @Test
    fun `blends small changes and replaces large jumps`() {
        val clock = ClockSync { 0.0 }
        clock.addSample(0.0, 1000.0, 0.0); clock.commit()
        clock.addSample(0.0, 1050.0, 0.0); clock.commit()
        assertEqualRounded(1010.0, clock.offset, 3) // 0.8·1000 + 0.2·1050
        clock.addSample(0.0, 9000.0, 0.0); clock.commit()
        assertEqualRounded(9000.0, clock.offset, 3)
    }
}

class SyncEngineTests {
    private fun playing(position: Double, atMs: Double, seq: Long = 1) = Anchor("i1", "playing", position, 1.0, atMs, seq)

    @Test
    fun youtube_drift_between_0_5_and_1_5_s_gets_one_seek_after_6_s() {
        val h = SimHarness(SyncSettings.YouTube)
        h.player.pos = 19.1; h.player.paused = false; h.player.seekLatency = 0.5 // 0.9 s behind
        h.engine.applyAnchor(playing(20.0, h.theatreMs))

        h.run(5.0)
        assertEquals(0, h.player.seeks) // not yet
        h.run(10.0)
        assertEquals(1, h.player.seeks)
        h.player.speedHistory.forEach { assertEquals(1.0, it, 0.0) }
        h.run(20.0)
        assertEquals(1, h.player.seeks) // once, not a loop
        assertInRange(h.trueDrift, -SyncSettings.YouTube.enterCorrection, SyncSettings.YouTube.enterCorrection)
    }

    @Test
    fun youtube_drift_under_0_5_s_is_left_alone() {
        val h = SimHarness(SyncSettings.YouTube)
        h.player.pos = 19.6; h.player.paused = false
        h.engine.applyAnchor(playing(20.0, h.theatreMs))
        h.run(30.0)
        assertEquals(0, h.player.seeks)
    }

    @Test
    fun files_never_stuck_seek_a_drift_under_the_hard_seek() {
        assertEquals(0.0, SyncSettings.Default.stuckSeekMs, 0.0)
        val h = SimHarness()
        h.player.pos = 19.1; h.player.paused = false
        h.engine.applyAnchor(playing(20.0, h.theatreMs))
        h.run(30.0)
        assertEquals(0, h.player.seeks)
    }

    @Test
    fun `viewer behind by 1,5 s catches up with rate only`() {
        val h = SimHarness()
        h.player.pos = 8.5; h.player.paused = false
        h.engine.applyAnchor(playing(10.0, h.theatreMs))

        h.run(50.0) // ~45 s to reach the green zone from 1.5 s, plus easing back to 1.0×

        assertEquals(0, h.player.seeks)
        assertInRange(h.trueDrift, -0.1, 0.1)
        h.player.speedHistory.forEach { assertInRange(it, 0.95, 1.05) }
        assertEquals(1.0, h.player.speed, 0.0)
    }

    @Test
    fun `viewer far off hard seeks then converges`() {
        val h = SimHarness()
        h.player.pos = 30.0; h.player.paused = false; h.player.seekLatency = 0.4
        h.engine.applyAnchor(playing(100.0, h.theatreMs))

        h.run(20.0)

        // The first seek assumes 0.3 s latency but the player takes 0.4 s, so it lands ~0.1 s behind:
        // inside the green zone, so no further correction. The engine learns the real latency for next time.
        assertEquals(1, h.player.seeks)
        assertInRange(h.trueDrift, -SyncSettings.Default.enterCorrection, SyncSettings.Default.enterCorrection)
        assertInRange(h.engine.seekLatency, 0.35, 0.45)
    }

    @Test
    fun `paused anchor pauses exactly at position`() {
        val h = SimHarness()
        h.player.pos = 12.0; h.player.paused = false
        h.engine.applyAnchor(Anchor("i1", "paused", 42.5, 1.0, h.theatreMs, 1))

        h.run(2.0)

        assertTrue(h.player.paused)
        assertEqualRounded(42.5, h.player.pos, 3)
    }

    @Test
    fun `scheduled start begins on time`() {
        val h = SimHarness()
        h.player.pos = 0.0; h.player.paused = true
        val startAt = h.theatreMs + 600
        h.engine.applyAnchor(playing(0.0, startAt))

        h.run(0.5)
        assertTrue(h.player.paused)
        h.run(5.0)

        assertFalse(h.player.paused)
        assertInRange(h.trueDrift, -0.03, 0.03)
    }

    @Test
    fun `a small drift is eased back with speed not a seek`() {
        // The host too: everyone follows one timeline, and only a big drift is worth a jump.
        val h = SimHarness()
        h.player.pos = 20.6; h.player.paused = false
        h.engine.applyAnchor(playing(20.0, h.theatreMs))

        h.run(60.0)

        assertEquals(0, h.player.seeks)
        assertTrue(h.player.speedHistory.isNotEmpty())
        h.player.speedHistory.forEach { assertInRange(it, 0.95, 1.05) }
        assertInRange(h.trueDrift, -0.1, 0.1)
    }

    @Test
    fun `a player that jumps to 0 by itself is put back and nothing else moves`() {
        val h = SimHarness()
        h.player.pos = 40.0; h.player.paused = false
        h.engine.applyAnchor(playing(40.0, h.theatreMs))
        h.run(3.0)

        h.player.pos = 0.0 // the file reloaded
        h.run(3.0)

        assertInRange(h.trueDrift, -0.25, 0.25)
        assertEquals(40.0, h.engine.anchor!!.position, 0.0) // the shared timeline is untouched
    }

    // ---- Regressions from the first live test against a deployed theatre ------------------------------------

    @Test
    fun `new anchor is applied on arrival not on the next tick`() {
        // The theatre's minimum lead (200 ms) is shorter than a tick (250 ms), so waiting for Tick can miss the
        // scheduled-start window entirely.
        val h = SimHarness()
        h.player.pos = 10.0; h.player.paused = false
        h.engine.applyAnchor(playing(10.0, h.theatreMs))
        h.run(2.0)

        h.engine.applyAnchor(playing(50.0, h.theatreMs + 200, seq = 2))

        assertTrue(h.player.paused)               // holding for the scheduled start...
        assertEqualRounded(50.0, h.player.pos, 3) // ...already at the new position
        h.run(2.0)
        assertInRange(h.trueDrift, -0.03, 0.03)
    }

    @Test
    fun `obeys a seek that arrives after its start time`() {
        val h = SimHarness()
        h.player.pos = 104.0; h.player.paused = false
        h.engine.applyAnchor(playing(104.0, h.theatreMs))
        h.run(2.0)

        h.engine.applyAnchor(playing(165.6, h.theatreMs - 100, seq = 2)) // start time already passed
        h.run(4.0)

        assertInRange(h.trueDrift, -0.25, 0.25)
    }

    @Test
    fun `viewer follows back-to-back seeks without waiting for the throttle`() {
        val h = SimHarness()
        h.player.pos = 104.0; h.player.paused = false
        h.engine.applyAnchor(playing(104.0, h.theatreMs))
        h.run(2.0)

        h.engine.applyAnchor(playing(165.6, h.theatreMs - 50, seq = 2))
        h.run(1.5)
        h.engine.applyAnchor(playing(106.2, h.theatreMs - 50, seq = 3))
        h.run(2.0)

        assertInRange(h.trueDrift, -0.25, 0.25)
        h.player.speedHistory.forEach { assertInRange(it, 0.99, 1.01) } // never "rate-corrects" a 60 s gap
    }

    @Test
    fun `viewer far off does not rate correct while hard seeks are throttled`() {
        val h = SimHarness()
        h.player.pos = 10.0; h.player.paused = false
        h.engine.applyAnchor(playing(10.0, h.theatreMs))
        h.run(3.0)

        // Two local jumps (no new anchor), the second inside the 5 s hard-seek throttle window.
        h.player.seek(h.player.pos + 60)
        h.run(2.0)                             // engine hard-seeks back after the settle period
        assertEquals(2, h.player.seeks)
        h.player.seek(h.player.pos + 60)
        h.run(8.0)

        assertInRange(h.trueDrift, -0.25, 0.25)
        h.player.speedHistory.forEach { assertInRange(it, 0.998, 1.002) } // waits; doesn't bend speed
    }

    @Test
    fun `stale anchors are ignored`() {
        val h = SimHarness()
        h.engine.applyAnchor(playing(10.0, 0.0, seq = 5))
        h.engine.applyAnchor(playing(99.0, 0.0, seq = 4))
        assertEquals(10.0, h.engine.anchor!!.position, 0.0)
    }

    @Test
    fun `personal offset shifts target`() {
        val h = SimHarness()
        h.engine.personalOffsetMs = 500.0
        h.player.pos = 10.0; h.player.paused = false
        h.engine.applyAnchor(playing(10.0, h.theatreMs))

        h.run(40.0)

        assertInRange(h.trueDrift, 0.4, 0.6)
    }

    // ---- From the web client's sync tests (not in the C# suite): the end-of-file, no-file and disabled branches ----

    @Test
    fun `web - waits at the end of a shorter copy`() {
        val h = SimHarness()
        h.player.length = 20.0
        h.player.pos = 18.0; h.player.paused = false
        h.engine.applyAnchor(playing(18.0, h.theatreMs))
        h.run(6.0)
        assertEquals(SyncZone.Waiting, h.engine.status.zone)
    }

    @Test
    fun `web - holds paused while its file isn't loaded`() {
        val h = SimHarness()
        h.engine.requireLoadedItem = true
        h.engine.loadedItemId = "i0"
        h.player.pos = 5.0; h.player.paused = false
        h.engine.applyAnchor(playing(5.0, h.theatreMs))
        h.run(1.0)
        assertEquals(SyncZone.NoFile, h.engine.status.zone)
        assertTrue(h.player.paused)
        h.engine.loadedItemId = "i1"
        h.run(3.0)
        assertFalse(h.player.paused)
    }

    @Test
    fun `web - does nothing until enabled`() {
        val h = SimHarness()
        h.engine.enabled = false
        h.player.pos = 0.0; h.player.paused = false
        h.engine.applyAnchor(playing(100.0, h.theatreMs))
        h.run(2.0)
        assertEquals(0, h.player.seeks)
    }
}

class AnchorTests {
    @Test
    fun `expected position`() {
        val a = Anchor("i1", "playing", 10.0, 1.0, 1000.0, 1)
        assertEquals(10.0, a.expectedAt(500.0), 0.0) // scheduled, not started
        assertEqualRounded(12.0, a.expectedAt(3000.0), 6)
        assertEquals(10.0, a.copy(state = "paused").expectedAt(9000.0), 0.0)
    }
}

class RttJumpTests {
    @Test fun `a jump is over one and a half times and at least 20 ms more - 80 vs 50`() = assertTrue(ClockSync.rttJumped(80.0, 50.0))
    @Test fun `a jump is over one and a half times and at least 20 ms more - 74 vs 50 is under 1,5 x`() = assertFalse(ClockSync.rttJumped(74.0, 50.0))
    @Test fun `a jump is over one and a half times and at least 20 ms more - 19 vs 10 is only 9 ms more, noise`() = assertFalse(ClockSync.rttJumped(19.0, 10.0))
    @Test fun `a jump is over one and a half times and at least 20 ms more - 31 vs 10`() = assertTrue(ClockSync.rttJumped(31.0, 10.0))
    @Test fun `a jump is over one and a half times and at least 20 ms more - nothing committed yet`() = assertFalse(ClockSync.rttJumped(80.0, Double.NaN))

    @Test
    fun `the pending round shows its RTT and can be dropped`() {
        val clock = ClockSync { 0.0 }
        for (rtt in doubleArrayOf(90.0, 30.0, 70.0, 40.0)) clock.addSample(0.0, 0.0, rtt)
        assertEquals(40.0, clock.pendingRttMs, 0.0) // median of the best 3: 30, 40, 70
        clock.discardSamples()
        assertTrue(clock.pendingRttMs.isNaN())
        assertFalse(clock.commit())
    }
}

class TickGapTests {
    @Test
    fun `engine step is capped at one second`() {
        for ((elapsedMs, step) in listOf(
            250.0 to 0.25,
            1000.0 to 1.0,
            10_000.0 to 1.0, // a sleep: one capped step, not ten seconds of correction at once
            -5.0 to 0.0, // the clock went backwards
        )) assertEqualRounded(step, ScreenSession.engineStep(elapsedMs), 6)
    }

    @Test
    fun `a gap is the same as on the web`() = assertEquals(3000.0, ScreenSession.GAP_MS, 0.0)
}
