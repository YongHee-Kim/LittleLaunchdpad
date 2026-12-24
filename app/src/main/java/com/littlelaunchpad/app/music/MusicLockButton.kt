package com.littlelaunchpad.app.music

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import androidx.appcompat.content.res.AppCompatResources
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.music.agent.ButtonFace
import kotlin.math.roundToInt

/**
 * The top-right control draws a padlock and hold progress until it locks. The same area
 * accepts a longer hold to unlock while the control is hidden. Releasing early, sliding
 * off, or a system cancel abandons the hold. Each hold needs a fresh touch.
 *
 * Timing uses the uptime clock so the hold duration is independent of system animations.
 */
class MusicLockButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Called once per completed hold. */
    var onHoldComplete: (() -> Unit)? = null

    var isLocked = false
        private set

    private var holding = false
    private var holdStartedAt = 0L
    private var pointerId = MotionEvent.INVALID_POINTER_ID

    private val openIcon: Drawable? = AppCompatResources.getDrawable(context, R.drawable.music_ic_lock_open)
    private val lockLabel = context.getString(R.string.music_lock)
    private val unlockLabel = context.getString(R.string.music_unlock)
    private val lockHint = context.getString(R.string.music_lock_hint)
    private val unlockHint = context.getString(R.string.music_unlock_hint)

    /** Nullable because View may report state changes before this class is initialized. */
    private val face: ButtonFace? = ButtonFace(this)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        color = context.getColor(R.color.music_ink)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = context.getColor(R.color.music_ring)
    }
    private val ringTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = context.getColor(R.color.music_ring_track)
    }
    private val color = context.getColor(R.color.music_chip)
    private val pressedColor = context.getColor(R.color.music_chip_pressed)
    private val rect = RectF()

    private val finishHold = Runnable { completeHold() }
    private val animateHold = object : Runnable {
        override fun run() {
            if (!holding) return
            invalidate()
            postOnAnimation(this)
        }
    }

    init {
        isClickable = true
        isFocusable = true
        defaultFocusHighlightEnabled = false // ButtonFace draws its own outline.
        updateDescription()
    }

    fun setLocked(locked: Boolean) {
        if (isLocked == locked) return
        cancelHold()
        isLocked = locked
        updateDescription()
        invalidate()
    }

    // No click action on purpose: a tap or an accessibility click must not toggle the lock.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                startHold()
            }
            MotionEvent.ACTION_MOVE -> if (holding) {
                val index = event.findPointerIndex(pointerId)
                if (index < 0 || !isInside(event.getX(index), event.getY(index))) cancelHold()
            }
            MotionEvent.ACTION_POINTER_UP ->
                if (event.getPointerId(event.actionIndex) == pointerId) cancelHold()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancelHold()
                pointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
        return true
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) cancelHold()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) cancelHold()
    }

    override fun onDetachedFromWindow() {
        cancelHold()
        super.onDetachedFromWindow()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        face?.sync()
    }

    private fun isInside(x: Float, y: Float): Boolean =
        x >= 0f && y >= 0f && x <= width && y <= height

    private fun startHold() {
        holding = true
        holdStartedAt = SystemClock.uptimeMillis()
        isPressed = true
        if (!isLocked) face?.tick() // Locked, the spot stays hidden and silent.
        removeCallbacks(finishHold)
        postDelayed(finishHold, if (isLocked) UNLOCK_HOLD_MILLIS else LOCK_HOLD_MILLIS)
        if (!isLocked) postOnAnimation(animateHold)
        invalidate()
    }

    private fun cancelHold() {
        removeCallbacks(finishHold)
        removeCallbacks(animateHold)
        isPressed = false
        if (holding) {
            holding = false
            invalidate()
        }
    }

    private fun completeHold() {
        if (!holding) return
        cancelHold()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onHoldComplete?.invoke()
    }

    private fun updateDescription() {
        contentDescription = context.getString(
            R.string.music_lock_description,
            if (isLocked) unlockLabel else lockLabel,
            if (isLocked) unlockHint else lockHint,
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (isLocked) return
        val s = width / REF_WIDTH

        face?.draw(canvas, color, pressedColor, CORNER, DEPTH, s) { drawContent(canvas, s) }
    }

    private fun drawContent(canvas: Canvas, s: Float) {
        openIcon?.let {
            it.setBounds(
                (ICON_LEFT * s).roundToInt(),
                (ICON_TOP * s).roundToInt(),
                ((ICON_LEFT + ICON_WIDTH) * s).roundToInt(),
                ((ICON_TOP + ICON_HEIGHT) * s).roundToInt(),
            )
            it.draw(canvas)
        }

        if (holding) {
            val progress = ((SystemClock.uptimeMillis() - holdStartedAt) / LOCK_HOLD_MILLIS.toFloat())
                .coerceIn(0f, 1f)
            val cx = (ICON_LEFT + ICON_WIDTH / 2) * s
            val cy = (ICON_TOP + ICON_HEIGHT / 2) * s
            val r = RING_RADIUS * s
            rect.set(cx - r, cy - r, cx + r, cy + r)
            ringTrackPaint.strokeWidth = RING_STROKE * s
            ringPaint.strokeWidth = RING_STROKE * s
            canvas.drawOval(rect, ringTrackPaint)
            canvas.drawArc(rect, -90f, 360f * progress, false, ringPaint)
        }

        val textCenter = (TEXT_LEFT + REF_WIDTH - TEXT_RIGHT_MARGIN) / 2 * s
        val textWidth = (REF_WIDTH - TEXT_RIGHT_MARGIN - TEXT_LEFT) * s
        drawFitted(canvas, lockLabel, LABEL_SIZE * s, textCenter, LABEL_BASELINE * s, textWidth)
        drawFitted(canvas, lockHint, HINT_SIZE * s, textCenter, HINT_BASELINE * s, textWidth)
    }

    private fun drawFitted(canvas: Canvas, text: String, size: Float, x: Float, y: Float, maxWidth: Float) {
        labelPaint.textSize = size
        val measured = labelPaint.measureText(text)
        if (measured > maxWidth && measured > 0f) labelPaint.textSize = size * maxWidth / measured
        canvas.drawText(text, x, y, labelPaint)
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    companion object {
        private const val LOCK_HOLD_MILLIS = 3_000L
        private const val UNLOCK_HOLD_MILLIS = 5_000L

        /** Reference design box; see [MusicPlayerLayout]. */
        const val REF_WIDTH = 144f
        private const val CORNER = 16f
        private const val DEPTH = 4f
        private const val ICON_LEFT = 12f
        private const val ICON_TOP = 14f
        private const val ICON_WIDTH = 26f
        private const val ICON_HEIGHT = 32f
        private const val RING_RADIUS = 20f
        private const val RING_STROKE = 4f
        private const val TEXT_LEFT = 50f
        private const val TEXT_RIGHT_MARGIN = 6f
        private const val LABEL_SIZE = 20f
        private const val LABEL_BASELINE = 27f
        private const val HINT_SIZE = 15f
        private const val HINT_BASELINE = 49f
    }
}
