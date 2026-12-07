package me.sriharan.kino.player

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.sriharan.kino.core.media.LocalFile

/**
 * A picked file's name and length (Windows' MediaProbe, wiki Reference-Playlist-and-Media §4.3). Only these two are
 * shared with a screen; the file itself never leaves the device.
 */
object MediaProbe {
    suspend fun probe(context: Context, uri: Uri): LocalFile = withContext(Dispatchers.IO) {
        LocalFile(uri.toString(), duration(context, uri), displayName(context, uri))
    }

    fun displayName(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment

    /** Seconds, or null when the system can't read the container's length (libmpv may still play it). */
    private fun duration(context: Context, uri: Uri): Double? {
        // Not use {}: MediaMetadataRetriever is AutoCloseable only from Android 10, and Kino runs on 8 and later.
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }?.let { it / 1000.0 }
        } catch (_: Exception) {
            null
        } finally {
            r.release()
        }
    }
}
