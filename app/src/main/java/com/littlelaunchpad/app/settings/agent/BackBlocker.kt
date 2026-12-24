package com.littlelaunchpad.app.settings.agent

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * The parent's switch that makes Android Back (the edge swipe, the button and the key) do
 * nothing on child-facing screens. Parent settings never install it, so Back works there.
 */
internal object BackBlocker {
    private const val KEY = "block_back"

    private fun preferences(context: Context) =
        context.getSharedPreferences("global_settings", Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = preferences(context).getBoolean(KEY, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY, enabled).apply()
    }

    /**
     * Call from `onCreate`, after the screen adds its own Back callback: the last one added
     * wins. The switch is read again on every start, so a change applies on return.
     */
    fun install(activity: ComponentActivity) {
        val callback = object : OnBackPressedCallback(isEnabled(activity)) {
            override fun handleOnBackPressed() = Unit
        }
        activity.onBackPressedDispatcher.addCallback(activity, callback)
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                callback.isEnabled = isEnabled(activity)
            }
        })
    }
}
