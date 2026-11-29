package com.littlelaunchpad.app.music

import android.net.Uri

/** One song file directly inside the folder the parent chose. */
data class MusicTrack(
    val documentId: String,
    val uri: Uri,
    val displayName: String,
) {
    /** The filename without its extension, shown when the file has no title tag. */
    val fallbackTitle: String
        get() {
            val dot = displayName.lastIndexOf('.')
            return if (dot > 0) displayName.substring(0, dot) else displayName
        }
}

/** Tags read once from a song file. Null means the tag is absent. */
data class MusicTrackInfo(
    val title: String?,
    val artist: String?,
)
