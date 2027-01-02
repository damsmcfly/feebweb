package app.rimokon.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.AbsListView
import android.widget.FrameLayout
import app.rimokon.MainActivity
import app.rimokon.R

/**
 * A list which uses the whole screen, up to the top of the display. What belongs above it slides away while the user
 * scrolls down, together with the line at the top of the app, and comes back when they scroll up.
 *
 * [body] contains the [list]. [setTopSpace] has to keep that much space free above the first row. Nothing slides away
 * while [isLocked].
 */
@SuppressLint("ViewConstructor")
class HeaderFrame(
    private val activity: MainActivity, header: View, body: View, private val list: PlacedList,
    private val isLocked: () -> Boolean = { false }, private val setTopSpace: (Int) -> Unit
) : FrameLayout(activity), AbsListView.OnScrollListener {
    /** Called when the list has come to rest. */
    var onIdle: () -> Unit = {}

    /** Whether to show which rows are visible, and how many there are, while scrolling. */
    var hasPosition = false

    private val box = activity.column {
        setBackgroundColor(context.color(R.color.background))
        // The rows behind it must not get its touches
        isClickable = true
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        put(header, FILL)
    }
    private val position = activity.label(14f).apply {
        background = context.rounded(R.color.text_faint, 18)
        gravity = Gravity.CENTER
        setPadding(context.dp(16), 0, context.dp(16), 0)
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val hidePosition = Runnable { position.animate().alpha(0f).setDuration(200).withEndAction { position.visibility = GONE }.start() }

    private var space = -1
    private var state = AbsListView.OnScrollListener.SCROLL_STATE_IDLE
    private var animator: ValueAnimator? = null

    /** Whether the last movement was towards the end of the list. */
    private var wasDown = false

    // The rows after the last movement, to see how far it was
    private var oldFirst = 0
    private var oldCount = 0
    private var oldTops = IntArray(64)

    /** How far everything above the list has moved out of the screen. */
    private var offset = 0
        set(value) {
            if (field == value) return
            field = value
            box.translationY = -value.toFloat()
            if (isAttachedToWindow) activity.moveTopBar(value)
        }

    /** Below the clock. */
    private val hideable get() = (box.height - activity.insetTop).coerceAtLeast(0)

    /** At the top of the list, no gap may appear above the first row. */
    private val limit
        get() = if (list.firstVisiblePosition > 0) Int.MAX_VALUE else (list.paddingTop - (list.getChildAt(0)?.top ?: list.paddingTop)).coerceAtLeast(0)

    init {
        addView(body, LayoutParams(FILL, FILL))
        addView(box, LayoutParams(FILL, WRAP))
        addView(position, LayoutParams(WRAP, activity.dp(36), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = activity.dp(12) })
        list.setOnScrollListener(this)
    }

    /** What is in front of the list right now. */
    val covered get() = maxOf(space - offset, activity.insetTop)

    /** What the app itself has at the top. */
    fun setAppSpace(height: Int) {
        if (box.paddingTop != height) box.setPadding(0, height, 0, 0)
    }

    /** Everything is back at once, such as for another list. */
    fun reset() {
        animator?.cancel()
        offset = 0
        oldCount = 0
    }

    /** The same, but one can see it coming. */
    fun reveal() = slideTo(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        measureChildWithMargins(box, widthMeasureSpec, 0, heightMeasureSpec, 0)
        if (space != box.measuredHeight) {
            space = box.measuredHeight
            setTopSpace(space)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // A message has taken the place of the list, or there is less to hide now
        if (list.visibility != VISIBLE) reset() else if (offset > hideable) offset = hideable
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        removeCallbacks(hidePosition)
        position.animate().cancel()
        position.visibility = GONE
        super.onDetachedFromWindow()
    }

    override fun onScrollStateChanged(view: AbsListView, scrollState: Int) {
        state = scrollState
        if (scrollState != AbsListView.OnScrollListener.SCROLL_STATE_IDLE) return
        // On in the same direction rather than halfway, unless it is the list's own top which is halfway out of the screen
        if (offset in 1 until hideable && offset < limit) slideTo(if (wasDown && limit >= hideable) hideable else 0)
        if (position.visibility == VISIBLE) {
            removeCallbacks(hidePosition)
            postDelayed(hidePosition, 1000)
        }
        onIdle()
    }

    override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) {
        val moved = movement(first)
        if (list.childCount == 0) return
        val byUser = state != AbsListView.OnScrollListener.SCROLL_STATE_IDLE
        if (byUser && moved != 0) {
            animator?.cancel()
            wasDown = moved > 0
            offset = if (isLocked() || activity.isHeaderLocked || usesScreenReader()) 0
                else (offset.toLong() + moved).coerceIn(0, minOf(hideable, limit).toLong()).toInt()
            if (hasPosition) showPosition(first, total)
        } else if (offset > limit) {
            animator?.cancel()
            offset = limit
        }
    }

    /** How far the rows have moved up since the last call, in pixels. */
    private fun movement(first: Int): Int {
        val count = list.childCount
        var moved = 0
        if (count > 0 && oldCount > 0) {
            val shared = maxOf(first, oldFirst)
            moved = if (shared < minOf(first + count, oldFirst + oldCount)) oldTops[shared - oldFirst] - list.getChildAt(shared - first).top
                // So far that no row is still there
                else if (first > oldFirst) height else -height
        }
        if (oldTops.size < count) oldTops = IntArray(count * 2)
        for (i in 0 until count) oldTops[i] = list.getChildAt(i).top
        oldFirst = first
        oldCount = count
        return moved
    }

    private fun slideTo(target: Int) {
        animator?.cancel()
        if (offset == target) return
        animator = ValueAnimator.ofInt(offset, target).apply {
            duration = 150
            addUpdateListener { offset = it.animatedValue as Int }
            start()
        }
    }

    private fun showPosition(first: Int, total: Int) {
        // Those which are covered don't count
        val top = covered
        val visible = (0 until list.childCount).filter { i -> list.getChildAt(i).let { (it.top + it.bottom) / 2 in top..height } }
        if (visible.isEmpty() || visible.size >= total) return
        position.text = activity.getString(R.string.visible_rows, first + visible.first() + 1, first + visible.last() + 1, total)
        removeCallbacks(hidePosition)
        position.animate().cancel()
        position.alpha = 1f
        position.visibility = VISIBLE
    }

    private fun usesScreenReader() = activity.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled
}
