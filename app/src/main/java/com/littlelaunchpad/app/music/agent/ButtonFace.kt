package com.littlelaunchpad.app.music.agent

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import com.littlelaunchpad.app.R
import kotlin.math.roundToInt

/**
 * The raised body shared by the player's buttons. At rest the face stands on a darker edge.
 * Hover brightens and outlines it, a press sinks and darkens it, and a selected button stays
 * partly sunk. Even a very quick tap shows the press for [MIN_PRESS_MILLIS].
 *
 * The owner calls [sync] from `drawableStateChanged` and [draw] from `onDraw`.
 */
internal class ButtonFace(private val view: View) {

    private val ink = view.context.getColor(R.color.music_ink)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    private var pressed = false
    private var pressedAt = 0L

    /** 0 at rest, 1 fully pressed. */
    private var press = 0f
    private var animator: ValueAnimator? = null
    private val release = Runnable { animatePress(0f, RELEASE_MILLIS) }

    fun sync() {
        if (pressed != view.isPressed) {
            pressed = view.isPressed
            view.removeCallbacks(release)
            if (pressed) {
                pressedAt = SystemClock.uptimeMillis()
                animatePress(1f, PRESS_MILLIS)
            } else {
                val shown = SystemClock.uptimeMillis() - pressedAt
                view.postDelayed(release, (MIN_PRESS_MILLIS - shown).coerceAtLeast(0L))
            }
        }
        view.invalidate()
    }

    /** A light tick under the finger. */
    fun tick() {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun animatePress(target: Float, millis: Long) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(press, target).apply {
            duration = millis
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                press = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
    }

    /**
     * Draws the body, then [content] moving with the face. [unit] is one reference unit in
     * pixels; [corner] and [depth] are in reference units.
     */
    inline fun draw(
        canvas: Canvas,
        color: Int,
        pressedColor: Int,
        corner: Float,
        depth: Float,
        unit: Float,
        content: () -> Unit,
    ) {
        val saved = canvas.save()
        drawBody(canvas, color, pressedColor, corner * unit, depth * unit, unit)
        content()
        canvas.restoreToCount(saved)
    }

    fun drawBody(canvas: Canvas, color: Int, pressedColor: Int, corner: Float, depth: Float, unit: Float) {
        val width = view.width.toFloat()
        val height = view.height.toFloat()
        val scale = 1f - PRESS_SHRINK * press
        canvas.scale(scale, scale, width / 2, height / 2)

        val rest = if (view.isSelected) SELECTED_SINK else 0f
        val offset = depth * (rest + (1f - rest) * press)

        rect.set(0f, depth, width, height)
        fill.color = ColorUtils.blendARGB(color, ink, EDGE_SHADE)
        canvas.drawRoundRect(rect, corner, corner, fill)

        val hovered = view.isEnabled && view.isHovered
        val base = if (hovered) ColorUtils.blendARGB(color, HOVER_LIGHT, HOVER_BLEND) else color
        rect.set(0f, offset, width, height - depth + offset)
        fill.color = ColorUtils.blendARGB(base, pressedColor, press)
        canvas.drawRoundRect(rect, corner, corner, fill)

        val strength = when {
            !view.isEnabled -> 0f
            view.isFocused -> 1f
            else -> maxOf(
                press * PRESS_OUTLINE,
                if (view.isSelected) SELECTED_OUTLINE else 0f,
                if (hovered) HOVER_OUTLINE else 0f,
            )
        }
        if (strength > 0f) {
            val stroke = OUTLINE_WIDTH * unit
            outline.strokeWidth = stroke
            outline.color = ColorUtils.setAlphaComponent(ink, (255 * strength).roundToInt())
            rect.inset(stroke / 2, stroke / 2)
            canvas.drawRoundRect(rect, corner - stroke / 2, corner - stroke / 2, outline)
        }

        // Content is placed for the full box; keep it centered on the shorter face.
        canvas.translate(0f, offset - depth / 2)
    }

    private companion object {
        const val PRESS_MILLIS = 60L
        const val RELEASE_MILLIS = 160L
        const val MIN_PRESS_MILLIS = 120L
        const val PRESS_SHRINK = 0.04f
        const val SELECTED_SINK = 0.6f
        const val EDGE_SHADE = 0.35f
        const val HOVER_LIGHT = 0xFFFFFFFF.toInt()
        const val HOVER_BLEND = 0.4f
        const val OUTLINE_WIDTH = 3f
        const val PRESS_OUTLINE = 0.85f
        const val SELECTED_OUTLINE = 0.7f
        const val HOVER_OUTLINE = 0.45f
    }
}
