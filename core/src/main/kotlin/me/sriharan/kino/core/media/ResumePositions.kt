package me.sriharan.kino.core.media

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong

/**
 * Where each file or link was left, on this device only (wiki Reference-Playlist-and-Media §11), as the web's
 * `resume.ts`: the same key as the per-file picture settings ([PlayerPrefs.mediaKey]: "{name}|{rounded length}" for a
 * file, the address for a link or YouTube video), so a file left in a screen resumes alone and the other way round.
 * Immutable; the app saves every change.
 */
@Serializable
data class ResumePositions(val entries: Map<String, Entry> = emptyMap()) {
    /** [pos] in seconds (0.1 s), [at] the wall-clock time it was saved (ms), for trimming. */
    @Serializable
    data class Entry(val pos: Double, val at: Long)

    /**
     * The web's `savePosition`: a position that isn't finite is ignored; within [END_MARGIN_S] of a known end the entry
     * goes (finished); under [MIN_S] whatever was saved before stays; otherwise it is stored and the oldest beyond
     * [MAX_ENTRIES] go.
     */
    fun save(key: String, position: Double, length: Double?, nowMs: Long): ResumePositions {
        if (!position.isFinite()) return this
        if (length != null && length.isFinite() && length > 0 && position >= length - END_MARGIN_S) {
            return if (key in entries) copy(entries = entries - key) else this
        }
        if (position < MIN_S) return this
        val m = LinkedHashMap(entries)
        m.remove(key)
        m[key] = Entry((position * 10).roundToLong() / 10.0, nowMs)
        while (m.size > MAX_ENTRIES) {
            val oldest = m.entries.minByOrNull { it.value.at }!!.key
            m.remove(oldest)
        }
        return copy(entries = m)
    }

    /** The stored position if it is at least [MIN_S] (`resumePosition`). */
    fun positionFor(key: String?): Double? = key?.let { entries[it] }?.pos?.takeIf { it.isFinite() && it >= MIN_S }

    /** Alone, a stored position applies unless it is within [END_MARGIN_S] of the end (`soloResume`). */
    fun soloResume(key: String?, length: Double?): Double? {
        val p = positionFor(key) ?: return null
        return if (length != null && length.isFinite() && p >= length - END_MARGIN_S) null else p
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val SAVE_EVERY_MS = 5000L
        const val MIN_S = 10.0
        const val END_MARGIN_S = 15.0
        const val MAX_ENTRIES = 500

        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String?): ResumePositions =
            text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: ResumePositions()

        /** The key alone: a file by its name and length (known once it is loaded), a link by its address. */
        fun keyForFile(name: String, length: Double?): String =
            "$name|${length?.takeIf { it.isFinite() }?.roundToLong() ?: ""}"

        /** m:ss, or h:mm:ss from an hour (the web's resume texts). */
        fun short(seconds: Double): String {
            val t = seconds.toLong().coerceAtLeast(0)
            val h = t / 3600
            val m = t / 60 % 60
            val s = t % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }

        /** In a screen (§11): the offer banner's texts. */
        fun offerText(pos: Double) = "You were at ${short(pos)} last time."
        fun offerButton(pos: Double) = "Resume from ${short(pos)}"
    }
}
