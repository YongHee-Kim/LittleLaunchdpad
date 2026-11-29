package com.littlelaunchpad.app.keyboard

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.littlelaunchpad.app.R
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Keyboard Playground screen (docs/02_KeyboardPlayGround/screen.html). It uses the music
 * player's 400 x 560 reference and scale factor, so 홈 sits in exactly the same place. A fixed
 * strip at the top holds the last key. Below it the picture is centered with its Korean name
 * directly underneath, and the picture shrinks to the available height so the name always
 * stays on screen in landscape. The prompt is centered on the whole screen.
 */
class KeyboardPlaygroundLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    private var scale = 1f
    private var pictureSide = 0

    private lateinit var home: View
    private lateinit var key: TextView
    private lateinit var prompt: TextView
    private lateinit var picture: View
    private lateinit var name: TextView

    override fun onFinishInflate() {
        super.onFinishInflate()
        home = findViewById(R.id.keyboard_home_button)
        key = findViewById(R.id.keyboard_key)
        prompt = findViewById(R.id.keyboard_prompt)
        picture = findViewById(R.id.keyboard_picture)
        name = findViewById(R.id.keyboard_name)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)

        val contentWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val contentHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        val s = min(contentWidth / REF_WIDTH, contentHeight / REF_HEIGHT)
        scale = s
        val sideWidth = (contentWidth - 2 * MARGIN * s).roundToInt().coerceAtLeast(0)

        home.measure(exactly(px(HOME_WIDTH)), exactly(px(HOME_HEIGHT)))

        (key.background as? GradientDrawable)?.cornerRadius = KEY_CORNER * s
        val keyPadding = px(KEY_PADDING)
        key.setPadding(keyPadding, 0, keyPadding, 0)
        val keyHeight = px(STRIP_BOTTOM - STRIP_TOP)
        // The key never reaches under 홈, and keeps the same clearance on the right.
        val keyMaxWidth = (contentWidth - 2 * (HOME_RIGHT + KEY_GAP) * s).roundToInt()
            .coerceAtLeast(keyHeight)
        // Sized from the text itself. A long label such as "Page Down" shrinks to fit the
        // strip instead of losing its end.
        setTextPx(key, KEY_TEXT * s)
        val textWidth = key.paint.measureText(key.text.toString())
        val textRoom = keyMaxWidth - 2 * keyPadding
        if (textWidth > textRoom && textWidth > 0f) setTextPx(key, KEY_TEXT * s * textRoom / textWidth * FIT_MARGIN)
        val keyWidth = (key.paint.measureText(key.text.toString()) + 2 * keyPadding).roundToInt() + 1
        key.measure(exactly(keyWidth.coerceIn(keyHeight, keyMaxWidth)), exactly(keyHeight))

        setTextPx(prompt, PROMPT_TEXT * s)
        prompt.measure(exactly(sideWidth), unspecified())

        setTextPx(name, NAME_TEXT * s)
        name.measure(exactly(sideWidth), unspecified())

        val areaHeight = contentHeight - (STRIP_BOTTOM + MARGIN + MARGIN) * s
        val pictureRoom = areaHeight - name.measuredHeight - NAME_GAP * s
        pictureSide = min(sideWidth.toFloat(), pictureRoom).roundToInt().coerceAtLeast(0)
        picture.measure(exactly(pictureSide), exactly(pictureSide))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = scale
        val left = paddingLeft
        val top = paddingTop
        val right = width - paddingRight
        val bottom = height - paddingBottom
        val centerX = (left + right) / 2

        place(home, left + px(MARGIN), top + px(MARGIN))
        place(key, centerX - key.measuredWidth / 2, top + px(STRIP_TOP))
        place(prompt, centerX - prompt.measuredWidth / 2, (top + bottom - prompt.measuredHeight) / 2)

        // Picture and name move as one group, centered in the space under the strip.
        val areaTop = top + (STRIP_BOTTOM + MARGIN) * s
        val areaBottom = bottom - MARGIN * s
        val groupHeight = pictureSide + NAME_GAP * s + name.measuredHeight
        val groupTop = (areaTop + (areaBottom - areaTop - groupHeight) / 2).roundToInt()
        place(picture, centerX - pictureSide / 2, groupTop)
        place(name, centerX - name.measuredWidth / 2, groupTop + pictureSide + px(NAME_GAP))
    }

    override fun shouldDelayChildPressedState(): Boolean = false

    private fun place(child: View, x: Int, y: Int) =
        child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)

    private fun setTextPx(view: TextView, px: Float) {
        if (view.textSize != px) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
    }

    private fun px(units: Float) = (units * scale).roundToInt()
    private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
    private fun unspecified() = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

    private companion object {
        const val REF_WIDTH = 400f
        const val REF_HEIGHT = 560f
        const val MARGIN = 20f

        // 홈 matches the music player's box (20, 20)–(105, 68).
        const val HOME_WIDTH = 85f
        const val HOME_HEIGHT = 48f
        const val HOME_RIGHT = 105f

        const val STRIP_TOP = 14f
        const val STRIP_BOTTOM = 74f
        const val KEY_TEXT = 40f
        const val KEY_CORNER = 14f
        const val KEY_PADDING = 24f
        const val KEY_GAP = 8f
        const val FIT_MARGIN = 0.97f

        const val PROMPT_TEXT = 30f
        const val NAME_TEXT = 44f
        const val NAME_GAP = 8f
    }
}
