package me.sriharan.kino.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import me.sriharan.kino.core.ScreenSession
import me.sriharan.kino.core.identity.Profiles

/**
 * What Kino remembers on this device for one profile (as Windows' LocalPrefs, wiki Reference-Lobby-and-Screens §2 and
 * §9.5): the display name and the screens this profile has joined or created (newest first), so a private screen lets
 * it back in without the password. SharedPreferences `kino` for the default profile, `kino.<profile>` for another.
 */
class LocalPrefs(context: Context, profile: String = Profiles.DEFAULT) {
    private val prefs: SharedPreferences = context.getSharedPreferences(Profiles.storeName("kino", profile), Context.MODE_PRIVATE)

    /** Cleaned as the theatre cleans names (at most 32 characters), or null for no name. */
    var displayName: String?
        get() = prefs.getString(KEY_NAME, null)?.let(::cleanName)
        set(value) = prefs.edit { putString(KEY_NAME, value?.let(::cleanName)) }

    /**
     * The last screen created here (its name and whether it was private), so Create a screen and Make it a screen start
     * from them (docs §13.9: "the remembered name and visibility").
     */
    var lastScreenName: String?
        get() = prefs.getString(KEY_LAST_SCREEN, null)
        set(value) = prefs.edit { putString(KEY_LAST_SCREEN, value?.trim()?.take(64)) }
    var lastScreenPrivate: Boolean
        get() = prefs.getBoolean(KEY_LAST_PRIVATE, false)
        set(value) = prefs.edit { putBoolean(KEY_LAST_PRIVATE, value) }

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

    /** Own links for link items (C-14.13), per screen and item ([OwnLinks]). */
    var ownLinks: me.sriharan.kino.core.media.OwnLinks
        get() = me.sriharan.kino.core.media.OwnLinks.fromJson(prefs.getString(KEY_OWN_LINKS, null))
        set(value) = prefs.edit { putString(KEY_OWN_LINKS, value.toJson()) }

    companion object {
        private const val KEY_OWN_LINKS = "ownLinks"
        private const val KEY_LAST_SCREEN = "lastScreenName"
        private const val KEY_LAST_PRIVATE = "lastScreenPrivate"
        const val MAX_NAME_LENGTH = 32
        const val MAX_JOINED_SCREENS = 100
        private const val KEY_NAME = "displayName"
        private const val KEY_JOINED = "joinedScreens"

        /**
         * As the theatre keeps a name ([ScreenSession.cleanName]: control characters dropped, runs of white space made
         * one space, trimmed, cut to 32 and trimmed again), so the saved name is the one others see; empty is no name.
         */
        fun cleanName(raw: String): String? = ScreenSession.cleanName(raw)
    }
}
