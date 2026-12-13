package me.sriharan.kino.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import me.sriharan.kino.core.chat.ChatQuiet
import me.sriharan.kino.core.chat.ReactionUse
import me.sriharan.kino.core.chat.Reactions
import me.sriharan.kino.core.identity.Profiles

/**
 * Chat choices kept on this device (wiki Reference-Chat-and-Notices §5.1 and §8.2): whose chat is muted or hidden here,
 * per screen. It never leaves the device and isn't backed up (`allowBackup` is off). Per profile: `kino_chat`, or
 * `kino_chat.<profile>`.
 */
class ChatPrefs(context: Context, profile: String = Profiles.DEFAULT) {
    private val prefs: SharedPreferences = context.getSharedPreferences(Profiles.storeName("kino_chat", profile), Context.MODE_PRIVATE)

    init {
        // Before 0.1.1 the user could save their own GIPHY key here; the key now comes with the build (2026-12-08).
        if (prefs.contains(OLD_KEY_GIPHY)) prefs.edit { remove(OLD_KEY_GIPHY) }
    }

    /** Muted or hidden people, by screen id and viewer id (as Windows' `chatQuiet` and `chatQuietUsed`). */
    val quiet: ChatQuiet by lazy { ChatQuiet.fromJson(prefs.getString(KEY_QUIET, null)) }

    fun saveQuiet() = prefs.edit { putString(KEY_QUIET, quiet.toJson()) }

    /** How often this profile sent each reaction (wiki Reference-Chat-and-Notices §6.2), for the quick bar. */
    var reactionUses: Map<String, ReactionUse>
        get() = Reactions.parseUses(prefs.getString(KEY_REACTIONS, null))
        set(value) = prefs.edit { putString(KEY_REACTIONS, Reactions.usesToJson(value)) }

    /** The picker's skin tone: 0 none, 1–5 light to dark. */
    var emojiTone: Int
        get() = prefs.getInt(KEY_TONE, 0).coerceIn(0, Reactions.TONES.size - 1)
        set(value) = prefs.edit { putInt(KEY_TONE, value.coerceIn(0, Reactions.TONES.size - 1)) }

    private companion object {
        const val KEY_QUIET = "chatQuiet"
        const val KEY_REACTIONS = "reactionUses"
        const val KEY_TONE = "emojiTone"
        const val OLD_KEY_GIPHY = "giphyApiKey"
    }
}
