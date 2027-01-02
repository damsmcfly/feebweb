package app.rimokon.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import app.rimokon.R
import app.rimokon.Settings
import kotlin.math.min

/** Rounds the corners as chosen in the settings. */
object ArtworkOutline : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) =
        outline.setRoundRect(0, 0, view.width, view.height, min(view.width, view.height) * Settings.corners / 100f)
}

/** A square cover, as big as fits. */
class CoverView(context: Context) : ImageView(context) {
    init {
        clipToOutline = true
        outlineProvider = ArtworkOutline
        setBackgroundColor(context.color(R.color.surface))
        scaleType = ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = min(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        setMeasuredDimension(size, size)
    }

    fun show(art: Bitmap?, placeholderPadding: Int = 72) {
        val p = if (art == null) context.dp(placeholderPadding) else 0
        setPadding(p, p, p, p)
        if (art != null) {
            imageTintList = null
            setImageBitmap(art)
        } else {
            setImageResource(R.drawable.ic_note)
            tint(R.color.text_faint)
        }
    }
}

/** Shows [child] as a square of the full height, but at most half as wide as the space. Takes no more width than that. */
class SquareFrame(context: Context, private val child: View) : ViewGroup(context) {
    init { addView(child) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val size = min(MeasureSpec.getSize(widthMeasureSpec) / 2, height - paddingTop - paddingBottom).coerceAtLeast(0)
        val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        child.measure(spec, spec)
        setMeasuredDimension(size + paddingLeft + paddingRight, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val size = child.measuredWidth
        val top = paddingTop + (b - t - paddingTop - paddingBottom - size) / 2
        child.layout(paddingLeft, top, paddingLeft + size, top + size)
    }
}

/** Keeps the track details right below the cover, which may use the full width. Any space left is shared evenly by the gaps. */
class CoverWithDetails(context: Context, private val cover: View, private val details: View, private val controls: View) : ViewGroup(context) {
    private val gap = context.dp(12)

    /** Whether the free space is also shared with the bottom, for controls which end with the big buttons. */
    var hasSpaceBelow = false
        set(value) {
            if (field != value) requestLayout()
            field = value
        }

    init {
        addView(cover)
        addView(details)
        addView(controls)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val innerWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val innerHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        val wide = MeasureSpec.makeMeasureSpec(innerWidth, MeasureSpec.EXACTLY)
        controls.measure(wide, MeasureSpec.makeMeasureSpec(innerHeight, MeasureSpec.AT_MOST))
        details.measure(wide, MeasureSpec.makeMeasureSpec(innerHeight - controls.measuredHeight, MeasureSpec.AT_MOST))
        val size = min(innerWidth, (innerHeight - gap - details.measuredHeight - controls.measuredHeight).coerceAtLeast(0))
        val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        cover.measure(spec, spec)
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val size = cover.measuredWidth
        val free = b - t - paddingTop - paddingBottom - size - gap - details.measuredHeight - controls.measuredHeight
        val share = (free / if (hasSpaceBelow) 4 else 3).coerceAtLeast(0)
        val top = paddingTop + share
        val left = (r - l - size) / 2
        cover.layout(left, top, left + size, top + size)
        val below = top + size + gap + share
        details.layout(paddingLeft, below, paddingLeft + details.measuredWidth, below + details.measuredHeight)
        val end = b - t - paddingBottom - if (hasSpaceBelow) share else 0
        controls.layout(paddingLeft, end - controls.measuredHeight, paddingLeft + controls.measuredWidth, end)
    }
}
