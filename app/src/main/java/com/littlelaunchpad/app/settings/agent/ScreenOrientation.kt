package com.littlelaunchpad.app.settings.agent

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo

internal object ScreenOrientation {
    private fun preferences(context: Context) =
        context.getSharedPreferences("global_settings", Context.MODE_PRIVATE)

    fun isReversed(context: Context) = preferences(context).getBoolean("reverse_portrait", false)

    fun setReversed(activity: Activity, enabled: Boolean) {
        preferences(activity).edit().putBoolean("reverse_portrait", enabled).apply()
        applyTo(activity)
    }

    fun applyTo(activity: Activity) {
        val orientation = if (isReversed(activity)) ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
                          else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
    }
}
