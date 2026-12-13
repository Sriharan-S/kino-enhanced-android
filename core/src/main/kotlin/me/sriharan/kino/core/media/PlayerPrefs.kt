package me.sriharan.kino.core.media

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.sriharan.kino.core.ReleaseDefaults
import me.sriharan.kino.core.protocol.Item
import kotlin.math.roundToLong

/**
 * Picture, sound and subtitle preferences, kept only on this device and never sent (wiki
 * Reference-Subtitles-View-and-Storage §7.3). Immutable: every change returns a new value, which the app saves.
 *
 * Where Windows and the web differ, this follows the spec's rule or the one that isn't listed as a bug (§10, §11):
 * - the personal sync offset is one global value (as the web: it belongs to the output device, not to a file);
 * - "Reset to defaults" drops the file's override, or without one resets the defaults (the spec and the web);
 * - unticking "Remember for this file only" drops the override and the defaults show again (Windows; the web's
 *   overwriting of the defaults is §11 #4);
 * - the subtitle timing offset is kept per subtitle file (the roadmap's C-17.10, as the web);
 * - per-file entries are capped at [MAX_ENTRIES], the oldest change going first (§11 #12).
 */
@Serializable
data class PlayerPrefs(
    val defaults: ViewSettings = ViewSettings(),
    /** Media key ([mediaKey]) → that file's override. Oldest change first. */
    val perFile: Map<String, ViewSettings> = emptyMap(),
    /** ±2000 ms, whole ms; positive keeps this device ahead on the timeline (for a Bluetooth delay). */
    val syncOffsetMs: Double = 0.0,
    /** 0–100, or 0–200 once the boost is accepted. */
    val volume: Double = 100.0,
    val boostAccepted: Boolean = false,
    /** The viewer's choice; null until chosen, then [ReleaseDefaults.SHOW_SYNC_DETAILS] applies. */
    val showSyncDetails: Boolean? = null,
    val subtitles: SubtitleStyle = SubtitleStyle(),
    /** Subtitle key ([SubtitleChoices.offsetKey]) → ms, ±10000; 0 is removed. */
    val subtitleOffsets: Map<String, Double> = emptyMap(),
    /** The seek row's left time shows the time remaining instead of the time elapsed (C-12.15). */
    val showRemaining: Boolean = false,
    /** The viewer's own YouTube quality (docs §15.6): `screen`, `auto` or a height; every screen and video. */
    val youtubeQuality: String = YouTubeQuality.PREF_SCREEN,
) {
    /** The override if there is one, else the defaults; clamped. */
    fun viewFor(key: String?): ViewSettings = ((key?.let { perFile[it] }) ?: defaults).clamped()

    fun hasOverride(key: String?): Boolean = key != null && key in perFile

    /** A change goes to the file's override when there is one, else to the defaults. */
    fun withView(key: String?, view: ViewSettings): PlayerPrefs {
        val v = view.clamped()
        return if (key != null && hasOverride(key)) copy(perFile = perFile.putNewest(key, v)) else copy(defaults = v)
    }

    /** Ticked: the current settings become this file's override. Unticked: the override goes; the defaults show. */
    fun rememberForFile(key: String?, on: Boolean): PlayerPrefs = when {
        key == null -> this
        on -> copy(perFile = perFile.putNewest(key, viewFor(key)))
        else -> copy(perFile = perFile - key)
    }

    /** With an override: it goes and the defaults show. Without one: the defaults become Kino's. */
    fun resetView(key: String?): PlayerPrefs =
        if (hasOverride(key)) copy(perFile = perFile - key!!) else copy(defaults = ViewSettings())

    /** "Reset to defaults" is off while the view is Kino's own and there is no override (as the web). */
    fun canResetView(key: String?): Boolean = hasOverride(key) || !viewFor(key).isDefault

    fun withSyncOffset(ms: Double): PlayerPrefs = copy(syncOffsetMs = clampOffset(ms))

    val syncDetailsShown: Boolean get() = showSyncDetails ?: ReleaseDefaults.SHOW_SYNC_DETAILS

    val maxVolume: Double get() = if (boostAccepted) MAX_BOOSTED_VOLUME else MAX_VOLUME

    fun withVolume(percent: Double): PlayerPrefs = copy(volume = percent.finiteOr(MAX_VOLUME).coerceIn(0.0, maxVolume).roundToLong().toDouble())

    /** The volume as it applies (a stored value over the limit, or not finite, is brought back in range). */
    val effectiveVolume: Double get() = volume.finiteOr(MAX_VOLUME).coerceIn(0.0, maxVolume)

    fun subtitleOffset(key: String?): Double = key?.let { subtitleOffsets[it] }?.finiteOr(0.0)?.coerceIn(-MAX_SUB_OFFSET_MS, MAX_SUB_OFFSET_MS) ?: 0.0

    fun withSubtitleOffset(key: String?, ms: Double): PlayerPrefs {
        if (key == null) return this
        val v = ms.finiteOr(0.0).coerceIn(-MAX_SUB_OFFSET_MS, MAX_SUB_OFFSET_MS).roundToLong().toDouble()
        return copy(subtitleOffsets = if (v == 0.0) subtitleOffsets - key else subtitleOffsets.putNewest(key, v))
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val MAX_OFFSET_MS = 2000.0
        const val MAX_SUB_OFFSET_MS = 10_000.0
        const val MAX_VOLUME = 100.0
        const val MAX_BOOSTED_VOLUME = 200.0

        /** The volume "Allow up to 200%" sets (as Windows). */
        const val BOOST_START = 120.0

        /** Per-file view overrides and subtitle offsets kept, each (as the resume list's 500). */
        const val MAX_ENTRIES = 500

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }

        /** A stored value; anything unreadable gives the defaults (as Windows' prefs.json). */
        fun fromJson(text: String?): PlayerPrefs =
            text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: PlayerPrefs()

        fun clampOffset(ms: Double): Double = ms.finiteOr(0.0).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS).roundToLong().toDouble()

        /**
         * The file key for picture settings and embedded-track subtitle offsets, as the web's `mediaKey`: a local item
         * is "{name}|{rounded length}" (nothing after the bar when unknown), anything else its address or id.
         */
        fun mediaKey(item: Item): String =
            if (item.isLocal) "${item.name}|${item.duration?.takeIf { it.isFinite() }?.roundToLong() ?: ""}" else item.url ?: item.id

        private fun <V> Map<String, V>.putNewest(key: String, value: V): Map<String, V> {
            val m = LinkedHashMap(this)
            m.remove(key)
            m[key] = value
            while (m.size > MAX_ENTRIES) m.remove(m.keys.first())
            return m
        }
    }
}
