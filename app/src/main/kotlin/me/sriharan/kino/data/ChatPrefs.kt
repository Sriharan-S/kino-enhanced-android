package me.sriharan.kino.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import me.sriharan.kino.core.chat.ChatQuiet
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

    private companion object {
        const val KEY_QUIET = "chatQuiet"
        const val OLD_KEY_GIPHY = "giphyApiKey"
    }
}
