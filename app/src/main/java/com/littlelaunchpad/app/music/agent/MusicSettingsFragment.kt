package com.littlelaunchpad.app.music.agent

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.preference.Preference
import android.preference.PreferenceFragment
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.widget.Toast
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.music.MusicFolderStore
import com.littlelaunchpad.app.music.MusicPlaybackController
import java.util.concurrent.Executors

@Suppress("DEPRECATION")
class MusicSettingsFragment : PreferenceFragment() {
    private lateinit var folder: Preference
    private lateinit var store: MusicFolderStore
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = activity
        store = MusicFolderStore(context)
        preferenceScreen = preferenceManager.createPreferenceScreen(context)
        folder = Preference(context).apply {
            setTitle(R.string.settings_folder)
            setOnPreferenceClickListener {
                val picker = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                store.load()?.let { picker.putExtra(DocumentsContract.EXTRA_INITIAL_URI, document(it)) }
                try {
                    startActivityForResult(picker, PICK_FOLDER)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.music_picker_unavailable, Toast.LENGTH_LONG).show()
                }
                true
            }
        }
        preferenceScreen.addPreference(folder)
    }

    override fun onResume() {
        super.onResume()
        val resolver = activity.contentResolver
        worker.execute {
            val uri = store.load()
            val name = uri?.let {
                runCatching {
                    resolver.query(document(it), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                }.getOrNull() ?: DocumentsContract.getTreeDocumentId(it).substringAfterLast('/').substringAfterLast(':')
            }
            main.post { if (isAdded) folder.summary = name ?: getString(R.string.settings_no_folder) }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != PICK_FOLDER || resultCode != Activity.RESULT_OK) return
        val context = activity.applicationContext
        worker.execute {
            val success = runCatching {
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                context.contentResolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)
                    ?.use { it.moveToFirst() } != null && store.adopt(uri)
            }.getOrDefault(false)
            main.post {
                if (success) {
                    MusicPlaybackController.init(context)
                    MusicPlaybackController.open(uri)
                } else {
                    Toast.makeText(context, R.string.settings_folder_error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun document(uri: Uri) = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))

    private companion object {
        const val PICK_FOLDER = 1
        val worker = Executors.newSingleThreadExecutor()
    }
}
