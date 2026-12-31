package app.beefdroid.ui

import android.view.View
import android.widget.FrameLayout
import app.beefdroid.MainActivity
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.Settings

/** The tab for everything that isn't in a playlist yet. Shows one of its views, chosen from the menu of the tab. */
class MediaScreen(activity: MainActivity) : Screen(activity) {
    enum class View(val icon: Int, val title: Int) {
        ALBUMS(R.drawable.ic_album, R.string.albums),
        ARTISTS(R.drawable.ic_person, R.string.artists),
        GENRES(R.drawable.ic_genres, R.string.genres),
        COMPOSERS(R.drawable.ic_composer, R.string.composers),
        FOLDERS(R.drawable.ic_folder, R.string.folders),
        SEARCH(R.drawable.ic_search, R.string.search)
    }

    private val files = FilesScreen(activity)
    private val library = LibraryScreen(activity)
    private val frame = FrameLayout(activity)
    private val child get() = if (Settings.mediaView == View.FOLDERS) files else library

    override val view: android.view.View get() = frame

    /** Shows [chosen], starting at its top if it is on screen already. */
    fun open(chosen: View) {
        Settings.mediaView = chosen
        if (chosen == View.FOLDERS) files.toTop() else library.open(chosen)
    }

    override fun show() {
        val inner = child.view
        if (frame.getChildAt(0) !== inner) {
            frame.removeAllViews()
            frame.addView(inner, FrameLayout.LayoutParams(FILL, FILL))
        }
        child.show()
    }

    override fun update(change: Player.Change) = child.update(change)

    override fun reset() {
        files.reset()
        library.reset()
    }

    override fun back() = child.back()
}
