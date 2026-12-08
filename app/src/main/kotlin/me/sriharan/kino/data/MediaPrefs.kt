package me.sriharan.kino.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.sriharan.kino.core.identity.Profiles
import me.sriharan.kino.core.media.PlayerPrefs

/**
 * Picture, sound and subtitle preferences on this device ([PlayerPrefs], wiki Reference-Subtitles-View-and-Storage §7):
 * one JSON value under `player` in the profile's SharedPreferences (`kino`, or `kino.<profile>`). Never sent, and left out of backups with the
 * rest of the app's data.
 */
class MediaPrefs(context: Context, profile: String = Profiles.DEFAULT) {
    private val prefs: SharedPreferences = context.getSharedPreferences(Profiles.storeName("kino", profile), Context.MODE_PRIVATE)
    private val _value = MutableStateFlow(PlayerPrefs.fromJson(prefs.getString(KEY, null)))
    val value: StateFlow<PlayerPrefs> = _value.asStateFlow()

    /** Applies a change and saves it at once (Windows saves with the next write; a crash could lose it, §11 #11). */
    fun update(change: (PlayerPrefs) -> PlayerPrefs) {
        val next = synchronized(this) {
            val n = change(_value.value)
            if (n == _value.value) return
            _value.value = n
            n
        }
        prefs.edit { putString(KEY, next.toJson()) }
    }

    private companion object {
        const val KEY = "player"
    }
}
