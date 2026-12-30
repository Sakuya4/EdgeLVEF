package com.example.test2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.appcompat.widget.AppCompatImageView

/** Mirror only the displayed frame. Keep the brand and both model inputs upright. */
class EchoPreview(context: Context) : AppCompatImageView(context) {
    private val logo = requireNotNull(context.getDrawable(R.drawable.taipei_tech))
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    private val bounds = RectF()

    override fun onDraw(canvas: Canvas) {
        val frame = drawable ?: return
        val saved = canvas.save()
        canvas.scale(-1f, 1f, width / 2f, height / 2f)
        super.onDraw(canvas)
        canvas.restoreToCount(saved)

        // FIT_CENTER can letterbox either axis. Anchor to the actual image.
        bounds.set(frame.bounds)
        imageMatrix.mapRect(bounds)
        val w = minOf(bounds.width() * .16f, bounds.height() * .22f, 100f * resources.displayMetrics.density)
        val h = w * logo.intrinsicHeight / logo.intrinsicWidth
        val pad = w * .06f
        val right = bounds.right - 2 * pad
        val top = bounds.top + 2 * pad
        canvas.drawRoundRect(right-w-pad, top-pad, right+pad, top+h+pad, pad, pad, plate)
        logo.setBounds((right-w).toInt(), top.toInt(), right.toInt(), (top+h).toInt())
        logo.draw(canvas)
    }
}
