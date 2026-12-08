package me.sriharan.kino.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import me.sriharan.kino.core.chat.ChatQuiet

/**
 * Chat choices kept on this device (wiki Reference-Chat-and-Notices §5.1 and §8.2): whose chat is muted or hidden here,
 * per screen, and the user's own GIPHY API key. Neither ever leaves the device, and neither is backed up
 * (`allowBackup` is off).
 */
class ChatPrefs(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("kino_chat", Context.MODE_PRIVATE)

    /** Muted or hidden people, by screen id and viewer id (as Windows' `chatQuiet` and `chatQuietUsed`). */
    val quiet: ChatQuiet by lazy { ChatQuiet.fromJson(prefs.getString(KEY_QUIET, null)) }

    fun saveQuiet() = prefs.edit { putString(KEY_QUIET, quiet.toJson()) }

    /** The GIPHY key for GIF search (developers.giphy.com), trimmed; null when none is saved. */
    var giphyKey: String?
        get() = prefs.getString(KEY_GIPHY, null)?.trim()?.ifEmpty { null }
        set(value) = prefs.edit {
            val key = value?.trim()
            if (key.isNullOrEmpty()) remove(KEY_GIPHY) else putString(KEY_GIPHY, key)
        }

    private companion object {
        const val KEY_QUIET = "chatQuiet"
        const val KEY_GIPHY = "giphyApiKey"
    }
}
