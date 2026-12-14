package me.sriharan.kino.core.media

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A link this viewer plays instead of a link item's shared one: where, its name, and when it was set. */
@Serializable
data class OwnLink(val url: String, val name: String, val at: Long)

/**
 * "Your own link" for link items (Windows 0.6.0, C-14.13; wiki Reference-Playlist-and-Media §4.4): another link this
 * viewer plays for a link item (a mirror, their own copy) while everyone stays on the same item, in step. Kept on the
 * device per profile, per screen id and item id: at most [MAX_PER_SCREEN] per screen and [MAX_SCREENS] screens, the least
 * recently changed going first; removed with the item. Nothing is sent. Immutable: changes return a new value.
 */
@Serializable
data class OwnLinks(val screens: Map<String, Map<String, OwnLink>> = emptyMap()) {
    fun get(screenId: String, itemId: String): OwnLink? = screens[screenId]?.get(itemId)

    fun forScreen(screenId: String): Map<String, OwnLink> = screens[screenId] ?: emptyMap()

    fun set(screenId: String, itemId: String, link: OwnLink): OwnLinks {
        val items = LinkedHashMap(forScreen(screenId)).apply { remove(itemId); put(itemId, link) }
        while (items.size > MAX_PER_SCREEN) items.remove(items.minByOrNull { it.value.at }!!.key)
        val all = LinkedHashMap(screens).apply { remove(screenId); put(screenId, items) }
        while (all.size > MAX_SCREENS) all.remove(all.minByOrNull { s -> s.value.values.maxOfOrNull { it.at } ?: 0L }!!.key)
        return OwnLinks(all)
    }

    fun remove(screenId: String, itemId: String): OwnLinks {
        val items = forScreen(screenId)
        if (itemId !in items) return this
        val left = items - itemId
        return OwnLinks(if (left.isEmpty()) screens - screenId else screens + (screenId to left))
    }

    /** Only the items still on [screenId]'s playlist keep theirs. */
    fun keepOnly(screenId: String, itemIds: Set<String>): OwnLinks {
        val items = forScreen(screenId)
        val left = items.filterKeys { it in itemIds }
        if (left.size == items.size) return this
        return OwnLinks(if (left.isEmpty()) screens - screenId else screens + (screenId to left))
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val MAX_PER_SCREEN = 500
        const val MAX_SCREENS = 200

        const val NO_YOUTUBE = "A YouTube link can't stand in for a video link. Use a direct link to the video file."
        const val USE = "Use my own link…"
        const val USE_ANOTHER = "Use a different link of my own…"
        const val USE_SHARED = "Use the shared link"
        const val BUTTON = "Use this link"

        fun title(itemName: String) = "Your own link for “$itemName”"
        fun using(name: String) = "You play “$name” for this item. Everyone stays on the same item."
        fun row(name: String) = "Your link: $name"

        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String?): OwnLinks = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: OwnLinks()
    }
}
