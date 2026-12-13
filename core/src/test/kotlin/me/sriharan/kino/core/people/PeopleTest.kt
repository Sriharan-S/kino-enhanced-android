package me.sriharan.kino.core.people

import me.sriharan.kino.core.people.People.Action
import me.sriharan.kino.core.protocol.CoHostInfo
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ReadyCheck
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.core.protocol.ScreenInfo
import me.sriharan.kino.core.protocol.ViewerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleTest {
    private val all = Permissions.catalogue.map { it.key }
    private val cohostRole = Role("cohost", "Co-host", "#e8a33d", 900, all, builtin = true)
    private val viewerRole = Role("viewer", "Viewer", null, 0, listOf("chat.send", "chat.gif", "chat.react"), builtin = true)
    private val mod = Role("r1", "Mod", "#3dae5b", 50, listOf("viewers.mute", "viewers.kick", "roles.assign"))
    private val dj = Role("r2", "DJ", null, 20, listOf("playlist.add"))
    private val roles = listOf(cohostRole, viewerRole, mod, dj)

    private val host = ViewerInfo("h", "Asha", isHost = true, permissions = all)
    private val co = ViewerInfo("c", "Lee", coHost = 1, permissions = all)
    private val modV = ViewerInfo("m", "Kim", roles = listOf("r1"), permissions = mod.permissions + viewerRole.permissions)
    private val djV = ViewerInfo("d", "Ben", roles = listOf("r2"), permissions = dj.permissions)
    private val plain = ViewerInfo("p", "zoe", muted = true)
    private val coHosts = listOf(CoHostInfo("c", "Lee"))

    @Test fun ordersByRankThenPriorityThenName() {
        val co2 = ViewerInfo("c2", "Al", coHost = 2)
        val sorted = People.sorted(listOf(plain, djV, co2, modV, host, co, ViewerInfo("q", "Abe")), roles).map { it.name }
        assertEquals(listOf("Asha", "Lee", "Al", "Kim", "Ben", "Abe", "zoe"), sorted)
    }

    @Test fun hostGetsCoHostItemsMakeHostAndEverythingOnAViewer() {
        val a = People.actions(host, plain, roles, coHosts)
        assertEquals(
            listOf(Action.MakeCoHost, Action.MakeHost, Action.ToggleRole(mod, false), Action.ToggleRole(dj, false), Action.Permissions, Action.Unmute, Action.Kick, Action.Ban),
            a,
        )
    }

    @Test fun hostOnACoHostGetsRemoveAndMoves() {
        val two = listOf(CoHostInfo("x", "X"), CoHostInfo("c", "Lee"))
        val a = People.actions(host, co.copy(coHost = 2), roles, two)
        assertTrue(Action.RemoveCoHost in a)
        assertTrue(Action.MoveUp in a)
        assertFalse(Action.MoveDown in a)
        assertFalse(Action.MakeCoHost in a)
    }

    @Test fun coHostCannotActOnCoHostOrHostAndHasNoOwnerItems() {
        assertEquals(emptyList<Action>(), People.actions(co, host, roles, coHosts))
        assertEquals(emptyList<Action>(), People.actions(co, ViewerInfo("c2", "Al", coHost = 2), roles, coHosts))
        val onViewer = People.actions(co, plain, roles, coHosts)
        assertFalse(Action.MakeCoHost in onViewer)
        assertFalse(Action.MakeHost in onViewer)
        assertTrue(Action.Ban in onViewer)
    }

    @Test fun customRankOnlyBelowAndOnlyWhatItHolds() {
        // Mod (50) on DJ (20): roles below 50 (DJ only), mute and kick, no ban, no permissions.
        assertEquals(listOf(Action.ToggleRole(dj, true), Action.Mute, Action.Kick), People.actions(modV, djV, roles, coHosts))
        assertEquals(emptyList<Action>(), People.actions(djV, modV, roles, coHosts))
        assertEquals(emptyList<Action>(), People.actions(modV, modV, roles, coHosts))
    }

    @Test fun makeHostNeedsAConnectedTarget() {
        assertFalse(Action.MakeHost in People.actions(host, plain.copy(connected = false), roles, coHosts))
    }

    @Test fun awayCoHostRowsOnlyGetCoHostItems() {
        val away = People.awayCoHosts(listOf(host), coHosts)
        assertEquals(listOf(People.AwayCoHost("c", "Lee", 1)), away)
        val v = ViewerInfo("c", "Lee", coHost = 1, connected = false)
        assertEquals(listOf(Action.RemoveCoHost), People.actions(host, v, roles, coHosts, away = true))
        assertEquals(emptyList<Action>(), People.actions(co.copy(id = "z"), v, roles, coHosts, away = true))
    }

    @Test fun defaultPositionAndMaxRank() {
        assertEquals(51, People.defaultPosition(1000, roles))
        assertEquals(21, People.defaultPosition(50, roles))
        assertEquals(1, People.defaultPosition(10, roles))
        assertEquals(899, People.defaultPosition(1000, listOf(Role("r9", "Top", null, 899))))
        assertEquals(899, People.maxRank(1000))
        assertEquals(49, People.maxRank(50))
    }

    @Test fun roleAccess() {
        assertFalse(People.access(host, cohostRole, roles).editable)
        val viewer = People.access(host, viewerRole, roles)
        assertTrue(viewer.editable)
        assertFalse(viewer.detailsEditable)
        assertTrue(People.access(host, mod, roles).deletable)
        assertFalse(People.access(modV, dj, roles).editable) // no roles.manage
        val manager = modV.copy(permissions = modV.permissions + "roles.manage")
        assertTrue(People.access(manager, dj, roles).editable)
        assertFalse(People.access(manager, mod, roles).editable) // same rank
    }

    @Test fun roleDetail() {
        assertEquals("Rank 900 (built in) · 19 permissions", People.roleDetail(cohostRole))
        assertEquals("Rank 0 (everyone) · 3 permissions", People.roleDetail(viewerRole))
        assertEquals("Rank 20 · 1 permission", People.roleDetail(dj))
    }

    @Test fun dotColours() {
        assertEquals(People.DotColour.Host, People.dotColour(host, roles))
        assertEquals(People.DotColour.Hex("#e8a33d"), People.dotColour(co, roles))
        assertEquals(People.DotColour.Hex("#3dae5b"), People.dotColour(modV, roles))
        assertEquals(People.DotColour.None, People.dotColour(djV, roles))
    }

    @Test fun statusBandsAndDevices() {
        assertEquals("🟢 in sync", People.statusText("sync"))
        assertEquals("⚠ file differs", People.statusText("mismatch"))
        assertEquals("🟢 in sync", People.statusText("from-the-future"))
        assertEquals(People.Band.Good, People.band(99.0))
        assertEquals(People.Band.Fair, People.band(100.0))
        assertEquals(People.Band.Fair, People.band(250.0))
        assertEquals(People.Band.Poor, People.band(251.0))
        assertEquals(null, People.band(null))
        assertEquals("Android", People.deviceName("android"))
        assertEquals("Web", People.deviceName("web"))
        assertEquals(null, People.deviceName(null))
        assertEquals("Web browser", People.deviceLabel("web"))
        assertEquals("Windows", People.deviceLabel("windows"))
        assertEquals("Linux", People.deviceLabel("linux"))
        assertEquals("Android", People.deviceLabel("android"))
        assertEquals(null, People.deviceLabel("fridge"))
        assertEquals(null, People.deviceLabel(null))
    }

    @Test fun overrides() {
        assertTrue(People.fromRoles(plain, roles, "chat.send"))
        assertFalse(People.fromRoles(plain, roles, "playback.seek"))
        assertTrue(People.fromRoles(co, roles, "playback.seek"))
        assertTrue(People.fromRoles(djV, roles, "playlist.add"))
        val both = plain.copy(allow = listOf("playback.seek"), deny = listOf("playback.seek"))
        assertEquals(People.Choice.Deny, People.initialChoice(both, "playback.seek"))
        assertEquals(People.Choice.Allow, People.initialChoice(plain.copy(allow = listOf("playback.seek")), "playback.seek"))
        assertEquals(People.Choice.Inherit, People.initialChoice(plain, "playback.seek"))
    }

    @Test fun readyTallyCountsConnectedOnly() {
        val r = ReadyCheck(1, "Asha", 30_000.0, mapOf("h" to true, "c" to true, "gone" to true, "p" to false))
        val t = People.tally(r, listOf(host, co, plain, djV.copy(connected = false)))
        assertEquals(People.Tally(2, 3), t)
        assertEquals("Ready check: 2 of 3 ready", People.readyResult(t))
        assertEquals("Everyone is ready", People.readyResult(People.Tally(3, 3)))
        assertEquals(30, People.secondsLeft(r, 0.0))
        assertEquals(1, People.secondsLeft(r, 29_001.0))
        assertEquals(0, People.secondsLeft(r, 40_000.0))
        assertEquals("Waiting for Kim, Ben…", People.holdText(listOf("Kim", "Ben")))
    }

    private val screen = ScreenInfo("7K3QXM", "Movie night", "public", 10)

    private fun change(d: People.SettingsDraft, s: ScreenInfo = screen) = People.settingsChange(s, d)

    @Test fun settingsValidation() {
        val d = People.SettingsDraft.of(screen)
        assertEquals(People.SettingsResult.Invalid("The screen needs a name (1 to 64 characters)."), change(d.copy(name = "   ")))
        assertEquals(People.SettingsResult.Invalid("Max viewers must be 2 to 25."), change(d.copy(maxViewers = "26")))
        assertEquals(People.SettingsResult.Invalid("Max viewers must be 2 to 25."), change(d.copy(maxViewers = "")))
        assertEquals(People.SettingsResult.Invalid("Set a password to make the screen private."), change(d.copy(isPrivate = true)))
        assertEquals(People.SettingsResult.Invalid("The password can be at most 128 characters."), change(d.copy(isPrivate = true, password = "x".repeat(129))))
    }

    /** C-4.8: the switch only where the theatre has it (showNowPlaying present), sent only when it changed. */
    @Test fun nowPlayingIsSentOnlyWhereOfferedAndChanged() {
        val older = People.SettingsDraft.of(screen)
        assertNull(older.showNowPlaying) // an older theatre: not offered
        assertNull((change(older.copy(showNowPlaying = true)) as People.SettingsResult.Ok).change.showNowPlaying) // never sent

        val offered = screen.copy(showNowPlaying = false)
        val d = People.SettingsDraft.of(offered)
        assertEquals(false, d.showNowPlaying)
        assertTrue((change(d, offered) as People.SettingsResult.Ok).change.isEmpty)
        val on = (change(d.copy(showNowPlaying = true), offered) as People.SettingsResult.Ok).change
        assertEquals(People.SettingsChange(showNowPlaying = true), on)
        assertTrue(on.hasScreenFields) // goes in settings.update
    }

    /** YouTube quality (docs §6.3): only where the theatre has it, "auto" or a height, sent only when it changed. */
    @Test fun youTubeQualityIsSentOnlyWhereOfferedAndChanged() {
        assertNull(People.SettingsDraft.of(screen).youtubeQuality) // an older theatre: not offered
        assertNull((change(People.SettingsDraft.of(screen).copy(youtubeQuality = "720")) as People.SettingsResult.Ok).change.youtubeQuality)
        val offered = screen.copy(youtubeQuality = kotlinx.serialization.json.JsonPrimitive(1080))
        val d = People.SettingsDraft.of(offered)
        assertEquals("1080", d.youtubeQuality)
        assertTrue((change(d, offered) as People.SettingsResult.Ok).change.isEmpty)
        val auto = (change(d.copy(youtubeQuality = "auto"), offered) as People.SettingsResult.Ok).change
        assertEquals(People.SettingsChange(youtubeQuality = "auto"), auto)
        assertTrue(auto.hasScreenFields)
    }

    @Test fun settingsSendOnlyWhatChanged() {
        val d = People.SettingsDraft.of(screen)
        assertTrue((change(d) as People.SettingsResult.Ok).change.isEmpty)
        val c = (change(d.copy(name = "  Film   club ", isPrivate = true, password = "pw", hidden = true, waitForEveryone = true)) as People.SettingsResult.Ok).change
        assertEquals(People.SettingsChange(name = "Film club", isPrivate = true, password = "pw", hidden = true, waitForEveryone = true), c)
        assertTrue(c.hasScreenFields)
        // Already private: an empty password keeps the current one.
        val priv = screen.copy(visibility = "private", hidden = true)
        val c2 = (change(People.SettingsDraft.of(priv).copy(autoAdvance = false), priv) as People.SettingsResult.Ok).change
        assertEquals(People.SettingsChange(autoAdvance = false), c2)
        assertFalse(c2.hasScreenFields)
        // Going public clears hidden.
        val c3 = (change(People.SettingsDraft.of(priv).copy(isPrivate = false), priv) as People.SettingsResult.Ok).change
        assertEquals(People.SettingsChange(isPrivate = false, hidden = false), c3)
    }
}
