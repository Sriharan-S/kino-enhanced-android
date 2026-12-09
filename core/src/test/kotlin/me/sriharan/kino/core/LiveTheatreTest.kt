package me.sriharan.kino.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.sriharan.kino.core.identity.DeviceIdentity
import me.sriharan.kino.core.net.TheatreApi
import me.sriharan.kino.core.net.TheatreEntry
import me.sriharan.kino.core.net.TheatreException
import me.sriharan.kino.core.net.TheatreNetwork
import me.sriharan.kino.core.protocol.CreateScreenRequest
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.core.sync.SimPlayer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * End-to-end checks against a real theatre (ported from the Windows LiveTheatreTests). Opt-in: set KINO_LIVE_THEATRE to
 * its URL, e.g. `https://kino-aurora.srie.workers.dev` or `http://127.0.0.1:8787`. Without it they are reported as
 * skipped (an assumption fails), not passed, as [LiveFact] does on Windows. CI sets it (a local theatre), so nothing here
 * may assume a remote theatre's latency.
 */
class LiveTheatreTest {
    private val url: String? = System.getenv("KINO_LIVE_THEATRE")?.takeIf { it.isNotBlank() }

    @Before
    fun live() = assumeTrue("Set KINO_LIVE_THEATRE to a theatre's URL (e.g. http://127.0.0.1:8787) to run the live tests.", url != null)

    private fun api() = TheatreApi(url!!.toHttpUrl())

    /** The Windows tests' profiles ("test-live-host", "test-live-viewer"), kept between runs as there. */
    private fun identity(profile: String) =
        DeviceIdentity.loadOrCreate(File(File(System.getProperty("java.io.tmpdir"), "kino-tests"), profile))

    /** `await using`: sessions given to [closing] are closed at the end, last first, even when the test fails. */
    private class Sessions(scope: CoroutineScope) : CoroutineScope by scope {
        val open = mutableListOf<ScreenSession>()
        fun closing(s: ScreenSession) = s.also { open.add(it) }
    }

    private fun live(block: suspend Sessions.() -> Unit) = runBlocking {
        val sessions = Sessions(this)
        try {
            sessions.block()
        } finally {
            for (s in sessions.open.reversed()) s.close()
        }
    }

    @Test
    fun private_screen_rejects_wrong_password_and_accepts_right_one() = live {
        val api = api()
        val host = identity("test-live-host")
        val viewer = identity("test-live-viewer")

        val (hostSession, created) = ScreenSession.create(
            api, host, SimPlayer(), CreateScreenRequest("Live test", "private", "letmein1", hidden = true), "Host",
        )
        closing(hostSession)
        assertTrue(hostSession.isHost)

        val network = TheatreNetwork(listOf(TheatreEntry("live", "Live", url!!)))
        val (found, _) = network.resolve(created.code)
        assertNotNull(found)
        assertTrue(found!!.screen.requiresPassword)

        val lobby = api.lobby()
        assertFalse(lobby!!.screens.any { it.code == created.code }) // hidden private screens aren't listed

        val wrong = assertThrows<TheatreException> {
            ScreenSession.joinResolved(found.api, viewer, SimPlayer(), found.screen, "Viewer", "nope")
        }
        assertEquals("wrong_password", wrong.code)

        val joined = closing(ScreenSession.joinResolved(found.api, viewer, SimPlayer(), found.screen, "Viewer", "letmein1"))
        assertFalse(joined.isHost)
        assertEquals(2, joined.viewers.value.size)
    }

    @Test
    fun co_host_takes_over_the_timeline_while_the_host_is_away() = live {
        val api = api()
        val hostId = identity("test-live-host")
        val coId = identity("test-live-viewer")

        // Not `await using` on Windows (the test leaves it itself); closed at the end too if the test fails first.
        val (host, created) = ScreenSession.create(api, hostId, SimPlayer(), CreateScreenRequest("Handover test", "public"), "Host")
        closing(host)
        val resolved = api.resolve(created.code)!!
        val co = closing(ScreenSession.joinResolved(api, coId, SimPlayer(), resolved, "Co"))
        assertFalse(co.isTimelineAuthority)

        waitFor { co.viewers.value.size == 2 }
        host.setCoHost(co.self.value!!.id, true)
        waitFor { co.self.value?.coHost == 1 }
        assertTrue(co.can(Permissions.VIEWERS_KICK)) // co-hosts get every permission
        assertFalse(co.isTimelineAuthority)

        host.close() // host leaves
        waitFor { co.self.value?.actingHost == true }
        assertTrue(co.isTimelineAuthority) // the acting host runs the controls now

        val back = closing(ScreenSession.joinResolved(api, hostId, SimPlayer(), resolved, "Host"))
        assertTrue(back.isHost)
        waitFor { co.self.value?.actingHost == false }
        assertFalse(co.isTimelineAuthority)
        back.closeScreen()
    }

    @Test
    fun a_resync_round_that_sees_the_RTT_jump_runs_a_full_burst_instead() = live {
        val api = api()
        val (host, _) = ScreenSession.create(
            api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("RTT jump test", "public"), "Host",
        )
        closing(host)
        host.pingHeadStartForTestMs = 50.0 // a path at least 50 ms long, whatever the theatre (CI's is local, about 1 ms)
        host.clock.setCommittedRttForTest(1.0) // as if the last commit had measured 1 ms: the 50 ms path is a jump (C-11.4)
        host.resyncNow()
        assertEquals(1, host.rttJumpBursts)
        assertTrue(host.clock.rttMs > 1) // the full burst committed the real path
        host.resyncNow() // within 10 s: an ordinary round, committed
        assertEquals(1, host.rttJumpBursts)
    }

    @Test
    fun a_long_gap_between_ticks_runs_a_full_clock_burst() = live {
        val api = api()
        val (host, _) = ScreenSession.create(
            api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Gap test", "public"), "Host",
        )
        closing(host)
        host.simulateTickGap(10_000.0) // as if the device slept for 10 s (C-11.23)
        waitFor { host.gapBursts == 1 }
        delay(3000) // 8 pings, then the commit
        assertTrue(host.clock.isSynced)
        assertEquals(1, host.gapBursts)
    }

    @Test
    fun network_drop_reconnects_silently_and_kick_does_not() = live {
        val api = api()
        val (host, created) = ScreenSession.create(
            api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Reconnect test", "private", "pw123456"), "Host",
        )
        closing(host)
        val resolved = api.resolve(created.code)!!
        val viewer = closing(
            ScreenSession.joinResolved(api, identity("test-live-viewer"), SimPlayer(), resolved, "Viewer", "pw123456")
        )
        val id = viewer.self.value!!.id

        var reconnecting = 0
        var reconnected = 0
        var closed: String? = null
        val events = launch(start = CoroutineStart.UNDISPATCHED) { // subscribed before anything happens
            viewer.events.collect {
                when (it) {
                    SessionEvent.Reconnecting -> reconnecting++
                    SessionEvent.Reconnected -> reconnected++
                    is SessionEvent.Closed -> closed = it.reason
                    else -> {}
                }
            }
        }
        try {
            viewer.simulateNetworkDrop()
            waitFor { reconnected == 1 } // no password needed: the theatre remembers this viewer
            assertEquals(1, reconnecting)
            assertNull(closed)
            waitFor { host.viewers.value.any { it.id == id && it.connected } }

            // Settings and code changes reach everyone.
            host.updateSettings(name = "Renamed", maxViewers = 6)
            waitFor { viewer.screen.value?.name == "Renamed" && viewer.screen.value?.maxViewers == 6 }
            val oldCode = host.code.value
            host.regenerateCode()
            waitFor { host.code.value != oldCode }
            assertNull(api.resolve(oldCode))
            assertEquals(oldCode, viewer.code.value) // only screen.invite holders get the new code (protocol §4.5)

            host.kick(id)
            waitFor { closed != null }
            assertEquals("kicked", closed)
            assertEquals(1, reconnecting) // a kick is final: no reconnect attempt
            host.closeScreen()
        } finally {
            events.cancel()
        }
    }

    @Test
    fun playlist_reaches_everyone_and_advances_on_the_theatre() = live {
        val api = api()
        val (host, created) = ScreenSession.create(
            api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Playlist test", "public"), "Host",
        )
        closing(host)
        val viewer = closing(
            ScreenSession.joinResolved(api, identity("test-live-viewer"), SimPlayer(), api.resolve(created.code)!!, "Viewer")
        )

        host.addToPlaylist(listOf(ScreenSession.NewItem.local("EP 1.mkv", 2.0), ScreenSession.NewItem.local("EP 2.mkv", 600.0)))
        waitFor { viewer.playlist.value.size == 2 && viewer.currentItem.value?.name == "EP 1.mkv" }

        host.playItem(viewer.playlist.value[0].id)
        waitFor { viewer.currentItem.value?.name == "EP 2.mkv" && viewer.engine.anchor?.isPlaying == true } // after ~2 s

        viewer.skip(next = false) // viewers can't skip
        host.closeScreen()
    }

    @Test
    fun shared_subtitles_reach_viewers_intact() = live {
        val api = api()
        val (host, created) = ScreenSession.create(
            api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Subs test", "public"), "Host",
        )
        closing(host)
        val viewer = closing(
            ScreenSession.joinResolved(api, identity("test-live-viewer"), SimPlayer(), api.resolve(created.code)!!, "Viewer")
        )
        host.addToPlaylist(listOf(ScreenSession.NewItem.local("EP 1.mkv", 1400.0)))
        waitFor { host.playlist.value.size == 1 }

        val srt = "1\n00:00:01,000 --> 00:00:03,000\nHéllo, ünïcode ✓\n"
        val path = File(System.getProperty("java.io.tmpdir"), "kino-${UUID.randomUUID().toString().replace("-", "")}.en.srt")
        path.writeText(srt, Charsets.UTF_8)
        try {
            val meta = host.shareSubtitle(host.playlist.value[0].id, path.path)
            waitFor { viewer.subs.value.any { it.id == meta.id } }
            val got = viewer.downloadSubtitle(viewer.subs.value.single())
            assertEquals(srt, got.toString(Charsets.UTF_8))

            val denied = assertThrows<TheatreException> { viewer.shareSubtitle(host.playlist.value[0].id, path.path) }
            assertEquals(403, denied.status) // viewers lack subtitles.share by default
        } finally {
            path.delete()
            host.closeScreen()
        }
    }

    @Test
    fun buffering_viewer_holds_the_screen_and_ready_checks_tally() = live {
        val api = api()
        val (host, created) = ScreenSession.create(
            api, identity("test-live-host"), SimPlayer().apply { pos = 0.0 }, CreateScreenRequest("Hold test", "public"), "Host",
        )
        closing(host)
        val viewerPlayer = SimPlayer()
        val viewer = closing(
            ScreenSession.joinResolved(api, identity("test-live-viewer"), viewerPlayer, api.resolve(created.code)!!, "Viewer")
        )

        host.setBufferingPolicy(waitForEveryone = true)
        host.addToPlaylist(listOf(ScreenSession.NewItem.local("Movie.mkv", 6000.0)))
        waitFor { host.playlist.value.size == 1 && host.screen.value?.bufferingPolicy == "wait" }
        host.playItem(host.playlist.value[0].id)
        waitFor { host.engine.anchor?.isPlaying == true }

        viewerPlayer.buffering = true // the viewer's engine sees it; after 2 s the session reports "buffering"
        waitFor { host.hold.value == listOf("Viewer") }
        assertFalse(host.engine.anchor!!.isPlaying)
        assertEquals("buffering", host.viewers.value.single { it.name == "Viewer" }.status)

        viewerPlayer.buffering = false
        waitFor { host.hold.value == null && host.engine.anchor?.isPlaying == true }

        host.startReadyCheck()
        waitFor { viewer.ready.value?.done == false }
        viewer.answerReady(viewer.ready.value!!.id, ready = true)
        waitFor { host.ready.value?.done == true }
        assertEquals(2, host.ready.value!!.answers.count { it.value })
        host.closeScreen()
    }

    @Test
    fun a_drop_during_the_joins_clock_burst_reconnects_instead_of_going_quiet() = live {
        val api = api()
        val (host, created) = ScreenSession.create(api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Join drop test", "public"), "Host")
        closing(host)
        val resolved = api.resolve(created.code)!!

        // The connection drops right after the welcome, while the join's clock burst runs.
        ScreenSession.dropAfterWelcomeForTest = { it.simulateNetworkDrop() }
        val viewer = try {
            closing(ScreenSession.joinResolved(api, identity("test-live-viewer"), SimPlayer(), resolved, "Viewer"))
        } finally {
            ScreenSession.dropAfterWelcomeForTest = null
        }
        val reconnected = AtomicInteger(0)
        val watch = launch(start = CoroutineStart.UNDISPATCHED) {
            viewer.events.collect { if (it is SessionEvent.Reconnected) reconnected.incrementAndGet() }
        }
        try {
            waitFor { reconnected.get() == 1 } // it used to stay offline, looking joined
            host.seek(150.0)
            waitFor { (viewer.engine.anchor?.position ?: 0.0) >= 150 } // and it hears the screen again
        } finally {
            watch.cancel()
        }
    }

    @Test
    fun a_refused_reconnect_reports_closed_once() = live {
        val api = api()
        val (host, created) = ScreenSession.create(api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Closed once test", "public"), "Host")
        closing(host)
        val resolved = api.resolve(created.code)!!
        val viewer = closing(ScreenSession.joinResolved(api, identity("test-live-viewer"), SimPlayer(), resolved, "Viewer"))
        waitFor { host.viewers.value.size == 2 }
        val reasons = ConcurrentLinkedQueue<String>()
        val watch = launch(start = CoroutineStart.UNDISPATCHED) {
            viewer.events.collect { if (it is SessionEvent.Closed) reasons.add(it.reason) }
        }
        try {
            val id = viewer.self.value!!.id
            viewer.simulateNetworkDrop() // the viewer reconnects after 300 ms…
            host.ban(id) // …and is refused: banned
            waitFor { reasons.isNotEmpty() }
            delay(2000) // a second report would come straight after the first
            assertEquals(listOf("banned"), reasons.toList())
        } finally {
            watch.cancel()
        }
    }

    @Test
    fun clock_bursts_run_one_at_a_time() = live {
        val (host, _) = ScreenSession.create(api(), identity("test-live-host"), SimPlayer(), CreateScreenRequest("Burst guard test", "public"), "Host")
        closing(host)
        val before = host.burstsRun
        listOf(launch { host.resyncNow() }, launch { host.resyncNow() }, launch { host.resyncNow() }).forEach { it.join() }
        assertEquals(before + 1, host.burstsRun) // the other two were dropped, not mixed into the same commit
    }

    @Test
    fun leaving_switches_the_sync_engine_off() = live {
        val (host, _) = ScreenSession.create(api(), identity("test-live-host"), SimPlayer(), CreateScreenRequest("Engine off test", "public"), "Host")
        assertTrue(host.engine.enabled)
        host.closeScreen()
        host.close()
        assertFalse(host.engine.enabled) // the player is no longer driven by a screen it left
    }

    @Test
    fun a_new_name_reaches_everyone_and_survives_a_reconnect() = live {
        val api = api()
        val (host, created) = ScreenSession.create(api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Rename test", "public"), "Host")
        closing(host)
        val resolved = api.resolve(created.code)!!
        val viewer = closing(ScreenSession.joinResolved(api, identity("test-live-viewer"), SimPlayer(), resolved, "Before"))
        assertTrue(viewer.supports(ProtocolInfo.Features.NAME_SET))

        assertTrue(viewer.setName("  After   now "))
        assertEquals("After now", viewer.displayName)
        waitFor { host.viewers.value.any { it.name == "After now" } }
        waitFor { host.chat.value.any { it.isSystem && it.text?.contains("is now called") == true } }

        // The reconnect's hello carries the new name, so it isn't set back.
        var back = false
        val events = launch(start = CoroutineStart.UNDISPATCHED) { viewer.events.collect { if (it == SessionEvent.Reconnected) back = true } }
        try {
            viewer.simulateNetworkDrop()
            waitFor { back }
            waitFor { viewer.self.value?.name == "After now" }
            assertFalse(host.viewers.value.any { it.name == "Before" })
        } finally {
            events.cancel()
        }
        host.closeScreen()
    }

    @Test
    fun only_invite_holders_get_a_new_code_and_the_others_still_reconnect() = live {
        val api = api()
        val (host, created) = ScreenSession.create(api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Invite test", "public"), "Host")
        closing(host)
        val resolved = api.resolve(created.code)!!
        val viewer = closing(ScreenSession.joinResolved(api, identity("test-live-viewer"), SimPlayer(), resolved, "Viewer"))
        assertTrue(host.canInvite)
        assertFalse(viewer.canInvite) // the Viewer role has no screen.invite by default
        assertTrue(viewer.supports(ProtocolInfo.Features.INVITE_PERMISSION))

        host.regenerateCode()
        waitFor { host.code.value != created.code }
        delay(500)
        assertEquals(created.code, viewer.code.value) // never sent the new code (protocol §4.5)

        var back = false
        val events = launch(start = CoroutineStart.UNDISPATCHED) { viewer.events.collect { if (it == SessionEvent.Reconnected) back = true } }
        try {
            viewer.simulateNetworkDrop() // reconnects with the retired code it has
            waitFor { back }
            assertEquals(created.code, viewer.code.value)
        } finally {
            events.cancel()
        }

        // Given screen.invite (a co-host), the viewer gets the current code at once.
        host.setCoHost(viewer.self.value!!.id, true)
        waitFor { viewer.canInvite && viewer.code.value == host.code.value }
        host.closeScreen()
    }

    @Test
    fun the_lobby_shows_what_is_playing_when_the_host_turns_it_on() = live {
        val api = api()
        val (host, created) = ScreenSession.create(api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Now playing test", "public"), "Host")
        closing(host)
        assertEquals(false, host.screen.value?.showNowPlaying) // offered (lobby.nowPlaying), off by default
        host.loadLocal("Film night.mkv", 120.0)
        waitFor { host.currentItem.value != null }

        host.updateSettings(showNowPlaying = true)
        waitFor { host.screen.value?.showNowPlaying == true }
        var shown: String? = null
        val deadline = System.nanoTime() + 10_000_000_000L
        while (shown == null && System.nanoTime() < deadline) {
            shown = api.lobby()?.screens?.firstOrNull { it.code == created.code }?.nowPlaying
            if (shown == null) delay(250)
        }
        assertEquals("Film night.mkv", shown)
        host.closeScreen()
    }

    @Test
    fun a_member_joins_a_private_screen_again_without_the_password() = live {
        val api = api()
        val (host, created) = ScreenSession.create(api, identity("test-live-host"), SimPlayer(), CreateScreenRequest("Member test", "private", "letmein1"), "Host")
        closing(host)
        val resolved = api.resolve(created.code)!!
        val viewerId = identity("test-live-viewer")
        val first = ScreenSession.joinResolved(api, viewerId, SimPlayer(), resolved, "Viewer", "letmein1")
        first.close() // left with "leave": no reconnect grace

        // A later join (as from the lobby) without the password: members are let back in (C-6.8).
        val again = closing(ScreenSession.joinResolved(api, viewerId, SimPlayer(), resolved, "Viewer", password = null))
        assertEquals(2, again.viewers.value.size)
        host.closeScreen()
    }

    private suspend fun waitFor(condition: () -> Boolean) {
        // Generous: reconnect backoff plus round trips to a real theatre can take several seconds.
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > deadline) throw TimeoutException("condition not met within 20 s")
            delay(50)
        }
    }

    /** xUnit's Assert.ThrowsAsync: exactly [T] (not a subclass), returned. */
    private suspend inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e.javaClass == T::class.java) return e as T
            throw AssertionError("expected ${T::class.java.simpleName}, got ${e.javaClass.simpleName}: ${e.message}", e)
        }
        fail("expected ${T::class.java.simpleName}, nothing was thrown")
        throw IllegalStateException()
    }
}
