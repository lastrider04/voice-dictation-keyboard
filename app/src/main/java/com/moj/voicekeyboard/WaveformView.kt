package com.moj.voicekeyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Scrolling bar waveform of recent input levels (0..1), newest on the right. */
class WaveformView(context: Context) : View(context) {

    private val levels = FloatArray(BARS)
    private var head = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    var barColor: Int
        get() = paint.color
        set(value) { paint.color = value; invalidate() }

    /** Dims the bars (e.g. while paused). */
    var dimmed = false
        set(value) { field = value; invalidate() }

    fun push(level: Float) {
        levels[head] = level.coerceIn(0f, 1f)
        head = (head + 1) % BARS
        invalidate()
    }

    fun clear() {
        levels.fill(0f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val padX = height * 0.45f
        val w = width - 2 * padX
        if (w <= 0) return
        val step = w / BARS
        val barW = step * 0.55f
        val maxH = height * 0.62f
        val minH = barW
        val cy = height / 2f
        paint.alpha = if (dimmed) 110 else 255
        for (i in 0 until BARS) {
            val lvl = levels[(head + i) % BARS]
            val h = minH + (maxH - minH) * lvl
            val x = padX + i * step + (step - barW) / 2
            rect.set(x, cy - h / 2, x + barW, cy + h / 2)
            canvas.drawRoundRect(rect, barW / 2, barW / 2, paint)
        }
    }

    private companion object {
        const val BARS = 16
    }
}
