package me.sriharan.kino.core.sync

import me.sriharan.kino.core.media.MakeScreen
import me.sriharan.kino.core.protocol.Anchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Make it a screen (docs §13.9) against the real engine: the screen's anchors arrive as a new screen sends them (empty,
 * paused at 0; the `load`ed item, paused at 0; the `seek` to where the player is; `play` with a lead), while the
 * player that played alone goes on. Held ([PlaybackSwitch.held]) until the anchor is the one asked for, the engine never
 * pauses or rewinds it; afterwards it closes the small drift by speed alone, without a seek.
 */
class MakeScreenHandoverTest {
    private val player = SimPlayer()
    private val sw = PlaybackSwitch(player)
    private val scheduled = mutableListOf<Pair<Double, () -> Unit>>()
    private val theatreMs: Double get() = player.nowSeconds * 1000 + 1_000_000
    private val engine = SyncEngine(sw, { theatreMs }, { player.nowSeconds * 1000 }, null) { d, a -> scheduled.add(theatreMs + d to a) }
    private var seq = 0L
    private var everPaused = false
    private var lowest = Double.MAX_VALUE

    private fun anchor(item: String?, playing: Boolean, position: Double, atMs: Double = theatreMs) =
        engine.applyAnchor(Anchor(item, if (playing) "playing" else "paused", position, 1.0, atMs, ++seq))

    private fun run(seconds: Double, step: Double = 0.005) {
        var untilTick = 0.0
        var t = 0.0
        while (t < seconds) {
            player.advance(step)
            for (i in scheduled.indices.reversed()) if (scheduled[i].first <= theatreMs) scheduled.removeAt(i).second()
            untilTick -= step
            if (untilTick <= 0) {
                engine.tick(0.25)
                untilTick += 0.25
            }
            if (player.paused) everPaused = true
            lowest = minOf(lowest, player.pos)
            t += step
        }
    }

    private fun settled(item: String, position: Double, playing: Boolean): Boolean {
        val a = engine.anchor ?: return false
        return MakeScreen.settled(a.itemId, a.isPlaying, a.position, a.at, item, position, playing, theatreMs)
    }

    @Test
    fun a_playing_file_carries_on_and_only_its_speed_is_corrected() {
        player.pos = 1234.0
        player.paused = false
        player.length = 5400.0
        engine.requireLoadedItem = true
        sw.held = true // before the screen is created

        anchor(null, false, 0.0) // the empty screen's welcome
        run(0.8) // the clock burst, the join
        anchor("i1", false, 0.0) // load: the item is current, paused at 0
        run(0.15)
        val at = player.pos // where the player is when the seek is sent
        anchor("i1", false, at) // seek
        run(0.05)
        anchor("i1", true, at, theatreMs + 300) // play, with the theatre's lead
        var waited = 0.0
        while (!settled("i1", at, true)) {
            run(0.05)
            waited += 0.05
            assertTrue("never settled", waited < 5)
        }
        engine.loadedItemId = "i1"
        sw.held = false
        run(60.0)

        assertFalse("the engine paused it", everPaused)
        assertTrue("it went back (lowest ${lowest})", lowest >= 1234.0)
        assertEquals("the engine seeked", 0, player.seeks)
        val drift = player.pos - engine.anchor!!.expectedAt(theatreMs)
        assertTrue("drift $drift", abs(drift) < SyncSettings.Default.enterCorrection)
    }

    @Test
    fun a_paused_file_stays_where_it_is() {
        player.pos = 600.0
        player.paused = true
        player.length = 5400.0
        engine.requireLoadedItem = true
        sw.held = true

        anchor(null, false, 0.0)
        run(0.8)
        anchor("i1", false, 0.0)
        run(0.15)
        anchor("i1", false, 600.0)
        run(0.05)
        assertTrue(settled("i1", 600.0, false))
        engine.loadedItemId = "i1"
        sw.held = false
        run(5.0)

        assertEquals(600.0, player.pos, 0.0)
        assertEquals(0, player.seeks)
        assertTrue(player.paused)
    }

    @Test
    fun without_the_hold_the_empty_screen_would_pause_and_rewind_it() {
        // Why the hold exists: the new screen's first anchor is paused at 0 with no item.
        player.pos = 1234.0
        player.paused = false
        engine.requireLoadedItem = true
        anchor(null, false, 0.0)
        run(1.0)
        assertTrue(player.paused)
        assertTrue(player.pos < 1.0)
    }
}
