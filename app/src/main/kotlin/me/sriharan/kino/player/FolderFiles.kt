package me.sriharan.kino.player

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.media.FolderMedia

/**
 * A folder picked with the system's folder picker (a document tree): its top-level media files, in natural order
 * (wiki Reference-Playlist-and-Media §4.2), and its subtitle files for "Next to the video" (C-17.2). Subfolders are
 * skipped, as on Windows and the web. The files can be read for as long as Kino runs; nothing is kept after.
 */
object FolderFiles {
    class Listing(val media: List<FolderMedia.Entry<Uri>>, val subtitles: List<FolderMedia.Entry<Uri>>)

    suspend fun list(context: Context, tree: Uri): Listing = withContext(Dispatchers.IO) {
        val entries = mutableListOf<FolderMedia.Entry<Uri>>()
        try {
            val parent = DocumentsContract.getTreeDocumentId(tree)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            context.contentResolver.query(children, columns, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2)
                    entries += FolderMedia.Entry(
                        name, mime,
                        isFolder = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        ref = DocumentsContract.buildDocumentUriUsingTree(tree, id),
                    )
                }
            }
        } catch (e: Exception) {
            // A provider that went away or refused: as an empty folder.
            Diag.add("media", "folder listing failed: ${e.javaClass.simpleName}")
        }
        Listing(FolderMedia.pick(entries), FolderMedia.subtitles(entries))
    }
}
