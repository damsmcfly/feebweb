package app.beefdroid.ui

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import app.beefdroid.MainActivity
import app.beefdroid.R
import app.beefdroid.Settings
import app.beefdroid.core.BarItems
import kotlin.math.abs

/** Lets the user choose and sort the items of the bottom bar. Changes are visible in the bar at once. */
@SuppressLint("ViewConstructor")
class BarEditor(private val activity: MainActivity) : LinearLayout(activity) {
    private val shown = activity.column()
    private val hidden = activity.column()
    private val hiddenTitle = heading(R.string.bar_hidden)
    private val reset = RowView(activity, hasIcon = false)

    init {
        orientation = VERTICAL
        put(activity.label(13f, R.color.text_dim, lines = 6).apply { setText(R.string.bar_help) }, FILL)
            .setPadding(activity.dp(MARGIN), activity.dp(4), activity.dp(MARGIN), 0)
        put(heading(R.string.bar_shown), FILL)
        put(shown, FILL)
        put(hiddenTitle, FILL)
        put(hidden, FILL)
        reset.bind(activity.getString(R.string.bar_reset), "")
        reset.title.setTextColor(activity.color(R.color.accent))
        reset.background = activity.rowBackground()
        reset.setOnClickListener { change(BarItem.default) }
        put(reset, FILL)
        display()
    }

    private fun heading(text: Int) = activity.label(14f, R.color.accent, bold = true).apply {
        setText(text)
        setPadding(activity.dp(MARGIN), activity.dp(20), activity.dp(MARGIN), activity.dp(8))
    }

    private fun change(items: List<BarItem>) {
        Settings.barItems = items
        activity.barChanged()
        display()
    }

    private fun display() {
        val items = Settings.barItems
        shown.removeAllViews()
        for (item in items) shown.put(shownRow(item, items), FILL)
        hidden.removeAllViews()
        for (item in BarItem.values()) if (item !in items) hidden.put(row(item, R.drawable.ic_add, R.string.bar_add) {
            if (items.size >= BarItems.MAX) activity.toast(R.string.bar_full) else change(items + item)
        }, FILL)
        hiddenTitle.visibility = if (hidden.childCount > 0) View.VISIBLE else View.GONE
        reset.visibility = if (items == BarItem.default) View.GONE else View.VISIBLE
    }

    private fun row(item: BarItem, button: Int, action: Int, clicked: () -> Unit) = RowView(activity, button).apply {
        followsHand = false
        val name = activity.getString(item.title)
        subtitle.maxLines = 3
        bind(name, if (item == BarItem.MEDIA) activity.getString(R.string.bar_media_help) else "", "", item.icon)
        this.button?.contentDescription = activity.getString(action, name)
        this.button?.setOnClickListener { clicked() }
    }

    private fun shownRow(item: BarItem, items: List<BarItem>) = activity.row {
        tag = item
        val handle = activity.icon(R.drawable.ic_drag, R.color.text_dim)
        // At the left, because apps for gestures often use the right edge
        put(handle, 48, 60)
        handle.contentDescription = activity.getString(R.string.bar_move, activity.getString(item.title))
        handle.setOnClickListener { chooseMove(handle, item, items) }
        makeDraggable(handle, this)
        val row = row(item, R.drawable.ic_close, R.string.bar_remove) { change(items - item) }
        row.setPadding(0, row.paddingTop, 0, row.paddingBottom)
        // Without any item there would be no way out of a screen
        if (items.size == 1) row.button?.visibility = View.INVISIBLE
        put(row, 0, WRAP, 1f)
    }

    /** Without dragging, which also works with a screen reader. */
    private fun chooseMove(anchor: View, item: BarItem, items: List<BarItem>) {
        val i = items.indexOf(item)
        val menu = PopupMenu(activity, anchor, Gravity.START)
        if (i > 0) menu.menu.add(Menu.NONE, -1, Menu.NONE, R.string.move_up)
        if (i < items.lastIndex) menu.menu.add(Menu.NONE, 1, Menu.NONE, R.string.move_down)
        menu.setOnMenuItemClickListener {
            change((items - item).toMutableList().apply { add(i + it.itemId, item) })
            true
        }
        if (menu.menu.size() > 0) menu.show()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(handle: ImageView, row: View) {
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        var start = 0f
        var dragging = false
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    start = event.rawY
                    dragging = false
                    shown.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && abs(event.rawY - start) > slop) {
                        dragging = true
                        row.background = activity.rounded(R.color.surface, 8)
                        row.translationZ = activity.dp(4).toFloat()
                    }
                    if (dragging) {
                        start += passNeighbours(row, event.rawY - start)
                        row.translationY = event.rawY - start
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val items = List(shown.childCount) { shown.getChildAt(it).tag as BarItem }
                    if (dragging) handle.post { change(items) }
                    else if (event.actionMasked == MotionEvent.ACTION_UP) handle.performClick()
                }
            }
            true
        }
    }

    /**
     * Moves the rows which [row] was dragged past to its other side, and returns how far its own place moved.
     * [row] itself stays where it is, since Android would end the touch if it was removed.
     */
    private fun passNeighbours(row: View, distance: Float): Int {
        var moved = 0
        while (true) {
            val i = shown.indexOfChild(row)
            val left = distance - moved
            val next = shown.getChildAt(if (left > 0) i + 1 else i - 1) ?: return moved
            if (abs(left) <= next.height / 2 || next.height == 0) return moved
            shown.removeView(next)
            // Above the row if it came from below, and the other way around
            shown.addView(next, i)
            moved += if (left > 0) next.height else -next.height
        }
    }
}
