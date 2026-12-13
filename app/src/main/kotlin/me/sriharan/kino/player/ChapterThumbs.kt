package me.sriharan.kino.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.media.ChapterRow
import me.sriharan.kino.core.media.Chapters
import java.io.File
import java.security.MessageDigest

/**
 * The Chapters list's pictures (C-12.16, Windows 0.6.0/0.6.1, wiki Reference-Player-Layout §9a). Windows takes them with a
 * second, hidden libmpv; on a phone Android's own MediaMetadataRetriever does it (no second player in memory): one
 * chapter after another, on a background thread, each a small JPEG (160 wide, its own shape) in the app's cache named by
 * a hash of the file's key, the index and the time (the file's address never appears), the folder kept under 64 MB
 * (oldest first). Taken when the list first opens, for files and links alike; a new item cancels the work. A picture
 * the retriever can't make (a codec it doesn't know) stays a placeholder in the video's shape.
 */
class ChapterThumbs(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val dir = File(app.cacheDir, "chapters")
    private var job: Job? = null
    private var forKey: String? = null

    /** Chapter index → the picture's file and its shape (width / height). */
    data class Thumb(val path: String, val aspect: Double)

    private val _thumbs = MutableStateFlow<Map<Int, Thumb>>(emptyMap())
    val thumbs: StateFlow<Map<Int, Thumb>> = _thumbs.asStateFlow()

    /** Starts (or keeps) taking the pictures of [rows] for the media [key] played from [source]. */
    fun ensure(key: String, source: Uri, rows: List<ChapterRow>, duration: Double?) {
        if (rows.isEmpty() || (forKey == key && job?.isActive == true)) return
        if (forKey != key) _thumbs.value = emptyMap()
        forKey = key
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                when (source.scheme) {
                    "http", "https" -> retriever.setDataSource(source.toString(), mapOf("User-Agent" to me.sriharan.kino.core.media.LinkProbe.USER_AGENT))
                    else -> retriever.setDataSource(app, source)
                }
                dir.mkdirs()
                for (r in rows) {
                    if (!isActive) break
                    if (r.index in _thumbs.value) continue
                    val t = Chapters.thumbTime(rows, r.index, duration)
                    val file = File(dir, name(key, r.index, t))
                    val thumb = if (file.length() > 0) read(file) else take(retriever, t, file)
                    if (thumb != null) _thumbs.value = _thumbs.value + (r.index to thumb)
                }
            } catch (e: Exception) {
                Diag.add("media", "chapter pictures: ${e.javaClass.simpleName}")
            } finally {
                runCatching { retriever.release() }
                trim()
            }
        }
    }

    /** Another item: the work stops and the pictures shown go (the files stay cached). */
    fun cancel() {
        job?.cancel()
        job = null
        forKey = null
        _thumbs.value = emptyMap()
    }

    private fun take(retriever: MediaMetadataRetriever, seconds: Double, file: File): Thumb? {
        val us = (seconds * 1_000_000).toLong()
        val frame: Bitmap = (
            if (Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, WIDTH, WIDTH * 4)
            else retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ) ?: return null
        val scaled = if (frame.width == WIDTH) frame else Bitmap.createScaledBitmap(frame, WIDTH, (WIDTH * frame.height / frame.width.toDouble()).toInt().coerceAtLeast(1), true)
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        if (!tmp.renameTo(file)) tmp.delete()
        val thumb = Thumb(file.path, scaled.width / scaled.height.toDouble())
        if (scaled !== frame) scaled.recycle()
        frame.recycle()
        return thumb
    }

    private fun read(file: File): Thumb? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        file.setLastModified(System.currentTimeMillis())
        return Thumb(file.path, o.outWidth / o.outHeight.toDouble())
    }

    /** Keeps the folder under [MAX_BYTES], the oldest going first. */
    private fun trim() {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= MAX_BYTES) break
            total -= f.length()
            f.delete()
        }
    }

    private fun name(key: String, index: Int, time: Double): String {
        val d = MessageDigest.getInstance("SHA-256").digest("$key|$index|${"%.3f".format(java.util.Locale.ROOT, time)}".toByteArray())
        return d.take(12).joinToString("") { "%02x".format(it) } + ".jpg"
    }

    private companion object {
        const val WIDTH = 160 * 2 // pixels: sharp on a 2× display at 160 dp
        const val MAX_BYTES = 64L * 1024 * 1024
    }
}
