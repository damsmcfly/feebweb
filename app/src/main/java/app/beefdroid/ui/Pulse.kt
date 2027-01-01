package app.beefdroid.ui

import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos

/** Makes views fade out and in again, for as long as [isBusy] says so or until they are gone. Main thread only. */
class Pulse<V : View>(private val isBusy: (V) -> Boolean) {
    private val since = HashMap<V, Long>()
    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = PERIOD
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { update() }
    }

    fun start(view: V) {
        since[view] = SystemClock.uptimeMillis()
        // Does nothing if the user has turned off animations
        if (!clock.isStarted && ValueAnimator.areAnimatorsEnabled()) clock.start()
    }

    fun stop(view: V) {
        if (since.remove(view) != null) view.alpha = 1f
        if (since.isEmpty()) clock.cancel()
    }

    private fun update() {
        val now = SystemClock.uptimeMillis()
        for ((view, start) in since.toList()) {
            // Most saved pictures are there before this begins
            val time = now - start - DELAY
            if (time > 0 && (!view.isShown || !isBusy(view))) stop(view)
            else if (time > 0) view.alpha = (0.7 + 0.3 * cos(2 * PI * time / PERIOD)).toFloat()
        }
    }

    private companion object {
        const val PERIOD = 1_300L
        const val DELAY = 250L
    }
}
