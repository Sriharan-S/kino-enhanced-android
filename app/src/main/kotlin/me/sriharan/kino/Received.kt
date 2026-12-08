package me.sriharan.kino

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/**
 * What another app handed Kino (C-13.6, wiki Reference-Playlist-and-Media §7.3): an invite link (`kino://join/…` or
 * the invite page), files (**Open with Kino**, **Share** one or several), or shared text (a link or an invite in it).
 */
sealed interface Received {
    data class Invite(val text: String) : Received
    data class Files(val uris: List<Uri>) : Received
    data class Text(val text: String) : Received

    companion object {
        fun from(intent: Intent?): Received? {
            intent ?: return null
            return when (intent.action) {
                Intent.ACTION_SEND -> {
                    val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: clipUris(intent).firstOrNull()
                    if (stream != null) Files(listOf(stream)) else intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let(::Text)
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    val streams = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.filterNotNull().orEmpty()
                        .ifEmpty { clipUris(intent) }
                    if (streams.isNotEmpty()) Files(streams) else null
                }
                else -> {
                    val data = intent.data ?: return null
                    if (data.scheme == "content" || data.scheme == "file") Files(listOf(data)) else Invite(data.toString())
                }
            }
        }

        /** Some apps put what they share only in the intent's ClipData. */
        private fun clipUris(intent: Intent): List<Uri> {
            val clip = intent.clipData ?: return emptyList()
            return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        }
    }
}
