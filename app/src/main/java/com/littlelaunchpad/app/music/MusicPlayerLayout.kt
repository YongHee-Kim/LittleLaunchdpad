package com.littlelaunchpad.app.music

import android.content.Context
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isGone
import com.littlelaunchpad.app.R
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The basic player layout, following the 400 x 560 reference mockup
 * (docs/00_mucisplayer/basic-player.svg). Everything scales by one factor so the screen keeps
 * its proportions. Home and the padlock stay in the top corners, the controls stay at the
 * bottom, and the picture, title and artist are centered in the space between. Positions
 * never depend on the text, so long titles cannot move anything.
 */
class MusicPlayerLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    private enum class Anchor { TOP_START, TOP_END, MIDDLE, BOTTOM }

    /** A child's box in reference units, and its text size for text views. */
    private class Slot(val anchor: Anchor, val box: RectF, val textSize: Float = 0f)

    private val slots: Map<Int, Slot> = mapOf(
        R.id.music_home_button to Slot(Anchor.TOP_START, RectF(20f, 20f, 105f, 68f)),
        R.id.music_lock_button to Slot(Anchor.TOP_END, RectF(236f, 20f, 380f, 80f)),
        R.id.music_track_count to Slot(Anchor.TOP_END, RectF(236f, 84f, 380f, 104f), textSize = 15f),
        R.id.music_art to Slot(Anchor.MIDDLE, RectF(120f, 100f, 280f, 260f)),
        R.id.music_repeat_button to Slot(Anchor.MIDDLE, RectF(296f, 138f, 380f, 222f)),
        R.id.music_title to Slot(Anchor.MIDDLE, RectF(20f, 280f, 380f, 344f), textSize = 44f),
        R.id.music_artist to Slot(Anchor.MIDDLE, RectF(20f, 348f, 380f, 386f), textSize = 18f),
        R.id.music_previous_button to Slot(Anchor.BOTTOM, RectF(20f, 411f, 118f, 525f)),
        R.id.music_play_button to Slot(Anchor.BOTTOM, RectF(128f, 391f, 272f, 535f)),
        R.id.music_next_button to Slot(Anchor.BOTTOM, RectF(282f, 411f, 380f, 525f)),
    )

    private var scale = 1f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)

        val contentWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val contentHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        scale = min(contentWidth / REF_WIDTH, contentHeight / REF_HEIGHT)

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val slot = slots[child.id]
            if (slot == null || child.isGone) {
                child.measure(exactly(0), exactly(0))
                continue
            }
            if (child is TextView && slot.textSize > 0f) {
                val px = slot.textSize * scale
                if (child.textSize != px) child.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
            }
            child.measure(
                exactly((slot.box.width() * scale).roundToInt()),
                exactly((slot.box.height() * scale).roundToInt()),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = scale
        val left = paddingLeft.toFloat()
        val top = paddingTop.toFloat()
        val right = (width - paddingRight).toFloat()
        val bottom = (height - paddingBottom).toFloat()
        val centeredLeft = left + (right - left - REF_WIDTH * s) / 2

        val middleSpaceTop = top + TOP_GROUP_BOTTOM * s
        val middleSpaceBottom = bottom - (REF_HEIGHT - BOTTOM_GROUP_TOP) * s
        val middleHeight = (MIDDLE_GROUP_BOTTOM - MIDDLE_GROUP_TOP) * s
        val middleOrigin = middleSpaceTop +
            (middleSpaceBottom - middleSpaceTop - middleHeight) / 2 - MIDDLE_GROUP_TOP * s

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val slot = slots[child.id] ?: continue
            if (child.isGone) continue
            val box = slot.box
            val x = when (slot.anchor) {
                Anchor.TOP_START -> left + box.left * s
                Anchor.TOP_END -> right - (REF_WIDTH - box.left) * s
                Anchor.MIDDLE, Anchor.BOTTOM -> centeredLeft + box.left * s
            }
            val y = when (slot.anchor) {
                Anchor.TOP_START, Anchor.TOP_END -> top + box.top * s
                Anchor.MIDDLE -> middleOrigin + box.top * s
                Anchor.BOTTOM -> bottom - (REF_HEIGHT - box.top) * s
            }
            val cl = x.roundToInt()
            val ct = y.roundToInt()
            child.layout(cl, ct, cl + child.measuredWidth, ct + child.measuredHeight)
        }
    }

    override fun shouldDelayChildPressedState(): Boolean = false

    private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

    private companion object {
        const val REF_WIDTH = 400f
        const val REF_HEIGHT = 560f
        const val TOP_GROUP_BOTTOM = 104f
        const val MIDDLE_GROUP_TOP = 100f
        const val MIDDLE_GROUP_BOTTOM = 386f
        const val BOTTOM_GROUP_TOP = 391f
    }
}
