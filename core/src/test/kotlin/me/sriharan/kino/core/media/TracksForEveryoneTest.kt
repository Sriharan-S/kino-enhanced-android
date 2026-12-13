package me.sriharan.kino.core.media

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.sriharan.kino.core.net.ScreenConnection
import me.sriharan.kino.core.people.People
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.core.protocol.TrackPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tracks for everyone (docs §13.8, Reference-Subtitles-View-and-Storage §3.4): describing, applying and showing. */
class TracksForEveryoneTest {
    private val jpn = TrackDesc(1, "jpn", "Japanese", "aac", 2)
    private val eng = TrackDesc(2, "eng", "English", "eac3", 6)
    private val com = TrackDesc(3, "eng", "Commentary", "aac", 2)
    private val audio = listOf(jpn, eng, com)
    private fun t(d: TrackDesc) = TrackChoice.Track(d)

    private fun rule(default: TrackChoice?, allowed: List<TrackChoice>? = null, rev: Long = 5, by: String = "Asha") = TrackRule(default, allowed, rev, by)

    @Test fun describesTheTracksThatComeWithTheVideo() {
        val list = listOf(
            MediaTrack(7, "audio", "x", true, lang = "jpn", title = "  Japanese   main ", codec = "aac", channels = 2),
            MediaTrack(8, "sub", "y", false, lang = "und", codec = "subrip", forced = true),
            MediaTrack(9, "audio", "z", false, external = true, lang = "eng"),
            MediaTrack(10, "audio", "w", false, title = "x".repeat(150), codec = "bad codec!", channels = 99),
        )
        val a = TrackMatch.describe(list, "audio")
        assertEquals(listOf(7, 10), a.map { it.first.id })
        assertEquals(TrackDesc(1, "jpn", "Japanese main", "aac", 2), a[0].second)
        assertEquals(TrackDesc(2, null, "x".repeat(100), null, null), a[1].second)
        assertEquals(TrackDesc(1, null, null, "subrip", null, true), TrackMatch.describe(list, "sub").single().second)
        // YouTube natively: its external tracks come with the video.
        assertEquals(3, TrackMatch.describe(list, "audio") { true }.size)
    }

    @Test fun aDefaultAppliesWhenTheItemLoads() {
        val f = TracksForEveryone()
        val o = f.loaded("i1", TrackPart.Audio, rule(t(eng.copy(index = 9, lang = "en"))), audio, t(jpn), holder = false)
        assertEquals(t(eng), o.select)
        assertNull(o.notice) // loading applies quietly
        assertEquals(5L, f.appliedRev("i1", TrackPart.Audio))
    }

    @Test fun theViewersOwnPickUnderTheSameRevStays() {
        val f = TracksForEveryone()
        val r = rule(t(eng))
        f.loaded("i1", TrackPart.Audio, r, audio, t(jpn), false)
        f.picked("i1", TrackPart.Audio, t(com), r)
        assertEquals(t(com), f.loaded("i1", TrackPart.Audio, r, audio, t(jpn), false).select)
        // A higher rev overrides it, with a notice.
        val up = f.updated("i1", TrackPart.Audio, r.copy(rev = 6), audio, t(com), false)!!
        assertEquals(t(eng), up.select)
        assertEquals("Asha chose the audio track for everyone: English · ENG · eac3 · 6 ch", up.notice)
        // The same rev again changes nothing.
        assertNull(f.updated("i1", TrackPart.Audio, r.copy(rev = 6), audio, t(com), false))
    }

    @Test fun withoutARuleTheOwnPickComesBack() {
        val f = TracksForEveryone()
        f.picked("i1", TrackPart.Audio, t(com), null)
        assertEquals(TrackOutcome(t(com), null), f.loaded("i1", TrackPart.Audio, null, audio, t(jpn), false))
        assertEquals(TrackOutcome(null, null), f.loaded("i2", TrackPart.Audio, null, audio, t(jpn), false))
    }

    @Test fun noMatchKeepsTheAutomaticChoiceAndSaysSo() {
        val f = TracksForEveryone()
        val o = f.loaded("i1", TrackPart.Audio, rule(t(TrackDesc(1, "fre", "French"))), audio, t(jpn), false)
        assertNull(o.select)
        assertEquals("Your copy doesn't have the audio track chosen for everyone (French · FRE), so Kino kept its own choice.", o.notice)
    }

    @Test fun aLockMovesOnlyThoseOutsideIt() {
        val f = TracksForEveryone()
        val lock = rule(null, listOf(t(eng), t(com)), rev = 8, by = "Cleo")
        assertNull(f.updated("i1", TrackPart.Audio, lock, audio, t(com), false)) // allowed: stays, no notice
        val g = TracksForEveryone()
        val o = g.updated("i1", TrackPart.Audio, lock, audio, t(jpn), false)!!
        assertEquals(t(eng), o.select)
        assertEquals("Cleo limited the audio tracks; switched to English · ENG · eac3 · 6 ch", o.notice)
        // Holders aren't held.
        assertNull(TracksForEveryone().updated("i1", TrackPart.Audio, lock, audio, t(jpn), holder = true))
    }

    @Test fun aLockThisCopyHasNothingOfDoesntApply() {
        val o = TracksForEveryone().updated("i1", TrackPart.Audio, rule(null, listOf(t(TrackDesc(1, "ger")))), audio, t(jpn), false)!!
        assertNull(o.select)
        assertEquals("None of the audio tracks allowed for everyone are in your copy, so you can pick any.", o.notice)
        val v = TracksForEveryone.view(TrackPart.Audio, rule(null, listOf(t(TrackDesc(1, "ger")))), audio, false)
        assertTrue(v.allows(t(jpn)))
    }

    @Test fun subtitlesOffForEveryone() {
        val subs = listOf(TrackDesc(1, "eng", "Full", "subrip", forced = false))
        val f = TracksForEveryone()
        val o = f.updated("i1", TrackPart.Subtitle, rule(TrackChoice.Off, by = "Asha"), subs, t(subs[0]), false)!!
        assertEquals(TrackChoice.Off, o.select)
        assertEquals("Asha chose the subtitles for everyone: Off", o.notice)
    }

    @Test fun theSettersOwnChangeHasNoNotice() {
        val f = TracksForEveryone()
        f.sent("i1", TrackPart.Audio)
        val o = f.updated("i1", TrackPart.Audio, rule(t(eng)), audio, t(jpn), holder = true)!!
        assertEquals(t(eng), o.select)
        assertNull(o.notice)
        assertEquals("Asha chose the audio track for everyone: English · ENG · eac3 · 6 ch", f.updated("i1", TrackPart.Audio, rule(t(eng), rev = 9), audio, t(jpn), true)!!.notice)
    }

    @Test fun clearingFreesEveryoneAndKeepsTheirTrack() {
        val f = TracksForEveryone()
        f.loaded("i1", TrackPart.Audio, rule(t(eng)), audio, t(jpn), false)
        assertNull(f.updated("i1", TrackPart.Audio, null, audio, t(eng), false))
        assertNull(f.appliedRev("i1", TrackPart.Audio))
        // Set again later with a new rev: applied again.
        assertEquals(t(eng), f.updated("i1", TrackPart.Audio, rule(t(eng), rev = 12), audio, t(jpn), false)!!.select)
    }

    @Test fun whatTheSheetsSay() {
        val r = rule(t(eng), listOf(t(eng), t(com)), by = "Asha")
        val viewer = TracksForEveryone.view(TrackPart.Audio, r, audio, holder = false)
        assertEquals("For everyone: English · ENG · eac3 · 6 ch (chosen by Asha)", viewer.forEveryone)
        assertEquals("Viewers may choose: English · ENG · eac3 · 6 ch, Commentary · ENG · aac · 2 ch", viewer.mayChoose)
        assertEquals("Asha", viewer.lockedBy)
        assertFalse(viewer.allows(t(jpn)))
        assertTrue(viewer.allows(t(com)))
        assertFalse(viewer.allows(null)) // a file of their own
        val holder = TracksForEveryone.view(TrackPart.Audio, r, audio, holder = true)
        assertEquals(TracksForEveryone.LOCKED_FOR_VIEWERS, holder.note)
        assertTrue(holder.allows(t(jpn)))
    }

    @Test fun partsComeFromTheProtocol() {
        val p = TrackPolicy(
            default = TrackMatch.toJson(t(eng)),
            allowed = listOf(TrackMatch.toJson(t(eng)), JsonPrimitive("off")),
            rev = 3, by = "Asha",
        )
        assertEquals(TrackRule(t(eng), listOf(t(eng), TrackChoice.Off), 3, "Asha"), TrackRule.of(p))
    }

    @Test fun itemTracksIsSentWithItsNulls() {
        // A cleared part is an explicit null; a default without a lock leaves allowed out.
        val clear = ProtocolInfo.json.parseToJsonElement(
            ScreenConnection.encode("item.tracks", kotlinx.serialization.json.JsonObject(mapOf("id" to JsonPrimitive("i1"), "audio" to kotlinx.serialization.json.JsonNull)), keepNulls = true),
        ).jsonObject["data"]!!.jsonObject
        assertEquals(kotlinx.serialization.json.JsonNull, clear["audio"])
        val json = TrackMatch.toJson(t(TrackDesc(2, "jpn", null, "aac", 2))).jsonObject
        assertEquals(setOf("index", "lang", "codec", "channels"), json.keys)
        assertEquals("jpn", json["lang"]!!.jsonPrimitive.content)
    }

    @Test fun savingKeepsPermissionsThisKinoDoesntKnow() {
        assertEquals(listOf(Permissions.PLAYBACK_TOGGLE, Permissions.TRACKS_CONTROL, "future.thing"), People.ordered(listOf("future.thing", Permissions.TRACKS_CONTROL, Permissions.PLAYBACK_TOGGLE)))
        assertEquals(listOf("chat.send", "future.thing"), People.keepUnknown(listOf("chat.send"), listOf("future.thing", "chat.gif")))
        assertEquals("Choose tracks for everyone", Permissions.catalogue.single { it.key == "tracks.control" }.label)
        assertEquals(Permissions.SUBTITLES_SHARE, Permissions.catalogue[Permissions.catalogue.indexOfFirst { it.key == "tracks.control" } - 1].key)
    }
}
