package me.sriharan.kino

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import me.sriharan.kino.core.InviteLink

/**
 * What another app handed Kino (C-13.6, docs §13.9, wiki Reference-Playlist-and-Media §7.3): an invite link
 * (`kino://join/…` or the invite page), files (**Open with Kino**: [Files.opened]; **Share** one or several), or text
 * (shared text, or a media link opened with Kino: a link or an invite in it, read by `Incoming.text`).
 */
sealed interface Received {
    data class Invite(val text: String) : Received

    /** [opened]: Open with Kino (`VIEW` of a `content:` or `file:` address) rather than Share (`SEND`, `SEND_MULTIPLE`). */
    data class Files(val uris: List<Uri>, val opened: Boolean = false) : Received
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
                Intent.ACTION_VIEW -> {
                    val data = intent.data ?: return null
                    when (data.scheme?.lowercase()) {
                        "content", "file" -> Files(listOf(data), opened = true)
                        "kino" -> Invite(data.toString())
                        // The invite page (an App Link) joins; any other http(s) address is a media link to play.
                        "http", "https" -> data.toString().let { if (isInvitePage(data) || InviteLink.tryParse(it) != null) Invite(it) else Text(it) }
                        else -> null
                    }
                }
                else -> null
            }
        }

        /** Kino's invite page (the App Link filter's `https://kino.sriharan.me/join…`), whatever follows. */
        private fun isInvitePage(u: Uri): Boolean =
            u.host.equals("kino.sriharan.me", ignoreCase = true) && (u.path ?: "").startsWith("/join")

        /** Some apps put what they share only in the intent's ClipData. */
        private fun clipUris(intent: Intent): List<Uri> {
            val clip = intent.clipData ?: return emptyList()
            return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        }
    }
}
