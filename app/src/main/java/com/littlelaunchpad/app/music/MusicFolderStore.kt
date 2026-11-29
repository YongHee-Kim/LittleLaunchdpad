package com.littlelaunchpad.app.music

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit

/** Remembers the chosen music folder, its read grant, and the last song played there. */
internal class MusicFolderStore(context: Context) {

    private val resolver: ContentResolver = context.contentResolver
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The saved folder, if any. It may have lost its grant; check [hasReadGrant]. */
    fun load(): Uri? = prefs.getString(KEY_TREE_URI, null)?.let(Uri::parse)

    fun hasReadGrant(treeUri: Uri): Boolean =
        resolver.persistedUriPermissions.any { it.uri == treeUri && it.isReadPermission }

    fun lastPlayedDocumentId(treeUri: Uri): String? =
        if (load() == treeUri) prefs.getString(KEY_LAST_PLAYED_DOCUMENT_ID, null) else null

    fun rememberLastPlayed(treeUri: Uri, documentId: String) {
        if (load() == treeUri) prefs.edit { putString(KEY_LAST_PLAYED_DOCUMENT_ID, documentId) }
    }

    /**
     * Persists the read grant for a newly picked folder and saves it. Releases the grant of
     * a previously saved, different folder. Returns false if the grant cannot be persisted.
     */
    fun adopt(treeUri: Uri): Boolean {
        try {
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            return false
        }
        val previous = load()
        if (previous != null && previous != treeUri && hasReadGrant(previous)) {
            try {
                resolver.releasePersistableUriPermission(
                    previous,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
            }
        }
        prefs.edit {
            putString(KEY_TREE_URI, treeUri.toString())
            if (previous != treeUri) remove(KEY_LAST_PLAYED_DOCUMENT_ID)
        }
        return true
    }

    private companion object {
        const val PREFS_NAME = "music_folder"
        const val KEY_TREE_URI = "tree_uri"
        const val KEY_LAST_PLAYED_DOCUMENT_ID = "last_played_document_id"
    }
}
