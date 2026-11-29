package com.littlelaunchpad.app.music

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * Reads the title and artist tags once per song. Android's retriever is used rather than
 * LibVLC parsing because it reports an absent title as absent (LibVLC substitutes the
 * file name) and it detects legacy Korean ID3 encodings.
 */
internal object MusicMetadataReader {

    /** Blocking; call off the main thread. Unreadable files yield absent tags. */
    fun read(context: Context, uri: Uri): MusicTrackInfo {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            MusicTrackInfo(
                title = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)),
                artist = clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST))
                    ?: clean(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)),
            )
        } catch (e: Exception) {
            MusicTrackInfo(title = null, artist = null)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun clean(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }
}
