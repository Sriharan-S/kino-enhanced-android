package me.sriharan.kino.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.update.UpdateStore

/**
 * Which profile is in use (C-3.9, wiki Reference-Lobby-and-Screens §1) and the profiles made on this device, in
 * SharedPreferences `kino_profiles` (shared by every profile). Android runs one Kino at a time, so the choice is kept
 * until it is changed (Windows' `--profile` lasts one launch).
 */
class ProfileStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("kino_profiles", Context.MODE_PRIVATE)

    val current: String
        get() = prefs.getString(KEY_CURRENT, null)?.let { if (it == Profiles.DEFAULT) it else Profiles.clean(it) } ?: Profiles.DEFAULT

    /** The default first, then the others in the order they were made. */
    val all: List<String>
        get() = Profiles.list(
            prefs.getString(KEY_KNOWN, null)?.let { runCatching { Json.decodeFromString(ListSerializer(String.serializer()), it) }.getOrNull() } ?: emptyList(),
            current,
        )

    /** Uses [profile] from now on (made if new); false for a name that isn't valid. */
    fun use(profile: String): Boolean {
        val p = if (profile.trim().lowercase() == Profiles.DEFAULT) Profiles.DEFAULT else Profiles.clean(profile) ?: return false
        val known = (all + p).filter { it != Profiles.DEFAULT }.distinct()
        prefs.edit {
            putString(KEY_CURRENT, p)
            putString(KEY_KNOWN, Json.encodeToString(ListSerializer(String.serializer()), known))
        }
        return true
    }

    private companion object {
        const val KEY_CURRENT = "current"
        const val KEY_KNOWN = "known"
    }
}

/**
 * The updater's skipped and last-run versions (wiki Reference-Lobby-and-Screens §17a), shared by every profile as
 * Windows' `settings.json`: kept under the same keys in SharedPreferences `kino` as before profiles.
 */
class UpdatePrefs(context: Context) : UpdateStore {
    private val prefs: SharedPreferences = context.getSharedPreferences("kino", Context.MODE_PRIVATE)

    override var skippedVersion: String?
        get() = prefs.getString("skippedVersion", null)
        set(value) = prefs.edit { putString("skippedVersion", value) }

    override var lastVersion: String?
        get() = prefs.getString("lastVersion", null)
        set(value) = prefs.edit { putString("lastVersion", value) }
}
