package me.sriharan.kino.core.media

import me.sriharan.kino.core.ReleaseDefaults
import me.sriharan.kino.core.protocol.Item
import me.sriharan.kino.core.sync.SyncReadout
import me.sriharan.kino.core.sync.SyncZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Windows' ViewMathTests and LocalPrefsTests (the picture and sound parts), plus Android's rules. */
class ViewMathTests {
    @Test
    fun zoom_is_log2_scaled_and_clamped() {
        for ((zoom, mpv) in listOf(1.0 to 0.0, 2.0 to 1.0, 0.5 to -1.0, 4.0 to 2.0, 9.0 to 2.0)) {
            assertEquals("$zoom", mpv, ViewMath.mpvZoom(zoom), 1e-6)
        }
    }

    @Test
    fun fit_width_and_height_become_letterbox_or_crop() {
        val wide = 2.39
        val tv = 16.0 / 9
        val square = 1.0
        assertEquals(true to 0.0, ViewMath.fitProperties(FitMode.FitWidth, wide, tv)) // already as wide: letterbox
        assertEquals(true to 1.0, ViewMath.fitProperties(FitMode.FitWidth, square, tv)) // narrower: crop top/bottom
        assertEquals(true to 1.0, ViewMath.fitProperties(FitMode.FitHeight, wide, tv)) // wider: crop the sides
        assertEquals(true to 0.0, ViewMath.fitProperties(FitMode.FitHeight, square, tv))
        assertEquals(false to 0.0, ViewMath.fitProperties(FitMode.Stretch, wide, tv))
        assertEquals(true to 1.0, ViewMath.fitProperties(FitMode.Fill, wide, tv))
        assertEquals(true to 0.0, ViewMath.fitProperties(FitMode.Fit, wide, tv))
    }

    @Test
    fun settings_are_clamped() {
        val v = ViewSettings(zoom = 10.0, panX = 3.0, aspect = "7:5").clamped()
        assertEquals(4.0, v.zoom, 0.0)
        assertEquals(1.0, v.panX, 0.0)
        assertEquals("original", v.aspect)
        assertEquals("-1", ViewMath.mpvAspect("original"))
        assertEquals("2.35:1", ViewMath.mpvAspect("2.35:1"))
        assertEquals(1.25, ViewSettings(zoom = 1.26).clamped().zoom, 1e-9) // 5% steps
        assertEquals(0.0, ViewSettings(zoom = 1.0, panX = 0.5, panY = -0.5).clamped().panX, 0.0) // no pan at 100%
        assertTrue(ViewSettings(panX = 0.7).isDefault)
        assertFalse(ViewSettings(fit = FitMode.Fill).isDefault)
        assertEquals(16.0 / 9, ViewMath.aspectOf("16:9")!!, 1e-9)
        assertNull(ViewMath.aspectOf("original"))
    }

    @Test
    fun pan_moves_the_picture_by_at_most_its_overhang() {
        // A 16:9 picture in a 1600 × 900 area at 200%: 3200 wide, 800 px over each side.
        val v = ViewSettings(zoom = 2.0, panX = 1.0, panY = -0.5)
        val (x, y) = ViewMath.mpvPan(v, 16.0 / 9, 1600.0, 900.0)
        assertEquals(-800.0 / 3200, x, 1e-9) // all the way: the right edge meets the area's (picture moves left)
        assertEquals(0.5 * 450 / 1800, y, 1e-9) // half way up the overhang: the picture moves down
        assertEquals(0.0 to 0.0, ViewMath.mpvPan(ViewSettings(panX = 1.0), 16.0 / 9, 1600.0, 900.0)) // 100%: none
        // Fill crops a 4:3 area: the 16:9 picture already overhangs at 100%, but pan needs a zoom (as Windows).
        assertEquals(0.0 to 0.0, ViewMath.mpvPan(ViewSettings(fit = FitMode.Fill, panX = 1.0), 16.0 / 9, 1200.0, 900.0))
        val (fx, _) = ViewMath.mpvPan(ViewSettings(zoom = 1.5, fit = FitMode.Fill, panX = 1.0), 16.0 / 9, 1200.0, 900.0)
        assertEquals(-((1600.0 * 1.5 - 1200) / 2) / (1600.0 * 1.5), fx, 1e-9)
    }

    @Test
    fun the_picture_box_follows_the_web() {
        assertEquals(1600.0 to 900.0, ViewMath.pictureBox(FitMode.Fit, 16.0 / 9, 1600.0, 1200.0).let { it.first to it.second })
        assertEquals(1200.0 to 900.0, ViewMath.pictureBox(FitMode.Stretch, 16.0 / 9, 1200.0, 900.0))
        assertEquals(1600.0, ViewMath.pictureBox(FitMode.FitHeight, 16.0 / 9, 1200.0, 900.0).first, 1e-9)
        assertEquals(675.0, ViewMath.pictureBox(FitMode.FitWidth, 16.0 / 9, 1200.0, 900.0).second, 1e-9)
    }
}

class PlayerPrefsTests {
    private val key = "Film.mkv|7200"

    @Test
    fun per_file_overrides_win_over_defaults_and_round_trip() {
        var p = PlayerPrefs(defaults = ViewSettings(zoom = 1.5))
        p = p.copy(perFile = mapOf("x" to ViewSettings(fit = FitMode.Fill)))
        assertEquals(1.5, p.viewFor("y").zoom, 0.0)
        assertEquals(FitMode.Fill, p.viewFor("x").fit)
        assertTrue(p.hasOverride("x"))
        p = p.withVolume(60.0).withSyncOffset(180.4).copy(showSyncDetails = true).withSubtitleOffset("file:a.srt", -1500.0)
        val back = PlayerPrefs.fromJson(p.toJson())
        assertEquals(p, back)
        assertEquals(FitMode.Fill, back.viewFor("x").fit)
        assertEquals(180.0, back.syncOffsetMs, 0.0)
        assertEquals(PlayerPrefs(), PlayerPrefs.fromJson("{not json"))
        assertEquals(PlayerPrefs(), PlayerPrefs.fromJson(null))
    }

    @Test
    fun a_change_goes_to_the_override_when_there_is_one_else_the_defaults() {
        var p = PlayerPrefs().withView(key, ViewSettings(zoom = 2.0))
        assertEquals(2.0, p.defaults.zoom, 0.0)
        assertFalse(p.hasOverride(key))
        p = p.rememberForFile(key, true).withView(key, ViewSettings(zoom = 3.0))
        assertEquals(3.0, p.viewFor(key).zoom, 0.0)
        assertEquals(2.0, p.defaults.zoom, 0.0) // the defaults stay
        assertEquals(2.0, p.viewFor("other").zoom, 0.0)
    }

    @Test
    fun unticking_drops_the_override_and_the_defaults_show_again() {
        val p = PlayerPrefs(defaults = ViewSettings(aspect = "4:3")).rememberForFile(key, true).withView(key, ViewSettings(zoom = 3.0))
        val off = p.rememberForFile(key, false)
        assertFalse(off.hasOverride(key))
        assertEquals("4:3", off.viewFor(key).aspect)
        assertEquals(1.0, off.viewFor(key).zoom, 0.0) // the file's settings did not become the defaults (§11 #4)
    }

    @Test
    fun reset_drops_the_override_or_else_resets_the_defaults() {
        val defaults = ViewSettings(zoom = 2.0)
        val withOverride = PlayerPrefs(defaults = defaults).rememberForFile(key, true)
        val a = withOverride.resetView(key)
        assertFalse(a.hasOverride(key))
        assertEquals(defaults, a.defaults) // the defaults stay (not Windows' §11 #5)
        val b = PlayerPrefs(defaults = defaults).resetView(key)
        assertEquals(ViewSettings(), b.defaults)
        assertFalse(b.canResetView(key)) // Kino's own view, no override
        assertTrue(withOverride.canResetView(key))
        assertTrue(PlayerPrefs(defaults = defaults).canResetView(null))
    }

    @Test
    fun the_sync_offset_and_volume_are_clamped() {
        assertEquals(-2000.0, PlayerPrefs().withSyncOffset(-5000.0).syncOffsetMs, 0.0)
        assertEquals(2000.0, PlayerPrefs().withSyncOffset(2600.0).syncOffsetMs, 0.0)
        assertEquals(100.0, PlayerPrefs().withVolume(150.0).volume, 0.0) // no boost yet
        assertEquals(150.0, PlayerPrefs(boostAccepted = true).withVolume(150.0).volume, 0.0)
        assertEquals(200.0, PlayerPrefs(boostAccepted = true).withVolume(500.0).volume, 0.0)
        assertEquals(0.0, PlayerPrefs().withVolume(-3.0).volume, 0.0)
        assertEquals(100.0, PlayerPrefs(volume = 180.0).effectiveVolume, 0.0) // boost not accepted
    }

    @Test
    fun subtitle_offsets_are_whole_ms_within_ten_seconds_and_zero_is_removed() {
        var p = PlayerPrefs().withSubtitleOffset("file:a.srt", 250.4).withSubtitleOffset("file:b.srt", 99_000.0)
        assertEquals(250.0, p.subtitleOffset("file:a.srt"), 0.0)
        assertEquals(10_000.0, p.subtitleOffset("file:b.srt"), 0.0)
        assertEquals(0.0, p.subtitleOffset(null), 0.0)
        p = p.withSubtitleOffset("file:a.srt", 0.0)
        assertFalse("file:a.srt" in p.subtitleOffsets)
        assertEquals(p, p.withSubtitleOffset(null, 300.0))
    }

    @Test
    fun per_file_entries_keep_the_most_recent() {
        var p = PlayerPrefs()
        for (i in 0 until PlayerPrefs.MAX_ENTRIES + 5) p = p.rememberForFile("f$i", true)
        p = p.rememberForFile("f2", true) // changed again: now the newest
        assertEquals(PlayerPrefs.MAX_ENTRIES, p.perFile.size)
        assertTrue(p.hasOverride("f2"))
        assertFalse(p.hasOverride("f0"))
        assertFalse(p.hasOverride("f5")) // f0, f1 and f3..f5 went
        assertTrue(p.hasOverride("f6"))
    }

    @Test
    fun sync_details_follow_the_release_until_chosen_then_stay_chosen() {
        val p = PlayerPrefs()
        assertEquals(ReleaseDefaults.SHOW_SYNC_DETAILS, p.syncDetailsShown) // C-20.8
        assertEquals(!ReleaseDefaults.PRODUCTION, ReleaseDefaults.SHOW_SYNC_DETAILS)
        val chosen = p.copy(showSyncDetails = !ReleaseDefaults.SHOW_SYNC_DETAILS)
        assertEquals(!ReleaseDefaults.SHOW_SYNC_DETAILS, PlayerPrefs.fromJson(chosen.toJson()).syncDetailsShown)
    }

    @Test
    fun media_keys_are_as_the_web() {
        assertEquals("Film.mkv|7200", PlayerPrefs.mediaKey(Item("i1", "local", "Film.mkv", 7199.6)))
        assertEquals("Film.mkv|", PlayerPrefs.mediaKey(Item("i1", "local", "Film.mkv", null)))
        assertEquals("https://x.example/a.mp4", PlayerPrefs.mediaKey(Item("i2", "url", "a", 10.0, "https://x.example/a.mp4")))
        assertEquals("i3", PlayerPrefs.mediaKey(Item("i3", "url", "a")))
    }
}

class SyncReadoutTests {
    @Test
    fun the_zone_reads_in_words() {
        assertEquals("Viewer · In sync", SyncReadout.title(false, SyncZone.InSync, 0.01))
        assertEquals("Host · In sync", SyncReadout.title(true, SyncZone.Correcting, 0.2)) // eased back quietly
        assertEquals("Viewer · Catching up", SyncReadout.title(false, SyncZone.Correcting, -0.7))
        assertEquals("Jumping", SyncReadout.zoneText(SyncZone.Seeking, 4.0))
        assertEquals("Waiting for others", SyncReadout.zoneText(SyncZone.Waiting, 0.0))
        assertEquals("No file", SyncReadout.zoneText(SyncZone.NoFile, 0.0))
    }

    @Test
    fun the_line_has_drift_speed_and_ping() {
        assertEquals("drift +0.012 s · 1.0040× · rtt 42 ms", SyncReadout.line(0.0121, 1.004, 41.6))
        assertEquals("drift -0.250 s · 0.9500× · rtt –", SyncReadout.line(-0.25, 0.95, null))
        assertEquals("drift +0.000 s · 1.0000× · rtt –", SyncReadout.line(-0.0001, 1.0, Double.NaN))
    }
}
