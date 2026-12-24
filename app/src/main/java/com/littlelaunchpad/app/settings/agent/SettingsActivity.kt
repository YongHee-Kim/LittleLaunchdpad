package com.littlelaunchpad.app.settings.agent

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.preference.Preference
import android.preference.PreferenceFragment
import android.view.MenuItem
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.music.agent.MusicSettingsFragment

@Suppress("DEPRECATION")
class SettingsActivity : Activity() {
    override fun onStart() {
        super.onStart()
        ScreenOrientation.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = android.widget.FrameLayout(this).apply { id = R.id.settings_container }
        val toolbar = android.widget.Toolbar(this)
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(toolbar)
            addView(container)
        }
        window.requestFeature(android.view.Window.FEATURE_NO_TITLE)
        setContentView(layout)
        setActionBar(toolbar)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            val fragment = when (intent.getIntExtra(PAGE, R.string.settings_title)) {
                R.string.settings_music -> MusicSettingsFragment()
                else -> MenuFragment()
            }
            fragmentManager.beginTransaction().replace(R.id.settings_container, fragment).commit()
        }
        setTitle(intent.getIntExtra(PAGE, R.string.settings_title))
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        finish()
        return true
    }

    companion object { internal const val PAGE = "settings_page" }
}

@Suppress("DEPRECATION")
class MenuFragment : PreferenceFragment() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = activity
        preferenceScreen = preferenceManager.createPreferenceScreen(context)
        if (context.intent.getIntExtra(SettingsActivity.PAGE, 0) == R.string.settings_global) {
            preferenceScreen.addPreference(android.preference.SwitchPreference(context).apply {
                setTitle(R.string.settings_reverse_portrait)
                setSummary(R.string.settings_reverse_portrait_summary)
                isPersistent = false
                isChecked = ScreenOrientation.isReversed(context)
                setOnPreferenceChangeListener { _, value ->
                    ScreenOrientation.setReversed(context, value as Boolean)
                    true
                }
            })
            preferenceScreen.addPreference(android.preference.SwitchPreference(context).apply {
                setTitle(R.string.settings_block_back)
                setSummary(R.string.settings_block_back_summary)
                isPersistent = false
                isChecked = BackBlocker.isEnabled(context)
                setOnPreferenceChangeListener { _, value ->
                    BackBlocker.setEnabled(context, value as Boolean)
                    true
                }
            })
            return
        }
        if (context.intent.hasExtra(SettingsActivity.PAGE)) {
            preferenceScreen.addPreference(Preference(context).apply {
                setTitle(R.string.settings_empty)
                isSelectable = false
            })
            return
        }
        for (page in listOf(R.string.settings_global, R.string.settings_music, R.string.settings_keyboard)) {
            preferenceScreen.addPreference(Preference(context).apply {
                setTitle(page)
                intent = Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.PAGE, page)
            })
        }
    }
}
