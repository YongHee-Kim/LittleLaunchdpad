package com.littlelaunchpad.app.instruments.agent.harmonica

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import com.littlelaunchpad.app.R
import kotlin.math.floor
import kotlin.math.min

/**
 * The harmonica (docs/03_Instruments/design.md): a silver body with ten blow keys on top, ten
 * draw keys below and the comb with hole numbers between them. Keys are coloured and named by
 * their scale degree (도 레 미 파 솔 라 시). Every finger plays its own note; sliding along a
 * row moves from note to note, and lifting the finger releases it.
 *
 * Geometry uses the landscape reference box of 560 x 400, the portrait screens' 400 x 560 turned
 * sideways, so it shares their scale and 홈 keeps its size.
 */
class HarmonicaView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Plays and releases notes; [press] returns an id for [release]. */
    interface Player {
        fun press(note: HarmonicaNote): Int
        fun release(id: Int)
    }

    var player: Player? = null

    var notes: HarmonicaNotes = HarmonicaNotes()
        set(value) {
            releaseAll()
            field = value
            invalidate()
        }

    private class Press(val key: Int, val id: Int)

    /** Held notes by finger (pointer id) or keyboard key (offset by [KEYBOARD_SOURCE]). */
    private val pressed = HashMap<Int, Press>()
    private val holdCount = IntArray(2 * HarmonicaNotes.HOLES)

    private val syllables = resources.getStringArray(R.array.instruments_solfege)
    private val degreeColors = intArrayOf(
        R.color.instruments_solfege_do, R.color.instruments_solfege_re, R.color.instruments_solfege_mi,
        R.color.instruments_solfege_fa, R.color.instruments_solfege_sol, R.color.instruments_solfege_la,
        R.color.instruments_solfege_ti,
    ).map(context::getColor)
    private val ink = context.getColor(R.color.charcoal)
    private val blowLabel = context.getString(R.string.instruments_harmonica_blow)
    private val drawLabel = context.getString(R.string.instruments_harmonica_draw)

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ink
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    private var scale = 1f
    private val body = RectF()
    private var keysLeft = 0f
    private var columnWidth = 0f
    private var combTop = 0f
    private var combBottom = 0f
    private var blowTop = 0f
    private var drawBottom = 0f
    private val rect = RectF()

    init {
        contentDescription = context.getString(R.string.instruments_harmonica_description)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val s = min(w / REF_WIDTH, h / REF_HEIGHT)
        scale = s
        body.set(BODY_SIDE * s, BODY_TOP * s, w - BODY_SIDE * s, h - BODY_SIDE * s)
        keysLeft = body.left + CAP_WIDTH * s
        columnWidth = (body.right - KEYS_RIGHT_INSET * s - keysLeft) / HarmonicaNotes.HOLES
        val middle = body.centerY()
        combTop = middle - COMB_HEIGHT / 2 * s
        combBottom = middle + COMB_HEIGHT / 2 * s
        blowTop = body.top + BODY_INSET * s
        drawBottom = body.bottom - BODY_INSET * s
        bodyPaint.shader = LinearGradient(
            0f, body.top, 0f, body.bottom,
            context.getColor(R.color.instruments_harmonica_plate_light),
            context.getColor(R.color.instruments_harmonica_plate_dark),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val s = scale
        outlinePaint.strokeWidth = OUTLINE * s

        // Body with the comb across the middle.
        canvas.drawRoundRect(body, BODY_CORNER * s, BODY_CORNER * s, bodyPaint)
        fillPaint.color = context.getColor(R.color.instruments_harmonica_comb)
        rect.set(body.left, combTop, body.right, combBottom)
        canvas.drawRect(rect, fillPaint)
        canvas.drawLine(body.left, combTop, body.right, combTop, outlinePaint)
        canvas.drawLine(body.left, combBottom, body.right, combBottom, outlinePaint)
        canvas.drawRoundRect(body, BODY_CORNER * s, BODY_CORNER * s, outlinePaint)

        // 불기 and 마시기 on the end cap, beside their rows.
        textPaint.color = ink
        textPaint.textSize = CAP_TEXT * s
        val capCenter = (body.left + keysLeft) / 2
        drawCentered(canvas, blowLabel, capCenter, (blowTop + combTop) / 2)
        drawCentered(canvas, drawLabel, capCenter, (combBottom + drawBottom) / 2)

        // Hole windows with their numbers.
        textPaint.color = context.getColor(R.color.instruments_harmonica_hole_number)
        textPaint.textSize = HOLE_TEXT * s
        fillPaint.color = context.getColor(R.color.instruments_harmonica_hole)
        for (i in 0 until HarmonicaNotes.HOLES) {
            val left = keysLeft + i * columnWidth
            rect.set(left + columnWidth * 0.2f, combTop + HOLE_INSET * s, left + columnWidth * 0.8f, combBottom - HOLE_INSET * s)
            canvas.drawRoundRect(rect, HOLE_CORNER * s, HOLE_CORNER * s, fillPaint)
            drawCentered(canvas, (i + 1).toString(), rect.centerX(), rect.centerY())
        }

        for (i in 0 until HarmonicaNotes.HOLES) {
            drawKey(canvas, i, notes.blow[i], blowTop, combTop - KEY_GAP * s)
            drawKey(canvas, HarmonicaNotes.HOLES + i, notes.draw[i], combBottom + KEY_GAP * s, drawBottom)
        }
    }

    private fun drawKey(canvas: Canvas, key: Int, note: HarmonicaNote, top: Float, bottom: Float) {
        val s = scale
        val column = key % HarmonicaNotes.HOLES
        val left = keysLeft + column * columnWidth + KEY_GAP / 2 * s
        val right = keysLeft + (column + 1) * columnWidth - KEY_GAP / 2 * s
        val held = holdCount[key] > 0
        val color = degreeColors[note.degree]
        val corner = KEY_CORNER * s
        val shadow = SHADOW * s

        if (!held) {
            // Raised key: a darker edge under it.
            fillPaint.color = ColorUtils.blendARGB(color, ink, 0.35f)
            rect.set(left, top + shadow, right, bottom)
            canvas.drawRoundRect(rect, corner, corner, fillPaint)
            rect.set(left, top, right, bottom - shadow)
        } else {
            rect.set(left, top + shadow, right, bottom)
        }
        fillPaint.color = if (held) ColorUtils.blendARGB(color, ink, 0.22f) else color
        canvas.drawRoundRect(rect, corner, corner, fillPaint)
        outlinePaint.strokeWidth = KEY_OUTLINE * s
        canvas.drawRoundRect(rect, corner, corner, outlinePaint)
        outlinePaint.strokeWidth = OUTLINE * s

        textPaint.color = ink
        textPaint.textSize = min(KEY_TEXT * s, rect.width() * 0.5f)
        drawCentered(canvas, syllables[note.degree], rect.centerX(), rect.centerY())
    }

    private fun drawCentered(canvas: Canvas, text: String, x: Float, y: Float) {
        val metrics = textPaint.fontMetrics
        canvas.drawText(text, x, y - (metrics.ascent + metrics.descent) / 2, textPaint)
    }

    // Touch

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                follow(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                follow(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> lift(event.getPointerId(event.actionIndex))
            MotionEvent.ACTION_CANCEL -> pressed.keys.filter { it < KEYBOARD_SOURCE }.forEach(::lift)
        }
        return true
    }

    /** Moves a finger: leaving a key releases it, and arriving on one plays it. */
    private fun follow(source: Int, x: Float, y: Float) {
        val key = keyAt(x, y)
        val current = pressed[source]
        if (current?.key == key) return
        if (current != null) lift(source)
        if (key >= 0) press(source, key)
    }

    /** Hole 1–10 and row from a physical key; repeats are ignored by the caller. */
    fun pressFromKeyboard(keyCode: Int, hole: Int, blow: Boolean) {
        val source = KEYBOARD_SOURCE + keyCode
        if (pressed.containsKey(source)) return
        press(source, (if (blow) 0 else HarmonicaNotes.HOLES) + hole - 1)
    }

    fun releaseFromKeyboard(keyCode: Int) = lift(KEYBOARD_SOURCE + keyCode)

    /** Releases every held note, for example when the screen stops. */
    fun releaseAll() {
        pressed.keys.toList().forEach(::lift)
    }

    private fun press(source: Int, key: Int) {
        val note = if (key < HarmonicaNotes.HOLES) notes.blow[key] else notes.draw[key - HarmonicaNotes.HOLES]
        val id = player?.press(note) ?: return
        pressed[source] = Press(key, id)
        holdCount[key]++
        invalidate()
    }

    private fun lift(source: Int) {
        val press = pressed.remove(source) ?: return
        player?.release(press.id)
        holdCount[press.key]--
        invalidate()
    }

    /**
     * The key under a point. The rows meet at the comb's middle and the columns meet at their
     * shared edges, so a sliding finger never falls into a gap between neighbouring keys.
     */
    private fun keyAt(x: Float, y: Float): Int {
        val right = keysLeft + HarmonicaNotes.HOLES * columnWidth
        if (y < body.top || y > body.bottom || x < keysLeft - KEY_GAP * scale || x > right + KEY_GAP * scale) return -1
        val column = floor((x - keysLeft) / columnWidth).toInt().coerceIn(0, HarmonicaNotes.HOLES - 1)
        return if (y < body.centerY()) column else HarmonicaNotes.HOLES + column
    }

    private companion object {
        const val KEYBOARD_SOURCE = 1 shl 20

        const val REF_WIDTH = 560f
        const val REF_HEIGHT = 400f
        const val BODY_SIDE = 16f
        const val BODY_TOP = 84f
        const val BODY_CORNER = 26f
        const val BODY_INSET = 12f
        const val CAP_WIDTH = 74f
        const val KEYS_RIGHT_INSET = 12f
        const val COMB_HEIGHT = 48f
        const val HOLE_INSET = 9f
        const val HOLE_CORNER = 7f
        const val HOLE_TEXT = 19f
        const val CAP_TEXT = 20f
        const val KEY_GAP = 8f
        const val KEY_CORNER = 14f
        const val KEY_TEXT = 36f
        const val SHADOW = 5f
        const val OUTLINE = 3f
        const val KEY_OUTLINE = 2.5f
    }
}
