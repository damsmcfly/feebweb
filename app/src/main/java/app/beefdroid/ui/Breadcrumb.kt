package app.beefdroid.ui

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import app.beefdroid.MainActivity
import app.beefdroid.R

/** The way to the current list. Every step can be tapped to go back there. */
@SuppressLint("ViewConstructor")
class Breadcrumb(private val activity: MainActivity, private val chosen: (Int) -> Unit) : HorizontalScrollView(activity) {
    private val steps = activity.row()
    private var shown = emptyList<String>()

    init {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(activity.dp(24))
        clipToPadding = false
        setPadding(activity.dp(MARGIN), 0, activity.dp(MARGIN), 0)
        steps.background = activity.badge()
        steps.setPadding(activity.dp(2), 0, activity.dp(2), 0)
        addView(steps, ViewGroup.LayoutParams(WRAP, activity.dp(40)))
    }

    fun show(names: List<String>) {
        visibility = if (names.size > 1) View.VISIBLE else View.GONE
        if (names == shown) return
        shown = names
        steps.removeAllViews()
        names.forEachIndexed { i, name ->
            val isLast = i == names.lastIndex
            if (i > 0) steps.put(activity.label(13f, R.color.text_dim).apply { text = "›" })
            steps.put(activity.label(13f, if (isLast) R.color.text else R.color.accent).apply {
                text = name
                maxWidth = activity.dp(220)
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(activity.dp(8), 0, activity.dp(8), 0)
                if (!isLast) {
                    background = activity.badgePart()
                    setPadding(activity.dp(8), 0, activity.dp(8), 0)
                    setOnClickListener { chosen(i) }
                }
            }, WRAP, 40)
        }
        // The end matters most
        post { fullScroll(View.FOCUS_RIGHT) }
    }
}
