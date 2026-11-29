package com.littlelaunchpad.app.keyboard

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/**
 * A placeholder picture drawn from text, usually one emoji, scaled to fill the drawable's
 * bounds like an image would. Used until an animal has its own picture file. An emoji the
 * device's font lacks (newer ones on older Android) becomes paw prints instead of a box.
 */
class TextPictureDrawable(text: String) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = REFERENCE_SIZE
    }
    private val text = if (paint.hasGlyph(text)) text else FALLBACK
    private val textBounds = Rect()

    override fun draw(canvas: Canvas) {
        val box = bounds
        if (box.isEmpty) return
        paint.textSize = REFERENCE_SIZE
        paint.getTextBounds(text, 0, text.length, textBounds)
        if (textBounds.isEmpty) return
        val scale = minOf(
            box.width() / textBounds.width().toFloat(),
            box.height() / textBounds.height().toFloat(),
        )
        paint.textSize = REFERENCE_SIZE * scale
        // Center the glyph's visible ink, not its advance box.
        val x = box.exactCenterX() - textBounds.exactCenterX() * scale
        val y = box.exactCenterY() - textBounds.exactCenterY() * scale
        canvas.drawText(text, x, y, paint)
    }

    override fun getIntrinsicWidth() = INTRINSIC_SIZE
    override fun getIntrinsicHeight() = INTRINSIC_SIZE

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val REFERENCE_SIZE = 200f
        const val INTRINSIC_SIZE = 512
        const val FALLBACK = "🐾"
    }
}
