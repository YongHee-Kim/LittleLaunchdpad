package com.littlelaunchpad.app.music

import android.net.Uri

/** One song file directly inside the folder the parent chose. */
data class MusicTrack(
    val documentId: String,
    val uri: Uri,
    val displayName: String,
) {
    private val filename = displayName.substringBeforeLast('.').trim()
    private val separator = filename.lastIndexOf('_')

    val title: String = if (separator > 0) filename.substring(0, separator).trimEnd() else filename
    val artist: String? = if (separator > 0) {
        filename.substring(separator + 1).trimStart().ifEmpty { null }
    } else {
        null
    }
}
