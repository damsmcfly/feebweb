package app.rimokon.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.AdapterView
import android.widget.FrameLayout
import android.widget.ListView

/**
 * Holds a [list] whose rows can be dragged by the handles at their left, if [isEnabled]. The rows only get out of the
 * way; [moved] has to change the list, and gets the old and the new position.
 */
@SuppressLint("ViewConstructor")
class DragFrame(context: Context, private val list: ListView, private val moved: (Int, Int) -> Unit) : FrameLayout(context) {
    var canDrag = false

    /** How much of the top is covered by something else. */
    var covered: () -> Int = { 0 }
    private var from = -1
    private var to = -1
    private var count = 0
    private var rowHeight = 0
    /** Between the finger and the top of the row. */
    private var grip = 0
    private var y = 0
    private var picture: BitmapDrawable? = null
    private val edge = context.dp(56)

    private val scrolling = object : Runnable {
        override fun run() {
            if (from < 0) return
            val top = covered() + edge
            val step = when {
                y < top -> y - top
                y > height - edge -> y - (height - edge)
                else -> 0
            }
            if (step != 0) {
                list.scrollListBy(step.coerceIn(-edge, edge) / 4)
                place()
            }
            postOnAnimation(this)
        }
    }

    init { addView(list) }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (!canDrag || event.actionMasked != MotionEvent.ACTION_DOWN || event.x > context.dp(HANDLE)) return false
        val position = list.pointToPosition(event.x.toInt(), event.y.toInt())
        return position != AdapterView.INVALID_POSITION && start(position, event.y.toInt())
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (from < 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                y = event.y.toInt()
                // Somebody else changed the list, so the positions don't mean the same anymore
                if (list.count != count) stop(false) else place()
            }
            MotionEvent.ACTION_UP -> stop(true)
            MotionEvent.ACTION_CANCEL -> stop(false)
        }
        return true
    }

    private fun start(position: Int, touch: Int): Boolean {
        val row = list.getChildAt(position - list.firstVisiblePosition) ?: return false
        if (row.width == 0 || row.height == 0) return false
        // Ends a fling
        list.smoothScrollBy(0, 0)
        parent.requestDisallowInterceptTouchEvent(true)
        from = position
        to = position
        count = list.count
        rowHeight = row.height
        grip = touch - row.top
        y = touch
        val bitmap = Bitmap.createBitmap(row.width, row.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(context.color(R_SURFACE))
        row.draw(canvas)
        picture = BitmapDrawable(resources, bitmap).also { overlay.add(it) }
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        place()
        postOnAnimation(scrolling)
        return true
    }

    /** Shows the dragged row below the finger, and a gap where it would land. */
    private fun place() {
        val top = (y - grip).coerceIn(-rowHeight / 2, height - rowHeight / 2)
        picture?.setBounds(0, top, list.width, top + rowHeight)
        val middle = top + rowHeight / 2
        val first = list.firstVisiblePosition
        var target = to
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            // Where they belong, no matter how they are shifted right now
            if (middle >= row.top) target = first + i
        }
        if (list.childCount > 0 && middle < list.getChildAt(0).top) target = first
        if (target != to) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        to = target.coerceIn(0, count - 1)
        for (i in 0 until list.childCount) {
            val position = first + i
            val row = list.getChildAt(i)
            row.alpha = if (position == from) 0f else 1f
            row.translationY = when (position) {
                in from + 1..to -> -rowHeight.toFloat()
                in to until from -> rowHeight.toFloat()
                else -> 0f
            }
        }
        invalidate()
    }

    private fun stop(success: Boolean) {
        val (old, new) = from to to
        from = -1
        removeCallbacks(scrolling)
        picture?.let { overlay.remove(it) }
        picture = null
        for (i in 0 until list.childCount) list.getChildAt(i).let { it.alpha = 1f; it.translationY = 0f }
        if (success && old != new && list.count == count) moved(old, new)
    }

    private companion object {
        const val HANDLE = 48
        val R_SURFACE = app.rimokon.R.color.surface
    }
}
