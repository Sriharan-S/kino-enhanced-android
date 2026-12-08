package me.sriharan.kino.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.sriharan.kino.core.media.ResumePositions

/** Resume positions (wiki Reference-Playlist-and-Media §11), on this device only and never backed up. */
class ResumePrefs(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("kino_resume", Context.MODE_PRIVATE)
    private val _value = MutableStateFlow(ResumePositions.fromJson(prefs.getString(KEY, null)))
    val value: StateFlow<ResumePositions> = _value.asStateFlow()

    fun save(key: String, position: Double, length: Double?) {
        val next = synchronized(this) {
            val n = _value.value.save(key, position, length, System.currentTimeMillis())
            if (n == _value.value) return
            _value.value = n
            n
        }
        prefs.edit { putString(KEY, next.toJson()) }
    }

    private companion object {
        const val KEY = "positions"
    }
}
