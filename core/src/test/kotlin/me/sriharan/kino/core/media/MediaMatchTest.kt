package me.sriharan.kino.core.media

import me.sriharan.kino.core.protocol.Anchor
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.sync.SimHarness
import me.sriharan.kino.core.sync.SyncZone
import me.sriharan.kino.core.sync.assertInRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaMatchTest {
    private fun local(id: String, name: String, duration: Double?) = Item(id, "local", name, duration, null)
    private fun file(name: String, duration: Double?) = LocalFile("C:\\Videos\\$name", duration)

    @Test
    fun only_a_file_with_the_same_name_counts_as_already_on_the_playlist() {
        // Episode 1 is on the playlist, with no copy here; episode 2 is about as long.
        val items = listOf(local("i1", "Show S01E01.mkv", 1320.0))
        val ep1 = file("Show S01E01.mkv", 1321.0)
        val ep2 = file("Show S01E02.mkv", 1323.0)
        val byLength = MediaMatch.autoMap(items, listOf(ep2))
        assertEquals(ep2, byLength["i1"]) // as a copy, a length match is right (a renamed file)...
        assertTrue(MediaMatch.alreadyOnPlaylist(items, byLength).isEmpty()) // ...but adding it must not drop it
        val byName = MediaMatch.autoMap(items, listOf(ep1))
        assertTrue(ep1.path in MediaMatch.alreadyOnPlaylist(items, byName))
    }

    @Test
    fun tolerance_is_the_larger_of_2_s_and_half_a_percent() {
        assertTrue(MediaMatch.durationMatches(100.0, 101.9)) // short files: 2 s floor
        assertFalse(MediaMatch.durationMatches(100.0, 102.1))
        assertTrue(MediaMatch.durationMatches(1420.0, 1427.0)) // 24 min: 0.5% = 7.1 s
        assertFalse(MediaMatch.durationMatches(1420.0, 1428.0))
        assertTrue(MediaMatch.durationMatches(7200.0, 7235.0)) // 2 h: 0.5% = 36 s
        assertFalse(MediaMatch.durationMatches(7200.0, 7237.0))
        assertFalse(MediaMatch.durationMatches(null, 100.0))
    }

    @Test
    fun names_ignore_case_extension_and_separators() {
        for ((a, b, same) in listOf(
            Triple("EP 01.mkv", "ep_01.mp4", true),
            Triple("Movie.2019.1080p.mkv", "movie 2019 1080p.avi", true),
            Triple("A -- B.mkv", "a b.mkv", true),
            Triple("EP 01.mkv", "EP 02.mkv", false),
            Triple("Clip C", "clip_c", true),
        )) assertEquals("$a / $b", same, MediaMatch.nameMatches(a, b))
    }

    @Test
    fun compare_checks_duration_first_then_name() {
        val host = local("i1", "EP 01.mkv", 1420.5)
        assertEquals(MatchKind.MATCH, MediaMatch.compare(host, file("ep.01.mp4", 1420.0)))
        assertEquals(MatchKind.LIKELY_MATCH, MediaMatch.compare(host, file("random name.mkv", 1421.0)))
        assertEquals(MatchKind.MISMATCH, MediaMatch.compare(host, file("EP 01.mkv", 1300.0))) // same name, wrong cut
        assertEquals(MatchKind.MATCH, MediaMatch.compare(local("i2", "x.mkv", null), file("x.mp4", 50.0)))
    }

    @Test
    fun autoMap_prefers_duration_then_name_and_uses_each_file_once() {
        val items = listOf(
            local("i1", "EP 01.mkv", 1420.0), local("i2", "EP 02.mkv", 1380.0), local("i3", "EP 03.mkv", 1500.0),
            Item("i4", "url", "Clip", null, "https://x/c.mp4"),
        )
        val files = listOf(
            file("Show - 02.mkv", 1380.5), // duration match for i2, different name
            file("EP 01.mkv", 1420.2), // perfect for i1
            file("EP 03.mkv", 1200.0), // name only for i3 (wrong length) → still mapped, shown as mismatch
            file("EP 01 (copy).mkv", 1420.1),
        )
        val map = MediaMatch.autoMap(items, files)

        assertEquals("EP 01.mkv", map["i1"]!!.name)
        assertEquals("Show - 02.mkv", map["i2"]!!.name)
        assertEquals("EP 03.mkv", map["i3"]!!.name)
        assertFalse(map.containsKey("i4")) // external items aren't mapped
        assertEquals(MatchKind.MISMATCH, MediaMatch.compare(items[2], map["i3"]!!))
    }

    @Test
    fun autoMap_keeps_manual_mappings() {
        val items = listOf(local("i1", "EP 01.mkv", 1420.0))
        val manual = mapOf("i1" to file("my pick.mkv", 900.0))
        val map = MediaMatch.autoMap(items, listOf(file("EP 01.mkv", 1420.0)), manual)
        assertEquals("my pick.mkv", map["i1"]!!.name)
    }

    @Test
    fun natural_sort_orders_numbers_by_value() {
        val names = listOf("EP 10.mkv", "ep 2.mkv", "EP 1.mkv", "Extra.mkv", "EP 02b.mkv")
        val sorted = names.sortedWith(MediaMatch.naturalComparer)
        assertEquals(listOf("EP 1.mkv", "ep 2.mkv", "EP 02b.mkv", "EP 10.mkv", "Extra.mkv"), sorted)
    }
}

class PlaylistEngineTests {
    private fun playing(item: String, position: Double, atMs: Double, seq: Long) = Anchor(item, "playing", position, 1.0, atMs, seq)

    @Test
    fun holds_while_the_current_item_has_no_file_loaded() {
        val h = SimHarness()
        h.engine.requireLoadedItem = true
        h.engine.loadedItemId = "i1"
        h.player.pos = 50.0; h.player.paused = false

        h.engine.applyAnchor(playing("i2", 0.0, h.theatreMs, 1))
        h.run(1.0)
        assertEquals(SyncZone.NoFile, h.engine.status.zone)
        assertTrue(h.player.paused) // the previous file doesn't keep playing
        assertEquals(0, h.player.seeks) // and isn't dragged to the new item's timeline

        h.engine.loadedItemId = "i2" // new file is in
        h.player.pos = 0.0
        h.run(3.0)
        assertFalse(h.player.paused)
        assertInRange(h.trueDrift, -0.25, 0.25)
    }

    @Test
    fun a_shorter_copy_waits_at_its_end_without_seek_loops() {
        val h = SimHarness()
        h.player.length = 95.0 // host's file is longer
        h.player.pos = 90.0; h.player.paused = false
        h.engine.applyAnchor(playing("i1", 90.0, h.theatreMs, 1))

        h.run(15.0)

        assertEquals(SyncZone.Waiting, h.engine.status.zone)
        assertTrue(h.player.paused)
        assertEquals(0, h.player.seeks)
    }

    @Test
    fun a_shorter_copy_waits_at_its_end() {
        val h = SimHarness()
        h.player.length = 100.0
        h.player.pos = 98.0; h.player.paused = false
        h.engine.applyAnchor(playing("i1", 98.0, h.theatreMs, 1))

        h.run(6.0) // the theatre would advance at 100 s; until then this player just waits

        assertEquals(SyncZone.Waiting, h.engine.status.zone)
    }
}
