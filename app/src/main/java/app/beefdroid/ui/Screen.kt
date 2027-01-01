package app.beefdroid.ui

import android.view.View
import app.beefdroid.MainActivity
import app.beefdroid.Player

/** One tab of the main activity. */
abstract class Screen(protected val activity: MainActivity) {
    abstract val view: View

    /** Called for changes of the player while this screen is visible. */
    abstract fun update(change: Player.Change)

    /** Called when the screen becomes visible, and should bring everything up to date. */
    abstract fun show()

    /** Called when the app connected to another player. */
    open fun reset() {}

    /** Leaves everything that was opened inside of the screen. Takes effect with [show]. */
    open fun toTop() {}

    /** Returns true if the back button was used up. */
    open fun back() = false
}
