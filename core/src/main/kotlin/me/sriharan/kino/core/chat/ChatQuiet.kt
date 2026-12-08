package me.sriharan.kino.core.chat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Muting someone's chat pop-ups or hiding their chat, on this device only (wiki Reference-Chat-and-Notices §8; roadmap
 * C-18.9, C-18.10). Nothing is sent: the theatre and the person don't know. Per screen id, per viewer id: [ChatRules.MUTE]
 * (no pop-ups; messages stay in the chat) or [ChatRules.HIDE] (messages, GIFs and reactions not shown). As Windows'
 * `LocalPrefs`: at most [MAX_SCREENS] screens, the least recently changed go first.
 */
class ChatQuiet private constructor(
    private val quiet: MutableMap<String, MutableMap<String, String>>,
    private val used: MutableMap<String, Long>,
) {
    constructor() : this(LinkedHashMap(), HashMap())

    /** "mute", "hide" or null. */
    fun quietOf(screenId: String, viewerId: String?): String? = viewerId?.let { quiet[screenId]?.get(it) }

    /** No pop-ups from them (muted or hidden). */
    fun silenced(screenId: String, viewerId: String?): Boolean = quietOf(screenId, viewerId) != null

    fun hidden(screenId: String, viewerId: String?): Boolean = quietOf(screenId, viewerId) == ChatRules.HIDE

    /** Everyone with a choice in this screen (viewer id → "mute" or "hide"). */
    fun forScreen(screenId: String): Map<String, String> = quiet[screenId]?.toMap() ?: emptyMap()

    /** How many screens have a choice remembered. */
    val screenCount: Int get() = quiet.size

    /** Sets or (with null) clears someone's choice; choosing one replaces the other. */
    fun set(screenId: String, viewerId: String, value: String?, nowMs: Long = System.currentTimeMillis()) {
        require(value == null || value == ChatRules.MUTE || value == ChatRules.HIDE) { "quiet must be mute, hide or null" }
        val m = quiet[screenId] ?: run {
            if (value == null) return
            LinkedHashMap<String, String>().also { quiet[screenId] = it }
        }
        if (value == null) m.remove(viewerId) else m[viewerId] = value
        used[screenId] = nowMs
        if (m.isEmpty()) {
            quiet.remove(screenId)
            used.remove(screenId)
        }
        while (quiet.size > MAX_SCREENS) {
            val oldest = quiet.keys.minBy { used[it] ?: Long.MIN_VALUE }
            quiet.remove(oldest)
            used.remove(oldest)
        }
    }

    /** Shows everyone hidden in this screen again, including people who have left (§8.3, "Show them"). */
    fun showAllHidden(screenId: String, nowMs: Long = System.currentTimeMillis()) {
        val m = quiet[screenId] ?: return
        for (id in m.filterValues { it == ChatRules.HIDE }.keys.toList()) set(screenId, id, null, nowMs)
    }

    /** The stored form, as Windows' prefs.json: `{ chatQuiet: {screen: {viewer: q}}, chatQuietUsed: {screen: ms} }`. */
    fun toJson(): String = json.encodeToString(Stored.serializer(), Stored(quiet.mapValues { it.value.toMap() }, used.toMap()))

    @Serializable
    private data class Stored(
        val chatQuiet: Map<String, Map<String, String>?> = emptyMap(),
        val chatQuietUsed: Map<String, Long> = emptyMap(),
    )

    companion object {
        const val MAX_SCREENS = 200

        private val json = Json { ignoreUnknownKeys = true }

        /** Reads [toJson]'s form; anything unreadable (or a value other than mute or hide) is dropped. */
        fun fromJson(text: String?): ChatQuiet {
            val stored = text?.let { runCatching { json.decodeFromString(Stored.serializer(), it) }.getOrNull() } ?: return ChatQuiet()
            val quiet = LinkedHashMap<String, MutableMap<String, String>>()
            for ((screen, m) in stored.chatQuiet) {
                val kept = m.orEmpty().filterValues { it == ChatRules.MUTE || it == ChatRules.HIDE }
                if (kept.isNotEmpty()) quiet[screen] = LinkedHashMap(kept)
            }
            return ChatQuiet(quiet, HashMap(stored.chatQuietUsed.filterKeys { it in quiet }))
        }
    }
}
