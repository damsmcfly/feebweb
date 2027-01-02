package app.rimokon.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import app.rimokon.R

/** The screens with the line of the app above them. Lists go on behind it, and the others begin below it. */
@SuppressLint("ViewConstructor")
class TopFrame(context: Context, private val content: FrameLayout, private val topBar: View) : FrameLayout(context) {
    /** Keeps the clock readable when there are rows behind it. */
    private val shade = View(context)

    /** The height of the status bar. */
    var inset = 0
        set(value) {
            if (field == value) return
            field = value
            topBar.setPadding(topBar.paddingLeft, value + context.dp(4), topBar.paddingRight, topBar.paddingBottom)
            shade.layoutParams = LayoutParams(FILL, value)
        }

    init {
        val color = context.color(R.color.background)
        val strong = color and 0xFFFFFF or (0xEB shl 24)
        shade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(strong, strong, strong, color and 0xFFFFFF))
        addView(content, LayoutParams(FILL, FILL))
        addView(topBar, LayoutParams(FILL, WRAP))
        addView(shade, LayoutParams(FILL, 0))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var space = inset
        if (topBar.visibility != GONE) {
            measureChildWithMargins(topBar, widthMeasureSpec, 0, heightMeasureSpec, 0)
            space = topBar.measuredHeight
        }
        // Before they are measured, so that nothing jumps afterwards
        val frame = content.getChildAt(0) as? HeaderFrame
        frame?.setAppSpace(space)
        val above = if (frame == null) space else 0
        if (content.paddingTop != above) content.setPadding(0, above, 0, 0)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
