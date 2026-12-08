package me.sriharan.kino.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import me.sriharan.kino.update.UpdateStore

/**
 * What Kino remembers on this device (as Windows' LocalPrefs, wiki Reference-Lobby-and-Screens §2 and §9.5): the
 * display name and the screens this device has joined or created (newest first), so a private screen lets it back in
 * without the password; and the updater's skipped and last-run versions (§17).
 */
class LocalPrefs(context: Context) : UpdateStore {
    private val prefs: SharedPreferences = context.getSharedPreferences("kino", Context.MODE_PRIVATE)

    /** Trimmed, at most 32 characters, or null for no name. */
    var displayName: String?
        get() = prefs.getString(KEY_NAME, null)?.let(::cleanName)
        set(value) = prefs.edit { putString(KEY_NAME, value?.let(::cleanName)) }

    /** Screen ids joined or created here, newest first, at most [MAX_JOINED_SCREENS]. */
    val joinedScreens: List<String>
        get() = prefs.getString(KEY_JOINED, null)?.let {
            runCatching { Json.decodeFromString(ListSerializer(String.serializer()), it) }.getOrNull()
        } ?: emptyList()

    fun isMember(screenId: String): Boolean = screenId in joinedScreens

    fun rememberScreen(screenId: String) {
        val list = (listOf(screenId) + joinedScreens.filter { it != screenId }).take(MAX_JOINED_SCREENS)
        prefs.edit { putString(KEY_JOINED, Json.encodeToString(ListSerializer(String.serializer()), list)) }
    }

    /** The update dialog's "Skip this version" (wiki Reference-Lobby-and-Screens §17). */
    override var skippedVersion: String?
        get() = prefs.getString(KEY_SKIPPED, null)
        set(value) = prefs.edit { putString(KEY_SKIPPED, value) }

    /** The version that last ran here, for "Kino updated to <v>" once. */
    override var lastVersion: String?
        get() = prefs.getString(KEY_LAST_VERSION, null)
        set(value) = prefs.edit { putString(KEY_LAST_VERSION, value) }

    companion object {
        const val MAX_NAME_LENGTH = 32
        const val MAX_JOINED_SCREENS = 100
        private const val KEY_NAME = "displayName"
        private const val KEY_JOINED = "joinedScreens"
        private const val KEY_SKIPPED = "skippedVersion"
        private const val KEY_LAST_VERSION = "lastVersion"

        /** Trim; longer than 32 is cut to 32 and trimmed again; empty is no name. */
        fun cleanName(raw: String): String? {
            val t = raw.trim().take(MAX_NAME_LENGTH).trimEnd()
            return t.ifEmpty { null }
        }
    }
}
