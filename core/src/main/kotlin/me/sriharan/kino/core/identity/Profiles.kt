package me.sriharan.kino.core.identity

import java.io.File

/**
 * Profiles (C-3.9, as Windows' `--profile` and the web's `?profile=`): separate identities on one device. Each profile
 * has its own device secret, so it is a different viewer everywhere, and (as on Windows) its own name, member list,
 * chat choices, picture and sound settings and resume positions. The update state and the theatre list are shared.
 *
 * The default profile keeps the places Kino used before profiles existed, so updating doesn't make anyone a new viewer.
 */
object Profiles {
    const val DEFAULT = "default"

    /** The longest profile name. */
    const val MAX_LENGTH = 24

    private val valid = Regex("^[a-z0-9][a-z0-9_-]*$")

    /**
     * A profile name as typed: trimmed and lower-cased; 1 to [MAX_LENGTH] letters, digits, `-` or `_`, starting with a
     * letter or digit (it names files). Null when it isn't a valid name.
     */
    fun clean(raw: String?): String? {
        val t = raw?.trim()?.lowercase() ?: return null
        if (t.isEmpty() || t.length > MAX_LENGTH || !valid.matches(t)) return null
        return t
    }

    /** Where a profile's device secret lives: the app's files folder for the default, else `profiles/<name>` in it. */
    fun folder(filesDir: File, profile: String): File =
        if (profile == DEFAULT) filesDir else File(File(filesDir, "profiles"), profile)

    /** A per-profile store's name: `base` for the default (as before profiles), else `base.<name>`. */
    fun storeName(base: String, profile: String): String = if (profile == DEFAULT) base else "$base.$profile"

    /** What the lobby shows for a profile. */
    fun label(profile: String): String = if (profile == DEFAULT) "Default" else profile

    /** The task's title in Android's recent apps: `Kino`, or `Kino — <name>` (Windows' window title). */
    fun title(profile: String): String = if (profile == DEFAULT) "Kino" else "Kino — $profile"

    /** The profiles to offer: the default first, then the others in the order they were made, without repeats. */
    fun list(known: List<String>, current: String): List<String> =
        (listOf(DEFAULT) + known + current).mapNotNull { if (it == DEFAULT) it else clean(it) }.distinct()
}
