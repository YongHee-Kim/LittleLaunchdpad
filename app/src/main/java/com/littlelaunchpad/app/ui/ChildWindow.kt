package com.littlelaunchpad.app.ui

import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.littlelaunchpad.app.R

/**
 * Shared window setup for every child-facing screen: draw behind the system bars on the
 * cream background with dark bar icons. Call before `super.onCreate`.
 */
fun ComponentActivity.enableChildEdgeToEdge() {
    val cream = getColor(R.color.cream_background)
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.light(cream, DARK_NAV_SCRIM),
    )
}

/** Keeps [root]'s content inside the Android safe area, on top of its own padding. */
fun applySafeAreaPadding(root: View) {
    val left = root.paddingLeft
    val top = root.paddingTop
    val right = root.paddingRight
    val bottom = root.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val safe = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
        )
        view.setPadding(left + safe.left, top + safe.top, right + safe.right, bottom + safe.bottom)
        insets
    }
}

/** Used only where the system cannot draw dark navigation icons (before API 27). */
private const val DARK_NAV_SCRIM = 0x801B1B1B.toInt()
