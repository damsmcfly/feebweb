package app.beefdroid.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.beefdroid.R
import kotlin.math.ceil

/** A list with an alphabetical index beside it, and a message for when it is empty. */
class IndexedList(context: Context) : LinearLayout(context) {
    val list = context.list()
    val empty = EmptyView(context)
    private val bubble = context.label(34f, R.color.on_accent, bold = true).apply {
        gravity = Gravity.CENTER
        background = context.rounded(R.color.accent, 36)
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val index = AlphabetIndex(context, ::jump) { bubble.visibility = GONE }

    init {
        val frame = FrameLayout(context)
        frame.addView(list)
        frame.addView(empty)
        frame.addView(bubble, FrameLayout.LayoutParams(context.dp(72), context.dp(72), Gravity.CENTER))
        list.emptyView = empty
        put(frame, 0, FILL, 1f)
        put(index, 28, FILL)
        // Swipes from the edge belong to Android and to gesture apps
        (index.layoutParams as LayoutParams).rightMargin = context.dp(EDGE)
        index.visibility = GONE
    }

    /** Each letter with the position of its first row. Without any, the list gets the whole width. */
    fun setLetters(letters: List<Pair<String, Int>>) {
        index.letters = letters
        index.visibility = if (letters.isEmpty()) GONE else VISIBLE
    }

    private fun jump(letter: String, position: Int) {
        bubble.text = letter
        bubble.visibility = VISIBLE
        // Stops the list if it is still moving
        list.smoothScrollBy(0, 0)
        list.setSelection(position)
    }

    private companion object {
        const val EDGE = 24
    }
}

/** Letters below each other. Sliding over them goes to the names which start with them. */
@SuppressLint("ViewConstructor")
private class AlphabetIndex(
    context: Context,
    private val chosen: (String, Int) -> Unit,
    private val released: () -> Unit
) : View(context) {
    var letters: List<Pair<String, Int>> = emptyList()
        set(value) { field = value; current = -1; invalidate() }

    private var current = -1
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11 * resources.displayMetrics.scaledDensity
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val normal = context.color(R.color.text_dim)
    private val accent = context.color(R.color.accent)

    init { contentDescription = context.getString(R.string.alphabet) }

    /** Letters don't get further apart than this, so that a short index stays together. */
    private val step get() = (usable / letters.size).coerceAtMost(context.dp(26).toFloat())
    private val usable get() = (height - 2 * context.dp(8)).toFloat().coerceAtLeast(1f)
    private val start get() = (height - step * letters.size) / 2

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (letters.isEmpty()) return
        // If they don't fit, some are left out. They can still be reached.
        val every = ceil(paint.textSize * 1.15f / step).toInt().coerceAtLeast(1)
        for (i in letters.indices step every) {
            paint.color = if (current in i until i + every) accent else normal
            canvas.drawText(letters[i].first, width / 2f, start + step * (i + every / 2f) + paint.textSize * 0.36f, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (letters.isEmpty()) return false
                parent.requestDisallowInterceptTouchEvent(true)
                val i = ((event.y - start) / step).toInt().coerceIn(letters.indices)
                if (i != current) {
                    current = i
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    chosen(letters[i].first, letters[i].second)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                current = -1
                released()
                invalidate()
            }
        }
        return true
    }
}
