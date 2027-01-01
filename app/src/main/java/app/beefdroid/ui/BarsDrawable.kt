package app.beefdroid.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.sin

/**
 * Bars which move up and down like those of an equalizer, in a square of [size] pixels. As a [wave] they follow each
 * other, otherwise every one has its own rhythm. It only costs something while it is on the screen.
 */
class BarsDrawable(private val size: Int, color: Int, private val count: Int, private val wave: Boolean) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val next = Runnable { invalidateSelf() }

    /** When false the bars stay low. */
    var isRunning = true
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    override fun draw(canvas: Canvas) {
        // Some people turn off all animations in Android's settings
        val moves = isRunning && ValueAnimator.areAnimatorsEnabled()
        val time = SystemClock.uptimeMillis() / 1000.0
        val unit = bounds.width() / (count * 3f - 1)
        for (i in 0 until count) {
            val level = when {
                moves && wave -> 0.3 + 0.7 * (0.5 + 0.5 * sin(2 * PI * (time * 1.1 - i * 0.16)))
                // Two speeds which don't fit together never look the same twice
                moves -> 0.25 + 0.75 * (0.5 + 0.3 * sin(time * (7.1 + i * 1.7) + i * 2) + 0.2 * sin(time * (11.3 - i * 1.3) + i))
                wave -> 0.6
                else -> 0.25
            }
            val height = (bounds.height() * level).toFloat().coerceAtLeast(unit * 2)
            val left = bounds.left + i * unit * 3
            // A wave swings around the middle, and an equalizer stands on the ground
            val bottom = if (wave) bounds.exactCenterY() + height / 2 else bounds.bottom.toFloat()
            canvas.drawRoundRect(left, bottom - height, left + unit * 2, bottom, unit, unit, paint)
        }
        if (moves) {
            unscheduleSelf(next)
            scheduleSelf(next, SystemClock.uptimeMillis() + 33)
        }
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
