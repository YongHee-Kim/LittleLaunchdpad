package com.littlelaunchpad.app.music

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.text.Collator
import java.util.Locale

/** Builds the song queue from the files directly inside the chosen folder. */
internal object MusicLibraryScanner {

    /** The folder can no longer be listed: the grant was revoked or the folder is gone. */
    class AccessLostException(cause: Throwable? = null) : Exception(cause)

    private val PROJECTION = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_FLAGS,
    )

    /** Used only when a provider reports a generic MIME type. */
    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "m4b", "aac", "ogg", "oga", "opus", "flac", "wav", "wma",
        "amr", "mid", "midi", "mka", "aif", "aiff", "ape", "wv",
    )

    private val GENERIC_MIME_TYPES = setOf("", "application/octet-stream", "application/ogg")

    /** Playlists can carry audio MIME types but are not songs. */
    private val PLAYLIST_EXTENSIONS = setOf("m3u", "m3u8", "pls", "wpl", "xspf", "cue")

    /** Lists songs in [treeUri] (no subfolders), sorted for the queue. Call off the main thread. */
    @Throws(AccessLostException::class)
    fun scan(resolver: ContentResolver, treeUri: Uri): List<MusicTrack> {
        val tracks = ArrayList<MusicTrack>()
        try {
            val folderId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
            val cursor = resolver.query(childrenUri, PROJECTION, null, null, null)
                ?: throw AccessLostException()
            cursor.use { c ->
                val idColumn = c.getColumnIndex(Document.COLUMN_DOCUMENT_ID)
                val nameColumn = c.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
                val mimeColumn = c.getColumnIndex(Document.COLUMN_MIME_TYPE)
                val flagsColumn = c.getColumnIndex(Document.COLUMN_FLAGS)
                if (idColumn < 0 || nameColumn < 0) throw AccessLostException()
                while (c.moveToNext()) {
                    val documentId = c.getString(idColumn) ?: continue
                    val name = c.getString(nameColumn) ?: continue
                    val mime = if (mimeColumn >= 0) c.getString(mimeColumn).orEmpty() else ""
                    val flags = if (flagsColumn >= 0) c.getInt(flagsColumn) else 0
                    if (flags and Document.FLAG_VIRTUAL_DOCUMENT != 0) continue
                    if (!isSong(name, mime)) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                    tracks += MusicTrack(documentId, uri, name)
                }
            }
        } catch (e: AccessLostException) {
            throw e
        } catch (e: Exception) {
            // SecurityException after a revoked grant, IllegalArgumentException or
            // FileNotFoundException for a removed folder, provider crashes.
            throw AccessLostException(e)
        }
        return sortForQueue(tracks)
    }

    /** True for audio files; false for folders, photos, playlists and hidden files. */
    fun isSong(displayName: String, mimeType: String): Boolean {
        if (mimeType == Document.MIME_TYPE_DIR) return false
        if (displayName.startsWith(".")) return false // e.g. macOS "._song.mp3" resource forks
        val extension = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (extension in PLAYLIST_EXTENSIONS) return false
        val mime = mimeType.lowercase(Locale.ROOT)
        if (mime.startsWith("audio/")) return true
        return mime in GENERIC_MIME_TYPES && extension in AUDIO_EXTENSIONS
    }

    /** Filename order in Korean collation; the document ID breaks ties. */
    fun sortForQueue(tracks: List<MusicTrack>): List<MusicTrack> {
        val collator = Collator.getInstance(Locale.KOREAN)
        return tracks.sortedWith { a, b ->
            val byName = collator.compare(a.displayName, b.displayName)
            if (byName != 0) byName else a.documentId.compareTo(b.documentId)
        }
    }
}
