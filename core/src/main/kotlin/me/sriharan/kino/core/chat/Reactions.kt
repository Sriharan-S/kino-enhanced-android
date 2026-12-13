package me.sriharan.kino.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** How often and when (Unix ms) this profile last reacted with one emoji; kept on the device only. */
data class ReactionUse(val count: Int, val last: Long)

/**
 * Reactions (wiki Reference-Chat-and-Notices §6, feature `react.emoji` since 2026-12-12), the same rules as the web's
 * `core/reactions.ts` and Windows' `Reactions`: the quick bar is the 8 emoji this profile sent most (most used first,
 * then the most recent, then the emoji string), filled up with the legacy 8; at most 64 are remembered. Against a
 * theatre without `react.emoji` only the legacy 8 can be sent, so only they count for the bar.
 */
object Reactions {
    /** The eight every theatre accepts, also before `react.emoji`, in their order. */
    val LEGACY: List<String> = listOf("👍", "❤️", "😂", "😮", "😢", "🔥", "👏", "🎉")

    const val QUICK_SLOTS = 8
    const val MAX_REMEMBERED = 64

    /** The theatre's feature that lets any single emoji be a reaction. */
    const val FEATURE = "react.emoji"

    fun isLegacy(emoji: String): Boolean = emoji in LEGACY

    /** Most used first; equal counts: the most recent first; then the emoji itself, so the order is always the same. */
    private fun rank(uses: Map<String, ReactionUse>): List<String> =
        uses.entries.sortedWith(
            compareByDescending<Map.Entry<String, ReactionUse>> { it.value.count }
                .thenByDescending { it.value.last }
                .thenBy { it.key },
        ).map { it.key }

    /** The quick bar: up to 8 frequently used reactions, the rest filled from the legacy eight in their order. */
    fun quickBar(uses: Map<String, ReactionUse>, anyEmoji: Boolean): List<String> {
        val bar = rank(uses).filter { anyEmoji || isLegacy(it) }.take(QUICK_SLOTS).toMutableList()
        for (e in LEGACY) if (bar.size < QUICK_SLOTS && e !in bar) bar += e
        return bar
    }

    /** Counts one more use of [emoji] at [now], then keeps the 64 best ranked. */
    fun record(uses: Map<String, ReactionUse>, emoji: String, now: Long): Map<String, ReactionUse> {
        if (emoji.isEmpty()) return uses
        val next = uses + (emoji to ReactionUse((uses[emoji]?.count ?: 0) + 1, now))
        if (next.size <= MAX_REMEMBERED) return next
        val keep = rank(next).take(MAX_REMEMBERED).toSet()
        return next.filterKeys { it in keep }
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** The stored counts (`{ "<emoji>": { "count": n, "last": ms } }`, as the web), dropping anything malformed. */
    fun parseUses(text: String?): Map<String, ReactionUse> {
        val obj = runCatching { json.parseToJsonElement(text ?: "{}").jsonObject }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, ReactionUse>()
        for ((e, v) in obj) {
            val o = v as? JsonObject ?: continue
            val count = o["count"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue
            val last = o["last"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue
            if (e.isEmpty() || e.length > 32 || !count.isFinite() || !last.isFinite()) continue
            out[e] = ReactionUse(maxOf(1, count.toInt()), last.toLong())
        }
        return out
    }

    fun usesToJson(uses: Map<String, ReactionUse>): String = buildJsonObject {
        for ((e, u) in uses) putJsonObject(e) {
            put("count", u.count)
            put("last", u.last)
        }
    }.toString()

    // ---- Skin tones ----------------------------------------------------------------------------------

    /** None, then U+1F3FB (light) to U+1F3FF (dark). */
    val TONES: List<String> = listOf("", "🏻", "🏼", "🏽", "🏾", "🏿")

    /** The skin-tone buttons' names, in [TONES]' order. */
    val TONE_NAMES: List<String> = listOf(
        "Default skin tone", "Light skin tone", "Medium-light skin tone", "Medium skin tone", "Medium-dark skin tone", "Dark skin tone",
    )

    /** The emoji with a skin tone after its first code point (a U+FE0F right there goes): 👍 → 👍🏽, 🕵️ → 🕵🏽. */
    fun withTone(e: EmojiEntry, tone: Int): String {
        val t = TONES.getOrNull(tone).orEmpty()
        if (!e.toned || t.isEmpty()) return e.emoji
        val firstLen = Character.charCount(e.emoji.codePointAt(0))
        val rest = e.emoji.substring(firstLen).removePrefix("️")
        return e.emoji.substring(0, firstLen) + t + rest
    }

    // ---- One emoji (the theatre's rule, §6.1) ---------------------------------------------------------

    /**
     * The theatre's `isReaction` (`kino/theatre/src/chat.ts`): 1–32 UTF-16 code units that are one of the legacy 8, or
     * exactly one of: ZWJ-joined pieces (an Extended_Pictographic code point, then at most one of U+FE0F, a skin tone,
     * or a tag sequence ending in U+E007F); a flag (two regional indicators); a keycap (`#`, `*` or 0–9, optional
     * U+FE0F, U+20E3).
     */
    fun isOneEmoji(text: String?): Boolean {
        val t = text ?: return false
        if (t.isEmpty() || t.length > 32) return false
        if (isLegacy(t)) return true
        val cps = t.codePoints().toArray()
        return isKeycap(cps) || isFlag(cps) || isZwjSequence(cps)
    }

    private fun isKeycap(c: IntArray): Boolean {
        if (c.isEmpty() || !(c[0] == '#'.code || c[0] == '*'.code || c[0] in '0'.code..'9'.code)) return false
        return (c.size == 2 && c[1] == 0x20E3) || (c.size == 3 && c[1] == 0xFE0F && c[2] == 0x20E3)
    }

    private fun isFlag(c: IntArray) = c.size == 2 && c.all { it in 0x1F1E6..0x1F1FF }

    private fun isZwjSequence(c: IntArray): Boolean {
        var i = 0
        while (true) {
            if (i >= c.size || !isExtendedPictographic(c[i])) return false
            i++
            if (i < c.size) {
                when {
                    c[i] == 0xFE0F || c[i] in 0x1F3FB..0x1F3FF -> i++
                    c[i] in 0xE0020..0xE007E -> {
                        while (i < c.size && c[i] in 0xE0020..0xE007E) i++
                        if (i >= c.size || c[i] != 0xE007F) return false
                        i++
                    }
                }
            }
            if (i == c.size) return true
            if (c[i] != 0x200D) return false
            i++
        }
    }

    /** Unicode's Extended_Pictographic property (emoji-data.txt), as ranges. */
    fun isExtendedPictographic(cp: Int): Boolean {
        var lo = 0
        var hi = PICTOGRAPHIC.size / 2 - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            when {
                cp < PICTOGRAPHIC[2 * mid] -> hi = mid - 1
                cp > PICTOGRAPHIC[2 * mid + 1] -> lo = mid + 1
                else -> return true
            }
        }
        return false
    }

    private val PICTOGRAPHIC = intArrayOf(
        0x00A9, 0x00A9, 0x00AE, 0x00AE, 0x203C, 0x203C, 0x2049, 0x2049, 0x2122, 0x2122, 0x2139, 0x2139,
        0x2194, 0x2199, 0x21A9, 0x21AA, 0x231A, 0x231B, 0x2328, 0x2328, 0x2388, 0x2388, 0x23CF, 0x23CF,
        0x23E9, 0x23F3, 0x23F8, 0x23FA, 0x24C2, 0x24C2, 0x25AA, 0x25AB, 0x25B6, 0x25B6, 0x25C0, 0x25C0,
        0x25FB, 0x25FE, 0x2600, 0x2605, 0x2607, 0x2612, 0x2614, 0x2685, 0x2690, 0x2705, 0x2708, 0x2712,
        0x2714, 0x2714, 0x2716, 0x2716, 0x271D, 0x271D, 0x2721, 0x2721, 0x2728, 0x2728, 0x2733, 0x2734,
        0x2744, 0x2744, 0x2747, 0x2747, 0x274C, 0x274C, 0x274E, 0x274E, 0x2753, 0x2755, 0x2757, 0x2757,
        0x2763, 0x2767, 0x2795, 0x2797, 0x27A1, 0x27A1, 0x27B0, 0x27B0, 0x27BF, 0x27BF, 0x2934, 0x2935,
        0x2B05, 0x2B07, 0x2B1B, 0x2B1C, 0x2B50, 0x2B50, 0x2B55, 0x2B55, 0x3030, 0x3030, 0x303D, 0x303D,
        0x3297, 0x3297, 0x3299, 0x3299, 0x1F000, 0x1F0FF, 0x1F10D, 0x1F10F, 0x1F12F, 0x1F12F, 0x1F16C, 0x1F171,
        0x1F17E, 0x1F17F, 0x1F18E, 0x1F18E, 0x1F191, 0x1F19A, 0x1F1AD, 0x1F1E5, 0x1F201, 0x1F20F, 0x1F21A, 0x1F21A,
        0x1F22F, 0x1F22F, 0x1F232, 0x1F23A, 0x1F23C, 0x1F23F, 0x1F249, 0x1F3FA, 0x1F400, 0x1F53D, 0x1F546, 0x1F64F,
        0x1F680, 0x1F6FF, 0x1F774, 0x1F77F, 0x1F7D5, 0x1F7FF, 0x1F80C, 0x1F80F, 0x1F848, 0x1F84F, 0x1F85A, 0x1F85F,
        0x1F888, 0x1F88F, 0x1F8AE, 0x1F8FF, 0x1F90C, 0x1F93A, 0x1F93C, 0x1F945, 0x1F947, 0x1FAFF, 0x1FC00, 0x1FFFD,
    )
}

/** One emoji in the picker: the emoji, its CLDR name, and whether a skin tone applies ([Reactions.withTone]). */
data class EmojiEntry(val emoji: String, val name: String, val toned: Boolean = false)

/** One of Unicode's groups ("Smileys & Emotion" …) and its emoji, in CLDR order. */
data class EmojiGroup(val name: String, val emoji: List<EmojiEntry>)

/**
 * The picker's list (core resource `emoji.txt`, made by `tools/make-emoji.mjs` from the web client's list, Unicode
 * emoji-test.txt 16.0): the 1,849 fully-qualified emoji up to Emoji 14.0, in CLDR order, no skin-tone variants. Read
 * once, off the main thread ([builtIn] does the reading; call it from a background dispatcher).
 */
class EmojiCatalog(val groups: List<EmojiGroup>) {
    val all: List<EmojiEntry> = groups.flatMap { it.emoji }

    /**
     * Every word of [query] starts a word of the name ("thumb up" finds "thumbs up", "flag ind" finds "flag: India"),
     * or the query is the emoji itself; in the list's order. Empty for an empty query.
     */
    fun search(query: String): List<EmojiEntry> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val want = words(q)
        return all.filter { e ->
            if (e.emoji == q) return@filter true
            if (want.isEmpty()) return@filter false
            val have = words(e.name)
            want.all { w -> have.any { it.startsWith(w) } }
        }
    }

    companion object {
        private val SPLIT = Regex("[^\\p{L}\\p{N}]+")

        /** Words of a name or query: lower case, split on anything but letters and digits ("o’clock" → "o", "clock"). */
        fun words(s: String): List<String> = s.lowercase().split(SPLIT).filter { it.isNotEmpty() }

        /** "## group" lines start a group; other lines are "emoji\tname", with "\t~" when a tone applies; "#" lines are comments. */
        fun parse(text: String): EmojiCatalog {
            val groups = mutableListOf<EmojiGroup>()
            var name: String? = null
            var list = mutableListOf<EmojiEntry>()
            fun flush() {
                name?.let { if (list.isNotEmpty()) groups += EmojiGroup(it, list) }
            }
            for (raw in text.lineSequence()) {
                val line = raw.trimEnd('\r')
                if (line.isEmpty()) continue
                if (line.startsWith("## ")) {
                    flush()
                    name = line.substring(3)
                    list = mutableListOf()
                    continue
                }
                if (line.startsWith("# ")) continue
                val parts = line.split('\t')
                if (parts.size < 2 || parts[0].isEmpty()) continue
                list += EmojiEntry(parts[0], parts[1], parts.getOrNull(2) == "~")
            }
            flush()
            return EmojiCatalog(groups)
        }

        @Volatile private var loaded: EmojiCatalog? = null

        /** The list built into Kino; the first call reads it (do that off the main thread). */
        val builtIn: EmojiCatalog
            get() = loaded ?: synchronized(this) {
                loaded ?: parse(
                    EmojiCatalog::class.java.getResourceAsStream("emoji.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: error("The emoji list is missing from Kino's core."),
                ).also { loaded = it }
            }
    }
}
