package app.beefdroid.ui

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import app.beefdroid.MainActivity
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.Settings
import kotlin.math.min

/** The current artwork on the whole screen. Pinch or double tap to zoom, tap to close. */
class ArtworkViewer(activity: MainActivity, art: Bitmap) :
    Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {

    init {
        val image = ZoomView(activity) { dismiss() }
        image.contentDescription = activity.getString(R.string.artwork)
        image.bitmap = art
        image.keepScreenOn = Settings.keepScreenOn
        setContentView(image)
        // The volume keys keep working on the computer
        setOnKeyListener { _, code, event ->
            (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && activity.dispatchKeyEvent(event)
        }
        // The rest of the app uses a smaller version. That one stays if the bigger one can't be had.
        val item = Player.state?.item?.key
        Player.load({ c -> c.currentArtwork()?.let { Player.decode(it, FULL_SIZE) } }, {
            if (it != null && isShowing && Player.state?.item?.key == item) image.bitmap = it
        }) { }
    }

    private companion object {
        const val FULL_SIZE = 3000
    }
}

private class ZoomView(context: Context, private val tapped: () -> Unit) : View(context) {
    var bitmap: Bitmap? = null
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = RectF()

    /** 1 fits the screen; the offsets move the center of the image. */
    private var zoom = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private var animator: ValueAnimator? = null

    private val scaling = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomTo(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            performClick()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val x = e.x
            val y = e.y
            animator = ValueAnimator.ofFloat(zoom, if (zoom > 1.1f) 1f else DOUBLE_TAP_ZOOM).apply {
                duration = 220
                addUpdateListener { zoomTo(it.animatedValue as Float, x, y) }
                start()
            }
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            offsetX -= distanceX
            offsetY -= distanceY
            invalidate()
            return true
        }
    })

    init { setBackgroundColor(Color.BLACK) }

    override fun performClick(): Boolean {
        super.performClick()
        tapped()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) animator?.cancel()
        scaling.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    /** Zooms while keeping the point under the fingers in place. */
    private fun zoomTo(value: Float, focusX: Float, focusY: Float) {
        val next = value.coerceIn(1f, MAX_ZOOM)
        val factor = next / zoom
        val x = focusX - width / 2f
        val y = focusY - height / 2f
        offsetX = x - (x - offsetX) * factor
        offsetY = y - (y - offsetY) * factor
        zoom = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val b = bitmap ?: return
        val fit = min(width.toFloat() / b.width, height.toFloat() / b.height) * zoom
        val w = b.width * fit
        val h = b.height * fit
        // No empty space next to an image that is bigger than the screen
        val maxX = ((w - width) / 2).coerceAtLeast(0f)
        val maxY = ((h - height) / 2).coerceAtLeast(0f)
        offsetX = offsetX.coerceIn(-maxX, maxX)
        offsetY = offsetY.coerceIn(-maxY, maxY)
        val left = (width - w) / 2 + offsetX
        val top = (height - h) / 2 + offsetY
        target.set(left, top, left + w, top + h)
        canvas.drawBitmap(b, null, target, paint)
    }

    private companion object {
        const val MAX_ZOOM = 6f
        const val DOUBLE_TAP_ZOOM = 2.5f
    }
}
