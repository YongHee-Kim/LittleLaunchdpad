package com.littlelaunchpad.app.instruments.agent.harmonica

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.littlelaunchpad.app.R
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The harmonica screen in landscape. The harmonica fills the safe area; 홈 sits at (20, 20) on
 * the 560 x 400 reference, the portrait screens' reference turned sideways, so it has the same
 * size as everywhere else. A sound problem is reported in the strip beside 홈.
 */
class HarmonicaScreenLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    private var scale = 1f
    private lateinit var home: View
    private lateinit var harmonica: View
    private lateinit var message: TextView

    override fun onFinishInflate() {
        super.onFinishInflate()
        home = findViewById(R.id.harmonica_home_button)
        harmonica = findViewById(R.id.harmonica_view)
        message = findViewById(R.id.harmonica_message)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val contentWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val contentHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        scale = min(contentWidth / REF_WIDTH, contentHeight / REF_HEIGHT)

        harmonica.measure(exactly(contentWidth), exactly(contentHeight))
        home.measure(exactly(px(HOME_WIDTH)), exactly(px(HOME_HEIGHT)))
        val messageSize = MESSAGE_TEXT * scale
        if (message.textSize != messageSize) message.setTextSize(TypedValue.COMPLEX_UNIT_PX, messageSize)
        val messageWidth = (contentWidth - 2 * px(MESSAGE_LEFT)).coerceAtLeast(0)
        message.measure(exactly(messageWidth), exactly(px(HOME_HEIGHT)))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        harmonica.layout(paddingLeft, paddingTop, paddingLeft + harmonica.measuredWidth, paddingTop + harmonica.measuredHeight)
        place(home, paddingLeft + px(MARGIN), paddingTop + px(MARGIN))
        place(message, paddingLeft + px(MESSAGE_LEFT), paddingTop + px(MARGIN))
    }

    override fun shouldDelayChildPressedState(): Boolean = false

    private fun place(child: View, x: Int, y: Int) =
        child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)

    private fun px(units: Float) = (units * scale).roundToInt()
    private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

    private companion object {
        const val REF_WIDTH = 560f
        const val REF_HEIGHT = 400f
        const val MARGIN = 20f
        const val HOME_WIDTH = 85f
        const val HOME_HEIGHT = 48f
        const val MESSAGE_LEFT = 125f
        const val MESSAGE_TEXT = 22f
    }
}
