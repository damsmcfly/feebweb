package app.rimokon.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewTreeObserver
import android.widget.ListView

/** How far a list is scrolled: the first visible row, and how far its top is below the space above the list. */
data class Place(val position: Int = 0, val offset: Int = 0)

/** A list which can return to a [Place]. */
@SuppressLint("ViewConstructor")
class PlacedList(context: Context) : ListView(context), ViewTreeObserver.OnPreDrawListener {
    /** Where it is about to be. */
    private var wanted: Place? = null

    val place get() = wanted ?: current
    private val current get() = Place(firstVisiblePosition, (getChildAt(0)?.top ?: paddingTop) - paddingTop)

    /** Keeps [height] free above the first row. */
    fun setTopSpace(height: Int) {
        if (paddingTop == height) return
        val place = place
        setPadding(paddingLeft, height, paddingRight, paddingBottom)
        restore(place)
    }

    /**
     * Scrolls to [place] as soon as the rows are there. Doing it only once isn't enough: if the size of the list changes
     * at the same time, such as by a breadcrumb which appears, Android goes back to what it showed before.
     */
    fun restore(place: Place) {
        viewTreeObserver.removeOnPreDrawListener(this)
        wanted = place
        setSelectionFromTop(place.position, place.offset)
        viewTreeObserver.addOnPreDrawListener(this)
    }

    override fun onPreDraw(): Boolean {
        viewTreeObserver.removeOnPreDrawListener(this)
        val place = wanted ?: return true
        wanted = null
        if (childCount == 0 || current == place) return true
        setSelectionFromTop(place.position, place.offset)
        // Nobody has to see the wrong place
        return false
    }
}
