package com.littlelaunchpad.app.music

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.widget.Button
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.music.agent.ButtonFace
import kotlin.math.roundToInt

/**
 * A rounded player button with a picture above or beside one bold Korean label. It draws
 * itself from a reference design box and scales with its size, so the whole player can scale
 * uniformly on any screen. [ButtonFace] shows hover, press, focus and selection.
 */
class MusicControlButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Geometry in reference units of a [refWidth] x [refHeight] box. */
    class Style(
        val refWidth: Float,
        val refHeight: Float,
        val cornerRadius: Float,
        val labelSize: Float,
        val labelCenterX: Float,
        val labelBaseline: Float,
        @param:ColorRes val colorRes: Int,
        @param:ColorRes val pressedColorRes: Int,
    )

    private var style: Style? = null
    private var icon: Drawable? = null
    private var iconRes = 0
    private val iconRect = RectF()
    private var label = ""

    /** Nullable because View may report state changes before this class is initialized. */
    private val face: ButtonFace? = ButtonFace(this)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        color = context.getColor(R.color.music_ink)
    }
    private var color = 0
    private var pressedColor = 0

    init {
        isClickable = true
        isFocusable = true
        defaultFocusHighlightEnabled = false // ButtonFace draws its own outline.
    }

    fun setStyle(style: Style) {
        this.style = style
        color = context.getColor(style.colorRes)
        pressedColor = context.getColor(style.pressedColorRes)
        invalidate()
    }

    /** Sets the picture, drawn in [iconBox] (reference units), and the label read aloud. */
    fun setContent(@DrawableRes iconRes: Int, iconBox: RectF, label: String) {
        if (this.iconRes != iconRes) {
            this.iconRes = iconRes
            icon = AppCompatResources.getDrawable(context, iconRes)?.mutate()
        }
        iconRect.set(iconBox)
        if (this.label != label) {
            this.label = label
            contentDescription = label
        }
        invalidate()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        face?.sync()
    }

    override fun setPressed(pressed: Boolean) {
        if (pressed && !isPressed) face?.tick()
        super.setPressed(pressed)
    }

    override fun onDraw(canvas: Canvas) {
        val style = style ?: return
        val s = width / style.refWidth

        val depth = (style.refHeight * DEPTH_RATIO).coerceIn(MIN_DEPTH, MAX_DEPTH)
        face?.draw(canvas, color, pressedColor, style.cornerRadius, depth, s) {
            drawContent(canvas, style, s)
        }
    }

    private fun drawContent(canvas: Canvas, style: Style, s: Float) {
        icon?.let {
            it.setBounds(
                (iconRect.left * s).roundToInt(),
                (iconRect.top * s).roundToInt(),
                (iconRect.right * s).roundToInt(),
                (iconRect.bottom * s).roundToInt(),
            )
            it.draw(canvas)
        }

        labelPaint.textSize = style.labelSize * s
        val maxWidth = width - 2 * LABEL_MARGIN * s
        val labelWidth = labelPaint.measureText(label)
        if (labelWidth > maxWidth && labelWidth > 0f) labelPaint.textSize *= maxWidth / labelWidth
        canvas.drawText(label, style.labelCenterX * s, style.labelBaseline * s, labelPaint)
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    companion object {
        const val DISABLED_ALPHA = 0.35f
        private const val LABEL_MARGIN = 6f

        /** Height of the edge under the face, in reference units. */
        private const val DEPTH_RATIO = 0.07f
        private const val MIN_DEPTH = 4f
        private const val MAX_DEPTH = 9f
    }
}
